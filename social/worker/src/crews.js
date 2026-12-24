// Stage 5: crews. A page with a face, people with names of their own, ways
// in (open, by asking, or by code), one push into Hot a week, and a place in
// the weekly clash.

import { fail, json, body, now, newId, str, bump, weekOf, forget, HOUR, DAY } from './util.js';
import { requireUser, shortCode } from './auth.js';
import { RULES } from './rules.js';
import { trackViews, beatViews, person, personCols, imagePath } from './views.js';
import { hiddenIds, userByHandle, withFollowing } from './graph.js';
import { notice, runAll } from './notices.js';
import { setPicture, dropPicture } from './media.js';
import { crewRoomJoin, crewRoomLeave } from './rooms.js';
import { ranking } from './top.js';

const SLUG = /^[a-z0-9-]{3,24}$/i;
const JOINING = ['open', 'ask', 'code'];

export async function crewBySlug(env, slug) {
  const c = await env.DB.prepare(`SELECT * FROM crews WHERE slug = ? AND status = 'live'`).bind(slug).first();
  if (!c) fail(404, 'no_crew');
  return c;
}

const membership = (env, crewId, userId) =>
  env.DB.prepare(`SELECT * FROM crew_members WHERE crew_id = ? AND user_id = ?`).bind(crewId, userId).first();

/** The crew, if [user] runs it: its owner or a mod. */
async function managed(env, user, slug, ownerOnly = false) {
  const crew = await crewBySlug(env, slug);
  const m = await membership(env, crew.id, user.id);
  if (!m || (ownerOnly ? m.role !== 'owner' : m.role === 'member')) fail(403, ownerOnly ? 'owner_only' : 'not_manager', ownerOnly ? 'Only the crew’s owner can do that' : 'Only the crew’s owner and mods can do that');
  return { crew, role: m.role };
}

const joining = (v) => (JOINING.includes(v) ? v : fail(400, 'bad_field'));

/** POST /v1/crews {name, slug, about?, joining?, hiring?} */
export async function createCrew(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const name = str(b.name, { min: 2, max: 40, name: 'crew name' });
  const slug = str(b.slug, { min: 3, max: 24, name: 'crew link' });
  if (!SLUG.test(slug)) fail(400, 'bad_slug', 'Letters, numbers and - only');
  const owned = (await env.DB.prepare(`SELECT COUNT(*) n FROM crews WHERE owner_id = ? AND status = 'live'`).bind(user.id).first()).n;
  if (owned >= RULES.crewsOwned) fail(409, 'crew_limit', `You can run ${RULES.crewsOwned} crews at a time`);
  if (await env.DB.prepare(`SELECT 1 FROM crews WHERE slug = ?`).bind(slug).first()) fail(409, 'slug_taken', 'A crew already has that link');
  const id = newId('k_');
  const t = now(env);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO crews (id, name, slug, owner_id, invite_code, created_at, about, joining, hiring, members_n) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1)`)
      .bind(id, name, slug, user.id, shortCode(8), t, b.about ? str(b.about, { max: 300, name: 'about' }) : '', b.joining ? joining(b.joining) : 'ask', b.hiring === true ? 1 : 0),
    env.DB.prepare(`INSERT INTO crew_members (crew_id, user_id, role, joined_at) VALUES (?, ?, 'owner', ?)`).bind(id, user.id, t),
  ]);
  return crewJson(env, slug, user, 201);
}

async function crewJson(env, slug, viewer, status = 200) {
  const crew = await crewBySlug(env, slug);
  const t = now(env);
  const [members, sums, wins, recent, beats, asked, push] = (await env.DB.batch([
    env.DB.prepare(
      `SELECT ${personCols('u', 'u')}, u.city, u.crowns, u.last_active, u.hide_online, m.role, m.title,
              (SELECT COALESCE(SUM(plays_n), 0) FROM tracks t WHERE t.user_id = u.id AND t.status = 'live') plays
         FROM crew_members m JOIN users u ON u.id = m.user_id WHERE m.crew_id = ? AND u.banned = 0
        ORDER BY m.role = 'owner' DESC, m.role = 'mod' DESC, m.joined_at LIMIT 200`,
    ).bind(crew.id),
    env.DB.prepare(
      `SELECT COUNT(*) songs, COALESCE(SUM(t.plays_n), 0) plays, COALESCE(SUM(t.likes_n), 0) likes FROM tracks t JOIN crew_members m ON m.user_id = t.user_id AND m.crew_id = ?
        WHERE t.status = 'live' AND t.kind = 'song' AND t.battle_only = 0`,
    ).bind(crew.id),
    env.DB.prepare(
      `SELECT (SELECT COUNT(*) FROM battles b JOIN crew_members m ON m.user_id = b.winner_id AND m.crew_id = ?1 WHERE b.status = 'done') battles,
              (SELECT COUNT(DISTINCT ref) FROM crown_ledger l JOIN crew_members m ON m.user_id = l.user_id AND m.crew_id = ?1 WHERE l.reason = 'clash') clashes`,
    ).bind(crew.id),
    env.DB.prepare(
      `SELECT t.id FROM tracks t JOIN crew_members m ON m.user_id = t.user_id AND m.crew_id = ?1 WHERE t.status = 'live' AND t.is_calibration = 0 AND t.battle_only = 0
          AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?2) AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?2)
        ORDER BY t.live_at DESC LIMIT 30`,
    ).bind(crew.id, viewer.id),
    env.DB.prepare(`SELECT b.id FROM beats b JOIN crew_members m ON m.user_id = b.user_id AND m.crew_id = ? WHERE b.status = 'live' ORDER BY b.live_at DESC LIMIT 30`).bind(crew.id),
    env.DB.prepare(`SELECT (SELECT COUNT(*) FROM crew_requests WHERE crew_id = ?1) n, EXISTS(SELECT 1 FROM crew_requests WHERE crew_id = ?1 AND user_id = ?2) yours`).bind(crew.id, viewer.id),
    env.DB.prepare(`SELECT track_id, ends_at FROM crew_pushes WHERE crew_id = ? AND week = ?`).bind(crew.id, weekOf(t)),
  ])).map((r) => r.results);
  const mine = members.find((m) => m.u_id === viewer.id);
  const manages = !!mine && mine.role !== 'member';
  const faces = await withFollowing(env, members, viewer.id);
  const people = members.map((m, i) => ({
    ...faces[i], role: m.role, title: m.title, city: m.city, crowns: m.crowns, plays: m.plays,
    online: !m.hide_online && m.last_active > t - RULES.onlineMs,
  }));
  const [crews, artists] = [await ranking(env, 'crews', weekOf(t)), await ranking(env, 'artists', weekOf(t))];
  const place = crews.findIndex((c) => c.id === crew.id);
  const hottest = artists.find((a) => people.some((p) => p.id === a.id));
  const star = [...people].sort((a, b) => b.plays - a.plays)[0];
  return json({
    crew: {
      id: crew.id,
      name: crew.name,
      slug: crew.slug,
      about: crew.about,
      picture: imagePath(crew.picture),
      banner: imagePath(crew.banner),
      since: crew.created_at,
      joining: crew.joining,
      hiring: !!crew.hiring,
      members: people,
      membersMax: RULES.crewMax,
      power: place >= 0 ? Math.round(crews[place].s) : 0, // this week's clash points
      rank: place >= 0 ? place + 1 : null,
      songs: sums[0].songs,
      plays: sums[0].plays,
      likes: sums[0].likes,
      battlesWon: wins[0].battles,
      clashesWon: wins[0].clashes,
      hottest: hottest ? people.find((p) => p.id === hottest.id) : null,
      star: star?.plays > 0 ? star : null,
      youAreMember: !!mine,
      yourRole: mine?.role ?? null,
      youOwn: crew.owner_id === viewer.id,
      youAsked: !!asked[0].yours,
      requests: manages ? asked[0].n : 0,
      inviteCode: mine ? crew.invite_code : undefined,
      pushAvailable: !push.length,
      pushedTrackId: push[0]?.track_id ?? null,
    },
    tracks: await trackViews(env, recent.map((r) => r.id), viewer.id),
    beats: await beatViews(env, beats.map((r) => r.id), viewer.id),
  }, status);
}

export async function getCrew(request, env, slug) {
  return crewJson(env, slug, await requireUser(request, env));
}

const card = (r) => ({
  name: r.name, slug: r.slug, about: r.about, picture: imagePath(r.picture), hiring: !!r.hiring, joining: r.joining, members: r.members_n, role: r.role ?? null,
});

export async function myCrews(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT c.*, m.role FROM crew_members m JOIN crews c ON c.id = m.crew_id AND c.status = 'live' WHERE m.user_id = ? ORDER BY m.joined_at`,
  ).bind(user.id).all()).results;
  return json({ crews: rows.map(card) });
}

/** GET /v1/crew-list?q=&hiring=1 : every crew, the ones looking for people and the biggest first. */
export async function listCrews(request, env, url) {
  const user = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').trim().toLowerCase().slice(0, 60);
  const rows = (await env.DB.prepare(
    `SELECT c.*, m.role FROM crews c LEFT JOIN crew_members m ON m.crew_id = c.id AND m.user_id = ?1
      WHERE c.status = 'live' AND (?2 = '' OR instr(lower(c.name), ?2) > 0 OR instr(lower(c.about), ?2) > 0) ${url.searchParams.get('hiring') === '1' ? 'AND c.hiring = 1' : ''}
      ORDER BY c.hiring DESC, c.members_n DESC, c.created_at LIMIT 60`,
  ).bind(user.id, q).all()).results;
  return json({ crews: rows.map(card) });
}

// Coming and going ---------------------------------------------------------

/** Puts someone in, if there is room. */
async function admit(env, crew, userId) {
  const t = now(env);
  // Counted in the same statement, so two yeses can't both take the last place.
  const r = await env.DB.prepare(
    `INSERT OR IGNORE INTO crew_members (crew_id, user_id, role, joined_at) SELECT ?1, ?2, 'member', ?3 WHERE (SELECT COUNT(*) FROM crew_members WHERE crew_id = ?1) < ?4`,
  ).bind(crew.id, userId, t, RULES.crewMax).run();
  if (!r.meta.changes) {
    if (await membership(env, crew.id, userId)) return false;
    fail(409, 'crew_full', 'This crew is full');
  }
  await runAll(env, [
    bump(env, 'crews', 'members_n', crew.id),
    env.DB.prepare(`DELETE FROM crew_requests WHERE crew_id = ? AND user_id = ?`).bind(crew.id, userId),
    ...crewRoomJoin(env, crew.id, userId, t),
  ]);
  return true;
}

async function letGo(env, crew, userId) {
  const r = await env.DB.prepare(`DELETE FROM crew_members WHERE crew_id = ? AND user_id = ? AND role != 'owner'`).bind(crew.id, userId).run();
  if (r.meta.changes) await runAll(env, [bump(env, 'crews', 'members_n', crew.id, -1), ...crewRoomLeave(env, crew.id, userId)]);
}

/** POST /v1/crews/join {code} */
export async function joinCrew(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const code = str(b.code, { min: 4, max: 16, name: 'code' }).toUpperCase();
  const crew = await env.DB.prepare(`SELECT * FROM crews WHERE invite_code = ? AND status = 'live'`).bind(code).first();
  if (!crew) fail(404, 'bad_code', "That code doesn't open a crew");
  if (await admit(env, crew, user.id)) await runAll(env, [notice(env, { to: crew.owner_id, key: `crewjoin:${crew.id}:${user.id}`, kind: 'crew_joined', actor: user.id, ref: crew.slug, body: crew.name })]);
  return crewJson(env, crew.slug, user);
}

/** POST /v1/crews/:slug/request {note?}: in at once if the crew is open, otherwise the owner and mods are asked. */
export async function requestCrew(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (await membership(env, crew.id, user.id)) return crewJson(env, slug, user);
  const hidden = await hiddenIds(env, user.id);
  if (hidden.has(crew.owner_id)) fail(404, 'no_crew');
  if (crew.joining === 'open') {
    await admit(env, crew, user.id);
    await runAll(env, [notice(env, { to: crew.owner_id, key: `crewjoin:${crew.id}:${user.id}`, kind: 'crew_joined', actor: user.id, ref: crew.slug, body: crew.name })]);
    return crewJson(env, slug, user);
  }
  if (crew.joining === 'code') fail(403, 'code_only', 'This crew only lets people in with its code');
  const b = await body(request);
  const note = b.note ? str(b.note, { max: 200, name: 'note' }) : '';
  const managers = (await env.DB.prepare(`SELECT user_id FROM crew_members WHERE crew_id = ? AND role != 'member'`).bind(crew.id).all()).results;
  await runAll(env, [
    env.DB.prepare(`INSERT OR REPLACE INTO crew_requests (crew_id, user_id, note, created_at) VALUES (?, ?, ?, ?)`).bind(crew.id, user.id, note, now(env)),
    ...managers.map((m) => notice(env, { to: m.user_id, key: `crewask:${crew.id}:${user.id}`, kind: 'crew_ask', actor: user.id, ref: crew.slug, body: note })),
  ]);
  return crewJson(env, slug, user);
}

export async function dropRequest(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM crew_requests WHERE crew_id = ? AND user_id = ?`).bind(crew.id, user.id),
    env.DB.prepare(`DELETE FROM notices WHERE key = ?`).bind(`crewask:${crew.id}:${user.id}`),
  ]);
  return json({ ok: true });
}

export async function listRequests(request, env, slug) {
  const user = await requireUser(request, env);
  const { crew } = await managed(env, user, slug);
  const rows = (await env.DB.prepare(
    `SELECT ${personCols('u', 'u')}, r.note, r.created_at FROM crew_requests r JOIN users u ON u.id = r.user_id AND u.banned = 0 WHERE r.crew_id = ? ORDER BY r.created_at LIMIT 100`,
  ).bind(crew.id).all()).results;
  return json({ requests: rows.map((r) => ({ who: person(r, 'u', now(env)), note: r.note, at: r.created_at })) });
}

/** POST /v1/crews/:slug/requests/:handle {yes} */
export async function answerRequest(request, env, slug, handle) {
  const user = await requireUser(request, env);
  const { crew } = await managed(env, user, slug);
  const u = await userByHandle(env, handle);
  if (!(await env.DB.prepare(`SELECT 1 FROM crew_requests WHERE crew_id = ? AND user_id = ?`).bind(crew.id, u.id).first())) fail(404, 'no_request');
  const yes = (await body(request)).yes !== false;
  if (yes) await admit(env, crew, u.id);
  await runAll(env, [
    env.DB.prepare(`DELETE FROM crew_requests WHERE crew_id = ? AND user_id = ?`).bind(crew.id, u.id),
    env.DB.prepare(`DELETE FROM notices WHERE key = ?`).bind(`crewask:${crew.id}:${u.id}`),
    yes && notice(env, { to: u.id, key: `crewin:${crew.id}`, kind: 'crew_in', actor: user.id, ref: crew.slug, body: crew.name }),
  ]);
  return crewJson(env, slug, user);
}

export async function leaveCrew(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (crew.owner_id === user.id) fail(409, 'owner_stays', 'Hand the crew over or close it first');
  await letGo(env, crew, user.id);
  return json({ ok: true });
}

export async function removeMember(request, env, slug, handle) {
  const user = await requireUser(request, env);
  const { crew, role } = await managed(env, user, slug);
  const u = await userByHandle(env, handle);
  const m = await membership(env, crew.id, u.id);
  if (!m || u.id === user.id || m.role === 'owner' || (m.role === 'mod' && role !== 'owner')) fail(400, 'bad_member');
  await letGo(env, crew, u.id);
  return json({ ok: true });
}

/** POST /v1/crews/:slug/members/:handle {role?: member|mod|owner, title?}: names, helpers, and handing the crew over. */
export async function editMember(request, env, slug, handle) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const { crew, role } = await managed(env, user, slug, b.role !== undefined);
  const u = await userByHandle(env, handle);
  const m = await membership(env, crew.id, u.id);
  if (!m) fail(404, 'not_member');
  if (b.title !== undefined) {
    if (m.role === 'owner' && role !== 'owner') fail(403, 'owner_only');
    await env.DB.prepare(`UPDATE crew_members SET title = ? WHERE crew_id = ? AND user_id = ?`).bind(str(b.title, { max: 24, name: 'name tag' }), crew.id, u.id).run();
  }
  if (b.role === 'owner' && u.id !== user.id) {
    await runAll(env, [
      env.DB.prepare(`UPDATE crews SET owner_id = ? WHERE id = ?`).bind(u.id, crew.id),
      env.DB.prepare(`UPDATE crew_members SET role = CASE user_id WHEN ?1 THEN 'owner' ELSE 'mod' END WHERE crew_id = ?2 AND user_id IN (?1, ?3)`).bind(u.id, crew.id, user.id),
      env.DB.prepare(`UPDATE rooms SET owner_id = ? WHERE crew_id = ?`).bind(u.id, crew.id),
      notice(env, { to: u.id, key: `crewown:${crew.id}`, kind: 'crew_owner', actor: user.id, ref: crew.slug, body: crew.name }),
    ]);
  } else if (['member', 'mod'].includes(b.role) && m.role !== 'owner') {
    await env.DB.prepare(`UPDATE crew_members SET role = ? WHERE crew_id = ? AND user_id = ?`).bind(b.role, crew.id, u.id).run();
  } else if (b.role !== undefined) fail(400, 'bad_role');
  return crewJson(env, slug, user);
}

// The page -----------------------------------------------------------------

/** PATCH /v1/crews/:slug {name?, about?, joining?, hiring?, newCode?} */
export async function editCrew(request, env, slug) {
  const user = await requireUser(request, env);
  const { crew } = await managed(env, user, slug);
  const b = await body(request);
  const name = b.name !== undefined ? str(b.name, { min: 2, max: 40, name: 'crew name' }) : crew.name;
  await env.DB.batch([
    env.DB.prepare(`UPDATE crews SET name = ?, about = ?, joining = ?, hiring = ?, invite_code = ? WHERE id = ?`).bind(
      name,
      b.about !== undefined ? str(b.about, { max: 300, name: 'about' }) : crew.about,
      b.joining !== undefined ? joining(b.joining) : crew.joining,
      b.hiring !== undefined ? (b.hiring === true ? 1 : 0) : crew.hiring,
      b.newCode === true ? shortCode(8) : crew.invite_code,
      crew.id,
    ),
    env.DB.prepare(`UPDATE rooms SET name = ? WHERE crew_id = ?`).bind(name, crew.id),
  ]);
  return crewJson(env, slug, user);
}

export async function crewPicture(request, env, slug, which, on) {
  const user = await requireUser(request, env);
  const { crew } = await managed(env, user, slug);
  const pic = await setPicture(request, env, user, { kind: 'crew', table: 'crews', column: which, id: crew.id, old: crew[which], on });
  if (which === 'picture') await env.DB.prepare(`UPDATE rooms SET picture = ? WHERE crew_id = ?`).bind(pic, crew.id).run();
  return crewJson(env, slug, user);
}

/** DELETE /v1/crews/:slug: the owner closes it, chat and all. */
export async function closeCrew(request, env, slug) {
  const user = await requireUser(request, env);
  const { crew } = await managed(env, user, slug, true);
  await dropPicture(env, crew.picture);
  await dropPicture(env, crew.banner);
  await env.DB.batch([
    // The link goes free with the crew.
    env.DB.prepare(`UPDATE crews SET status = 'removed', slug = ?, invite_code = ?, picture = NULL, banner = NULL WHERE id = ?`).bind(`gone-${crew.id}`, `GONE${crew.id}`, crew.id),
    env.DB.prepare(`DELETE FROM crew_members WHERE crew_id = ?`).bind(crew.id),
    env.DB.prepare(`DELETE FROM crew_requests WHERE crew_id = ?`).bind(crew.id),
    env.DB.prepare(`UPDATE rooms SET status = 'removed' WHERE crew_id = ?`).bind(crew.id),
    env.DB.prepare(`DELETE FROM invites WHERE created_by = ?`).bind(`crew:${crew.id}`),
  ]);
  return json({ ok: true });
}

/** POST /v1/crews/:slug/invites: a sign-up code that also puts the new account in the crew. */
export async function crewSignupInvite(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (!(await membership(env, crew.id, user.id))) fail(403, 'members_only');
  const t = now(env);
  const open = (await env.DB.prepare(`SELECT COUNT(*) n FROM invites WHERE created_by = ? AND uses_left > 0 AND created_at > ?`)
    .bind(`crew:${crew.id}`, t - RULES.inviteDays * DAY).first()).n;
  if (open >= RULES.invitesOpen) fail(429, 'invite_limit', `The crew has ${RULES.invitesOpen} invites out that nobody has used yet`);
  const code = shortCode(8);
  await env.DB.prepare(`INSERT INTO invites (code, created_by, uses_left, created_at) VALUES (?, ?, 5, ?)`).bind(code, `crew:${crew.id}`, t).run();
  return json({ code, uses: 5 }, 201);
}

/** POST /v1/crews/:slug/push {trackId}: one crew push a week, for a member's track. */
export async function crewPush(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (!(await membership(env, crew.id, user.id))) fail(403, 'members_only');
  const b = await body(request);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ? AND status = 'live' AND kind = 'song' AND battle_only = 0`).bind(String(b.trackId || '')).first();
  if (!track || !(await membership(env, crew.id, track.user_id))) fail(404, 'no_track');
  const t = now(env);
  const r = await env.DB.prepare(
    `INSERT OR IGNORE INTO crew_pushes (crew_id, week, track_id, by_user, starts_at, ends_at) VALUES (?, ?, ?, ?, ?, ?)`,
  ).bind(crew.id, weekOf(t), track.id, user.id, t, t + RULES.pushHours * HOUR).run();
  if (!r.meta.changes) fail(409, 'push_used', 'The crew push for this week is used');
  await runAll(env, [
    forget(env, 'hot'),
    notice(env, { to: track.user_id, key: `crewpush:${track.id}`, kind: 'crew_push', actor: user.id, track: track.id, ref: crew.slug, body: crew.name }),
  ]);
  return json({ ok: true }, 201);
}
