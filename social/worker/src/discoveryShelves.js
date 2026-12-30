// Discover rotates the team's introductions separately from listener picks.
import { cached, DAY, HOUR } from './util.js';
import { hiddenFromSql } from './graph.js';
import { trackViews } from './views.js';
import { RULES } from './rules.js';

const LIVE = `FROM tracks t JOIN users u ON u.id = t.user_id
  WHERE t.status = 'live' AND t.kind = 'song' AND t.battle_only = 0
    AND t.is_calibration = 0 AND u.banned = 0 AND u.deleted = 0`;

// Only a listener's first organic play on each day qualifies. One person
// can supply at most one finish, one return visit and one like per song.
async function candidates(env, at) {
  return cached(env, 'discovery-shelves', RULES.hotCacheMs, async () => {
    const rows = await env.DB.prepare(`
      WITH recent AS (
        SELECT t.id, t.user_id, u.followers_n ${LIVE} AND t.live_at >= ?1
      ), listeners AS (
        SELECT p.track_id, p.user_id, MAX(p.finished) finished, COUNT(*) > 1 returned,
          EXISTS(SELECT 1 FROM likes l WHERE l.track_id = p.track_id AND l.user_id = p.user_id) liked
        FROM recent s JOIN plays p ON p.track_id = s.id AND p.source = 'organic' AND p.user_id <> s.user_id
        JOIN users v ON v.id = p.user_id AND v.deleted = 0 AND v.banned = 0
        WHERE NOT EXISTS (SELECT 1 FROM track_feats f WHERE f.track_id = p.track_id AND f.user_id = p.user_id)
        GROUP BY p.track_id, p.user_id
      ), totals AS (
        SELECT s.id, s.user_id, s.followers_n, COUNT(l.user_id) ears,
          SUM(2 * l.finished + 2 * l.returned + l.liked) * 1.0 / (COUNT(l.user_id) + 5) score
        FROM recent s LEFT JOIN listeners l ON l.track_id = s.id GROUP BY s.id
      ), pool AS (
        SELECT id, 'emerging' shelf, score priority,
          ROW_NUMBER() OVER (PARTITION BY user_id ORDER BY score DESC, id) choice
        FROM totals WHERE ears >= 3 AND score > 0 AND followers_n < 500
        UNION ALL
        SELECT id, 'first' shelf, -ears priority,
          ROW_NUMBER() OVER (PARTITION BY user_id ORDER BY ears, RANDOM()) choice
        FROM totals WHERE ears < ?2
      ), lineup AS (
        SELECT id, shelf, ROW_NUMBER() OVER (PARTITION BY shelf ORDER BY priority DESC, RANDOM()) position
        FROM pool WHERE choice = 1
      )
      SELECT id, shelf FROM lineup WHERE position <= 80 ORDER BY position
    `).bind(at - 30 * DAY, RULES.guaranteedListens).all();
    return rows.results;
  });
}

export async function discoveryShelves(env, viewer, at) {
  const pool = await candidates(env, at);
  // Recheck visibility, blocks and credits on every request, including cache hits.
  const eligible = `${LIVE} AND t.user_id <> ?1 ${hiddenFromSql('t.user_id').replaceAll('?', '?1')}
    AND NOT EXISTS (SELECT 1 FROM track_feats f WHERE f.track_id = t.id AND f.user_id = ?1)`;
  const [editorial, available] = await env.DB.batch([
    env.DB.prepare(`SELECT s.track_id id, s.artist_id user_id, s.note, s.ends_at
      FROM artist_spotlights s JOIN (SELECT t.id, t.user_id ${eligible}) a ON a.id = s.track_id AND a.user_id = s.artist_id
      WHERE s.starts_at <= ?2 AND s.ends_at > ?2 ORDER BY s.starts_at, s.artist_id`).bind(viewer, at),
    env.DB.prepare(`SELECT t.id, t.user_id, EXISTS(SELECT 1 FROM plays WHERE track_id = t.id AND user_id = ?1) heard
      ${eligible} AND t.id IN (SELECT value FROM json_each(?2))`).bind(viewer, JSON.stringify(pool.map((x) => x.id))),
  ]);
  const all = editorial.results;
  const offset = Math.floor(at / HOUR) % Math.max(1, all.length);
  const picks = all.slice(offset).concat(all.slice(0, offset)).slice(0, 8);
  const used = new Set();
  const songs = new Map(available.results.map((x) => [x.id, x]));
  const choose = (shelf) => {
    const ids = [];
    for (const x of pool) {
      const song = songs.get(x.id);
      if (x.shelf !== shelf || !song || used.has(song.user_id) || (shelf === 'first' && song.heard)) continue;
      used.add(song.user_id);
      ids.push(song.id);
      if (ids.length === 12) break;
    }
    return ids;
  };
  const emerging = choose('emerging');
  const first = choose('first');
  const tracks = await trackViews(env, [...picks.map((x) => x.id), ...first, ...emerging], viewer);
  const byId = new Map(tracks.map((x) => [x.id, x]));
  return {
    spotlights: picks.filter((x) => byId.has(x.id)).map((x) => ({ track: { ...byId.get(x.id), slot: 'spotlight', boosted: false }, note: x.note, endsAt: x.ends_at })),
    firstListen: first.map((id) => byId.get(id)).filter(Boolean),
    emerging: emerging.map((id) => byId.get(id)).filter(Boolean),
  };
}
