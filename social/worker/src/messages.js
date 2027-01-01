import * as ambassador from './ambassador.js';
import { react, grouped } from './chatReactions.js';
// Direct messages, and the one list that puts them together with rooms.
// People who follow each other or share a crew just write. Anyone else can
// send one message, which waits as a request until it is answered.

import { fail, json, privateJson, body, now, newId, str, DAY } from './util.js';
import { requireUser } from './auth.js';
import { readAgeCapabilities } from './age.js';
import { RULES } from './rules.js';
import { blockedEither, canReach, hiddenIds, hiddenFromSql, userByHandle } from './graph.js';
import { person, personCols } from './views.js';
import { runAll } from './notices.js';
import { attachment, attachViews, lineFor } from './attach.js';
import { myRooms } from './rooms.js';

const threads = (env, a, b) => env.DB.prepare(`SELECT * FROM dm_threads WHERE (user_id = ?1 AND other_id = ?2) OR (user_id = ?2 AND other_id = ?1)`).bind(a, b).all()
  .then(({ results }) => [results.find((r) => r.user_id === a) ?? null, results.find((r) => r.user_id === b) ?? null]);

/** How [user] may write to [other]: 'yes', 'request' (one message, then wait), 'waiting', or 'no'. */
async function standing(env, user, other) {
  if (user.id === other.id || (await blockedEither(env, user.id, other.id))) return 'no';
  const [mine, theirs] = await threads(env, user.id, other.id);
  // Answering a request is a yes to it, and a talk that was let in stays open.
  if (mine && theirs?.request === 0) return 'yes';
  if (await canReach(env, user.id, other.id)) return 'yes';
  if (theirs) return 'waiting';
  return other.dm_from === 'requests' ? 'request' : 'no';
}

/** GET /v1/chats?box=requests : rooms you're in and direct messages in one list, newest first. */
export async function chats(request, env, url) {
  const user = await requireUser(request, env);
  const requests = url.searchParams.get('box') === 'requests';
  const hidden = await hiddenIds(env, user.id);
  const t = now(env);
  const rows = (await env.DB.prepare(
    `SELECT d.*, ${personCols('u', 'u')}, u.last_active, u.hide_online FROM dm_threads d JOIN users u ON u.id = d.other_id AND u.banned = 0 AND u.deleted = 0
      WHERE d.user_id = ? AND d.request < 2 ORDER BY d.last_at DESC LIMIT 150`,
  ).bind(user.id).all()).results.filter((r) => !hidden.has(r.other_id));
  const dms = rows.filter((r) => (r.request === 1) === requests).map((r) => ({
    type: 'dm',
    at: r.last_at,
    dm: {
      ...person(r, 'u', t),
      online: !r.hide_online && r.last_active > t - RULES.onlineMs,
      unread: r.unread,
      muted: !!r.muted,
      last: { mine: !!r.last_mine, body: r.last_body },
    },
  }));
  const dm = !requests && await ambassador.welcome(env,user);
  if (dm) dms.push({ type:'dm', at: dm.at, dm });
  const rooms = requests ? [] : (await myRooms(env, user, hidden)).map((room) => ({ type: 'room', at: room.lastAt, room }));
  return privateJson({
    chats: [...dms, ...rooms].sort((a, b) => b.at - a.at),
    requests: rows.filter((r) => r.request === 1).length,
  });
}

/** GET /v1/messages : direct messages only, as the first version of the app asked for them. */
export async function inbox(request, env) {
  const user = await requireUser(request, env);
  const hidden = await hiddenIds(env, user.id);
  const rows = (await env.DB.prepare(
    `SELECT d.*, u.handle, u.display_name FROM dm_threads d JOIN users u ON u.id = d.other_id AND u.banned = 0 AND u.deleted = 0 WHERE d.user_id = ? AND d.request < 2 ORDER BY d.last_at DESC LIMIT 50`,
  ).bind(user.id).all()).results;
  const dm = await ambassador.welcome(env,user);
  if (dm) rows.push({ handle: dm.handle, display_name: dm.displayName, last_at: dm.at, unread: dm.unread });
  return privateJson({
    conversations: rows.sort((a,b) => b.last_at-a.last_at).filter((r) => !hidden.has(r.other_id)).map((r) => ({ handle: r.handle, displayName: r.display_name, lastAt: r.last_at, unread: r.unread })),
  });
}

const PAGE = 60;

/** GET /v1/messages/:handle : the newest, ?before=ms for older, or ?since=ms for what changed. */
export async function thread(request, env, handle, url) {
  const user = await requireUser(request, env);
  if (ambassador.named(handle) && ambassador.enabled(env)) return ambassador.thread(env,user,url);
  const other = await userByHandle(env, handle);
  if (await blockedEither(env, user.id, other.id)) fail(404, 'no_user');
  const since = Number(url.searchParams.get('since')) || 0;
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const t = now(env);
  const pair = `((from_id = ?1 AND to_id = ?2) OR (from_id = ?2 AND to_id = ?1))`;
  const rows = (await env.DB.prepare(since
    ? `SELECT * FROM messages WHERE ${pair} AND touched_at > ?3 ORDER BY touched_at DESC LIMIT 200`
    : `SELECT * FROM messages WHERE ${pair} AND status = 'live' AND created_at < ?3 ORDER BY created_at DESC LIMIT ${PAGE}`)
    .bind(user.id, other.id, since ? since - 3000 : before).all()).results.sort((a, b) => a.created_at - b.created_at);
  const [mine] = await threads(env, user.id, other.id);
  if (mine?.unread) {
    await env.DB.batch([
      env.DB.prepare(`UPDATE messages SET read_at = ?1, touched_at = ?1 WHERE to_id = ?2 AND from_id = ?3 AND read_at IS NULL`).bind(t, user.id, other.id),
      env.DB.prepare(`UPDATE dm_threads SET unread = 0 WHERE user_id = ? AND other_id = ?`).bind(user.id, other.id),
    ]);
  }
  const how = await standing(env, user, other);
  const sent = await attachViews(env, rows.map((r) => r.attach), user.id);
  const reactions = await grouped(env, 'dm', rows, user.id);
  return privateJson({
    with: {
      id: other.id, handle: other.handle, displayName: other.display_name, avatar: other.avatar ? `/i/${other.avatar}` : null, verified: !!other.verified,
      online: !other.hide_online && other.last_active > t - RULES.onlineMs, seen: other.hide_online ? null : other.last_active || null,
    },
    canSend: how === 'yes' || how === 'request',
    how,
    request: mine?.request === 1, // they wrote first and you haven't said yes
    muted: !!mine?.muted,
    cursor: rows.reduce((a, r) => Math.max(a, r.touched_at), since || t - 3000),
    more: !since && rows.length === PAGE,
    messages: rows.map((m) => (m.status !== 'live' ? { id: m.id, gone: true } : {
      reactions: reactions.get(m.id) || [],
      id: m.id, mine: m.from_id === user.id, body: m.body, at: m.created_at, liked: !!m.liked, attach: sent.get(m.attach) ?? null,
      read: m.from_id === user.id ? !!m.read_at : undefined,
    })),
  });
}

/** POST /v1/messages/:handle {body, attach?} */
export async function send(request, env, handle) {
  const user = await requireUser(request, env);
  const other = await userByHandle(env, handle);
  const how = await standing(env, user, other);
  if (how === 'waiting') fail(403, 'waiting', `Wait for @${other.handle} to answer your first message`);
  if (how === 'no') fail(403, 'not_connected', `@${other.handle} only gets messages from people they follow or share a crew with`);
  const b = await body(request);
  const attach = await attachment(env, b.attach, user.id);
  const text = str(b.body ?? '', { min: attach ? 0 : 1, max: RULES.messageMax, name: 'message' });
  const t = now(env);
  const [minute, day] = (await env.DB.batch([
    env.DB.prepare(`SELECT COUNT(*) n FROM messages WHERE from_id = ? AND created_at > ?`).bind(user.id, t - 60_000),
    env.DB.prepare(`SELECT COUNT(*) n FROM dm_threads WHERE other_id = ? AND request > 0 AND last_mine = 0 AND last_at > ?`).bind(user.id, t - DAY),
  ])).map((r) => r.results[0].n);
  if (minute >= RULES.messagesPerMinute) fail(429, 'slow_down', 'Slow down a little');
  if (how === 'request' && day >= RULES.requestsPerDay) fail(429, 'request_limit', `Up to ${RULES.requestsPerDay} new people a day`);
  const id = newId('d_');
  const line = lineFor(text, attach).slice(0, 120);
  const [sent] = await env.DB.batch([
    // The block and account states may have changed while the body was read.
    env.DB.prepare(`INSERT INTO messages (id, from_id, to_id, body, created_at, touched_at, attach)
      SELECT ?1, ?2, ?3, ?4, ?5, ?5, ?6
      WHERE EXISTS (SELECT 1 FROM users WHERE id = ?2 AND banned = 0 AND deleted = 0 AND muted_until <= ?5 AND age_hold = 0)
        AND EXISTS (SELECT 1 FROM users WHERE id = ?3 AND banned = 0 AND deleted = 0 AND (?7 = 0 OR dm_from = 'requests'))
        AND (?7 = 0 OR NOT EXISTS (SELECT 1 FROM dm_threads WHERE user_id = ?3 AND other_id = ?2))
        AND NOT EXISTS (SELECT 1 FROM blocks WHERE (blocker_id = ?2 AND blocked_id = ?3) OR (blocker_id = ?3 AND blocked_id = ?2))`
    ).bind(id, user.id, other.id, text, t, attach, how === 'request' ? 1 : 0),
    env.DB.prepare(
      `INSERT INTO dm_threads (user_id, other_id, last_at, last_mine, last_body)
       SELECT ?, ?, ?, 1, ? WHERE EXISTS (SELECT 1 FROM messages WHERE id = ?)
       ON CONFLICT (user_id, other_id) DO UPDATE SET last_at = excluded.last_at, last_mine = 1, last_body = excluded.last_body, request = 0`,
    ).bind(user.id, other.id, t, line, id),
    env.DB.prepare(
      `INSERT INTO dm_threads (user_id, other_id, last_at, last_mine, last_body, unread, request)
       SELECT ?, ?, ?, 0, ?, 1, ? WHERE EXISTS (SELECT 1 FROM messages WHERE id = ?)
       ON CONFLICT (user_id, other_id) DO UPDATE SET last_at = excluded.last_at, last_mine = 0, last_body = excluded.last_body, unread = unread + 1`,
    ).bind(other.id, user.id, t, line, how === 'request' ? 1 : 0, id),
  ]);
  if (!sent.meta.changes) fail(403, 'contact_unavailable', 'This conversation is unavailable');
  return json({ id, at: t }, 201);
}

/** POST /v1/messages/:handle/accept {yes}: lets a request in, or turns it down without telling them. */
export async function answerRequest(request, env, handle) {
  const user = await requireUser(request, env);
  const other = await userByHandle(env, handle);
  if (await blockedEither(env, user.id, other.id)) fail(404, 'no_user');
  const b = await body(request);
  await env.DB.prepare(`UPDATE dm_threads SET request = ?, unread = 0 WHERE user_id = ? AND other_id = ? AND request = 1`).bind(b.yes === false ? 2 : 0, user.id, other.id).run();
  return json({ ok: true });
}

export async function muteThread(request, env, handle, on) {
  const user = await requireUser(request, env);
  if (ambassador.named(handle) && ambassador.enabled(env)) {
    if (!await ambassador.welcome(env,user)) fail(404,'no_user');
    await env.DB.prepare("UPDATE ambassador_events SET muted=?,seen=1 WHERE member=? AND kind='welcome'").bind(+on,user.id).run();
    return privateJson({ok:true});
  }
  const other = await userByHandle(env, handle);
  await env.DB.prepare(`UPDATE dm_threads SET muted = ? WHERE user_id = ? AND other_id = ?`).bind(on ? 1 : 0, user.id, other.id).run();
  return json({ ok: true });
}

/** PUT or DELETE /v1/dm/:id/like: a heart from whoever got it. DELETE /v1/dm/:id: the writer takes it back. */
export async function likeMessage(request, env, id, on, emoji) {
  const user = await requireUser(request, env);
  if (on && emoji === undefined && !(await readAgeCapabilities(env, user)).contact) fail(403, 'age_restricted');
  const active = `EXISTS (SELECT 1 FROM users u WHERE u.id = from_id AND u.banned = 0 AND u.deleted = 0)
    ${hiddenFromSql('from_id')}`;
  if (emoji !== undefined) {
    const m = await env.DB.prepare(`SELECT 1 FROM messages WHERE id = ? AND to_id = ? AND status = 'live' AND ${active}`)
      .bind(id, user.id, user.id, user.id).first();
    if (!m) fail(404, 'no_message');
    return react(env, 'dm', id, user.id, emoji, on);
  }
  const r = await env.DB.prepare(`UPDATE messages SET liked = ?, touched_at = ? WHERE id = ? AND to_id = ? AND status = 'live' AND ${active}`)
    .bind(on ? 1 : 0, now(env), id, user.id, user.id, user.id).run();
  if (!r.meta.changes) fail(404, 'no_message');
  return json({ ok: true });
}

export async function removeMessage(request, env, id) {
  const user = await requireUser(request, env);
  const m = await env.DB.prepare(`SELECT * FROM messages WHERE id = ? AND from_id = ? AND status = 'live'`).bind(id, user.id).first();
  if (!m) fail(404, 'no_message');
  await runAll(env, [
    env.DB.prepare(`UPDATE messages SET status = 'removed', body = '', attach = NULL, touched_at = ? WHERE id = ?`).bind(now(env), id),
    env.DB.prepare(`UPDATE dm_threads SET last_body = 'Message deleted' WHERE last_at = ? AND ((user_id = ? AND other_id = ?) OR (user_id = ? AND other_id = ?))`)
      .bind(m.created_at, m.from_id, m.to_id, m.to_id, m.from_id),
    !m.read_at && env.DB.prepare(`UPDATE dm_threads SET unread = MAX(0, unread - 1) WHERE user_id = ? AND other_id = ?`).bind(m.to_id, m.from_id),
  ]);
  return json({ ok: true });
}
