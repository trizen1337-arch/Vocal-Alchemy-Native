// A song in pieces, for lines that are slow or come and go. The phone asks how
// much has come through, sends the next piece from there, and when the last one
// is in the song is put together and kept as if it had come in one go. What
// came through once is never sent again.

import { bucket, fail, json, now, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { checkRoom, drop, incoming, store } from './storage.js';

const state = async (env, id, part) => (await env.DB.prepare(`SELECT at, bytes, size, key FROM pieces WHERE of_id = ? AND part = ? ORDER BY at`).bind(id, part).all()).results;
/** How much is there without a gap. */
const through = (rows) => rows.reduce((n, r) => (r.at === n ? n + r.bytes : n), 0);

async function forgetPieces(env, rows) {
  await drop(env, rows.map((r) => r.key));
  for (let i = 0; i < rows.length; i += 90) await env.DB.prepare(`DELETE FROM pieces WHERE key IN (${rows.slice(i, i + 90).map(() => '?').join(', ')})`).bind(...rows.slice(i, i + 90).map((r) => r.key)).run();
}

/** GET …/audio/piece?size=: {got}, from where to go on. */
export async function piecesSoFar(env, id, part, url) {
  const rows = await state(env, id, part), size = Number(url.searchParams.get('size')) || 0;
  return json({ got: rows.length && rows[0].size === size ? through(rows) : 0 });
}

/**
 * PUT …/audio/piece?at=&size=, body is what comes next. Answers {got} and, once
 * all of it is there and kept, done. A piece that isn't the next one is not
 * taken: the answer says which is. With nothing left to send, an empty body
 * asks for the end again.
 * [whole] keeps the finished file: it gets {body, size, check}.
 */
export async function addPiece(request, env, id, part, url, { most, check, whole }) {
  const user = await requireUser(request, env);
  const at = Number(url.searchParams.get('at')), size = Number(url.searchParams.get('size'));
  if (!Number.isInteger(at) || !Number.isInteger(size) || at < 0 || size < 1 || at > size) fail(400, 'bad_piece');
  if (size > most) fail(413, 'too_big');
  let rows = await state(env, id, part);
  if (rows.length && rows[0].size !== size) { await forgetPieces(env, rows); rows = []; } // another file than before
  let got = through(rows);
  if (at !== got) return json({ got });
  if (got < size) {
    if (!rows.length) await checkRoom(env, user, size);
    const upload = await incoming(request, Math.min(RULES.maxPieceBytes, size - got), at === 0 ? check : undefined);
    const key = await store(env, user, {
      kind: 'piece', upload, type: 'application/octet-stream',
      link: (k) => [env.DB.prepare(`INSERT OR IGNORE INTO pieces (of_id, part, at, bytes, size, key, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`).bind(id, part, at, upload.size, size, k, now(env))],
    });
    rows = await state(env, id, part);
    if (!rows.some((r) => r.key === key)) await drop(env, [key]); // the same piece came in twice at once
    got = through(rows);
  }
  if (got < size) return json({ got });
  const all = new Uint8Array(size);
  for (const r of rows) {
    const o = await bucket(env).get(r.key);
    if (!o) { await forgetPieces(env, rows); return json({ got: 0 }); }
    all.set(new Uint8Array(await new Response(o.body).arrayBuffer()), r.at);
  }
  await whole(user, { body: all, size, check });
  await forgetPieces(env, rows);
  return json({ got, done: true, bytes: size });
}

/** Takes away what was sent for a song or beat that isn't to be. */
export async function dropPieces(env, id) {
  const rows = (await env.DB.prepare(`SELECT key FROM pieces WHERE of_id = ?`).bind(id).all()).results;
  if (rows.length) await forgetPieces(env, rows);
}

/** Pieces nobody came back for. */
export async function sweepPieces(env) {
  const rows = (await env.DB.prepare(`SELECT key FROM pieces WHERE created_at < ? LIMIT 50`).bind(now(env) - DAY).all()).results;
  if (rows.length) await forgetPieces(env, rows);
}
