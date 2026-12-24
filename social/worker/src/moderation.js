// Stage 2: report, block (graph.js), the review queue, the takedown contact,
// and what the team can do. Strangers and money are let in only once there
// is someone to answer a complaint and the owner's account is locked down.

import { fail, json, body, now, newId, str, flag, bump, forget } from './util.js';
import { requireUser, requireAdmin, requireFresh } from './auth.js';
import { RULES } from './rules.js';
import { userByHandle } from './graph.js';
import { notice, runAll } from './notices.js';
import { siteBytes } from './storage.js';

const hasContact = (env) => /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(env.TAKEDOWN_CONTACT || '');

/** What has to be in place before sign-ups open to everyone or anything is sold. */
export async function readiness(env) {
  const owner = await env.DB.prepare(`SELECT totp_on, password_hash FROM users WHERE owner = 1`).first();
  const contact = hasContact(env);
  const ownerPassword = !!owner?.password_hash;
  const ownerTwoStep = !!owner?.totp_on;
  return { contact, ownerPassword, ownerTwoStep, ready: contact && ownerPassword && ownerTwoStep };
}

export const signupsOpen = async (env) => flag(env, 'OPEN_SIGNUPS') && (await readiness(env)).ready;
export const paymentsOpen = async (env) => flag(env, 'PAYMENTS_ENABLED') && (await readiness(env)).ready;

const TARGETS = {
  track: { table: 'tracks', owner: 'user_id', files: true },
  beat: { table: 'beats', owner: 'user_id', files: true },
  comment: { table: 'comments', owner: 'user_id' },
  message: { table: 'messages', owner: 'from_id', touched: true },
  room_message: { table: 'room_messages', owner: 'user_id', touched: true },
  battle: { table: 'battles', owner: 'by_id' },
  playlist: { table: 'playlists', owner: 'user_id' },
  crew: { table: 'crews', owner: 'owner_id' },
  room: { table: 'rooms', owner: 'owner_id' },
  user: { table: 'users', owner: 'id', person: true },
};
const REASONS = ['spam', 'harassment', 'hate', 'sexual', 'violence', 'copyright', 'self_harm', 'other'];

async function target(env, type, id) {
  const t = TARGETS[type];
  if (!t) fail(400, 'bad_target');
  const row = await env.DB.prepare(`SELECT * FROM ${t.table} WHERE id = ?`).bind(id).first();
  if (!row) fail(404, 'no_target');
  return { t, row };
}

/** Statements that move something to [status] and keep what counts it right. */
function setStatus(env, type, t, row, status) {
  const live = (s) => s === 'live';
  const at = now(env);
  return [
    env.DB.prepare(`UPDATE ${t.table} SET status = ?${t.touched ? ', touched_at = ?' : ''}${t.files ? ', removed_at = ?' : ''} WHERE id = ?`)
      .bind(status, ...(t.touched ? [at] : []), ...(t.files ? [status === 'removed' ? at : null] : []), row.id),
    type === 'comment' && !row.anonymous && live(row.status) !== live(status) && bump(env, row.track_id.startsWith('w_') ? 'battles' : 'tracks', 'comments_n', row.track_id, live(status) ? 1 : -1),
    type === 'track' && forget(env, 'hot'),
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
  const reason = REASONS.includes(b.reason) ? b.reason : fail(400, 'bad_reason');
  const note = b.note ? str(b.note, { max: 500, name: 'note' }) : '';
  const { t, row } = await target(env, type, id);
  if (row[t.owner] === viewer.id) fail(400, 'self');
  if (type === 'message' && row.to_id !== viewer.id) fail(403, 'not_yours');
  await env.DB.prepare(
    `INSERT OR IGNORE INTO reports (id, reporter_id, target_type, target_id, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).bind(newId('r_'), viewer.id, type, id, reason, note, now(env)).run();
  // Enough separate people, and it hides until someone looks. A crew, a room
  // or a battle belongs to several people, so those wait for a person.
  const n = (await env.DB.prepare(
    `SELECT COUNT(DISTINCT reporter_id) n FROM reports WHERE target_type = ? AND target_id = ? AND status = 'open'`,
  ).bind(type, id).first()).n;
  const hides = ['track', 'beat', 'comment', 'message', 'room_message', 'playlist'].includes(type) && n >= RULES.autoHideReports && row.status === 'live';
  if (hides) await runAll(env, setStatus(env, type, t, row, 'hidden'));
  return json({ ok: true, hidden: hides }, 201);
}

/** GET /v1/admin/reports: open reports grouped by what they point at. */
export async function queue(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const rows = (await env.DB.prepare(
    `SELECT target_type, target_id, COUNT(*) reports, GROUP_CONCAT(DISTINCT reason) reasons, MIN(created_at) first_at, MAX(note) note
       FROM reports WHERE status = 'open' GROUP BY target_type, target_id ORDER BY reports DESC, first_at LIMIT 100`,
  ).all()).results;
  const items = [];
  for (const r of rows) {
    const { t, row } = await target(env, r.target_type, r.target_id);
    const owner = await env.DB.prepare(`SELECT handle FROM users WHERE id = ?`).bind(row[t.owner]).first();
    items.push({
      targetType: r.target_type,
      targetId: r.target_id,
      reports: r.reports,
      reasons: r.reasons.split(','),
      note: r.note,
      firstAt: r.first_at,
      status: row.status ?? (row.banned ? 'banned' : 'live'),
      ownerId: row[t.owner],
      ownerHandle: owner?.handle ?? null,
      preview: row.title || row.body || row.name || row.handle || row.description || '',
    });
  }
  return json({ items });
}

/** POST /v1/admin/actions {action: remove|restore|dismiss|ban|unban, targetType, targetId, note?} */
export async function act(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  const action = String(b.action || '');
  const type = String(b.targetType || '');
  const id = String(b.targetId || '');
  const { t, row } = await target(env, type, id);
  const stmts = [];
  const close = (status) => env.DB.prepare(
    `UPDATE reports SET status = ? WHERE target_type = ? AND target_id = ? AND status = 'open'`,
  ).bind(status, type, id);
  switch (action) {
    case 'remove':
      if (t.person) fail(400, 'use_ban');
      stmts.push(...setStatus(env, type, t, row, 'removed'), close('upheld'));
      // A judge comment taken down costs that judge some weight.
      if (type === 'comment' && row.anonymous) {
        stmts.push(env.DB.prepare(`UPDATE users SET penalty = MAX(?, penalty * ?) WHERE id = ?`)
          .bind(RULES.minJudgeWeight, RULES.removedCommentWeightFactor, row.user_id));
      }
      break;
    case 'restore':
      if (t.person) fail(400, 'use_unban');
      if (type === 'battle') fail(400, 'bad_action');
      if (t.files && row.status === 'removed' && !row.audio_key && row.kind !== 'photo') fail(409, 'files_gone', 'Its files are deleted, so it can’t come back');
      stmts.push(...setStatus(env, type, t, row, 'live'), close('dismissed'));
      break;
    case 'dismiss':
      stmts.push(close('dismissed'));
      break;
    case 'ban':
    case 'unban': {
      requireFresh(env, admin);
      const u = await env.DB.prepare(`SELECT id, role, owner FROM users WHERE id = ?`).bind(row[t.owner]).first();
      if (u.id === admin.id) fail(400, 'self');
      if (u.owner || (u.role === 'admin' && !admin.owner)) fail(403, 'owner_only', 'Only the owner can do that to an admin');
      stmts.push(env.DB.prepare(`UPDATE users SET banned = ? WHERE id = ? AND deleted = 0`).bind(action === 'ban' ? 1 : 0, u.id), forget(env, 'hot'), forget(env, 'discover'));
      if (action === 'ban') stmts.push(env.DB.prepare(`DELETE FROM sessions WHERE user_id = ?`).bind(u.id), close('upheld'));
      break;
    }
    default:
      fail(400, 'bad_action');
  }
  stmts.push(env.DB.prepare(
    `INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).bind(newId('m_'), admin.id, action, type, id, b.note ? String(b.note).slice(0, 500) : '', now(env)));
  await runAll(env, stmts);
  return json({ ok: true });
}

// The team's own tools -----------------------------------------------------

/** POST /v1/admin/feature {trackId, on} */
export async function feature(request, env) {
  requireAdmin(await requireUser(request, env));
  const b = await body(request);
  const on = b.on !== false;
  const track = await env.DB.prepare(`SELECT id, user_id, featured_at FROM tracks WHERE id = ? AND status = 'live' AND kind = 'song'`).bind(String(b.trackId || '')).first();
  if (!track) fail(404, 'no_track');
  await runAll(env, [
    env.DB.prepare(`UPDATE tracks SET featured_at = ? WHERE id = ?`).bind(on ? now(env) : null, track.id),
    on && !track.featured_at && notice(env, { to: track.user_id, key: `featured:${track.id}`, kind: 'featured', track: track.id }),
    forget(env, 'discover'),
  ]);
  return json({ ok: true });
}

/** POST /v1/admin/verify {handle, on} */
export async function verify(request, env) {
  requireAdmin(await requireUser(request, env));
  const b = await body(request);
  const u = await userByHandle(env, b.handle || '');
  await runAll(env, [
    env.DB.prepare(`UPDATE users SET verified = ? WHERE id = ?`).bind(b.on === false ? 0 : 1, u.id),
    b.on !== false && notice(env, { to: u.id, key: 'verified', kind: 'verified' }),
    forget(env, 'discover'),
  ]);
  return json({ ok: true });
}

/** POST /v1/admin/roles {handle, role: user|reviewer|admin}. Only the owner makes or unmakes admins. */
export async function setRole(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  requireFresh(env, admin);
  const b = await body(request);
  if (!['user', 'reviewer', 'admin'].includes(b.role)) fail(400, 'bad_role');
  const u = await userByHandle(env, b.handle || '');
  if (u.owner || ((u.role === 'admin' || b.role === 'admin') && !admin.owner)) fail(403, 'owner_only', 'Only the owner makes or unmakes admins');
  await env.DB.batch([
    env.DB.prepare(`UPDATE users SET role = ? WHERE id = ?`).bind(b.role, u.id),
    env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, note, created_at) VALUES (?, ?, 'role', 'user', ?, ?, ?)`)
      .bind(newId('m_'), admin.id, u.id, b.role, now(env)),
  ]);
  return json({ ok: true });
}

/** GET /v1/admin/stats: how the place is doing, how full it is, and what is still missing before it can open. */
export async function stats(request, env) {
  requireAdmin(await requireUser(request, env));
  const t = now(env);
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM users WHERE deleted = 0) users, (SELECT COUNT(*) FROM users WHERE last_active > ?1) week,
            (SELECT COUNT(*) FROM tracks WHERE status = 'live') songs, (SELECT COUNT(*) FROM beats WHERE status = 'live') beats,
            (SELECT COUNT(*) FROM battles WHERE status IN ('open', 'voting', 'done')) battles, (SELECT COUNT(*) FROM crews WHERE status = 'live') crews,
            (SELECT COUNT(*) FROM files) files, (SELECT COUNT(*) FROM files WHERE kept = 0) uploading,
            (SELECT COUNT(*) FROM (SELECT 1 FROM reports WHERE status = 'open' GROUP BY target_type, target_id)) reports`,
  ).bind(t - 7 * 24 * 3600_000).first();
  return json({
    ...r,
    bytes: await siteBytes(env),
    bytesMax: Number(env.SITE_STORAGE_CAP_BYTES) || RULES.siteStorageBytes,
    ready: await readiness(env),
    signups: await signupsOpen(env),
    payments: await paymentsOpen(env),
  });
}

/** GET /takedown: the public page for copyright and abuse requests. */
export function takedownPage(env) {
  const contact = hasContact(env) ? env.TAKEDOWN_CONTACT : null;
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  const html = `<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Deivox takedown requests</title></head><body style="font-family:sans-serif;max-width:40em;margin:2em auto;padding:0 1em">
<h1>Takedown requests</h1>
<p>To report a song that uses your work without permission, or anything else that breaks the law or these rules, write to
${contact ? `<a href="mailto:${esc(contact)}">${esc(contact)}</a>` : 'the contact listed in the app'}.</p>
<p>Say which song or profile (its link in the app), what work it uses, that you own it or act for the owner, and how to reach you.</p>
${env.COPYRIGHT_AGENT ? `<p>Designated copyright agent: ${esc(env.COPYRIGHT_AGENT)}</p>` : ''}
</body></html>`;
  return new Response(html, { headers: { 'content-type': 'text/html; charset=utf-8' } });
}

export function legal(env) {
  return json({
    takedownContact: hasContact(env) ? env.TAKEDOWN_CONTACT : null,
    takedownPage: '/takedown',
    minimumAge: 13,
  });
}
