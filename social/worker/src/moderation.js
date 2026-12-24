// Stage 2: report, block (graph.js), the review queue, and the takedown
// contact. Open sign-ups stay refused until a takedown contact is set, so
// strangers can't post before there is a way to answer a complaint.

import { fail, json, body, now, newId, str } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { RULES } from './rules.js';

export function moderationReady(env) {
  return typeof env.TAKEDOWN_CONTACT === 'string' && env.TAKEDOWN_CONTACT.includes('@');
}

const TARGETS = {
  track: { table: 'tracks', owner: 'user_id', live: 'live', hidden: 'hidden' },
  comment: { table: 'comments', owner: 'user_id', live: 'live', hidden: 'hidden' },
  message: { table: 'messages', owner: 'from_id', live: 'live', hidden: 'hidden' },
  room_message: { table: 'room_messages', owner: 'user_id', live: 'live', hidden: 'hidden' },
  user: { table: 'users', owner: 'id' },
};
const REASONS = ['spam', 'harassment', 'hate', 'sexual', 'violence', 'copyright', 'self_harm', 'other'];

async function target(env, type, id) {
  const t = TARGETS[type];
  if (!t) fail(400, 'bad_target');
  const row = await env.DB.prepare(`SELECT * FROM ${t.table} WHERE id = ?`).bind(id).first();
  if (!row) fail(404, 'no_target');
  return { t, row };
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
  // Enough separate people, and it hides until someone looks.
  const n = (await env.DB.prepare(
    `SELECT COUNT(DISTINCT reporter_id) n FROM reports WHERE target_type = ? AND target_id = ? AND status = 'open'`,
  ).bind(type, id).first()).n;
  let hidden = false;
  if (t.hidden && n >= RULES.autoHideReports && row.status === t.live) {
    await env.DB.prepare(`UPDATE ${t.table} SET status = ? WHERE id = ?`).bind(t.hidden, id).run();
    hidden = true;
  }
  return json({ ok: true, hidden }, 201);
}

/** GET /v1/admin/reports: open reports grouped by what they point at. */
export async function queue(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const rows = (await env.DB.prepare(
    `SELECT target_type, target_id, COUNT(*) reports, GROUP_CONCAT(DISTINCT reason) reasons, MIN(created_at) first_at
       FROM reports WHERE status = 'open' GROUP BY target_type, target_id ORDER BY reports DESC, first_at LIMIT 100`,
  ).all()).results;
  const items = [];
  for (const r of rows) {
    const { t, row } = await target(env, r.target_type, r.target_id);
    items.push({
      targetType: r.target_type,
      targetId: r.target_id,
      reports: r.reports,
      reasons: r.reasons.split(','),
      firstAt: r.first_at,
      status: row.status ?? (row.banned ? 'banned' : 'live'),
      ownerId: row[t.owner],
      preview: row.title || row.body || row.handle || '',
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
      if (!t.hidden) fail(400, 'use_ban');
      stmts.push(env.DB.prepare(`UPDATE ${t.table} SET status = 'removed' WHERE id = ?`).bind(id), close('upheld'));
      // A judge comment taken down costs that judge some weight.
      if (type === 'comment' && row.anonymous) {
        stmts.push(env.DB.prepare(`UPDATE users SET penalty = MAX(?, penalty * ?) WHERE id = ?`)
          .bind(RULES.minJudgeWeight, RULES.removedCommentWeightFactor, row.user_id));
      }
      break;
    case 'restore':
      if (!t.hidden) fail(400, 'use_unban');
      stmts.push(env.DB.prepare(`UPDATE ${t.table} SET status = 'live' WHERE id = ?`).bind(id), close('dismissed'));
      break;
    case 'dismiss':
      stmts.push(close('dismissed'));
      break;
    case 'ban':
    case 'unban': {
      const uid = row[t.owner];
      if (uid === admin.id) fail(400, 'self');
      stmts.push(env.DB.prepare(`UPDATE users SET banned = ? WHERE id = ?`).bind(action === 'ban' ? 1 : 0, uid));
      if (action === 'ban') stmts.push(env.DB.prepare(`DELETE FROM sessions WHERE user_id = ?`).bind(uid), close('upheld'));
      break;
    }
    default:
      fail(400, 'bad_action');
  }
  stmts.push(env.DB.prepare(
    `INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).bind(newId('m_'), admin.id, action, type, id, b.note ? String(b.note).slice(0, 500) : '', now(env)));
  await env.DB.batch(stmts);
  return json({ ok: true });
}

/** GET /takedown: the public page for copyright and abuse requests. */
export function takedownPage(env) {
  const contact = moderationReady(env) ? env.TAKEDOWN_CONTACT : null;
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
    takedownContact: moderationReady(env) ? env.TAKEDOWN_CONTACT : null,
    takedownPage: '/takedown',
    minimumAge: 13,
  });
}
