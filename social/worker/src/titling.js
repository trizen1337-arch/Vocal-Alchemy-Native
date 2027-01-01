// Who has which title, and who wears what. What there is stands in titles.js.
//
// Most are earned: a quiet pass once a day counts what somebody has done, all
// of it, also from before there were titles. Opening My Titles counts at once,
// but for the ones that come from judging: judges stay unknown to artists, and
// a title that came the minute a song was judged would be a hint. For the
// same reason nobody is told how far along those are. The rest, the awards of a week
// or a year, an admin gives by hand.

import { requireUser, requireAdmin } from './auth.js';
import { grownSql } from './age.js';
import { kindsOf } from './kinds.js';
import { kindFor } from './reviewform.js';
import { notice, runAll } from './notices.js';
import { RULES } from './rules.js';
import { logged } from './team.js';
import { TITLES, looks } from './titles.js';
import { ranking } from './top.js';
import { body, fail, now, privateJson, weekOf, weekStart, DAY } from './util.js';

export const titlesOn = (env) => env.TITLES === '1';

const BY = new Map(TITLES.map((t) => [t.id, t]));
/** Given by an admin, and never by counting. Founder is there for whoever was away when it was handed out. */
const YEARLY = ['year', 'nominee'], GIVEN = (t) => YEARLY.includes(t.kind) || t.kind === 'ambassador' || t.kind === 'founder' || (t.kind === 'week' && t.id !== 'encore');
/** What the server can't tell: when it is night where somebody lives. It is given to nobody and spoken of to nobody. */
const CANT = ['night_shift'];
/** From judging, or from reviews of others. */
const QUIET = ['pen_game', 'goosebumps', 'no_skips', 'all_ears', 'trained_ears', 'feedback_royalty'];
const SUNG = ['r&b', 'gospel', 'soul', 'pop', 'rock', 'country', 'folk', 'bluegrass', 'blues', 'jazz', 'opera', 'funk', 'punk', 'metal', 'emo', 'indie', 'alternative', 'reggae', 'dancehall', 'afrobeats', 'latin', 'melodic'];
const sung = (row) => { const { sound } = kindsOf(row); return sound.length ? sound.some((s) => SUNG.includes(s)) : kindFor(row.genre) === 'sung'; };

/** "song_year:2026" as it is worn, and back. What comes every week is worn without the week. */
const keyOf = (id, ref) => (YEARLY.includes(BY.get(id)?.kind) ? `${id}:${ref}` : id);
const split = (key) => { const [id, year] = key.split(':'); return { id, year: year ? Number(year) : null }; };

/** How far somebody is with everything that is counted: {id: [has, needs]}. */
export async function measure(env, user) {
  const R = RULES.titles, id = user.id, t = now(env);
  const q = (sql, ...p) => env.DB.prepare(sql).bind(...p);
  const [heard, judged, beats, fights, verses, hosted, made, useful, helped, dug, plugged, weeks, called] = (await env.DB.batch([
    q(`SELECT COUNT(DISTINCT p.user_id) n FROM tracks t JOIN plays p ON p.track_id = t.id AND p.finished = 1 AND p.user_id != t.user_id
        WHERE t.user_id = ? AND t.status = 'live' AND t.kind = 'song' GROUP BY t.id`, id),
    q(`SELECT t.genre, t.sound_tags, t.writing_tags, t.judged_count, t.rate_sw, t.rate_w, AVG(j.bars) bars, AVG(j.delivery) voice, COUNT(j.bars) n FROM tracks t
        LEFT JOIN judgments j ON j.track_id = t.id AND j.calibration = 0 AND j.feedback_only = 0
        WHERE t.user_id = ? AND t.status = 'live' AND t.kind = 'song' AND t.battle_only = 0 AND t.is_calibration = 0 GROUP BY t.id ORDER BY t.live_at`, id),
    q(`SELECT COUNT(DISTINCT t.user_id) n FROM beats b JOIN tracks t ON t.beat_id = b.id AND t.status = 'live' AND t.user_id != b.user_id WHERE b.user_id = ?`, id),
    q(`SELECT by_id, to_id, winner_id, direct, created_at, settled_at FROM battles WHERE (by_id = ?1 OR to_id = ?1) AND status = 'done' ORDER BY settled_at`, id),
    q(`SELECT 1 FROM cypher_spots s JOIN cyphers c ON c.id = s.cypher_id AND c.status = 'posted' JOIN tracks t ON t.id = c.track_id AND t.status = 'live' WHERE s.user_id = ? AND s.state = 'sent' LIMIT 1`, id),
    q(`SELECT COUNT(*) n FROM cyphers c JOIN tracks t ON t.id = c.track_id AND t.status = 'live' WHERE c.host_id = ? AND c.status = 'posted'
        AND (SELECT COUNT(*) FROM cypher_spots s WHERE s.cypher_id = c.id AND s.state = 'sent') >= 4`, id),
    q(`SELECT 1 FROM tracks t JOIN track_feats f ON f.track_id = t.id WHERE t.status = 'live' AND t.cypher_id IS NULL AND (t.user_id = ?1 OR f.user_id = ?1) LIMIT 1`, id),
    q(`SELECT COUNT(*) n FROM judgments WHERE judge_id = ? AND calibration = 0 AND words = 'useful'`, id),
    q(`SELECT COUNT(*) n, COUNT(DISTINCT j.artist_id) artists FROM judgments j JOIN comments c ON c.id = j.comment_id AND c.helpful = 1 WHERE j.judge_id = ?`, id),
    q(`SELECT COUNT(DISTINCT t.user_id) n FROM plays p JOIN tracks t ON t.id = p.track_id AND t.user_id != p.user_id WHERE p.user_id = ? AND p.finished = 1`, id),
    q(`SELECT COUNT(*) n FROM users u WHERE u.invited_by = ? AND u.banned = 0 AND u.deleted = 0 AND u.last_active >= u.created_at + ? AND EXISTS (SELECT 1 FROM tracks WHERE user_id = u.id AND status = 'live' AND kind = 'song')`, id, R.stayedDays * DAY),
    // Weeks since a Monday long ago, by anything that somebody does here.
    q(`SELECT DISTINCT CAST((at - 345600000) / 604800000 AS INTEGER) w FROM (
        SELECT created_at at FROM plays WHERE user_id = ?1 UNION ALL SELECT live_at FROM tracks WHERE user_id = ?1 AND live_at IS NOT NULL
        UNION ALL SELECT created_at FROM comments WHERE user_id = ?1 UNION ALL SELECT created_at FROM judgments WHERE judge_id = ?1
        UNION ALL SELECT created_at FROM likes WHERE user_id = ?1 UNION ALL SELECT CAST(strftime('%s', day) AS INTEGER) * 1000 FROM checkins WHERE user_id = ?1) ORDER BY w`, id),
    q(`SELECT 1 FROM likes l WHERE l.user_id = ?1 AND (
        EXISTS (SELECT 1 FROM contest_results r JOIN contests c ON c.id = r.contest_id WHERE r.track_id = l.track_id AND r.place = 1 AND r.user_id != ?1 AND l.created_at < c.settled_at)
        OR EXISTS (SELECT 1 FROM battles b WHERE b.by_track = l.track_id AND b.status = 'done' AND b.winner_id = b.by_id AND ?1 NOT IN (b.by_id, b.to_id) AND l.created_at < b.settled_at)
        OR EXISTS (SELECT 1 FROM battles b WHERE b.to_track = l.track_id AND b.status = 'done' AND b.winner_id = b.to_id AND ?1 NOT IN (b.by_id, b.to_id) AND l.created_at < b.settled_at)) LIMIT 1`, id),
  ])).map((r) => r.results);
  const most = Math.max(0, ...heard.map((r) => r.n)), finished = heard.length, wins = fights.filter((b) => b.winner_id === id);
  const marked = (of, which = () => true) => judged.filter((r) => r.n >= R.judges && r[of] >= 8 && which(r)).length;
  // Songs nobody has judged yet neither break a row nor count in it.
  let row = 0, best = 0;
  for (const r of judged) if (r.judged_count >= R.judges && r.rate_w > 0) { row = Math.round((r.rate_sw / r.rate_w) * 10) / 10 >= 7 ? row + 1 : 0; best = Math.max(best, row); }
  let run = 0, long = 0, last = null;
  for (const { w } of weeks) { run = w - 1 === last ? run + 1 : 1; last = w; long = Math.max(long, run); }
  const back = wins.some((w) => w.by_id === id && w.direct && fights.some((l) => l.winner_id === w.to_id && [l.by_id, l.to_id].includes(w.to_id) && l.settled_at <= w.created_at));
  const out = {
    fresh_press: [most, 3], ten_flows: [finished, 10], deep_catalog: [finished, 25], buzzing: [most, 10], heatwave: [most, 50],
    pen_game: [marked('bars'), 3], goosebumps: [marked('voice', sung), 3], no_skips: [best, 5], beat_smith: [beats[0].n, 5],
    stepped_up: [fights.length, 1], battle_bars: [fights.length, 10], first_w: [wins.length, 1], heavy_hitter: [wins.length, 10],
    cypher_spitter: [verses.length, 1], ringleader: [hosted[0].n, 3], locked_in: [made.length, 1],
    all_ears: [useful[0].n, 10], trained_ears: [useful[0].n, 50], feedback_royalty: [helped[0].artists >= 5 ? helped[0].n : 0, 15], crate_digger: [dug[0].n, 25], plug: [plugged[0].n, 3],
    clockwork: [long, 4], house_band: [long, 26],
    run_it_back: [back ? 1 : 0, 1], called_it: [called.length, 1], underdog: [0, 1],
  };
  // The ten of the last whole week before the battle was over. Their places are kept, so this asks little.
  for (const b of wins.slice(-10)) {
    const top = (await ranking(env, 'artists', weekOf(weekStart(b.settled_at) - DAY))).slice(0, 10).map((e) => e.id), other = b.by_id === id ? b.to_id : b.by_id;
    if (top.includes(other) && !top.includes(id)) { out.underdog = [1, 1]; break; }
  }
  const until = Date.parse(env.TITLES_FOUNDER_UNTIL || '');
  out.founder = [Number.isNaN(until) || user.created_at < until ? 1 : 0, 1]; // everyone, while the beta runs
  const weekly = (await env.DB.prepare(`SELECT COUNT(DISTINCT ref) n FROM user_titles WHERE user_id = ? AND title_id IN ('lyricist_week', 'rap_week', 'vocal_week', 'wild_week', 'weekly_winner')`).bind(id).first()).n;
  out.encore = [weekly, 2];
  return Object.fromEntries(Object.entries(out).map(([k, [n, of]]) => [k, [Math.min(n, of), of]]));
}

const give = (env, userId, titleId, { ref = '', by = null } = {}) => env.DB.prepare(`INSERT OR IGNORE INTO user_titles (user_id, title_id, ref, by_id, earned_at) VALUES (?, ?, ?, ?, ?)`).bind(userId, titleId, ref, by, now(env));
const tell = (env, to, names) => notice(env, { to, key: `title:${now(env)}`, kind: 'title', body: names.length > 1 ? `${names[0]} and ${names.length - 1} more` : names[0] });

/** Gives what is earned and not there yet. [quiet] is the daily pass, which alone gives what comes from judging. */
async function catchUp(env, user, { quiet = false } = {}) {
  const done = await measure(env, user);
  const has = new Set((await env.DB.prepare(`SELECT title_id FROM user_titles WHERE user_id = ?`).bind(user.id).all()).results.map((r) => r.title_id));
  const fresh = TITLES.filter((t) => done[t.id] && !CANT.includes(t.id) && !has.has(t.id) && done[t.id][0] >= done[t.id][1] && (quiet || !QUIET.includes(t.id)));
  await runAll(env, [
    ...fresh.map((t) => give(env, user.id, t.id)),
    fresh.length ? tell(env, user.id, fresh.map((t) => t.name)) : null,
    // Only the daily pass puts the clock on, so that looking never holds it back.
    quiet ? env.DB.prepare(`UPDATE users SET titles_at = ? WHERE id = ?`).bind(now(env), user.id) : null,
  ]);
  return done;
}

/** A few people every time the housekeeping comes round: whoever was here since they were last counted. */
export async function countTitles(env) {
  if (!titlesOn(env)) return;
  const t = now(env), due = (await env.DB.prepare(
    `SELECT u.id, u.created_at FROM users u WHERE u.titles_at < ? AND (u.last_active >= u.titles_at OR u.titles_at < ?) AND u.banned = 0 AND u.deleted = 0 AND ${grownSql('u')} ORDER BY u.titles_at LIMIT ?`,
  ).bind(t - RULES.titles.everyHours * 3600_000, t - 7 * DAY, RULES.titles.atOnce).all()).results;
  for (const u of due) await catchUp(env, u, { quiet: true }).catch((e) => console.error(JSON.stringify({ at: 'titles', error: String(e?.message || e) })));
}

const need = (env) => titlesOn(env) || fail(404, 'not_found');
const mineOf = async (env, id) => (await env.DB.prepare(`SELECT title_id, ref, earned_at, seen_at FROM user_titles WHERE user_id = ? ORDER BY earned_at DESC, title_id, ref DESC`).bind(id).all()).results.filter((r) => BY.has(r.title_id));

/** One title as the apps draw it. What a hidden one is for stays a secret, also from whoever found it. */
function shown(id, year = null) {
  const l = looks(id, year);
  return BY.get(id).family === 'hidden' ? { ...l, what: 'One of the hidden ones', hidden: true } : l;
}

/** GET /v1/me/titles: what you wear, what you have, what is left and how far you are, and what is new. */
export async function mine(request, env) {
  need(env);
  const user = await requireUser(request, env);
  const done = await catchUp(env, user), rows = await mineOf(env, user.id), have = new Map();
  for (const r of rows) {
    const key = keyOf(r.title_id, r.ref), was = have.get(key);
    if (was) { was.times++; was.fresh ||= !r.seen_at; } else have.set(key, { ...shown(r.title_id, split(key).year), key, family: BY.get(r.title_id).family ?? null, at: r.earned_at, times: 1, fresh: !r.seen_at });
  }
  const ids = new Set(rows.map((r) => r.title_id)), secret = TITLES.filter((t) => t.family === 'hidden' && !CANT.includes(t.id));
  const left = TITLES.filter((t) => !ids.has(t.id) && t.kind !== 'staff' && t.family !== 'hidden' && !(t.kind === 'founder' && !done.founder[0])).map((t) => ({
    ...looks(t.id), key: t.id, family: t.family ?? null,
    ...(GIVEN(t) ? { byHand: true } : QUIET.includes(t.id) ? {} : { has: done[t.id][0], needs: done[t.id][1] }),
  }));
  return privateJson({ worn: wornKeys(user.worn), have: [...have.values()], left, hidden: { found: secret.filter((t) => ids.has(t.id)).length, all: secret.length } });
}

const wornKeys = (text) => (text ? text.split(',') : []);
/** PUT /v1/me/titles {worn: ["buzzing", "song_year:2026"]}: the first goes on the picture. None at all is a choice as well. */
export async function wear(request, env) {
  need(env);
  const user = await requireUser(request, env), { worn } = await body(request);
  if (!Array.isArray(worn) || worn.length > RULES.titles.wornMost || worn.some((k) => typeof k !== 'string') || new Set(worn).size !== worn.length) fail(400, 'bad_titles', `Up to ${RULES.titles.wornMost} at a time`);
  const have = new Set((await mineOf(env, user.id)).map((r) => keyOf(r.title_id, r.ref)));
  if (worn.some((k) => !have.has(k))) fail(403, 'not_yours', "That title isn't yours yet");
  await env.DB.prepare(`UPDATE users SET worn = ? WHERE id = ?`).bind(worn.join(','), user.id).run();
  return privateJson({ worn });
}

/** POST /v1/me/titles/seen: the congratulations were shown. */
export async function seen(request, env) {
  need(env);
  const user = await requireUser(request, env);
  await env.DB.prepare(`UPDATE user_titles SET seen_at = ? WHERE user_id = ? AND seen_at IS NULL`).bind(now(env), user.id).run();
  return privateJson({ ok: true });
}

/** GET /v1/me/titles/new: what to congratulate somebody on, all of it at once. */
export async function fresh(request, env) {
  if (!titlesOn(env)) return privateJson({ titles: [] });
  const user = await requireUser(request, env);
  return privateJson({ titles: (await mineOf(env, user.id)).filter((r) => !r.seen_at).map((r) => shown(r.title_id, split(keyOf(r.title_id, r.ref)).year)) });
}

// By hand ---------------------------------------------------------------------

/** GET /v1/admin/titles: what an admin can give. */
export async function giveable(request, env) {
  need(env);
  requireAdmin(await requireUser(request, env));
  const t = now(env);
  return privateJson({ week: weekOf(weekStart(t) - DAY), year: new Date(t).getUTCFullYear(), titles: TITLES.filter(GIVEN).map((x) => ({ ...looks(x.id), needs: YEARLY.includes(x.kind) ? 'year' : x.kind === 'week' && !x.id.startsWith('beta_') ? 'week' : null })) });
}

async function asked(request, env) {
  need(env);
  const user = await requireUser(request, env);
  requireAdmin(user);
  const b = await body(request), t = BY.get(b.title);
  if (!t || !GIVEN(t)) fail(400, 'bad_title', "That one is earned, it can't be given");
  const who = await env.DB.prepare(`SELECT u.id, u.worn FROM users u WHERE u.handle = ? AND u.banned = 0 AND u.deleted = 0 AND ${grownSql('u')}`).bind(String(b.handle || '').replace(/^@/, '')).first() ?? fail(404, 'no_user');
  let ref = '';
  if (YEARLY.includes(t.kind)) { if (!/^20\d\d$/.test(String(b.year))) fail(400, 'bad_year', 'Say which year'); ref = String(b.year); }
  else if (t.kind === 'week' && !t.id.startsWith('beta_')) { if (!/^20\d\d-W\d\d$/.test(String(b.week))) fail(400, 'bad_week', 'Say which week'); ref = b.week; }
  return { user, t, who, ref };
}

/** POST /v1/admin/titles {handle, title, year | week} */
export async function award(request, env) {
  const { user, t, who, ref } = await asked(request, env);
  const [put] = await env.DB.batch([give(env, who.id, t.id, { ref, by: user.id })]);
  if (put.meta.changes) await runAll(env, [tell(env, who.id, [`${t.name}${YEARLY.includes(t.kind) ? ` ${ref}` : ''}`]), logged(env, user, 'title_given', 'user', who.id, { about: who.id, note: [t.name, ref].filter(Boolean).join(' ') })]);
  return privateJson({ given: put.meta.changes > 0 });
}

/** DELETE /v1/admin/titles {handle, title, year | week}: it was a mistake. */
export async function takeBack(request, env) {
  const { user, t, who, ref } = await asked(request, env);
  const r = await env.DB.prepare(`DELETE FROM user_titles WHERE user_id = ? AND title_id = ? AND ref = ?`).bind(who.id, t.id, ref).run();
  const have = new Set((await mineOf(env, who.id)).map((x) => keyOf(x.title_id, x.ref)));
  await runAll(env, [
    env.DB.prepare(`UPDATE users SET worn = ? WHERE id = ?`).bind(wornKeys(who.worn).filter((k) => have.has(k)).join(','), who.id),
    r.meta.changes ? logged(env, user, 'title_taken', 'user', who.id, { about: who.id, note: [t.name, ref].filter(Boolean).join(' ') }) : null,
  ]);
  return privateJson({ taken: r.meta.changes > 0 });
}
