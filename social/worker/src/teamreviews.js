// A review by a person of the team. The artist pays with credits to be heard
// and written to, and for nothing else: it is no rating, no chart and no
// award knows of it, and being featured can't be bought.
//
// Nobody picks who. A request goes into one line that only the team sees, the
// oldest first, and the credits go back by themselves when it isn't done in
// time. Whoever takes it has to hear the song to its end before there is a
// page to write on.

import { fail, json, privateJson, body, int, str, now, newId, dayOf, HOUR } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { person, personCols, imagePath } from './views.js';
import { notice, runAll } from './notices.js';
import { prize } from './rewards.js';
import { logged } from './team.js';
import { editorialBonus } from './editorialRewards.js';
import { requireReviewer } from './editorial.js';
import { reviewerSql } from './editorialAccess.js';
import { alike, readCritique, wordsOf } from './critique.js';
import { KINDS, form, kindFor, partOf } from './reviewform.js';
import { RULES } from './rules.js';

const T = RULES.teamReview;
/** Nobody reviews their own song, one they are on, or one by somebody they have blocked or who blocked them. */
const FITS = (u, artist, track) => `${u} != ${artist} AND ${u} NOT IN (SELECT user_id FROM track_feats WHERE track_id = ${track} UNION ALL SELECT user_id FROM feat_asks WHERE track_id = ${track} AND status = 'asked')
  AND ${u} NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ${artist}) AND ${u} NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ${artist})`;
const team = async (env, artist, track) => (await env.DB.prepare(
  `SELECT u.id FROM users u WHERE ${reviewerSql('u')} AND ${FITS('u.id', '?1', '?2')} LIMIT 50`,
).bind(artist, track).all()).results.map((u) => u.id);
const REVIEWER = `EXISTS (SELECT 1 FROM users u WHERE u.id = r.by_id AND ${reviewerSql('u')})`;
const needMs = (track) => Math.floor(track.duration_ms * T.hear);

async function mine(request, env, trackId) {
  const user = await requireUser(request, env);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(trackId).first();
  if (!track || track.user_id !== user.id || track.status !== 'live' || track.kind !== 'song' || track.battle_only) fail(404, 'no_track');
  return { user, track };
}

/** A finished review, as the artist and the team read it. */
function read(r) {
  const s = JSON.parse(r.said || '{}');
  return {
    id: r.id, at: r.done_at, by: person(r, 'b'), kind: r.kind, helped: r.helped, shortlisted: r.shortlist === 1,
    parts: (KINDS[r.kind]?.parts ?? []).map((p) => ({ id: p, name: partOf(p).name, step: s.marks[p], of: partOf(p).steps.length, means: partOf(p).steps[s.marks[p] - 1], words: s.words[p] })),
    moments: s.moments ?? [], best: s.best, fix: s.fix,
  };
}
const line = (env) => env.DB.prepare(`SELECT COUNT(*) n FROM team_reviews WHERE status IN ('waiting', 'taken')`).first().then((r) => r.n);

/** GET /v1/tracks/:id/review */
export async function reviews(request, env, trackId) {
  const { user, track } = await mine(request, env, trackId);
  const rows = (await env.DB.prepare(`SELECT r.*, ${personCols('u', 'b')} FROM team_reviews r LEFT JOIN users u ON u.id = r.by_id WHERE r.track_id = ? ORDER BY r.created_at DESC LIMIT 20`).bind(trackId).all()).results;
  const open = rows.find((r) => ['waiting', 'taken'].includes(r.status)), last = rows[0];
  const full = !open && (await line(env)) >= T.openMost, nobody = !open && !(await team(env, user.id, trackId)).length;
  return json({
    price: T.credits, hours: T.hours, credits: user.credits, canAsk: !open && !full && !nobody, why: full ? 'full' : nobody ? 'nobody' : null,
    kind: kindFor(track.genre), looksAt: Object.entries(KINDS).map(([id, k]) => ({ id, name: k.name, parts: k.parts.map((p) => partOf(p).name) })),
    running: open ? { id: open.id, status: open.status, dueAt: open.due_at } : null,
    missed: last?.status === 'late' ? { credits: last.cost } : null,
    done: rows.filter((r) => r.status === 'done').map(read),
  });
}

/** POST /v1/tracks/:id/review: pays for it and puts it in the line. */
export async function ask(request, env, trackId) {
  const { user } = await mine(request, env, trackId);
  const people = await team(env, user.id, trackId);
  if (!people.length) fail(409, 'nobody', 'Nobody on the team can review this song right now');
  const t = now(env), id = newId('tr_');
  const [made] = await env.DB.batch([
    env.DB.prepare(
      `INSERT OR IGNORE INTO team_reviews (id, track_id, user_id, cost, created_at, due_at)
         SELECT ?1, ?2, id, ?3, ?4, ?5 FROM users WHERE id = ?6 AND credits >= ?3 AND (SELECT COUNT(*) FROM team_reviews WHERE status IN ('waiting', 'taken')) < ?7`,
    ).bind(id, trackId, T.credits, t, t + T.hours * HOUR, user.id, T.openMost),
    env.DB.prepare(`UPDATE users SET credits = credits - ?1 WHERE id = ?2 AND EXISTS (SELECT 1 FROM team_reviews WHERE id = ?3)`).bind(T.credits, user.id, id),
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) SELECT ?1, ?2, ?3, 'spent_review', ?4, ?5 WHERE EXISTS (SELECT 1 FROM team_reviews WHERE id = ?6)`)
      .bind(newId('l_'), user.id, -T.credits, dayOf(t), t, id),
  ]);
  if (!made.meta.changes) {
    if (await env.DB.prepare(`SELECT 1 FROM team_reviews WHERE track_id = ? AND status IN ('waiting', 'taken')`).bind(trackId).first()) fail(409, 'review_on', 'The team has this song already');
    if ((await line(env)) >= T.openMost) fail(409, 'line_full', 'The team has as many songs as it can hear in time. Try again tomorrow');
    fail(402, 'not_enough_credits', `That takes ${T.credits} credits`);
  }
  await runAll(env, people.map((to) => notice(env, { to, key: 'teamreviews', kind: 'teamreview_new' })));
  return json({ credits: user.credits - T.credits, running: { id, status: 'waiting', dueAt: t + T.hours * HOUR } }, 201);
}

const back = (env, r, why) => prize(env, r.user_id, r.cost, 'review_back', `${r.id}:${why}`);

/** DELETE /v1/tracks/:id/review: thought again, as long as nobody is on it. */
export async function callOff(request, env, trackId) {
  const user = await requireUser(request, env);
  const r = await env.DB.prepare(`SELECT * FROM team_reviews WHERE track_id = ? AND user_id = ? AND status IN ('waiting', 'taken')`).bind(trackId, user.id).first();
  if (!r) fail(404, 'no_review');
  const did = await env.DB.prepare(`UPDATE team_reviews SET status = 'called_off' WHERE id = ? AND status = 'waiting'`).bind(r.id).run();
  if (!did.meta.changes) fail(409, 'taken', 'Someone is listening to it already');
  await runAll(env, [back(env, r, 'off')]);
  return json({ ok: true, credits: user.credits + r.cost });
}

/** PUT /v1/team/reviews/:id/helped {yes} */
export async function helped(request, env, id) {
  const user = await requireUser(request, env);
  const yes = (await body(request)).yes === true;
  const r = await env.DB.prepare(`SELECT * FROM team_reviews WHERE id = ? AND user_id = ? AND status = 'done'`).bind(id, user.id).first();
  if (!r) fail(404, 'no_review');
  await runAll(env, [
    env.DB.prepare(`UPDATE team_reviews SET helped = ? WHERE id = ?`).bind(yes ? 1 : -1, id),
    yes && r.helped !== 1 && notice(env, { to: r.by_id, key: `teamreview_helped:${id}`, kind: 'teamreview_helped', actor: user.id, track: r.track_id }),
  ]);
  return json({ ok: true });
}

// The team's side ----------------------------------------------------------

const ROW = `r.id, r.status, r.track_id, r.created_at, r.due_at, r.by_id, r.taken_at, r.heard_ms, r.ping_at, r.user_id, r.cost, t.title, t.duration_ms, t.genre, t.cover, t.peaks, t.lyrics, t.going_for, t.live_at, t.status live, ${personCols('u', 'a')}`;
const FROM = `FROM team_reviews r JOIN tracks t ON t.id = r.track_id JOIN users u ON u.id = r.user_id`;
const item = (r) => ({ id: r.id, trackId: r.track_id, title: r.title, cover: imagePath(r.cover), artist: person(r, 'a'), audio: `/v1/media/${r.track_id}/audio`, peaks: r.peaks || null, durationMs: r.duration_ms, askedAt: r.created_at, dueAt: r.due_at, status: r.status });

/** GET /v1/team/reviews: what waits, the oldest first, and what I have. */
export async function queue(request, env) {
  const user = await requireUser(request, env);
  await requireReviewer(env, user);
  await settleReviews(env);
  const rows = (await env.DB.prepare(`SELECT ${ROW} ${FROM} WHERE (r.status = 'waiting' AND ${FITS('?1', 'r.user_id', 'r.track_id')}) OR (r.status = 'taken' AND r.by_id = ?1) ORDER BY r.created_at`).bind(user.id).all()).results;
  const list = (await env.DB.prepare(
    `SELECT r.*, t.title, t.cover, t.peaks, t.duration_ms, ${personCols('u', 'a')}, ${personCols('b', 'b')} ${FROM} JOIN users b ON b.id = r.by_id WHERE r.status = 'done' AND r.shortlist = 1 AND t.status = 'live' AND t.featured_at IS NULL ORDER BY r.done_at DESC LIMIT 60`,
  ).all()).results;
  return privateJson({
    mine: rows.filter((r) => r.status === 'taken').map(item), waiting: rows.filter((r) => r.status === 'waiting').map(item),
    shortlist: list.map((r) => ({ ...item(r), review: read(r) })), holdHours: T.holdHours,
  });
}

/** How many a member of the team could take, for the number on the team's page. */
export const waitingReviews = async (env, user) => (await env.DB.prepare(`SELECT COUNT(*) n FROM team_reviews r WHERE EXISTS (SELECT 1 FROM users u WHERE u.id = ?1 AND ${reviewerSql('u')})
  AND ((r.status = 'waiting' AND ${FITS('?1', 'r.user_id', 'r.track_id')}) OR (r.status = 'taken' AND r.by_id = ?1))`).bind(user.id).first()).n;

async function held(request, env, id) {
  const user = await requireUser(request, env);
  await requireReviewer(env, user);
  const r = await env.DB.prepare(`SELECT ${ROW} ${FROM} WHERE r.id = ?`).bind(id).first();
  if (!r || r.by_id !== user.id || r.status !== 'taken') fail(404, 'no_review', 'This one isn’t yours any more. Take it again from the list');
  if (r.live !== 'live') fail(409, 'gone', 'The song was taken down. The artist gets the credits back');
  return { user, r };
}
const page = (r) => {
  const heard = r.heard_ms >= needMs(r);
  return { review: { ...item(r), heardMs: r.heard_ms, needMs: needMs(r), lyrics: r.lyrics, goingFor: r.going_for, kind: kindFor(r.genre) }, form: heard ? form() : null };
};

/** POST /v1/team/reviews/:id/take. One at a time, and it stays with whoever has it for a day. */
export async function take(request, env, id) {
  const user = await requireUser(request, env);
  await requireReviewer(env, user);
  const t = now(env);
  const mine = await env.DB.prepare(`SELECT id FROM team_reviews WHERE by_id = ? AND status = 'taken'`).bind(user.id).first();
  if (mine && mine.id !== id) fail(409, 'one_at_a_time', 'Finish the one you have first, or give it back');
  if (!mine) {
    const did = await env.DB.prepare(
      `UPDATE team_reviews AS r SET status = 'taken', by_id = ?1, taken_at = ?2, ping_at = ?2, heard_ms = 0 WHERE id = ?3 AND status = 'waiting' AND due_at > ?2 AND ${FITS('?1', 'r.user_id', 'r.track_id')}
         AND EXISTS (SELECT 1 FROM users u WHERE u.id = ?1 AND ${reviewerSql('u')})`,
    ).bind(user.id, t, id).run();
    if (!did.meta.changes) fail(409, 'taken', 'Someone else has this one, or its time is up');
  }
  return privateJson(page((await held(request, env, id)).r));
}

/** GET /v1/team/reviews/:id */
export async function open(request, env, id) { return privateJson(page((await held(request, env, id)).r)); }

/** POST /v1/team/reviews/:id/ping {positionMs}. The time heard grows with the clock and not with the slider. */
export async function ping(request, env, id) {
  const { r } = await held(request, env, id);
  const at = int((await body(request)).positionMs, { min: 0, max: r.duration_ms + 5000, name: 'position' }), t = now(env);
  const more = Math.min(t - r.ping_at, 30_000) * 1.1 + 300;
  const heard = Math.floor(Math.max(r.heard_ms, Math.min(at, r.heard_ms + more, r.duration_ms)));
  const did = await env.DB.prepare(`UPDATE team_reviews AS r SET heard_ms = ?, ping_at = ?
    WHERE id = ? AND status = 'taken' AND by_id = ? AND taken_at = ? AND ${REVIEWER}`)
    .bind(heard, t, id, r.by_id, r.taken_at).run();
  if (!did.meta.changes) fail(409, 'gone');
  return privateJson(page({ ...r, heard_ms: heard }));
}

/** DELETE /v1/team/reviews/:id: back into the line, for somebody else. */
export async function giveBack(request, env, id) {
  const { r } = await held(request, env, id);
  const did = await env.DB.prepare(`UPDATE team_reviews AS r SET status = 'waiting', by_id = NULL,
    taken_at = NULL, heard_ms = 0 WHERE id = ? AND status = 'taken' AND by_id = ? AND taken_at = ? AND ${REVIEWER}`)
    .bind(id, r.by_id, r.taken_at).run();
  if (!did.meta.changes) fail(409, 'gone');
  return json({ ok: true });
}

const clock = (ms) => `${Math.floor(ms / 60000)}:${String(Math.floor(ms / 1000) % 60).padStart(2, '0')}`;

/** POST /v1/team/reviews/:id {kind, marks, words, moments: [{at, text}], best, fix, feature} */
export async function deliver(request, env, id) {
  const { user, r } = await held(request, env, id);
  if (r.heard_ms < needMs(r)) fail(409, 'not_heard', 'Hear the song to its end first');
  const b = await body(request);
  const kind = Object.hasOwn(KINDS, b.kind) ? b.kind : fail(400, 'bad_field');
  const parts = KINDS[kind].parts, marks = {}, words = {}, all = [];
  const take = (name, text, least) => {
    const s = str(text, { min: 1, max: T.wordsMax, name });
    if (wordsOf(s).length < least) fail(400, 'too_short', `${name}: say a bit more, about this song`);
    const k = readCritique(s).kind;
    if (k === 'hate' || k === 'insult') fail(400, 'unkind', `${name}: be as hard as you like about the song, not about the person`);
    all.push([name, s]);
    return s;
  };
  for (const p of parts) {
    marks[p] = int(b.marks?.[p], { min: 1, max: partOf(p).steps.length, name: partOf(p).name });
    words[p] = take(partOf(p).name, b.words?.[p], T.wordsLeast);
  }
  const best = take('The best thing', b.best, T.endLeast), fix = take('The one thing to fix first', b.fix, T.endLeast);
  const moments = (Array.isArray(b.moments) ? b.moments : []).slice(0, T.momentsMax).map((m) => ({ at: int(m?.at, { min: 0, max: r.duration_ms, name: 'moment' }), text: str(m?.text, { min: 3, max: 200, name: 'moment' }) })).sort((x, y) => x.at - y.at);
  if (!moments.length) fail(400, 'no_moment', 'Mark at least one moment in the song');
  // Words written for another song aren't a review of this one.
  const before = (await env.DB.prepare(`SELECT said FROM team_reviews WHERE by_id = ? AND status = 'done' AND track_id != ? ORDER BY done_at DESC LIMIT 60`).bind(user.id, r.track_id).all()).results
    .flatMap((x) => { const s = JSON.parse(x.said || '{}'); return [...Object.values(s.words ?? {}), s.best, s.fix].filter(Boolean); });
  all.forEach(([name, s], i) => {
    if (before.some((x) => alike(s, x) >= T.alike)) fail(409, 'used_before', `${name}: you wrote nearly the same about another song. Say it about this one`);
    if (all.slice(0, i).some(([, x]) => alike(s, x) >= T.alike)) fail(409, 'said_twice', `${name}: you said that further up already`);
  });
  const t = now(env), feature = b.feature === true;
  const auditId = newId('m_'), ledgerId = newId('l_');
  const [did, , , , reward] = await env.DB.batch([
    env.DB.prepare(`UPDATE team_reviews AS r SET status = 'done', done_at = ?1, kind = ?2, said = ?3, shortlist = ?4
      WHERE id = ?5 AND status = 'taken' AND by_id = ?6 AND taken_at = ?7 AND ${REVIEWER}
        AND due_at + ?8 > ?1 AND ${FITS('r.by_id', 'r.user_id', 'r.track_id')}
        AND EXISTS (SELECT 1 FROM tracks t JOIN users a ON a.id = t.user_id
          WHERE t.id = r.track_id AND t.status = 'live' AND a.banned = 0 AND a.deleted = 0)`)
      .bind(t, kind, JSON.stringify({ marks, words, moments, best, fix }), feature ? 1 : 0, id, user.id, r.taken_at, T.finishHours * HOUR),
    logged(env, user, 'review', 'track', r.track_id, { about: r.user_id, auditId, onlyChanged: true }),
    editorialBonus(env, 'review', id, ledgerId, t, auditId),
    notice(env, { to: r.user_id, key: `teamreview:${id}`, kind: 'teamreview', actor: user.id, track: r.track_id,
      body: feature ? 'shortlist' : `${clock(moments[0].at)} ${moments[0].text}`,
      only: { sql: 'SELECT 1 FROM mod_actions WHERE id = ?', args: [auditId] } }),
    env.DB.prepare('SELECT delta FROM credit_ledger WHERE id = ?').bind(ledgerId),
  ]);
  if (!did.meta.changes) fail(409, 'gone', 'This review is no longer available');
  return json({ ok: true, editorialBonus: reward.results[0]?.delta ?? 0 }, 201);
}

/** DELETE /v1/team/shortlist/:id: looked at, and not this time. The review stays as it is. */
export async function pass(request, env, id) {
  const user = await requireUser(request, env);
  requireAdmin(user);
  const track = (await env.DB.prepare(`SELECT track_id FROM team_reviews WHERE id = ?`).bind(id).first())?.track_id ?? '';
  const [did] = await env.DB.batch([
    env.DB.prepare(`UPDATE team_reviews SET shortlist = -1 WHERE id = ? AND shortlist = 1`).bind(id),
    logged(env, user, 'unshortlist', 'track', track, { onlyChanged: true }),
  ]);
  if (!did.meta.changes) fail(404, 'no_review');
  return json({ ok: true });
}

/** What wasn't done in time goes back to the artist, and what somebody took and left goes back into the line. */
export async function settleReviews(env) {
  const t = now(env);
  await env.DB.prepare(`UPDATE team_reviews SET status = 'waiting', by_id = NULL, taken_at = NULL, heard_ms = 0 WHERE status = 'taken' AND ping_at < ? AND due_at > ?`).bind(t - T.holdHours * HOUR, t).run();
  const due = (await env.DB.prepare(
    `SELECT r.*, t.status live FROM team_reviews r JOIN tracks t ON t.id = r.track_id
      WHERE r.status IN ('waiting', 'taken') AND (t.status = 'removed' OR (r.status = 'waiting' AND r.due_at <= ?1) OR (r.status = 'taken' AND r.due_at + ?2 <= ?1)) LIMIT 20`,
  ).bind(t, T.finishHours * HOUR).all()).results;
  for (const r of due) {
    const status = r.live === 'removed' ? 'gone' : 'late';
    // Somebody may be sending it at this very moment: then it is done.
    const did = await env.DB.prepare(`UPDATE team_reviews SET status = ? WHERE id = ? AND status = ?`).bind(status, r.id, r.status).run();
    if (!did.meta.changes) continue;
    await runAll(env, [back(env, r, status), notice(env, { to: r.user_id, key: `teamreview:${r.id}`, kind: 'teamreview_late', track: r.track_id, body: `${r.cost}|${status}` })]);
  }
}
