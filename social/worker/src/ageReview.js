import { grownSql } from './age.js';
import { requireUser, requireFresh } from './auth.js';
import { body, fail, json, newId, now } from './util.js';

export async function reviewAge(request, env) {
  const owner = await requireUser(request, env);
  if (!owner.owner) fail(403, 'owner_only');
  requireFresh(env, owner);
  const { handle, decision } = await body(request);
  if (typeof handle !== 'string' || !['hold', 'adult_reviewed'].includes(decision)) fail(400, 'bad_age_decision');
  const target = await env.DB.prepare('SELECT id, owner, play_reviewer FROM users WHERE handle = ? AND deleted = 0').bind(handle).first();
  // People who help run Deivox too: their place in it waits while the hold is on (rank in auth.js).
  if (!target || target.owner || target.play_reviewer) fail(404, 'no_user');
  const hold = decision === 'hold';
  if (!hold) {
    // On hold, or known to be under 18 from their birthday or a store.
    const active = await env.DB.prepare(`SELECT age_hold OR NOT ${grownSql('u')} yes FROM users u WHERE id = ?`).bind(target.id).first();
    if (!active?.yes) fail(409, 'age_hold_required');
  }
  const at = now(env);
  await env.DB.batch([
    env.DB.prepare("UPDATE users SET age_hold = ?, age_band = ?, age_source = 'reviewed', age_recorded_at = ? WHERE id = ? AND deleted = 0")
      .bind(hold ? 1 : 0, hold ? 'unknown' : 'adult', at, target.id),
    // Looked into: what a store said before is settled, and what it says later no longer counts (keepSignal in ages.js).
    ...(hold ? [] : [env.DB.prepare('DELETE FROM account_age_signals WHERE user_id = ?').bind(target.id), env.DB.prepare('DELETE FROM young_people WHERE user_id = ?').bind(target.id)]),
    env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, created_at, person_id)
      VALUES (?, ?, ?, 'user', ?, ?, ?)`)
      .bind(newId('m_'), owner.id, hold ? 'age_hold' : 'age_reviewed', target.id, at, target.id),
  ]);
  return json({ ok: true });
}
