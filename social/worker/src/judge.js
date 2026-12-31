// Stage 3: judge sessions. The server picks every track, checks every
// listen, and decides what a rating is worth. The app only reports what it
// played. Judging is double-blind: the judge gets no title, artist or track
// id until the rating is locked in, and the artist never learns who judged.

import { grownSql } from './age.js';
import { fail, json, body, now, rand, newId, int, str, dayOf, weekOf, bump, forget, DAY } from './util.js';
import { requireUser, requireAdmin, requireAbove } from './auth.js';
import { logged } from './team.js';
import { RULES } from './rules.js';
import { serveObject } from './tracks.js';
import { trackView, trackViews } from './views.js';
import { notice, runAll } from './notices.js';
import { credit } from './rewards.js';
import { editorialBonus } from './editorialRewards.js';
import { readCritique } from './critique.js';
import { rankOf, earOf, fairness } from './ranks.js';
import { hiddenFromSql } from './graph.js';

const LISTENABLE = `t.status = 'live' AND u.banned = 0 AND u.deleted = 0 ${hiddenFromSql('t.user_id').replaceAll('?', '?1')}`;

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
    // The words and the shape of the song help a judge and don't say whose it is.
    lyrics: track.lyrics || '',
    peaks: track.peaks || '',
    genre: track.genre || '',
    explicit: !!track.explicit,
    wordsPay: true, // the credit is for what is written
    skipsLeft: Math.max(0, RULES.skipsPerSession - session.skips),
  };
}

// Tracks this judge may get: live, not their own or one they're on, not from
// anyone blocked either way, not from an artist they had in the last 30 days,
// never twice.
const ELIGIBLE = `
  FROM tracks t JOIN users u ON u.id = t.user_id
 WHERE ${LISTENABLE} AND ${grownSql('u')} AND t.kind = 'song' AND t.battle_only = 0 AND t.user_id != ?1
   AND t.user_id NOT IN (SELECT artist_id FROM assignments WHERE judge_id = ?1 AND created_at >= ?2)
   AND t.id NOT IN (SELECT track_id FROM track_feats WHERE user_id = ?1 UNION ALL SELECT track_id FROM feat_asks WHERE user_id = ?1 AND status = 'asked')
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
  // Keep free slots independent of optional feedback, even while judges listen.
  const open = (purpose) => `(SELECT COUNT(*) FROM assignments a WHERE a.track_id = t.id AND a.status = 'open' AND a.purpose = '${purpose}')`;
  const scored = '(t.judged_count - t.feedback_n)';
  const tiers = [
    ['organic', `AND t.guarantee_until > ?3 AND ${scored} + ${open('organic')} < ${RULES.guaranteedListens}
      ORDER BY ${scored} ASC, t.guarantee_until ASC`, t],
    ['session', `AND EXISTS (SELECT 1 FROM hearings h WHERE h.track_id = t.id AND h.status = 'open'
        AND h.due_at > ?3 AND h.got + ${open('session')} < h.wants) ORDER BY t.id`, t],
    ['bonus', `AND t.bonus_listens > ${open('bonus')} ORDER BY t.live_at ASC`, null],
    ['organic', `AND t.live_at >= ?3 ORDER BY ${scored} ASC, t.live_at DESC`, t - RULES.hotWindowDays * DAY],
  ];
  for (const [purpose, tier, extra] of tiers) {
    const params = extra === null ? [judgeId, since] : [judgeId, since, extra];
    const hearing = purpose === 'session' ? `, (SELECT id FROM hearings WHERE track_id = t.id AND status = 'open') hearing_id` : '';
    const rows = (await env.DB.prepare(`SELECT t.*${hearing} ${ELIGIBLE} AND t.is_calibration = 0 ${tier} LIMIT 5`).bind(...params).all()).results;
    if (rows.length) return { track: rows[Math.floor(rand(env) * rows.length)], purpose, calibration: false };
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
    `SELECT a.*, t.duration_ms, t.lyrics, t.peaks, t.genre, t.explicit FROM assignments a
      JOIN tracks t ON t.id = a.track_id JOIN users u ON u.id = t.user_id
      WHERE a.judge_id = ?1 AND a.status = 'open' AND ${LISTENABLE} ORDER BY a.created_at DESC LIMIT 1`,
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
    `INSERT INTO assignments (id, session_id, judge_id, track_id, artist_id, calibration, created_at, purpose, hearing_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).bind(a.id, a.session_id, a.judge_id, a.track_id, a.artist_id, a.calibration, a.created_at, picked.purpose || 'organic', picked.track.hearing_id ?? null).run();
  return json({ assignment: assignmentView(a, picked.track, session) });
}

async function openAssignment(env, judge, id) {
  const a = await env.DB.prepare(
    `SELECT a.*, t.duration_ms, t.audio_key, (${LISTENABLE}) AS listenable
      FROM assignments a JOIN tracks t ON t.id = a.track_id JOIN users u ON u.id = t.user_id
      WHERE a.judge_id = ?1 AND a.id = ?2`,
  ).bind(judge.id, id).first();
  if (!a) fail(404, 'no_assignment');
  if (a.status !== 'open') fail(409, 'assignment_closed');
  if (!a.listenable) {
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
  await env.DB.batch([
    env.DB.prepare(`UPDATE assignments SET heard_ms = ?, last_ping_at = ? WHERE id = ?`).bind(heard, t, id),
    env.DB.prepare(`UPDATE judge_sessions SET last_at = ? WHERE id = ?`).bind(t, a.session_id),
  ]);
  return json({ heardMs: heard, needMs: needMs(a.duration_ms), ready: heard >= needMs(a.duration_ms) });
}

/** Parts that can be named back to the judge as "the …". */
const SAYABLE = /^(?:bars|lyrics|lines|rhymes|wordplay|story|flow|delivery|cadence|voice|vocals|adlibs|harmon(?:y|ies)|hooks?|chorus|verses?|(?:first|second|third|last) verse|intro|outro|bridge|(?:the |this |that )?beat|instrumental|production|mix|master|808s?|bass|kick|snare|hihats|drums|sample|melody|ending|structure|recording)$/;

const COMPLAINTS = ['skip', 'bad_audio', 'not_music', 'stolen', 'offensive', 'heard_before'];

/** POST /v1/judge/:id/skip {why?}: three a session, and skips earn nothing. */
export async function skip(request, env, id) {
  const judge = await requireUser(request, env);
  const a = await openAssignment(env, judge, id);
  const b = await body(request);
  const why = COMPLAINTS.includes(b.why) ? b.why : 'skip';
  const s = await env.DB.prepare(`SELECT * FROM judge_sessions WHERE id = ?`).bind(a.session_id).first();
  if (s.skips >= RULES.skipsPerSession) fail(429, 'no_skips_left', 'Rate this one to keep going');
  await runAll(env, [
    env.DB.prepare(`UPDATE assignments SET status = 'skipped' WHERE id = ?`).bind(id),
    env.DB.prepare(`UPDATE judge_sessions SET skips = skips + 1, last_at = ? WHERE id = ?`).bind(now(env), s.id),
    // A real complaint goes to the review queue; the judge still doesn't learn whose song it was.
    ['stolen', 'offensive', 'not_music'].includes(why) && env.DB.prepare(
      `INSERT OR IGNORE INTO reports (id, reporter_id, target_type, target_id, reason, note, created_at) VALUES (?, ?, 'track', ?, ?, 'From judging', ?)`,
    ).bind(newId('r_'), judge.id, a.track_id, why === 'stolen' ? 'copyright' : 'other', now(env)),
  ]);
  return json({ skipsLeft: RULES.skipsPerSession - s.skips - 1 });
}

/** What this account's word is worth before looking at whose song it is. */
export function baseWeight(user, t) {
  const young = t - user.created_at < RULES.newAccountDays * DAY || user.judgments < RULES.newAccountJudgments;
  return user.judge_weight * user.penalty * (young ? RULES.newAccountFactor : 1);
}

/** What one rating from [judge] on [artistId] is worth right now. */
export async function ratingWeight(env, judge, artistId, t) {
  // Two accounts that keep rating each other high count for a quarter.
  const since = t - RULES.pairWindowDays * DAY;
  const [pairs, scores, served, extra] = (await env.DB.batch([
    env.DB.prepare(
      `SELECT (SELECT COUNT(*) FROM judgments WHERE judge_id = ?1 AND artist_id = ?2 AND score >= ?3 AND created_at >= ?4 AND calibration = 0 AND feedback_only = 0) ab,
              (SELECT COUNT(*) FROM judgments WHERE judge_id = ?2 AND artist_id = ?1 AND score >= ?3 AND created_at >= ?4 AND calibration = 0 AND feedback_only = 0) ba`,
    ).bind(judge.id, artistId, RULES.pairHighScore, since),
    env.DB.prepare(`SELECT score FROM judgments WHERE judge_id = ? AND feedback_only = 0 ORDER BY created_at DESC LIMIT ?`).bind(judge.id, RULES.flatScoresWindow),
    env.DB.prepare(
      `SELECT COUNT(*) n, SUM(status = 'skipped') skipped FROM (SELECT status FROM assignments WHERE judge_id = ? AND purpose = 'organic' AND status IN ('rated','skipped') ORDER BY created_at DESC LIMIT 30)`,
    ).bind(judge.id),
    env.DB.prepare(`SELECT COUNT(*) n FROM judgments WHERE judge_id = ? AND feedback_only = 1`).bind(judge.id),
  ])).map((r) => r.results);
  let w = baseWeight({ ...judge, judgments: judge.judgments - extra[0].n }, t);
  if (pairs[0].ab >= RULES.pairHighCount && pairs[0].ba >= RULES.pairHighCount) w *= RULES.pairDiscountFactor;
  // Rating everything the same says nothing.
  const recent = scores.map((r) => r.score);
  if (recent.length >= RULES.flatScoresWindow) {
    const mean = recent.reduce((a, b) => a + b, 0) / recent.length;
    const sd = Math.sqrt(recent.reduce((a, b) => a + (b - mean) ** 2, 0) / recent.length);
    if (sd < 0.5) w *= RULES.flatScoresFactor;
  }
  // Skipping through most of what you're served.
  if (served[0].n >= 10 && served[0].skipped / served[0].n > 0.5) w *= 0.5;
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

/** Bars, delivery and impression, 1 to 10 each; the score is their average. The first app sent one score. */
function marksOf(b) {
  if (b.bars === undefined && b.delivery === undefined && b.impression === undefined) {
    const score = int(b.score, { min: 1, max: 10, name: 'score' });
    return { bars: null, delivery: null, impression: null, score };
  }
  const [bars, delivery, impression] = ['bars', 'delivery', 'impression'].map((k) => int(b[k], { min: 1, max: 10, name: k }));
  return { bars, delivery, impression, score: Math.round(((bars + delivery + impression) / 3) * 10) / 10 };
}

/** POST /v1/judge/:id/rate {bars, delivery, impression, comment?} */
export async function rate(request, env, id) {
  const judge = await requireUser(request, env);
  const a = await openAssignment(env, judge, id);
  const b = await body(request);
  const m = marksOf(b);
  const comment = b.comment ? str(b.comment, { max: 500, name: 'comment' }) : '';
  if (a.heard_ms < needMs(a.duration_ms)) fail(409, 'keep_listening', 'Listen a little longer first');
  if (comment && judge.muted_until > now(env)) fail(403, 'muted', 'The team has muted you, so rate it without words');
  const t = now(env);
  const day = dayOf(t);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(a.track_id).first();
  // Asked for with credits: words for the artist, and nothing in any chart.
  const feedback = a.purpose !== 'organic';
  const weight = a.calibration || feedback ? 0 : await ratingWeight(env, judge, a.artist_id, t);
  const past = (await env.DB.prepare(
    `SELECT j.points, j.mark, j.track_id, c.body FROM judgments j LEFT JOIN comments c ON c.id = j.comment_id WHERE j.judge_id = ? ORDER BY j.created_at DESC LIMIT ?`,
  ).bind(judge.id, RULES.judgeRank.compare).all()).results;
  // The listen counts whatever is written; the credit is for words that help.
  const said = readCritique(comment, { marks: m, lyrics: track.lyrics || '', before: past.filter((r) => r.body && r.track_id !== a.track_id).map((r) => r.body) });
  const pays = said.kind === 'useful' ? RULES.creditPerJudgment : 0;
  const calib = { calib_count: judge.calib_count, calib_err_avg: judge.calib_err_avg };
  if (a.calibration) {
    calib.calib_err_avg = (judge.calib_err_avg * judge.calib_count + Math.abs(m.score - track.calib_score)) / (judge.calib_count + 1);
    calib.calib_count++;
  }
  const rank = rankOf([{ points: said.points, mark: 0 }, ...past].slice(0, RULES.judgeRank.over), calib);
  const ear = earOf(rank, judge.judgments + 1);
  const commentId = comment ? newId('c_') : null;
  // The song picked to be judged in return gets the listen instead of the credit.
  const swap = pays > 0 && judge.judge_for
    ? await env.DB.prepare(`SELECT id, title FROM tracks WHERE id = ? AND user_id = ? AND status = 'live'`).bind(judge.judge_for, judge.id).first()
    : null;

  const judgmentId = newId('j_'), baseId = newId('l_'), swapId = newId('l_'), bonusId = newId('l_');
  const completed = 'SELECT 1 FROM judgments WHERE id = ?';
  const stmts = [
    env.DB.prepare(`UPDATE assignments SET status = 'rated' WHERE id = ?2 AND judge_id = ?1 AND status = 'open'
      AND EXISTS (SELECT 1 FROM users e WHERE e.id = ?1 AND e.banned = 0 AND e.deleted = 0)
      AND EXISTS (SELECT 1 FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = assignments.track_id AND ${LISTENABLE})`)
      .bind(judge.id, id),
    env.DB.prepare(
      `INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, calibration, comment_id, week, created_at, bars, delivery, impression, words, points, ear, feedback_only)
       SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ? WHERE changes() > 0`,
    ).bind(judgmentId, id, judge.id, a.track_id, a.artist_id, m.score, weight, a.calibration, commentId, weekOf(t), t, m.bars, m.delivery, m.impression, said.kind, said.points, ear, feedback ? 1 : 0),
    env.DB.prepare(`UPDATE users SET judgments = judgments + 1, judge_rank = ? WHERE id = ? AND EXISTS (${completed})`)
      .bind(rank, judge.id, judgmentId),
    env.DB.prepare(`UPDATE judge_sessions SET last_at = ? WHERE id = ? AND EXISTS (${completed})`).bind(t, a.session_id, judgmentId),
    commentId && env.DB.prepare(
      `INSERT INTO comments (id, track_id, user_id, body, anonymous, created_at) SELECT ?, ?, ?, ?, 1, ? WHERE EXISTS (${completed})`,
    ).bind(commentId, a.track_id, judge.id, comment, t, judgmentId),
  ];
  if (!a.calibration) {
    stmts.push(
      env.DB.prepare(`UPDATE tracks SET judged_count = judged_count + 1, bonus_listens = MAX(0, bonus_listens - ?),
        rate_sw = rate_sw + ?, rate_w = rate_w + ? WHERE id = ? AND EXISTS (${completed})`)
        .bind(a.purpose === 'bonus' ? 1 : 0, m.score * weight, weight, a.track_id, judgmentId),
      notice(env, { to: a.artist_id, key: `judged:${a.track_id}`, kind: 'judged', track: a.track_id, body: comment,
        only: { sql: completed, args: [judgmentId] } }),
    );
  } else {
    stmts.push(env.DB.prepare(`UPDATE users SET calib_count = ?, calib_err_avg = ?, judge_weight = ?
      WHERE id = ? AND EXISTS (${completed})`)
      .bind(calib.calib_count, calib.calib_err_avg, calibratedWeight(calib.calib_err_avg), judge.id, judgmentId));
  }
  if (pays > 0) {
    // Check the existing base-credit limit inside the same transaction.
    stmts.push(env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
      SELECT ?1, ?2, earned, 'judged', ?3, ?4, ?5 FROM
        (SELECT MIN(?6, ?7 - COALESCE(SUM(delta), 0)) earned FROM credit_ledger
         WHERE user_id = ?2 AND day = ?3 AND reason = 'judged')
      WHERE earned > 0 AND EXISTS (SELECT 1 FROM judgments WHERE id = ?8)`)
      .bind(baseId, judge.id, day, t, id, pays, RULES.dailyCreditCap, judgmentId));
    if (swap) {
      stmts.push(
        env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
          SELECT ?, base.user_id, -base.delta, 'spent_listens', base.day, base.created_at, base.ref FROM credit_ledger base
          WHERE base.id = ? AND EXISTS (SELECT 1 FROM tracks t JOIN users u ON u.id = t.user_id
            WHERE t.id = ? AND u.id = base.user_id AND u.judge_for = t.id AND t.status = 'live')`).bind(swapId, baseId, swap.id),
        env.DB.prepare(`UPDATE tracks SET bonus_listens = bonus_listens - (SELECT delta FROM credit_ledger WHERE id = ?1)
          WHERE id = ?2 AND EXISTS (SELECT 1 FROM credit_ledger WHERE id = ?1)`).bind(swapId, swap.id),
      );
    }
    if (!feedback && !a.calibration) stmts.push(editorialBonus(env, 'judge', judgmentId, bonusId, t));
  }
  stmts.push(env.DB.prepare(`SELECT credits,
    COALESCE((SELECT delta FROM credit_ledger WHERE id = ?1), 0) earned,
    COALESCE((SELECT -delta FROM credit_ledger WHERE id = ?2), 0) listens,
    COALESCE((SELECT delta FROM credit_ledger WHERE id = ?3), 0) bonus
    FROM users WHERE id = ?4`).bind(baseId, swapId, bonusId, judge.id));
  const results = await runAll(env, stmts);
  if (!results[0].meta.changes) fail(409, 'assignment_closed');
  const { credits, earned, listens, bonus } = results.at(-1).results[0];
  // Locked in: now the judge may see whose it was.
  const shown = await trackView(env, a.track_id, judge.id);
  return json({
    revealed: { trackId: track.id, title: track.title, artist: shown.artist, track: shown },
    creditsEarned: earned + bonus,
    editorialBonus: bonus,
    creditsForSong: listens ? { trackId: swap.id, title: swap.title, listens } : null,
    credits,
    capReached: earned < pays,
    words: { kind: said.kind, parts: said.parts.filter((p) => SAYABLE.test(p)).map((p) => p.replace(/^(?:the|this|that) /, '')).slice(0, 3) },
    rank: ear,
  });
}

/** GET /v1/judge/stats */
export async function stats(request, env) {
  const judge = await requireUser(request, env);
  const t = now(env);
  const [today, waiting, mine] = (await env.DB.batch([
    env.DB.prepare(`SELECT COUNT(*) n, COALESCE(SUM(score), 0) s FROM judgments WHERE judge_id = ? AND created_at >= ?`).bind(judge.id, Date.parse(`${dayOf(t)}T00:00:00Z`)),
    env.DB.prepare(`SELECT COUNT(*) n FROM (SELECT 1 ${ELIGIBLE} AND t.is_calibration = 0 AND t.live_at >= ?3 LIMIT 100)`)
      .bind(judge.id, t - RULES.pairCooldownDays * DAY, t - RULES.hotWindowDays * DAY),
    env.DB.prepare(`SELECT COUNT(*) n FROM judgments j JOIN comments c ON c.id = j.comment_id AND c.status = 'live' WHERE j.artist_id = ? AND j.calibration = 0 AND c.helpful = 0`).bind(judge.id),
  ])).map((r) => r.results[0]);
  const song = judge.judge_for ? await trackView(env, judge.judge_for, judge.id) : null;
  return json({
    credits: judge.credits,
    judgments: judge.judgments,
    today: today.n,
    creditsToday: await creditsToday(env, judge.id, dayOf(t)),
    dailyCap: RULES.dailyCreditCap,
    respect: judge.props,
    rank: earOf(judge.judge_rank, judge.judgments),
    waiting: waiting.n,             // songs this judge could get now, up to 100
    unread: mine.n,                 // feedback on your songs you haven't answered
    judgeFor: song && song.status === 'live' ? song : null,
  });
}

/** PUT /v1/judge/for {trackId}: the song that is judged in return; null puts credits in your pocket again. */
export async function judgeFor(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  let id = null;
  if (b.trackId) {
    const track = await env.DB.prepare(`SELECT id FROM tracks WHERE id = ? AND user_id = ? AND status = 'live' AND kind = 'song' AND battle_only = 0`)
      .bind(String(b.trackId), user.id).first();
    id = track?.id ?? fail(404, 'no_track');
  }
  await env.DB.prepare(`UPDATE users SET judge_for = ? WHERE id = ?`).bind(id, user.id).run();
  return json({ judgeFor: id ? await trackView(env, id, user.id) : null });
}

/** GET /v1/judge/feedback?track=&before=: what judges said about your songs, newest first and never by whom. */
export async function feedback(request, env, url) {
  const user = await requireUser(request, env);
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const track = url.searchParams.get('track');
  const fresh = url.searchParams.get('fresh') === '1'; // only words you haven't answered
  const rows = (await env.DB.prepare(
    `SELECT j.track_id, j.score, j.bars, j.delivery, j.impression, j.created_at, j.ear, c.id cid, c.body, c.helpful FROM judgments j
       JOIN tracks t ON t.id = j.track_id AND t.status = 'live' LEFT JOIN comments c ON c.id = j.comment_id AND c.status = 'live'
      WHERE j.artist_id = ? AND j.calibration = 0 AND j.created_at < ? ${track ? 'AND j.track_id = ?' : ''} ${fresh ? 'AND c.id IS NOT NULL AND c.helpful = 0' : ''}
      ORDER BY j.created_at DESC LIMIT 30`,
  ).bind(user.id, before, ...(track ? [track] : [])).all()).results;
  const songs = new Map((await trackViews(env, [...new Set(rows.map((r) => r.track_id))], user.id)).map((x) => [x.id, x]));
  return json({
    feedback: rows.map((r) => ({
      track: songs.get(r.track_id),
      at: r.created_at,
      score: r.score,
      bars: r.bars,
      delivery: r.delivery,
      impression: r.impression,
      commentId: r.cid,
      body: r.body ?? '',
      mark: r.helpful ?? 0,
      rank: r.ear, // the judge's rank when they rated it; never who
    })),
    next: rows.length === 30 ? rows[29].created_at : null,
  });
}

/** POST /v1/comments/:id/mark {helpful}: the artist says whether a judge's words helped. Once. */
export async function markFeedback(request, env, cid) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const c = await env.DB.prepare(
    `SELECT c.*, t.user_id owner FROM comments c JOIN tracks t ON t.id = c.track_id WHERE c.id = ? AND c.status = 'live' AND c.anonymous = 1`,
  ).bind(cid).first();
  if (!c || c.owner !== user.id) fail(404, 'no_comment');
  const mark = b.helpful === false ? -1 : 1;
  const r = await env.DB.prepare(`UPDATE comments SET helpful = ? WHERE id = ? AND helpful = 0`).bind(mark, cid).run();
  if (r.meta.changes > 0) await weighMark(env, user.id, c.user_id, cid, mark);
  if (r.meta.changes > 0 && mark === 1) {
    const today = (await env.DB.prepare(`SELECT COUNT(*) n FROM credit_ledger WHERE user_id = ? AND day = ? AND reason = 'helpful'`)
      .bind(c.user_id, dayOf(now(env))).first()).n;
    await runAll(env, [
      env.DB.prepare(`UPDATE users SET props = props + 1 WHERE id = ?`).bind(c.user_id),
      ...(today < RULES.helpfulPerDay ? credit(env, c.user_id, RULES.creditPerHelpful, 'helpful') : []),
      // The judge saw whose song it was when they locked it in, so this gives nothing away.
      notice(env, { to: c.user_id, key: `helpful:${cid}`, kind: 'helpful', actor: user.id, track: c.track_id, body: c.body }),
    ]);
  }
  return json({ mark: r.meta.changes > 0 ? mark : c.helpful });
}

/**
 * Takes what [judgeId] said as a judge off a song they are going to be on, as
 * statements for a batch: their marks, their words, and the line about it in
 * the artist's activity, with the score counted anew from who is left. What
 * they earned stays: the credit, their rank, and the week's tasks. For that the
 * rating is kept with no song and no artist to it, so nothing on the artist's
 * side can find it. The artist is told nothing. The assignment stays as well,
 * so the song is never served to them again, should they leave it.
 */
export function unjudge(env, trackId, judgeId) {
  const theirs = `track_id = ?1 AND judge_id = ?2`, left = `FROM judgments j WHERE j.track_id = ?1 AND j.calibration = 0`;
  return [
    env.DB.prepare(`UPDATE assignments SET status = 'expired' WHERE ${theirs} AND status = 'open'`).bind(trackId, judgeId),
    env.DB.prepare(`UPDATE tracks SET pinned_comment = NULL WHERE id = ?1 AND pinned_comment IN (SELECT comment_id FROM judgments WHERE ${theirs})`).bind(trackId, judgeId),
    env.DB.prepare(`UPDATE comments SET status = 'removed', body = '' WHERE id IN (SELECT comment_id FROM judgments WHERE ${theirs})`).bind(trackId, judgeId),
    env.DB.prepare(`UPDATE judgments SET track_id = '', artist_id = '' WHERE ${theirs}`).bind(trackId, judgeId),
    env.DB.prepare(
      `UPDATE tracks SET judged_count = (SELECT COUNT(*) ${left}), feedback_n = (SELECT COUNT(*) ${left} AND j.feedback_only = 1), rate_sw = (SELECT COALESCE(SUM(j.score * j.weight), 0) ${left}), rate_w = (SELECT COALESCE(SUM(j.weight), 0) ${left}) WHERE id = ?1`,
    ).bind(trackId),
    // Judges somebody paid for: one is missing again, so another is found, or that credit goes back.
    env.DB.prepare(`UPDATE hearings SET got = MIN(got, (SELECT COUNT(*) FROM judgments j JOIN assignments a ON a.id = j.assignment_id WHERE j.track_id = ?1 AND a.hearing_id = hearings.id)) WHERE track_id = ?1 AND status = 'open'`).bind(trackId),
    // "Somebody judged your song" holds the newest words. Its time stays, so it doesn't light up again.
    env.DB.prepare(`UPDATE notices SET body = COALESCE((SELECT substr(c.body, 1, 200) ${left.replace(' WHERE', " LEFT JOIN comments c ON c.id = j.comment_id AND c.status = 'live' WHERE")} ORDER BY j.created_at DESC LIMIT 1), '') WHERE key = ?2`).bind(trackId, `judged:${trackId}`),
    env.DB.prepare(`DELETE FROM notices WHERE key = ?2 AND NOT EXISTS (SELECT 1 ${left})`).bind(trackId, `judged:${trackId}`),
  ];
}

/** The artist's word goes into the judge's rank, as far as it counts. */
async function weighMark(env, artistId, judgeId, cid, mark) {
  const tough = await env.DB.prepare(
    `SELECT COUNT(*) n, COALESCE(SUM(c.helpful = -1), 0) no FROM judgments j JOIN comments c ON c.id = j.comment_id
      WHERE j.artist_id = ? AND j.calibration = 0 AND j.words = 'useful' AND j.score <= ? AND c.helpful != 0`,
  ).bind(artistId, RULES.judgeRank.tough).first();
  await env.DB.prepare(`UPDATE judgments SET mark = ? WHERE comment_id = ?`).bind(mark * fairness(tough.no, tough.n), cid).run();
  const [rows, judge] = (await env.DB.batch([
    env.DB.prepare(`SELECT points, mark FROM judgments WHERE judge_id = ? ORDER BY created_at DESC LIMIT ?`).bind(judgeId, RULES.judgeRank.over),
    env.DB.prepare(`SELECT calib_count, calib_err_avg FROM users WHERE id = ?`).bind(judgeId),
  ])).map((x) => x.results);
  if (judge[0]) await env.DB.prepare(`UPDATE users SET judge_rank = ? WHERE id = ?`).bind(rankOf(rows, judge[0]), judgeId).run();
}

/** POST /v1/tracks/:id/listens {count}: spend credits on extra judged listens. */
export async function buyListens(request, env, trackId) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const count = int(b.count, { min: 1, max: 50, name: 'count' });
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(trackId).first();
  if (!track || track.user_id !== user.id || track.status !== 'live' || track.kind !== 'song') fail(404, 'no_track');
  await spend(env, user, count, 'spent_listens');
  await bump(env, 'tracks', 'bonus_listens', trackId, count).run();
  return json({ credits: user.credits - count, bonusListens: track.bonus_listens + count });
}

/** Takes credits, or refuses. The condition is what stops two taps spending the same ones. */
export async function spend(env, user, amount, reason) {
  const r = await env.DB.prepare(`UPDATE users SET credits = credits - ? WHERE id = ? AND credits >= ?`).bind(amount, user.id, amount).run();
  if (r.meta.changes === 0) fail(402, 'not_enough_credits', 'Not enough credits yet. Judge songs to earn more');
  await credit(env, user.id, -amount, reason)[0].run();
}

/**
 * POST /v1/admin/calibration {trackId, score, on?}: sets a song aside with a
 * known rating, to see how close judges come. With on: false it goes back to
 * where it was. It is written down, and the artist hears of it both ways,
 * since nobody else sees the song in the meantime.
 */
export async function setCalibration(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  if (b.on !== undefined && typeof b.on !== 'boolean') fail(400, 'bad_field', 'on must be true or false');
  const on = b.on !== false, score = on ? int(b.score, { min: 1, max: 10, name: 'score' }) : null, id = String(b.trackId || '');
  const track = await env.DB.prepare(`SELECT t.title, t.is_calibration, u.id, u.role, u.owner FROM tracks t JOIN users u ON u.id = t.user_id
    WHERE t.id = ? AND t.kind = 'song' AND (t.status = 'live' OR t.is_calibration = 1)`).bind(id).first();
  if (!track || (!on && !track.is_calibration)) fail(404, 'no_track');
  if (track.id !== admin.id) requireAbove(admin, track);
  const auditId = newId('m_'), title = String(track.title ?? '').replaceAll('|', '/').slice(0, 50);
  const [did] = await runAll(env, [
    on ? env.DB.prepare(`UPDATE tracks SET is_calibration = 1, calib_score = ?1 WHERE id = ?2 AND status = 'live' AND (is_calibration = 0 OR calib_score IS NOT ?1)`).bind(score, id)
      : env.DB.prepare(`UPDATE tracks SET is_calibration = 0, calib_score = NULL WHERE id = ? AND is_calibration = 1`).bind(id),
    logged(env, admin, on ? 'test_song' : 'untest_song', 'track', id, { about: track.id, note: on ? `rated ${score}` : '', auditId, onlyChanged: true }),
    // A judge who has it open right now would be held against a rating that is gone.
    !on && env.DB.prepare(`UPDATE assignments SET status = 'expired' WHERE track_id = ? AND calibration = 1 AND status = 'open'`).bind(id),
    on !== !!track.is_calibration && notice(env, { to: track.id, key: `team:track:${id}`, kind: 'team', track: id, body: [on ? 'test_song' : 'untest_song', 'track', '', '', title, ''].join('|'),
      only: { sql: 'SELECT 1 FROM mod_actions WHERE id = ?', args: [auditId] } }),
    ...['discover', 'hot', 'radio'].map((k) => forget(env, k)),
  ]);
  if (!did.meta.changes && !on) fail(404, 'no_track');
  return json({ ok: true, on });
}
