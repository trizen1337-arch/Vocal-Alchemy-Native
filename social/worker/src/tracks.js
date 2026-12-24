// Stage 1: tracks, uploads, plays, likes and comments.
// A song goes up as Ogg Opus at 128 kbps with a 30-second preview at 96 kbps.
// The full-quality master never leaves the phone.

import { fail, json, body, now, newId, str, int, dayOf, weekOf, HOUR, bucket, checkSiteRoom } from './util.js';
import { requireUser, userFromRequest } from './auth.js';
import { RULES } from './rules.js';
import { hiddenFromSql } from './graph.js';

export async function storageLimit(env, user) {
  return user.premium_until > now(env) ? RULES.premiumStorageBytes : RULES.freeStorageBytes;
}

async function storageUsed(env, userId) {
  return (await env.DB.prepare(
    `SELECT COALESCE(SUM(bytes), 0) b FROM tracks WHERE user_id = ? AND status != 'removed'`,
  ).bind(userId).first()).b;
}

/** POST /v1/tracks {title, description?, durationMs} */
export async function createTrack(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const title = str(b.title, { min: 1, max: 80, name: 'title' });
  const description = b.description ? str(b.description, { max: 500, name: 'description' }) : '';
  const durationMs = int(b.durationMs, { min: 1000, max: RULES.maxTrackMs, name: 'length' });
  const t = now(env);
  const today = (await env.DB.prepare(
    `SELECT COUNT(*) n FROM tracks WHERE user_id = ? AND created_at >= ?`,
  ).bind(user.id, t - 24 * HOUR).first()).n;
  if (today >= RULES.uploadsPerDay) fail(429, 'upload_limit', `Up to ${RULES.uploadsPerDay} songs a day`);
  const id = newId('t_');
  await env.DB.prepare(
    `INSERT INTO tracks (id, user_id, title, description, duration_ms, created_at) VALUES (?, ?, ?, ?, ?, ?)`,
  ).bind(id, user.id, title, description, durationMs, t).run();
  return json({ id, audioUpload: `/v1/tracks/${id}/audio`, previewUpload: `/v1/tracks/${id}/preview` }, 201);
}

/** An Ogg page that carries an Opus stream: "OggS" then "OpusHead" in the first page. */
export function looksLikeOggOpus(bytes) {
  if (bytes.length < 47) return false;
  const tag = String.fromCharCode(...bytes.slice(0, 4));
  if (tag !== 'OggS') return false;
  const head = String.fromCharCode(...bytes.slice(28, 36));
  return head === 'OpusHead';
}

async function ownTrack(env, user, id) {
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(id).first();
  if (!track || track.status === 'removed') fail(404, 'no_track');
  if (track.user_id !== user.id) fail(403, 'not_yours');
  return track;
}

/** PUT /v1/tracks/:id/audio and /preview, body is the Ogg Opus file. */
export async function uploadPart(request, env, id, part) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  if (track.status !== 'uploading') fail(409, 'already_published');
  const limit = part === 'audio' ? RULES.maxUploadBytes : RULES.maxPreviewBytes;
  const declared = Number(request.headers.get('content-length') || 0);
  if (declared > limit) fail(413, 'too_big');
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.length === 0) fail(400, 'empty');
  if (bytes.length > limit) fail(413, 'too_big');
  if (!looksLikeOggOpus(bytes)) fail(415, 'not_opus', 'Songs go up as Ogg Opus');
  const old = part === 'audio' ? track.bytes : 0;
  const used = await storageUsed(env, user.id);
  if (used - old + bytes.length > (await storageLimit(env, user))) fail(413, 'storage_full');
  await checkSiteRoom(env, bytes.length - old, RULES.siteStorageBytes);
  const key = `tracks/${id}/${part}.opus`;
  await bucket(env).put(key, bytes, { httpMetadata: { contentType: 'audio/ogg' } });
  if (part === 'audio') {
    await env.DB.prepare(`UPDATE tracks SET audio_key = ?, bytes = ? WHERE id = ?`).bind(key, bytes.length, id).run();
  } else {
    await env.DB.prepare(`UPDATE tracks SET preview_key = ?, bytes = bytes + 0 WHERE id = ?`).bind(key, id).run();
  }
  return json({ ok: true, bytes: bytes.length });
}

/** POST /v1/tracks/:id/publish: live, and into the judge queue with its guarantee. */
export async function publish(request, env, id) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  if (track.status !== 'uploading') fail(409, 'already_published');
  if (!track.audio_key) fail(409, 'no_audio');
  const t = now(env);
  await env.DB.prepare(
    `UPDATE tracks SET status = 'live', live_at = ?, guarantee_until = ? WHERE id = ?`,
  ).bind(t, t + RULES.guaranteeHours * HOUR, id).run();
  return json({ track: await trackView(env, id, user.id) });
}

export async function trackView(env, id, viewerId, { slot } = {}) {
  const r = await env.DB.prepare(
    `SELECT t.*, u.handle, u.display_name,
            (SELECT COUNT(*) FROM likes WHERE track_id = t.id) likes,
            (SELECT COUNT(*) FROM comments WHERE track_id = t.id AND status = 'live' AND anonymous = 0) comments,
            (SELECT COUNT(*) FROM plays WHERE track_id = t.id) plays
       FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ?`,
  ).bind(id).first();
  if (!r) return null;
  const out = {
    id: r.id,
    title: r.title,
    description: r.description,
    durationMs: r.duration_ms,
    artist: { id: r.user_id, handle: r.handle, displayName: r.display_name },
    status: r.status,
    liveAt: r.live_at,
    likes: r.likes,
    comments: r.comments,
    plays: r.plays,
    audio: r.audio_key ? `/v1/media/${r.id}/audio` : null,
    preview: r.preview_key ? `/v1/media/${r.id}/preview` : null,
    contestId: r.contest_id,
  };
  if (slot) {
    out.slot = slot; // organic | push | crew | boost
    out.boosted = slot === 'boost'; // always labeled, never hidden
  }
  if (viewerId) {
    out.youLiked = !!(await env.DB.prepare(`SELECT 1 FROM likes WHERE user_id = ? AND track_id = ?`).bind(viewerId, id).first());
  }
  if (viewerId === r.user_id) {
    // The artist sees how judging went; never who judged.
    const j = await env.DB.prepare(
      `SELECT COUNT(*) n, SUM(score * weight) sw, SUM(weight) w FROM judgments WHERE track_id = ? AND calibration = 0`,
    ).bind(id).first();
    out.judged = { count: j.n, rating: j.w ? Math.round((j.sw / j.w) * 10) / 10 : null, guaranteed: RULES.guaranteedListens, bonusLeft: r.bonus_listens };
  }
  return out;
}

async function visibleTrack(env, id, viewer) {
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(id).first();
  if (!track) fail(404, 'no_track');
  const own = viewer && viewer.id === track.user_id;
  const admin = viewer && viewer.role === 'admin';
  if (track.status !== 'live' && !own && !admin) fail(404, 'no_track');
  if (track.is_calibration && !admin) fail(404, 'no_track');
  if (viewer && !own) {
    const blocked = await env.DB.prepare(
      `SELECT 1 FROM blocks WHERE (blocker_id = ?1 AND blocked_id = ?2) OR (blocker_id = ?2 AND blocked_id = ?1)`,
    ).bind(viewer.id, track.user_id).first();
    if (blocked) fail(404, 'no_track');
  }
  return track;
}

export async function getTrack(request, env, id) {
  const viewer = await requireUser(request, env);
  await visibleTrack(env, id, viewer);
  return json({ track: await trackView(env, id, viewer.id) });
}

export async function deleteTrack(request, env, id) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  for (const key of [track.audio_key, track.preview_key]) if (key) await bucket(env).delete(key);
  await env.DB.prepare(`UPDATE tracks SET status = 'removed', bytes = 0, audio_key = NULL, preview_key = NULL WHERE id = ?`).bind(track.id).run();
  return json({ ok: true });
}

/** GET /v1/media/:trackId/(audio|preview), with Range for seeking. */
export async function media(request, env, id, part) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const key = part === 'audio' ? track.audio_key : track.preview_key;
  if (!key) fail(404, 'no_audio');
  return serveObject(request, env, key);
}

export async function serveObject(request, env, key) {
  const range = parseRange(request.headers.get('range'));
  const obj = await bucket(env).get(key, range ? { range } : undefined);
  if (!obj) fail(404, 'no_audio');
  const headers = new Headers({
    'content-type': obj.httpMetadata?.contentType || 'application/octet-stream',
    'accept-ranges': 'bytes',
    'cache-control': 'private, max-age=3600',
  });
  if (range && obj.range) {
    const start = obj.range.offset;
    const len = obj.range.length;
    headers.set('content-range', `bytes ${start}-${start + len - 1}/${obj.size}`);
    headers.set('content-length', String(len));
    return new Response(obj.body, { status: 206, headers });
  }
  headers.set('content-length', String(obj.size));
  return new Response(obj.body, { status: 200, headers });
}

function parseRange(header) {
  const m = /^bytes=(\d+)-(\d*)$/.exec(header || '');
  if (!m) return null;
  const offset = Number(m[1]);
  return m[2] ? { offset, length: Number(m[2]) - offset + 1 } : { offset };
}

/** POST /v1/tracks/:id/play {source}: one counted play per listener per track per day. */
export async function play(request, env, id) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const b = await body(request);
  const source = ['organic', 'push', 'crew', 'boost'].includes(b.source) ? b.source : 'organic';
  if (track.user_id === viewer.id) return json({ counted: false });
  const t = now(env);
  const r = await env.DB.prepare(
    `INSERT OR IGNORE INTO plays (track_id, user_id, day, week, source, created_at) VALUES (?, ?, ?, ?, ?, ?)`,
  ).bind(id, viewer.id, dayOf(t), weekOf(t), source, t).run();
  return json({ counted: r.meta.changes > 0 });
}

export async function like(request, env, id, on) {
  const viewer = await requireUser(request, env);
  await visibleTrack(env, id, viewer);
  if (on) {
    await env.DB.prepare(`INSERT OR IGNORE INTO likes (user_id, track_id, created_at) VALUES (?, ?, ?)`)
      .bind(viewer.id, id, now(env)).run();
  } else {
    await env.DB.prepare(`DELETE FROM likes WHERE user_id = ? AND track_id = ?`).bind(viewer.id, id).run();
  }
  return json({ ok: true });
}

/** GET /v1/tracks/:id/comments. Judge comments show only to the artist, with no name. */
export async function listComments(request, env, id) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const own = track.user_id === viewer.id;
  const rows = (await env.DB.prepare(
    `SELECT c.id, c.body, c.anonymous, c.created_at, c.user_id, u.handle, u.display_name
       FROM comments c JOIN users u ON u.id = c.user_id
      WHERE c.track_id = ? AND c.status = 'live' ${own ? '' : 'AND c.anonymous = 0'}
        ${hiddenFromSql('c.user_id')}
      ORDER BY c.created_at DESC LIMIT 100`,
  ).bind(id, viewer.id, viewer.id).all()).results;
  return json({
    comments: rows.map((c) => ({
      id: c.id,
      body: c.body,
      at: c.created_at,
      judge: !!c.anonymous,
      author: c.anonymous ? null : { id: c.user_id, handle: c.handle, displayName: c.display_name },
    })),
  });
}

export async function postComment(request, env, id) {
  const viewer = await requireUser(request, env);
  await visibleTrack(env, id, viewer);
  const b = await body(request);
  const text = str(b.body, { min: 1, max: 500, name: 'comment' });
  const cid = newId('c_');
  await env.DB.prepare(`INSERT INTO comments (id, track_id, user_id, body, created_at) VALUES (?, ?, ?, ?, ?)`)
    .bind(cid, id, viewer.id, text, now(env)).run();
  return json({ id: cid }, 201);
}

export async function deleteComment(request, env, cid) {
  const viewer = await requireUser(request, env);
  const c = await env.DB.prepare(`SELECT c.*, t.user_id owner FROM comments c JOIN tracks t ON t.id = c.track_id WHERE c.id = ?`).bind(cid).first();
  if (!c) fail(404, 'no_comment');
  // The writer, or the artist on their own track, can take a comment down.
  if (c.user_id !== viewer.id && c.owner !== viewer.id && viewer.role !== 'admin') fail(403, 'not_yours');
  await env.DB.prepare(`UPDATE comments SET status = 'removed' WHERE id = ?`).bind(cid).run();
  return json({ ok: true });
}

export async function userTracks(request, env, handle) {
  const viewer = await userFromRequest(request, env);
  if (!viewer) fail(401, 'signed_out');
  const u = await env.DB.prepare(`SELECT id FROM users WHERE handle = ?`).bind(handle).first();
  if (!u) fail(404, 'no_user');
  const own = u.id === viewer.id;
  const rows = (await env.DB.prepare(
    `SELECT id FROM tracks t WHERE user_id = ? AND is_calibration = 0
        AND ${own ? "status IN ('live','hidden','uploading')" : "status = 'live'"}
        ${own ? '' : hiddenFromSql('t.user_id')}
      ORDER BY created_at DESC LIMIT 50`,
  ).bind(...(own ? [u.id] : [u.id, viewer.id, viewer.id])).all()).results;
  const tracks = [];
  for (const r of rows) tracks.push(await trackView(env, r.id, viewer.id));
  return json({ tracks });
}
