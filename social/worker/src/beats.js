// The beat library: producers put beats up, anyone opens one in the studio,
// and songs made on it link back. One beat a day is everybody's.

import { fail, json, body, now, newId, str, int, dayOf, DAY, forget } from './util.js';
import { held } from './safety.js';
import { requireUser, requireTeam, rank } from './auth.js';
import { logged } from './team.js';
import { RULES } from './rules.js';
import { beatViews, trackViews } from './views.js';
import { notice, runAll } from './notices.js';
import { setPicture, dropPicture } from './media.js';
import { store, drop, checkRoom } from './storage.js';
import { addPiece, dropPieces, piecesSoFar } from './pieces.js';
import { incomingOpus, isOpus, genre, peaks, serveObject } from './tracks.js';
import { blockedEither, hiddenFromSql } from './graph.js';
import { chartScore } from './top.js';
import { crown, prize } from './rewards.js';
import { closest, much } from './find.js';
import { requireIndependent } from './editorialConflicts.js';

const tempo = (v) => {
  if (v === undefined || v === null || v === '') return null;
  const n = Number(v);
  if (!(n >= 40 && n <= 240)) fail(400, 'bad_bpm', 'BPM goes from 40 to 240');
  return Math.round(n * 100) / 100;
};
const musicKey = (v) => (v ? str(v, { max: 12, name: 'key' }) : '');

async function ownBeat(env, user, id) {
  const b = await env.DB.prepare(`SELECT * FROM beats WHERE id = ?`).bind(id).first();
  if (!b || b.status === 'removed') fail(404, 'no_beat');
  if (b.user_id !== user.id) fail(403, 'not_yours');
  if (b.status === 'hidden' && (await held(env, 'beat', id))) fail(404, 'no_beat');
  return b;
}

/** A live beat whose maker and [viewer] haven't blocked each other. */
export async function openBeat(env, id, viewer, { liveOnly = false } = {}) {
  const b = await env.DB.prepare(`SELECT b.* FROM beats b JOIN users u ON u.id = b.user_id
    WHERE b.id = ? AND (? = 1 OR (u.banned = 0 AND u.deleted = 0))`).bind(id, rank(viewer) > 0).first();
  if (!b || (b.status !== 'live' && (liveOnly || (b.user_id !== viewer.id && !rank(viewer))))) fail(404, 'no_beat');
  if (b.status !== 'live' && (await held(env, 'beat', id))) fail(404, 'no_beat');
  if (b.user_id !== viewer.id && (await blockedEither(env, viewer.id, b.user_id))) fail(404, 'no_beat');
  return b;
}

const one = async (env, id, viewerId) => (await beatViews(env, [id], viewerId))[0];

/** POST /v1/beats {title, durationMs, bpm?, key?, genre?, about?, peaks?, rightsOk} */
export async function createBeat(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  if (b.rightsOk !== true) fail(400, 'rights_required', 'Confirm the beat is yours to share');
  const title = str(b.title, { min: 1, max: 80, name: 'title' });
  const about = b.about ? str(b.about, { max: 300, name: 'about' }) : '';
  const durationMs = int(b.durationMs, { min: 1000, max: RULES.maxTrackMs, name: 'length' });
  const t = now(env);
  const today = (await env.DB.prepare(`SELECT COUNT(*) n FROM beats WHERE user_id = ? AND live_at >= ?`).bind(user.id, t - DAY).first()).n; // what went up, not what was tried
  if (today >= RULES.beatsPerDay) fail(429, 'upload_limit', `Up to ${RULES.beatsPerDay} beats a day`);
  if (Number(b.bytes) > 0) await checkRoom(env, user, Number(b.bytes));
  const id = newId('e_');
  await env.DB.prepare(
    `INSERT INTO beats (id, user_id, title, about, genre, bpm, music_key, duration_ms, peaks, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).bind(id, user.id, title, about, genre(b.genre), tempo(b.bpm), musicKey(b.key), durationMs, peaks(b.peaks), t).run();
  return json({ id, audioUpload: `/v1/beats/${id}/audio` }, 201);
}

export async function uploadBeatAudio(request, env, id) {
  const user = await requireUser(request, env);
  const beat = await ownBeat(env, user, id);
  if (beat.status !== 'uploading') fail(409, 'already_published');
  const upload = await incomingOpus(request, RULES.maxBeatBytes);
  await keepBeat(env, user, beat, upload);
  return json({ ok: true, bytes: upload.size });
}

/** GET and PUT /v1/beats/:id/audio/piece: the same a piece at a time (pieces.js). */
export async function beatPiece(request, env, url, id, put) {
  const user = await requireUser(request, env);
  const beat = await ownBeat(env, user, id);
  if (beat.status !== 'uploading') fail(409, 'already_published');
  if (!put) return piecesSoFar(env, id, 'audio', url);
  return addPiece(request, env, id, 'audio', url, { most: RULES.maxBeatBytes, check: isOpus, whole: (u, upload) => keepBeat(env, u, beat, upload) });
}

async function keepBeat(env, user, beat, upload) {
  await store(env, user, {
    kind: 'beat', upload, type: 'audio/ogg',
    link: (key) => [env.DB.prepare(`UPDATE beats SET audio_key = ?, bytes = ? WHERE id = ?`).bind(key, upload.size, beat.id)],
  });
  await drop(env, [beat.audio_key]);
}

export async function beatCover(request, env, id, on) {
  const user = await requireUser(request, env);
  const beat = await ownBeat(env, user, id);
  await setPicture(request, env, user, { kind: 'beat', table: 'beats', column: 'cover', id, old: beat.cover, on });
  return json({ beat: await one(env, id, user.id) });
}

export async function publishBeat(request, env, id) {
  const user = await requireUser(request, env);
  const beat = await ownBeat(env, user, id);
  if (beat.status !== 'uploading') fail(409, 'already_published');
  if (!beat.audio_key) fail(409, 'no_audio');
  await env.DB.prepare(`UPDATE beats SET status = 'live', live_at = ? WHERE id = ?`).bind(now(env), id).run();
  return json({ beat: await one(env, id, user.id) });
}

export async function editBeat(request, env, id) {
  const user = await requireUser(request, env);
  const beat = await ownBeat(env, user, id);
  const b = await body(request);
  await env.DB.prepare(`UPDATE beats SET title = ?, about = ?, genre = ?, bpm = ?, music_key = ? WHERE id = ?`).bind(
    b.title !== undefined ? str(b.title, { min: 1, max: 80, name: 'title' }) : beat.title,
    b.about !== undefined ? str(b.about, { max: 300, name: 'about' }) : beat.about,
    b.genre !== undefined ? genre(b.genre) : beat.genre,
    b.bpm !== undefined ? tempo(b.bpm) : beat.bpm,
    b.key !== undefined ? musicKey(b.key) : beat.music_key,
    id,
  ).run();
  return json({ beat: await one(env, id, user.id) });
}

async function clearBeat(env, beat) {
  await drop(env, [beat.audio_key]);
  await dropPicture(env, beat.cover);
  await env.DB.batch([
    // Its name stays, as the credit on songs made on it.
    env.DB.prepare(`UPDATE beats SET status = 'removed', about = '', bytes = 0, audio_key = NULL, cover = NULL WHERE id = ?`).bind(beat.id),
    env.DB.prepare(`DELETE FROM beat_saves WHERE beat_id = ?`).bind(beat.id),
  ]);
}

/** DELETE /v1/beats/:id. Songs already made on it stay up. */
export async function deleteBeat(request, env, id) {
  const user = await requireUser(request, env);
  const beat = await ownBeat(env, user, id);
  await clearBeat(env, beat);
  if (beat.status === 'uploading') await dropPieces(env, id);
  return json({ ok: true });
}

const SORTS = {
  new: 'b.live_at DESC',
  top: 'b.uses_n * 5 + b.saves_n * 2 + b.taken_n DESC, b.live_at DESC',
};

/** GET /v1/beats?sort=new|top&genre=&q=&from=&to= (BPM) &saved=1&by=handle&page= */
export async function listBeats(request, env, url) {
  const viewer = await requireUser(request, env);
  const p = url.searchParams;
  const where = [`b.status = 'live'`];
  const binds = [];
  const add = (sql, ...v) => { where.push(sql); binds.push(...v); };
  if (p.get('genre')) add('b.genre = ?', genre(p.get('genre')));
  const q = (p.get('q') || '').trim().slice(0, 60);
  if (Number(p.get('from'))) add('b.bpm >= ?', Number(p.get('from')));
  if (Number(p.get('to'))) add('b.bpm <= ?', Number(p.get('to')));
  if (p.get('saved')) add('b.id IN (SELECT beat_id FROM beat_saves WHERE user_id = ?)', viewer.id);
  if (p.get('by')) add('u.handle = ?', p.get('by').replace(/^@/, ''));
  const page = Math.max(0, Math.min(50, Number(p.get('page')) || 0));
  const found = (await env.DB.prepare(
    `SELECT b.id${q ? ', b.title, b.genre, b.uses_n, u.handle, u.display_name name' : ''} FROM beats b JOIN users u ON u.id = b.user_id AND u.banned = 0 WHERE ${where.join(' AND ')} ${hiddenFromSql('b.user_id')}
      ORDER BY ${SORTS[p.get('sort')] || SORTS.new} LIMIT ${q ? 4000 : 31} OFFSET ?`,
  ).bind(...binds, viewer.id, viewer.id, q ? 0 : page * 30).all()).results;
  const rows = q ? closest(q, found, (r) => [[r.title, 1], [r.handle, 0.88], [r.name, 0.88], [r.genre, 0.86]], (r) => much(r.uses_n)).slice(page * 30, page * 30 + 31) : found;
  return json({ beats: await beatViews(env, rows.slice(0, 30).map((r) => r.id), viewer.id), next: rows.length > 30 ? page + 1 : null });
}

/** GET /v1/beats/:id: the beat, and the songs people made on it. */
export async function getBeat(request, env, id) {
  const viewer = await requireUser(request, env);
  await openBeat(env, id, viewer);
  const rows = (await env.DB.prepare(
    `SELECT t.id FROM tracks t JOIN users u ON u.id = t.user_id AND u.banned = 0
      WHERE t.beat_id = ? AND t.status = 'live' AND t.is_calibration = 0 ${hiddenFromSql('t.user_id')} ORDER BY t.plays_n DESC, t.live_at DESC LIMIT 30`,
  ).bind(id, viewer.id, viewer.id).all()).results;
  return json({ beat: await one(env, id, viewer.id), songs: await trackViews(env, rows.map((r) => r.id), viewer.id) });
}

export async function beatAudio(request, env, id) {
  const viewer = await requireUser(request, env);
  const b = await openBeat(env, id, viewer);
  if (!b.audio_key) fail(404, 'no_audio');
  return serveObject(request, env, b.audio_key);
}

export async function saveBeat(request, env, id, on) {
  const viewer = await requireUser(request, env);
  const b = await openBeat(env, id, viewer);
  const r = on
    ? await env.DB.prepare(`INSERT OR IGNORE INTO beat_saves (user_id, beat_id, created_at) VALUES (?, ?, ?)`).bind(viewer.id, id, now(env)).run()
    : await env.DB.prepare(`DELETE FROM beat_saves WHERE user_id = ? AND beat_id = ?`).bind(viewer.id, id).run();
  if (r.meta.changes > 0) {
    await runAll(env, [
      on && notice(env, { to: b.user_id, key: `bsave:${id}`, kind: 'beat_saved', actor: viewer.id, ref: id, body: b.title }),
    ]);
  }
  return json({ ok: true });
}

/** POST /v1/beats/:id/take: it was opened in a studio. Counted once a person. */
export async function takeBeat(request, env, id) {
  const viewer = await requireUser(request, env);
  const b = await openBeat(env, id, viewer);
  if (b.user_id !== viewer.id) {
    await env.DB.prepare(`INSERT OR IGNORE INTO beat_takes (beat_id, user_id, created_at) VALUES (?, ?, ?)`).bind(id, viewer.id, now(env)).run();
  }
  return json({ ok: true });
}

// Beat of the day ----------------------------------------------------------

/** Today's beat, picked the first time anyone asks: the best liked one that hasn't had a day lately. */
export async function beatOfDay(env) {
  const t = now(env);
  const day = dayOf(t);
  const row = await env.DB.prepare(`SELECT d.beat_id FROM beat_days d JOIN beats b ON b.id = d.beat_id AND b.status = 'live' WHERE d.day = ?`).bind(day).first();
  if (row) return { day, beatId: row.beat_id };
  const pick = await env.DB.prepare(
    `SELECT b.id FROM beats b JOIN users u ON u.id = b.user_id AND u.banned = 0 WHERE b.status = 'live'
      ORDER BY EXISTS(SELECT 1 FROM beat_days d WHERE d.beat_id = b.id AND d.day > ?), b.uses_n * 5 + b.saves_n * 3 + b.taken_n DESC, b.live_at DESC LIMIT 1`,
  ).bind(dayOf(t - RULES.beatRestDays * DAY)).first();
  if (!pick) return null;
  await env.DB.prepare(`INSERT INTO beat_days (day, beat_id) VALUES (?, ?) ON CONFLICT (day) DO UPDATE SET beat_id = excluded.beat_id WHERE settled_at IS NULL`)
    .bind(day, pick.id).run();
  return { day, beatId: pick.id };
}

/** The songs made on a day's beat that day, best first. */
async function dayEntries(env, day, beatId) {
  const start = Date.parse(`${day}T00:00:00Z`);
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.user_id, t.rate_sw, t.rate_w, t.plays_n - t.boost_plays_n plays FROM tracks t JOIN users u ON u.id = t.user_id AND u.banned = 0
      WHERE t.beat_id = ? AND t.status = 'live' AND t.battle_only = 0 AND t.live_at >= ? AND t.live_at < ? LIMIT 200`,
  ).bind(beatId, start, start + DAY).all()).results;
  return rows.map((r) => ({ id: r.id, userId: r.user_id, score: chartScore(r.rate_sw, r.rate_w, r.plays) })).sort((a, b) => b.score - a.score);
}

/** GET /v1/beatday: today's beat and who went in on it, and how yesterday ended. */
export async function getBeatDay(request, env) {
  const viewer = await requireUser(request, env);
  const t = now(env);
  const today = await beatOfDay(env);
  if (!today) return json({ today: null, yesterday: null });
  const last = await env.DB.prepare(`SELECT day, beat_id FROM beat_days WHERE day = ?`).bind(dayOf(t - DAY)).first();
  const songs = async (day, beatId, n) => trackViews(env, (await dayEntries(env, day, beatId)).slice(0, n).map((e) => e.id), viewer.id);
  return json({
    today: {
      day: today.day,
      beat: await one(env, today.beatId, viewer.id),
      songs: await songs(today.day, today.beatId, 30),
      endsAt: Date.parse(`${today.day}T00:00:00Z`) + DAY,
      crowns: RULES.crowns.beatday,
    },
    yesterday: last ? { beat: await one(env, last.beat_id, viewer.id), songs: await songs(last.day, last.beat_id, 3) } : null,
  });
}

/** POST /v1/admin/beatday {day, beatId} */
export async function setBeatDay(request, env) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const b = await body(request);
  const day = /^\d{4}-\d{2}-\d{2}$/.test(b.day || '') ? b.day : dayOf(now(env));
  if (day < dayOf(now(env))) fail(400, 'bad_day');
  const beat = await env.DB.prepare(`SELECT id, user_id FROM beats WHERE id = ? AND status = 'live'`).bind(String(b.beatId || '')).first();
  if (!beat) fail(404, 'no_beat');
  requireIndependent(beat.user_id !== user.id);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO beat_days (day, beat_id) VALUES (?, ?) ON CONFLICT (day) DO UPDATE SET beat_id = excluded.beat_id`).bind(day, beat.id),
    logged(env, user, 'beatday', 'beat', beat.id, { note: day }),
    forget(env, 'discover'),
  ]);
  return json({ ok: true, day });
}

/** Yesterday's beat (and any day before that was missed): the top songs win crowns, two days after so judges had time. */
export async function settleBeatDays(env) {
  const t = now(env);
  const due = (await env.DB.prepare(`SELECT day, beat_id FROM beat_days WHERE settled_at IS NULL AND day < ? ORDER BY day LIMIT 5`).bind(dayOf(t - DAY)).all()).results;
  for (const d of due) {
    const top = (await dayEntries(env, d.day, d.beat_id));
    // One song isn't a contest.
    const winners = top.length > 1 ? top.slice(0, RULES.crowns.beatday.length) : [];
    await runAll(env, [
      env.DB.prepare(`UPDATE beat_days SET settled_at = ? WHERE day = ?`).bind(t, d.day),
      ...winners.flatMap((w, i) => [
        ...crown(env, w.userId, RULES.crowns.beatday[i], 'beatday', d.day),
        prize(env, w.userId, RULES.prizes.beatday[i], 'beatday', d.day),
        notice(env, { to: w.userId, key: `beatday:${d.day}`, kind: 'beatday_won', track: w.id, body: String(i + 1) }),
      ]),
    ]);
  }
}

