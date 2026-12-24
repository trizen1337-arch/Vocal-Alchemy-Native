// Stage 6: collab handoff (a beat and stems one way, takes back, one turn at
// a time) and direct messages. Both start only between mutual follows or
// crew members, and a block ends both.

import { fail, json, body, now, newId, str, bucket, checkSiteRoom } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { canReach, blockedEither } from './graph.js';
import { serveObject, storageLimit } from './tracks.js';

async function byHandle(env, handle) {
  const u = await env.DB.prepare(`SELECT * FROM users WHERE handle = ? AND banned = 0`).bind(handle).first();
  if (!u) fail(404, 'no_user');
  return u;
}

async function collabFor(env, user, id) {
  const c = await env.DB.prepare(`SELECT * FROM collabs WHERE id = ?`).bind(id).first();
  if (!c || (c.owner_id !== user.id && c.partner_id !== user.id)) fail(404, 'no_collab');
  return c;
}

async function collabView(env, c, viewerId) {
  const people = (await env.DB.prepare(`SELECT id, handle, display_name FROM users WHERE id IN (?, ?)`)
    .bind(c.owner_id, c.partner_id).all()).results;
  const who = (id) => {
    const p = people.find((x) => x.id === id);
    return p ? { handle: p.handle, displayName: p.display_name } : null;
  };
  const files = (await env.DB.prepare(`SELECT * FROM collab_files WHERE collab_id = ? ORDER BY created_at`).bind(c.id).all()).results;
  return {
    id: c.id,
    title: c.title,
    owner: who(c.owner_id),
    partner: who(c.partner_id),
    yourTurn: c.turn_id === viewerId && c.status === 'open',
    status: c.status,
    updatedAt: c.updated_at,
    files: files.map((f) => ({
      id: f.id, kind: f.kind, name: f.name, bytes: f.bytes, turn: f.turn, from: who(f.user_id), at: f.created_at,
      download: `/v1/collabs/${c.id}/files/${f.id}`,
    })),
  };
}

export async function createCollab(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const partner = await byHandle(env, str(b.partner, { min: 3, max: 20, name: 'partner' }));
  if (!(await canReach(env, user.id, partner.id))) fail(403, 'not_connected', 'Collabs start between mutual follows or crew members');
  const title = str(b.title, { min: 1, max: 80, name: 'title' });
  const id = newId('b_');
  const t = now(env);
  await env.DB.prepare(
    `INSERT INTO collabs (id, title, owner_id, partner_id, turn_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).bind(id, title, user.id, partner.id, user.id, t, t).run();
  return json({ collab: await collabView(env, await collabFor(env, user, id), user.id) }, 201);
}

export async function listCollabs(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT * FROM collabs WHERE owner_id = ?1 OR partner_id = ?1 ORDER BY updated_at DESC LIMIT 50`,
  ).bind(user.id).all()).results;
  const out = [];
  for (const c of rows) out.push(await collabView(env, c, user.id));
  return json({ collabs: out });
}

export async function getCollab(request, env, id) {
  const user = await requireUser(request, env);
  return json({ collab: await collabView(env, await collabFor(env, user, id), user.id) });
}

/** PUT /v1/collabs/:id/files?kind=beat|stem|take&name=... : only on your turn. */
export async function addFile(request, env, id, url) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  if (c.status !== 'open') fail(409, 'collab_done');
  if (c.turn_id !== user.id) fail(409, 'not_your_turn', 'Wait for your partner to hand it back');
  const other = c.owner_id === user.id ? c.partner_id : c.owner_id;
  if (await blockedEither(env, user.id, other)) fail(403, 'blocked');
  const kind = url.searchParams.get('kind');
  if (!['beat', 'stem', 'take'].includes(kind)) fail(400, 'bad_kind');
  const name = str(url.searchParams.get('name') || '', { min: 1, max: 120, name: 'file name' }).replace(/[/\\]/g, '_');
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (!bytes.length) fail(400, 'empty');
  if (bytes.length > RULES.maxCollabFileBytes) fail(413, 'too_big');
  const used = (await env.DB.prepare(
    `SELECT (SELECT COALESCE(SUM(bytes), 0) FROM tracks WHERE user_id = ?1 AND status != 'removed')
          + (SELECT COALESCE(SUM(bytes), 0) FROM collab_files WHERE user_id = ?1) b`,
  ).bind(user.id).first()).b;
  if (used + bytes.length > (await storageLimit(env, user))) fail(413, 'storage_full');
  await checkSiteRoom(env, bytes.length, RULES.siteStorageBytes);
  const fid = newId('f_');
  const key = `collabs/${c.id}/${fid}`;
  await bucket(env).put(key, bytes, { httpMetadata: { contentType: request.headers.get('content-type') || 'application/octet-stream' } });
  const t = now(env);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO collab_files (id, collab_id, user_id, kind, name, key, bytes, turn, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(fid, c.id, user.id, kind, name, key, bytes.length, c.turn_no, t),
    env.DB.prepare(`UPDATE collabs SET updated_at = ? WHERE id = ?`).bind(t, c.id),
  ]);
  return json({ id: fid }, 201);
}

/** POST /v1/collabs/:id/pass: hand the turn to the other person. */
export async function passTurn(request, env, id) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  if (c.status !== 'open') fail(409, 'collab_done');
  if (c.turn_id !== user.id) fail(409, 'not_your_turn');
  const other = c.owner_id === user.id ? c.partner_id : c.owner_id;
  await env.DB.prepare(`UPDATE collabs SET turn_id = ?, turn_no = turn_no + 1, updated_at = ? WHERE id = ?`).bind(other, now(env), c.id).run();
  return json({ collab: await collabView(env, await collabFor(env, user, id), user.id) });
}

export async function finishCollab(request, env, id) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  await env.DB.prepare(`UPDATE collabs SET status = 'done', updated_at = ? WHERE id = ?`).bind(now(env), c.id).run();
  return json({ ok: true });
}

export async function getFile(request, env, id, fileId) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  const f = await env.DB.prepare(`SELECT * FROM collab_files WHERE id = ? AND collab_id = ?`).bind(fileId, c.id).first();
  if (!f) fail(404, 'no_file');
  return serveObject(request, env, f.key);
}

// Messages -----------------------------------------------------------------

export async function inbox(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT other, MAX(created_at) last_at, SUM(unread) unread FROM (
        SELECT to_id other, created_at, 0 unread FROM messages WHERE from_id = ?1 AND status = 'live'
        UNION ALL
        SELECT from_id other, created_at, (read_at IS NULL) unread FROM messages WHERE to_id = ?1 AND status = 'live'
     ) GROUP BY other ORDER BY last_at DESC LIMIT 50`,
  ).bind(user.id).all()).results;
  const out = [];
  for (const r of rows) {
    if (await blockedEither(env, user.id, r.other)) continue;
    const u = await env.DB.prepare(`SELECT handle, display_name FROM users WHERE id = ?`).bind(r.other).first();
    if (u) out.push({ handle: u.handle, displayName: u.display_name, lastAt: r.last_at, unread: r.unread });
  }
  return json({ conversations: out });
}

export async function thread(request, env, handle) {
  const user = await requireUser(request, env);
  const other = await byHandle(env, handle);
  if (await blockedEither(env, user.id, other.id)) fail(404, 'no_user');
  const rows = (await env.DB.prepare(
    `SELECT * FROM messages WHERE status = 'live' AND ((from_id = ?1 AND to_id = ?2) OR (from_id = ?2 AND to_id = ?1))
      ORDER BY created_at DESC LIMIT 100`,
  ).bind(user.id, other.id).all()).results;
  await env.DB.prepare(`UPDATE messages SET read_at = ? WHERE to_id = ? AND from_id = ? AND read_at IS NULL`)
    .bind(now(env), user.id, other.id).run();
  return json({
    canSend: await canReach(env, user.id, other.id),
    messages: rows.reverse().map((m) => ({ id: m.id, mine: m.from_id === user.id, body: m.body, at: m.created_at })),
  });
}

export async function send(request, env, handle) {
  const user = await requireUser(request, env);
  const other = await byHandle(env, handle);
  // Strangers can't flood inboxes: mutual follows and crew members only.
  if (!(await canReach(env, user.id, other.id))) fail(403, 'not_connected', 'Messages start between mutual follows or crew members');
  const b = await body(request);
  const text = str(b.body, { min: 1, max: RULES.messageMax, name: 'message' });
  const id = newId('d_');
  await env.DB.prepare(`INSERT INTO messages (id, from_id, to_id, body, created_at) VALUES (?, ?, ?, ?, ?)`)
    .bind(id, user.id, other.id, text, now(env)).run();
  return json({ id }, 201);
}
