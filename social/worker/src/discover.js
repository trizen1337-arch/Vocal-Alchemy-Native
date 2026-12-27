// Discover: one page that says what is going on, search over everything,
// handles to finish an @mention with, and the team's news.

import { fail, json, body, now, newId, str, weekOf, weekStart, cached, DAY } from './util.js';
import { requireUser, requireAdmin } from './auth.js';
import { logged } from './team.js';
import { RULES } from './rules.js';
import { trackViews, beatViews, person, personCols, imagePath } from './views.js';
import { hiddenIds, hiddenFromSql, withFollowing } from './graph.js';
import { playlistViews } from './playlists.js';
import { visibleBattles } from './battles.js';
import { beatOfDay } from './beats.js';
import { discoveryShelves } from './discoveryShelves.js';
import { ranking } from './top.js';
import { contestView } from './contests.js';
import { setPicture, dropPicture } from './media.js';

/** GET /v1/discover: the same picks for everyone, looked up once every few minutes, then dressed for the viewer. */
export async function discover(request, env) {
  const viewer = await requireUser(request, env);
  const t = now(env);
  const picks = await cached(env, 'discover', RULES.hotCacheMs * 2, async () => {
    const live = `t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0`;
    const [featured, official, open, artists, tags, contests, battles, counts] = (await env.DB.batch([
      env.DB.prepare(`SELECT t.id, t.user_id FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.featured_at IS NOT NULL AND ${live} ORDER BY t.featured_at DESC LIMIT 12`),
      env.DB.prepare(`SELECT id FROM playlists WHERE status = 'live' AND official = 1 AND open = 1 AND songs_n > 0 ORDER BY updated_at DESC LIMIT 12`),
      env.DB.prepare(`SELECT p.id, p.user_id FROM playlists p JOIN users u ON u.id = p.user_id AND u.banned = 0 WHERE p.status = 'live' AND p.official = 0 AND p.open = 1 AND p.songs_n >= 3 ORDER BY p.updated_at DESC LIMIT 12`),
      env.DB.prepare(`SELECT id FROM users WHERE banned = 0 AND (verified = 1 OR crowns > 0) ORDER BY verified DESC, crowns DESC, followers_n DESC LIMIT 12`),
      env.DB.prepare(
        `SELECT g.tag, COUNT(*) n FROM track_tags g JOIN tracks t ON t.id = g.track_id AND t.status = 'live' WHERE g.created_at > ? GROUP BY g.tag ORDER BY n DESC, g.tag LIMIT 12`,
      ).bind(t - 30 * DAY),
      env.DB.prepare(`SELECT c.*, (SELECT COUNT(*) FROM tracks x WHERE x.contest_id = c.id AND x.status = 'live') entries FROM contests c WHERE c.status = 'live' AND c.ends_at > ? ORDER BY c.starts_at LIMIT 5`).bind(t),
      env.DB.prepare(`SELECT id FROM battles WHERE status = 'voting' ORDER BY votes_n DESC, answered_at DESC LIMIT 6`),
      env.DB.prepare(
        `SELECT (SELECT COUNT(*) FROM users WHERE last_active > ?1 AND hide_online = 0 AND banned = 0) online,
                (SELECT COUNT(*) FROM battles WHERE status = 'voting') battles, (SELECT COUNT(*) FROM battles WHERE status = 'open' AND direct = 0) calls,
                (SELECT COUNT(*) FROM beats WHERE status = 'live') beats, (SELECT COUNT(*) FROM crews WHERE status = 'live') crews`,
      ).bind(t - RULES.onlineMs),
    ])).map((r) => r.results);
    return {
      featured: featured.map((r) => [r.id, r.user_id]), official: official.map((r) => r.id), open: open.map((r) => [r.id, r.user_id]), artists: artists.map((r) => r.id),
      tags: tags.map((r) => ({ tag: r.tag, songs: r.n })), contests, battles: battles.map((r) => r.id), counts: counts[0],
    };
  });
  const hidden = await hiddenIds(env, viewer.id);
  const seen = (list) => list.filter(([, by]) => !hidden.has(by)).map(([id]) => id);
  const songs = await ranking(env, 'songs', weekOf(t));
  const crews = await ranking(env, 'crews', weekOf(t));
  const day = await beatOfDay(env);
  const people = picks.artists.filter((id) => !hidden.has(id));
  const rows = people.length
    ? (await env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (${people.map(() => '?').join(', ')})`).bind(...people).all()).results : [];
  const crew = crews[0] ? await env.DB.prepare(`SELECT name, slug, picture FROM crews WHERE id = ?`).bind(crews[0].id).first() : null;
  const battles = picks.battles.length
    ? (await env.DB.prepare(`SELECT * FROM battles WHERE id IN (${picks.battles.map(() => '?').join(', ')}) ORDER BY votes_n DESC`).bind(...picks.battles).all()).results : [];
  return json({
    ...await discoveryShelves(env, viewer.id, t),
    contests: picks.contests.map((c) => contestView(c, t)),
    beatDay: day ? (await beatViews(env, [day.beatId], viewer.id))[0] : null,
    clash: { endsAt: weekStart(t) + 7 * DAY, leader: crew ? { name: crew.name, slug: crew.slug, picture: imagePath(crew.picture), points: Math.round(crews[0].s) } : null, crews: crews.length },
    top: await trackViews(env, songs.filter((s) => !hidden.has(s.by)).slice(0, 5).map((s) => s.id), viewer.id),
    battles: (await visibleBattles(env, battles, viewer)).slice(0, 4),
    featured: await trackViews(env, seen(picks.featured), viewer.id),
    playlists: await playlistViews(env, picks.official, viewer.id),
    artistPlaylists: await playlistViews(env, seen(picks.open), viewer.id),
    artists: await withFollowing(env, people.map((id) => rows.find((r) => r.u_id === id)).filter(Boolean), viewer.id),
    tags: picks.tags,
    counts: picks.counts,
  });
}

// Search -------------------------------------------------------------------

const has = (cols) => `(${cols.map((c) => `instr(lower(${c}), ?2) > 0`).join(' OR ')})`;

const FIND = {
  artists: async (env, q, viewer, n) => {
    const rows = (await env.DB.prepare(
      `SELECT ${personCols('u', 'u')}, u.followers_n, u.last_active, u.hide_online FROM users u WHERE u.banned = 0 AND ${has(['u.handle', 'u.display_name'])} ${hiddenFromSql('u.id').replaceAll('?', '?1')}
        ORDER BY lower(u.handle) = ?2 DESC, instr(lower(u.handle), ?2) = 1 DESC, u.followers_n DESC LIMIT ${n}`,
    ).bind(viewer.id, q).all()).results;
    const fresh = now(env) - RULES.onlineMs;
    return (await withFollowing(env, rows, viewer.id)).map((p, i) => ({ ...p, followers: rows[i].followers_n, online: !rows[i].hide_online && rows[i].last_active > fresh }));
  },
  songs: async (env, q, viewer, n) => trackViews(env, (await env.DB.prepare(
    `SELECT t.id FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0
        AND (${has(['t.title', 'u.handle', 'u.display_name'])} OR t.id IN (SELECT track_id FROM track_tags WHERE tag = ?2)) ${hiddenFromSql('t.user_id').replaceAll('?', '?1')}
      ORDER BY instr(lower(t.title), ?2) = 1 DESC, t.plays_n DESC, t.live_at DESC LIMIT ${n}`,
  ).bind(viewer.id, q).all()).results.map((r) => r.id), viewer.id),
  battles: async (env, q, viewer, n) => visibleBattles(env, (await env.DB.prepare(
    `SELECT b.* FROM battles b JOIN users x ON x.id = b.by_id JOIN users y ON y.id = b.to_id JOIN tracks t ON t.id = b.by_track WHERE b.status IN ('voting', 'done') AND ?1 = ?1
        AND ${has(['b.title', 'x.handle', 'x.display_name', 'y.handle', 'y.display_name', 't.title'])} ORDER BY b.answered_at DESC LIMIT ${n}`,
  ).bind(viewer.id, q).all()).results, viewer),
  beats: async (env, q, viewer, n) => beatViews(env, (await env.DB.prepare(
    `SELECT b.id FROM beats b JOIN users u ON u.id = b.user_id AND u.banned = 0 WHERE b.status = 'live' AND (${has(['b.title', 'u.handle', 'u.display_name'])} OR b.genre = ?2) ${hiddenFromSql('b.user_id').replaceAll('?', '?1')}
      ORDER BY b.uses_n DESC, b.live_at DESC LIMIT ${n}`,
  ).bind(viewer.id, q).all()).results.map((r) => r.id), viewer.id),
  crews: async (env, q, viewer, n) => (await env.DB.prepare(
    `SELECT name, slug, picture, about, hiring, members_n FROM crews WHERE status = 'live' AND ?1 = ?1 AND ${has(['name', 'about'])} ORDER BY members_n DESC LIMIT ${n}`,
  ).bind(viewer.id, q).all()).results.map((r) => ({ name: r.name, slug: r.slug, picture: imagePath(r.picture), about: r.about, hiring: !!r.hiring, members: r.members_n })),
  playlists: async (env, q, viewer, n) => playlistViews(env, (await env.DB.prepare(
    `SELECT p.id FROM playlists p WHERE p.status = 'live' AND p.open = 1 AND p.songs_n > 0 AND ${has(['p.title'])} ${hiddenFromSql('p.user_id').replaceAll('?', '?1')} ORDER BY p.official DESC, p.updated_at DESC LIMIT ${n}`,
  ).bind(viewer.id, q).all()).results.map((r) => r.id), viewer.id),
};

/** GET /v1/search?q=&in=artists|songs|battles|beats|crews|playlists ; without "in", a few of each. */
export async function search(request, env, url) {
  const viewer = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').trim().toLowerCase().replace(/^[@#]/, '').slice(0, 60);
  const only = url.searchParams.get('in');
  if (only && !FIND[only]) fail(400, 'bad_field');
  const kinds = only ? [only] : Object.keys(FIND);
  const out = Object.fromEntries(kinds.map((k) => [k, []]));
  if (q.length < 1) return json(out);
  for (const k of kinds) out[k] = await FIND[k](env, q, viewer, only ? 40 : 6);
  return json(out);
}

/** GET /v1/users?q= : as the first version of the app searched, by name. */
export async function searchUsers(request, env, url) {
  const viewer = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').trim().toLowerCase().replace(/^@/, '').slice(0, 60);
  return json({ users: q.length < 2 ? [] : await FIND.artists(env, q, viewer, 20) });
}

/** GET /v1/suggest?q=ka : handles that start like that, people you know first. */
export async function suggest(request, env, url) {
  const viewer = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').replace(/^@/, '').toLowerCase();
  if (!/^[a-z0-9_]{1,20}$/.test(q)) return json({ users: [] });
  // A range on the handle's own index instead of looking at every account.
  const rows = (await env.DB.prepare(
    `SELECT ${personCols('u', 'u')} FROM users u WHERE u.handle >= ?2 AND u.handle < ?3 AND u.banned = 0 AND u.id != ?1 ${hiddenFromSql('u.id').replaceAll('?', '?1')}
      ORDER BY EXISTS(SELECT 1 FROM follows WHERE follower_id = ?1 AND followee_id = u.id) DESC, u.followers_n DESC LIMIT 8`,
  ).bind(viewer.id, q, `${q.slice(0, -1)}${String.fromCharCode(q.charCodeAt(q.length - 1) + 1)}`).all()).results;
  return json({ users: rows.map((r) => person(r, 'u')) });
}

// News ---------------------------------------------------------------------

const newsView = (r) => ({ id: r.id, title: r.title, body: r.body, picture: imagePath(r.picture), target: r.target, pinned: !!r.pinned, at: r.created_at });

/** GET /v1/news?before= ; ?pinned=1 for the one that shows over the feed. */
export async function news(request, env, url) {
  await requireUser(request, env);
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const rows = (await env.DB.prepare(
    url.searchParams.get('pinned') === '1'
      ? `SELECT * FROM news WHERE status = 'live' AND pinned = 1 AND created_at < ? ORDER BY created_at DESC LIMIT 1`
      : `SELECT * FROM news WHERE status = 'live' AND created_at < ? ORDER BY created_at DESC LIMIT 20`,
  ).bind(before).all()).results;
  return json({ news: rows.map(newsView), next: rows.length === 20 ? rows[19].created_at : null });
}

/** POST /v1/admin/news {title, body?, target?, pinned?} */
export async function postNews(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  const id = newId('y_');
  const target = /^(contest|battle|track|playlist|crew):[\w-]+$|^(beatday|clash|judge|top)$/.test(b.target || '') ? b.target : '';
  await env.DB.batch([
    ...(b.pinned === true ? [env.DB.prepare(`UPDATE news SET pinned = 0`)] : []),
    env.DB.prepare(`INSERT INTO news (id, user_id, title, body, target, pinned, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, admin.id, str(b.title, { min: 2, max: 80, name: 'title' }), b.body ? str(b.body, { max: 2000, name: 'text' }) : '', target, b.pinned === true ? 1 : 0, now(env)),
    logged(env, admin, 'news', 'news', id),
  ]);
  return json({ id }, 201);
}

async function newsRow(env, id) {
  return (await env.DB.prepare(`SELECT * FROM news WHERE id = ? AND status = 'live'`).bind(id).first()) || fail(404, 'no_news');
}

export async function newsPicture(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const n = await newsRow(env, id);
  const picture = await setPicture(request, env, admin, { kind: 'news', table: 'news', column: 'picture', id, old: n.picture, on: true });
  return json({ news: newsView({ ...n, picture }) });
}

export async function deleteNews(request, env, id) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const n = await newsRow(env, id);
  await dropPicture(env, n.picture);
  await env.DB.batch([env.DB.prepare(`UPDATE news SET status = 'removed', picture = NULL WHERE id = ?`).bind(id), logged(env, admin, 'unnews', 'news', id)]);
  return json({ ok: true });
}

