// What testers need: saying that something went wrong, and hearing of a newer
// version. A report may come from someone who isn't signed in, since not being
// able to sign in is a problem too.

import { fail, json, body, now, str, int, sha256, dayOf, DAY } from './util.js';
import { requireUser, requireAdmin, requireFresh, userFromRequest } from './auth.js';
import { RULES } from './rules.js';
import { notice, runAll } from './notices.js';
import { logged } from './team.js';

const text = (v, max) => (typeof v === 'string' ? v.trim().slice(0, max) : '');

/** POST /v1/problems {id, kind: crash|told, what?, details?, app, phone} */
export async function tellProblem(request, env) {
  const user = await userFromRequest(request, env);
  const b = await body(request);
  const id = /^p_[a-z0-9]{12,40}$/.test(b.id) ? b.id : fail(400, 'bad_id');
  const kind = b.kind === 'crash' ? 'crash' : 'told';
  const what = text(b.what, RULES.problemMax);
  const details = text(b.details, RULES.problemDetailsMax);
  if (what.length < 3 && !details) fail(400, 'say_something', 'Say what went wrong');
  const t = now(env);
  const ip = request.headers.get('cf-connecting-ip') || '';
  // With IPv6 every device of a home has its own address, and all share the first half.
  const from = ip.includes(':') ? ip.split(':').slice(0, 4).join(':') : ip;
  const source = user?.id ?? `ip:${(await sha256(`${env.AUTH_PEPPER || ''}|problem|${dayOf(t)}|${from}`)).slice(0, 20)}`;
  // The limits and the row in one statement, so a flood can't slip past them.
  const r = await env.DB.prepare(
    `INSERT INTO problems (id, user_id, source, kind, what, details, app, phone, created_at)
     SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9
      WHERE (SELECT COUNT(*) FROM problems WHERE source = ?3 AND created_at > ?10) < ?11
        AND (?2 IS NOT NULL OR (SELECT COUNT(*) FROM problems WHERE user_id IS NULL AND done_at IS NULL) < ?12)
     ON CONFLICT (id) DO NOTHING`,
  ).bind(id, user?.id ?? null, source, kind, what, details, text(b.app, 60), text(b.phone, 80), t, t - DAY, RULES.problemsPerDay, RULES.problemsFromStrangers).run();
  if (!r.meta.changes) {
    if (await env.DB.prepare(`SELECT 1 FROM problems WHERE id = ?`).bind(id).first()) return json({ ok: true });
    fail(429, 'too_many_problems', 'That’s a lot of reports for one day. Try again tomorrow');
  }
  const owner = await env.DB.prepare(`SELECT id FROM users WHERE owner = 1 AND deleted = 0`).first();
  await runAll(env, [notice(env, { to: owner?.id, key: 'problem', kind: 'problem', actor: user?.id ?? null, body: what || 'Deivox stopped by itself' })]);
  return json({ ok: true }, 201);
}

/** GET /v1/admin/problems?done=1 */
export async function listProblems(request, env, url) {
  requireAdmin(await requireUser(request, env));
  const done = url.searchParams.get('done') === '1';
  const rows = (await env.DB.prepare(
    `SELECT p.*, u.handle FROM problems p LEFT JOIN users u ON u.id = p.user_id AND u.deleted = 0
      WHERE p.done_at IS ${done ? 'NOT NULL' : 'NULL'} ORDER BY p.created_at DESC LIMIT 50`,
  ).all()).results;
  return json({ problems: rows.map((p) => ({ id: p.id, kind: p.kind, what: p.what, details: p.details, app: p.app, phone: p.phone, at: p.created_at, by: p.handle ?? null, done: !!p.done_at })) });
}

/** PUT or DELETE /v1/admin/problems/:id/done */
export async function closeProblem(request, env, id, done) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const [r] = await env.DB.batch([
    env.DB.prepare(`UPDATE problems SET done_at = ? WHERE id = ?`).bind(done ? now(env) : null, id),
    logged(env, admin, done ? 'problem_done' : 'problem_open', 'problem', id, { onlyChanged: true }),
  ]);
  if (!r.meta.changes) fail(404, 'no_problem');
  return json({ ok: true });
}

/** What is old goes: dealt with a month ago, or half a year whatever became of it. */
export const tidyProblems = (env) => env.DB.prepare(`DELETE FROM problems WHERE done_at < ? OR created_at < ?`)
  .bind(now(env) - RULES.keepDoneProblemsDays * DAY, now(env) - RULES.keepProblemsDays * DAY);

// Versions -----------------------------------------------------------------

/** GET /v1/app: the newest version there is, for the app to hold against its own. */
export async function newest(env) {
  const r = await env.DB.prepare(`SELECT code, name, notes, url, created_at at FROM releases ORDER BY code DESC LIMIT 1`).first();
  return json({ newest: r ?? null }, 200, { 'cache-control': 'public, max-age=300' });
}

/** POST /v1/admin/releases {code, name, notes?, url}. It sends people to a download, so only the owner says it. */
export async function announce(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  if (!admin.owner) fail(403, 'owner_only', 'Only the owner announces a version');
  requireFresh(env, admin);
  const b = await body(request);
  const url = str(b.url, { min: 12, max: 300, name: 'link' });
  if (!URL.canParse(url) || new URL(url).protocol !== 'https:') fail(400, 'bad_link', 'The link has to start with https://');
  const code = int(b.code, { min: 1, max: 2_000_000_000, name: 'number' }), name = str(b.name, { min: 1, max: 40, name: 'version' });
  await env.DB.batch([
    env.DB.prepare(`INSERT OR REPLACE INTO releases (code, name, notes, url, created_at) VALUES (?, ?, ?, ?, ?)`).bind(code, name, text(b.notes, 600), url, now(env)),
    logged(env, admin, 'release', 'release', String(code), { note: name }),
  ]);
  return json({ ok: true }, 201);
}

/** DELETE /v1/admin/releases/:code: when it was announced by mistake. */
export async function takeBack(request, env, code) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  if (!admin.owner) fail(403, 'owner_only', 'Only the owner announces a version');
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM releases WHERE code = ?`).bind(Number(code)),
    logged(env, admin, 'unrelease', 'release', String(Number(code)), { note: `number ${Number(code)}`, onlyChanged: true }),
  ]);
  return json({ ok: true });
}
