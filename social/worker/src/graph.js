import * as ambassador from './ambassador.js';
// Follows and blocks, and the checks other stages build on.

import { fail, json, now, dayOf } from './util.js';
import { grownSql } from './age.js';
import { requireUser } from './auth.js';
import { profileOf } from './profile.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';

/** SQL that drops rows by anyone the viewer blocked or who blocked the viewer.
 *  Binds two plain parameters, both the viewer's id. */
export function hiddenFromSql(col) {
  return `AND ${col} NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?)
          AND ${col} NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?)`;
}

export async function blockedEither(env, a, b) {
  return !!(await env.DB.prepare(
    `SELECT 1 FROM blocks WHERE (blocker_id = ?1 AND blocked_id = ?2) OR (blocker_id = ?2 AND blocked_id = ?1)`,
  ).bind(a, b).first());
}

/** Everyone who should be out of [viewerId]'s sight, both ways. */
export async function hiddenIds(env, viewerId) {
  const rows = (await env.DB.prepare(
    `SELECT blocked_id x FROM blocks WHERE blocker_id = ?1 UNION SELECT blocker_id FROM blocks WHERE blocked_id = ?1`,
  ).bind(viewerId).all()).results;
  return new Set(rows.map((r) => r.x));
}

/** Messages and collabs start only between mutual follows or crew members. */
export async function canReach(env, a, b) {
  if (a === b) return false;
  const r = await env.DB.prepare(
    `SELECT EXISTS(SELECT 1 FROM blocks WHERE (blocker_id = ?1 AND blocked_id = ?2) OR (blocker_id = ?2 AND blocked_id = ?1)) blocked,
            EXISTS(SELECT 1 FROM follows WHERE follower_id = ?1 AND followee_id = ?2) AND EXISTS(SELECT 1 FROM follows WHERE follower_id = ?2 AND followee_id = ?1) mutual,
            EXISTS(SELECT 1 FROM crew_members x JOIN crew_members y ON x.crew_id = y.crew_id WHERE x.user_id = ?1 AND y.user_id = ?2) crew`,
  ).bind(a, b).first();
  return !r.blocked && !!(r.mutual || r.crew);
}

/**
 * Somebody by their handle. Whoever is known to be under 18 isn't there for writing to, asking, inviting or giving, so that
 * is how it is unless [young] says that this only looks, blocks, takes away or is the team's.
 */
export async function userByHandle(env, handle, { young = false } = {}) {
  const u = await env.DB.prepare(`SELECT u.*, NOT ${grownSql('u')} minor FROM users u WHERE handle = ?`).bind(String(handle).replace(/^@/, '')).first();
  if (!u || u.banned || (u.minor && !young)) fail(404, 'no_user');
  return u;
}

export async function getProfile(request, env, handle) {
  const viewer = await requireUser(request, env);
  if (ambassador.named(handle) && ambassador.enabled(env)) return ambassador.profile(env, viewer);
  const u = await userByHandle(env, handle, { young: true });
  if (u.id !== viewer.id) {
    // Someone who blocked you looks like no one.
    const blockedYou = await env.DB.prepare(`SELECT 1 FROM blocks WHERE blocker_id = ? AND blocked_id = ?`).bind(u.id, viewer.id).first();
    if (blockedYou) fail(404, 'no_user');
    const t = now(env);
    await env.DB.prepare(`INSERT OR IGNORE INTO visits (user_id, visitor_id, day, created_at) VALUES (?, ?, ?, ?)`).bind(u.id, viewer.id, dayOf(t), t).run();
  }
  return json({ user: await profileOf(env, u.id, viewer.id) });
}

export async function follow(request, env, handle, on) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle, { young: true });
  if (u.id === viewer.id) fail(400, 'self');
  let r;
  if (on) {
    if (u.minor) fail(403, 'not_for_you', "You can't follow this artist");
    if (await blockedEither(env, viewer.id, u.id)) fail(403, 'blocked');
    r = await env.DB.prepare(`INSERT OR IGNORE INTO follows (follower_id, followee_id, created_at) VALUES (?, ?, ?)`)
      .bind(viewer.id, u.id, now(env)).run();
  } else {
    r = await env.DB.prepare(`DELETE FROM follows WHERE follower_id = ? AND followee_id = ?`).bind(viewer.id, u.id).run();
  }
  if (r.meta.changes > 0) {
    await runAll(env, [on && notice(env, { to: u.id, key: `follow:${viewer.id}`, kind: 'follow', actor: viewer.id })]);
  }
  return json({ ok: true });
}

/** A block cuts both follows and hides each from the other everywhere. */
export async function block(request, env, handle, on) {
  const viewer = await requireUser(request, env);
  if (ambassador.named(handle) && ambassador.enabled(env)) {
    if (on) await ambassador.profile(env, viewer);
    await (on ? env.DB.prepare('INSERT OR IGNORE INTO blocks(blocker_id,blocked_id,created_at) VALUES (?,?,?)').bind(viewer.id, ambassador.bot.id, now(env))
      : env.DB.prepare('DELETE FROM blocks WHERE blocker_id=? AND blocked_id=?').bind(viewer.id, ambassador.bot.id)).run();
    return json({ ok:true });
  }
  const u = await userByHandle(env, handle, { young: true });
  if (u.id === viewer.id) fail(400, 'self');
  if (on) {
    await env.DB.batch([
      env.DB.prepare(`DELETE FROM follows WHERE follower_id = ? AND followee_id = ?`).bind(viewer.id, u.id),
      env.DB.prepare(`DELETE FROM follows WHERE follower_id = ? AND followee_id = ?`).bind(u.id, viewer.id),
      env.DB.prepare(`INSERT OR IGNORE INTO blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)`).bind(viewer.id, u.id, now(env)),
      // Songs made together end, and so do invites to one. Nobody is in them any more; the files go after their month.
      env.DB.prepare(`UPDATE collabs SET status = CASE status WHEN 'open' THEN 'done' ELSE 'declined' END, updated_at = ?3
                       WHERE status IN ('open', 'asked') AND ((owner_id = ?1 AND partner_id = ?2) OR (owner_id = ?2 AND partner_id = ?1))`).bind(viewer.id, u.id, now(env)),
      // Nor does anyone put the other on a song.
      env.DB.prepare(`DELETE FROM feat_asks WHERE (user_id = ?1 AND by_id = ?2) OR (user_id = ?2 AND by_id = ?1)`).bind(viewer.id, u.id),
      // A message still waiting for a yes goes with it.
      env.DB.prepare(`DELETE FROM dm_threads WHERE request = 1 AND ((user_id = ?1 AND other_id = ?2) OR (user_id = ?2 AND other_id = ?1))`).bind(viewer.id, u.id),
    ]);
  } else {
    await env.DB.prepare(`DELETE FROM blocks WHERE blocker_id = ? AND blocked_id = ?`).bind(viewer.id, u.id).run();
  }
  return json({ ok: true });
}

/** People from rows read with [personCols] under "u", saying whether [viewerId] follows each. */
export async function withFollowing(env, rows, viewerId) {
  const t = now(env);
  const people = rows.map((r) => person(r, 'u', t));
  if (!people.length) return people;
  const mine = new Set();
  for (let i = 0; i < people.length; i += 90) {
    const some = people.slice(i, i + 90);
    const got = (await env.DB.prepare(`SELECT followee_id x FROM follows WHERE follower_id = ? AND followee_id IN (${some.map(() => '?').join(', ')})`)
      .bind(viewerId, ...some.map((p) => p.id)).all()).results;
    for (const g of got) mine.add(g.x);
  }
  return people.map((p) => ({ ...p, youFollow: mine.has(p.id), you: p.id === viewerId }));
}

export async function listFollows(request, env, handle, which) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle, { young: true });
  const sql = which === 'followers'
    ? `SELECT ${personCols('u', 'u')} FROM follows f JOIN users u ON u.id = f.follower_id WHERE f.followee_id = ? AND u.banned = 0`
    : `SELECT ${personCols('u', 'u')} FROM follows f JOIN users u ON u.id = f.followee_id WHERE f.follower_id = ? AND u.banned = 0`;
  const rows = (await env.DB.prepare(`${sql} ${hiddenFromSql('u.id')} ORDER BY f.created_at DESC LIMIT 200`)
    .bind(u.id, viewer.id, viewer.id).all()).results;
  return json({ users: await withFollowing(env, rows, viewer.id) });
}
