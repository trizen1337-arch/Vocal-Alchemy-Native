// Stage 3: judge sessions. The server picks every track, checks every
// listen, and decides what a rating is worth. The app only reports what it
// played. Judging is double-blind: the judge gets no title, artist or track
// id until the rating is locked in, and the artist never learns who judged.

import { fail, json, body, now, rand, newId, int, str, dayOf, weekOf, DAY } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { RULES } from './rules.js';
import { serveObject } from './tracks.js';

async function currentSession(env, judgeId, t) {
  const s = await env.DB.prepare(
    `SELECT * FROM judge_sessions WHERE judge_id = ? AND last_at >= ? ORDER BY last_at DESC LIMIT 1`,
  ).bind(judgeId, t - RULES.sessionIdleMs).first();
  if (s) return s;
  const id = newId('js_');
  await env.DB.prepare(`INSERT INTO judge_sessions (id, judge_id, started_at, last_at) VALUES (?, ?, ?, ?)`)
    .bind(id, judgeId, t, t).run();
  return { id, judge_id: judgeId, started_at: t, last_at: t, skips: 0, served: 0 };
}

/** What must be heard before a rating counts: 60% or 90 s, whichever is first. */
export function needMs(durationMs) {
  return Math.min(Math.ceil(durationMs * RULES.listenFraction), RULES.listenCapMs);
}

function assignmentView(a, track, session) {
  return {
    id: a.id,
    durationMs: track.duration_ms,
    needMs: needMs(track.duration_ms),
    heardMs: a.heard_ms,
    audio: `/v1/judge/${a.id}/audio`,
    skipsLeft: Math.max(0, RULES.skipsPerSession - session.skips),
  };
}

// Tracks this judge may get: live, not their own, not from anyone blocked
// either way, not from an artist they had in the last 30 days, never twice.
const ELIGIBLE = `
  FROM tracks t JOIN users u ON u.id = t.user_id
 WHERE t.status = 'live' AND u.banned = 0 AND t.user_id != ?1
   AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?1)
   AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?1)
   AND t.user_id NOT IN (SELECT artist_id FROM assignments WHERE judge_id = ?1 AND created_at >= ?2)
   AND t.id NOT IN (SELECT track_id FROM assignments WHERE judge_id = ?1)`;

async function pick(env, judgeId, t) {
  const since = t - RULES.pairCooldownDays * DAY;
  const r = rand(env);
  // About 1 in 20 served tracks is a hidden calibration track.
  if (r < 1 / RULES.calibrationEvery) {
    const cal = (await env.DB.prepare(`SELECT t.* ${ELIGIBLE} AND t.is_calibration = 1 LIMIT 20`)
      .bind(judgeId, since).all()).results;
    if (cal.length) return { track: cal[Math.floor(rand(env) * cal.length)], calibration: true };
  }
  const open = `(SELECT COUNT(*) FROM assignments a WHERE a.track_id = t.id AND a.status = 'open')`;
  const tiers = [
    // New tracks still owed their guaranteed listens, nearest deadline first.
    [`AND t.is_calibration = 0 AND t.guarantee_until > ?3 AND t.judged_count + ${open} < ${RULES.guaranteedListens}
      ORDER BY t.guarantee_until ASC`, t],
    // Listens the artist paid for with credits.
    [`AND t.is_calibration = 0 AND t.bonus_listens > ${open} ORDER BY t.live_at ASC`, null],
    // Anything else live from the last two weeks, fewest judgments first.
    [`AND t.is_calibration = 0 AND t.live_at >= ?3 ORDER BY t.judged_count ASC, t.live_at DESC`, t - RULES.hotWindowDays * DAY],
  ];
  for (const [tier, extra] of tiers) {
    const params = extra === null ? [judgeId, since] : [judgeId, since, extra];
    const rows = (await env.DB.prepare(`SELECT t.* ${ELIGIBLE} ${tier} LIMIT 5`).bind(...params).all()).results;
    // Random among the front of the line, so nobody can time a queue slot.
    if (rows.length) return { track: rows[Math.floor(rand(env) * rows.length)], calibration: false };
  }
  return null;
}

/** POST /v1/judge/next */
export async function next(request, env) {
  const judge = await requireUser(request, env);
  const t = now(env);
  const session = await currentSession(env, judge.id, t);
  // An open assignment comes back as it is: asking again can't fish for a better track.
  const open = await env.DB.prepare(
    `SELECT a.*, t.duration_ms FROM assignments a JOIN tracks t ON t.id = a.track_id
      WHERE a.judge_id = ? AND a.status = 'open' AND t.status = 'live' ORDER BY a.created_at DESC LIMIT 1`,
  ).bind(judge.id).first();
  if (open) return json({ assignment: assignmentView(open, open, session) });
  const picked = await pick(env, judge.id, t);
  await env.DB.prepare(`UPDATE judge_sessions SET last_at = ?, served = served + ? WHERE id = ?`)
    .bind(t, picked ? 1 : 0, session.id).run();
  if (!picked) return json({ assignment: null });
  const a = {
    id: newId('a_'), session_id: session.id, judge_id: judge.id, track_id: picked.track.id,
    artist_id: picked.track.user_id, calibration: picked.calibration ? 1 : 0, created_at: t, heard_ms: 0,
  };
  await env.DB.prepare(
    `INSERT INTO assignments (id, session_id, judge_id, track_id, artist_id, calibration, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).bind(a.id, a.session_id, a.judge_id, a.track_id, a.artist_id, a.calibration, a.created_at).run();
  return json({ assignment: assignmentView(a, picked.track, session) });
}

async function openAssignment(env, judge, id) {
  const a = await env.DB.prepare(
    `SELECT a.*, t.duration_ms, t.audio_key, t.status track_status FROM assignments a JOIN tracks t ON t.id = a.track_id WHERE a.id = ?`,
  ).bind(id).first();
  if (!a || a.judge_id !== judge.id) fail(404, 'no_assignment');
  if (a.status !== 'open') fail(409, 'assignment_closed');
  if (a.track_status !== 'live') {
    await env.DB.prepare(`UPDATE assignments SET status = 'expired' WHERE id = ?`).bind(id).run();
    fail(410, 'track_gone');
  }
  return a;
}

export async function audio(request, env, id) {
  const judge = await requireUser(request, env);
  const a = await openAssignment(env, judge, id);
  return serveObject(request, env, a.audio_key);
}

/** POST /v1/judge/:id/ping {positionMs}. Heard time never runs ahead of the clock. */
export async function ping(request, env, id) {
  const judge = await requireUser(request, env);
  const a = await openAssignment(env, judge, id);
  const b = await body(request);
  const position = int(b.positionMs, { min: 0, max: a.duration_ms + 1000, name: 'position' });
  const t = now(env);
  const heard = Math.min(Math.max(a.heard_ms, position), t - a.created_at + RULES.pingSlackMs, a.duration_ms);
  await env.DB.prepare(`UPDATE assignments SET heard_ms = ?, last_ping_at = ? WHERE id = ?`).bind(heard, t, id).run();
  await env.DB.prepare(`UPDATE judge_sessions SET last_at = ? WHERE id = ?`).bind(t, a.session_id).run();
  return json({ heardMs: heard, needMs: needMs(a.duration_ms), ready: heard >= needMs(a.duration_ms) });
}

/** POST /v1/judge/:id/skip: three a session, and skips earn nothing. */
export async function skip(request, env, id) {
  const judge = await requireUser(request, env);
  const a = await openAssignment(env, judge, id);
  const s = await env.DB.prepare(`SELECT * FROM judge_sessions WHERE id = ?`).bind(a.session_id).first();
  if (s.skips >= RULES.skipsPerSession) fail(429, 'no_skips_left', 'Rate this one to keep going');
  await env.DB.batch([
    env.DB.prepare(`UPDATE assignments SET status = 'skipped' WHERE id = ?`).bind(id),
    env.DB.prepare(`UPDATE judge_sessions SET skips = skips + 1, last_at = ? WHERE id = ?`).bind(now(env), s.id),
  ]);
  return json({ skipsLeft: RULES.skipsPerSession - s.skips - 1 });
}

/** What one rating from [judge] on [artistId] is worth right now. */
export async function ratingWeight(env, judge, artistId, t) {
  let w = judge.judge_weight * judge.penalty;
  const young = t - judge.created_at < RULES.newAccountDays * DAY || judge.judgments < RULES.newAccountJudgments;
  if (young) w *= RULES.newAccountFactor;
  // Two accounts that keep rating each other high count for a quarter.
  const since = t - RULES.pairWindowDays * DAY;
  const pair = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM judgments WHERE judge_id = ?1 AND artist_id = ?2 AND score >= ?3 AND created_at >= ?4 AND calibration = 0) ab,
            (SELECT COUNT(*) FROM judgments WHERE judge_id = ?2 AND artist_id = ?1 AND score >= ?3 AND created_at >= ?4 AND calibration = 0) ba`,
  ).bind(judge.id, artistId, RULES.pairHighScore, since).first();
  if (pair.ab >= RULES.pairHighCount && pair.ba >= RULES.pairHighCount) w *= RULES.pairDiscountFactor;
  // Rating everything the same says nothing.
  const recent = (await env.DB.prepare(`SELECT score FROM judgments WHERE judge_id = ? ORDER BY created_at DESC LIMIT ?`)
    .bind(judge.id, RULES.flatScoresWindow).all()).results.map((r) => r.score);
  if (recent.length >= RULES.flatScoresWindow) {
    const mean = recent.reduce((a, b) => a + b, 0) / recent.length;
    const sd = Math.sqrt(recent.reduce((a, b) => a + (b - mean) ** 2, 0) / recent.length);
    if (sd < 0.5) w *= RULES.flatScoresFactor;
  }
  // Skipping through most of what you're served.
  const last = await env.DB.prepare(
    `SELECT COUNT(*) n, SUM(status = 'skipped') skipped FROM (SELECT status FROM assignments WHERE judge_id = ? AND status IN ('rated','skipped') ORDER BY created_at DESC LIMIT 30)`,
  ).bind(judge.id).first();
  if (last.n >= 10 && last.skipped / last.n > 0.5) w *= 0.5;
  return Math.max(RULES.minJudgeWeight, Math.round(w * 1000) / 1000);
}

/** Calibration moves the judge's base weight: far from the known rating, less weight. */
export function calibratedWeight(avgErr) {
  return Math.min(1, Math.max(0.2, 1 - Math.max(0, avgErr - 1.5) / 5));
}

async function creditsToday(env, userId, day) {
  return (await env.DB.prepare(
    `SELECT COALESCE(SUM(delta), 0) n FROM credit_ledger WHERE user_id = ? AND day = ? AND reason = 'judged'`,
  ).bind(userId, day).first()).n;
}

/** POST /v1/judge/:id/rate {score 1-10, comment?} */
export async function rate(request, env, id) {
  const judge = await requireUser(request, env);
  const a = await openAssignment(env, judge, id);
  const b = await body(request);
  const score = int(b.score, { min: 1, max: 10, name: 'score' });
  const comment = b.comment ? str(b.comment, { max: 500, name: 'comment' }) : '';
  if (a.heard_ms < needMs(a.duration_ms)) fail(409, 'keep_listening', 'Listen a little longer first');
  const t = now(env);
  const day = dayOf(t);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(a.track_id).first();
  const weight = a.calibration ? 0 : await ratingWeight(env, judge, a.artist_id, t);
  const earned = Math.max(0, Math.min(RULES.creditPerJudgment, RULES.dailyCreditCap - (await creditsToday(env, judge.id, day))));
  const commentId = comment ? newId('c_') : null;

  const stmts = [
    env.DB.prepare(`UPDATE assignments SET status = 'rated' WHERE id = ? AND status = 'open'`).bind(id),
    env.DB.prepare(
      `INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, calibration, comment_id, week, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(newId('j_'), id, judge.id, a.track_id, a.artist_id, score, weight, a.calibration, commentId, weekOf(t), t),
    env.DB.prepare(`UPDATE users SET judgments = judgments + 1 WHERE id = ?`).bind(judge.id),
    env.DB.prepare(`UPDATE judge_sessions SET last_at = ? WHERE id = ?`).bind(t, a.session_id),
  ];
  if (commentId) {
    stmts.push(env.DB.prepare(
      `INSERT INTO comments (id, track_id, user_id, body, anonymous, created_at) VALUES (?, ?, ?, ?, 1, ?)`,
    ).bind(commentId, a.track_id, judge.id, comment, t));
  }
  if (!a.calibration) {
    // A listen past the guarantee uses up one the artist bought.
    const usesBonus = track.judged_count >= RULES.guaranteedListens || track.guarantee_until <= t;
    stmts.push(env.DB.prepare(
      `UPDATE tracks SET judged_count = judged_count + 1, bonus_listens = MAX(0, bonus_listens - ?) WHERE id = ?`,
    ).bind(usesBonus && track.bonus_listens > 0 ? 1 : 0, a.track_id));
  } else {
    const err = Math.abs(score - track.calib_score);
    const n = judge.calib_count;
    const avg = (judge.calib_err_avg * n + err) / (n + 1);
    stmts.push(env.DB.prepare(`UPDATE users SET calib_count = ?, calib_err_avg = ?, judge_weight = ? WHERE id = ?`)
      .bind(n + 1, avg, calibratedWeight(avg), judge.id));
  }
  if (earned > 0) {
    stmts.push(
      env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES (?, ?, ?, 'judged', ?, ?)`)
        .bind(newId('l_'), judge.id, earned, day, t),
      env.DB.prepare(`UPDATE users SET credits = credits + ? WHERE id = ?`).bind(earned, judge.id),
    );
  }
  await env.DB.batch(stmts);
  // Locked in: now the judge may see whose it was.
  const artist = await env.DB.prepare(`SELECT handle, display_name FROM users WHERE id = ?`).bind(a.artist_id).first();
  const credits = (await env.DB.prepare(`SELECT credits FROM users WHERE id = ?`).bind(judge.id).first()).credits;
  return json({
    revealed: { trackId: track.id, title: track.title, artist: { handle: artist.handle, displayName: artist.display_name } },
    creditsEarned: earned,
    credits,
    capReached: earned < RULES.creditPerJudgment,
  });
}

export async function stats(request, env) {
  const judge = await requireUser(request, env);
  const day = dayOf(now(env));
  return json({
    credits: judge.credits,
    judgments: judge.judgments,
    creditsToday: await creditsToday(env, judge.id, day),
    dailyCap: RULES.dailyCreditCap,
  });
}

/** POST /v1/tracks/:id/listens {count}: spend credits on extra judged listens. */
export async function buyListens(request, env, trackId) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const count = int(b.count, { min: 1, max: 50, name: 'count' });
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(trackId).first();
  if (!track || track.user_id !== user.id || track.status !== 'live') fail(404, 'no_track');
  const t = now(env);
  // The conditional update is what stops two taps spending the same credits.
  const r = await env.DB.prepare(`UPDATE users SET credits = credits - ? WHERE id = ? AND credits >= ?`)
    .bind(count, user.id, count).run();
  if (r.meta.changes === 0) fail(402, 'not_enough_credits');
  await env.DB.batch([
    env.DB.prepare(`UPDATE tracks SET bonus_listens = bonus_listens + ? WHERE id = ?`).bind(count, trackId),
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES (?, ?, ?, 'spent_listens', ?, ?)`)
      .bind(newId('l_'), user.id, -count, dayOf(t), t),
  ]);
  return json({ credits: user.credits - count, bonusListens: track.bonus_listens + count });
}

/** POST /v1/admin/calibration {trackId, score}: set a track aside with a known rating. */
export async function setCalibration(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  const score = int(b.score, { min: 1, max: 10, name: 'score' });
  const r = await env.DB.prepare(`UPDATE tracks SET is_calibration = 1, calib_score = ? WHERE id = ? AND status = 'live'`)
    .bind(score, String(b.trackId || '')).run();
  if (!r.meta.changes) fail(404, 'no_track');
  return json({ ok: true });
}
