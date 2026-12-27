// Stage 4: the Hot, Recent and Following feeds, tags, and the ways into Hot:
// a free push a week, a crew push, and one for credits. Credits can be bought,
// so what they pay for is a boost: it sits only in boost slots (at most 1 in
// 5), is labeled, and its plays count for no chart. Boosts buy ears, never
// rating or chart points.

import { fail, json, body, now, newId, weekOf, weekStart, cached, forget, HOUR, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { allowance } from './members.js';
import { trackViews } from './views.js';
import { hiddenFromSql, hiddenIds, blockedEither } from './graph.js';
import { notice, runAll } from './notices.js';
import { visibleBattles } from './battles.js';
import { spend } from './judge.js';

const LIVE = `t.status = 'live' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0`;
const PAGE = 20;

function cursor(url) {
  const before = Number(url.searchParams.get('before'));
  return Number.isFinite(before) && before > 0 ? before : Number.MAX_SAFE_INTEGER;
}

// The first app doesn't know posts that are only a picture.
const kinds = (url) => (url.searchParams.get('photos') === '1' ? '' : `AND t.kind = 'song'`);

/** A page of songs newest first, and the battles that went on in the same stretch of time. */
async function page(env, viewer, url, rows, battlesWhere = '', battleBinds = []) {
  const before = cursor(url);
  const next = rows.length === PAGE ? rows[PAGE - 1].live_at : null;
  const out = { tracks: await trackViews(env, rows.map((r) => r.id), viewer.id), next };
  if (url.searchParams.get('battles') === '1') {
    const b = (await env.DB.prepare(
      `SELECT * FROM battles WHERE status IN ('voting', 'done') AND answered_at < ? AND answered_at >= ? ${battlesWhere} ORDER BY answered_at DESC LIMIT 10`,
    ).bind(before, next ?? 0, ...battleBinds).all()).results;
    const at = new Map(b.map((r) => [r.id, r.answered_at]));
    out.battles = (await visibleBattles(env, b, viewer)).map((x) => ({ ...x, at: at.get(x.id) }));
  }
  return json(out);
}

export async function feedNew(request, env, url) {
  const viewer = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.live_at FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE} ${kinds(url)} AND t.live_at < ? ${hiddenFromSql('t.user_id')}
      ORDER BY t.live_at DESC LIMIT ${PAGE}`,
  ).bind(cursor(url), viewer.id, viewer.id).all()).results;
  return page(env, viewer, url, rows);
}

/** What the people you follow posted, what your crews posted, and songs they are on. */
export async function feedFollowing(request, env, url) {
  const viewer = await requireUser(request, env);
  const mine = `(SELECT followee_id FROM follows WHERE follower_id = ?1
      UNION SELECT y.user_id FROM crew_members x JOIN crew_members y ON y.crew_id = x.crew_id WHERE x.user_id = ?1 AND y.user_id != ?1)`;
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.live_at FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE} ${kinds(url)} AND t.live_at < ?2 AND t.user_id != ?1
        AND (t.user_id IN ${mine} OR t.id IN (SELECT track_id FROM track_feats WHERE user_id IN ${mine}))
        AND t.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?1) AND t.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?1)
      ORDER BY t.live_at DESC LIMIT ${PAGE}`,
  ).bind(viewer.id, cursor(url)).all()).results;
  const follows = `(SELECT followee_id FROM follows WHERE follower_id = ?)`;
  return page(env, viewer, url, rows, `AND (by_id IN ${follows} OR to_id IN ${follows})`, [viewer.id, viewer.id]);
}

/** GET /v1/feed/tag/:tag */
export async function feedTag(request, env, tag, url) {
  const viewer = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.live_at FROM track_tags g JOIN tracks t ON t.id = g.track_id JOIN users u ON u.id = t.user_id
      WHERE g.tag = ? AND ${LIVE} ${kinds(url)} AND t.live_at < ? ${hiddenFromSql('t.user_id')} ORDER BY t.live_at DESC LIMIT ${PAGE}`,
  ).bind(tag.toLowerCase().replace(/^#/, ''), cursor(url), viewer.id, viewer.id).all()).results;
  return json({ tracks: await trackViews(env, rows.map((r) => r.id), viewer.id), next: rows.length === PAGE ? rows[PAGE - 1].live_at : null });
}

/** GET /v1/feed/featured: what the team picked, newest pick first. */
export async function feedFeatured(request, env, url) {
  const viewer = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT t.id, t.featured_at live_at FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE} AND t.featured_at IS NOT NULL AND t.featured_at < ? ${hiddenFromSql('t.user_id')} ORDER BY t.featured_at DESC LIMIT ${PAGE}`,
  ).bind(cursor(url), viewer.id, viewer.id).all()).results;
  return json({ tracks: await trackViews(env, rows.map((r) => r.id), viewer.id), next: rows.length === PAGE ? rows[PAGE - 1].live_at : null });
}

/** How hot an organic track is: judged rating, judged reach, organic plays and likes, cooling with age. */
export function hotScore({ rating, weight = 0, judged, plays, likes, ageHours }) {
  const { coolHours, coolPower, sureAt } = RULES.hot;
  // One judge's ten is a start and no verdict: it takes a few before a rating says all it says.
  const r = rating === null ? 5 : (rating * weight + 5 * sureAt) / (weight + sureAt);
  return (r * Math.log2(4 + judged) / 2 + 0.5 * Math.log2(1 + plays) + 0.5 * Math.log2(1 + likes)) / (1 + (Math.max(0, ageHours) / coolHours) ** coolPower);
}

/** Songs that are as good as level take turns: a little up or down, another way every few hours and the same for everyone. */
export function turn(id, t) {
  const round = Math.floor(t / (RULES.hot.turnHours * HOUR));
  let h = 2166136261;
  for (const c of `${id}:${round}`) h = Math.imul(h ^ c.charCodeAt(0), 16777619);
  h ^= h >>> 15; h = Math.imul(h, 2246822507); h ^= h >>> 13;
  return 1 + RULES.hot.turnBy * (2 * ((h >>> 0) / 4294967296) - 1);
}

/** The slot layout: every 5th slot may be a boost, every 4th a fresh pushed track. */
export function interleave(organic, pushed, boosted, length) {
  const out = [];
  const seen = new Set();
  // A boosted track sits only in boost slots, a pushed one in fresh slots. When
  // there are too few songs for a boost slot to come up, it keeps its own place.
  const others = new Set([...organic, ...pushed]);
  for (const id of boosted) others.delete(id);
  boosted = boosted.slice(0, Math.floor(others.size / (RULES.boostEvery - 1)));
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

/** The turn in Hot that a song featured at [since] has at [t]: when it began, or null between two. */
export function featuredTurn(since, t) {
  const gap = RULES.featuredHot.gapHours * HOUR;
  let start = since;
  for (let a = 1, b = 2; start + a * gap <= t; [a, b] = [b, a + b]) start += a * gap;
  return start <= t && t < start + RULES.featuredHot.hours * HOUR ? start : null;
}

/** Everything that could be in Hot right now, ranked for everyone and kept two minutes. */
async function hotLine(env) {
  return cached(env, 'hot', RULES.hotCacheMs, async () => {
    const t = now(env);
    const [songs, pushed, boosted, picked] = (await env.DB.batch([
      env.DB.prepare(
        `SELECT t.id, t.user_id, t.live_at, t.rate_sw sw, t.rate_w w, t.judged_count - t.feedback_n judged_count, t.plays_n - t.boost_plays_n plays, t.likes_n FROM tracks t JOIN users u ON u.id = t.user_id
          WHERE ${LIVE} AND t.kind = 'song' AND t.live_at >= ? ORDER BY t.live_at DESC LIMIT 500`,
      ).bind(t - RULES.hotWindowDays * DAY),
      env.DB.prepare(
        `SELECT t.id, t.user_id, MAX(p.crew) crew, MAX(p.starts_at) at FROM (
            SELECT track_id, starts_at, 0 crew FROM pushes WHERE starts_at <= ?1 AND ends_at > ?1
            UNION ALL SELECT track_id, starts_at, 1 FROM crew_pushes WHERE starts_at <= ?1 AND ends_at > ?1
            UNION ALL SELECT track_id, starts_at, 0 FROM member_pushes WHERE starts_at <= ?1 AND ends_at > ?1
          ) p JOIN tracks t ON t.id = p.track_id JOIN users u ON u.id = t.user_id WHERE ${LIVE} GROUP BY t.id ORDER BY MAX(p.starts_at) DESC`,
      ).bind(t),
      env.DB.prepare(
        `SELECT t.id, t.user_id FROM (
            SELECT track_id, starts_at FROM boosts WHERE starts_at <= ?1 AND ends_at > ?1
            UNION ALL SELECT track_id, starts_at FROM credit_pushes WHERE starts_at <= ?1 AND ends_at > ?1
          ) b JOIN tracks t ON t.id = b.track_id JOIN users u ON u.id = t.user_id WHERE ${LIVE} GROUP BY t.id ORDER BY MAX(b.starts_at) DESC`,
      ).bind(t),
      env.DB.prepare(`SELECT t.id, t.user_id, t.featured_at FROM tracks t JOIN users u ON u.id = t.user_id WHERE ${LIVE} AND t.kind = 'song' AND t.featured_at IS NOT NULL`),
    ])).map((r) => r.results);
    // The team's picks whose turn it is stand with the songs that were sent, newest turn first.
    const sent = new Set(pushed.map((c) => c.id));
    const turns = picked.map((c) => ({ id: c.id, user_id: c.user_id, at: featuredTurn(c.featured_at, t), pick: 1 })).filter((c) => c.at !== null && !sent.has(c.id));
    const fresh = [...pushed, ...turns].sort((a, b) => b.at - a.at);
    // Nobody can find a song that starts at the bottom. Its artist's newest, and after the ones somebody sent.
    const had = new Set(fresh.map((c) => c.id)), by = new Set(fresh.map((c) => c.user_id));
    for (const c of songs) {
      if (t - c.live_at > RULES.hot.newHours * HOUR || c.judged_count >= RULES.hot.newJudged || had.has(c.id) || by.has(c.user_id)) continue;
      by.add(c.user_id);
      fresh.push({ id: c.id, user_id: c.user_id, pick: 1 });
    }
    return {
      organic: songs
        .map((c) => ({ id: c.id, by: c.user_id, s: turn(c.id, t) * hotScore({ rating: c.w ? c.sw / c.w : null, weight: c.w || 0, judged: c.judged_count, plays: c.plays, likes: c.likes_n, ageHours: (t - c.live_at) / HOUR }) }))
        .sort((a, b) => b.s - a.s)
        .slice(0, 300)
        .map((c) => [c.id, c.by, Math.round(c.s * 1e6) / 1e6]),
      pushed: fresh.map((c) => [c.id, c.user_id, c.crew || 0, c.pick || 0]),
      boosted: boosted.map((c) => [c.id, c.user_id]),
    };
  });
}

/** GET /v1/feed/hot?from=0&asof=. What you heard before [asof], which the first page says, moves down. With battles=1 the first page brings the busiest live ones too. */
export async function feedHot(request, env, url) {
  const viewer = await requireUser(request, env);
  const line = await hotLine(env);
  const hidden = await hiddenIds(env, viewer.id);
  const ids = (list) => list.filter((e) => !hidden.has(e[1])).map((e) => e[0]);
  const from = Math.max(0, Math.min(400, Number(url.searchParams.get('from')) || 0));
  const crew = new Set(line.pushed.filter((e) => e[2]).map((e) => e[0]));
  const t = now(env), asof = Number(url.searchParams.get('asof')), at = asof > t - DAY && asof <= t ? asof : t;
  const heard = new Set((await env.DB.prepare(`SELECT DISTINCT track_id FROM plays WHERE user_id = ? AND created_at > ? AND created_at < ?`)
    .bind(viewer.id, at - RULES.hot.heardDays * DAY, at).all()).results.map((r) => r.track_id));
  // One's own songs are no news either.
  const known = (e) => heard.has(e[0]) || e[1] === viewer.id;
  const organic = ids(line.organic.map((e) => [e[0], e[1], e[2] * (known(e) ? RULES.hot.heardFactor : 1)]).sort((a, b) => b[2] - a[2]));
  // A pick that stands high by itself isn't moved down to a fresh place.
  const high = new Set(organic.slice(0, RULES.pushEvery - 1)), pick = new Set(line.pushed.filter((e) => e[3]).map((e) => e[0]));
  const slots = interleave(organic, ids(line.pushed).filter((id) => !(pick.has(id) && high.has(id))), ids(line.boosted), from + 2 * PAGE + 1).slice(from);
  const shown = slots.slice(0, 2 * PAGE);
  const out = {
    tracks: await trackViews(env, shown.map((s) => s.id), viewer.id, {
      slots: Object.fromEntries(shown.map((s) => [s.id, s.slot === 'push' && crew.has(s.id) ? 'crew' : s.slot === 'push' && pick.has(s.id) ? 'organic' : s.slot])),
    }),
    next: slots.length > 2 * PAGE ? from + 2 * PAGE : null,
    asof: at,
  };
  if (!from && url.searchParams.get('battles') === '1') {
    const rows = (await env.DB.prepare(`SELECT * FROM battles WHERE status = 'voting' ORDER BY votes_n DESC, answered_at DESC LIMIT 5`).all()).results;
    out.battles = (await visibleBattles(env, rows, viewer)).slice(0, 3);
  }
  return json(out);
}

const RUNNING = `SELECT user_id, track_id, starts_at, ends_at, 'free' how FROM pushes UNION ALL SELECT user_id, track_id, starts_at, ends_at, 'credits' FROM credit_pushes UNION ALL SELECT user_id, track_id, starts_at, ends_at, 'free' FROM member_pushes`;

/**
 * Whether [user] can send this song: their own, or anybody's that is out for
 * everyone, unless that artist doesn't want it. One artist gets only so many
 * free sends a week from others, or second accounts would fill Hot.
 */
async function sending(env, user, trackId, t) {
  const track = await env.DB.prepare(`SELECT t.*, u.no_sends, u.handle FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${LIVE} AND t.kind = 'song'`).bind(trackId).first();
  if (!track || track.battle_only || (track.user_id !== user.id && (await blockedEither(env, user.id, track.user_id)))) fail(404, 'no_track');
  const mine = track.user_id === user.id;
  const [on, others] = (await env.DB.batch([
    env.DB.prepare(`SELECT ends_at FROM (${RUNNING}) WHERE track_id = ? AND ends_at > ? ORDER BY ends_at DESC LIMIT 1`).bind(trackId, t),
    env.DB.prepare(`SELECT COUNT(*) n FROM (${RUNNING}) p JOIN tracks t ON t.id = p.track_id WHERE t.user_id = ?1 AND p.user_id != ?1 AND p.how = 'free' AND p.starts_at >= ?2`).bind(track.user_id, weekStart(t)),
  ])).map((r) => r.results);
  // Nobody pays for a place that won't come up.
  const line = await hotLine(env), boosted = new Set(line.boosted.map((e) => e[0]));
  const room = line.organic.filter((e) => e[0] !== trackId && !boosted.has(e[0])).length >= (RULES.boostEvery - 1) * (boosted.size + 1);
  return { track, mine, endsAt: on[0]?.ends_at ?? null, room, allowed: mine || !track.no_sends, freeOk: mine || others[0].n < RULES.sentByOthersPerWeek };
}
const sentUp = (env, user, s) => (s.mine ? null : notice(env, { to: s.track.user_id, key: `sentup:${s.track.id}`, kind: 'sentup', actor: user.id, track: s.track.id }));

/** POST /v1/tracks/:id/push {with?: 'credits'}: a day in the Hot feed, for one's own song or somebody else's. */
export async function push(request, env, trackId) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const t = now(env);
  const s = await sending(env, user, trackId, t);
  const ends = t + RULES.pushHours * HOUR;
  if (!s.allowed) fail(403, 'not_wanted', 'This artist would rather send their songs themselves');
  if (s.endsAt) fail(409, 'already_pushed', 'This song is in Hot right now');
  if (b.with === 'credits') {
    const used = (await env.DB.prepare(`SELECT COUNT(*) n FROM credit_pushes WHERE user_id = ? AND starts_at >= ?`).bind(user.id, weekStart(t)).first()).n;
    if (used >= RULES.creditPushesPerWeek) fail(409, 'push_used', `Up to ${RULES.creditPushesPerWeek} sends with credits a week`);
    if (user.credits >= RULES.creditPushCost && !s.room) fail(409, 'hot_small', 'Hot has too few songs for a boost to show right now. Your credits stay');
    await spend(env, user, RULES.creditPushCost, 'spent_push');
    await runAll(env, [
      env.DB.prepare(`INSERT INTO credit_pushes (id, user_id, track_id, starts_at, ends_at) VALUES (?, ?, ?, ?, ?)`).bind(newId('h_'), user.id, trackId, t, ends),
      sentUp(env, user, s),
      forget(env, 'hot'),
    ]);
    return json({ endsAt: ends, credits: user.credits - RULES.creditPushCost }, 201);
  }
  if (!s.freeOk) fail(409, 'enough_others', `Others have sent this artist’s songs ${RULES.sentByOthersPerWeek} times this week. It goes on Monday, or with credits`);
  const week = weekOf(t);
  let r = await env.DB.prepare(
    `INSERT OR IGNORE INTO pushes (user_id, week, track_id, starts_at, ends_at) VALUES (?, ?, ?, ?, ?)`,
  ).bind(user.id, week, trackId, t, ends).run();
  const more = allowance(env, user).sends - RULES.sendsPerWeek;
  if (!r.meta.changes && more > 0) {
    // The next one that is left, counted and taken in one step.
    r = await env.DB.prepare(
      `INSERT OR IGNORE INTO member_pushes (user_id, week, n, track_id, starts_at, ends_at)
       SELECT ?1, ?2, COUNT(*) + 1, ?3, ?4, ?5 FROM member_pushes WHERE user_id = ?1 AND week = ?2 HAVING COUNT(*) < ?6`,
    ).bind(user.id, week, trackId, t, ends, more).run();
  }
  if (!r.meta.changes) fail(409, 'push_used', more > 0 ? 'Your free sends for this week are used; new ones come Monday' : 'Your free push for this week is used; a new one comes Monday');
  await runAll(env, [sentUp(env, user, s), forget(env, 'hot')]);
  return json({ week, endsAt: ends }, 201);
}

export async function pushStatus(request, env, url) {
  const user = await requireUser(request, env);
  const t = now(env);
  const id = url?.searchParams.get('track');
  const song = id ? await sending(env, user, id, t) : null;
  const [free, paid, running, extra] = (await env.DB.batch([
    env.DB.prepare(`SELECT * FROM pushes WHERE user_id = ? AND week = ?`).bind(user.id, weekOf(t)),
    env.DB.prepare(`SELECT COUNT(*) n FROM credit_pushes WHERE user_id = ? AND starts_at >= ?`).bind(user.id, weekStart(t)),
    env.DB.prepare(
      `SELECT track_id, ends_at FROM pushes WHERE user_id = ?1 AND ends_at > ?2 UNION ALL SELECT track_id, ends_at FROM credit_pushes WHERE user_id = ?1 AND ends_at > ?2
       UNION ALL SELECT track_id, ends_at FROM member_pushes WHERE user_id = ?1 AND ends_at > ?2`,
    ).bind(user.id, t),
    env.DB.prepare(`SELECT COUNT(*) n FROM member_pushes WHERE user_id = ? AND week = ?`).bind(user.id, weekOf(t)),
  ])).map((r) => r.results);
  const p = free[0];
  const { sends } = allowance(env, user);
  // The first is everyone's; what comes after it is a member's.
  const freeLeft = (p ? 0 : RULES.sendsPerWeek) + Math.max(0, sends - RULES.sendsPerWeek - extra[0].n);
  return json({
    available: freeLeft > 0,
    freeLeft, freeEach: sends, memberEach: RULES.member.sendsPerWeek,
    trackId: p?.track_id ?? null,
    endsAt: p?.ends_at ?? null,
    nextAt: weekStart(t) + 7 * DAY,
    hours: RULES.pushHours,
    credits: user.credits,
    creditCost: RULES.creditPushCost,
    creditPushesLeft: Math.max(0, RULES.creditPushesPerWeek - paid[0].n),
    running: running.map((r) => ({ trackId: r.track_id, endsAt: r.ends_at })),
    song: song && { mine: song.mine, title: song.track.title, artist: song.track.handle, endsAt: song.endsAt, allowed: song.allowed, freeOk: song.freeOk, room: song.room },
  });
}
