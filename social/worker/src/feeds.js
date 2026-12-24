// Stage 4: New, Following and Hot feeds, the free weekly push, weekly charts.
// Boosted tracks sit only in boost slots (at most 1 in 5) and are labeled.
// Boosts buy exposure, never rating or chart points.

import { fail, json, now, weekOf, weekStart, HOUR, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { trackView } from './tracks.js';
import { hiddenFromSql } from './graph.js';

const LIVE = `t.status = 'live' AND t.is_calibration = 0 AND u.banned = 0`;

async function views(env, ids, viewerId, slot) {
  const out = [];
  for (const id of ids) out.push(await trackView(env, id, viewerId, slot ? { slot } : {}));
  return out;
}

function cursor(url) {
  const before = Number(url.searchParams.get('before'));
  return Number.isFinite(before) && before > 0 ? before : Number.MAX_SAFE_INTEGER;
}

export async function feedNew(request, env, url) {
  const viewer = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.live_at FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE} AND t.live_at < ? ${hiddenFromSql('t.user_id')}
      ORDER BY t.live_at DESC LIMIT 30`,
  ).bind(cursor(url), viewer.id, viewer.id).all()).results;
  return json({ tracks: await views(env, rows.map((r) => r.id), viewer.id), next: rows.length ? rows[rows.length - 1].live_at : null });
}

export async function feedFollowing(request, env, url) {
  const viewer = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.live_at FROM tracks t JOIN users u ON u.id = t.user_id
       JOIN follows f ON f.followee_id = t.user_id AND f.follower_id = ?
      WHERE ${LIVE} AND t.live_at < ? ORDER BY t.live_at DESC LIMIT 30`,
  ).bind(viewer.id, cursor(url)).all()).results;
  return json({ tracks: await views(env, rows.map((r) => r.id), viewer.id), next: rows.length ? rows[rows.length - 1].live_at : null });
}

/** How hot an organic track is: judged rating, judged reach, organic plays, cooling with age. */
export function hotScore({ rating, judged, plays, ageHours }) {
  const r = rating ?? 5;
  return (r * Math.log2(2 + judged) + 0.5 * Math.log2(1 + plays)) / (1 + ageHours / 48);
}

/** The slot layout: every 5th slot may be a boost, every 4th a fresh pushed track. */
export function interleave(organic, pushed, boosted, length) {
  const out = [];
  const seen = new Set();
  // A boosted track sits only in boost slots, a pushed one in fresh slots.
  const b = new Set(boosted);
  const p0 = pushed.filter((id) => !b.has(id));
  const ps = new Set(p0);
  const queues = { organic: organic.filter((id) => !b.has(id) && !ps.has(id)), push: p0, boost: [...boosted] };
  const take = (name) => {
    while (queues[name].length) {
      const id = queues[name].shift();
      if (!seen.has(id)) { seen.add(id); return id; }
    }
    return null;
  };
  for (let p = 1; out.length < length; p++) {
    let slot = 'organic';
    if (p % RULES.boostEvery === 0 && queues.boost.length) slot = 'boost';
    else if (p % RULES.pushEvery === 0 && queues.push.length) slot = 'push';
    let id = take(slot);
    // An empty organic line can be filled by pushes, never by boosts.
    if (id === null && slot === 'organic') { slot = 'push'; id = take('push'); }
    if (id === null) {
      if (!queues.organic.length && !queues.push.length) break;
      continue;
    }
    out.push({ id, slot });
  }
  return out;
}

export async function feedHot(request, env) {
  const viewer = await requireUser(request, env);
  const t = now(env);
  const hide = hiddenFromSql('t.user_id');
  const candidates = (await env.DB.prepare(
    `SELECT t.id, t.live_at,
            (SELECT SUM(score * weight) FROM judgments j WHERE j.track_id = t.id AND j.calibration = 0) sw,
            (SELECT SUM(weight) FROM judgments j WHERE j.track_id = t.id AND j.calibration = 0) w,
            t.judged_count,
            (SELECT COUNT(*) FROM plays p WHERE p.track_id = t.id AND p.source != 'boost' AND p.created_at >= ?) plays
       FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE} AND t.live_at >= ? ${hide} LIMIT 300`,
  ).bind(t - 7 * DAY, t - RULES.hotWindowDays * DAY, viewer.id, viewer.id).all()).results;
  const organic = candidates
    .map((c) => ({ id: c.id, s: hotScore({ rating: c.w ? c.sw / c.w : null, judged: c.judged_count, plays: c.plays, ageHours: (t - c.live_at) / HOUR }) }))
    .sort((a, b) => b.s - a.s)
    .map((c) => c.id);
  const activeIds = async (sql) => (await env.DB.prepare(sql).bind(t, t, viewer.id, viewer.id).all()).results.map((r) => r.id);
  const pushed = await activeIds(
    `SELECT t.id FROM (SELECT track_id, starts_at FROM pushes WHERE starts_at <= ?1 AND ends_at > ?2
                       UNION ALL SELECT track_id, starts_at FROM crew_pushes WHERE starts_at <= ?1 AND ends_at > ?2) p
       JOIN tracks t ON t.id = p.track_id JOIN users u ON u.id = t.user_id
      WHERE ${LIVE}
        AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?3)
        AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?4)
      ORDER BY p.starts_at DESC`,
  );
  const boosted = await activeIds(
    `SELECT t.id FROM boosts b JOIN tracks t ON t.id = b.track_id JOIN users u ON u.id = t.user_id
      WHERE b.starts_at <= ?1 AND b.ends_at > ?2 AND ${LIVE}
        AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?3)
        AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?4)
      ORDER BY b.starts_at ASC`,
  );
  const crewPushed = new Set((await env.DB.prepare(`SELECT track_id FROM crew_pushes WHERE starts_at <= ? AND ends_at > ?`).bind(t, t).all()).results.map((r) => r.track_id));
  const slots = interleave(organic, pushed, boosted, 40);
  const tracks = [];
  for (const s of slots) {
    const slot = s.slot === 'push' && crewPushed.has(s.id) ? 'crew' : s.slot;
    tracks.push(await trackView(env, s.id, viewer.id, { slot }));
  }
  return json({ tracks });
}

/** POST /v1/tracks/:id/push: one free push a week, 24 hours in the fresh slots. Doesn't stack. */
export async function push(request, env, trackId) {
  const user = await requireUser(request, env);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(trackId).first();
  if (!track || track.user_id !== user.id || track.status !== 'live') fail(404, 'no_track');
  const t = now(env);
  const week = weekOf(t);
  const r = await env.DB.prepare(
    `INSERT OR IGNORE INTO pushes (user_id, week, track_id, starts_at, ends_at) VALUES (?, ?, ?, ?, ?)`,
  ).bind(user.id, week, trackId, t, t + RULES.pushHours * HOUR).run();
  if (!r.meta.changes) fail(409, 'push_used', 'Your free push for this week is used; a new one comes Monday');
  return json({ week, endsAt: t + RULES.pushHours * HOUR }, 201);
}

export async function pushStatus(request, env) {
  const user = await requireUser(request, env);
  const t = now(env);
  const p = await env.DB.prepare(`SELECT * FROM pushes WHERE user_id = ? AND week = ?`).bind(user.id, weekOf(t)).first();
  return json({ available: !p, trackId: p?.track_id ?? null, endsAt: p?.ends_at ?? null, nextAt: weekStart(t) + 7 * DAY });
}

/** Bayesian average: few ratings pull toward 5, so one 10 can't top the chart. */
export function chartScore(sw, w, plays) {
  const rating = (sw + 5 * 3) / (w + 3);
  return rating * 10 + 5 * Math.log(1 + plays);
}

/** GET /v1/charts?week=2026-W52. Judged ratings and organic plays only. */
export async function charts(request, env, url) {
  const viewer = await requireUser(request, env);
  const week = url.searchParams.get('week') || weekOf(now(env));
  if (!/^\d{4}-W\d{2}$/.test(week)) fail(400, 'bad_week');
  const rows = (await env.DB.prepare(
    `SELECT t.id,
            COALESCE((SELECT SUM(score * weight) FROM judgments j WHERE j.track_id = t.id AND j.week = ?1 AND j.calibration = 0), 0) sw,
            COALESCE((SELECT SUM(weight) FROM judgments j WHERE j.track_id = t.id AND j.week = ?1 AND j.calibration = 0), 0) w,
            (SELECT COUNT(*) FROM plays p WHERE p.track_id = t.id AND p.week = ?1 AND p.source != 'boost') plays
       FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE}
        AND (EXISTS (SELECT 1 FROM judgments j WHERE j.track_id = t.id AND j.week = ?1)
          OR EXISTS (SELECT 1 FROM plays p WHERE p.track_id = t.id AND p.week = ?1 AND p.source != 'boost'))
        AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?2)
        AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?2)`,
  ).bind(week, viewer.id).all()).results;
  const ranked = rows
    .map((r) => ({ id: r.id, score: chartScore(r.sw, r.w, r.plays) }))
    .sort((a, b) => b.score - a.score)
    .slice(0, 50);
  const entries = [];
  for (let i = 0; i < ranked.length; i++) {
    entries.push({ rank: i + 1, score: Math.round(ranked[i].score * 10) / 10, track: await trackView(env, ranked[i].id, viewer.id) });
  }
  return json({ week, entries });
}
