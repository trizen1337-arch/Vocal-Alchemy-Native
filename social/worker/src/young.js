// The songs people under 18 hear, and the ones they post.
//
// What they post is theirs among themselves: status 'young' instead of 'live', so that every list, chart, feed, battle
// and count of Deivox leaves it out without being told to. They hear each other's first, newest first and the same for
// everybody, and under those what grown-ups put up and didn't mark explicit.
//
// One view of a song for all of them: a title, who made it, how long it is. No
// words of others, no links, no pictures anybody put up, no counts and no feed
// made for one person. Nothing is kept about what they play.

import { requireUser } from './auth.js';
import { grownSql } from './age.js';
import { shelfOn, youngOf } from './ages.js';
import { body, fail, int, json, newId, now, privateJson, DAY } from './util.js';
import { RULES } from './rules.js';
import { rank, requireAdmin } from './auth.js';
import { rulesAccepted } from './communityRules.js';
import { incomingOpus, peaks, serveObject } from './tracks.js';
import { store } from './storage.js';
import { held } from './safety.js';
import { plain } from './quiet.js';
import { rude, unfit } from './youngWords.js';
import { runAll } from './notices.js';
import { tellTeam } from './team.js';

const LIVE = `t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND t.explicit = 0 AND t.audio_key IS NOT NULL AND u.banned = 0 AND u.deleted = 0`;
const SHELF = `${LIVE} AND ${grownSql('u')} AND u.age_hold = 0`;
const PAGE = 30;
/** Which of the drawn covers a song has. Always the same one. */
const look = (id) => [...id].reduce((n, c) => (n * 31 + c.charCodeAt(0)) >>> 0, 7) % 8;
const view = (r, more = {}) => ({ id: r.id, title: r.title, artist: r.artist, durationMs: r.duration_ms, peaks: r.peaks, look: look(r.id), ...more });

// The shelf: no account ----------------------------------------------------------

/** GET /v1/shelf: songs a person on the team heard and found right for children. For anybody, signed in or not. */
export async function shelf(env) {
  if (!shelfOn(env)) return json({ on: false, songs: [] });
  const { results } = await env.DB.prepare(`SELECT t.id, s.title, s.artist, t.duration_ms, t.peaks FROM shelf s JOIN tracks t ON t.id = s.track_id JOIN users u ON u.id = t.user_id WHERE ${SHELF} ORDER BY s.added_at DESC LIMIT 200`).all();
  return json({ on: true, songs: results.map((r) => view(r)) }, 200, { 'cache-control': 'no-store' });
}
/** GET /v1/shelf/:id/audio */
export async function shelfAudio(request, env, id) {
  const r = shelfOn(env) && await env.DB.prepare(`SELECT t.audio_key FROM shelf s JOIN tracks t ON t.id = s.track_id JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${SHELF}`).bind(id).first();
  if (!r) fail(404, 'no_track');
  return serveObject(request, env, r.audio_key);
}
/** Anonymous report: no free text, reporter identifier or playback receipt.
 * Remove only the shelf placement and let the team review the underlying track. */
export async function reportShelf(request, env, id) {
  const r = shelfOn(env) && await env.DB.prepare(`SELECT t.user_id FROM shelf s JOIN tracks t ON t.id = s.track_id JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${SHELF}`).bind(id).first();
  if (!r) fail(404, 'no_track');
  const results = await env.DB.batch([
    env.DB.prepare(`INSERT INTO reports (id, reporter_id, target_type, target_id, reason, note, created_at)
      SELECT ?, 'shelf', 'track', ?, 'other', 'Anonymous shelf report; check the song before returning it to the shelf.', ? WHERE EXISTS (SELECT 1 FROM shelf WHERE track_id = ?)
      ON CONFLICT (reporter_id, target_type, target_id) DO UPDATE SET status = 'open', created_at = excluded.created_at, note = excluded.note WHERE reports.status != 'open'`).bind(newId('r_'), id, now(env), id),
    env.DB.prepare('DELETE FROM shelf WHERE track_id = ?').bind(id),
  ]);
  if (results[0].meta.changes) await tellTeam(env, { not: [r.user_id] });
  return privateJson({ ok: true });
}
/** PUT /v1/shelf/:id {heard: true} and DELETE, for the admin and the owner. */
export async function onShelf(request, env, id, on) {
  const user = await requireUser(request, env);
  requireAdmin(user);
  const log = (did) => env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, created_at) VALUES (?, ?, ?, 'track', ?, ?)`).bind(newId('m_'), user.id, did, id, now(env));
  if (!on) {
    await runAll(env, [env.DB.prepare('DELETE FROM shelf WHERE track_id = ?').bind(id), log('unkidshelf')]);
    return json({ ok: true });
  }
  if ((await body(request)).heard !== true) fail(400, 'hear_first', 'Listen to all of it first');
  const t = await env.DB.prepare(`SELECT t.title, u.display_name artist FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${SHELF}`).bind(id).first();
  if (!t) fail(409, 'not_for_children', "This song can't go there: it is marked explicit, isn't out, or its artist isn't 18");
  await runAll(env, [env.DB.prepare('INSERT OR REPLACE INTO shelf (track_id, title, artist, by_id, added_at) VALUES (?, ?, ?, ?, ?)').bind(id, plain(t.title, 'title', 80), plain(t.artist, 'name', 40), user.id, now(env)), log('kidshelf')]);
  return json({ ok: true }, 201);
}

// With an account ------------------------------------------------------------------

/** SQL: each other's songs, and the grown-ups' that aren't marked explicit. */
const OURS = `(t.status = 'young' AND t.kind = 'young' AND t.audio_key IS NOT NULL AND u.banned = 0 AND u.deleted = 0)`;
const HEARD = `(${OURS} OR (${LIVE} AND ${grownSql('u')} AND u.age_hold = 0)) AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?1 UNION SELECT blocker_id FROM blocks WHERE blocked_id = ?1)`;
const LISTS = {
  new: '',
  picked: 'AND t.id IN (SELECT track_id FROM radio UNION SELECT track_id FROM shelf)',
  saved: 'AND t.id IN (SELECT track_id FROM young_saves WHERE user_id = ?1)',
};
// One number to go on from: each other's songs are all ahead of the others'.
const PLACE = `(t.live_at + CASE WHEN t.status = 'young' THEN 10000000000000 ELSE 0 END)`;

/** GET /v1/young/songs?list=new|picked|saved&before=: each other's first, then newest first, the same for everybody. */
export async function songs(request, env, url) {
  const user = await requireUser(request, env), y = await youngOf(env, user);
  if (!y) fail(404, 'not_found');
  const where = LISTS[url.searchParams.get('list') || 'new'] ?? fail(400, 'bad_field'), before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const { results } = await env.DB.prepare(`SELECT t.id, t.title, t.status, u.display_name artist, t.duration_ms, t.peaks, t.live_at, ${PLACE} place, EXISTS (SELECT 1 FROM young_saves WHERE user_id = ?1 AND track_id = t.id) saved
      FROM tracks t JOIN users u ON u.id = t.user_id WHERE ${HEARD} ${where} AND ${PLACE} < ?2 ORDER BY place DESC LIMIT ${PAGE}`).bind(user.id, before).all();
  // A song nobody marked explicit can still be called something that is.
  const fit = results.filter((r) => !rude(r.title) && !rude(r.artist));
  return privateJson({ songs: fit.map((r) => view(r, { at: r.live_at, saved: !!r.saved, ours: r.status === 'young' })), next: results.length === PAGE ? results[PAGE - 1].place : null });
}
const hearable = async (env, id, viewerId) => env.DB.prepare(`SELECT t.id, t.audio_key FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ?2 AND ${HEARD}`).bind(viewerId, id).first();

/** GET /v1/young/songs/:id/audio: their own always, so that nobody loses a song; others' when it's for them. And the team's, when one is reported. */
export async function songAudio(request, env, id) {
  const user = await requireUser(request, env), y = await youngOf(env, user);
  const own = await env.DB.prepare(`SELECT user_id, audio_key FROM tracks WHERE id = ?1 AND (user_id = ?2 AND status IN ('live', 'young', 'hidden') OR ?3 AND kind = 'young' AND status IN ('young', 'hidden')) AND audio_key IS NOT NULL`).bind(id, user.id, rank(user) >= 1 ? 1 : 0).first();
  const r = own && !(await held(env, 'track', id)) ? own : y?.state === 'open' ? await hearable(env, id, user.id) : null;
  if (!r) fail(404, 'no_track');
  return serveObject(request, env, r.audio_key);
}
/** PUT and DELETE /v1/young/songs/:id/save. For them alone: the artist isn't told and nothing is counted. */
export async function save(request, env, id, on) {
  const user = await requireUser(request, env), y = await youngOf(env, user);
  if (on && !(y && await hearable(env, id, user.id))) fail(404, 'no_track');
  await (on ? env.DB.prepare('INSERT OR IGNORE INTO young_saves (user_id, track_id, at) VALUES (?, ?, ?)').bind(user.id, id, now(env)) : env.DB.prepare('DELETE FROM young_saves WHERE user_id = ? AND track_id = ?').bind(user.id, id)).run();
  return json({ ok: true });
}

// Their own songs --------------------------------------------------------------------

/** GET /v1/young/mine */
export async function mine(request, env) {
  const user = await requireUser(request, env);
  const { results } = await env.DB.prepare(`SELECT t.id, t.title, t.duration_ms, t.peaks, t.status, t.plays_n, u.display_name artist FROM tracks t JOIN users u ON u.id = t.user_id
    WHERE t.user_id = ?1 AND t.status IN ('live', 'young', 'hidden') AND t.kind IN ('song', 'young') AND NOT EXISTS (SELECT 1 FROM holds h WHERE h.target_type = 'track' AND h.target_id = t.id AND h.state != 'released') ORDER BY t.created_at DESC LIMIT 200`).bind(user.id).all();
  return privateJson({ songs: results.map((r) => view(r, { plays: r.plays_n, paused: r.status === 'hidden' })) });
}
/** POST /v1/young/songs {title, durationMs, peaks?, beatId?, agreed: true}. No words, picture, link or name of anybody goes along. */
export async function makeSong(request, env) {
  const user = await requireUser(request, env), b = await body(request), t = now(env);
  if (!(await rulesAccepted(env, user.id))) fail(403, 'rules_required', 'Read and accept the house rules, then try again');
  // The words are in web/public/js/young.js: their own song, no explicit words, and nothing that says who or where they are.
  if (b.agreed !== true) fail(400, 'agree_first', 'Confirm the three points first');
  const today = (await env.DB.prepare('SELECT COUNT(*) n FROM tracks WHERE user_id = ? AND created_at > ?').bind(user.id, t - DAY).first()).n;
  if (today >= RULES.quiet.perDay) fail(429, 'upload_limit', 'That was a lot for one day. Try again tomorrow');
  const beat = b.beatId ? await env.DB.prepare(`SELECT id FROM beats WHERE id = ? AND status = 'live'`).bind(String(b.beatId)).first() : null;
  const title = plain(b.title, 'title', 60), no = unfit(title);
  if (no) fail(400, 'not_fit', no);
  const id = newId('t_');
  await env.DB.prepare(`INSERT INTO tracks (id, user_id, title, duration_ms, created_at, explicit, peaks, beat_id, barvis_off, kind) VALUES (?, ?, ?, ?, ?, 0, ?, ?, 1, 'young')`)
    .bind(id, user.id, title, int(b.durationMs, { min: 1000, max: RULES.maxTrackMs, name: 'length' }), t, peaks(b.peaks), beat?.id ?? null).run();
  return json({ id, audioUpload: `/v1/young/songs/${id}/audio` }, 201);
}
/** PUT /v1/young/songs/:id/audio: with it in, the song is out, for others under 18 alone. Nobody hears it first: one report takes it down (moderation.js). */
export async function sendAudio(request, env, id) {
  const user = await requireUser(request, env);
  const s = await env.DB.prepare(`SELECT status FROM tracks WHERE id = ? AND user_id = ?`).bind(id, user.id).first();
  if (!s) fail(404, 'no_track');
  if (s.status !== 'uploading') fail(409, 'already_published');
  const upload = await incomingOpus(request, RULES.maxUploadBytes);
  await store(env, user, {
    kind: 'song', upload, type: 'audio/ogg',
    link: (key) => [env.DB.prepare(`UPDATE tracks SET audio_key = ?, bytes = ?, status = 'young', live_at = ?, guarantee_until = 0 WHERE id = ? AND status = 'uploading'`).bind(key, upload.size, now(env), id)],
  });
  return mine(request, env);
}
