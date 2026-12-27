// Cyphers: a host picks a beat, how many spots and how many bars; everyone
// records a verse over the same stretch of it, and the host puts them together
// in the studio and posts one song. Taking a spot is the yes to being on that
// song. Verses are heard only by who is in it until then.

import { fail, json, body, now, newId, str, int, marks, HOUR, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';
import { blockedEither, hiddenIds, userByHandle } from './graph.js';
import { serveObject, incomingOpus, isOpus } from './tracks.js';
import { store, drop } from './storage.js';
import { addPiece, piecesSoFar, dropPieces } from './pieces.js';

const C = RULES.cypher;
export const verseMs = (c) => Math.round((c.bars * 240_000) / c.bpm);
/** Who has a spot now: a verse, or still time to make one. ?T is now. */
const HOLDS = (t) => `(s.state = 'sent' OR (s.state = 'in' AND (s.due_at IS NULL OR s.due_at > ${t})))`;
const holds = (s, t) => s.state === 'sent' || (s.state === 'in' && (s.due_at === null || s.due_at > t));

async function row(env, id) {
  const c = await env.DB.prepare(`SELECT * FROM cyphers WHERE id = ?`).bind(id).first();
  if (!c || c.status === 'removed') fail(404, 'no_cypher', "That cypher isn't there any more");
  return c;
}
const mine = (env, id, userId) => env.DB.prepare(`SELECT * FROM cypher_spots WHERE cypher_id = ? AND user_id = ?`).bind(id, userId).first();

/** The cypher for whoever may see it: anyone for an open one, else who was asked or is in it. */
async function seen(env, user, id) {
  const c = await row(env, id), spot = await mine(env, id, user.id), host = c.host_id === user.id;
  if (!host && (await blockedEither(env, user.id, c.host_id))) fail(404, 'no_cypher', "That cypher isn't there any more");
  if (!host && !c.anyone && (!spot || ['no', 'out', 'left'].includes(spot.state)) && c.status !== 'posted') fail(404, 'no_cypher', "That cypher isn't there any more");
  if (!host && c.status === 'draft') fail(404, 'no_cypher', "That cypher isn't there any more");
  return { c, spot, host };
}
async function hosted(env, user, id, status = 'open') {
  const c = await row(env, id);
  if (c.host_id !== user.id) fail(403, 'not_yours', 'Only the host can do that');
  if (status && c.status !== status) fail(409, 'cypher_done', 'This cypher is done');
  return c;
}

export async function cypherViews(env, rows, viewer) {
  if (!rows.length) return [];
  const t = now(env), ids = rows.map((r) => r.id), beats = rows.map((r) => r.beat_id).filter(Boolean);
  const [spots, hosts, from] = (await env.DB.batch([
    env.DB.prepare(`SELECT s.*, ${personCols('u', 'u')} FROM cypher_spots s JOIN users u ON u.id = s.user_id AND u.banned = 0 WHERE s.cypher_id IN (${marks(ids)}) ORDER BY s.place, s.created_at`).bind(...ids),
    env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (${marks(ids)})`).bind(...rows.map((r) => r.host_id)),
    env.DB.prepare(`SELECT b.id, b.title, ${personCols('u', 'u')} FROM beats b JOIN users u ON u.id = b.user_id WHERE b.id IN (${marks(beats.length ? beats : [''])})`).bind(...(beats.length ? beats : [''])),
  ])).map((r) => r.results);
  return rows.map((c) => {
    const all = spots.filter((s) => s.cypher_id === c.id), host = c.host_id === viewer.id, me = all.find((s) => s.user_id === viewer.id), on = all.filter((s) => holds(s, t));
    const inside = host || (me && holds(me, t)), beat = from.find((b) => b.id === c.beat_id);
    return {
      id: c.id, title: c.title, status: c.status, host: person(hosts.find((p) => p.u_id === c.host_id), 'u', t), yours: host,
      beat: beat ? { id: beat.id, title: beat.title, by: person(beat, 'u', t) } : { id: null, title: c.beat_title, by: null }, beatAudio: `/v1/cyphers/${c.id}/beat`,
      bpm: c.bpm, introBars: c.intro_bars, bars: c.bars, verseMs: verseMs(c), spots: c.spots, free: Math.max(0, c.spots - on.length), anyone: !!c.anyone,
      closesAt: c.closes_at, createdAt: c.created_at, trackId: c.status === 'posted' ? c.track_id : null,
      // in: a spot and no verse yet; asked: invited; null: neither.
      you: me && holds(me, t) ? me.state : me?.state === 'asked' ? 'asked' : null, yourDue: me && holds(me, t) && me.state === 'in' ? me.due_at : null, yourNote: me?.state === 'sent' ? me.note : '',
      people: on.map((s) => ({ who: person(s, 'u', t), sent: s.state === 'sent', ms: s.ms, dueAt: inside ? s.due_at : null, note: host ? s.note : '', verse: inside && s.verse_key ? `/v1/cyphers/${c.id}/verses/${s.u_handle}?at=${s.sent_at}` : null })),
      asked: host ? all.filter((s) => s.state === 'asked').map((s) => person(s, 'u', t)) : [],
    };
  });
}
const view = async (env, id, viewer) => (await cypherViews(env, [await row(env, id)], viewer))[0];
const answer = async (env, id, viewer, status = 200) => json({ cypher: await view(env, id, viewer) }, status);

/** POST /v1/cyphers {title, beatId? | beatTitle, bpm, introBars, bars, spots, anyone, invite: [handles], join?: false} */
export async function createCypher(request, env) {
  const user = await requireUser(request, env), b = await body(request), t = now(env);
  const title = str(b.title, { min: 1, max: 60, name: 'title' });
  const bpm = Number(b.bpm);
  if (!Number.isFinite(bpm) || bpm < 40 || bpm > 240) fail(400, 'bad_bpm', 'Say how fast the beat is, from 40 to 240 BPM');
  const bars = Number(b.bars), intro = int(b.introBars ?? 0, { min: 0, max: 64, name: 'intro' }), spots = int(b.spots, { min: 2, max: C.spots, name: 'spots' });
  if (!C.bars.includes(bars)) fail(400, 'bad_bars', `A verse has ${C.bars.join(', ')} bars`);
  if ((spots * bars * 240_000) / bpm > C.longestMs) fail(400, 'too_long', 'That would be longer than a song can be. Fewer spots or fewer bars');
  const open = (await env.DB.prepare(`SELECT COUNT(*) n FROM cyphers WHERE host_id = ? AND status IN ('draft', 'open')`).bind(user.id).first()).n;
  if (open >= C.openPerHost) fail(409, 'cypher_limit', `You can run ${C.openPerHost} cyphers at a time. Finish one first`);
  let beat = null;
  if (b.beatId) {
    beat = await env.DB.prepare(`SELECT id, title, user_id, duration_ms FROM beats WHERE id = ? AND status = 'live'`).bind(String(b.beatId)).first();
    if (!beat || (beat.user_id !== user.id && (await blockedEither(env, user.id, beat.user_id)))) fail(404, 'no_beat', "That beat isn't there any more");
    if (((intro + bars) * 240_000) / bpm > beat.duration_ms + 400) fail(400, 'beat_short', 'The beat is shorter than that. Fewer bars, or start sooner');
  } else if (b.rightsOk !== true) fail(400, 'rights_required', 'Confirm the beat is yours to share');
  const invite = await invited(env, user, b.invite);
  const id = newId('y_');
  await runAll(env, [
    env.DB.prepare(`INSERT INTO cyphers (id, host_id, title, status, beat_id, beat_title, bpm, intro_bars, bars, spots, anyone, created_at, updated_at, closes_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, user.id, title, beat ? 'open' : 'draft', beat?.id ?? null, beat ? beat.title : str(b.beatTitle || 'Beat', { min: 1, max: 80, name: 'beat' }), bpm, intro, bars, spots, b.anyone === false ? 0 : 1, t, t, t + C.openDays * DAY),
    b.join !== false && env.DB.prepare(`INSERT INTO cypher_spots (cypher_id, user_id, state, place, created_at) VALUES (?, ?, 'in', 1, ?)`).bind(id, user.id, t),
    ...asking(env, user, { id, title, status: beat ? 'open' : 'draft' }, invite, t),
  ]);
  return answer(env, id, user, 201);
}

async function invited(env, user, list) {
  if (!Array.isArray(list) || !list.length) return [];
  if (list.length > C.invites) fail(400, 'too_many', `Up to ${C.invites} people at a time`);
  const out = [];
  for (const h of list) {
    const u = await userByHandle(env, String(h).replace(/^@/, ''));
    if (u.id !== user.id && (await blockedEither(env, user.id, u.id))) fail(404, 'no_user', `Nobody is called @${String(h).slice(0, 30)}`);
    if (u.id !== user.id && !out.some((x) => x.id === u.id)) out.push(u);
  }
  return out;
}
const asking = (env, user, c, people, t) => people.flatMap((p) => [
  env.DB.prepare(`INSERT INTO cypher_spots (cypher_id, user_id, state, created_at) VALUES (?, ?, 'asked', ?) ON CONFLICT (cypher_id, user_id) DO UPDATE SET state = 'asked', created_at = excluded.created_at WHERE cypher_spots.state IN ('left', 'out', 'in')
                    AND NOT (cypher_spots.state = 'in' AND (cypher_spots.due_at IS NULL OR cypher_spots.due_at > excluded.created_at))`).bind(c.id, p.id, t),
  c.status === 'open' && notice(env, { to: p.id, key: `cypher:${c.id}`, kind: 'cypher_ask', actor: user.id, ref: c.id, body: c.title }),
]);

/** GET /v1/cyphers?tab=open|mine */
export async function listCyphers(request, env, url) {
  const user = await requireUser(request, env), t = now(env);
  let rows;
  if (url.searchParams.get('tab') === 'mine') {
    rows = (await env.DB.prepare(
      `SELECT c.* FROM cyphers c WHERE c.status IN ('draft', 'open', 'posted') AND (c.host_id = ?1 OR (c.status != 'draft' AND c.id IN (SELECT s.cypher_id FROM cypher_spots s WHERE s.user_id = ?1 AND (s.state = 'asked' OR ${HOLDS('?2')}))))
        ORDER BY c.status = 'posted', c.updated_at DESC LIMIT 40`).bind(user.id, t).all()).results;
  } else {
    rows = (await env.DB.prepare(
      `SELECT c.* FROM cyphers c WHERE c.status = 'open' AND c.anyone = 1 AND c.closes_at > ?1 AND (SELECT COUNT(*) FROM cypher_spots s WHERE s.cypher_id = c.id AND ${HOLDS('?1')}) < c.spots
          AND c.host_id != ?2 AND NOT EXISTS (SELECT 1 FROM cypher_spots s WHERE s.cypher_id = c.id AND s.user_id = ?2 AND (s.state = 'out' OR ${HOLDS('?1')})) ORDER BY c.created_at DESC LIMIT 60`).bind(t, user.id).all()).results;
  }
  const hidden = new Set(await hiddenIds(env, user.id));
  return json({ cyphers: await cypherViews(env, rows.filter((c) => !hidden.has(c.host_id)).slice(0, 40), user) });
}

export async function getCypher(request, env, id) {
  const user = await requireUser(request, env);
  await seen(env, user, id);
  return answer(env, id, user);
}

/** POST /v1/cyphers/:id/join. The one line that counts and takes the spot keeps two people from taking the last one. */
export async function joinCypher(request, env, id) {
  const user = await requireUser(request, env), { c, spot, host } = await seen(env, user, id), t = now(env);
  if (c.status !== 'open' || (c.closes_at <= t && !host)) fail(409, 'cypher_done', 'This cypher is closed');
  if (spot && holds(spot, t)) return answer(env, id, user);
  if (spot?.state === 'out') fail(403, 'not_open', "This one isn't open to you");
  if (!c.anyone && !host && spot?.state !== 'asked' && spot?.state !== 'in') fail(403, 'not_open', "This one isn't open to you");
  const busy = (await env.DB.prepare(`SELECT COUNT(*) n FROM cypher_spots s JOIN cyphers c ON c.id = s.cypher_id AND c.status = 'open' WHERE s.user_id = ? AND s.state = 'in' AND s.due_at > ?`).bind(user.id, t).first()).n;
  if (busy >= C.spotsHeld) fail(409, 'spot_limit', `You hold ${busy} spots without a verse. Send one first`);
  const r = await env.DB.prepare(
    `INSERT INTO cypher_spots (cypher_id, user_id, state, place, due_at, created_at)
     SELECT c.id, ?2, 'in', (SELECT COALESCE(MAX(place), 0) + 1 FROM cypher_spots WHERE cypher_id = c.id), ?3, ?4 FROM cyphers c
      WHERE c.id = ?1 AND c.status = 'open' AND (SELECT COUNT(*) FROM cypher_spots s WHERE s.cypher_id = c.id AND s.user_id != ?2 AND ${HOLDS('?4')}) < c.spots
     ON CONFLICT (cypher_id, user_id) DO UPDATE SET state = 'in', place = excluded.place, due_at = excluded.due_at, note = ''`,
  ).bind(id, user.id, host ? null : t + C.holdHours * HOUR, t).run();
  if (!r.meta.changes) fail(409, 'cypher_full', 'Every spot is taken');
  await runAll(env, [
    env.DB.prepare(`UPDATE cyphers SET updated_at = ? WHERE id = ?`).bind(t, id),
    env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(user.id, `cypher:${id}`),
    notice(env, { to: c.host_id, key: `cypher-in:${id}`, kind: 'cypher_in', actor: user.id, ref: id, body: c.title }),
  ]);
  return answer(env, id, user);
}

/** POST /v1/cyphers/:id/leave: gives the spot back, or says no to being asked. The verse goes too. */
export async function leaveCypher(request, env, id) {
  const user = await requireUser(request, env), c = await row(env, id), spot = await mine(env, id, user.id);
  if (!spot || !['asked', 'in', 'sent'].includes(spot.state)) fail(404, 'no_cypher', "You aren't in that one");
  if (c.status === 'posted') fail(409, 'cypher_done', 'It is posted. Take yourself off on the song itself');
  await out(env, c, spot, spot.state === 'asked' ? 'no' : 'left');
  return json({ ok: true });
}
async function out(env, c, spot, state) {
  await drop(env, [spot.verse_key]);
  await dropPieces(env, `${c.id}:${spot.user_id}`);
  await runAll(env, [
    env.DB.prepare(`UPDATE cypher_spots SET state = ?, verse_key = NULL, ms = 0, note = '', due_at = NULL, sent_at = NULL WHERE cypher_id = ? AND user_id = ?`).bind(state, c.id, spot.user_id),
    env.DB.prepare(`UPDATE cyphers SET updated_at = ? WHERE id = ?`).bind(now(env), c.id),
    env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(spot.user_id, `cypher:${c.id}`),
  ]);
}

/** POST /v1/cyphers/:id/invite {handles} */
export async function inviteTo(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), b = await body(request);
  const people = await invited(env, user, b.handles), waiting = (await env.DB.prepare(`SELECT COUNT(*) n FROM cypher_spots WHERE cypher_id = ? AND state = 'asked'`).bind(id).first()).n;
  if (waiting + people.length > C.invites) fail(429, 'too_many', `${waiting} people haven't answered yet`);
  await runAll(env, asking(env, user, c, people, now(env)));
  return answer(env, id, user);
}

// The beat and the verses -------------------------------------------------------

/** GET /v1/cyphers/:id/beat: for whoever may see the cypher. */
export async function cypherBeat(request, env, id) {
  const user = await requireUser(request, env), { c } = await seen(env, user, id);
  const key = c.beat_key ?? (c.beat_id ? (await env.DB.prepare(`SELECT audio_key FROM beats WHERE id = ? AND status = 'live'`).bind(c.beat_id).first())?.audio_key : null);
  if (!key) fail(404, 'no_beat', "The beat isn't there any more");
  return serveObject(request, env, key);
}

async function keepBeat(env, user, c, upload) {
  const t = now(env);
  await store(env, user, {
    kind: 'cypher', upload, type: 'audio/ogg',
    link: (key) => [env.DB.prepare(`UPDATE cyphers SET beat_key = ?, status = 'open', updated_at = ? WHERE id = ? AND status = 'draft'`).bind(key, t, c.id)],
    linked: [`SELECT 1 FROM cyphers WHERE id = ? AND status = 'open'`, c.id],
    refuse: () => fail(409, 'cypher_done', 'This cypher is done'),
  });
  // Now there is something to come to.
  const asked = (await env.DB.prepare(`SELECT user_id FROM cypher_spots WHERE cypher_id = ? AND state = 'asked'`).bind(c.id).all()).results;
  await runAll(env, asked.map((a) => notice(env, { to: a.user_id, key: `cypher:${c.id}`, kind: 'cypher_ask', actor: user.id, ref: c.id, body: c.title })));
}

async function keepVerse(env, user, c, ms, upload) {
  const t = now(env), was = await mine(env, c.id, user.id);
  await store(env, user, {
    kind: 'cypher', upload, type: 'audio/ogg',
    link: (key) => [
      env.DB.prepare(`UPDATE cypher_spots SET state = 'sent', verse_key = ?1, ms = ?2, sent_at = ?3, due_at = NULL, note = '' WHERE cypher_id = ?4 AND user_id = ?5 AND state IN ('in', 'sent') AND EXISTS (SELECT 1 FROM cyphers WHERE id = ?4 AND status = 'open')`).bind(key, ms, t, c.id, user.id),
      env.DB.prepare(`UPDATE cyphers SET updated_at = ? WHERE id = ?`).bind(t, c.id),
    ],
    linked: [`SELECT 1 FROM cypher_spots WHERE cypher_id = ? AND user_id = ? AND state = 'sent' AND sent_at = ?`, c.id, user.id, t],
    refuse: () => fail(409, 'cypher_done', 'This cypher closed while your verse was on its way'),
  });
  await drop(env, [was?.verse_key]);
  const n = (await env.DB.prepare(`SELECT COUNT(*) n FROM cypher_spots WHERE cypher_id = ? AND state = 'sent'`).bind(c.id).first()).n;
  await runAll(env, [notice(env, { to: c.host_id, key: `cypher-verse:${c.id}`, kind: n >= c.spots ? 'cypher_ready' : 'cypher_verse', actor: user.id, ref: c.id, body: c.title })]);
}

/** PUT /v1/cyphers/:id/beat and /verse?ms=, whole or in pieces. */
export async function sendTo(request, env, url, id, part, piece, put = true) {
  const user = await requireUser(request, env);
  const beat = part === 'beat', c = beat ? await hosted(env, user, id, 'draft') : (await seen(env, user, id)).c;
  let ms = 0;
  if (!beat) {
    const spot = await mine(env, id, user.id), t = now(env);
    if (c.status !== 'open') fail(409, 'cypher_done', 'This cypher is closed');
    if (!spot || !['in', 'sent'].includes(spot.state)) fail(403, 'no_spot', 'Take a spot first');
    // Time was up: it is still theirs while nobody else has taken it.
    if (!holds(spot, t) && (await env.DB.prepare(`SELECT COUNT(*) n FROM cypher_spots s WHERE s.cypher_id = ?1 AND s.user_id != ?2 AND ${HOLDS('?3')}`).bind(id, user.id, t).first()).n >= c.spots) fail(409, 'cypher_full', 'Your time was up and somebody took the spot');
    ms = int(url.searchParams.get('ms'), { min: 1000, max: verseMs(c) + Math.round((C.aroundBars * 240_000) / c.bpm) + 2000, name: 'length' });
  }
  const most = beat ? RULES.maxBeatBytes : C.verseBytes, whole = (u, upload) => (beat ? keepBeat(env, u, c, upload) : keepVerse(env, u, c, ms, upload)), of = beat ? id : `${id}:${user.id}`;
  if (piece) return put ? addPiece(request, env, of, part, url, { most, check: isOpus, whole }) : piecesSoFar(env, of, part, url);
  const upload = await incomingOpus(request, most);
  await whole(user, upload);
  return json({ ok: true, bytes: upload.size });
}

/** GET /v1/cyphers/:id/verses/:handle: for who is in it. */
export async function getVerse(request, env, id, handle) {
  const user = await requireUser(request, env), { c, spot, host } = await seen(env, user, id);
  if (!host && !(spot && holds(spot, now(env)))) fail(403, 'not_yours', 'Verses are for who is in it until the song is out');
  const v = await env.DB.prepare(`SELECT s.verse_key k FROM cypher_spots s JOIN users u ON u.id = s.user_id WHERE s.cypher_id = ? AND u.handle = ? AND s.state = 'sent'`).bind(c.id, handle.toLowerCase()).first();
  if (!v?.k) fail(404, 'no_verse', "That verse isn't there any more");
  return serveObject(request, env, v.k);
}

// The host ----------------------------------------------------------------------

/** PUT /v1/cyphers/:id/order {handles}: who comes when. */
export async function orderCypher(request, env, id) {
  const user = await requireUser(request, env);
  await hosted(env, user, id);
  const list = (await body(request)).handles;
  if (!Array.isArray(list) || list.length > 40) fail(400, 'bad_order');
  await runAll(env, list.map((h, i) => env.DB.prepare(`UPDATE cypher_spots SET place = ? WHERE cypher_id = ? AND user_id = (SELECT id FROM users WHERE handle = ?)`).bind(i + 1, id, String(h).toLowerCase())));
  return answer(env, id, user);
}

/** POST /v1/cyphers/:id/person {handle, do: 'again' | 'out', note?} */
export async function onPerson(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id), b = await body(request);
  const who = await userByHandle(env, String(b.handle || '')), spot = await mine(env, id, who.id);
  if (!spot || !['asked', 'in', 'sent'].includes(spot.state)) fail(404, 'no_user', "They aren't in it");
  if (b.do === 'out') {
    await out(env, c, spot, 'out');
  } else if (b.do === 'again') {
    // What they sent stays good until the new one is here.
    if (spot.state !== 'sent' || who.id === user.id) fail(409, 'no_verse', 'There is no verse yet');
    await runAll(env, [
      env.DB.prepare(`UPDATE cypher_spots SET note = ? WHERE cypher_id = ? AND user_id = ?`).bind(b.note ? str(b.note, { max: 200, name: 'note' }) : 'One more take, please', id, who.id),
      notice(env, { to: who.id, key: `cypher:${id}`, kind: 'cypher_again', actor: user.id, ref: id, body: c.title }),
    ]);
  } else fail(400, 'bad_action');
  return answer(env, id, user);
}

/** DELETE /v1/cyphers/:id: the host calls it off. */
export async function endCypher(request, env, id) {
  const user = await requireUser(request, env), c = await hosted(env, user, id, null);
  if (!['draft', 'open'].includes(c.status)) fail(409, 'cypher_done', 'This cypher is done');
  const people = (await env.DB.prepare(`SELECT user_id FROM cypher_spots WHERE cypher_id = ? AND state IN ('in', 'sent')`).bind(id).all()).results;
  await env.DB.prepare(`UPDATE cyphers SET status = 'ended', updated_at = ? WHERE id = ?`).bind(now(env), id).run();
  await runAll(env, [env.DB.prepare(`DELETE FROM notices WHERE ref = ? AND kind LIKE 'cypher%'`).bind(id), ...people.map((p) => notice(env, { to: p.user_id, key: `cypher:${id}`, kind: 'cypher_off', actor: user.id, ref: null, body: c.title }))]);
  await clear(env, c);
  return json({ ok: true });
}

// The song ----------------------------------------------------------------------

/** For POST /v1/tracks {cypherId}: the host's own, open, with verses in it. */
export async function cypherFor(env, user, id) {
  const c = await hosted(env, user, String(id));
  if ((await env.DB.prepare(`SELECT COUNT(*) n FROM cypher_spots WHERE cypher_id = ? AND state = 'sent'`).bind(c.id).first()).n < 2) fail(409, 'no_verse', 'A cypher takes at least two verses');
  return c;
}

/** When the song goes up: everyone with a verse is on it, in their order, and hears of it. Taking the spot was their yes. */
export async function cypherSong(env, user, track, t) {
  if (!track.cypher_id) return [];
  const c = await env.DB.prepare(`SELECT * FROM cyphers WHERE id = ? AND host_id = ? AND status = 'open'`).bind(track.cypher_id, user.id).first();
  if (!c) return [];
  const on = (await env.DB.prepare(
    `SELECT s.user_id FROM cypher_spots s JOIN users u ON u.id = s.user_id AND u.banned = 0 WHERE s.cypher_id = ?1 AND s.state = 'sent' AND s.user_id != ?2
        AND NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.blocker_id = ?2 AND b.blocked_id = s.user_id) OR (b.blocker_id = s.user_id AND b.blocked_id = ?2)) ORDER BY s.place LIMIT ?3`).bind(c.id, user.id, RULES.featsPerTrack).all()).results;
  return [
    env.DB.prepare(`UPDATE cyphers SET status = 'posted', track_id = ?, updated_at = ? WHERE id = ?`).bind(track.id, t, c.id),
    env.DB.prepare(`DELETE FROM notices WHERE ref = ? AND kind LIKE 'cypher%'`).bind(c.id),
    ...on.flatMap((p, i) => [
      env.DB.prepare(`INSERT OR IGNORE INTO track_feats (track_id, user_id, created_at) VALUES (?, ?, ?)`).bind(track.id, p.user_id, t + i),
      env.DB.prepare(`DELETE FROM feat_asks WHERE track_id = ? AND user_id = ?`).bind(track.id, p.user_id),
      notice(env, { to: p.user_id, key: `cypher:${c.id}`, kind: 'cypher_posted', actor: user.id, track: track.id, ref: c.id, body: c.title }),
    ]),
  ];
}

// What is left behind -----------------------------------------------------------

async function clear(env, c) {
  const keys = (await env.DB.prepare(`SELECT verse_key k, user_id FROM cypher_spots WHERE cypher_id = ?`).bind(c.id).all()).results;
  await drop(env, [c.beat_key, ...keys.map((k) => k.k)]);
  await runAll(env, [env.DB.prepare(`UPDATE cypher_spots SET verse_key = NULL WHERE cypher_id = ?`).bind(c.id), env.DB.prepare(`UPDATE cyphers SET beat_key = NULL WHERE id = ?`).bind(c.id)]);
}

/** Verses of a song that is out go after two weeks; a cypher nobody finished ends a month after it closed. */
export async function sweepCyphers(env) {
  const t = now(env);
  await env.DB.batch([
    env.DB.prepare(`UPDATE cyphers SET status = 'ended', updated_at = ?1 WHERE (status = 'open' AND closes_at < ?2) OR (status = 'draft' AND created_at < ?3)`).bind(t, t - C.lateDays * DAY, t - DAY),
  ]);
  const old = (await env.DB.prepare(
    `SELECT * FROM cyphers c WHERE (status = 'ended' OR (status IN ('posted', 'removed') AND updated_at < ?)) AND (beat_key IS NOT NULL OR EXISTS (SELECT 1 FROM cypher_spots s WHERE s.cypher_id = c.id AND s.verse_key IS NOT NULL)) LIMIT 5`).bind(t - C.keepDays * DAY).all()).results;
  for (const c of old) await clear(env, c);
}
