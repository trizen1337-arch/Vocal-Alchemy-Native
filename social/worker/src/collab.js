// Stage 6: making a song together. A beat and stems go one way, takes come
// back, one turn at a time. It starts between mutual follows or crew
// members; anyone else is asked first, and a block ends it.

import { fail, json, body, now, newId, str, marks } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { blockedEither, canReach, userByHandle } from './graph.js';
import { serveObject } from './tracks.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';
import { store, incoming, drop } from './storage.js';

// True while neither of the two has blocked the other. Part of every change
// below, so that a block that lands in the middle of one still counts.
const TOGETHER = `NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id = collabs.owner_id AND b.blocked_id = collabs.partner_id)
                                                   OR (b.blocker_id = collabs.partner_id AND b.blocked_id = collabs.owner_id))`;

/**
 * The collab, for someone who is in it now. Whoever turned it down, or has a
 * block with the other, isn't, and to them it doesn't exist. [apart] lets them
 * in for what is theirs alone: their own files.
 */
async function collabFor(env, user, id, { apart = false } = {}) {
  const c = await env.DB.prepare(`SELECT *, ${TOGETHER} together FROM collabs WHERE id = ?`).bind(id).first();
  if (!c || (c.owner_id !== user.id && c.partner_id !== user.id)) fail(404, 'no_collab');
  if (!apart && (!c.together || (c.status === 'declined' && c.partner_id === user.id))) fail(404, 'no_collab');
  return c;
}

const otherIn = (c, userId) => (c.owner_id === userId ? c.partner_id : c.owner_id);

async function collabViews(env, rows, viewerId) {
  if (!rows.length) return [];
  const t = now(env);
  const ids = [...new Set(rows.flatMap((c) => [c.owner_id, c.partner_id]))];
  const [people, files] = (await env.DB.batch([
    env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (${marks(ids)})`).bind(...ids),
    env.DB.prepare(`SELECT * FROM collab_files WHERE collab_id IN (${marks(rows)}) ORDER BY created_at`).bind(...rows.map((c) => c.id)),
  ])).map((r) => r.results);
  const who = (id) => person(people.find((p) => p.u_id === id), 'u', t);
  return rows.map((c) => ({
    id: c.id,
    title: c.title,
    owner: who(c.owner_id),
    partner: who(c.partner_id),
    yourTurn: c.turn_id === viewerId && c.status === 'open',
    status: c.status, // asked | open | done | declined
    asked: c.status === 'asked' && c.partner_id === viewerId,
    turn: c.turn_no,
    updatedAt: c.updated_at,
    files: files.filter((f) => f.collab_id === c.id).map((f) => ({
      id: f.id, kind: f.kind, name: f.name, bytes: f.bytes, turn: f.turn, from: who(f.user_id), at: f.created_at, mine: f.user_id === viewerId,
      download: `/v1/collabs/${c.id}/files/${f.id}`,
    })),
  }));
}

const one = async (env, user, id) => (await collabViews(env, [await collabFor(env, user, id)], user.id))[0];

/** POST /v1/collabs {partner, title}. Someone you don't know yet has to say yes before anything is sent. */
export async function createCollab(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const partner = await userByHandle(env, str(b.partner, { min: 3, max: 21, name: 'partner' }));
  if (partner.id === user.id) fail(400, 'self');
  if (await blockedEither(env, user.id, partner.id)) fail(404, 'no_user');
  const title = str(b.title, { min: 1, max: 80, name: 'title' });
  const near = await canReach(env, user.id, partner.id);
  if (!near && partner.dm_from !== 'requests') fail(403, 'not_connected', `@${partner.handle} only works with people they follow or share a crew with`);
  const t = now(env);
  const waiting = (await env.DB.prepare(`SELECT COUNT(*) n FROM collabs WHERE owner_id = ? AND status = 'asked'`).bind(user.id).first()).n;
  if (!near && waiting >= RULES.collabsAsked) fail(429, 'request_limit', `${waiting} invites are still waiting for an answer`);
  const id = newId('b_');
  await runAll(env, [
    env.DB.prepare(`INSERT INTO collabs (id, title, owner_id, partner_id, turn_id, status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, title, user.id, partner.id, user.id, near ? 'open' : 'asked', t, t),
    notice(env, { to: partner.id, key: `collab:${id}`, kind: near ? 'collab_new' : 'collab_ask', actor: user.id, ref: id, body: title }),
  ]);
  return json({ collab: await one(env, user, id) }, 201);
}

/** POST /v1/collabs/:id/answer {yes} */
export async function answerCollab(request, env, id) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  if (c.status !== 'asked' || c.partner_id !== user.id) fail(409, 'collab_done');
  const yes = (await body(request)).yes !== false;
  const r = await env.DB.prepare(`UPDATE collabs SET status = ?, updated_at = ? WHERE id = ? AND status = 'asked' AND ${TOGETHER}`)
    .bind(yes ? 'open' : 'declined', now(env), id).run();
  if (!r.meta.changes) fail(409, 'collab_done');
  if (yes) await runAll(env, [notice(env, { to: c.owner_id, key: `collab:${id}`, kind: 'collab_yes', actor: user.id, ref: id, body: c.title })]);
  // Said no: it is gone from their side from now on.
  return json({ collab: (await collabViews(env, [{ ...c, status: yes ? 'open' : 'declined' }], user.id))[0] });
}

export async function listCollabs(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT * FROM collabs WHERE (owner_id = ?1 OR partner_id = ?1) AND status != 'declined' AND ${TOGETHER} ORDER BY status = 'done', updated_at DESC LIMIT 50`,
  ).bind(user.id).all()).results;
  return json({ collabs: await collabViews(env, rows, user.id) });
}

export async function getCollab(request, env, id) {
  const user = await requireUser(request, env);
  return json({ collab: await one(env, user, id) });
}

/** PUT /v1/collabs/:id/files?kind=beat|stem|take&name=... : only on your turn. */
export async function addFile(request, env, id, url) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  if (c.status !== 'open') fail(409, 'collab_done', c.status === 'asked' ? 'Wait for a yes first' : 'This collab is done');
  if (c.turn_id !== user.id) fail(409, 'not_your_turn', 'Wait for your partner to hand it back');
  const kind = url.searchParams.get('kind');
  if (!['beat', 'stem', 'take'].includes(kind)) fail(400, 'bad_kind');
  const name = str(url.searchParams.get('name') || '', { min: 1, max: 120, name: 'file name' }).replace(/[/\\]/g, '_');
  const upload = await incoming(request, RULES.maxCollabFileBytes);
  const fid = newId('f_');
  const t = now(env);
  await store(env, user, {
    kind: 'collab', upload, type: request.headers.get('content-type') || 'application/octet-stream',
    // A big file takes minutes. It belongs to the turn it was begun in, if that turn is still on when it is there.
    link: (key) => [
      env.DB.prepare(`INSERT INTO collab_files (id, collab_id, user_id, kind, name, key, bytes, turn, created_at)
                      SELECT ?1, id, ?2, ?3, ?4, ?5, ?6, turn_no, ?7 FROM collabs WHERE id = ?8 AND status = 'open' AND turn_id = ?2 AND turn_no = ?9 AND ${TOGETHER}`)
        .bind(fid, user.id, kind, name, key, upload.size, t, c.id, c.turn_no),
      env.DB.prepare(`UPDATE collabs SET updated_at = ? WHERE id = ? AND EXISTS (SELECT 1 FROM collab_files WHERE id = ?)`).bind(t, c.id, fid),
    ],
    linked: [`SELECT 1 FROM collab_files WHERE id = ?`, fid],
    refuse: () => fail(409, 'not_your_turn', 'The turn went over while this was sending. Ask for it back and send it again'),
  });
  return json({ id: fid }, 201);
}

/** DELETE /v1/collabs/:id/files/:file : whoever sent it takes it back. */
export async function removeFile(request, env, id, fileId) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id, { apart: true });
  const f = await env.DB.prepare(`SELECT * FROM collab_files WHERE id = ? AND collab_id = ?`).bind(fileId, c.id).first();
  if (!f || (f.user_id !== user.id && !c.together)) fail(404, 'no_file');
  if (f.user_id !== user.id) fail(403, 'not_yours');
  await drop(env, [f.key]);
  await env.DB.prepare(`DELETE FROM collab_files WHERE id = ?`).bind(f.id).run();
  return json({ ok: true });
}

/** POST /v1/collabs/:id/pass: hand the turn to the other person. */
export async function passTurn(request, env, id) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  if (c.status !== 'open') fail(409, 'collab_done');
  if (c.turn_id !== user.id) fail(409, 'not_your_turn');
  const other = otherIn(c, user.id);
  // The turn that was looked at is the one that goes over: a second request that crossed this one changes nothing.
  const r = await env.DB.prepare(`UPDATE collabs SET turn_id = ?, turn_no = turn_no + 1, updated_at = ? WHERE id = ? AND status = 'open' AND turn_id = ? AND turn_no = ? AND ${TOGETHER}`)
    .bind(other, now(env), c.id, user.id, c.turn_no).run();
  if (!r.meta.changes) fail(409, 'not_your_turn');
  await runAll(env, [notice(env, { to: other, key: `collab:${c.id}`, kind: 'collab_turn', actor: user.id, ref: c.id, body: c.title })]);
  return json({ collab: await one(env, user, id) });
}

/** POST /v1/collabs/:id/done. Its files stay a month, then make room. */
export async function finishCollab(request, env, id) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id);
  // Only the first time counts, or the files' month would start over. Whoever asked can take the question back.
  const r = await env.DB.prepare(`UPDATE collabs SET status = 'done', updated_at = ? WHERE id = ? AND (status = 'open' OR (status = 'asked' AND owner_id = ?)) AND ${TOGETHER}`)
    .bind(now(env), c.id, user.id).run();
  if (r.meta.changes && c.status === 'open') await runAll(env, [notice(env, { to: otherIn(c, user.id), key: `collab:${c.id}`, kind: 'collab_done', actor: user.id, ref: c.id, body: c.title })]);
  return json({ ok: true });
}

/** GET /v1/collabs/:id/files/:file. After a block, or a no, only what one sent oneself. */
export async function getFile(request, env, id, fileId) {
  const user = await requireUser(request, env);
  const c = await collabFor(env, user, id, { apart: true });
  const f = await env.DB.prepare(`SELECT * FROM collab_files WHERE id = ? AND collab_id = ?`).bind(fileId, c.id).first();
  if (!f || (!c.together && f.user_id !== user.id)) fail(404, 'no_file');
  return serveObject(request, env, f.key);
}
