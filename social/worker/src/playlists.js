// Playlists: songs kept together, shown to everyone or only to yourself. The
// team's own ones are marked official and lead Discover.

import { fail, json, body, now, newId, str, marks, forget } from './util.js';
import { requireUser, rank } from './auth.js';
import { logged } from './team.js';
import { notice, runAll } from './notices.js';
import { RULES } from './rules.js';
import { trackViews, person, personCols, imagePath, privateImagePath } from './views.js';
import { hiddenFromSql, blockedEither, userByHandle } from './graph.js';
import { setPicture, dropPicture } from './media.js';
import { visibleTrack } from './tracks.js';
import { independentWork, isIndependent, requireIndependent } from './editorialConflicts.js';

/** The team's own playlists belong to the team. Whoever made one and has left it has no say in it any more. */
const MADE_BY_TEAM = `(u.owner = 1 OR (u.role IN ('mod', 'admin') AND u.age_hold = 0))`;
const COLS = `p.*, ${MADE_BY_TEAM} by_team, ${personCols('u', 'u')},
  (SELECT group_concat(cover, ' ') FROM (SELECT t.cover FROM playlist_tracks x JOIN tracks t ON t.id = x.track_id AND t.status = 'live' AND t.cover IS NOT NULL WHERE x.playlist_id = p.id ORDER BY x.position LIMIT 4)) covers`;

const view = (r, viewerId, t) => ({
  id: r.id,
  title: r.title,
  about: r.about,
  cover: r.open ? imagePath(r.cover) : privateImagePath(r.cover),
  covers: r.covers ? r.covers.split(' ').map(imagePath) : [], // for a tile of four when it has no cover of its own
  official: !!r.official,
  open: !!r.open,
  songs: r.songs_n,
  by: person(r, 'u', t),
  yours: r.user_id === viewerId && (!r.official || !!r.by_team),
  updatedAt: r.updated_at,
});

/** The playlists with these [ids], in that order. */
export async function playlistViews(env, ids, viewerId) {
  if (!ids.length) return [];
  const rows = (await env.DB.prepare(`SELECT ${COLS} FROM playlists p JOIN users u ON u.id = p.user_id WHERE p.status = 'live' AND p.id IN (${marks(ids)})`).bind(...ids).all()).results;
  return ids.map((id) => rows.find((r) => r.id === id)).filter(Boolean).map((r) => view(r, viewerId, now(env)));
}

/** A playlist [user] can change: their own, or one of the team's when they're in it. */
async function own(env, user, id, least = 1) {
  const p = await env.DB.prepare(`SELECT * FROM playlists WHERE id = ? AND status = 'live'`).bind(id).first();
  if (!p) fail(404, 'no_playlist');
  const mine = p.user_id === user.id;
  if (p.official ? rank(user) < (mine ? 1 : least) : !mine) fail(403, 'not_yours');
  return p;
}

const one = async (env, id, viewerId) => (await playlistViews(env, [id], viewerId))[0];

/** POST /v1/playlists {title, about?, open?, official?, trackId?} */
export async function createPlaylist(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const title = str(b.title, { min: 1, max: 60, name: 'title' });
  const n = (await env.DB.prepare(`SELECT COUNT(*) n FROM playlists WHERE user_id = ? AND status = 'live'`).bind(user.id).first()).n;
  if (n >= RULES.playlistsPerUser && !rank(user)) fail(409, 'playlist_limit', `Up to ${RULES.playlistsPerUser} playlists`);
  const official = b.official === true && rank(user) > 0;
  if (official && b.trackId) requireIndependent(await isIndependent(env, user, (await visibleTrack(env, String(b.trackId), user)).id));
  const id = newId('l_');
  const t = now(env);
  await env.DB.prepare(`INSERT INTO playlists (id, user_id, title, about, official, open, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`)
    .bind(id, user.id, title, b.about ? str(b.about, { max: 300, name: 'about' }) : '', official ? 1 : 0, b.open === false ? 0 : 1, t, t).run();
  if (official) await runAll(env, [logged(env, user, 'official', 'playlist', id), forget(env, 'discover')]);
  if (b.trackId) await put(env, user, { id, title, official }, String(b.trackId));
  return json({ playlist: await one(env, id, user.id) }, 201);
}

export async function editPlaylist(request, env, id) {
  const user = await requireUser(request, env);
  const p = await own(env, user, id);
  const b = await body(request);
  // A playlist of one's own songs doesn't become one of Deivox's by its maker's hand.
  if (b.official === true && rank(user) && !p.official) {
    requireIndependent(!(await env.DB.prepare(`SELECT 1 FROM playlist_tracks x JOIN tracks t ON t.id = x.track_id
      WHERE x.playlist_id = ?1 AND NOT (${independentWork('t', '?2')}) LIMIT 1`).bind(id, user.id).first()));
  }
  await env.DB.batch([
    env.DB.prepare(`UPDATE playlists SET title = ?, about = ?, open = ?, official = ?, updated_at = ? WHERE id = ?`).bind(
      b.title !== undefined ? str(b.title, { min: 1, max: 60, name: 'title' }) : p.title,
      b.about !== undefined ? str(b.about, { max: 300, name: 'about' }) : p.about,
      b.open !== undefined ? (b.open === true ? 1 : 0) : p.open,
      b.official !== undefined && rank(user) ? (b.official === true ? 1 : 0) : p.official, now(env), id,
    ),
    forget(env, 'discover'),
    ...(b.official !== undefined && rank(user) && !p.official !== !b.official ? [logged(env, user, b.official ? 'official' : 'unofficial', 'playlist', id, { about: p.user_id })] : []),
  ]);
  return json({ playlist: await one(env, id, user.id) });
}

export async function deletePlaylist(request, env, id) {
  const user = await requireUser(request, env);
  const p = await own(env, user, id, 2);
  await dropPicture(env, p.cover);
  await env.DB.batch([
    env.DB.prepare(`UPDATE playlists SET status = 'removed', title = 'Deleted playlist', about = '', cover = NULL WHERE id = ?`).bind(id),
    env.DB.prepare(`DELETE FROM playlist_tracks WHERE playlist_id = ?`).bind(id),
    ...(p.user_id !== user.id ? [logged(env, user, 'remove', 'playlist', id, { about: p.user_id })] : []),
    forget(env, 'discover'),
  ]);
  return json({ ok: true });
}

export async function playlistCover(request, env, id, on) {
  const user = await requireUser(request, env);
  const p = await own(env, user, id);
  await setPicture(request, env, user, { kind: 'playlist', table: 'playlists', column: 'cover', id, old: p.cover, on });
  return json({ playlist: await one(env, id, user.id) });
}

async function put(env, user, { id, title, official }, trackId) {
  const track = await visibleTrack(env, trackId, user);
  if (track.kind !== 'song' || track.status !== 'live') fail(404, 'no_track');
  if (official) requireIndependent(await isIndependent(env, user, trackId));
  const r = await env.DB.prepare(
    `INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position, added_at)
     SELECT ?1, ?2, COALESCE((SELECT MAX(position) FROM playlist_tracks WHERE playlist_id = ?1), 0) + 1, ?3 WHERE (SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id = ?1) < ?4`,
  ).bind(id, trackId, now(env), RULES.playlistMax).run();
  if (!r.meta.changes) return;
  await runAll(env, [
    env.DB.prepare(`UPDATE playlists SET updated_at = ? WHERE id = ?`).bind(now(env), id),
    // One of ours: the artist hears of it, and so does the record.
    official && logged(env, user, 'shelf', 'track', trackId, { note: title }),
    official && track.user_id !== user.id && notice(env, { to: track.user_id, key: `shelf:${id}:${trackId}`, kind: 'shelf', track: trackId, ref: id, body: title }),
  ]);
}

/** PUT or DELETE /v1/playlists/:id/tracks/:track */
export async function playlistTrack(request, env, id, trackId, on) {
  const user = await requireUser(request, env);
  const p = await own(env, user, id);
  if (on) await put(env, user, p, trackId);
  else {
    await runAll(env, [
      env.DB.prepare(`DELETE FROM playlist_tracks WHERE playlist_id = ? AND track_id = ?`).bind(id, trackId),
      p.official && logged(env, user, 'unshelf', 'track', trackId, { note: p.title, onlyChanged: true }),
    ]);
  }
  return json({ playlist: await one(env, id, user.id) });
}

/** POST /v1/playlists/:id/order {trackIds}: the whole order, as the app shows it after a drag. */
export async function orderPlaylist(request, env, id) {
  const user = await requireUser(request, env);
  await own(env, user, id);
  const ids = (await body(request)).trackIds;
  if (!Array.isArray(ids) || ids.length > RULES.playlistMax) fail(400, 'bad_field');
  const stmts = ids.map((t, i) => env.DB.prepare(`UPDATE playlist_tracks SET position = ? WHERE playlist_id = ? AND track_id = ?`).bind(i + 1, id, String(t)));
  if (stmts.length) await env.DB.batch(stmts);
  return json({ ok: true });
}

/** GET /v1/playlists/:id */
export async function getPlaylist(request, env, id) {
  const viewer = await requireUser(request, env);
  const p = await one(env, id, viewer.id);
  if (!p || (!p.open && !p.yours) || (await blockedEither(env, viewer.id, p.by.id))) fail(404, 'no_playlist');
  const rows = (await env.DB.prepare(
    `SELECT t.id FROM playlist_tracks x JOIN tracks t ON t.id = x.track_id AND t.status = 'live' JOIN users u ON u.id = t.user_id AND u.banned = 0
      WHERE x.playlist_id = ? ${hiddenFromSql('t.user_id')} ORDER BY x.position LIMIT ${RULES.playlistMax}`,
  ).bind(id, viewer.id, viewer.id).all()).results;
  return json({ playlist: p, tracks: await trackViews(env, rows.map((r) => r.id), viewer.id) });
}

/** GET /v1/me/playlists?track=t_1 : yours, saying which already hold that song. For the team, Deivox's own as well. */
export async function myPlaylists(request, env, url) {
  const user = await requireUser(request, env);
  const list = async (where) => (await env.DB.prepare(
    `SELECT ${COLS}, EXISTS(SELECT 1 FROM playlist_tracks x WHERE x.playlist_id = p.id AND x.track_id = ?1) has FROM playlists p JOIN users u ON u.id = p.user_id
      WHERE ${where} AND p.status = 'live' ORDER BY p.updated_at DESC LIMIT 200`,
  ).bind(url.searchParams.get('track') || '', user.id).all()).results.map((r) => ({ ...view(r, user.id, now(env)), has: !!r.has }));
  return json({ playlists: await list(`p.user_id = ?2 AND (p.official = 0 OR ${MADE_BY_TEAM})`), ...(rank(user) && { official: await list('p.official = 1 AND p.user_id != ?2') }) });
}

export async function userPlaylists(request, env, handle) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle, { young: true });
  if (await blockedEither(env, viewer.id, u.id)) fail(404, 'no_user');
  const rows = (await env.DB.prepare(
    `SELECT ${COLS} FROM playlists p JOIN users u ON u.id = p.user_id WHERE p.user_id = ? AND p.status = 'live' ${u.id === viewer.id ? '' : 'AND p.open = 1 AND p.songs_n > 0'} ORDER BY p.updated_at DESC LIMIT 60`,
  ).bind(u.id).all()).results;
  return json({ playlists: rows.map((r) => view(r, viewer.id, now(env))) });
}

/** GET /v1/playlists?official=1 */
export async function listPlaylists(request, env, url) {
  const viewer = await requireUser(request, env);
  const official = url.searchParams.get('official') === '1';
  const rows = (await env.DB.prepare(
    `SELECT ${COLS} FROM playlists p JOIN users u ON u.id = p.user_id AND u.banned = 0 WHERE p.status = 'live' AND p.open = 1 AND p.songs_n > 0 AND p.official = ? ${hiddenFromSql('p.user_id')} ORDER BY p.updated_at DESC LIMIT 60`,
  ).bind(official ? 1 : 0, viewer.id, viewer.id).all()).results;
  return json({ playlists: rows.map((r) => view(r, viewer.id, now(env))) });
}
