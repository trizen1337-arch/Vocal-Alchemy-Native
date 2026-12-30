import { readAgeCapabilities } from './age.js';
import { requireUser } from './auth.js';
import { body, fail, json, now } from './util.js';

export const RULES_VERSION = '1';
export const rulesPolicy = () => json({ version: RULES_VERSION, url: '/rules' }, 200, { 'cache-control': 'no-store' });

export async function acceptRules(request, env) {
  const user = await requireUser(request, env);
  const { version, accepted } = await body(request);
  if (accepted !== true) fail(400, 'acceptance_required', 'Choose whether to agree to the house rules');
  if (version !== RULES_VERSION) fail(409, 'rules_changed', 'The house rules changed. Read the current version and try again');
  await env.DB.prepare(
    'INSERT OR IGNORE INTO community_rules_acceptances (user_id, version, accepted_at) SELECT id, ?, ? FROM users WHERE id = ? AND deleted = 0',
  ).bind(RULES_VERSION, now(env), user.id).run();
  const record = await env.DB.prepare(
    'SELECT accepted_at FROM community_rules_acceptances WHERE user_id = ? AND version = ?',
  ).bind(user.id, RULES_VERSION).first();
  if (!record) fail(401, 'signed_out');
  return json({ version: RULES_VERSION, acceptedAt: record.accepted_at }, 200, { 'cache-control': 'no-store' });
}

/** DELETE /v1/me/rules: the agreement is taken back, and nothing goes up until it's given again. What's posted stays. */
export async function withdrawRules(request, env) {
  const user = await requireUser(request, env);
  await env.DB.prepare('DELETE FROM community_rules_acceptances WHERE user_id = ?').bind(user.id).run();
  return json({ version: RULES_VERSION, acceptedAt: null }, 200, { 'cache-control': 'no-store' });
}

export async function rulesAccepted(env, userId) {
  return !!await env.DB.prepare(
    'SELECT 1 FROM community_rules_acceptances WHERE user_id = ? AND version = ?',
  ).bind(userId, RULES_VERSION).first();
}

export async function requireCommunityRules(request, env, capability = 'publish') {
  const user = await requireUser(request, env);
  if (!(await readAgeCapabilities(env, user))[capability]) fail(403, 'age_restricted');
  if (!await rulesAccepted(env, user.id)) fail(403, 'rules_required', 'Read and accept the house rules, then try again');
}
