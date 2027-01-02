// The open rooms, for 13 to 17 whose parent switched the chat on. Only rooms the team runs itself, only words, and only
// the lines youngWords.js lets through, both ways. No pictures, songs, links, profiles, likes, replies or lists of who is
// here, and no way from here to a private talk. Grown-ups in the room see what they write, and nothing that says how old they are.

import { requireUser } from './auth.js';
import { body, fail, json, newId, now, privateJson, str } from './util.js';
import { RULES } from './rules.js';
import { rulesAccepted } from './communityRules.js';
import { hiddenFromSql } from './graph.js';
import { runAll } from './notices.js';
import { rude, unfit } from './youngWords.js';

const PAGE = 60, LONGEST = 400;
const ROOM = `kind = 'public' AND official = 1 AND status = 'live'`;
const roomById = async (env, id) => (await env.DB.prepare(`SELECT id, name FROM rooms WHERE id = ? AND ${ROOM}`).bind(id).first()) || fail(404, 'no_room');

/** GET /v1/young/rooms */
export async function rooms(request, env) {
  await requireUser(request, env);
  const { results } = await env.DB.prepare(`SELECT id, name FROM rooms WHERE ${ROOM} ORDER BY created_at, id DESC`).all();
  return privateJson({ rooms: results });
}

/** A line as somebody under 18 gets it, or null when it stays out. Naming somebody who talks in this room is fine. */
function line(m, here) {
  const text = m.body.replace(/@([a-z0-9_.-]+)/gi, (all, h) => (here.has(h.toLowerCase()) ? h : all));
  return !text.trim() || unfit(text) || rude(m.handle) ? null : text;
}

/** GET /v1/young/rooms/:id/messages?before= */
export async function messages(request, env, id, url) {
  const user = await requireUser(request, env), room = await roomById(env, id), before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const { results } = await env.DB.prepare(`SELECT m.id, m.body, m.created_at, m.user_id, u.handle FROM room_messages m JOIN users u ON u.id = m.user_id AND u.banned = 0 AND u.deleted = 0
    WHERE m.room_id = ? AND m.status = 'live' AND m.created_at < ? ${hiddenFromSql('m.user_id')} ORDER BY m.created_at DESC LIMIT ${PAGE}`).bind(room.id, before, user.id, user.id).all();
  const here = new Set(results.map((m) => m.handle.toLowerCase()));
  return privateJson({
    name: room.name,
    messages: results.map((m) => ({ m, text: line(m, here) })).filter((x) => x.text !== null).reverse().map(({ m, text }) => ({ id: m.id, by: m.handle, body: text, at: m.created_at, mine: m.user_id === user.id })),
    next: results.length === PAGE ? results[PAGE - 1].created_at : null,
  });
}

/** POST /v1/young/rooms/:id/messages {body} */
export async function say(request, env, id) {
  const user = await requireUser(request, env), room = await roomById(env, id), b = await body(request), t = now(env);
  if (!(await rulesAccepted(env, user.id))) fail(403, 'rules_required', 'Read and accept the house rules, then try again');
  const text = str(b.body ?? '', { min: 1, max: LONGEST, name: 'message' }), no = unfit(text);
  if (no) fail(400, 'not_fit', no);
  // The last lines of theirs count as one with this, so that a number can't go out a few digits at a time.
  const { results } = await env.DB.prepare('SELECT body, created_at FROM room_messages WHERE user_id = ? AND created_at > ? ORDER BY created_at DESC LIMIT 50').bind(user.id, t - 10 * 60_000).all();
  if (results.filter((r) => r.created_at > t - 60_000).length >= RULES.roomMessagesPerMinute) fail(429, 'slow_down', 'Slow down a little');
  const together = [text, ...results.slice(0, 5).map((r) => r.body)].reverse().join(' ');
  if (results.length && unfit(together)) fail(400, 'not_fit', unfit(together));
  const mid = newId('n_');
  await runAll(env, [
    env.DB.prepare('INSERT INTO room_messages (id, room_id, user_id, body, created_at, touched_at) VALUES (?, ?, ?, ?, ?, ?)').bind(mid, room.id, user.id, text, t, t),
    env.DB.prepare('UPDATE rooms SET last_at = ?, last_by = ?, last_body = ? WHERE id = ?').bind(t, user.id, text.slice(0, 120), room.id),
  ]);
  return json({ id: mid, at: t }, 201);
}

const messageIn = async (env, id, mid) => (await env.DB.prepare(`SELECT id, user_id FROM room_messages WHERE id = ? AND room_id = ? AND status = 'live'`).bind(mid, (await roomById(env, id)).id).first()) || fail(404, 'no_message');
/** DELETE /v1/young/rooms/:id/messages/:mid: their own. */
export async function takeBack(request, env, id, mid) {
  const user = await requireUser(request, env), m = await messageIn(env, id, mid);
  if (m.user_id !== user.id) fail(403, 'not_yours');
  await runAll(env, [
    env.DB.prepare(`UPDATE room_messages SET status = 'removed', body = '', touched_at = ? WHERE id = ?`).bind(now(env), mid),
    env.DB.prepare(`UPDATE rooms SET last_body = 'Message deleted' WHERE id = ? AND last_by = ?`).bind(id, user.id),
  ]);
  return json({ ok: true });
}
/** PUT /v1/young/rooms/:id/messages/:mid/hide: nothing more from whoever wrote it, and nothing of theirs for that person. */
export async function hide(request, env, id, mid) {
  const user = await requireUser(request, env), m = await messageIn(env, id, mid);
  if (m.user_id === user.id) fail(400, 'self');
  await env.DB.prepare('INSERT OR IGNORE INTO blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)').bind(user.id, m.user_id, now(env)).run();
  return json({ ok: true });
}
/** DELETE /v1/young/hidden: everybody they hid, back again. */
export async function showAll(request, env) {
  const user = await requireUser(request, env);
  await env.DB.prepare('DELETE FROM blocks WHERE blocker_id = ?').bind(user.id).run();
  return json({ ok: true });
}
