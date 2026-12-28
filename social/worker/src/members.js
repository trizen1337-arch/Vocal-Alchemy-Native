// Membership: more room to be heard and to keep things, for whoever pays for
// the servers, and for whoever earns it here instead. What it never touches:
// who judges a song, how it is rated, plays, charts and battles. And nothing
// that everyone has today is taken away to be sold back.

import { fail, json, body, int, now, newId, dayOf, DAY } from './util.js';
import { requireUser, requireAdmin, requireFresh } from './auth.js';
import { logged } from './team.js';
import { userByHandle } from './graph.js';
import { notice, runAll } from './notices.js';
import { RULES } from './rules.js';

export const isMember = (env, user) => user.premium_until > now(env);

/** What someone has a day or a week of, by whether they are a member. */
export const allowance = (env, user) => {
  const on = isMember(env, user);
  return {
    sends: on ? RULES.member.sendsPerWeek : RULES.sendsPerWeek,
    uploads: on ? RULES.member.uploadsPerDay : RULES.uploadsPerDay,
    checkin: on ? RULES.member.checkinTimes : 1,
  };
};

async function view(env, user) {
  const last = await env.DB.prepare(`SELECT how FROM memberships WHERE user_id = ? AND how != 'ended' ORDER BY created_at DESC LIMIT 1`).bind(user.id).first();
  const on = isMember(env, user);
  const P = RULES.prizes;
  return {
    member: on, until: on ? user.premium_until : null, how: on ? last?.how ?? 'gift' : null,
    ...(env.AI && user.barvis_plus_until > now(env) ? { barvisPlus: reviewPlan(env, user) } : {}),
    credits: user.credits,
    week: { credits: RULES.member.weekCost, days: RULES.member.weekDays, open: !on || user.premium_until < now(env) + RULES.member.aheadDays * DAY },
    month: { credits: RULES.member.monthCost, days: RULES.member.monthDays, open: !on || user.premium_until < now(env) + RULES.member.aheadDays * DAY },
    // [everyone, members]
    gives: [
      { id: 'sends', from: RULES.sendsPerWeek, to: RULES.member.sendsPerWeek },
      { id: 'space', from: RULES.freeStorageBytes, to: RULES.premiumStorageBytes },
      { id: 'uploads', from: RULES.uploadsPerDay, to: RULES.member.uploadsPerDay },
      { id: 'checkin', from: 1, to: RULES.member.checkinTimes },
      ...(env.AI ? [{ id: 'barvis', from: RULES.barvis.freeSongs, to: RULES.barvis.memberPerDay }] : []),
      { id: 'ring', from: 0, to: 1 },
    ],
    earns: [
      { id: 'judge', credits: RULES.creditPerJudgment, most: RULES.dailyCreditCap },
      { id: 'helpful', credits: RULES.creditPerHelpful, most: RULES.helpfulPerDay },
      { id: 'contest', credits: P.contest[0], least: P.contestEntry },
      { id: 'battle', credits: P.battle, most: P.battle * P.battlesPerDay },
      { id: 'chart', credits: P.chart[0] },
      { id: 'beatday', credits: P.beatday[0] },
      { id: 'clash', credits: P.clash },
      { id: 'beatUsed', credits: P.beatUsed },
      { id: 'friend', credits: RULES.career.friend },
      { id: 'week', credits: RULES.weeklyCredits },
      { id: 'checkin', credits: Math.max(...RULES.checkin) },
    ],
  };
}

/** GET /v1/membership */
export async function membership(request, env) {
  return json({ membership: await view(env, await requireUser(request, env)) });
}

/** POST /v1/membership {with: 'credits', days?: 7|30}: a week or a month of it, for credits. */
export async function spendOnIt(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const M = RULES.member;
  const cost = { [M.weekDays]: M.weekCost, [M.monthDays]: M.monthCost }[b.days ?? M.weekDays];
  if (b.with !== 'credits' || !cost) fail(400, 'bad_field');
  const days = b.days ?? M.weekDays;
  const t = now(env);
  const id = newId('mb_');
  // One transaction: the line is only written if the credits are there, and
  // the credits only go if the line is.
  const [line] = await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO memberships (id, user_id, how, days, created_at, ends_at)
       SELECT ?1, id, 'credits', ?2, ?3, MAX(premium_until, ?3) + ?4 FROM users WHERE id = ?5 AND credits >= ?6 AND premium_until < ?7`,
    ).bind(id, days, t, days * DAY, user.id, cost, t + M.aheadDays * DAY),
    env.DB.prepare(`UPDATE users SET credits = credits - ?1, premium_until = (SELECT ends_at FROM memberships WHERE id = ?2) WHERE id = ?3 AND EXISTS (SELECT 1 FROM memberships WHERE id = ?2)`)
      .bind(cost, id, user.id),
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) SELECT ?1, ?2, ?3, 'spent_member', ?4, ?5 WHERE EXISTS (SELECT 1 FROM memberships WHERE id = ?6)`)
      .bind(newId('l_'), user.id, -cost, dayOf(t), t, id),
  ]);
  const fresh = await env.DB.prepare(`SELECT * FROM users WHERE id = ?`).bind(user.id).first();
  if (!line.meta.changes) {
    if (fresh.credits < cost) fail(402, 'not_enough_credits', `That takes ${cost} credits. You have ${fresh.credits}`);
    fail(409, 'far_enough', 'You are a member for a good while already');
  }
  return json({ membership: await view(env, fresh) }, 201);
}

/** POST /v1/admin/membership {handle, days}: gives it, or with 0 days ends it now. */
export async function giveMembership(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  requireFresh(env, admin);
  const b = await body(request);
  const days = int(b.days, { min: 0, max: 366, name: 'days' });
  const u = await userByHandle(env, b.handle || '');
  const t = now(env);
  const until = days ? Math.max(t, u.premium_until) + days * DAY : 0;
  await runAll(env, [
    env.DB.prepare(`UPDATE users SET premium_until = ? WHERE id = ?`).bind(until, u.id),
    env.DB.prepare(`INSERT INTO memberships (id, user_id, how, days, by_user, created_at, ends_at) VALUES (?, ?, ?, ?, ?, ?, ?)`)
      .bind(newId('mb_'), u.id, days ? 'gift' : 'ended', days, admin.id, t, until),
    logged(env, admin, 'member', 'user', u.id, { about: u.id, note: days ? `${days} days` : 'ended' }),
    days && u.id !== admin.id && notice(env, { to: u.id, key: 'member', kind: 'member', actor: admin.id, body: String(days) }),
  ]);
  return json({ ok: true, until: until || null });
}

// Plus replaces the review limits only. It cannot affect rank, votes or rewards.
export function reviewPlan(env, user) {
  if (user.barvis_plus_until > now(env)) return { ...RULES.barvis.plus, until: user.barvis_plus_until };
  if (isMember(env, user)) return { shortPerDay: RULES.barvis.memberPerDay, fullPerWeek: 1 };
  return { shortPerDay: 0, fullPerWeek: 0 };
}

// Pilot only. Set a duration from now, never stack a retried request.
export async function grantBarvisPlus(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  requireFresh(env, admin);
  const b = await body(request);
  const days = int(b.days, { min: 0, max: 366, name: 'days' });
  const u = await userByHandle(env, b.handle || '');
  const until = days ? now(env) + days * DAY : 0;
  await runAll(env, [
    env.DB.prepare('UPDATE users SET barvis_plus_until = ? WHERE id = ?').bind(until, u.id),
    logged(env, admin, 'member', 'user', u.id, { about: u.id, note: 'Barvis Plus • ' + (days ? days + ' days' : 'ended') }),
  ]);
  return json({ ok: true, until: until || null });
}
