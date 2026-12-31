import { requireFresh, requireUser } from './auth.js';
import { body, fail, newId, privateJson } from './util.js';
import { logged, releaseReviews, rolesOf } from './team.js';
import { notice, runAll } from './notices.js';
import { person, personCols } from './views.js';
import { eligible, KEYS, permissionSql, reviewerSql } from './editorialAccess.js';

export async function requireEditorialPermission(env, user, key) {
  const allowed = await env.DB.prepare(`SELECT 1 FROM users u WHERE u.id = ? AND ${permissionSql('u', key)}`).bind(user.id).first();
  if (!allowed) {
    if (key === 'reviewer') fail(403, 'team_only', 'Only reviewers can do that');
    fail(403, 'editorial_permission_required', 'This action needs an editorial permission');
  }
}

export const requireReviewer = (env, user) => requireEditorialPermission(env, user, 'reviewer');

async function access(env, userId) {
  const { results } = await env.DB.prepare(`SELECT a.kind, a.key, a.enabled, u.handle,
    (${eligible('u')}) eligible, ${reviewerSql('u')} can_review
    FROM users u LEFT JOIN editorial_assignments a ON a.user_id = u.id
    WHERE u.id = ? AND u.deleted = 0`).bind(userId).all();
  if (!results.length) fail(404, 'no_user');
  const enabled = (kind) => KEYS[kind].filter((key) => results.some((r) => r.kind === kind && r.key === key && r.enabled));
  const permissions = enabled('permission');
  const effective = results[0].eligible
    ? KEYS.permission.filter((key) => key === 'reviewer' ? results[0].can_review : permissions.includes(key))
    : [];
  return { handle: results[0].handle, permissions, effective, titles: enabled('title') };
}

export async function mine(request, env) {
  const user = await requireUser(request, env);
  return privateJson({ editorial: await access(env, user.id) });
}

export async function requireOwner(request, env) {
  const user = await requireUser(request, env);
  if (!user.owner) fail(403, 'owner_only');
  return user;
}

async function targetOf(env, handle) {
  const target = await env.DB.prepare('SELECT id, play_reviewer, banned FROM users WHERE handle = ? AND deleted = 0')
    .bind(handle.replace(/^@/, '').toLowerCase()).first();
  if (!target) fail(404, 'no_user');
  return target;
}

/** Everything the page for one person shows the owner: their place in the team, what they were given or refused, and their titles. */
async function whole(env, id) {
  const [[u], lines] = (await env.DB.batch([
    env.DB.prepare(`SELECT ${personCols('u', 'u')}, u.role, u.owner, (${eligible('u')}) fit FROM users u WHERE u.id = ?`).bind(id),
    env.DB.prepare('SELECT kind, key, enabled FROM editorial_assignments WHERE user_id = ?').bind(id),
  ])).map((r) => r.results);
  return { ...person(u, 'u'), ...rolesOf(u.owner ? 'owner' : u.role, lines), held: !u.owner && !u.fit };
}

export async function inspect(request, env, handle) {
  await requireOwner(request, env);
  const { id } = await targetOf(env, handle);
  return privateJson({ editorial: await access(env, id), person: await whole(env, id) });
}

export async function setAssignment(request, env, handle) {
  const owner = await requireOwner(request, env);
  requireFresh(env, owner);
  const { kind, key, enabled } = await body(request);
  if (typeof kind !== 'string' || !Object.hasOwn(KEYS, kind) || !KEYS[kind].includes(key) || typeof enabled !== 'boolean') {
    fail(400, 'bad_editorial_assignment');
  }
  const target = await targetOf(env, handle);
  if (enabled && target.play_reviewer) fail(403, 'play_reviewer_role');
  if (enabled && target.banned) fail(409, 'editorial_account_unavailable');

  // An explicit denial overrides inherited review access without modifying a staff role.
  const update = env.DB.prepare(`INSERT INTO editorial_assignments (user_id, kind, key, enabled)
    SELECT id, ?2, ?3, ?4 FROM users WHERE id = ?1 AND deleted = 0 AND (?4 = 0 OR (play_reviewer = 0 AND banned = 0))
    ON CONFLICT (user_id, kind, key) DO UPDATE SET enabled = excluded.enabled
    WHERE editorial_assignments.enabled != excluded.enabled`).bind(target.id, kind, key, enabled ? 1 : 0);
  const auditId = newId('m_');
  const audit = logged(env, owner, 'editorial_' + kind, 'user', target.id, {
    about: target.id, note: key + (enabled ? ' granted' : ' revoked'), auditId, onlyChanged: true,
  });
  const role = kind === 'permission', only = { sql: 'SELECT 1 FROM mod_actions WHERE id = ?', args: [auditId] };
  await runAll(env, [
    update, audit,
    // They hear of a role they got, with the way to it. A title is shown to nobody yet, so nothing is said of one.
    role && enabled && notice(env, { to: target.id, key: `role:${key}`, kind: key === 'reviewer' ? 'role' : 'role_music', actor: owner.id, body: key, only }),
    role && !enabled && env.DB.prepare('DELETE FROM notices WHERE user_id = ? AND key = ?').bind(target.id, `role:${key}`),
    // A reset code from before would let its maker into an account that can now do more.
    role && enabled && env.DB.prepare('DELETE FROM password_claims WHERE user_id = ?').bind(target.id),
    role && key === 'reviewer' && !enabled && releaseReviews(env, target.id),
    // The reviewers of old have it as their place in the team. It ends there as well.
    role && key === 'reviewer' && !enabled && env.DB.prepare(`UPDATE users SET role = 'user' WHERE id = ? AND role = 'reviewer'`).bind(target.id),
  ]);
  return privateJson({ editorial: await access(env, target.id), person: await whole(env, target.id) });
}
