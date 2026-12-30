// Pictures: avatars, banners and covers. The app shrinks them before they go
// up, so these are small. The address is random and never reused, but it isn't
// a way around the team: a picture is there for as long as something that is up
// shows it, and whoever keeps a copy asks again after an hour.

import { fail, now, newId, bucket } from './util.js';
import { RULES } from './rules.js';
import { requireUser } from './auth.js';
import { store, drop } from './storage.js';

function kindOf(b) {
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return 'image/jpeg';
  if (b.length > 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return 'image/png';
  if (b.length > 12 && String.fromCharCode(...b.slice(0, 4)) === 'RIFF' && String.fromCharCode(...b.slice(8, 12)) === 'WEBP') return 'image/webp';
  return null;
}

export const keyOf = (id) => `img/${id}`;

/** Stores the picture in the request's body and returns its id. [link] makes something show it, given the id. */
export async function savePicture(request, env, user, kind, link) {
  const declared = Number(request.headers.get('content-length') || 0);
  if (declared > RULES.maxPictureBytes) fail(413, 'picture_too_big', 'That picture is too big');
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (!bytes.length) fail(400, 'empty');
  if (bytes.length > RULES.maxPictureBytes) fail(413, 'picture_too_big', 'That picture is too big');
  const type = kindOf(bytes) || fail(415, 'not_a_picture', 'Pictures go up as JPEG, PNG or WebP');
  const id = newId('g') + newId('');
  await store(env, user, {
    kind: 'picture',
    key: keyOf(id),
    bytes,
    type,
    link: () => [
      env.DB.prepare(`INSERT INTO images (id, user_id, kind, type, bytes, created_at) VALUES (?, ?, ?, ?, ?, ?)`).bind(id, user.id, kind, type, bytes.length, now(env)),
      link(id),
    ],
  });
  return id;
}

/** Takes a picture that nothing shows any more out of storage. */
export async function dropPicture(env, id) {
  if (!id) return;
  await drop(env, [keyOf(id)]);
  await env.DB.prepare(`DELETE FROM images WHERE id = ?`).bind(id).run();
}

/**
 * The one way a picture on something is changed: the new one in, or nothing,
 * then the old one out. [table].[column] of the row [id] holds the picture.
 */
export async function setPicture(request, env, user, { kind, table, column, id, old, on }) {
  const point = (pic) => env.DB.prepare(`UPDATE ${table} SET ${column} = ? WHERE id = ?`).bind(pic, id);
  const pic = on ? await savePicture(request, env, user, kind, point) : null;
  if (!on) await point(null).run();
  await dropPicture(env, old);
  return pic;
}

/** What a kind of picture is shown on: where to look for it, and which of those are up. */
const UP = `status NOT IN ('hidden', 'removed')`;
const ON = `CASE i.kind
  WHEN 'avatar' THEN EXISTS (SELECT 1 FROM users WHERE avatar = i.id)
  WHEN 'banner' THEN EXISTS (SELECT 1 FROM users WHERE banner = i.id)
  WHEN 'cover' THEN EXISTS (SELECT 1 FROM tracks WHERE cover = i.id AND status = 'live' AND is_calibration = 0)
  WHEN 'beat' THEN EXISTS (SELECT 1 FROM beats WHERE cover = i.id AND ${UP})
  WHEN 'playlist' THEN EXISTS (SELECT 1 FROM playlists p JOIN users o ON o.id = p.user_id
    WHERE p.cover = i.id AND p.status = 'live' AND p.open = 1 AND o.banned = 0 AND o.deleted = 0)
  WHEN 'crew' THEN EXISTS (SELECT 1 FROM crews WHERE picture = i.id AND ${UP}) OR EXISTS (SELECT 1 FROM crews WHERE banner = i.id AND ${UP})
  WHEN 'room' THEN EXISTS (SELECT 1 FROM rooms r JOIN users o ON o.id = r.owner_id
    WHERE r.picture = i.id AND r.status = 'live' AND r.kind = 'public' AND o.banned = 0 AND o.deleted = 0)
  WHEN 'contest' THEN EXISTS (SELECT 1 FROM contests WHERE banner = i.id AND ${UP})
  WHEN 'news' THEN EXISTS (SELECT 1 FROM news WHERE picture = i.id AND status = 'live')
  ELSE 0 END`;

/**
 * GET /i/:id. Open to anyone who has the address, as a song's public page
 * needs its cover, while something that is up shows it. What the team hid or
 * took down, and everything from a banned account, is gone here at once.
 * Contests and news are Deivox's own, whoever of the team put them up.
 */
export async function picture(request, env, id) {
  if (!/^[0-9a-z]{8,60}$/.test(id)) fail(404, 'no_picture');
  const on = await env.DB.prepare(
    `SELECT i.kind FROM images i JOIN users u ON u.id = i.user_id WHERE i.id = ? AND i.taken_at IS NULL
      AND ((u.banned = 0 AND u.deleted = 0) OR i.kind IN ('contest', 'news')) AND ${ON}`,
  ).bind(id).first();
  if (!on) fail(404, 'no_picture');
  // Covers and room artwork can change audience, so check again before use.
  const cache = ['cover', 'playlist', 'room'].includes(on.kind) ? 'private, no-cache' : `private, max-age=${RULES.pictureKeptSeconds}`;
  return serve(env, id, cache, request.headers.get('if-none-match'));
}

/** Viewer-only art uses a different URL from the generic image cache. */
export async function privatePicture(request, env, id) {
  const viewer = await requireUser(request, env);
  if (!/^[0-9a-z]{8,60}$/.test(id)) fail(404, 'no_picture');
  const allowed = await env.DB.prepare(`
    SELECT 1 FROM images i JOIN users u ON u.id = i.user_id
    WHERE i.id = ?1 AND i.taken_at IS NULL AND u.banned = 0 AND u.deleted = 0 AND
      CASE i.kind
        WHEN 'cover' THEN EXISTS (SELECT 1 FROM tracks t
          WHERE t.cover = i.id AND t.user_id = ?2 AND t.status = 'uploading' AND t.is_calibration = 0)
        WHEN 'playlist' THEN EXISTS (SELECT 1 FROM playlists p
          WHERE p.cover = i.id AND p.user_id = ?2 AND p.status = 'live')
        WHEN 'room' THEN EXISTS (SELECT 1 FROM rooms r
          JOIN room_members m ON m.room_id = r.id AND m.user_id = ?2 JOIN users o ON o.id = r.owner_id
          WHERE r.picture = i.id AND r.status = 'live' AND r.kind = 'private' AND o.banned = 0 AND o.deleted = 0)
        ELSE 0
      END
  `).bind(id, viewer.id).first();
  if (!allowed) fail(404, 'no_picture');
  return serve(env, id, 'private, no-store');
}

/** The picture itself, for whoever was found to be allowed to see it. */
export async function serve(env, id, cache, had) {
  const headers = { 'cache-control': cache, etag: `"${id}"`, 'x-content-type-options': 'nosniff' };
  // An address never changes what it shows, so whoever has it has the right one.
  if (had && had.split(',').some((x) => x.trim().replace(/^W\//, '') === headers.etag)) return new Response(null, { status: 304, headers });
  const obj = await bucket(env).get(keyOf(id));
  if (!obj) fail(404, 'no_picture');
  return new Response(obj.body, { headers: { ...headers, 'content-type': obj.httpMetadata?.contentType || 'image/jpeg', 'content-length': String(obj.size) } });
}
