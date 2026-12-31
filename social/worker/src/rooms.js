import { react, grouped } from './chatReactions.js';
// Chat rooms: public ones anyone signed in can find and join, private ones
// their owner invites people into, and one per crew. An open room asks only
// for what changed since it last looked, so a busy room stays cheap.

import { fail, json, privateJson, body, now, newId, str } from './util.js';
import { requireUser, rank } from './auth.js';
import { logged } from './team.js';
import { readAgeCapabilities } from './age.js';
import { RULES } from './rules.js';
import { blockedEither, canReach, hiddenFromSql, hiddenIds, userByHandle, withFollowing } from './graph.js';
import { person, personCols, imagePath, privateImagePath } from './views.js';
import { runAll } from './notices.js';
import { setPicture } from './media.js';
import { attachment, attachViews, lineFor } from './attach.js';
import { mentions } from './tracks.js';
import { closest } from './find.js';

async function roomById(env, id) {
  const r = await env.DB.prepare(`SELECT * FROM rooms WHERE id = ? AND status = 'live'`).bind(id).first();
  if (!r) fail(404, 'no_room');
  return r;
}

const memberRow = (env, roomId, userId) =>
  env.DB.prepare(`SELECT * FROM room_members WHERE room_id = ? AND user_id = ?`).bind(roomId, userId).first();

/** Who may read a room, and who may post in it. */
async function access(env, room, user) {
  const m = await memberRow(env, room.id, user.id);
  // A private room or a crew's that you aren't in looks like no room.
  if (room.kind === 'crew' && !(await env.DB.prepare(
    `SELECT 1 FROM crew_members m JOIN crews c ON c.id = m.crew_id
     WHERE m.crew_id = ? AND m.user_id = ? AND c.status = 'live'`,
  ).bind(room.crew_id, user.id).first())) fail(404, 'no_room');
  if (room.kind !== 'public' && !m) fail(404, 'no_room');
  return { member: m, canPost: !!m };
}

function canManage(user, member, room) {
  // The team keeps the open rooms clean; what goes on in a private one is its own business, short of an admin.
  if (rank(user) >= (room?.kind === 'public' ? 1 : 2) || room?.owner_id === user.id) return true;
  return !!member && (member.role === 'owner' || member.role === 'mod');
}

// A room as a list shows it, read together with the viewer's own row in it.
const LIST = `r.*, m.role my_role, m.last_read_at, m.muted, ${personCols('u', 'l')},
  CASE WHEN m.room_id IS NULL OR r.last_at <= m.last_read_at THEN 0 ELSE
    (SELECT COUNT(*) FROM (SELECT 1 FROM room_messages x JOIN users a ON a.id = x.user_id AND a.banned = 0 AND a.deleted = 0
      WHERE x.room_id = r.id AND x.created_at > m.last_read_at AND x.user_id != ?1 AND x.status = 'live'
      ${hiddenFromSql('x.user_id').replaceAll('?', '?1')} LIMIT 100)) END unread`;
const LIST_FROM = `FROM rooms r LEFT JOIN room_members m ON m.room_id = r.id AND m.user_id = ?1 LEFT JOIN users u ON u.id = r.last_by AND u.banned = 0 AND u.deleted = 0`;

function roomJson(r, viewer, hidden = new Set()) {
  const shown = r.last_by && !hidden.has(r.last_by) && r.l_handle;
  return {
    id: r.id,
    kind: r.kind,
    name: r.name,
    topic: r.topic,
    picture: r.kind === 'private' ? privateImagePath(r.picture) : imagePath(r.picture),
    official: !!r.official,
    members: r.members_n,
    joined: !!r.my_role,
    role: r.my_role ?? null,
    muted: !!r.muted,
    canManage: canManage(viewer, r.my_role ? { role: r.my_role } : null, r),
    lastAt: r.last_at,
    last: shown ? { handle: r.l_handle, name: r.l_name, body: r.last_body } : null,
    unread: r.unread,
  };
}

async function roomView(env, id, viewer) {
  const r = await env.DB.prepare(`SELECT ${LIST} ${LIST_FROM} WHERE r.id = ?2`).bind(viewer.id, id).first();
  return roomJson(r, viewer, await hiddenIds(env, viewer.id));
}

/** The rooms [viewer] is in, for the list of conversations. */
export async function myRooms(env, viewer, hidden) {
  const missing = (await env.DB.prepare(
    `SELECT c.id FROM crews c JOIN crew_members cm ON cm.crew_id = c.id
     LEFT JOIN rooms r ON r.crew_id = c.id
     LEFT JOIN room_members rm ON rm.room_id = r.id AND rm.user_id = cm.user_id
     WHERE cm.user_id = ? AND c.status = 'live' AND rm.room_id IS NULL`,
  ).bind(viewer.id).all()).results;
  for (const crew of missing) await ensureCrewRoom(env, crew.id);
  const rows = (await env.DB.prepare(`SELECT ${LIST} ${LIST_FROM}
    WHERE r.status = 'live' AND m.room_id IS NOT NULL AND (r.kind != 'crew' OR EXISTS (
      SELECT 1 FROM crew_members cm JOIN crews c ON c.id = cm.crew_id
      WHERE cm.crew_id = r.crew_id AND cm.user_id = ?1 AND c.status = 'live'
    )) ORDER BY r.last_at DESC LIMIT 100`)
    .bind(viewer.id).all()).results;
  return rows.map((r) => roomJson(r, viewer, hidden));
}

/** POST /v1/rooms {name, topic?, kind: public|private, people?: [handles]} */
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
  const people = [];
  for (const h of (kind === 'private' && Array.isArray(b.people) ? b.people : []).slice(0, 30)) {
    const u = await userByHandle(env, h);
    if (!(await canReach(env, user.id, u.id))) fail(403, 'not_connected', `You can add @${u.handle} once you follow each other or share a crew`);
    if (!people.includes(u.id)) people.push(u.id);
  }
  const id = newId('m_');
  const t = now(env);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO rooms (id, kind, name, topic, owner_id, created_at, last_at) VALUES (?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, kind, name, topic, user.id, t, t),
    env.DB.prepare(`INSERT INTO room_members (room_id, user_id, role, joined_at, last_read_at) VALUES (?, ?, 'owner', ?, ?)`)
      .bind(id, user.id, t, t),
    ...people.map((p) => env.DB.prepare(`INSERT INTO room_members (room_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(id, p, t)),
  ]);
  return json({ room: await roomView(env, id, user) }, 201);
}

/** GET /v1/rooms?q= : the public room directory, the team's own first, then the busiest. */
export async function listRooms(request, env, url) {
  const user = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').trim().slice(0, 60);
  const rows = (await env.DB.prepare(
    `SELECT ${LIST} ${LIST_FROM} WHERE r.kind = 'public' AND r.status = 'live'
      ORDER BY r.official DESC, my_role IS NOT NULL DESC, r.last_at DESC LIMIT ${q ? 2000 : 60}`,
  ).bind(user.id).all()).results;
  const found = q ? closest(q, rows, (r) => [[r.name, 1], [r.topic, 0.7]], (r) => r.official).slice(0, 60) : rows;
  const hidden = await hiddenIds(env, user.id);
  return json({ rooms: found.map((r) => roomJson(r, user, hidden)) });
}

const ONLINE = `FROM users u JOIN room_members m ON m.user_id = u.id AND m.room_id = ? WHERE u.last_active > ? AND u.hide_online = 0`;

/** GET /v1/rooms/:id : the room and its people. */
export async function getRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  await access(env, room, user);
  const [people, online] = (await env.DB.batch([
    env.DB.prepare(
      `SELECT ${personCols('u', 'u')}, m.role, u.last_active, u.hide_online FROM room_members m JOIN users u ON u.id = m.user_id WHERE m.room_id = ? AND u.banned = 0
        ORDER BY m.role = 'owner' DESC, m.role = 'mod' DESC, u.last_active DESC LIMIT 200`,
    ).bind(room.id),
    env.DB.prepare(`SELECT COUNT(*) n ${ONLINE}`).bind(room.id, now(env) - RULES.onlineMs),
  ])).map((r) => r.results);
  const faces = await withFollowing(env, people, user.id);
  const fresh = now(env) - RULES.onlineMs;
  return privateJson({
    room: await roomView(env, id, user),
    online: online[0].n,
    people: people.map((p, i) => ({ ...faces[i], role: p.role, online: !p.hide_online && p.last_active > fresh })),
  });
}

/** PATCH /v1/rooms/:id {name?, topic?} */
export async function editRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member } = await access(env, room, user);
  if (!canManage(user, member, room) || room.kind === 'crew') fail(403, 'not_manager');
  const b = await body(request);
  await env.DB.prepare(`UPDATE rooms SET name = ?, topic = ? WHERE id = ?`).bind(
    b.name !== undefined ? str(b.name, { min: 2, max: 40, name: 'room name' }) : room.name,
    b.topic !== undefined ? str(b.topic, { max: 200, name: 'topic' }) : room.topic, id,
  ).run();
  return json({ room: await roomView(env, id, user) });
}

export async function roomPicture(request, env, id, on) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member } = await access(env, room, user);
  if (!canManage(user, member, room) || room.kind === 'crew') fail(403, 'not_manager');
  await setPicture(request, env, user, { kind: 'room', table: 'rooms', column: 'picture', id, old: room.picture, on });
  return json({ room: await roomView(env, id, user) });
}

/** PUT or DELETE /v1/rooms/:id/mute: a muted room stays quiet and out of the badge. */
export async function muteRoom(request, env, id, on) {
  const user = await requireUser(request, env);
  await env.DB.prepare(`UPDATE room_members SET muted = ? WHERE room_id = ? AND user_id = ?`).bind(on ? 1 : 0, id, user.id).run();
  return json({ ok: true });
}

/** POST /v1/rooms/:id/join : public rooms only. */
export async function joinRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind !== 'public') fail(404, 'no_room');
  const t = now(env);
  const r = await env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at) VALUES (?, ?, 'member', ?, ?)`)
    .bind(room.id, user.id, t, t).run();
  return json({ room: await roomView(env, id, user) });
}

/** POST /v1/rooms/:id/leave. An owner leaving a private room closes it. */
export async function leaveRoom(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind === 'crew') fail(409, 'crew_room', 'Leave the crew to leave its room');
  const m = await memberRow(env, room.id, user.id);
  if (!m) return json({ ok: true });
  const stmts = [
    env.DB.prepare(`DELETE FROM room_members WHERE room_id = ? AND user_id = ?`).bind(room.id, user.id),
  ];
  if (m.role === 'owner') {
    // Hand a public room to its longest-standing member; a private one closes.
    const next = room.kind === 'public'
      ? await env.DB.prepare(`SELECT user_id FROM room_members WHERE room_id = ? AND user_id != ? ORDER BY role = 'mod' DESC, joined_at LIMIT 1`)
        .bind(room.id, user.id).first()
      : null;
    if (next) {
      stmts.push(
        env.DB.prepare(`UPDATE room_members SET role = 'owner' WHERE room_id = ? AND user_id = ?`).bind(room.id, next.user_id),
        env.DB.prepare(`UPDATE rooms SET owner_id = ? WHERE id = ?`).bind(next.user_id, room.id),
      );
    } else if (room.official) {
      fail(409, 'official', 'The team’s own rooms stay open');
    } else {
      stmts.push(env.DB.prepare(`UPDATE rooms SET status = 'removed' WHERE id = ?`).bind(room.id));
    }
  }
  await env.DB.batch(stmts);
  return json({ ok: true });
}

/** POST /v1/rooms/:id/members {handle}: owners and mods add people to a private room. */
export async function addMember(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  if (room.kind !== 'private') fail(409, 'not_private', 'People join public rooms themselves');
  const { member } = await access(env, room, user);
  if (!canManage(user, member, room)) fail(403, 'not_manager');
  const other = await userByHandle(env, (await body(request)).handle || '');
  // Same rule as starting a chat: no adding strangers.
  if (!(await canReach(env, user.id, other.id))) fail(403, 'not_connected', 'You can add mutual follows and crew members');
  if (room.members_n >= RULES.privateRoomMax) fail(409, 'room_full');
  const r = await env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`)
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
  const other = await userByHandle(env, handle, { young: true });
  const om = await memberRow(env, room.id, other.id);
  if (!om) return json({ ok: true });
  if (om.role === 'owner') fail(403, 'owner');
  if (om.role === 'mod' && member?.role !== 'owner' && user.role !== 'admin') fail(403, 'not_owner');
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM room_members WHERE room_id = ? AND user_id = ?`).bind(room.id, other.id),
  ]);
  return json({ ok: true });
}

/** POST /v1/rooms/:id/mods {handle, on}: the owner names helpers. */
export async function setMod(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const m = await memberRow(env, room.id, user.id);
  if (m?.role !== 'owner' && user.role !== 'admin') fail(403, 'not_owner');
  const b = await body(request);
  const other = await userByHandle(env, b.handle || '');
  const om = await memberRow(env, room.id, other.id);
  if (!om || om.role === 'owner') fail(404, 'not_member');
  await env.DB.prepare(`UPDATE room_members SET role = ? WHERE room_id = ? AND user_id = ?`)
    .bind(b.on === false ? 'member' : 'mod', room.id, other.id).run();
  return json({ ok: true });
}

// Messages -----------------------------------------------------------------

const PAGE = 60;

/**
 * GET /v1/rooms/:id/messages: the newest, or ?before=ms for older ones, or
 * ?since=ms for everything written, liked or taken down since. [cursor] is
 * the next since.
 */
export async function roomMessages(request, env, id, url) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member, canPost } = await access(env, room, user);
  const p = url.searchParams;
  const since = Number(p.get('since')) || 0;
  const before = Number(p.get('before')) || 0;
  const after = Number(p.get('after')) || 0;
  // Two servers' clocks can differ a little, so a line written a moment
  // "before" the last look is asked for again; the app knows lines by id.
  const [where, bind, order] = since ? ['m.touched_at > ?2', since - 3000, 'm.touched_at'] : before ? [`m.status = 'live' AND m.created_at < ?2`, before, 'm.created_at'] : [`m.status = 'live' AND m.created_at > ?2`, after, 'm.created_at'];
  const [rows, likes] = (await env.DB.batch([
    env.DB.prepare(
      `SELECT m.id, m.body, m.status, m.created_at, m.touched_at, m.user_id, m.attach, m.reply_to, m.likes_n, rm.role, ${personCols('u', 'u')},
              q.body q_body, q.status q_status, qu.handle q_handle, qu.display_name q_name
         FROM room_messages m JOIN users u ON u.id = m.user_id LEFT JOIN room_members rm ON rm.room_id = m.room_id AND rm.user_id = m.user_id
         LEFT JOIN room_messages q ON q.id = m.reply_to AND q.room_id = m.room_id
         LEFT JOIN users qu ON qu.id = q.user_id AND qu.banned = 0 AND qu.deleted = 0
           ${hiddenFromSql('q.user_id').replaceAll('?', '?3')}
        WHERE m.room_id = ?1 AND u.banned = 0 AND u.deleted = 0 AND ${where} ${hiddenFromSql('m.user_id').replaceAll('?', '?3')} ORDER BY ${order} DESC LIMIT ${since ? 200 : PAGE}`,
    ).bind(room.id, bind, user.id),
    env.DB.prepare(
      `SELECT l.message_id FROM room_message_likes l JOIN room_messages m ON m.id = l.message_id WHERE l.user_id = ?3 AND m.room_id = ?1 AND ${where} ORDER BY ${order} DESC LIMIT 200`,
    ).bind(room.id, bind, user.id),
  ])).map((r) => r.results);
  rows.sort((a, b) => a.created_at - b.created_at);
  if (member && !before && room.last_at > member.last_read_at) {
    await env.DB.prepare(`UPDATE room_members SET last_read_at = ? WHERE room_id = ? AND user_id = ?`).bind(Math.max(now(env), room.last_at), room.id, user.id).run();
  }
  const mine = new Set(likes.map((r) => r.message_id));
  const sent = await attachViews(env, rows.map((r) => r.attach), user.id);
  const manage = canManage(user, member, room);
  const t = now(env);
  const reactions = await grouped(env, 'room', rows, user.id);
  return privateJson({
    canPost,
    cursor: rows.reduce((a, r) => Math.max(a, r.touched_at), since || t - 3000),
    more: !since && rows.length === PAGE,
    messages: rows.map((m) => (m.status !== 'live' ? { id: m.id, gone: true } : {
      reactions: reactions.get(m.id) || [],
      id: m.id,
      body: m.body,
      at: m.created_at,
      mine: m.user_id === user.id,
      canRemove: m.user_id === user.id || manage,
      from: person(m, 'u', t),
      role: m.role ?? null,
      likes: m.likes_n,
      youLiked: mine.has(m.id),
      attach: sent.get(m.attach) ?? null,
      replyTo: m.reply_to && m.q_handle ? { id: m.reply_to, handle: m.q_handle, name: m.q_name, body: m.q_status === 'live' ? m.q_body.slice(0, 120) : '' } : null,
    })),
  });
}

/** POST /v1/rooms/:id/messages {body, attach?, replyTo?} */
export async function sendRoomMessage(request, env, id) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { canPost } = await access(env, room, user);
  if (!canPost) fail(403, 'join_first', 'Join the room to post');
  const b = await body(request);
  const attach = await attachment(env, b.attach, user.id);
  const text = str(b.body ?? '', { min: attach ? 0 : 1, max: RULES.messageMax, name: 'message' });
  const t = now(env);
  const recent = (await env.DB.prepare(`SELECT COUNT(*) n FROM room_messages WHERE user_id = ? AND created_at > ?`)
    .bind(user.id, t - 60_000).first()).n;
  if (recent >= RULES.roomMessagesPerMinute) fail(429, 'slow_down', 'Slow down a little');
  const reply = b.replyTo ? await env.DB.prepare(`SELECT m.id FROM room_messages m
    JOIN users u ON u.id = m.user_id AND u.banned = 0 AND u.deleted = 0
    WHERE m.id = ? AND m.room_id = ? AND m.status = 'live' ${hiddenFromSql('m.user_id')}`)
    .bind(String(b.replyTo), room.id, user.id, user.id).first() : null;
  const mid = newId('n_');
  await runAll(env, [
    env.DB.prepare(`INSERT INTO room_messages (id, room_id, user_id, body, created_at, touched_at, attach, reply_to) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(mid, room.id, user.id, text, t, t, attach, reply?.id ?? null),
    env.DB.prepare(`UPDATE rooms SET last_at = ?, last_by = ?, last_body = ? WHERE id = ?`).bind(t, user.id, lineFor(text, attach).slice(0, 120), room.id),
    env.DB.prepare(`UPDATE room_members SET last_read_at = ? WHERE room_id = ? AND user_id = ?`).bind(t, room.id, user.id),
    ...(text.includes('@') ? await mentions(env, text, user, { key: mid, ref: room.id, among: room.id }) : []),
  ]);
  return json({ id: mid, at: t }, 201);
}

async function messageIn(env, room, mid) {
  const m = await env.DB.prepare(`SELECT * FROM room_messages WHERE id = ? AND room_id = ? AND status = 'live'`).bind(mid, room.id).first();
  if (!m) fail(404, 'no_message');
  return m;
}

/** PUT or DELETE /v1/rooms/:id/messages/:mid/like */
export async function likeRoomMessage(request, env, id, mid, on, emoji) {
  const user = await requireUser(request, env);
  if (on && emoji === undefined && !(await readAgeCapabilities(env, user)).contact) fail(403, 'age_restricted');
  const room = await roomById(env, id);
  const { canPost } = await access(env, room, user);
  if (!canPost) fail(403, 'join_first', 'Join the room first');
  const message = await messageIn(env, room, mid);
  const author = await env.DB.prepare('SELECT 1 FROM users WHERE id = ? AND banned = 0 AND deleted = 0').bind(message.user_id).first();
  if (!author || await blockedEither(env, user.id, message.user_id)) fail(404, 'no_message');
  if (emoji !== undefined) return react(env, 'room', mid, user.id, emoji, on);
  const r = on
    ? await env.DB.prepare(`INSERT OR IGNORE INTO room_message_likes (message_id, user_id, created_at) VALUES (?, ?, ?)`).bind(mid, user.id, now(env)).run()
    : await env.DB.prepare(`DELETE FROM room_message_likes WHERE message_id = ? AND user_id = ?`).bind(mid, user.id).run();
  // Seen by everyone who is in the room right now.
  if (r.meta.changes) await env.DB.prepare(`UPDATE room_messages SET touched_at = ? WHERE id = ?`).bind(now(env), mid).run();
  return json({ ok: true });
}

/** DELETE /v1/rooms/:id/messages/:mid : the writer, a room owner or mod, or an admin. */
export async function removeRoomMessage(request, env, id, mid) {
  const user = await requireUser(request, env);
  const room = await roomById(env, id);
  const { member } = await access(env, room, user);
  const m = await messageIn(env, room, mid);
  if (m.user_id !== user.id && !canManage(user, member, room)) fail(403, 'not_yours');
  const helps = member && ['owner', 'mod'].includes(member.role);
  await runAll(env, [
    m.user_id !== user.id && !helps && room.owner_id !== user.id && logged(env, user, 'remove', 'room_message', mid, { about: m.user_id, was: 'live' }),
    env.DB.prepare(`UPDATE room_messages SET status = 'removed', body = '', attach = NULL, touched_at = ? WHERE id = ?`).bind(now(env), mid),
    room.last_at === m.created_at && env.DB.prepare(`UPDATE rooms SET last_body = 'Message deleted' WHERE id = ?`).bind(room.id),
    env.DB.prepare(`DELETE FROM notices WHERE key = ?`).bind(`mention:${mid}`),
  ]);
  return json({ ok: true });
}

/** GET /v1/crews/:slug/room : the crew's own room, made with everyone in it the first time someone opens it. */
export async function crewRoom(request, env, slug) {
  const user = await requireUser(request, env);
  const crew = await env.DB.prepare(
    `SELECT c.* FROM crews c JOIN crew_members m ON m.crew_id = c.id AND m.user_id = ? WHERE c.slug = ? AND c.status = 'live'`,
  ).bind(user.id, slug).first();
  if (!crew) fail(404, 'no_room');
  const room = await ensureCrewRoom(env, crew.id);
  if (!room) fail(404, 'no_room');
  await access(env, room, user);
  return json({ room: await roomView(env, room.id, user) });
}

async function ensureCrewRoom(env, crewId) {
  const t = now(env);
  const [, , room] = await env.DB.batch([
    env.DB.prepare(`INSERT OR IGNORE INTO rooms (id, kind, name, topic, owner_id, crew_id, created_at, last_at, picture)
      SELECT ?, 'crew', name, '', owner_id, id, ?, ?, picture FROM crews WHERE id = ? AND status = 'live'`)
      .bind(newId('m_'), t, t, crewId),
    env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at)
      SELECT r.id, m.user_id, m.role, m.joined_at, 0
      FROM rooms r JOIN crew_members m ON m.crew_id = r.crew_id
      WHERE r.crew_id = ? AND r.status = 'live'`).bind(crewId),
    env.DB.prepare(`SELECT * FROM rooms WHERE crew_id = ? AND status = 'live'`).bind(crewId),
  ]);
  return room.results[0];
}

/** Statements that keep a crew's room in step with the crew. */
export const crewRoomJoin = (env, crewId, userId, t) => [
  env.DB.prepare(`INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at) SELECT id, ?, 'member', ?, ? FROM rooms WHERE crew_id = ?`).bind(userId, t, t, crewId),
];
export const crewRoomLeave = (env, crewId, userId) => [
  env.DB.prepare(`DELETE FROM room_members WHERE user_id = ? AND room_id IN (SELECT id FROM rooms WHERE crew_id = ?)`).bind(userId, crewId),
];

