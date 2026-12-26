// An artist's own statistics: everything in one page, for the artist alone.
// Months and days are those of the phone that asks.

import { json, now, dayOf, cached, DAY } from './util.js';
import { RULES } from './rules.js';
import { requireUser } from './auth.js';
import { trackViews } from './views.js';

const MONTHS = 12;
const DAYS = 30;
const SONGS = `SELECT id FROM tracks WHERE user_id = ?1 AND status = 'live' AND is_calibration = 0 AND battle_only = 0`;

/** GET /v1/me/stats?month=2026-12&tz=-300 (minutes ahead of UTC) */
export async function myStats(request, env, url) {
  const user = await requireUser(request, env);
  const t = now(env);
  const tz = Math.round(Math.max(-14 * 60, Math.min(14 * 60, Number(url.searchParams.get('tz')) || 0)));
  const shift = tz * 60_000;
  const monthOf = (ms) => dayOf(ms + shift).slice(0, 7);
  // This month and the ones before it, back to when they joined.
  const months = [];
  for (let m = monthOf(t); months.length < MONTHS && m >= monthOf(user.created_at); ) {
    months.push(m);
    const [y, n] = m.split('-').map(Number);
    m = n === 1 ? `${y - 1}-12` : `${y}-${String(n - 1).padStart(2, '0')}`;
  }
  const asked = url.searchParams.get('month');
  const month = months.includes(asked) ? asked : months[0];
  const from = Date.parse(`${months.at(-1)}-01T00:00:00Z`) - shift;
  const start = Date.parse(`${month}-01T00:00:00Z`) - shift;
  const end = Date.UTC(Number(month.slice(0, 4)), Number(month.slice(5)), 1) - shift;

  const data = await cached(env, `stats:${user.id}:${month}:${tz}`, RULES.statsMs, async () => {
    const at = (col) => `strftime('%Y-%m', (${col} + ?2) / 1000, 'unixepoch') m`;
    // First listens and the ones after them. Only a first one says who.
    const heard = (when) => `(SELECT track_id, user_id, created_at, 1 n FROM plays WHERE track_id IN (${SONGS}) AND created_at ${when}
       UNION ALL SELECT track_id, NULL, last_at, n FROM replays WHERE track_id IN (${SONGS}) AND last_at ${when})`;
    const q = (sql, ...p) => env.DB.prepare(sql).bind(user.id, ...p);
    const [sums, plays, likes, comments, followers, visitors, days, week, songs, places, own] = (await env.DB.batch([
      q(`SELECT COALESCE(SUM(plays_n), 0) plays, COALESCE(SUM(likes_n), 0) likes, COUNT(*) songs FROM tracks WHERE id IN (${SONGS})`),
      q(`SELECT ${at('created_at')}, SUM(n) n, COUNT(DISTINCT user_id) who FROM ${heard('>= ?3')} GROUP BY m`, shift, from),
      q(`SELECT ${at('created_at')}, COUNT(*) n FROM likes WHERE track_id IN (${SONGS}) AND created_at >= ?3 GROUP BY m`, shift, from),
      q(`SELECT ${at('created_at')}, COUNT(*) n FROM comments WHERE track_id IN (${SONGS}) AND status = 'live' AND anonymous = 0 AND created_at >= ?3 GROUP BY m`, shift, from),
      q(`SELECT ${at('created_at')}, COUNT(*) n FROM follows WHERE followee_id = ?1 AND created_at >= ?3 GROUP BY m`, shift, from),
      q(`SELECT ${at('created_at')}, COUNT(DISTINCT visitor_id) n FROM visits WHERE user_id = ?1 AND created_at >= ?3 GROUP BY m`, shift, from),
      q(`SELECT strftime('%Y-%m-%d', (created_at + ?2) / 1000, 'unixepoch') d, SUM(n) n FROM ${heard('>= ?3')} GROUP BY d`, shift, t - DAYS * DAY),
      q(`SELECT COALESCE(SUM(n * (created_at >= ?2)), 0) n, COALESCE(SUM(n * (created_at < ?2)), 0) before FROM ${heard('>= ?3')}`, t - 7 * DAY, t - 14 * DAY),
      q(`SELECT track_id id, SUM(n) n FROM ${heard('>= ?2')} WHERE created_at < ?3 GROUP BY track_id ORDER BY n DESC, MAX(created_at) DESC LIMIT 5`, start, end),
      q(`SELECT country, region, n FROM play_places WHERE user_id = ?1 AND month = ?2 ORDER BY n DESC, region LIMIT 8`, month),
      q(`SELECT followers_n followers, props respect, created_at since FROM users WHERE id = ?1`),
    ])).map((r) => r.results);
    const by = (rows, key = 'n') => { const m = new Map(rows.map((r) => [r.m, r[key]])); return (x) => m.get(x) || 0; };
    const [p, w, l, c, f, v] = [by(plays), by(plays, 'who'), by(likes), by(comments), by(followers), by(visitors)];
    const perDay = new Map(days.map((r) => [r.d, r.n]));
    return {
      plays: sums[0].plays, likes: sums[0].likes, songs: sums[0].songs, ...own[0],
      nextMilestone: RULES.playMilestones.find((x) => x > sums[0].plays) ?? null,
      week: { plays: week[0].n, before: week[0].before },
      months: months.map((m) => ({ month: m, plays: p(m), listeners: w(m), likes: l(m), comments: c(m), followers: f(m), visitors: v(m) })),
      days: Array.from({ length: DAYS }, (_, i) => { const d = dayOf(t + shift - (DAYS - 1 - i) * DAY); return { day: d, plays: perDay.get(d) || 0 }; }),
      // With only a few listeners, where they are would say who they are.
      places: w(month) >= RULES.placesFrom ? places : null,
      top: songs,
    };
  });
  const views = await trackViews(env, data.top.map((x) => x.id), user.id);
  return json({ ...data, month, placesFrom: RULES.placesFrom, top: data.top.map((x) => ({ plays: x.n, track: views.find((y) => y.id === x.id) })).filter((x) => x.track) });
}

/** The state and country a request came from, as Cloudflare sees it, or null. */
export function placeOf(request) {
  const { country, region } = request.cf || {};
  return country && /^[A-Z]{2}$/.test(country) && country !== 'XX' ? { country, region: String(region || '').slice(0, 60) } : null;
}
