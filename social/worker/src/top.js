// Charts: songs, artists, rookies, beats, judges, battlers, battles and crews,
// for this week, last week or all time. Judged ratings and plays only; a paid boost never
// counts. Each is worked out for everyone at once and kept ten minutes; a
// finished week is kept for good and pays its crowns.

import { fail, json, now, weekOf, weekStart, cached, marks, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { trackViews, beatViews, person, personCols, imagePath } from './views.js';
import { hiddenIds } from './graph.js';
import { visibleBattles } from './battles.js';
import { notice, runAll } from './notices.js';
import { crown, prize } from './rewards.js';

const SIZE = 100;
const FOREVER = 100 * 365 * DAY;

/** Bayesian average: few ratings pull toward 5, so one 10 can't top the chart. */
export function chartScore(sw, w, plays) {
  const rating = (sw + 5 * 3) / (w + 3);
  return rating * 10 + 5 * Math.log(1 + plays);
}

const round = (x) => Math.round(x * 10) / 10;
const ranked = (rows) => rows.filter((r) => r.s > 0).sort((a, b) => b.s - a.s || (a.id < b.id ? -1 : 1)).slice(0, SIZE);

/** Every song with its points for [week], or for all time. */
async function songPoints(env, week) {
  const rows = week
    ? (await env.DB.prepare(
      `SELECT t.id, t.user_id, u.created_at joined, SUM(x.sw) sw, SUM(x.w) w, SUM(x.p) p FROM (
          SELECT track_id, SUM(score * weight) sw, SUM(weight) w, 0 p FROM judgments WHERE week = ?1 AND calibration = 0 AND feedback_only = 0 GROUP BY track_id
          UNION ALL SELECT track_id, 0, 0, COUNT(*) FROM plays WHERE week = ?1 AND source = 'organic' GROUP BY track_id
        ) x JOIN tracks t ON t.id = x.track_id JOIN users u ON u.id = t.user_id
        WHERE t.status = 'live' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0 GROUP BY t.id`,
    ).bind(week).all()).results
    : (await env.DB.prepare(
      `SELECT t.id, t.user_id, u.created_at joined, t.rate_sw sw, t.rate_w w, t.plays_n - t.boost_plays_n p FROM tracks t JOIN users u ON u.id = t.user_id
        WHERE t.status = 'live' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0 AND (t.rate_w > 0 OR t.plays_n > t.boost_plays_n)
        ORDER BY (t.plays_n - t.boost_plays_n) DESC LIMIT 2000`,
    ).all()).results;
  return rows.map((r) => ({ id: r.id, by: r.user_id, joined: r.joined, s: chartScore(r.sw, r.w, r.p) }));
}

/** People by their three best songs, so one hit counts and flooding doesn't. */
function byArtist(songs) {
  const people = new Map();
  for (const s of songs.sort((a, b) => b.s - a.s)) {
    const p = people.get(s.by) ?? { id: s.by, joined: s.joined, best: [] };
    if (p.best.length < 3) p.best.push(s.s);
    people.set(s.by, p);
  }
  return [...people.values()].map((p) => ({ id: p.id, joined: p.joined, s: p.best.reduce((a, b, i) => a + b * [1, 0.5, 0.25][i], 0) }));
}

const MAKE = {
  songs: async (env, week) => ranked(await songPoints(env, week)),
  artists: async (env, week) => ranked(byArtist(await songPoints(env, week))),
  rookies: async (env, week, end) => ranked(byArtist(await songPoints(env, week)).filter((p) => end - p.joined < RULES.rookieDays * DAY)),
  judges: async (env, week) => ranked((await env.DB.prepare(
    `SELECT j.judge_id id, SUM(j.words IS NULL OR j.words = 'useful') + 4 * SUM(COALESCE(c.helpful = 1, 0)) - SUM(COALESCE(c.helpful = -1, 0)) s FROM judgments j JOIN users u ON u.id = j.judge_id AND u.banned = 0
       LEFT JOIN comments c ON c.id = j.comment_id WHERE j.feedback_only = 0 ${week ? 'AND j.week = ?' : ''} GROUP BY j.judge_id`,
  ).bind(...(week ? [week] : [])).all()).results),
  // Three for a win, one for standing up; the votes behind it count a little.
  battlers: async (env, week, end) => ranked((await env.DB.prepare(
    `SELECT x.id, SUM(x.s) s FROM (
        SELECT by_id id, 1 + 2 * COALESCE(winner_id = by_id, 0) + MIN(votes_n, 50) / 25.0 s FROM battles WHERE status = 'done' AND settled_at >= ?1 AND settled_at < ?2
        UNION ALL SELECT to_id, 1 + 2 * COALESCE(winner_id = to_id, 0) + MIN(votes_n, 50) / 25.0 FROM battles WHERE status = 'done' AND settled_at >= ?1 AND settled_at < ?2
      ) x JOIN users u ON u.id = x.id AND u.banned = 0 GROUP BY x.id`,
  ).bind(week ? end - 7 * DAY : 0, end).all()).results),
  battles: async (env, week, end) => ranked((await env.DB.prepare(
    `SELECT id, votes_n s FROM battles WHERE status IN ('voting', 'done') AND votes_n > 0 AND answered_at >= ? AND answered_at < ? ORDER BY votes_n DESC LIMIT 200`,
  ).bind(week ? end - 7 * DAY : 0, end).all()).results),
  // The crew's best five artists, and three points for each battle won.
  crews: async (env, week, end) => {
    const people = new Map(byArtist(await songPoints(env, week)).map((p) => [p.id, p.s]));
    const start = week ? end - 7 * DAY : 0;
    const [members, wins] = (await env.DB.batch([
      env.DB.prepare(`SELECT m.crew_id c, m.user_id u FROM crew_members m JOIN crews c ON c.id = m.crew_id AND c.status = 'live'`),
      env.DB.prepare(`SELECT winner_id u, COUNT(*) n FROM battles WHERE status = 'done' AND winner_id IS NOT NULL AND settled_at >= ? AND settled_at < ? GROUP BY winner_id`).bind(start, end),
    ])).map((r) => r.results);
    const won = new Map(wins.map((r) => [r.u, r.n]));
    const crews = new Map();
    for (const m of members) {
      const c = crews.get(m.c) ?? { id: m.c, best: [], wins: 0 };
      if (people.has(m.u)) c.best.push(people.get(m.u));
      c.wins += won.get(m.u) ?? 0;
      crews.set(m.c, c);
    }
    return ranked([...crews.values()]
      .map((c) => ({ id: c.id, s: c.best.sort((a, b) => b - a).slice(0, 5).reduce((a, b) => a + b, 0) / 5 + 3 * c.wins })));
  },
  beats: async (env, week, end) => ranked((week
    ? (await env.DB.prepare(
      `SELECT b.id, SUM(x.n) s FROM (
          SELECT beat_id, 5 * COUNT(*) n FROM tracks WHERE beat_id IS NOT NULL AND status = 'live' AND live_at >= ?1 AND live_at < ?2 GROUP BY beat_id
          UNION ALL SELECT beat_id, 2 * COUNT(*) FROM beat_saves WHERE created_at >= ?1 AND created_at < ?2 GROUP BY beat_id
          UNION ALL SELECT beat_id, COUNT(*) FROM beat_takes WHERE created_at >= ?1 AND created_at < ?2 GROUP BY beat_id
        ) x JOIN beats b ON b.id = x.beat_id AND b.status = 'live' GROUP BY b.id`,
    ).bind(end - 7 * DAY, end).all()).results
    : (await env.DB.prepare(`SELECT id, 5 * uses_n + 2 * saves_n + taken_n s FROM beats WHERE status = 'live' AND uses_n + saves_n + taken_n > 0`).all()).results)),
};

/** The ranking of [kind] for a week ("2026-W52") or, with no week, for all time. */
export async function ranking(env, kind, week) {
  const t = now(env);
  const start = week ? weekToMs(week) : 0;
  const end = week ? start + 7 * DAY : t;
  const over = week && end <= t;
  return cached(env, `top:${kind}:${week || 'all'}`, over ? FOREVER : RULES.chartCacheMs, async () =>
    (await MAKE[kind](env, week, Math.min(end, over ? end : t))).map((r) => ({ id: r.id, s: round(r.s), ...(r.by ? { by: r.by } : {}) })));
}

/** Monday 00:00 UTC of a written week. */
export function weekToMs(week) {
  const m = /^(\d{4})-W(\d{2})$/.exec(week) || fail(400, 'bad_week');
  return weekStart(Date.UTC(Number(m[1]), 0, 4)) + (Number(m[2]) - 1) * 7 * DAY;
}

const lastWeek = (t) => weekOf(weekStart(t) - DAY);

async function faces(env, kind, ids, viewer) {
  if (!ids.length) return new Map();
  if (kind === 'songs') return new Map((await trackViews(env, ids, viewer.id)).filter((x) => x.status === 'live').map((x) => [x.id, { track: x }]));
  if (kind === 'beats') return new Map((await beatViews(env, ids, viewer.id)).filter((x) => x.status === 'live').map((x) => [x.id, { beat: x }]));
  if (kind === 'battles') {
    const some = ids.slice(0, 40);
    const rows = (await env.DB.prepare(`SELECT * FROM battles WHERE status IN ('voting', 'done') AND id IN (${marks(some)})`).bind(...some).all()).results;
    return new Map((await visibleBattles(env, rows, viewer)).map((x) => [x.id, { battle: x }]));
  }
  const rows = [];
  for (let i = 0; i < ids.length; i += 90) {
    const some = ids.slice(i, i + 90);
    rows.push(...(await env.DB.prepare(kind === 'crews'
      ? `SELECT id, name, slug, picture, members_n FROM crews WHERE status = 'live' AND id IN (${marks(some)})`
      : `SELECT u.crowns, u.judgments, u.props, u.followers_n, ${personCols('u', 'u')} FROM users u WHERE u.banned = 0 AND u.id IN (${marks(some)})`).bind(...some).all()).results);
  }
  const t = now(env);
  return new Map(rows.map((r) => (kind === 'crews'
    ? [r.id, { crew: { name: r.name, slug: r.slug, picture: imagePath(r.picture), members: r.members_n } }]
    : [r.u_id, { artist: { ...person(r, 'u', t), crowns: r.crowns, followers: r.followers_n, judged: r.judgments, respect: r.props } }])));
}

/** GET /v1/top/:kind?when=now|last|all */
export async function top(request, env, kind, url) {
  const viewer = await requireUser(request, env);
  if (!MAKE[kind]) fail(404, 'no_chart');
  const t = now(env);
  const when = url.searchParams.get('when') || 'now';
  const week = when === 'all' ? null : when === 'last' ? lastWeek(t) : weekOf(t);
  const list = await ranking(env, kind, week);
  // Where each stood the week before, for the little arrows.
  const before = week ? await ranking(env, kind, weekOf(weekToMs(week) - DAY)) : [];
  const was = new Map(before.map((e, i) => [e.id, i + 1]));
  const hidden = await hiddenIds(env, viewer.id);
  const shown = list.map((e, i) => ({ ...e, rank: i + 1 })).filter((e) => !hidden.has(e.by) && !hidden.has(e.id));
  const look = await faces(env, kind, shown.map((e) => e.id), viewer);
  return json({
    kind,
    when,
    week,
    endsAt: when === 'now' ? weekStart(t) + 7 * DAY : null,
    entries: shown.filter((e) => look.has(e.id)).map((e) => ({
      rank: e.rank,
      points: e.s,
      move: !week || !before.length ? null : was.has(e.id) ? was.get(e.id) - e.rank : 'new',
      ...look.get(e.id),
    })),
  });
}

/** GET /v1/charts?week=2026-W52, as the first version of the app asked for it. */
export async function charts(request, env, url) {
  const viewer = await requireUser(request, env);
  const week = url.searchParams.get('week') || weekOf(now(env));
  const list = await ranking(env, 'songs', week);
  const hidden = await hiddenIds(env, viewer.id);
  const shown = list.map((e, i) => ({ ...e, rank: i + 1 })).filter((e) => !hidden.has(e.by)).slice(0, 50);
  const look = await faces(env, 'songs', shown.map((e) => e.id), viewer);
  return json({ week, entries: shown.filter((e) => look.has(e.id)).map((e) => ({ rank: e.rank, score: e.s, track: look.get(e.id).track })) });
}

/** Last week's crowns: the top three songs' artists, and everyone in the crew that won the clash. */
export async function settleWeek(env) {
  const week = lastWeek(now(env));
  await cached(env, `paid:${week}`, FOREVER, async () => {
    const songs = await ranking(env, 'songs', week);
    const seen = new Set();
    const winners = songs.filter((s) => !seen.has(s.by) && seen.add(s.by)).slice(0, RULES.crowns.chart.length);
    if (winners.length > 1) {
      await runAll(env, winners.flatMap((w, i) => [
        ...crown(env, w.by, RULES.crowns.chart[i], 'chart', week),
        prize(env, w.by, RULES.prizes.chart[i], 'chart', week),
        notice(env, { to: w.by, key: `chart:${week}`, kind: 'chart_won', track: w.id, body: String(i + 1) }),
      ]));
    }
    const crews = await ranking(env, 'crews', week);
    if (crews.length > 1) {
      const crew = await env.DB.prepare(`SELECT id, slug, name FROM crews WHERE id = ?`).bind(crews[0].id).first();
      const members = (await env.DB.prepare(`SELECT user_id FROM crew_members WHERE crew_id = ? AND joined_at < ? LIMIT 100`)
        .bind(crews[0].id, weekToMs(week) + 7 * DAY).all()).results;
      for (let i = 0; i < members.length; i += 20) {
        await runAll(env, members.slice(i, i + 20).flatMap((m) => [
          ...crown(env, m.user_id, RULES.crowns.clash[0], 'clash', week),
          prize(env, m.user_id, RULES.prizes.clash, 'clash', week),
          notice(env, { to: m.user_id, key: `clash:${week}`, kind: 'clash_won', ref: crew?.slug, body: crew?.name }),
        ]));
      }
    }
    return true;
  });
}
