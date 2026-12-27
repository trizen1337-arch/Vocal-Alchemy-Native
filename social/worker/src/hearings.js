// A judge session: so many judges for a song within three days, or credits
// back for every one that is missing. It buys ears, not marks: whoever judges
// isn't told, and judges the way they judge everything.

import { fail, json, body, int, now, newId, dayOf, HOUR, DAY } from './util.js';
import { requireUser } from './auth.js';
import { notice, runAll } from './notices.js';
import { prize } from './rewards.js';
import { RULES } from './rules.js';

const S = RULES.hearing;

/** How many people who judge these days could be given this song. A promise is only sold as far as it can be kept. */
async function couldHear(env, track) {
  const t = now(env);
  return (await env.DB.prepare(
    `SELECT COUNT(*) n FROM users u WHERE u.banned = 0 AND u.deleted = 0 AND u.id != ?1
        AND EXISTS (SELECT 1 FROM judgments j WHERE j.judge_id = u.id AND j.created_at > ?3)
        AND u.id NOT IN (SELECT judge_id FROM assignments WHERE track_id = ?2) AND u.id NOT IN (SELECT judge_id FROM assignments WHERE artist_id = ?1 AND created_at >= ?4)
        AND u.id NOT IN (SELECT user_id FROM track_feats WHERE track_id = ?2 UNION ALL SELECT user_id FROM feat_asks WHERE track_id = ?2 AND status = 'asked')
        AND u.id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?1) AND u.id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?1)`,
  ).bind(track.user_id, track.id, t - S.activeDays * DAY, t - RULES.pairCooldownDays * DAY).first()).n;
}

async function mine(request, env, trackId) {
  const user = await requireUser(request, env);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(trackId).first();
  if (!track || track.user_id !== user.id || track.status !== 'live' || track.kind !== 'song' || track.battle_only) fail(404, 'no_track');
  return { user, track };
}

const shown = (h) => h && { judges: h.wants, heard: h.got, endsAt: h.due_at, status: h.status, back: h.status === 'short' ? (h.wants - h.got) * h.each : 0 };

/** GET /v1/tracks/:id/session */
export async function hearing(request, env, trackId) {
  const { user, track } = await mine(request, env, trackId);
  const last = await env.DB.prepare(`SELECT * FROM hearings WHERE track_id = ? ORDER BY created_at DESC LIMIT 1`).bind(trackId).first();
  const could = await couldHear(env, track);
  return json({
    feedbackOnly: true, credits: user.credits, hours: S.hours, judgesAround: could, running: last?.status === 'open' ? shown(last) : null, last: last && last.status !== 'open' ? shown(last) : null,
    sizes: S.sizes.map((s) => ({ judges: s.judges, credits: s.judges * s.each, open: s.judges <= could })),
  });
}

/** POST /v1/tracks/:id/session {judges} */
export async function askHearing(request, env, trackId) {
  const { user, track } = await mine(request, env, trackId);
  const n = int((await body(request)).judges, { min: 1, max: 1000, name: 'judges' });
  const size = S.sizes.find((s) => s.judges === n) || fail(400, 'bad_field');
  if (n > (await couldHear(env, track))) fail(409, 'few_judges', 'There aren’t enough judges around for that right now');
  const t = now(env);
  const id = newId('hg_');
  const cost = n * size.each;
  const [made] = await env.DB.batch([
    env.DB.prepare(
      `INSERT OR IGNORE INTO hearings (id, user_id, track_id, wants, each, created_at, due_at) SELECT ?1, id, ?2, ?3, ?4, ?5, ?6 FROM users WHERE id = ?7 AND credits >= ?8`,
    ).bind(id, trackId, n, size.each, t, t + S.hours * HOUR, user.id, cost),
    env.DB.prepare(`UPDATE users SET credits = credits - ?1 WHERE id = ?2 AND EXISTS (SELECT 1 FROM hearings WHERE id = ?3)`).bind(cost, user.id, id),
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) SELECT ?1, ?2, ?3, 'spent_session', ?4, ?5 WHERE EXISTS (SELECT 1 FROM hearings WHERE id = ?6)`)
      .bind(newId('l_'), user.id, -cost, dayOf(t), t, id),
  ]);
  if (!made.meta.changes) {
    if (await env.DB.prepare(`SELECT 1 FROM hearings WHERE track_id = ? AND status = 'open'`).bind(trackId).first()) fail(409, 'session_on', 'This song has a judge session already');
    fail(402, 'not_enough_credits', `That takes ${cost} credits`);
  }
  return json({ credits: user.credits - cost, running: shown({ wants: n, got: 0, due_at: t + S.hours * HOUR, status: 'open' }) }, 201);
}

/** Ends the sessions that are full or whose time is up, or whose song is gone, and gives back what wasn't used. */
export async function settleHearings(env) {
  const t = now(env);
  const due = (await env.DB.prepare(
    `SELECT h.*, tr.title, tr.status live FROM hearings h JOIN tracks tr ON tr.id = h.track_id WHERE h.status = 'open' AND (h.got >= h.wants OR h.due_at <= ? OR tr.status != 'live') LIMIT 20`,
  ).bind(t).all()).results;
  for (const h of due) {
    const back = (h.wants - h.got) * h.each;
    // Someone may be rating it at this very moment: then the next round sees to it.
    const r = await env.DB.prepare(`UPDATE hearings SET status = ?, settled_at = ? WHERE id = ? AND status = 'open' AND got = ?`).bind(back ? 'short' : 'full', t, h.id, h.got).run();
    if (!r.meta.changes) continue;
    await runAll(env, [
      back > 0 && prize(env, h.user_id, back, 'session_back', h.id),
      notice(env, { to: h.user_id, key: `session:${h.id}`, kind: 'session', track: h.track_id, body: `${h.got}|${h.wants}|${back}` }),
    ]);
  }
}
