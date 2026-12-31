// Contests: a beat, a deadline, and judges who don't know who they're
// hearing. Free to enter. The results stay up once it is over.

import { fail, json, body, now, newId, str, HOUR, dayOf, forget } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { logged } from './team.js';
import { RULES } from './rules.js';
import { serveObject } from './tracks.js';
import { trackViews, imagePath } from './views.js';
import { setPicture, dropPicture } from './media.js';
import { store, incoming, drop } from './storage.js';
import { notice, runAll } from './notices.js';
import { crown, prize } from './rewards.js';
import { hiddenIds } from './graph.js';

async function contestRow(env, id) {
  const c = await env.DB.prepare(`SELECT * FROM contests WHERE id = ? AND status = 'live'`).bind(id).first();
  if (!c) fail(404, 'no_contest');
  return c;
}

/** Credits for the first places: what this contest says, or the usual. */
const prizesOf = (c) => (c.credits ? c.credits.split(',').map(Number) : RULES.prizes.contest);
/** What whoever makes a contest typed: up to three numbers, biggest first, or nothing for the usual. */
function creditsFrom(v) {
  if (v === undefined || v === null || v === '') return '';
  const list = Array.isArray(v) ? v.map(Number) : [];
  if (list.length < 1 || list.length > 3 || list.some((n, i) => !Number.isInteger(n) || n < 0 || n > 1000 || n > (list[i - 1] ?? 1000))) {
    fail(400, 'bad_credits', 'Credits are up to three whole numbers to 1000, the first place the most');
  }
  return list.join(',');
}

export function contestView(c, t) {
  return {
    id: c.id, title: c.title, rules: c.rules, prize: c.prize, startsAt: c.starts_at, endsAt: c.ends_at,
    open: c.starts_at <= t && t < c.ends_at, beat: `/v1/contests/${c.id}/beat`, beatTitle: c.beat_title, bpm: c.bpm,
    banner: imagePath(c.banner), entries: c.entries ?? undefined, crowns: RULES.crowns.contest,
    credits: prizesOf(c), entryCredits: RULES.prizes.contestEntry,
  };
}

const dates = (b, was) => {
  const startsAt = Number(b.startsAt ?? was?.starts_at);
  const endsAt = Number(b.endsAt ?? was?.ends_at);
  if (!(startsAt > 0 && endsAt > startsAt)) fail(400, 'bad_dates', 'It has to end after it starts');
  return [startsAt, endsAt];
};
const words = (v, max) => (v ? String(v).trim().slice(0, max) : '');
const beatsPerMinute = (v) => (Number(v) >= 40 && Number(v) <= 240 ? Number(v) : null);

/** POST /v1/admin/contests {title, rules, prize, credits?: [100, 60, 30], startsAt, endsAt, beatCleared, beatTitle?, bpm?} */
export async function createContest(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  // Only beats the producer has cleared for the contest.
  if (b.beatCleared !== true) fail(400, 'beat_not_cleared', 'Confirm the producer cleared this beat');
  const title = str(b.title, { min: 3, max: 80, name: 'title' });
  const [startsAt, endsAt] = dates(b);
  const id = newId('x_');
  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO contests (id, title, rules, prize, beat_key, beat_cleared, starts_at, ends_at, created_by, created_at, beat_title, bpm, credits)
       VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(id, title, words(b.rules, 2000), words(b.prize, 200), '', startsAt, endsAt, admin.id, now(env), words(b.beatTitle, 80), beatsPerMinute(b.bpm), creditsFrom(b.credits)),
    logged(env, admin, 'contest', 'contest', id),
    forget(env, 'discover'),
  ]);
  return json({ id, beatUpload: `/v1/admin/contests/${id}/beat` }, 201);
}

/** PATCH and DELETE /v1/admin/contests/:id */
export async function editContest(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const c = await contestRow(env, id);
  const b = await body(request);
  const [startsAt, endsAt] = dates(b, c);
  if (c.settled_at) fail(409, 'contest_closed', 'This contest is over');
  await env.DB.batch([
    env.DB.prepare(`UPDATE contests SET title = ?, rules = ?, prize = ?, starts_at = ?, ends_at = ?, beat_title = ?, bpm = ?, credits = ? WHERE id = ?`).bind(
      b.title !== undefined ? str(b.title, { min: 3, max: 80, name: 'title' }) : c.title,
      b.rules !== undefined ? words(b.rules, 2000) : c.rules, b.prize !== undefined ? words(b.prize, 200) : c.prize,
      startsAt, endsAt, b.beatTitle !== undefined ? words(b.beatTitle, 80) : c.beat_title, b.bpm !== undefined ? beatsPerMinute(b.bpm) : c.bpm, b.credits !== undefined ? creditsFrom(b.credits) : c.credits, id,
    ),
    logged(env, admin, 'edit_contest', 'contest', id),
    forget(env, 'discover'),
  ]);
  return json({ contest: contestView(await contestRow(env, id), now(env)) });
}

export async function deleteContest(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const c = await contestRow(env, id);
  await drop(env, [c.beat_key]);
  await dropPicture(env, c.banner);
  await env.DB.batch([
    env.DB.prepare(`UPDATE contests SET status = 'removed', banner = NULL WHERE id = ?`).bind(id),
    env.DB.prepare(`UPDATE tracks SET contest_id = NULL WHERE contest_id = ?`).bind(id),
    logged(env, admin, 'uncontest', 'contest', id),
    forget(env, 'discover'),
  ]);
  return json({ ok: true });
}

export async function contestBanner(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const c = await contestRow(env, id);
  const picture = await setPicture(request, env, admin, { kind: 'contest', table: 'contests', column: 'banner', id, old: c.banner, on: true });
  await logged(env, admin, 'edit_contest', 'contest', id, { note: 'banner' }).run();
  return json({ contest: contestView({ ...c, banner: picture }, now(env)) });
}

export async function uploadBeat(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const c = await contestRow(env, id);
  const upload = await incoming(request, RULES.maxCollabFileBytes);
  await store(env, admin, {
    kind: 'contest', upload, type: request.headers.get('content-type') || 'audio/ogg',
    link: (key) => [env.DB.prepare(`UPDATE contests SET beat_key = ? WHERE id = ?`).bind(key, id)],
  });
  await drop(env, [c.beat_key]);
  await logged(env, admin, 'edit_contest', 'contest', id, { note: 'beat' }).run();
  return json({ ok: true });
}

const WITH_ENTRIES = `c.*, (SELECT COUNT(*) FROM tracks t WHERE t.contest_id = c.id AND t.status = 'live') entries`;

/** GET /v1/contests: open and coming first, then the ones that ended lately. ?past=1 for older ones. */
export async function listContests(request, env, url) {
  await requireUser(request, env);
  const t = now(env);
  const past = url.searchParams.get('past') === '1';
  const rows = (await env.DB.prepare(past
    ? `SELECT ${WITH_ENTRIES} FROM contests c WHERE c.status = 'live' AND c.ends_at <= ? ORDER BY c.ends_at DESC LIMIT 30`
    : `SELECT ${WITH_ENTRIES} FROM contests c WHERE c.status = 'live' AND c.ends_at > ? ORDER BY c.starts_at LIMIT 20`)
    .bind(past ? t : t - 14 * 24 * HOUR).all()).results;
  const list = past ? rows : [...rows.filter((c) => c.ends_at > t), ...rows.filter((c) => c.ends_at <= t).reverse()];
  return json({ contests: list.map((c) => contestView(c, t)) });
}

/** The entries by judged rating, counting only what was judged while it ran. */
async function standings(env, c) {
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.user_id, COALESCE(SUM(j.score * j.weight), 0) sw, COALESCE(SUM(j.weight), 0) w, COUNT(j.id) n
       FROM tracks t JOIN users u ON u.id = t.user_id AND u.banned = 0
       LEFT JOIN judgments j ON j.track_id = t.id AND j.calibration = 0 AND j.feedback_only = 0 AND j.created_at < ?2
      WHERE t.contest_id = ?1 AND t.status = 'live' GROUP BY t.id`,
  ).bind(c.id, c.ends_at).all()).results;
  return rows.map((r) => ({ id: r.id, by: r.user_id, judged: r.n, rating: (r.sw + 15) / (r.w + 3) })).sort((a, b) => Number(b.judged > 0) - Number(a.judged > 0) || b.rating - a.rating || b.judged - a.judged);
}

export async function getContest(request, env, id) {
  const viewer = await requireUser(request, env);
  const c = await contestRow(env, id);
  const ranked = await standings(env, c);
  const hidden = await hiddenIds(env, viewer.id);
  const songs = new Map((await trackViews(env, ranked.slice(0, 100).map((r) => r.id), viewer.id)).map((x) => [x.id, x]));
  return json({
    contest: { ...contestView(c, now(env)), entries: ranked.length },
    entries: ranked.map((r, i) => ({ rank: i + 1, rating: Math.round(r.rating * 10) / 10, judged: r.judged, by: r.by, track: songs.get(r.id) }))
      .filter((e) => e.track && !hidden.has(e.by)).map(({ by, ...e }) => e),
    yours: ranked.find((r) => r.by === viewer.id)?.id ?? null,
  });
}

export async function contestBeat(request, env, id) {
  await requireUser(request, env);
  const c = await contestRow(env, id);
  if (!c.beat_key) fail(404, 'no_audio');
  return serveObject(request, env, c.beat_key);
}

/** POST /v1/contests/:id/enter {trackId}: one entry each, made while it runs. Free to enter. */
export async function enterContest(request, env, id) {
  const user = await requireUser(request, env);
  const c = await contestRow(env, id);
  const t = now(env);
  if (!(c.starts_at <= t && t < c.ends_at)) fail(409, 'contest_closed', 'This contest is closed');
  const b = await body(request);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(String(b.trackId || '')).first();
  if (!track || track.user_id !== user.id || track.status !== 'live' || track.kind !== 'song') fail(404, 'no_track');
  if (track.created_at < c.starts_at) fail(409, 'made_before_contest', 'Enter a song made for this contest');
  if (await env.DB.prepare(`SELECT 1 FROM tracks WHERE contest_id = ? AND user_id = ? AND status = 'live'`).bind(id, user.id).first()) {
    fail(409, 'already_entered', 'You already have a song in this one');
  }
  await env.DB.prepare(`UPDATE tracks SET contest_id = ? WHERE id = ?`).bind(id, track.id).run();
  return json({ ok: true }, 201);
}

/** Writes down the winners of contests that ended, and pays their crowns. */
export async function settleContests(env) {
  const t = now(env);
  const due = (await env.DB.prepare(`SELECT * FROM contests WHERE status = 'live' AND settled_at IS NULL AND ends_at <= ? LIMIT 5`).bind(t).all()).results;
  for (const c of due) {
    const top = (await standings(env, c)).filter((r) => r.judged > 0).slice(0, 3);
    await runAll(env, [
      env.DB.prepare(`UPDATE contests SET settled_at = ? WHERE id = ?`).bind(t, c.id),
      ...top.flatMap((r, i) => [
        env.DB.prepare(`INSERT OR IGNORE INTO contest_results (contest_id, place, user_id, track_id, rating) VALUES (?, ?, ?, ?, ?)`).bind(c.id, i + 1, r.by, r.id, r.rating),
        ...crown(env, r.by, RULES.crowns.contest[i], 'contest', c.id),
        prize(env, r.by, prizesOf(c)[i] ?? 0, 'contest', c.id),
        notice(env, { to: r.by, key: `contest:${c.id}`, kind: 'contest_won', track: r.id, ref: c.id, body: `${i + 1}|${c.title}` }),
      ]),
      // Something for everyone whose song was judged, winners included.
      env.DB.prepare(
        `INSERT OR IGNORE INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
         SELECT 'l_e' || t.id, t.user_id, ?1, 'contest_entry', ?2, ?3, ?4 FROM tracks t JOIN users u ON u.id = t.user_id AND u.banned = 0
          WHERE t.contest_id = ?4 AND t.status = 'live' AND EXISTS (SELECT 1 FROM judgments j WHERE j.track_id = t.id AND j.calibration = 0 AND j.feedback_only = 0 AND j.created_at < ?5)`,
      ).bind(RULES.prizes.contestEntry, dayOf(t), t, c.id, c.ends_at),
    ]);
  }
}

