// A song made together. The server holds one song of the studio: what it is
// made of, and every recording once. One person at a time is in the studio with
// it, and only that one can save. Everybody else can open it, listen, and write
// words, which wait here until whoever is in there saves. Publishing it is for
// the one who started it and nobody else.

import { fail, json, body, now, newId, str, int, marks, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';
import { blockedEither, hiddenIds, userByHandle } from './graph.js';
import { serveObject, incomingOpus, isOpus } from './tracks.js';
import { store, drop } from './storage.js';
import { addPiece, piecesSoFar, dropPieces } from './pieces.js';

const S = RULES.shared, GONE = "That song isn't there any more";
const FILE = /^[^./\\:*?"<>|\x00-\x1f][^/\\:*?"<>|\x00-\x1f]{0,180}\.wav$/;
const list = (text) => { try { const l = JSON.parse(text); return Array.isArray(l) ? l : []; } catch { return []; } };
const holding = (c, t) => !!c.in_id && c.in_seen > t - S.awayMs;
/** The same, in the database's words. ?T: since when somebody not heard of is away. */
const FREE = (t) => `(in_id IS NULL OR in_seen <= ${t})`;

async function row(env, id) {
  const c = await env.DB.prepare(`SELECT * FROM shared_songs WHERE id = ?`).bind(id).first();
  if (!c || c.status === 'removed') fail(404, 'no_song', GONE);
  return c;
}
const mine = (env, id, userId) => env.DB.prepare(`SELECT * FROM shared_people WHERE song_id = ? AND user_id = ?`).bind(id, userId).first();

/** For whoever may know of it: who is in it or asked, and anyone while it is open to all. */
async function seen(env, user, id) {
  const c = await row(env, id), me = await mine(env, id, user.id), host = c.host_id === user.id;
  if (!host && (await blockedEither(env, user.id, c.host_id))) fail(404, 'no_song', GONE);
  if (!host && !['in', 'asked', 'wants'].includes(me?.state) && !(c.anyone && c.status === 'open' && me?.state !== 'out') && c.status !== 'posted') fail(404, 'no_song', GONE);
  return { c, me, host };
}
/** For whoever is in it. */
async function inside(env, user, id, status = 'open') {
  const x = await seen(env, user, id);
  if (!x.host && x.me?.state !== 'in') fail(403, 'not_in', 'This is for the people on the song');
  if (status && x.c.status !== status) fail(409, 'song_done', x.c.status === 'posted' ? 'This song is out already' : 'This song was called off');
  return x;
}
async function hosted(env, user, id, status = 'open') {
  const c = await row(env, id);
  if (c.host_id !== user.id) fail(403, 'not_yours', 'Only the one who started it can do that');
  if (status && c.status !== status) fail(409, 'song_done', c.status === 'posted' ? 'This song is out already' : 'This song was called off');
  return c;
}

export async function sharedViews(env, rows, viewer, { full = false } = {}) {
  if (!rows.length) return [];
  const t = now(env), ids = rows.map((r) => r.id);
  const [people, hosts, words, versions, size] = (await env.DB.batch([
    env.DB.prepare(`SELECT s.*, ${personCols('u', 'u')} FROM shared_people s JOIN users u ON u.id = s.user_id AND u.banned = 0 WHERE s.song_id IN (${marks(ids)}) ORDER BY s.created_at, s.rowid`).bind(...ids),
    env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (${marks(ids)})`).bind(...rows.map((r) => r.host_id)),
    env.DB.prepare(`SELECT w.*, ${personCols('u', 'u')} FROM shared_words w JOIN users u ON u.id = w.user_id AND u.banned = 0 WHERE w.state = 'waiting' AND w.song_id IN (${marks(ids)}) ORDER BY w.created_at`).bind(...ids),
    env.DB.prepare(`SELECT v.song_id, v.n, v.about, v.created_at, ${personCols('u', 'u')} FROM shared_versions v LEFT JOIN users u ON u.id = v.user_id WHERE v.song_id IN (${marks(ids)}) ORDER BY v.n DESC`).bind(...ids),
    env.DB.prepare(`SELECT song_id, SUM(bytes) n FROM shared_files WHERE song_id IN (${marks(ids)}) GROUP BY song_id`).bind(...ids),
  ])).map((r) => r.results);
  return rows.map((c) => {
    const all = people.filter((p) => p.song_id === c.id), on = all.filter((p) => p.state === 'in'), me = all.find((p) => p.user_id === viewer.id), host = c.host_id === viewer.id, isIn = host || me?.state === 'in';
    const handle = (id) => all.find((p) => p.user_id === id)?.u_handle ?? null, holder = holding(c, t) ? all.find((p) => p.user_id === c.in_id) : null;
    const v = {
      id: c.id, title: c.title, status: c.status, host: person(hosts.find((p) => p.u_id === c.host_id), 'u', t), yours: host, anyone: !!c.anyone,
      you: isIn ? 'in' : ['asked', 'wants'].includes(me?.state) ? me.state : null,
      people: on.map((p) => ({ who: person(p, 'u', t), what: p.what, did: !!p.did })), room: Math.max(0, S.people - on.length),
      needs: list(c.needs).map((n) => ({ what: n.what, by: n.by ? handle(n.by) : null })),
      bpm: c.bpm, ms: c.ms, version: c.version, updatedAt: c.updated_at, createdAt: c.created_at, trackId: c.status === 'posted' ? c.track_id : null,
      // The editing lease survives a disconnect; it is not evidence of live presence.
      inStudio: isIn && holder ? { who: person(holder, 'u', t), since: c.in_since, you: c.in_id === viewer.id, live: c.status === 'open' && c.in_seen > t - 60_000 } : null,
      fresh: isIn && c.version > (me?.seen ?? 0) && versions.find((x) => x.song_id === c.id)?.u_id !== viewer.id,
      waiting: isIn ? words.filter((w) => w.song_id === c.id).length : 0,
    };
    if (!full || !isIn) return v;
    return {
      ...v, lyrics: c.lyrics, bytes: size.find((x) => x.song_id === c.id)?.n ?? 0,
      parts: list(c.parts).map((p) => ({ name: p.name, by: person(all.find((x) => x.user_id === p.by) ?? null, 'u', t), from: p.from, to: p.to })),
      mix: c.mix_key ? { path: `/v1/shared/${c.id}/mix?of=${c.mix_of}`, ms: c.mix_ms, of: c.mix_of } : null,
      words: words.filter((w) => w.song_id === c.id).map((w) => ({ id: w.id, who: person(w, 'u', t), heading: w.heading, body: w.body, mine: w.user_id === viewer.id, at: w.updated_at })),
      versions: versions.filter((x) => x.song_id === c.id).map((x) => ({ n: x.n, who: x.u_id ? person(x, 'u', t) : null, back: x.about === 'back', at: x.created_at })),
      asked: host ? all.filter((p) => p.state === 'asked').map((p) => person(p, 'u', t)) : [],
      wants: host ? all.filter((p) => p.state === 'wants').map((p) => ({ who: person(p, 'u', t), what: p.what })) : [],
    };
  });
}
const view = async (env, id, viewer) => (await sharedViews(env, [await row(env, id)], viewer, { full: true }))[0];
const answer = async (env, id, viewer, status = 200) => json({ song: await view(env, id, viewer) }, status);

// Who is on it ------------------------------------------------------------------

async function invited(env, user, handles) {
  if (!Array.isArray(handles) || !handles.length) return [];
  if (handles.length > S.invites) fail(400, 'too_many', `Up to ${S.invites} people at a time`);
  const out = [];
  for (const h of handles) {
    const name = String(h).replace(/^@/, ''), u = await userByHandle(env, name);
    if (u.id !== user.id && (await blockedEither(env, user.id, u.id))) fail(404, 'no_user', `Nobody is called @${name.slice(0, 30)}`);
    if (u.id !== user.id && !out.some((x) => x.id === u.id)) out.push(u);
  }
  return out;
}
/** Somebody who asked to join is in by being asked back. */
const asking = (env, user, c, people, t) => people.flatMap((p) => [
  env.DB.prepare(`INSERT INTO shared_people (song_id, user_id, state, created_at) VALUES (?, ?, 'asked', ?)
                  ON CONFLICT (song_id, user_id) DO UPDATE SET state = CASE shared_people.state WHEN 'wants' THEN 'in' ELSE 'asked' END, created_at = excluded.created_at WHERE shared_people.state NOT IN ('in', 'asked')`).bind(c.id, p.id, t),
  env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(p.id, `shared:${c.id}`),
  notice(env, { to: p.id, key: `shared:${c.id}`, kind: 'shared_ask', actor: user.id, ref: c.id, body: c.title }),
]);
const needsOf = (value) => {
  if (!Array.isArray(value)) return [];
  const out = [];
  for (const x of value) { const what = str(String(x?.what ?? x ?? ''), { max: 40, name: 'what you look for' }); if (what && !out.some((o) => o.what.toLowerCase() === what.toLowerCase())) out.push({ what, by: null }); }
  if (out.length > S.needs) fail(400, 'too_many', `Up to ${S.needs} things at a time`);
  return out;
};

/** POST /v1/shared {title, anyone, needs: [text], invite: [handles], sourceTrackId?}. With a song of one's own that is out, its page leads here. */
export async function createShared(request, env) {
  const user = await requireUser(request, env), b = await body(request), t = now(env);
  const title = str(b.title, { min: 1, max: 60, name: 'title' }), needs = needsOf(b.needs);
  if ((await env.DB.prepare(`SELECT COUNT(*) n FROM shared_songs WHERE host_id = ? AND status = 'open'`).bind(user.id).first()).n >= S.openPerHost) fail(409, 'song_limit', `You can have ${S.openPerHost} songs going at a time. Finish one first`);
  const source = b.sourceTrackId;
  if (source != null && (typeof source !== 'string' || !await env.DB.prepare(
    "SELECT 1 FROM tracks WHERE id = ? AND user_id = ? AND status = 'live' AND kind = 'song' AND battle_only = 0 AND is_calibration = 0"
  ).bind(source, user.id).first())) fail(403, 'bad_source', 'Choose a published song of your own');
  const people = await invited(env, user, b.invite), id = newId('o_');
  await runAll(env, [
    env.DB.prepare(`INSERT INTO shared_songs (id, host_id, title, status, anyone, needs, created_at, updated_at) VALUES (?, ?, ?, 'open', ?, ?, ?, ?)`).bind(id, user.id, title, b.anyone === true ? 1 : 0, JSON.stringify(needs), t, t),
    env.DB.prepare(`INSERT INTO shared_people (song_id, user_id, state, created_at) VALUES (?, ?, 'in', ?)`).bind(id, user.id, t),
    ...(source ? [env.DB.prepare("UPDATE tracks SET collab_id = ? WHERE id = ? AND user_id = ? AND status = 'live'").bind(id, source, user.id)] : []),
    ...asking(env, user, { id, title }, people, t),
  ]);
  return answer(env, id, user, 201);
}

/** GET /v1/shared?tab=open|mine */
export async function listShared(request, env, url) {
  const user = await requireUser(request, env);
  const rows = (await (url.searchParams.get('tab') === 'mine'
    ? env.DB.prepare(`SELECT c.* FROM shared_songs c WHERE c.status IN ('open', 'posted') AND (c.host_id = ?1 OR c.id IN (SELECT song_id FROM shared_people WHERE user_id = ?1 AND state IN ('in', 'asked', 'wants'))) ORDER BY c.status = 'posted', c.updated_at DESC LIMIT 60`).bind(user.id)
    : env.DB.prepare(`SELECT c.* FROM shared_songs c WHERE c.status = 'open' AND c.anyone = 1 AND c.host_id != ?1 AND NOT EXISTS (SELECT 1 FROM shared_people p WHERE p.song_id = c.id AND p.user_id = ?1 AND p.state IN ('in', 'out', 'wants')) ORDER BY c.updated_at DESC LIMIT 80`).bind(user.id)
  ).all()).results;
  const hidden = new Set(await hiddenIds(env, user.id));
  return json({ songs: await sharedViews(env, rows.filter((c) => !hidden.has(c.host_id)).slice(0, 50), user) });
}

export async function getShared(request, env, id) {
  const user = await requireUser(request, env);
  await seen(env, user, id);
  return answer(env, id, user);
}

/** PATCH /v1/shared/:id {title?, anyone?, needs?}: the host's. A need somebody has taken keeps them. */
export async function changeShared(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), b = await body(request), was = list(c.needs);
  const needs = b.needs === undefined ? was : needsOf(b.needs).map((n) => was.find((w) => w.what.toLowerCase() === n.what.toLowerCase()) ?? n);
  await env.DB.prepare(`UPDATE shared_songs SET title = ?, anyone = ?, needs = ?, updated_at = ? WHERE id = ?`).bind(b.title === undefined ? c.title : str(b.title, { min: 1, max: 60, name: 'title' }), b.anyone === undefined ? c.anyone : b.anyone ? 1 : 0, JSON.stringify(needs), now(env), id).run();
  return answer(env, id, user);
}

/** POST /v1/shared/:id/join {what?}: in, for who was asked. Else it asks the host. */
export async function joinShared(request, env, id) {
  const user = await requireUser(request, env), { c, me, host } = await seen(env, user, id), b = await body(request), t = now(env);
  if (c.status !== 'open') fail(409, 'song_done', 'This song is done');
  const what = b.what ? str(b.what, { max: 40, name: 'what' }) : '', isIn = host || me?.state === 'in', asked = me?.state === 'asked';
  if (me?.state === 'out') fail(403, 'not_open', "This one isn't open to you");
  if (!isIn && !asked && !c.anyone) fail(403, 'not_open', "This one isn't open to you");
  if (!isIn) {
    const r = await env.DB.prepare(
      `INSERT INTO shared_people (song_id, user_id, state, what, created_at) SELECT ?1, ?2, ?3, ?4, ?5 WHERE ?3 = 'wants' OR (SELECT COUNT(*) FROM shared_people WHERE song_id = ?1 AND state = 'in') < ?6
       ON CONFLICT (song_id, user_id) DO UPDATE SET state = excluded.state, what = excluded.what`).bind(id, user.id, asked ? 'in' : 'wants', what, t, S.people).run();
    if (!r.meta.changes) fail(409, 'song_full', `${S.people} people are on it already`);
  } else if (what) await env.DB.prepare(`UPDATE shared_people SET what = ? WHERE song_id = ? AND user_id = ?`).bind(what, id, user.id).run();
  await runAll(env, [
    (isIn || asked) && what && taken(env, c, what, user.id),
    env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(user.id, `shared:${id}`),
    !isIn && notice(env, { to: c.host_id, key: `shared-${asked ? 'in' : 'want'}:${id}:${user.id}`, kind: asked ? 'shared_yes' : 'shared_want', actor: user.id, ref: id, body: c.title }),
  ]);
  return answer(env, id, user);
}
const taken = (env, c, what, userId) => env.DB.prepare(`UPDATE shared_songs SET needs = ? WHERE id = ?`).bind(JSON.stringify(list(c.needs).map((n) => (n.what.toLowerCase() === what.toLowerCase() && !n.by ? { ...n, by: userId } : n))), c.id);
const untaken = (env, c, userId) => env.DB.prepare(`UPDATE shared_songs SET needs = ? WHERE id = ?`).bind(JSON.stringify(list(c.needs).map((n) => (n.by === userId ? { ...n, by: null } : n))), c.id);
const goes = (env, c, userId, state) => runAll(env, [
  env.DB.prepare(`UPDATE shared_people SET state = ?, what = '' WHERE song_id = ? AND user_id = ?`).bind(state, c.id, userId),
  env.DB.prepare(`UPDATE shared_songs SET in_id = NULL, in_token = NULL WHERE id = ? AND in_id = ?`).bind(c.id, userId),
  env.DB.prepare(`DELETE FROM shared_words WHERE song_id = ? AND user_id = ? AND state = 'waiting'`).bind(c.id, userId),
  env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND ref = ? AND kind LIKE 'shared%'`).bind(userId, c.id),
  untaken(env, c, userId),
]);

/** POST /v1/shared/:id/leave: no to being asked, or off it. What they recorded stays in the song. */
export async function leaveShared(request, env, id) {
  const user = await requireUser(request, env), c = await row(env, id), me = await mine(env, id, user.id);
  if (c.host_id === user.id) fail(409, 'your_song', 'You started it. Call it off instead');
  if (!me || !['asked', 'wants', 'in'].includes(me.state)) fail(404, 'no_song', "You aren't on that one");
  if (c.status === 'posted') fail(409, 'song_done', 'It is out. Take yourself off on the song itself');
  await goes(env, c, user.id, me.state === 'asked' ? 'no' : 'left');
  return json({ ok: true });
}

/** POST /v1/shared/:id/invite {handles} */
export async function inviteShared(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), b = await body(request), people = await invited(env, user, b.handles);
  const n = (await env.DB.prepare(`SELECT COUNT(*) n FROM shared_people WHERE song_id = ? AND state = 'asked'`).bind(id).first()).n;
  if (n + people.length > S.invites) fail(429, 'too_many', `${n} people haven't answered yet`);
  await runAll(env, asking(env, user, c, people, now(env)));
  return answer(env, id, user);
}

/** POST /v1/shared/:id/person {handle, do: 'in' | 'no' | 'out'}: the host lets somebody in who asked, or not, or takes them off. */
export async function onSharedPerson(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), b = await body(request), who = await userByHandle(env, String(b.handle || ''), { young: true }), p = await mine(env, id, who.id);
  if (!p || who.id === user.id) fail(404, 'no_user', "They aren't on it");
  if (b.do === 'in' && p.state === 'wants') {
    const r = await env.DB.prepare(`UPDATE shared_people SET state = 'in' WHERE song_id = ?1 AND user_id = ?2 AND state = 'wants' AND (SELECT COUNT(*) FROM shared_people WHERE song_id = ?1 AND state = 'in') < ?3`).bind(id, who.id, S.people).run();
    if (!r.meta.changes) fail(409, 'song_full', `${S.people} people are on it already`);
    await runAll(env, [p.what && taken(env, c, p.what, who.id), notice(env, { to: who.id, key: `shared:${id}`, kind: 'shared_let_in', actor: user.id, ref: id, body: c.title })]);
  } else if (b.do === 'no' && p.state === 'wants') await goes(env, c, who.id, 'left');
  else if (b.do === 'out' && ['in', 'asked', 'wants'].includes(p.state)) await goes(env, c, who.id, 'out');
  else fail(400, 'bad_action');
  await env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(user.id, `shared-want:${id}:${who.id}`).run();
  return answer(env, id, user);
}

// In the studio -----------------------------------------------------------------

/** What the studio needs to open it. */
async function forStudio(env, c, user) {
  const t = now(env), v = c.version ? await env.DB.prepare(`SELECT files FROM shared_versions WHERE song_id = ? AND n = ?`).bind(c.id, c.version).first() : null, names = new Set(list(v?.files));
  const [files, words, holder, host] = (await env.DB.batch([
    env.DB.prepare(`SELECT name, bytes, frames, channels, gain FROM shared_files WHERE song_id = ? ORDER BY created_at`).bind(c.id),
    env.DB.prepare(`SELECT w.id, w.heading, w.body, ${personCols('u', 'u')} FROM shared_words w JOIN users u ON u.id = w.user_id WHERE w.song_id = ? AND w.state = 'waiting' ORDER BY w.created_at`).bind(c.id),
    env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id = ?`).bind(c.in_id ?? ''),
    env.DB.prepare(`SELECT handle FROM users WHERE id = ?`).bind(c.host_id),
  ])).map((r) => r.results);
  const busy = holding(c, t) && holder[0];
  return {
    title: c.title, yours: c.host_id === user.id, host: host[0]?.handle ?? '', version: c.version, project: c.version ? `/v1/shared/${c.id}/project?n=${c.version}` : null, bpm: c.bpm,
    files: files.map((f) => ({ ...f, needed: names.has(f.name), path: `/v1/shared/${c.id}/files/${encodeURIComponent(f.name)}` })),
    words: words.map((w) => ({ id: w.id, heading: w.heading, body: w.body, who: person(w, 'u', t) })),
    busy: busy ? { who: person(holder[0], 'u', t), since: c.in_since, you: c.in_id === user.id } : null,
  };
}
const token = (v) => (typeof v === 'string' && /^[\w-]{8,64}$/.test(v) ? v : fail(400, 'bad_token'));

/**
 * POST /v1/shared/:id/studio {token, look?, force?}: goes in, if nobody else is.
 * Whoever is second gets the song all the same, with turn: false, to look at.
 * [force] takes it over from oneself on another device.
 */
export async function enterStudio(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id), b = await body(request), t = now(env), mark = token(b.token);
  let turn = false;
  if (b.look !== true) turn = !!(await env.DB.prepare(
    `UPDATE shared_songs SET in_since = CASE WHEN in_id = ?2 AND in_token = ?3 THEN in_since ELSE ?4 END, in_id = ?2, in_token = ?3, in_seen = ?4
      WHERE id = ?1 AND status = 'open' AND (${FREE('?5')} OR (in_id = ?2 AND (in_token = ?3 OR ?6 = 1)))`).bind(id, user.id, mark, t, t - S.awayMs, b.force === true ? 1 : 0).run()).meta.changes;
  await env.DB.prepare(`UPDATE shared_people SET seen = ? WHERE song_id = ? AND user_id = ?`).bind(c.version, id, user.id).run();
  return json({ turn, ...(await forStudio(env, await row(env, id), user)) });
}

/** POST /v1/shared/:id/studio/beat {token}: still in there. Says what came in meanwhile, and whether the studio is still theirs. */
export async function stillInStudio(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id, null), b = await body(request), t = now(env);
  // Nobody came in between: whoever was away for a while is simply back.
  const turn = c.status === 'open' && !!(await env.DB.prepare(`UPDATE shared_songs SET in_id = ?2, in_since = COALESCE(CASE WHEN in_id = ?2 THEN in_since END, ?4), in_token = ?3, in_seen = ?4 WHERE id = ?1 AND ((in_id = ?2 AND in_token = ?3) OR (?6 = 1 AND ${FREE('?5')} AND version = ?7))`)
    .bind(id, user.id, token(b.token), t, t - S.awayMs, b.version === undefined ? 0 : 1, Number(b.version) || 0).run()).meta.changes;
  return json({ turn, status: c.status, ...(await forStudio(env, await row(env, id), user)) });
}

/** GET /v1/shared/:id/studio: for somebody who only looks. */
export async function lookAtStudio(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id, null);
  return json({ turn: false, status: c.status, ...(await forStudio(env, c, user)) });
}

/** POST /v1/shared/:id/studio/leave {token} */
export async function leaveStudio(request, env, id) {
  const user = await requireUser(request, env), b = await body(request);
  await env.DB.prepare(`UPDATE shared_songs SET in_id = NULL, in_token = NULL WHERE id = ? AND in_id = ? AND in_token = ?`).bind(id, user.id, token(b.token)).run();
  return json({ ok: true });
}

/** POST /v1/shared/:id/studio/ask: "I'd like a turn". */
export async function askForStudio(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id);
  if (!holding(c, now(env)) || c.in_id === user.id) return json({ free: true });
  await runAll(env, [notice(env, { to: c.in_id, key: `shared-turn:${id}`, kind: 'shared_turn', actor: user.id, ref: id, body: c.title })]);
  return json({ free: false });
}

/** Whether [user] may save now: it is theirs, or nobody has been in since. */
async function theirTurn(env, user, c, mark) {
  const t = now(env);
  if (c.in_id === user.id && c.in_token === mark) return;
  if (!holding(c, t)) return;
  fail(409, 'not_your_turn', 'Somebody else is in the studio with this song');
}

/** PUT /v1/shared/:id/files/:name?token=&frames=&channels=&gain=, whole or in pieces. A recording is sent once. */
export async function sendShared(request, env, url, id, name, piece, put = true) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id), q = url.searchParams;
  if (!FILE.test(name)) fail(400, 'bad_name');
  await theirTurn(env, user, c, q.get('token'));
  if (await env.DB.prepare(`SELECT 1 FROM shared_files WHERE song_id = ? AND name = ?`).bind(id, name).first()) return json({ ok: true, done: true, got: Number(q.get('size')) || 0 });
  const frames = int(q.get('frames'), { min: 1, max: 48_000 * 3600, name: 'length' }), channels = int(q.get('channels'), { min: 1, max: 2, name: 'channels' }), gain = Number(q.get('gain'));
  if (!(gain > 0 && gain < 1e6)) fail(400, 'bad_gain');
  const whole = async (u, upload) => {
    const have = await env.DB.prepare(`SELECT COALESCE(SUM(bytes), 0) b, COUNT(*) n FROM shared_files WHERE song_id = ?`).bind(id).first();
    if (have.b + upload.size > S.songBytes || have.n >= S.files) fail(413, 'song_too_big', 'This song has as much in it as a shared song can hold. Delete takes nobody uses');
    await store(env, u, {
      kind: 'shared', upload, type: 'audio/ogg',
      link: (key) => [env.DB.prepare(`INSERT OR IGNORE INTO shared_files (song_id, name, user_id, key, bytes, frames, channels, gain, created_at) SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9 WHERE EXISTS (SELECT 1 FROM shared_songs WHERE id = ?1 AND status = 'open')`).bind(id, name, u.id, key, upload.size, frames, channels, gain, now(env))],
      linked: [`SELECT 1 FROM shared_files WHERE song_id = ? AND name = ?`, id, name],
      refuse: () => fail(409, 'song_done', 'This song is done'),
    });
  };
  if (piece) return put ? addPiece(request, env, `${id}:${name}`, 'file', url, { most: S.fileBytes, check: isOpus, whole }) : piecesSoFar(env, `${id}:${name}`, 'file', url);
  const upload = await incomingOpus(request, S.fileBytes);
  await whole(user, upload);
  return json({ ok: true, done: true, bytes: upload.size });
}
export async function sharedFile(request, env, id, name) {
  const user = await requireUser(request, env);
  await inside(env, user, id, null);
  const f = await env.DB.prepare(`SELECT key FROM shared_files WHERE song_id = ? AND name = ?`).bind(id, name).first();
  if (!f) fail(404, 'no_file', "That recording isn't there any more");
  return serveObject(request, env, f.key);
}
/** GET /v1/shared/:id/project?n= */
export async function sharedProject(request, env, url, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id, null);
  const v = await env.DB.prepare(`SELECT project_key k FROM shared_versions WHERE song_id = ? AND n = ?`).bind(id, Number(url.searchParams.get('n')) || c.version).first();
  if (!v) fail(404, 'no_version', "That version isn't there any more");
  return serveObject(request, env, v.k);
}

/** What a saved song says of itself: enough to show it, and which recordings it needs. */
function readProject(text, was, userId) {
  if (typeof text !== 'string' || text.length < 2) fail(400, 'bad_project');
  if (text.length > S.projectBytes) fail(413, 'song_too_big', 'This song has more in it than a shared song can hold');
  let p; try { p = JSON.parse(text); } catch { fail(400, 'bad_project'); }
  if (!p || !Array.isArray(p.tracks) || p.tracks.length > 500) fail(400, 'bad_project');
  const takes = new Set(), rate = Number(p.sampleRate) || 48_000, bpm = Math.min(300, Math.max(20, Number(p.tempoBpm) || 120)), bar = (rate * 60 * (Number(p.beatsPerBar) || 4)) / bpm;
  const want = (take) => { if (typeof take === 'string' && take.startsWith('audio/') && FILE.test(take.slice(6)) && !takes.has(take.slice(6))) { takes.add(take.slice(6)); want(p.renders?.[take]?.source); } };
  let end = 0;
  const parts = [];
  for (const t of p.tracks) {
    const clips = Array.isArray(t?.clips) ? t.clips.filter((c) => Number.isFinite(c?.start) && Number.isFinite(c?.length)) : [];
    for (const c of clips) want(c.take);
    for (const s of Array.isArray(t?.samples) ? t.samples : []) want(s?.take);
    if (!clips.length || typeof t.name !== 'string') continue;
    const from = clips.reduce((m, c) => Math.min(m, c.start), Infinity), to = clips.reduce((m, c) => Math.max(m, c.start + c.length), 0), uid = String(t.uid || '').slice(0, 40);
    end = Math.max(end, to);
    parts.push({ uid, name: t.name.slice(0, 40), by: was.find((x) => x.uid && x.uid === uid)?.by ?? userId, from: Math.floor(from / bar + 0.02) + 1, to: Math.max(1, Math.ceil(to / bar - 0.02)) });
  }
  return { takes: [...takes], parts: parts.slice(0, 60), bpm, ms: Math.round((end * 1000) / rate), lyrics: String(p.lyrics || '').slice(0, 20_000) };
}

/**
 * POST /v1/shared/:id/versions {token, base, project, words: [ids], leave?}: the
 * song as it is now. [base] is the version it was made from; if the song has
 * moved on since, nothing is changed. [words] are the ones that are in it now.
 */
export async function saveShared(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id), b = await body(request), t = now(env), mark = token(b.token), base = Number(b.base);
  await theirTurn(env, user, c, mark);
  if (c.version !== base) fail(409, 'moved_on', 'The song has moved on since you opened it');
  const p = readProject(b.project, list(c.parts), user.id);
  if (p.takes.length) {
    const there = new Set((await env.DB.prepare(`SELECT name FROM shared_files WHERE song_id = ?`).bind(id).all()).results.map((f) => f.name)), missing = p.takes.filter((n) => !there.has(n));
    if (missing.length) return json({ error: 'files_missing', message: 'Some recordings are still on the way', missing }, 409);
  }
  const words = (Array.isArray(b.words) ? b.words : []).filter((w) => typeof w === 'string').slice(0, 60), n = base + 1;
  await newVersion(env, c, user, { n, project: new TextEncoder().encode(b.project), p, about: '', mark, leave: b.leave === true, t });
  await runAll(env, [
    ...(words.length ? [
      env.DB.prepare(`UPDATE shared_people SET did = 1 WHERE song_id = ?1 AND user_id IN (SELECT user_id FROM shared_words WHERE song_id = ?1 AND state = 'waiting' AND id IN (${words.map((_, i) => `?${i + 2}`).join(', ')}))`).bind(id, ...words),
      env.DB.prepare(`UPDATE shared_words SET state = 'in', version = ? WHERE song_id = ? AND state = 'waiting' AND id IN (${marks(words)})`).bind(n, id, ...words),
    ] : []),
    env.DB.prepare(`UPDATE shared_people SET did = 1, seen = ? WHERE song_id = ? AND user_id = ?`).bind(n, id, user.id),
  ]);
  // One line for everybody else, however often it is saved in one turn.
  const others = (await env.DB.prepare(`SELECT user_id FROM shared_people WHERE song_id = ? AND state = 'in' AND user_id != ?`).bind(id, user.id).all()).results;
  await runAll(env, others.map((o) => notice(env, { to: o.user_id, key: `shared-new:${id}`, kind: 'shared_saved', actor: user.id, ref: id, body: c.title })));
  await tidy(env, id);
  return json({ version: n });
}

async function newVersion(env, c, user, { n, project, p, about, mark, leave, t }) {
  // The song itself is the host's to keep, whoever saved it.
  const host = c.host_id === user.id ? user : await env.DB.prepare(`SELECT * FROM users WHERE id = ?`).bind(c.host_id).first();
  await store(env, host, {
    kind: 'shared', bytes: project, type: 'application/json',
    link: (key) => [
      env.DB.prepare(`INSERT OR IGNORE INTO shared_versions (song_id, n, user_id, project_key, files, about, parts, created_at) SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8 FROM shared_songs
                        WHERE id = ?1 AND status = 'open' AND version = ?2 - 1 AND (${FREE('?9')} OR (in_id = ?3 AND in_token = ?10))`).bind(c.id, n, user.id, key, JSON.stringify(p.takes), about, JSON.stringify(p.parts), t, t - S.awayMs, mark),
      env.DB.prepare(`UPDATE shared_songs SET version = ?2, bpm = ?3, ms = ?4, lyrics = ?5, parts = ?6, updated_at = ?7, in_id = CASE WHEN ?8 = 1 THEN NULL ELSE ?9 END, in_token = CASE WHEN ?8 = 1 THEN NULL ELSE ?10 END, in_seen = ?7, in_since = COALESCE(in_since, ?7)
                        WHERE id = ?1 AND version = ?2 - 1 AND EXISTS (SELECT 1 FROM shared_versions WHERE song_id = ?1 AND n = ?2 AND project_key = ?11)`).bind(c.id, n, p.bpm, p.ms, p.lyrics, JSON.stringify(p.parts), t, leave ? 1 : 0, user.id, mark, key),
    ],
    linked: [`SELECT 1 FROM shared_versions WHERE song_id = ? AND n = ? AND created_at = ? AND user_id = ?`, c.id, n, t, user.id],
    refuse: () => fail(409, 'moved_on', 'The song has moved on since you opened it'),
  });
}

/** The last few versions stay, and the recordings any of them needs. */
async function tidy(env, id) {
  const all = (await env.DB.prepare(`SELECT n, project_key k, files FROM shared_versions WHERE song_id = ? ORDER BY n DESC`).bind(id).all()).results, old = all.slice(S.keepVersions);
  if (!old.length) return;
  const needed = new Set(all.slice(0, S.keepVersions).flatMap((v) => list(v.files))), last = all[S.keepVersions - 1].n;
  const spare = (await env.DB.prepare(`SELECT name, key FROM shared_files WHERE song_id = ?`).bind(id).all()).results.filter((f) => !needed.has(f.name) && old.some((v) => list(v.files).includes(f.name)));
  await drop(env, [...old.map((v) => v.k), ...spare.map((f) => f.key)]);
  await runAll(env, [env.DB.prepare(`DELETE FROM shared_versions WHERE song_id = ? AND n < ?`).bind(id, last), ...spare.map((f) => env.DB.prepare(`DELETE FROM shared_files WHERE song_id = ? AND name = ?`).bind(id, f.name))]);
}

/** POST /v1/shared/:id/back {n}: the host brings back how it was. Nothing in between is lost: it is a new version. */
export async function backShared(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), n = Number((await body(request)).n), t = now(env);
  if (holding(c, t)) fail(409, 'in_use', 'Somebody is in the studio with it. Wait until they are out');
  const v = await env.DB.prepare(`SELECT * FROM shared_versions WHERE song_id = ? AND n = ?`).bind(id, n).first();
  if (!v || n === c.version) fail(404, 'no_version', "That version isn't there any more");
  const o = await env.MEDIA.get(v.project_key), bytes = new Uint8Array(await new Response(o.body).arrayBuffer());
  await newVersion(env, c, user, { n: c.version + 1, project: bytes, p: readProject(new TextDecoder().decode(bytes), list(v.parts), v.user_id), about: 'back', mark: 'back-back', leave: true, t });
  await tidy(env, id);
  return answer(env, id, user);
}

/** PUT /v1/shared/:id/mix?version=&ms=, whole or in pieces: how that version sounds. */
export async function sendMix(request, env, url, id, piece, put = true) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id), of = int(url.searchParams.get('version'), { min: 1, max: 1e9, name: 'version' }), ms = int(url.searchParams.get('ms'), { min: 1, max: RULES.maxTrackMs, name: 'length' });
  const v = await env.DB.prepare(`SELECT user_id FROM shared_versions WHERE song_id = ? AND n = ?`).bind(id, of).first();
  if (!v || v.user_id !== user.id || of < c.mix_of) fail(409, 'moved_on', 'The song has moved on since');
  const whole = async (u, upload) => {
    await store(env, u, {
      kind: 'shared', upload, type: 'audio/ogg',
      link: (key) => [env.DB.prepare(`UPDATE shared_songs SET mix_key = ?, mix_of = ?, mix_ms = ? WHERE id = ? AND status = 'open' AND mix_of <= ?`).bind(key, of, ms, id, of)],
      linked: [`SELECT 1 FROM shared_songs WHERE id = ? AND mix_of = ? AND mix_ms = ?`, id, of, ms], refuse: () => fail(409, 'moved_on', 'The song has moved on since'),
    });
    await drop(env, [c.mix_key]);
  };
  if (piece) return put ? addPiece(request, env, `${id}:mix${of}`, 'mix', url, { most: RULES.maxUploadBytes, check: isOpus, whole }) : piecesSoFar(env, `${id}:mix${of}`, 'mix', url);
  const upload = await incomingOpus(request, RULES.maxUploadBytes);
  await whole(user, upload);
  return json({ ok: true, bytes: upload.size });
}
export async function sharedMix(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id, null);
  if (!c.mix_key) fail(404, 'no_mix', 'There is nothing to hear yet');
  return serveObject(request, env, c.mix_key);
}

// Words -------------------------------------------------------------------------

/** PUT /v1/shared/:id/words {id?, heading, body}: they wait until whoever is in the studio saves, and can be changed until then. */
export async function writeWords(request, env, id) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id), b = await body(request), t = now(env);
  const heading = str(b.heading, { min: 1, max: 40, name: 'what it is' }).replace(/[[\]\n]/g, ''), text = str(b.body, { min: 1, max: S.wordsMax, name: 'the words' });
  if (b.id) {
    const r = await env.DB.prepare(`UPDATE shared_words SET heading = ?, body = ?, updated_at = ? WHERE id = ? AND song_id = ? AND user_id = ? AND state = 'waiting'`).bind(heading, text, t, String(b.id), id, user.id).run();
    if (!r.meta.changes) fail(409, 'words_in', 'Those words are in the song by now');
  } else {
    if ((await env.DB.prepare(`SELECT COUNT(*) n FROM shared_words WHERE song_id = ? AND user_id = ? AND state = 'waiting'`).bind(id, user.id).first()).n >= S.wordsWaiting) fail(409, 'words_limit', `${S.wordsWaiting} parts of yours are waiting already. Change one of those`);
    await env.DB.prepare(`INSERT INTO shared_words (id, song_id, user_id, heading, body, state, created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'waiting', ?, ?)`).bind(newId('w_'), id, user.id, heading, text, t, t).run();
  }
  const to = holding(c, t) && c.in_id !== user.id ? c.in_id : c.host_id;
  await runAll(env, [env.DB.prepare(`UPDATE shared_songs SET updated_at = ? WHERE id = ?`).bind(t, id), notice(env, { to, key: `shared-words:${id}:${user.id}`, kind: 'shared_words', actor: user.id, ref: id, body: c.title })]);
  return answer(env, id, user);
}
export async function dropWords(request, env, id, word) {
  const user = await requireUser(request, env), { c } = await inside(env, user, id);
  const r = await env.DB.prepare(`DELETE FROM shared_words WHERE id = ?1 AND song_id = ?2 AND state = 'waiting' AND (user_id = ?3 OR ?4 = 1)`).bind(word, id, user.id, c.host_id === user.id ? 1 : 0).run();
  if (!r.meta.changes) fail(409, 'words_in', 'Those words are in the song by now');
  return answer(env, id, user);
}

// The end -----------------------------------------------------------------------

/** DELETE /v1/shared/:id: called off. Everybody keeps what is on their own device. */
export async function endShared(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), t = now(env);
  const people = (await env.DB.prepare(`SELECT user_id FROM shared_people WHERE song_id = ? AND state = 'in'`).bind(id).all()).results;
  await runAll(env, [
    env.DB.prepare(`UPDATE shared_songs SET status = 'ended', in_id = NULL, in_token = NULL, updated_at = ? WHERE id = ?`).bind(t, id),
    env.DB.prepare(`DELETE FROM notices WHERE ref = ? AND kind LIKE 'shared%'`).bind(id),
    ...people.map((p) => notice(env, { to: p.user_id, key: `shared:${id}`, kind: 'shared_off', actor: user.id, ref: null, body: c.title })),
  ]);
  return json({ ok: true });
}

/** For POST /v1/tracks {sharedId}: only who started it publishes it. */
export const sharedFor = (env, user, id) => hosted(env, user, String(id));

/** When it goes up: everyone who has something in it is on it. Joining was their yes. */
export async function sharedSong(env, user, track, t) {
  if (!track.shared_id) return [];
  const c = await env.DB.prepare(`SELECT * FROM shared_songs WHERE id = ? AND host_id = ? AND status = 'open'`).bind(track.shared_id, user.id).first();
  if (!c) return [];
  const on = (await env.DB.prepare(
    `SELECT s.user_id FROM shared_people s JOIN users u ON u.id = s.user_id AND u.banned = 0 WHERE s.song_id = ?1 AND s.did = 1 AND s.state IN ('in', 'left') AND s.user_id != ?2
        AND NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id = ?2 AND b.blocked_id = s.user_id) OR (b.blocker_id = s.user_id AND b.blocked_id = ?2)) ORDER BY s.created_at LIMIT ?3`).bind(c.id, user.id, RULES.featsPerTrack).all()).results;
  return [
    env.DB.prepare(`UPDATE shared_songs SET status = 'posted', track_id = ?, in_id = NULL, in_token = NULL, updated_at = ? WHERE id = ?`).bind(track.id, t, c.id),
    env.DB.prepare(`DELETE FROM notices WHERE ref = ? AND kind LIKE 'shared%'`).bind(c.id),
    ...on.flatMap((p, i) => [
      env.DB.prepare(`INSERT OR IGNORE INTO track_feats (track_id, user_id, created_at) VALUES (?, ?, ?)`).bind(track.id, p.user_id, t + i),
      env.DB.prepare(`DELETE FROM feat_asks WHERE track_id = ? AND user_id = ?`).bind(track.id, p.user_id),
      notice(env, { to: p.user_id, key: `shared:${c.id}`, kind: 'shared_posted', actor: user.id, track: track.id, ref: c.id, body: c.title }),
    ]),
  ];
}

/** Everything the server has of a song that is over. */
async function clear(env, c) {
  const keys = (await env.DB.batch([env.DB.prepare(`SELECT key k FROM shared_files WHERE song_id = ?`).bind(c.id), env.DB.prepare(`SELECT project_key k FROM shared_versions WHERE song_id = ?`).bind(c.id)])).flatMap((r) => r.results.map((x) => x.k));
  await drop(env, [c.mix_key, ...keys]);
  for (const p of (await env.DB.prepare(`SELECT DISTINCT of_id FROM pieces WHERE of_id LIKE ?`).bind(`${c.id}:%`).all()).results) await dropPieces(env, p.of_id);
  await runAll(env, [`DELETE FROM shared_files WHERE song_id = ?`, `DELETE FROM shared_versions WHERE song_id = ?`, `DELETE FROM shared_words WHERE song_id = ?`, `UPDATE shared_songs SET mix_key = NULL, version = 0, lyrics = '', parts = '[]' WHERE id = ?`].map((sql) => env.DB.prepare(sql).bind(c.id)));
}
export async function sweepShared(env) {
  const old = (await env.DB.prepare(`SELECT * FROM shared_songs c WHERE status IN ('ended', 'posted', 'removed') AND updated_at < ? AND (mix_key IS NOT NULL OR version > 0 OR EXISTS (SELECT 1 FROM shared_files f WHERE f.song_id = c.id)) LIMIT 3`).bind(now(env) - S.keepDays * DAY).all()).results;
  for (const c of old) await clear(env, c);
}
/** Somebody deletes their account: their own songs go, and their recordings out of the others. */
export async function leavingShared(env, userId) {
  for (const c of (await env.DB.prepare(`SELECT * FROM shared_songs WHERE host_id = ?`).bind(userId).all()).results) await clear(env, c);
  await runAll(env, [`UPDATE shared_songs SET status = 'removed', title = 'A song together', needs = '[]' WHERE host_id = ?`, `UPDATE shared_songs SET mix_key = NULL, mix_of = 0 WHERE mix_key IN (SELECT key FROM files WHERE user_id = ?)`, `UPDATE shared_songs SET in_id = NULL, in_token = NULL WHERE in_id = ?`,
    `DELETE FROM shared_files WHERE user_id = ?`, `DELETE FROM shared_people WHERE user_id = ?`, `DELETE FROM shared_words WHERE user_id = ?`].map((sql) => env.DB.prepare(sql).bind(userId)));
}

