// Follows and blocks, and the checks other stages build on.

import { fail, json, now, str } from './util.js';
import { requireUser, profileOf } from './auth.js';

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

export async function mutualFollow(env, a, b) {
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM follows WHERE follower_id = ?1 AND followee_id = ?2)
          + (SELECT COUNT(*) FROM follows WHERE follower_id = ?2 AND followee_id = ?1) n`,
  ).bind(a, b).first();
  return r.n === 2;
}

export async function sameCrew(env, a, b) {
  return !!(await env.DB.prepare(
    `SELECT 1 FROM crew_members x JOIN crew_members y ON x.crew_id = y.crew_id WHERE x.user_id = ? AND y.user_id = ?`,
  ).bind(a, b).first());
}

/** Messages and collabs start only between mutual follows or crew members. */
export async function canReach(env, a, b) {
  if (a === b) return false;
  if (await blockedEither(env, a, b)) return false;
  return (await mutualFollow(env, a, b)) || (await sameCrew(env, a, b));
}

async function userByHandle(env, handle) {
  const u = await env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();
  if (!u || u.banned) fail(404, 'no_user');
  return u;
}

export async function getProfile(request, env, handle) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle);
  if (u.id !== viewer.id && (await blockedEither(env, viewer.id, u.id))) {
    // Someone who blocked you looks like no one.
    const blockedYou = await env.DB.prepare(`SELECT 1 FROM blocks WHERE blocker_id = ? AND blocked_id = ?`).bind(u.id, viewer.id).first();
    if (blockedYou) fail(404, 'no_user');
  }
  return json({ user: await profileOf(env, u.id, viewer.id) });
}

export async function follow(request, env, handle, on) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle);
  if (u.id === viewer.id) fail(400, 'self');
  if (on) {
    if (await blockedEither(env, viewer.id, u.id)) fail(403, 'blocked');
    await env.DB.prepare(`INSERT OR IGNORE INTO follows (follower_id, followee_id, created_at) VALUES (?, ?, ?)`)
      .bind(viewer.id, u.id, now(env)).run();
  } else {
    await env.DB.prepare(`DELETE FROM follows WHERE follower_id = ? AND followee_id = ?`).bind(viewer.id, u.id).run();
  }
  return json({ ok: true });
}

/** A block cuts both follows and hides each from the other everywhere. */
export async function block(request, env, handle, on) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle);
  if (u.id === viewer.id) fail(400, 'self');
  if (on) {
    await env.DB.batch([
      env.DB.prepare(`INSERT OR IGNORE INTO blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)`).bind(viewer.id, u.id, now(env)),
      env.DB.prepare(`DELETE FROM follows WHERE (follower_id = ?1 AND followee_id = ?2) OR (follower_id = ?2 AND followee_id = ?1)`).bind(viewer.id, u.id),
    ]);
  } else {
    await env.DB.prepare(`DELETE FROM blocks WHERE blocker_id = ? AND blocked_id = ?`).bind(viewer.id, u.id).run();
  }
  return json({ ok: true });
}

export async function listFollows(request, env, handle, which) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle);
  const sql = which === 'followers'
    ? `SELECT u.handle, u.display_name FROM follows f JOIN users u ON u.id = f.follower_id WHERE f.followee_id = ? AND u.banned = 0`
    : `SELECT u.handle, u.display_name FROM follows f JOIN users u ON u.id = f.followee_id WHERE f.follower_id = ? AND u.banned = 0`;
  const rows = (await env.DB.prepare(`${sql} ${hiddenFromSql('u.id')} ORDER BY f.created_at DESC LIMIT 200`)
    .bind(u.id, viewer.id, viewer.id).all()).results;
  return json({ users: rows.map((r) => ({ handle: r.handle, displayName: r.display_name })) });
}

export async function searchUsers(request, env, url) {
  const viewer = await requireUser(request, env);
  const q = str(url.searchParams.get('q') || '', { min: 1, max: 40, name: 'search' }).replace(/[%_]/g, '');
  const rows = (await env.DB.prepare(
    `SELECT handle, display_name FROM users u WHERE banned = 0 AND (handle LIKE ? OR display_name LIKE ?)
       ${hiddenFromSql('u.id')} ORDER BY handle LIMIT 30`,
  ).bind(`${q}%`, `%${q}%`, viewer.id, viewer.id).all()).results;
  return json({ users: rows.map((r) => ({ handle: r.handle, displayName: r.display_name })) });
}
