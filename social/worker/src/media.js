// Pictures: avatars, banners and covers. The app shrinks them before they go
// up, so these are small; the address is random and never reused, which lets
// phones and Cloudflare keep them for good.

import { fail, now, newId, bucket } from './util.js';
import { RULES } from './rules.js';
import { store, drop } from './storage.js';

function kindOf(b) {
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return 'image/jpeg';
  if (b.length > 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return 'image/png';
  if (b.length > 12 && String.fromCharCode(...b.slice(0, 4)) === 'RIFF' && String.fromCharCode(...b.slice(8, 12)) === 'WEBP') return 'image/webp';
  return null;
}

const keyOf = (id) => `img/${id}`;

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

/** GET /i/:id. Open to anyone who has the address, as a song's public page needs its cover. */
export async function picture(request, env, id) {
  if (!/^[0-9a-z]{8,60}$/.test(id)) fail(404, 'no_picture');
  const obj = await bucket(env).get(keyOf(id));
  if (!obj) fail(404, 'no_picture');
  return new Response(obj.body, {
    headers: {
      'content-type': obj.httpMetadata?.contentType || 'image/jpeg',
      'content-length': String(obj.size),
      'cache-control': 'public, max-age=31536000, immutable',
      'x-content-type-options': 'nosniff',
    },
  });
}
