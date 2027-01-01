// Stage 2: reporting, and what has to be in place before strangers and money
// are let in: someone to answer a complaint, and a locked-down owner account.
// What the team does with a report is in team.js, blocking in graph.js.

import { fail, json, body, now, newId, str, forget } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { runAll } from './notices.js';
import { openEnrollmentSql } from './enrollmentPolicy.js';
import { tellTeam } from './team.js';
import { REASON as SAFETY, deskOn, oneIsEnough, takeIn } from './safety.js';

/** A takedown contact that is really an address. */
export const hasContact = (env) => /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(env.TAKEDOWN_CONTACT || '');

/** What has to be in place before sign-ups open to everyone or anything is sold. */
export async function readiness(env) {
  const owner = await env.DB.prepare(`SELECT totp_on, password_hash FROM users WHERE owner = 1`).first();
  const contact = hasContact(env);
  const ownerPassword = !!owner?.password_hash;
  const ownerTwoStep = !!owner?.totp_on;
  return { contact, ownerPassword, ownerTwoStep, ready: contact && ownerPassword && ownerTwoStep };
}

export const signupsOpen = async (env) =>
  !!(await env.DB.prepare(`SELECT ${openEnrollmentSql(env)} AS open`).first()).open;

const TARGETS = {
  track: { table: 'tracks', owner: 'user_id', files: true },
  beat: { table: 'beats', owner: 'user_id', files: true },
  comment: { table: 'comments', owner: 'user_id' },
  message: { table: 'messages', owner: 'from_id', touched: true },
  room_message: { table: 'room_messages', owner: 'user_id', touched: true },
  battle: { table: 'battles', owner: 'by_id' },
  cypher: { table: 'cyphers', owner: 'host_id' },
  shared: { table: 'shared_songs', owner: 'host_id' },
  playlist: { table: 'playlists', owner: 'user_id' },
  crew: { table: 'crews', owner: 'owner_id' },
  room: { table: 'rooms', owner: 'owner_id' },
  quiet: { table: 'quiet_songs', owner: 'user_id', files: true },
  quiet_page: { table: 'quiet_pages', owner: 'user_id' },
  user: { table: 'users', owner: 'id', person: true },
};
export const REASONS = ['spam', 'harassment', 'hate', 'sexual', 'violence', 'copyright', 'self_harm', 'other'];

export async function target(env, type, id) {
  const t = TARGETS[type];
  if (!t) fail(400, 'bad_target');
  const row = await env.DB.prepare(`SELECT * FROM ${t.table} WHERE id = ?`).bind(id).first();
  if (!row) fail(404, 'no_target');
  return { t, row };
}

/** Statements that move something to [status], with what hangs on it. */
export function setStatus(env, type, t, row, status) {
  const live = (s) => s === 'live';
  // A song by somebody under 18 never goes where the others are (young.js).
  if (type === 'track' && row.kind === 'young' && live(status)) status = 'young';
  const at = now(env);
  return [
    env.DB.prepare(`UPDATE ${t.table} SET status = ?${t.touched ? ', touched_at = ?' : ''}${t.files ? ', removed_at = ?' : ''} WHERE id = ?`)
      .bind(status, ...(t.touched ? [at] : []), ...(t.files ? [status === 'removed' ? at : null] : []), row.id),
    type === 'track' && forget(env, 'hot'),
    type === 'track' && forget(env, 'radio'),
    type === 'track' && !live(status) && env.DB.prepare(`UPDATE battles SET status = 'cancelled' WHERE status IN ('open', 'voting') AND (by_track = ?1 OR to_track = ?1)`).bind(row.id),
    ['track', 'playlist'].includes(type) && forget(env, 'discover'),
  ];
}

/** POST /v1/reports {targetType, targetId, reason, note?} */
export async function report(request, env) {
  const viewer = await requireUser(request, env);
  const b = await body(request);
  const type = String(b.targetType || '');
  const id = String(b.targetId || '');
  const reason = REASONS.includes(b.reason) || (b.reason === SAFETY && deskOn(env)) ? b.reason : fail(400, 'bad_reason');
  const note = b.note ? str(b.note, { max: 500, name: 'note' }) : '';
  const { t, row } = await target(env, type, id);
  if (row[t.owner] === viewer.id) fail(400, 'self');
  if (type === 'message' && row.to_id !== viewer.id) fail(403, 'not_yours');
  // Something for the safety desk goes there, also when this person reported it before for another reason.
  if (reason === SAFETY) {
    await env.DB.prepare(
      `INSERT INTO reports (id, reporter_id, target_type, target_id, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT (reporter_id, target_type, target_id) DO UPDATE SET reason = excluded.reason, note = excluded.note, status = 'open', created_at = excluded.created_at WHERE reports.reason != excluded.reason`,
    ).bind(newId('r_'), viewer.id, type, id, reason, note, now(env)).run();
    // Whoever said it once and was answered doesn't set it off again.
    const mine = await env.DB.prepare(`SELECT status FROM reports WHERE reporter_id = ? AND target_type = ? AND target_id = ?`).bind(viewer.id, type, id).first();
    if (mine.status !== 'open') return json({ ok: true, hidden: false }, 201);
    return json({ ok: true, hidden: await takeIn(env, viewer, type, id, t, row) }, 201);
  }
  const made = await env.DB.prepare(
    `INSERT OR IGNORE INTO reports (id, reporter_id, target_type, target_id, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).bind(newId('r_'), viewer.id, type, id, reason, note, now(env)).run();
  // Enough separate people, and it hides until someone looks. A crew, a room
  // or a battle belongs to several people, so those wait for a person.
  const n = (await env.DB.prepare(
    `SELECT COUNT(DISTINCT reporter_id) n FROM reports WHERE target_type = ? AND target_id = ? AND status = 'open'`,
  ).bind(type, id).first()).n;
  const hides = ['track', 'beat', 'comment', 'message', 'room_message', 'playlist'].includes(type) && ((row.status === 'live' && n >= RULES.autoHideReports) || (type === 'track' && row.status === 'young' && (n >= RULES.autoHideReports || await oneIsEnough(env, viewer, id))));
  if (hides) await runAll(env, setStatus(env, type, t, row, 'hidden'));
  if (made.meta.changes && (n === 1 || hides)) await tellTeam(env, { not: [viewer.id, row[t.owner]] });
  return json({ ok: true, hidden: hides }, 201);
}
