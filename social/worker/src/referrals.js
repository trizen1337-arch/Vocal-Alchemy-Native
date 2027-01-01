import { requireFresh, requireUser } from './auth.js';
import { RULES_VERSION } from './communityRules.js';
import { requireOwner } from './editorial.js';
import { openEnrollmentSql, referralEligible, referralEnabled } from './enrollmentPolicy.js';
import { publicOrigin } from './publicLinks.js';
import { RULES } from './rules.js';
import { logged } from './team.js';
import { mailOn } from './youngMail.js';
import { body, DAY, dayOf, fail, flag, newId, now, privateJson } from './util.js';

const defaults = (env) => ({ open: flag(env, 'OPEN_SIGNUPS'), generate: false, rewards: false, suspended: false,
  credits: 0, minDays: 7, minSongs: 1, dailyUserCap: 0, dailyTotalCap: 0 });

export async function availability(request, env) {
  const p = await env.DB.prepare(`SELECT ${openEnrollmentSql(env)} open, ${referralEnabled} referrals`).first();
  return privateJson({ open: !!p.open, referrals: !!p.referrals, email: mailOn(env) });
}

async function policy(env) {
  const p = await env.DB.prepare('SELECT * FROM enrollment_policy WHERE id = 1').first();
  return p ? { open: !!p.open, generate: !!p.generate, rewards: !!p.rewards, suspended: !!p.suspended,
    credits: p.credits, minDays: p.min_days, minSongs: p.min_songs, dailyUserCap: p.user_cap, dailyTotalCap: p.total_cap } : defaults(env);
}

export async function ownerPolicy(request, env) {
  await requireOwner(request, env);
  return privateJson({ enrollment: await policy(env) });
}

export async function setPolicy(request, env) {
  const owner = await requireOwner(request, env);
  requireFresh(env, owner);
  const b = await body(request);
  const { open, generate, rewards, suspended, credits, minDays, minSongs, dailyUserCap, dailyTotalCap } = b;
  const count = (n, low, high) => Number.isSafeInteger(n) && n >= low && n <= high;
  if (![open, generate, rewards, suspended].every((x) => typeof x === 'boolean') ||
      !count(credits, rewards ? 1 : 0, 1_000_000) || !count(minDays, 7, 365) || !count(minSongs, 1, 20) ||
      !count(dailyUserCap, credits, 1_000_000) || !count(dailyTotalCap, dailyUserCap, 1_000_000))
    fail(400, 'bad_enrollment_policy', 'Provide the four switches, the award, both daily caps, and qualification limits.');
  if (rewards && !suspended && !env.AUTH_PEPPER) fail(409, 'referral_rewards_unavailable', 'Configure the stable identity key before enabling rewards.');
  const write = env.DB.prepare(`INSERT INTO enrollment_policy VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET open=excluded.open, generate=excluded.generate, rewards=excluded.rewards,
      suspended=excluded.suspended, credits=excluded.credits, min_days=excluded.min_days,
      min_songs=excluded.min_songs, user_cap=excluded.user_cap, total_cap=excluded.total_cap
    WHERE (open,generate,rewards,suspended,credits,min_days,min_songs,user_cap,total_cap) IS NOT
      (excluded.open,excluded.generate,excluded.rewards,excluded.suspended,excluded.credits,excluded.min_days,excluded.min_songs,excluded.user_cap,excluded.total_cap)`)
    .bind(open, generate, rewards, suspended, credits, minDays, minSongs, dailyUserCap, dailyTotalCap);
  await env.DB.batch([write, logged(env, owner, 'enrollment_policy', 'user', owner.id, {
    note: JSON.stringify({ open, generate, rewards, suspended, credits, minDays, minSongs, dailyUserCap, dailyTotalCap }), onlyChanged: true,
  })]);
  return privateJson({ enrollment: await policy(env) });
}

const codeLink = (env, code) => publicOrigin(env) + '/account?referral=' + encodeURIComponent(code);
const codeAccess = `EXISTS (SELECT 1 FROM users u WHERE u.id = ?1 AND ${referralEligible('u', '?2')}) AND ${referralEnabled}`;
const qualifies = `${referralEligible('s', '?2')} AND s.created_at <= ?2 - p.min_days * ${DAY}
  AND EXISTS (SELECT 1 FROM community_rules_acceptances cr WHERE cr.user_id = s.id AND cr.version = '${RULES_VERSION}')
  AND COALESCE(s.invited_by, '') != r.referrer_id
  AND (SELECT COUNT(*) FROM tracks t WHERE t.user_id = s.id AND t.status = 'live' AND t.kind = 'song'
    AND t.is_calibration = 0 AND t.battle_only = 0) >= p.min_songs`;

async function summary(env, user) {
  const at = now(env);
  const [state, totals, rows] = (await env.DB.batch([
    env.DB.prepare(`SELECT (${codeAccess}) can_generate, COALESCE((SELECT rewards AND NOT suspended FROM enrollment_policy WHERE id = 1),0) rewards,
      (SELECT code FROM referral_codes WHERE user_id = ?1 AND expires_at > ?2 AND remaining > 0) code,
      EXISTS(SELECT 1 FROM referral_codes WHERE user_id = ?1 AND expires_at > ?2 AND remaining = 0) exhausted`).bind(user.id, at),
    env.DB.prepare(`SELECT COUNT(*) joined, COALESCE(SUM(earned), 0) earned,
      COALESCE(SUM(earned > 0), 0) paid FROM referral_signups WHERE referrer_id = ?`).bind(user.id),
    env.DB.prepare(`SELECT r.id FROM referral_signups r JOIN users s ON s.id = r.recruit_id
      JOIN enrollment_policy p ON p.id = 1 AND p.rewards = 1 AND p.suspended = 0
      JOIN users ref ON ref.id = r.referrer_id
      WHERE r.referrer_id = ?1 AND r.earned = 0 AND ${referralEligible('ref', '?2')} AND ${qualifies}
      ORDER BY r.created_at, r.id LIMIT 30`).bind(user.id, at),
  ])).map((r) => r.results);
  const info = state[0];
  const code = info.can_generate ? info.code : null;
  return { ...totals[0], code, link: code ? codeLink(env, code) : null, canGenerate: !!info.can_generate && !info.exhausted,
    rewards: !!info.rewards, claimable: rows.map((r) => r.id) };
}

export async function mine(request, env) {
  return privateJson(await summary(env, await requireUser(request, env)));
}

export async function generate(request, env) {
  const user = await requireUser(request, env), t = now(env);
  const code = 'R-' + Array.from(crypto.getRandomValues(new Uint8Array(7)), (b) => b.toString(16).padStart(2, '0')).join('').toUpperCase();
  await env.DB.prepare(`INSERT INTO referral_codes (user_id, code, expires_at, remaining)
    SELECT ?1, ?3, ?4, ?5 WHERE ${codeAccess}
    ON CONFLICT(user_id) DO UPDATE SET code = excluded.code, expires_at = excluded.expires_at, remaining = excluded.remaining
    WHERE referral_codes.expires_at <= ?2`)
    .bind(user.id, t, code, t + RULES.inviteDays * DAY, RULES.invitesOpen).run();
  const result = await summary(env, user);
  if (!result.code) fail(403, 'referral_unavailable', 'Referral codes are unavailable. If enabled, link a verified Google account first.');
  return privateJson(result);
}

async function identityKey(env, subject) {
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey('raw', encoder.encode(env.AUTH_PEPPER), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return Array.from(new Uint8Array(await crypto.subtle.sign('HMAC', key,
    encoder.encode('deivox/referral/v1:' + subject))), (b) => b.toString(16).padStart(2, '0')).join('');
}

export async function claim(request, env, id) {
  const user = await requireUser(request, env), at = now(env);
  if (!env.AUTH_PEPPER) fail(409, 'referral_rewards_unavailable');
  const row = await env.DB.prepare(`SELECT r.earned, s.google_subject FROM referral_signups r JOIN users s ON s.id = r.recruit_id
    WHERE r.id = ? AND r.referrer_id = ?`).bind(id, user.id).first();
  if (!row) fail(404, 'no_referral');
  if (row.earned) return privateJson({ paid: row.earned });
  if (!row.google_subject) fail(409, 'referral_not_ready', 'The referral has not qualified for a reward.');
  const key = await identityKey(env, row.google_subject), ledger = newId('l_');
  const [put, , result] = await env.DB.batch([
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
      SELECT ?3, r.referrer_id, p.credits, 'referral', ?4, ?2, ?5
      FROM referral_signups r JOIN users s ON s.id = r.recruit_id JOIN users ref ON ref.id = r.referrer_id
      JOIN enrollment_policy p ON p.id = 1 AND p.rewards = 1 AND p.suspended = 0
      WHERE r.referrer_id = ?1 AND r.id = ?6 AND r.earned = 0 AND p.credits > 0
        AND s.google_subject = ?7 AND s.google_subject != ref.google_subject
        AND ${referralEligible('ref', '?2')} AND ${qualifies}
        AND p.credits + (SELECT COALESCE(SUM(delta),0) FROM credit_ledger WHERE reason='referral' AND day=?4 AND user_id=?1) <= p.user_cap
        AND p.credits + (SELECT COALESCE(SUM(delta),0) FROM credit_ledger WHERE reason='referral' AND day=?4) <= p.total_cap
      ON CONFLICT DO NOTHING`).bind(user.id, at, ledger, dayOf(at), key, id, row.google_subject),
    env.DB.prepare(`UPDATE referral_signups SET earned = (SELECT delta FROM credit_ledger WHERE id = ?1)
      WHERE id = ?2 AND EXISTS (SELECT 1 FROM credit_ledger WHERE id = ?1)`).bind(ledger, id),
    env.DB.prepare('SELECT earned FROM referral_signups WHERE id = ?').bind(id),
  ]);
  const paid = result.results[0]?.earned;
  if (!paid) fail(409, 'referral_not_ready', 'This referral is not payable now. Check your referral status or try again tomorrow.');
  return privateJson({ paid, newlyPaid: !!put.meta.changes });
}
