// The one door into R2. Every file is written down and its space taken
// before it is stored, in one step that can't be raced, and nothing leaves
// without giving its space back. If something stops halfway the ledger is
// too full, never too empty, until the sweep puts it right.

import { fail, now, newId, num, bucket, DAY } from './util.js';
import { RULES } from './rules.js';

const SITE = '*';

export const storageLimit = (env, user) => (user.premium_until > now(env) ? RULES.premiumStorageBytes : RULES.freeStorageBytes);

/** What the website's own files take: its Worker writes that down after every update (web/src/hosted.js, tidy). */
let web = { of: null, bytes: 0, at: 0 };
export async function webBytes(env) {
  if (!env.SITE_FILES) return 0;
  if (web.of !== env.SITE_FILES || now(env) - web.at > 10 * 60_000 || now(env) < web.at) {
    // Not to be read just now: what was known a moment ago still goes.
    const said = Number(await env.SITE_FILES.get('size').then((o) => o?.text()).catch(() => (web.of === env.SITE_FILES ? web.bytes : 0)));
    web = { of: env.SITE_FILES, bytes: Number.isFinite(said) && said > 0 ? said : 0, at: now(env) };
  }
  return web.bytes;
}

/** All the room there is, and what songs and pictures may take of it. */
export const siteLimit = (env) => num(env, 'SITE_STORAGE_CAP_BYTES', RULES.siteStorageBytes);
const siteCap = async (env) => Math.max(0, siteLimit(env) - await webBytes(env));

async function used(env, who) {
  return (await env.DB.prepare(`SELECT bytes FROM usage WHERE who = ?`).bind(who).first())?.bytes ?? 0;
}

export const userBytes = used;
export const siteBytes = (env) => used(env, SITE);

/** Whether [bytes] more would fit, asked before a phone starts sending. The answer that counts comes from [reserve]. */
export async function checkRoom(env, user, bytes) {
  if ((await used(env, user.id)) + bytes > storageLimit(env, user)) fail(413, 'storage_full', 'Your space is full. Take something down to make room');
  if ((await used(env, SITE)) + bytes > await siteCap(env)) fail(507, 'site_full', 'Deivox is out of free space for now');
}

/** Takes the space for one file, or refuses. The check and the taking are one transaction. */
async function reserve(env, user, key, kind, bytes) {
  const [, , held] = await env.DB.batch([
    env.DB.prepare(`INSERT OR IGNORE INTO usage (who) VALUES (?)`).bind(SITE),
    env.DB.prepare(`INSERT OR IGNORE INTO usage (who) VALUES (?)`).bind(user.id),
    env.DB.prepare(
      `INSERT INTO files (key, user_id, kind, bytes, created_at) SELECT ?1, ?2, ?3, ?4, ?5
        WHERE (SELECT bytes FROM usage WHERE who = '${SITE}') + ?4 <= ?6 AND (SELECT bytes FROM usage WHERE who = ?2) + ?4 <= ?7`,
    ).bind(key, user.id, kind, bytes, now(env), await siteCap(env), storageLimit(env, user)),
    // The key is new every time, so it is there only if the line above let it in.
    env.DB.prepare(`UPDATE usage SET bytes = bytes + ?1 WHERE who IN ('${SITE}', ?2) AND EXISTS (SELECT 1 FROM files WHERE key = ?3)`).bind(bytes, user.id, key),
  ]);
  if (held.meta.changes) return;
  await checkRoom(env, user, bytes); // says which of the two is full
  fail(413, 'storage_full', 'Not enough space');
}

/**
 * What comes in with [request], at most [limit] bytes, to be handed on to
 * storage while it comes: a song is never held here whole, so a long one costs
 * no more work than a short one. [check] gets to see how it begins once it is
 * there, and throws if it isn't what it should be.
 */
export async function incoming(request, limit, check) {
  let body = request.body;
  let size = Number(request.headers.get('content-length')) || 0;
  if (!size && body) { body = new Uint8Array(await request.arrayBuffer()); size = body.length; }
  if (!size) fail(400, 'empty');
  if (size > limit) fail(413, 'too_big');
  return { body, size, check };
}

/**
 * Stores [bytes], or an [upload] as [incoming] gives it, for [user] and returns the key. [link] gives the statements
 * that make something point at it; they run together with marking it kept, so
 * a stored file always belongs to something. What was allowed when an upload
 * began may no longer be when it ends: then [link] adds nothing, [linked] (a
 * query that finds what points at the file) finds nothing, and [refuse] says so.
 */
export async function store(env, user, { kind, bytes, upload = { body: bytes, size: bytes.length }, type, key = `${kind}/${newId()}${newId()}`, link, linked, refuse }) {
  await reserve(env, user, key, kind, upload.size);
  try {
    const put = await bucket(env).put(key, upload.body, { httpMetadata: { contentType: type } });
    if (put.size !== upload.size) fail(400, 'cut_off', 'It came in incomplete. Send it again');
    if (upload.check) {
      const head = await bucket(env).get(key, { range: { offset: 0, length: Math.min(64, upload.size) } });
      upload.check(new Uint8Array(await new Response(head.body).arrayBuffer()));
    }
    const done = await env.DB.batch([...link(key), env.DB.prepare(`UPDATE files SET kept = 1 WHERE key = ?${linked ? ` AND EXISTS (${linked[0]})` : ''}`).bind(key, ...(linked?.slice(1) ?? []))]);
    if (linked && !done[done.length - 1].meta.changes) refuse();
  } catch (e) {
    await drop(env, [key]);
    throw e;
  }
  return key;
}

/** Takes files out of storage and gives their space back. Empty entries are fine. */
export async function drop(env, keys) {
  const real = [...new Set(keys.filter(Boolean))];
  for (let i = 0; i < real.length; i += 90) {
    const some = real.slice(i, i + 90);
    // Out of R2 first: if this stops here the space still counts, and the next try finishes it.
    await bucket(env).delete(some);
    const m = some.map((_, n) => `?${n + 1}`).join(', ');
    await env.DB.batch([
      `UPDATE usage SET bytes = MAX(0, bytes - (SELECT COALESCE(SUM(bytes), 0) FROM files WHERE key IN (${m}))) WHERE who = '${SITE}'`,
      `UPDATE usage SET bytes = MAX(0, bytes - (SELECT COALESCE(SUM(f.bytes), 0) FROM files f WHERE f.user_id = usage.who AND f.key IN (${m})))
        WHERE who IN (SELECT user_id FROM files WHERE key IN (${m}))`,
      `DELETE FROM files WHERE key IN (${m})`,
    ].map((sql) => env.DB.prepare(sql).bind(...some)));
  }
}

/** What is left behind: uploads cut off halfway, songs never finished, things taken down a month ago, old collab files. */
export async function sweepStorage(env) {
  const t = now(env);
  const [held, tracks, beats, collabs, taken] = (await env.DB.batch([
    env.DB.prepare(`SELECT key FROM files WHERE kept = 0 AND created_at < ? LIMIT 50`).bind(t - RULES.heldUploadMs),
    env.DB.prepare(
      `SELECT id, audio_key a, preview_key p, cover c FROM tracks
        WHERE (status = 'uploading' AND created_at < ?) OR (status = 'removed' AND removed_at < ? AND (audio_key IS NOT NULL OR preview_key IS NOT NULL OR cover IS NOT NULL)) LIMIT 20`,
    ).bind(t - DAY, t - RULES.keepRemovedDays * DAY),
    env.DB.prepare(
      `SELECT id, audio_key a, cover c FROM beats
        WHERE (status = 'uploading' AND created_at < ?) OR (status = 'removed' AND removed_at < ? AND (audio_key IS NOT NULL OR cover IS NOT NULL)) LIMIT 20`,
    ).bind(t - DAY, t - RULES.keepRemovedDays * DAY),
    env.DB.prepare(`SELECT f.id, f.key FROM collab_files f JOIN collabs c ON c.id = f.collab_id WHERE c.status = 'done' AND c.updated_at < ? LIMIT 20`).bind(t - RULES.keepCollabDays * DAY),
    env.DB.prepare(`SELECT id FROM images WHERE taken_from IS NOT NULL AND taken_at < ? LIMIT 20`).bind(t - RULES.keepRemovedDays * DAY),
  ])).map((r) => r.results);
  const pictures = [...[...tracks, ...beats].map((r) => r.c), ...taken.map((r) => r.id)].filter(Boolean);
  await drop(env, [...held.map((r) => r.key), ...tracks.flatMap((r) => [r.a, r.p]), ...beats.map((r) => r.a), ...collabs.map((r) => r.key), ...pictures.map((id) => `img/${id}`)]);
  const gone = (table, rows, cols) => rows.map((r) => env.DB.prepare(`UPDATE ${table} SET status = 'removed', bytes = 0, ${cols} WHERE id = ?`).bind(r.id));
  const stmts = [
    ...gone('tracks', tracks, 'audio_key = NULL, preview_key = NULL, cover = NULL'),
    ...gone('beats', beats, 'audio_key = NULL, cover = NULL'),
    ...collabs.map((r) => env.DB.prepare(`DELETE FROM collab_files WHERE id = ?`).bind(r.id)),
    ...pictures.map((id) => env.DB.prepare(`DELETE FROM images WHERE id = ?`).bind(id)),
  ];
  if (stmts.length) await env.DB.batch(stmts);
}
