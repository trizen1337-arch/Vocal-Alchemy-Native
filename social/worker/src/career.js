// Career: credits for each first, a few tasks a week, and a little for
// coming back every day.

import { fail, json, body, now, newId, dayOf, weekOf, weekStart, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { notice, runAll } from './notices.js';
import { credit } from './rewards.js';
import { allowance } from './members.js';

/** Whoever invited someone is paid when that person posts a first song, so empty accounts pay nothing. */
export async function rewardInviter(env, user) {
  if (!user.invited_by) return;
  const step = `friend:${user.id}`;
  const t = now(env);
  const amount = RULES.career.friend;
  // Older claims have no ledger ref. Check them inside the same D1 batch
  // as the prize (the credit_prize trigger updates the balance) and notice.
  const only = {
    sql: `SELECT 1 FROM users WHERE id = ? AND banned = 0 AND deleted = 0
          AND NOT EXISTS (SELECT 1 FROM career_claims WHERE user_id = ? AND step = ?)`,
    args: [user.invited_by, user.invited_by, step],
  };
  await runAll(env, [
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
      SELECT ?, ?, ?, 'friend', ?, ?, ? WHERE EXISTS (${only.sql})`)
      .bind(newId('l_'), user.invited_by, amount, dayOf(t), t, step, ...only.args),
    notice(env, { to: user.invited_by, key: step, kind: 'friend_posted', actor: user.id, body: String(amount), only }),
    env.DB.prepare(`INSERT INTO career_claims (user_id, step, created_at)
      SELECT ?, ?, ? WHERE EXISTS (${only.sql})`).bind(user.invited_by, step, t, ...only.args),
  ]);
}

/** How far along each step is: [have, need]. */
async function progress(env, user) {
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM tracks WHERE user_id = ?1 AND status = 'live' AND kind = 'song') songs,
            (SELECT COUNT(*) FROM plays p JOIN tracks t ON t.id = p.track_id WHERE t.user_id = ?1 AND t.status = 'live') plays,
            EXISTS(SELECT 1 FROM crew_members WHERE user_id = ?1) crew,
            EXISTS(SELECT 1 FROM battles WHERE (by_id = ?1 OR to_id = ?1) AND status IN ('voting', 'done')) battle,
            EXISTS(SELECT 1 FROM tracks WHERE user_id = ?1 AND beat_id IS NOT NULL AND status = 'live') OR EXISTS(SELECT 1 FROM beats WHERE user_id = ?1 AND status = 'live') beat,
            EXISTS(SELECT 1 FROM tracks WHERE user_id = ?1 AND contest_id IS NOT NULL AND status = 'live') contest`,
  ).bind(user.id).first();
  return {
    picture: [user.avatar ? 1 : 0, 1],
    follow3: [Math.min(3, user.following_n), 3],
    judge: [Math.min(1, user.judgments), 1],
    song: [Math.min(1, r.songs), 1],
    crew: [r.crew, 1],
    beat: [r.beat, 1],
    battle: [r.battle, 1],
    contest: [r.contest, 1],
    tenListens: [Math.min(10, r.plays), 10],
  };
}

async function weekTasks(env, user, t) {
  const start = weekStart(t);
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM judgments WHERE judge_id = ?1 AND created_at >= ?2 AND (words IS NULL OR words = 'useful')) judge,
            (SELECT COUNT(*) FROM tracks WHERE user_id = ?1 AND status = 'live' AND live_at >= ?2) song,
            (SELECT COUNT(*) FROM battle_votes WHERE user_id = ?1 AND created_at >= ?2) vote,
            (SELECT COUNT(*) FROM comments WHERE user_id = ?1 AND created_at >= ?2 AND anonymous = 0 AND status = 'live') comment`,
  ).bind(user.id, start).first();
  return Object.entries(RULES.weekly).map(([id, need]) => ({ id, have: Math.min(need, r[id]), need }));
}

/** GET /v1/career */
export async function career(request, env) {
  const user = await requireUser(request, env);
  const t = now(env);
  const [claims, days] = (await env.DB.batch([
    env.DB.prepare(`SELECT step FROM career_claims WHERE user_id = ?`).bind(user.id),
    env.DB.prepare(`SELECT day, streak FROM checkins WHERE user_id = ? ORDER BY day DESC LIMIT 1`).bind(user.id),
  ])).map((r) => r.results);
  const claimed = new Set(claims.map((c) => c.step));
  const steps = await progress(env, user);
  const tasks = await weekTasks(env, user, t);
  const last = days[0];
  const today = last?.day === dayOf(t);
  const going = today || last?.day === dayOf(t - DAY);
  const streak = going ? last.streak : 0;
  const week = `week:${weekOf(t)}`;
  const times = allowance(env, user).checkin;
  const pays = RULES.checkin.map((n) => n * times);
  return json({
    credits: user.credits,
    crowns: user.crowns,
    checkin: { today, streak, next: pays[streak % 7], days: pays },
    steps: Object.entries(steps).map(([id, [have, need]]) => ({ id, have, need, credits: RULES.career[id], claimed: claimed.has(id) })),
    friends: { posted: claims.filter((c) => c.step.startsWith('friend:')).length, credits: RULES.career.friend },
    week: { tasks, credits: RULES.weeklyCredits, claimed: claimed.has(week), endsAt: weekStart(t) + 7 * DAY },
  });
}

/** POST /v1/career/checkin: once a day (UTC); missing a day starts the streak over. */
export async function checkin(request, env) {
  const user = await requireUser(request, env);
  const t = now(env);
  const last = await env.DB.prepare(`SELECT day, streak FROM checkins WHERE user_id = ? ORDER BY day DESC LIMIT 1`).bind(user.id).first();
  const streak = last?.day === dayOf(t - DAY) ? last.streak + 1 : 1;
  const r = await env.DB.prepare(`INSERT OR IGNORE INTO checkins (user_id, day, streak) VALUES (?, ?, ?)`).bind(user.id, dayOf(t), streak).run();
  if (!r.meta.changes) fail(409, 'already_checked_in', 'You checked in today. Come back tomorrow');
  const paid = RULES.checkin[(streak - 1) % 7] * allowance(env, user).checkin;
  await env.DB.batch(credit(env, user.id, paid, 'checkin'));
  return json({ streak, credits: user.credits + paid, paid });
}

/** POST /v1/career/claim {step}, where step is one of the steps or "week". */
export async function claim(request, env) {
  const user = await requireUser(request, env);
  const t = now(env);
  const id = String((await body(request)).step || '');
  let paid;
  let step = id;
  if (id === 'week') {
    if ((await weekTasks(env, user, t)).some((x) => x.have < x.need)) fail(409, 'not_done', 'Not done yet');
    step = `week:${weekOf(t)}`;
    paid = RULES.weeklyCredits;
  } else {
    const at = (await progress(env, user))[id] || fail(400, 'bad_step');
    if (at[0] < at[1]) fail(409, 'not_done', 'Not done yet');
    paid = RULES.career[id];
  }
  const r = await env.DB.prepare(`INSERT OR IGNORE INTO career_claims (user_id, step, created_at) VALUES (?, ?, ?)`).bind(user.id, step, t).run();
  if (!r.meta.changes) fail(409, 'already_claimed');
  await env.DB.batch(credit(env, user.id, paid, 'career'));
  return json({ credits: user.credits + paid, paid });
}
