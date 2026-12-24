// Chat: public rooms anyone signed in can find and join, private rooms that
// their owner invites people into, one room per crew, and one list that puts
// rooms and direct messages together. The app polls; at crew size that stays
// well inside D1's free reads.

import { fail, json, body, now, newId, str } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { blockedEither, canReach, hiddenFromSql } from './graph.js';

async function roomById(env, id) {
  const r = await env.DB.prepare(`SELECT * FROM rooms WHERE id = ? AND status = 'live'`).bind(id).first();
  if (!r) fail(404, 'no_room');
  return r;
}

async function memberRow(env, roomId, userId) {
  return env.DB.prepare(`SELECT * FROM room_members WHERE room_id = ? AND user_id = ?`).bind(roomId, userId).first();
}

async function inCrew(env, crewId, userId) {
  return !!(await env.DB.prepare(`SELECT 1 FROM crew_members WHERE crew_id = ? AND user_id = ?`).bind(crewId, userId).first());
}

/** Crew members are in their crew's room without joining; what came before counts as unread. */
async function ensureCrewMember(env, room, userId) {
  await env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at) VALUES (?, ?, 'member', ?, 0)`)
    .bind(room.id, userId, now(env)).run();
  return memberRow(env, room.id, userId);
}

/** Who may read a room, and who may post in it. */
async function access(env, room, user) {
  let m = await memberRow(env, room.id, user.id);
  if (room.kind === 'crew') {
    const ok = await inCrew(env, room.crew_id, user.id);
    if (!ok) fail(404, 'no_room');
    if (!m) m = await ensureCrewMember(env, room, user.id);
    return { member: m, canPost: true };
  }
  if (room.kind === 'private' && !m) fail(404, 'no_room'); // a private room you aren't in looks like no room
  return { member: m, canPost: !!m };
}

function canManage(user, member, room) {
  if (user.role === 'admin' || room?.owner_id === user.id) return true;
  return !!member && (member.role === 'owner' || member.role === 'mod');
}

async function memberCount(env, room) {
  if (room.kind === 'crew') {
    return (await env.DB.prepare(`SELECT COUNT(*) n FROM crew_members WHERE crew_id = ?`).bind(room.crew_id).first()).n;
  }
  return (await env.DB.prepare(`SELECT COUNT(*) n FROM room_members WHERE room_id = ?`).bind(room.id).first()).n;
}

async function lastMessage(env, roomId, viewerId) {
  return env.DB.prepare(
    `SELECT m.body, m.created_at, u.handle FROM room_messages m JOIN users u ON u.id = m.user_id
      WHERE m.room_id = ? AND m.status = 'live' ${hiddenFromSql('m.user_id')}
      ORDER BY m.created_at DESC LIMIT 1`,
  ).bind(roomId, viewerId, viewerId).first();
}

async function unreadIn(env, roomId, viewerId, since) {
  return (await env.DB.prepare(
    `SELECT COUNT(*) n FROM room_messages m WHERE m.room_id = ? AND m.status = 'live' AND m.created_at > ? AND m.user_id != ?
      ${hiddenFromSql('m.user_id')}`,
  ).bind(roomId, since, viewerId, viewerId, viewerId).first()).n;
}

async function roomView(env, room, viewer, member) {
  const last = await lastMessage(env, room.id, viewer.id);
  return {
    id: room.id,
    kind: room.kind,
    name: room.name,
    topic: room.topic,
    members: await memberCount(env, room),
    joined: !!member,
    role: member?.role || null,
    canManage: canManage(viewer, member, room),
    lastAt: last?.created_at ?? room.last_at,
    last: last ? { handle: last.handle, body: last.body.slice(0, 120) } : null,
    unread: member ? await unreadIn(env, room.id, viewer.id, member.last_read_at) : 0,
  };
}

/** POST /v1/rooms {name, topic?, kind: public|private} */
export async function createRoom(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const kind = b.kind === 'private' ? 'private' : b.kind === 'public' ? 'public' : fail(400, 'bad_kind');
  const name = str(b.name, { min: 2, max: 40, name: 'room name' });
  const topic = b.topic ? str(b.topic, { max: 200, name: 'topic' }) : '';
  const owned = (await env.DB.prepare(`SELECT COUNT(*) n FROM rooms WHERE owner_id = ? AND kind = ? AND status = 'live'`)
    .bind(user.id, kind).first()).n;
  const limit = kind === 'public' ? RULES.publicRoomsPerUser : RULES.privateRoomsPerUser;
  if (user.role !== 'admin' && owned >= limit) fail(409, 'room_limit', `You can run ${limit} ${kind} rooms at a time`);
  if (kind === 'public') {
    const clash = await env.DB.prepare(`SELECT 1 FROM rooms WHERE kind = 'public' AND status = 'live' AND lower(name) = lower(?)`).bind(name).first();
    if (clash) fail(409, 'room_name_taken', 'A public room already has that name');
  }
  const id = newId('m_');
  const t = now(env);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO rooms (id, kind, name, topic, owner_id, created_at, last_at) VALUES (?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, kind, name, topic, user.id, t, t),
    env.DB.prepare(`INSERT INTO room_members (room_id, user_id, role, joined_at, last_read_at) VALUES (?, ?, 'owner', ?, ?)`)
      .bind(id, user.id, t, t),
  ]);
  const room = await roomById(env, id);
  return json({ room: await roomView(env, room, user, await memberRow(env, id, user.id)) }, 201);
}

/** GET /v1/rooms?q= : the public room directory, busiest first. */
export async function listRooms(request, env, url) {
  const user = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').trim().toLowerCase();
  const rows = (await env.DB.prepare(
    `SELECT * FROM rooms WHERE kind = 'public' AND status = 'live' AND (? = '' OR lower(name) LIKE ? OR lower(topic) LIKE ?)
      ORDER BY last_at DESC LIMIT 50`,
  ).bind(q, `%${q}%`, `%${q}%`).all()).results;
  const out = [];
  for (const r of rows) out.push(await roomView(env, r, user, await memberRow(env, r.id, user.id)));
  return json({ rooms: out });
}

/** GET /v1/rooms/:id : the room and its people. */
export async function getRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member } = await access(env, room, user);
  const people = room.kind === 'crew'
    ? (await env.DB.prepare(
      `SELECT u.handle, u.display_name, m.role FROM crew_members m JOIN users u ON u.id = m.user_id WHERE m.crew_id = ? AND u.banned = 0
        ORDER BY m.joined_at LIMIT 200`,
    ).bind(room.crew_id).all()).results
    : (await env.DB.prepare(
      `SELECT u.handle, u.display_name, m.role FROM room_members m JOIN users u ON u.id = m.user_id WHERE m.room_id = ? AND u.banned = 0
        ORDER BY m.role = 'owner' DESC, m.role = 'mod' DESC, m.joined_at LIMIT 200`,
    ).bind(room.id).all()).results;
  return json({
    room: await roomView(env, room, user, member),
    people: people.map((p) => ({ handle: p.handle, displayName: p.display_name, role: p.role })),
  });
}

/** POST /v1/rooms/:id/join : public rooms only. */
export async function joinRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind !== 'public') fail(404, 'no_room');
  const t = now(env);
  await env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at) VALUES (?, ?, 'member', ?, ?)`)
    .bind(room.id, user.id, t, t).run();
  return json({ room: await roomView(env, room, user, await memberRow(env, room.id, user.id)) });
}

/** POST /v1/rooms/:id/leave. An owner leaving a private room closes it. */
export async function leaveRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind === 'crew') fail(409, 'crew_room', 'Leave the crew to leave its room');
  const m = await memberRow(env, room.id, user.id);
  if (!m) return json({ ok: true });
  if (m.role === 'owner') {
    // Hand a public room to its longest-standing member; a private one closes.
    const next = room.kind === 'public'
      ? await env.DB.prepare(`SELECT user_id FROM room_members WHERE room_id = ? AND user_id != ? ORDER BY role = 'mod' DESC, joined_at LIMIT 1`)
        .bind(room.id, user.id).first()
      : null;
    if (next) {
      await env.DB.batch([
        env.DB.prepare(`UPDATE room_members SET role = 'owner' WHERE room_id = ? AND user_id = ?`).bind(room.id, next.user_id),
        env.DB.prepare(`UPDATE rooms SET owner_id = ? WHERE id = ?`).bind(next.user_id, room.id),
      ]);
    } else {
      await env.DB.prepare(`UPDATE rooms SET status = 'removed' WHERE id = ?`).bind(room.id).run();
    }
  }
  await env.DB.prepare(`DELETE FROM room_members WHERE room_id = ? AND user_id = ?`).bind(room.id, user.id).run();
  return json({ ok: true });
}

async function userByHandle(env, handle) {
  const u = await env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();
  if (!u || u.banned) fail(404, 'no_user');
  return u;
}

/** POST /v1/rooms/:id/members {handle}: owners and mods add people to a private room. */
export async function addMember(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind !== 'private') fail(409, 'not_private', 'People join public rooms themselves');
  const { member } = await access(env, room, user);
  if (!canManage(user, member, room)) fail(403, 'not_manager');
  const b = await body(request);
  const other = await userByHandle(env, String(b.handle || '').replace(/^@/, ''));
  // Same rule as direct messages: no adding strangers.
  if (!(await canReach(env, user.id, other.id))) fail(403, 'not_connected', 'You can add mutual follows and crew members');
  const n = (await env.DB.prepare(`SELECT COUNT(*) n FROM room_members WHERE room_id = ?`).bind(room.id).first()).n;
  if (n >= RULES.privateRoomMax) fail(409, 'room_full');
  await env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`)
    .bind(room.id, other.id, now(env)).run();
  return json({ ok: true }, 201);
}

/** DELETE /v1/rooms/:id/members/:handle : owners and mods remove someone. */
export async function removeMember(request, env, id, handle) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind === 'crew') fail(409, 'crew_room');
  const { member } = await access(env, room, user);
  if (!canManage(user, member, room)) fail(403, 'not_manager');
  const other = await userByHandle(env, handle);
  const om = await memberRow(env, room.id, other.id);
  if (!om) return json({ ok: true });
  if (om.role === 'owner') fail(403, 'owner');
  if (om.role === 'mod' && member?.role !== 'owner' && user.role !== 'admin') fail(403, 'not_owner');
  await env.DB.prepare(`DELETE FROM room_members WHERE room_id = ? AND user_id = ?`).bind(room.id, other.id).run();
  return json({ ok: true });
}

/** POST /v1/rooms/:id/mods {handle, on}: the owner names helpers. */
export async function setMod(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const m = await memberRow(env, room.id, user.id);
  if (m?.role !== 'owner' && user.role !== 'admin') fail(403, 'not_owner');
  const b = await body(request);
  const other = await userByHandle(env, String(b.handle || '').replace(/^@/, ''));
  const om = await memberRow(env, room.id, other.id);
  if (!om || om.role === 'owner') fail(404, 'not_member');
  await env.DB.prepare(`UPDATE room_members SET role = ? WHERE room_id = ? AND user_id = ?`)
    .bind(b.on === false ? 'member' : 'mod', room.id, other.id).run();
  return json({ ok: true });
}

/** GET /v1/rooms/:id/messages?after=ms : newest 100, or what came after [after]. */
export async function roomMessages(request, env, id, url) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member, canPost } = await access(env, room, user);
  const after = Number(url.searchParams.get('after') || 0);
  const rows = (await env.DB.prepare(
    `SELECT m.id, m.body, m.created_at, m.user_id, u.handle, u.display_name FROM room_messages m JOIN users u ON u.id = m.user_id
      WHERE m.room_id = ? AND m.status = 'live' AND m.created_at > ? ${hiddenFromSql('m.user_id')}
      ORDER BY m.created_at DESC LIMIT 100`,
  ).bind(room.id, after, user.id, user.id).all()).results.reverse();
  if (member) {
    await env.DB.prepare(`UPDATE room_members SET last_read_at = ? WHERE room_id = ? AND user_id = ?`).bind(now(env), room.id, user.id).run();
  }
  const manage = canManage(user, member, room);
  return json({
    canPost,
    messages: rows.map((m) => ({
      id: m.id,
      body: m.body,
      at: m.created_at,
      mine: m.user_id === user.id,
      canRemove: m.user_id === user.id || manage,
      from: { handle: m.handle, displayName: m.display_name },
    })),
  });
}

/** POST /v1/rooms/:id/messages {body} */
export async function sendRoomMessage(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { canPost } = await access(env, room, user);
  if (!canPost) fail(403, 'join_first', 'Join the room to post');
  const b = await body(request);
  const text = str(b.body, { min: 1, max: RULES.messageMax, name: 'message' }).trim();
  if (!text) fail(400, 'empty');
  const t = now(env);
  const recent = (await env.DB.prepare(`SELECT COUNT(*) n FROM room_messages WHERE user_id = ? AND created_at > ?`)
    .bind(user.id, t - 60_000).first()).n;
  if (recent >= RULES.roomMessagesPerMinute) fail(429, 'slow_down', 'Slow down a little');
  const mid = newId('n_');
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO room_messages (id, room_id, user_id, body, created_at) VALUES (?, ?, ?, ?, ?)`).bind(mid, room.id, user.id, text, t),
    env.DB.prepare(`UPDATE rooms SET last_at = ? WHERE id = ?`).bind(t, room.id),
    env.DB.prepare(`UPDATE room_members SET last_read_at = ? WHERE room_id = ? AND user_id = ?`).bind(t, room.id, user.id),
  ]);
  return json({ id: mid, at: t }, 201);
}

/** DELETE /v1/rooms/:id/messages/:mid : the writer, a room owner or mod, or an admin. */
export async function removeRoomMessage(request, env, id, mid) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member } = await access(env, room, user);
  const m = await env.DB.prepare(`SELECT * FROM room_messages WHERE id = ? AND room_id = ?`).bind(mid, room.id).first();
  if (!m) fail(404, 'no_message');
  if (m.user_id !== user.id && !canManage(user, member, room)) fail(403, 'not_yours');
  await env.DB.prepare(`UPDATE room_messages SET status = 'removed' WHERE id = ?`).bind(mid).run();
  return json({ ok: true });
}

/** GET /v1/crews/:slug/room : the crew's own room, made the first time someone opens it. */
export async function crewRoom(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await env.DB.prepare(`SELECT * FROM crews WHERE slug = ?`).bind(slug).first();
  if (!crew || !(await inCrew(env, crew.id, user.id))) fail(404, 'no_room');
  let room = await env.DB.prepare(`SELECT * FROM rooms WHERE crew_id = ?`).bind(crew.id).first();
  if (!room) {
    const t = now(env);
    await env.DB.prepare(
      `INSERT OR IGNORE INTO rooms (id, kind, name, topic, owner_id, crew_id, created_at, last_at) VALUES (?, 'crew', ?, '', ?, ?, ?, ?)`,
    ).bind(newId('m_'), crew.name, crew.owner_id, crew.id, t, t).run();
    room = await env.DB.prepare(`SELECT * FROM rooms WHERE crew_id = ?`).bind(crew.id).first();
  }
  const { member } = await access(env, room, user);
  return json({ room: await roomView(env, room, user, member) });
}

/**
 * GET /v1/chats : rooms you're in and your direct messages in one list,
 * newest activity first. Crew rooms show up once someone has opened them.
 */
export async function chats(request, env) {
  const user = await requireUser(request, env);
  const out = [];
  const mine = (await env.DB.prepare(
    `SELECT r.* FROM rooms r JOIN room_members m ON m.room_id = r.id WHERE m.user_id = ? AND r.status = 'live'`,
  ).bind(user.id).all()).results;
  const crewRooms = (await env.DB.prepare(
    `SELECT r.* FROM rooms r JOIN crew_members c ON c.crew_id = r.crew_id WHERE c.user_id = ? AND r.status = 'live'`,
  ).bind(user.id).all()).results;
  const seen = new Set();
  for (const r of [...mine, ...crewRooms]) {
    if (seen.has(r.id)) continue;
    seen.add(r.id);
    let m = await memberRow(env, r.id, user.id);
    if (!m && r.kind === 'crew') m = await ensureCrewMember(env, r, user.id);
    const v = await roomView(env, r, user, m);
    out.push({ type: 'room', at: v.lastAt, room: v });
  }
  const dms = (await env.DB.prepare(
    `SELECT other, MAX(created_at) last_at, SUM(unread) unread FROM (
        SELECT to_id other, created_at, 0 unread FROM messages WHERE from_id = ?1 AND status = 'live'
        UNION ALL
        SELECT from_id other, created_at, (read_at IS NULL) unread FROM messages WHERE to_id = ?1 AND status = 'live'
     ) GROUP BY other ORDER BY last_at DESC LIMIT 50`,
  ).bind(user.id).all()).results;
  for (const d of dms) {
    if (await blockedEither(env, user.id, d.other)) continue;
    const u = await env.DB.prepare(`SELECT handle, display_name FROM users WHERE id = ?`).bind(d.other).first();
    if (!u) continue;
    const last = await env.DB.prepare(
      `SELECT body, from_id FROM messages WHERE status = 'live' AND ((from_id = ?1 AND to_id = ?2) OR (from_id = ?2 AND to_id = ?1))
        ORDER BY created_at DESC LIMIT 1`,
    ).bind(user.id, d.other).first();
    out.push({
      type: 'dm',
      at: d.last_at,
      dm: {
        handle: u.handle,
        displayName: u.display_name,
        unread: d.unread,
        last: last ? { mine: last.from_id === user.id, body: last.body.slice(0, 120) } : null,
      },
    });
  }
  out.sort((a, b) => b.at - a.at);
  return json({ chats: out });
}
