// Membership for somebody else: for credits here, or by card in the shop
// (pay.js). It goes on top of what they have and never renews by itself.

import { fail, json, body, now, newId, dayOf, DAY } from './util.js';
import { requireUser } from './auth.js';
import { userByHandle, blockedEither } from './graph.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';
import { shopOpen } from './pay.js';
import { RULES } from './rules.js';

const M = RULES.member;
const SIZES = [{ days: M.weekDays, credits: M.weekCost }, { days: M.monthDays, credits: M.monthCost }];

/** Who it is for. Not oneself, and nobody who has blocked or is blocked: they'd hear from someone they don't want to. */
export async function giftFor(env, user, handle) {
  const to = await userByHandle(env, String(handle || ''));
  if (to.id === user.id) fail(400, 'yourself', 'That’s you. Get it for yourself under Membership');
  if (await blockedEither(env, user.id, to.id)) fail(404, 'no_user');
  return to;
}
const enough = (env, to) => to.premium_until > now(env) + RULES.gift.aheadDays * DAY;
export const told = (env, from, to, days, quiet, id) => notice(env, { to: to.id ?? to, key: `gift:${id}`, kind: quiet ? 'gifted_quiet' : 'gifted', actor: quiet ? null : from, body: String(days) });

/** GET /v1/gift/:handle */
export async function gift(request, env, handle) {
  const user = await requireUser(request, env);
  const to = await giftFor(env, user, handle);
  return json({
    to: person(await env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id = ?`).bind(to.id).first(), 'u', now(env)),
    credits: user.credits, sizes: SIZES, enough: enough(env, to),
    card: (await shopOpen(env, user)) ? { cents: RULES.shop.memberCents, days: M.monthDays } : null,
  });
}

/** POST /v1/gift/:handle {days, quiet?} */
export async function give(request, env, handle) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const to = await giftFor(env, user, handle);
  const size = SIZES.find((s) => s.days === b.days) || fail(400, 'bad_field');
  const t = now(env), id = newId('mb_');
  if (enough(env, to)) fail(409, 'far_enough', 'They are a member for a good while already');
  const [line] = await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO memberships (id, user_id, how, days, by_user, created_at, ends_at)
         SELECT ?1, r.id, 'gift', ?2, s.id, ?3, MAX(r.premium_until, ?3) + ?4 FROM users s, users r
          WHERE s.id = ?5 AND s.credits >= ?6 AND r.id = ?7 AND r.banned = 0 AND r.deleted = 0 AND (SELECT COUNT(*) FROM memberships WHERE by_user = ?5 AND how = 'gift' AND created_at > ?8) < ?9`,
    ).bind(id, size.days, t, size.days * DAY, user.id, size.credits, to.id, t - DAY, RULES.gift.perDay),
    env.DB.prepare(`UPDATE users SET premium_until = (SELECT ends_at FROM memberships WHERE id = ?1) WHERE id = ?2 AND EXISTS (SELECT 1 FROM memberships WHERE id = ?1)`).bind(id, to.id),
    env.DB.prepare(`UPDATE users SET credits = credits - ?1 WHERE id = ?2 AND EXISTS (SELECT 1 FROM memberships WHERE id = ?3)`).bind(size.credits, user.id, id),
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) SELECT ?1, ?2, ?3, 'spent_gift', ?4, ?5 WHERE EXISTS (SELECT 1 FROM memberships WHERE id = ?6)`)
      .bind(newId('l_'), user.id, -size.credits, dayOf(t), t, id),
  ]);
  if (!line.meta.changes) {
    const have = (await env.DB.prepare(`SELECT credits FROM users WHERE id = ?`).bind(user.id).first()).credits;
    if (have < size.credits) fail(402, 'not_enough_credits', `That takes ${size.credits} credits. You have ${have}`);
    fail(429, 'slow_down', 'That was a lot of gifts for one day. Go on tomorrow');
  }
  await runAll(env, [told(env, user.id, to, size.days, b.quiet === true, id)]);
  return json({ ok: true, credits: user.credits - size.credits }, 201);
}
