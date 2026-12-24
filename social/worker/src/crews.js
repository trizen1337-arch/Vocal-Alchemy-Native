// Stage 5: crew pages, crew pushes, and the weekly contest over a set beat.

import { fail, json, body, now, newId, randomToken, str, weekOf, HOUR, bucket, checkSiteRoom } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { RULES } from './rules.js';
import { trackView, serveObject } from './tracks.js';

const SLUG = /^[a-z0-9-]{3,24}$/i;

async function crewBySlug(env, slug) {
  const c = await env.DB.prepare(`SELECT * FROM crews WHERE slug = ?`).bind(slug).first();
  if (!c) fail(404, 'no_crew');
  return c;
}

async function membership(env, crewId, userId) {
  return env.DB.prepare(`SELECT * FROM crew_members WHERE crew_id = ? AND user_id = ?`).bind(crewId, userId).first();
}

function crewCode() {
  return randomToken(6).replace(/[-_]/g, 'Z').toUpperCase().slice(0, 8);
}

export async function createCrew(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const name = str(b.name, { min: 2, max: 40, name: 'crew name' });
  const slug = str(b.slug, { min: 3, max: 24, name: 'crew link' });
  if (!SLUG.test(slug)) fail(400, 'bad_slug', 'Letters, numbers and - only');
  const owned = (await env.DB.prepare(`SELECT COUNT(*) n FROM crews WHERE owner_id = ?`).bind(user.id).first()).n;
  if (owned >= 3) fail(409, 'crew_limit');
  if (await env.DB.prepare(`SELECT 1 FROM crews WHERE slug = ?`).bind(slug).first()) fail(409, 'slug_taken');
  const id = newId('k_');
  const t = now(env);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO crews (id, name, slug, owner_id, invite_code, created_at) VALUES (?, ?, ?, ?, ?, ?)`)
      .bind(id, name, slug, user.id, crewCode(), t),
    env.DB.prepare(`INSERT INTO crew_members (crew_id, user_id, role, joined_at) VALUES (?, ?, 'owner', ?)`).bind(id, user.id, t),
  ]);
  return getCrewJson(env, await crewBySlug(env, slug), user, 201);
}

async function getCrewJson(env, crew, viewer, status = 200) {
  const members = (await env.DB.prepare(
    `SELECT u.handle, u.display_name, m.role FROM crew_members m JOIN users u ON u.id = m.user_id
      WHERE m.crew_id = ? AND u.banned = 0 ORDER BY m.role = 'owner' DESC, m.joined_at`,
  ).bind(crew.id).all()).results;
  const mine = await membership(env, crew.id, viewer.id);
  const recent = (await env.DB.prepare(
    `SELECT t.id FROM tracks t JOIN crew_members m ON m.user_id = t.user_id AND m.crew_id = ?
      WHERE t.status = 'live' AND t.is_calibration = 0
        AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?)
        AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?)
      ORDER BY t.live_at DESC LIMIT 20`,
  ).bind(crew.id, viewer.id, viewer.id).all()).results;
  const tracks = [];
  for (const r of recent) tracks.push(await trackView(env, r.id, viewer.id));
  const t = now(env);
  const push = await env.DB.prepare(`SELECT * FROM crew_pushes WHERE crew_id = ? AND week = ?`).bind(crew.id, weekOf(t)).first();
  return json({
    crew: {
      id: crew.id,
      name: crew.name,
      slug: crew.slug,
      members: members.map((m) => ({ handle: m.handle, displayName: m.display_name, role: m.role })),
      youAreMember: !!mine,
      youOwn: crew.owner_id === viewer.id,
      inviteCode: mine ? crew.invite_code : undefined,
      pushAvailable: !push,
      pushedTrackId: push?.track_id ?? null,
    },
    tracks,
  }, status);
}

export async function getCrew(request, env, slug) {
  const user = await requireUser(request, env);
  return getCrewJson(env, await crewBySlug(env, slug), user);
}

export async function myCrews(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT c.name, c.slug, m.role, (SELECT COUNT(*) FROM crew_members x WHERE x.crew_id = c.id) members
       FROM crew_members m JOIN crews c ON c.id = m.crew_id WHERE m.user_id = ? ORDER BY m.joined_at`,
  ).bind(user.id).all()).results;
  return json({ crews: rows });
}

/** POST /v1/crews/join {code}: for people who already have an account. */
export async function joinCrew(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const code = str(b.code, { min: 4, max: 16, name: 'code' }).toUpperCase();
  const crew = await env.DB.prepare(`SELECT * FROM crews WHERE invite_code = ?`).bind(code).first();
  if (!crew) fail(404, 'bad_code');
  await env.DB.prepare(`INSERT OR IGNORE INTO crew_members (crew_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`)
    .bind(crew.id, user.id, now(env)).run();
  return getCrewJson(env, crew, user);
}

export async function leaveCrew(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (crew.owner_id === user.id) fail(409, 'owner_stays', 'Hand the crew over or delete it first');
  await env.DB.prepare(`DELETE FROM crew_members WHERE crew_id = ? AND user_id = ?`).bind(crew.id, user.id).run();
  return json({ ok: true });
}

export async function removeMember(request, env, slug, handle) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (crew.owner_id !== user.id) fail(403, 'owner_only');
  const u = await env.DB.prepare(`SELECT id FROM users WHERE handle = ?`).bind(handle).first();
  if (!u || u.id === user.id) fail(400, 'bad_member');
  await env.DB.prepare(`DELETE FROM crew_members WHERE crew_id = ? AND user_id = ?`).bind(crew.id, u.id).run();
  return json({ ok: true });
}

/** POST /v1/crews/:slug/invites: a sign-up code that also puts the new account in the crew. */
export async function crewSignupInvite(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (!(await membership(env, crew.id, user.id))) fail(403, 'members_only');
  const code = crewCode();
  await env.DB.prepare(`INSERT INTO invites (code, created_by, uses_left, created_at) VALUES (?, ?, 5, ?)`)
    .bind(code, `crew:${crew.id}`, now(env)).run();
  return json({ code, uses: 5 }, 201);
}

/** POST /v1/crews/:slug/push {trackId}: one crew push a week, for a member's track. */
export async function crewPush(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await crewBySlug(env, slug);
  if (!(await membership(env, crew.id, user.id))) fail(403, 'members_only');
  const b = await body(request);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ? AND status = 'live'`).bind(String(b.trackId || '')).first();
  if (!track || !(await membership(env, crew.id, track.user_id))) fail(404, 'no_track');
  const t = now(env);
  const r = await env.DB.prepare(
    `INSERT OR IGNORE INTO crew_pushes (crew_id, week, track_id, by_user, starts_at, ends_at) VALUES (?, ?, ?, ?, ?, ?)`,
  ).bind(crew.id, weekOf(t), track.id, user.id, t, t + RULES.pushHours * HOUR).run();
  if (!r.meta.changes) fail(409, 'push_used', 'The crew push for this week is used');
  return json({ ok: true }, 201);
}

// Contests -----------------------------------------------------------------

/** POST /v1/admin/contests {title, rules, prize, startsAt, endsAt, beatCleared} */
export async function createContest(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  // Only beats the producer has cleared for the contest.
  if (b.beatCleared !== true) fail(400, 'beat_not_cleared', 'Confirm the producer cleared this beat');
  const title = str(b.title, { min: 3, max: 80, name: 'title' });
  const startsAt = Number(b.startsAt);
  const endsAt = Number(b.endsAt);
  if (!(startsAt > 0 && endsAt > startsAt)) fail(400, 'bad_dates');
  const id = newId('x_');
  await env.DB.prepare(
    `INSERT INTO contests (id, title, rules, prize, beat_key, beat_cleared, starts_at, ends_at, created_by, created_at)
     VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?)`,
  ).bind(id, title, b.rules ? String(b.rules).slice(0, 2000) : '', b.prize ? String(b.prize).slice(0, 200) : '',
    `contests/${id}/beat`, startsAt, endsAt, admin.id, now(env)).run();
  return json({ id, beatUpload: `/v1/admin/contests/${id}/beat` }, 201);
}

export async function uploadBeat(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const c = await env.DB.prepare(`SELECT * FROM contests WHERE id = ?`).bind(id).first();
  if (!c) fail(404, 'no_contest');
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (!bytes.length || bytes.length > RULES.maxCollabFileBytes) fail(413, 'bad_size');
  await checkSiteRoom(env, bytes.length, RULES.siteStorageBytes);
  await bucket(env).put(c.beat_key, bytes, { httpMetadata: { contentType: request.headers.get('content-type') || 'audio/ogg' } });
  return json({ ok: true });
}

function contestView(c, t) {
  return {
    id: c.id, title: c.title, rules: c.rules, prize: c.prize, startsAt: c.starts_at, endsAt: c.ends_at,
    open: c.starts_at <= t && t < c.ends_at, beat: `/v1/contests/${c.id}/beat`,
  };
}

export async function listContests(request, env) {
  await requireUser(request, env);
  const t = now(env);
  const rows = (await env.DB.prepare(`SELECT * FROM contests WHERE ends_at > ? ORDER BY starts_at LIMIT 20`).bind(t - 14 * 24 * HOUR).all()).results;
  return json({ contests: rows.map((c) => contestView(c, t)) });
}

/** Contest standings: judged ratings of the entries, only those given while it ran. */
export async function getContest(request, env, id) {
  const viewer = await requireUser(request, env);
  const c = await env.DB.prepare(`SELECT * FROM contests WHERE id = ?`).bind(id).first();
  if (!c) fail(404, 'no_contest');
  const rows = (await env.DB.prepare(
    `SELECT t.id,
            COALESCE((SELECT SUM(score * weight) FROM judgments j WHERE j.track_id = t.id AND j.calibration = 0 AND j.created_at < ?2), 0) sw,
            COALESCE((SELECT SUM(weight) FROM judgments j WHERE j.track_id = t.id AND j.calibration = 0 AND j.created_at < ?2), 0) w
       FROM tracks t WHERE t.contest_id = ?1 AND t.status = 'live'`,
  ).bind(id, c.ends_at).all()).results;
  const ranked = rows.map((r) => ({ id: r.id, rating: (r.sw + 15) / (r.w + 3) })).sort((a, b) => b.rating - a.rating);
  const entries = [];
  for (let i = 0; i < ranked.length; i++) {
    entries.push({ rank: i + 1, rating: Math.round(ranked[i].rating * 10) / 10, track: await trackView(env, ranked[i].id, viewer.id) });
  }
  return json({ contest: contestView(c, now(env)), entries });
}

export async function contestBeat(request, env, id) {
  await requireUser(request, env);
  const c = await env.DB.prepare(`SELECT * FROM contests WHERE id = ?`).bind(id).first();
  if (!c) fail(404, 'no_contest');
  return serveObject(request, env, c.beat_key);
}

/** POST /v1/contests/:id/enter {trackId}: one entry each, made while it runs. Free to enter. */
export async function enterContest(request, env, id) {
  const user = await requireUser(request, env);
  const c = await env.DB.prepare(`SELECT * FROM contests WHERE id = ?`).bind(id).first();
  if (!c) fail(404, 'no_contest');
  const t = now(env);
  if (!(c.starts_at <= t && t < c.ends_at)) fail(409, 'contest_closed');
  const b = await body(request);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(String(b.trackId || '')).first();
  if (!track || track.user_id !== user.id || track.status !== 'live') fail(404, 'no_track');
  if (track.created_at < c.starts_at) fail(409, 'made_before_contest', 'Enter a song made for this contest');
  if (await env.DB.prepare(`SELECT 1 FROM tracks WHERE contest_id = ? AND user_id = ?`).bind(id, user.id).first()) {
    fail(409, 'already_entered');
  }
  await env.DB.prepare(`UPDATE tracks SET contest_id = ? WHERE id = ?`).bind(id, track.id).run();
  return json({ ok: true }, 201);
}
