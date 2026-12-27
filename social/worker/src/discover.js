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
import { closest, much } from './find.js';
import { kindsOf } from './kinds.js';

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
                (SELECT COUNT(*) FROM battles WHERE status = 'voting') battles, (SELECT COUNT(*) FROM battles WHERE status = 'open' AND direct = 0) calls, (SELECT COUNT(*) FROM cyphers WHERE status = 'open' AND anyone = 1 AND closes_at > ${Math.floor(t)}) cyphers, (SELECT COUNT(*) FROM shared_songs WHERE status = 'open' AND anyone = 1) shared,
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

// Everything that could be meant is read in its shortest form and compared
// here (find.js), because a database only finds what is spelled right. What
// has the words in it as typed comes first, then the best known, so the limit
// cuts off nothing anybody would look for while the town is this size.
const MOST = 4000;
const first = (cols) => cols.map((c) => `instr(lower(${c}), ?2) > 0`).join(' OR ');
const names = (r, p, weight) => [[r[`${p}handle`], weight], [r[`${p}name`], weight]];

/** For each kind: what is read ([sql], with ?1 the viewer and ?2 the text), what of it is compared, what decides between equals, and how the hits are shown. */
const FIND = {
  artists: {
    sql: `SELECT u.id, u.handle, u.display_name name, u.followers_n, u.verified, u.last_active, u.hide_online, EXISTS(SELECT 1 FROM follows WHERE follower_id = ?1 AND followee_id = u.id) known
            FROM users u WHERE u.banned = 0 HIDDEN(u.id) ORDER BY (${first(['u.handle', 'u.display_name'])}) DESC, u.followers_n DESC LIMIT ${MOST}`,
    fields: (r) => names(r, '', 1),
    liked: (r) => much(r.followers_n) * 0.4 + r.known * 0.5 + r.verified * 0.1,
    show: async (env, rows, viewer) => {
      if (!rows.length) return [];
      const people = (await env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (${rows.map(() => '?').join(', ')})`).bind(...rows.map((r) => r.id)).all()).results;
      const fresh = now(env) - RULES.onlineMs, by = new Map(rows.map((r) => [r.id, r]));
      return (await withFollowing(env, rows.map((r) => people.find((p) => p.u_id === r.id)).filter(Boolean), viewer.id))
        .map((p) => ({ ...p, followers: by.get(p.id).followers_n, online: !by.get(p.id).hide_online && by.get(p.id).last_active > fresh }));
    },
  },
  songs: {
    // A line somebody remembers finds its song too, as it was typed.
    sql: `SELECT t.id, t.title, t.genre, t.sound_tags, t.writing_tags, t.guests, t.plays_n, t.featured_at, u.handle, u.display_name name,
             (length(?2) >= 10 AND instr(?2, ' ') > 0 AND instr(replace(lower(t.lyrics), char(8217), char(39)), ?2) > 0) sung,
             (SELECT group_concat(tag, ' ') FROM track_tags WHERE track_id = t.id) tags,
             (SELECT group_concat(f.handle || ' ' || f.display_name, '|') FROM track_feats x JOIN users f ON f.id = x.user_id AND f.banned = 0 WHERE x.track_id = t.id) feats
            FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0 HIDDEN(t.user_id)
            ORDER BY (${first(['t.title', 'u.handle', 'u.display_name'])}) DESC, t.plays_n DESC, t.live_at DESC LIMIT ${MOST}`,
    fields: (r) => [[r.title, 1], ...names(r, '', 0.88), ...(r.feats || '').split('|').map((f) => [f, 0.84]), ...(r.guests ? JSON.parse(r.guests) : []).map((g) => [g, 0.84]), ...(r.tags || '').split(' ').map((g) => [g, 0.86]), ...Object.values(kindsOf(r)).flat().map((k) => [k, 0.8])],
    tag: (r, tag) => (r.tags || '').split(' ').includes(tag),
    also: (r) => r.sung,
    liked: (r) => much(r.plays_n) * 0.8 + (r.featured_at ? 0.2 : 0),
    show: (env, rows, viewer) => trackViews(env, rows.map((r) => r.id), viewer.id),
  },
  battles: {
    sql: `SELECT b.*, x.handle x_handle, x.display_name x_name, y.handle y_handle, y.display_name y_name, t.title t_title, s.title s_title
            FROM battles b JOIN users x ON x.id = b.by_id JOIN users y ON y.id = b.to_id JOIN tracks t ON t.id = b.by_track LEFT JOIN tracks s ON s.id = b.to_track
           WHERE b.status IN ('voting', 'done') AND ?1 = ?1 ORDER BY (${first(['b.title', 'x.handle', 'x.display_name', 'y.handle', 'y.display_name', 't.title'])}) DESC, b.answered_at DESC LIMIT ${MOST}`,
    fields: (r) => [[r.title, 1], ...names(r, 'x_', 0.96), ...names(r, 'y_', 0.96), [r.t_title, 0.94], [r.s_title, 0.94]],
    liked: (r) => (r.status === 'voting' ? 0.6 : 0) + much(r.votes_n) * 0.4,
    show: (env, rows, viewer) => visibleBattles(env, rows, viewer),
  },
  beats: {
    sql: `SELECT b.id, b.title, b.genre, b.uses_n, u.handle, u.display_name name FROM beats b JOIN users u ON u.id = b.user_id AND u.banned = 0 WHERE b.status = 'live' HIDDEN(b.user_id)
           ORDER BY (${first(['b.title', 'u.handle', 'u.display_name'])}) DESC, b.uses_n DESC, b.live_at DESC LIMIT ${MOST}`,
    fields: (r) => [[r.title, 1], ...names(r, '', 0.88), [r.genre, 0.86]],
    liked: (r) => much(r.uses_n),
    show: (env, rows, viewer) => beatViews(env, rows.map((r) => r.id), viewer.id),
  },
  crews: {
    sql: `SELECT name, slug, picture, about, hiring, members_n FROM crews WHERE status = 'live' AND ?1 = ?1 ORDER BY (${first(['name', 'about'])}) DESC, members_n DESC LIMIT ${MOST}`,
    fields: (r) => [[r.name, 1], [r.slug, 0.96], [r.about, 0.7]],
    liked: (r) => much(r.members_n),
    show: (env, rows) => rows.map((r) => ({ name: r.name, slug: r.slug, picture: imagePath(r.picture), about: r.about, hiring: !!r.hiring, members: r.members_n })),
  },
  playlists: {
    sql: `SELECT p.id, p.title, p.about, p.official, u.handle, u.display_name name FROM playlists p JOIN users u ON u.id = p.user_id WHERE p.status = 'live' AND p.open = 1 AND p.songs_n > 0 HIDDEN(p.user_id)
           ORDER BY (${first(['p.title'])}) DESC, p.official DESC, p.updated_at DESC LIMIT ${MOST}`,
    fields: (r) => [[r.title, 1], ...(r.official ? [] : names(r, '', 0.84)), [r.about, 0.66]],
    liked: (r) => r.official,
    show: (env, rows, viewer) => playlistViews(env, rows.map((r) => r.id), viewer.id),
  },
};
for (const k of Object.values(FIND)) k.sql = k.sql.replace(/HIDDEN\(([\w.]+)\)/, (_, col) => hiddenFromSql(col).replaceAll('?', '?1'));

/** What goes with [text], [n] of each of [kinds], best first. */
async function findIn(env, kinds, text, viewer, n) {
  const typed = text.trim().toLowerCase().replace(/’/g, "'"), tag = /^#[\p{L}\p{N}_]+$/u.test(typed) ? typed.slice(1) : null, q = typed.replace(/^[@#]+/, '');
  const out = Object.fromEntries(kinds.map((k) => [k, []]));
  if (!q) return out;
  const rows = await env.DB.batch(kinds.map((k) => env.DB.prepare(FIND[k].sql).bind(viewer.id, q)));
  await Promise.all(kinds.map(async (k, i) => {
    const F = FIND[k], all = rows[i].results, tagged = tag && F.tag ? all.filter((r) => F.tag(r, tag)) : [];
    // As it was typed, with its capitals: "SonOfTheSouth" is four words.
    const hits = tagged.length ? tagged : closest(text.trim().replace(/^[@#]+/, ''), all, F.fields, F.liked);
    if (F.also) for (const r of all) if (F.also(r) && !hits.includes(r)) hits.push(r);
    out[k] = await F.show(env, hits.slice(0, n), viewer);
  }));
  return out;
}

/** GET /v1/search?q=&in=artists|songs|battles|beats|crews|playlists ; without "in", a few of each. */
export async function search(request, env, url) {
  const viewer = await requireUser(request, env);
  const only = url.searchParams.get('in');
  if (only && !FIND[only]) fail(400, 'bad_field');
  return json(await findIn(env, only ? [only] : Object.keys(FIND), (url.searchParams.get('q') || '').slice(0, 60), viewer, only ? 40 : 6));
}

/** GET /v1/users?q= : as the first version of the app searched, by name. */
export async function searchUsers(request, env, url) {
  const viewer = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').trim().slice(0, 60);
  return json({ users: q.replace(/^@/, '').length < 2 ? [] : (await findIn(env, ['artists'], q, viewer, 20)).artists });
}

/** GET /v1/suggest?q=ka : handles that start like that, people you know first; where nobody's does, whoever comes closest. */
export async function suggest(request, env, url) {
  const viewer = await requireUser(request, env);
  const q = (url.searchParams.get('q') || '').replace(/^@/, '').toLowerCase();
  if (!/^[a-z0-9_]{1,20}$/.test(q)) return json({ users: [] });
  // A range on the handle's own index instead of looking at every account.
  const rows = (await env.DB.prepare(
    `SELECT ${personCols('u', 'u')} FROM users u WHERE u.handle >= ?2 AND u.handle < ?3 AND u.banned = 0 AND u.id != ?1 ${hiddenFromSql('u.id').replaceAll('?', '?1')}
      ORDER BY EXISTS(SELECT 1 FROM follows WHERE follower_id = ?1 AND followee_id = u.id) DESC, u.followers_n DESC LIMIT 8`,
  ).bind(viewer.id, q, `${q.slice(0, -1)}${String.fromCharCode(q.charCodeAt(q.length - 1) + 1)}`).all()).results;
  const users = rows.map((r) => person(r, 'u'));
  if (!users.length && q.length > 2) for (const p of (await findIn(env, ['artists'], q, viewer, 6)).artists) {
    if (p.id !== viewer.id) users.push({ id: p.id, handle: p.handle, displayName: p.displayName, avatar: p.avatar, verified: p.verified, rookie: p.rookie, member: p.member });
  }
  return json({ users });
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

