import * as ambassador from './ambassador.js';
// Stage 1: songs, uploads, plays, likes, reactions and comments.
// A song goes up as Ogg Opus at 128 kbps with a 30-second preview at 96 kbps.
// The full-quality master never leaves the phone.

import { fail, json, privateJson, body, now, newId, str, int, dayOf, weekOf, HOUR, bucket, marks, forget, flag } from './util.js';
import { requireUser, rank } from './auth.js';
import { held } from './safety.js';
import { logged } from './team.js';
import { RULES, REACTIONS, GENRES } from './rules.js';
import { prize } from './rewards.js';
import { allowance } from './members.js';
import { grownSql } from './age.js';
import { hiddenFromSql, blockedEither } from './graph.js';
import { trackView, trackViews, sealedSql, person, personCols } from './views.js';
import { notice, runAll, milestone } from './notices.js';
import { setPicture, dropPicture } from './media.js';
import { placeOf } from './stats.js';
import { store, incoming, drop, checkRoom } from './storage.js';
import { addPiece, dropPieces, piecesSoFar } from './pieces.js';
import { cypherFor, cypherSong } from './cyphers.js';
import { sharedFor, sharedSong } from './shared.js';
import { rewardInviter } from './career.js';
import { unjudge } from './judge.js';
import { queued, again, letGo, cleanFacts, goingFor } from './barvis.js';
import { outcomeOf } from './listener/map.js';
import { countMap } from './listener/mapcount.js';
import { cleanTags, genreOf, kindsOf, forgetTags } from './kinds.js';
import { detailsWith, roomToSay, say } from './music/profile.js';

export { trackView };

/** #hashtags in a text, lower case and without the #. */
export function tagsIn(text) {
  const out = new Set();
  for (const m of String(text).matchAll(/#([\p{L}\p{N}_]{2,30})/gu)) {
    out.add(m[1].toLowerCase());
    if (out.size >= RULES.tagsPerTrack) break;
  }
  return [...out];
}

/** @handles in a text. */
export function handlesIn(text) {
  const out = new Set();
  for (const m of String(text).matchAll(/@([a-z0-9_]{3,20})/gi)) {
    out.add(m[1].toLowerCase());
    if (out.size >= 5) break;
  }
  return [...out];
}

/** Activity lines for the people a text mentions, except [skip]; with [among], only people in that room. */
export async function mentions(env, text, from, { key, track = null, ref = null, skip = [], among = null }) {
  const handles = handlesIn(text);
  if (!handles.length) return [];
  const rows = (await env.DB.prepare(
    `SELECT id FROM users WHERE handle IN (${marks(handles)}) AND banned = 0
        AND id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?) AND id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?)
        ${among ? 'AND id IN (SELECT user_id FROM room_members WHERE room_id = ?)' : ''}`,
  ).bind(...handles, from.id, from.id, ...(among ? [among] : [])).all()).results;
  return rows.filter((r) => r.id !== from.id && !skip.includes(r.id))
    .map((r) => notice(env, { to: r.id, key: `mention:${key}`, kind: 'mention', actor: from.id, track, ref, body: text }));
}

export const genre = (value) => (value === undefined || value === null || value === '' ? ''
  : GENRES.includes(value) ? value : fail(400, 'bad_genre'));

/** When it hits: three letters each, at most two thousand of them (web/public/js/beat.js). */
const hitText = (value) => (typeof value === 'string' && value.length <= 6000 && /^([\w-]{3})*$/.test(value) ? value : '');
export const peaks = (value) => (typeof value === 'string' && /^[0-9a-z]{0,160}$/.test(value) ? value : '');

/** The people named as being on a song. Anyone can be named: it takes their yes to put them on it. */
async function namedIds(env, user, list) {
  if (!Array.isArray(list) || !list.length) return [];
  if (list.length > RULES.featsPerTrack) fail(400, 'too_many_feats', `Up to ${RULES.featsPerTrack + 1} artists on a song`);
  const out = [];
  for (const h of list) {
    const handle = String(h).replace(/^@/, '').toLowerCase();
    const u = await env.DB.prepare(`SELECT id, handle FROM users u WHERE handle = ? AND banned = 0 AND ${grownSql('u')}`).bind(handle).first();
    // Whoever has blocked them, or is blocked, isn't there for them.
    if (!u || (u.id !== user.id && (await blockedEither(env, user.id, u.id)))) fail(404, 'no_user', `Nobody is called @${handle.slice(0, 30)}`);
    if (u.id !== user.id && !out.some((x) => x.id === u.id)) out.push(u);
  }
  return out;
}

/** Names of people on a song who aren't here, as they are kept. */
function guestNames(list, named = 0) {
  if (!Array.isArray(list) || !list.length) return '';
  const out = [];
  for (const x of list) {
    const name = str(String(x).replace(/\s+/g, ' ').trim().replace(/^@/, ''), { min: 1, max: 40, name: 'name' });
    if (!out.some((o) => o.toLowerCase() === name.toLowerCase())) out.push(name);
  }
  if (out.length + named > RULES.featsPerTrack) fail(400, 'too_many_feats', `Up to ${RULES.featsPerTrack + 1} artists on a song`);
  return JSON.stringify(out);
}

/** Asks [people] onto a song, as statements. [track] is it, or its id while it is being made. */
async function asking(env, user, id, people, t, live) {
  if (!people.length) return [];
  const [open, day, before] = (await env.DB.batch([
    env.DB.prepare(`SELECT COUNT(*) n FROM feat_asks WHERE by_id = ? AND status = 'asked'`).bind(user.id),
    env.DB.prepare(`SELECT COUNT(*) n FROM feat_asks WHERE by_id = ? AND created_at > ?`).bind(user.id, t - 24 * HOUR),
    env.DB.prepare(`SELECT user_id, created_at FROM feat_asks WHERE track_id = ? AND status = 'no'`).bind(id),
  ])).map((r) => r.results);
  if (open[0].n + people.length > RULES.tagsAsked) fail(429, 'tag_limit', `${open[0].n} people you asked onto songs haven't answered yet`);
  if (day[0].n + people.length > RULES.tagsPerDay) fail(429, 'tag_limit', 'That was a lot of people for one day. Try again tomorrow');
  for (const p of people) {
    const no = before.find((x) => x.user_id === p.id);
    if (no && t - no.created_at < RULES.tagAgainDays * 24 * HOUR) fail(409, 'said_no', `@${p.handle} doesn't want to be on this one`);
  }
  return people.flatMap((p, i) => [
    env.DB.prepare(`INSERT INTO feat_asks (track_id, user_id, by_id, status, created_at) VALUES (?1, ?2, ?3, 'asked', ?4)
                    ON CONFLICT (track_id, user_id) DO UPDATE SET status = 'asked', created_at = excluded.created_at`).bind(id, p.id, user.id, t + i),
    live && notice(env, { to: p.id, key: `feat:${id}`, kind: 'feat_ask', actor: user.id, track: id }),
  ]);
}

const tagText = (list) => (list.length ? JSON.stringify(list) : '');

const setTags = (env, id, text, t) => [
  env.DB.prepare(`DELETE FROM track_tags WHERE track_id = ?`).bind(id),
  ...tagsIn(text).map((tag) => env.DB.prepare(`INSERT OR IGNORE INTO track_tags (tag, track_id, created_at) VALUES (?, ?, ?)`).bind(tag, id, t)),
];

/**
 * POST /v1/tracks {title, durationMs, description?, lyrics?, genre?, explicit?, peaks?,
 * beatId?, beatCredit?, feats?: [handles], guests?: [names], contestId?, battle?, sound?: [tags],
 * writing?: [tags], goingFor?, facts?, hits?, barvis?: false}, or
 * {kind: 'photo', description?, feats?, guests?} for a post that is only a picture.
 * [feats] are asked when it goes up; [guests] are names of people who aren't here.
 */
export async function createTrack(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const photo = b.kind === 'photo';
  const title = photo ? '' : str(b.title, { min: 1, max: 80, name: 'title' });
  const description = b.description ? str(b.description, { max: 1000, name: 'description' }) : '';
  const lyrics = b.lyrics ? str(b.lyrics, { max: RULES.lyricsMax, name: 'lyrics' }) : '';
  const beatCredit = b.beatCredit ? str(b.beatCredit, { max: 80, name: 'beat credit' }) : '';
  const durationMs = photo ? 0 : int(b.durationMs, { min: 1000, max: RULES.maxTrackMs, name: 'length' });
  const t = now(env);
  await room24(env, user, t);
  if ((await env.DB.prepare(`SELECT COUNT(*) n FROM tracks WHERE user_id = ? AND created_at >= ?`).bind(user.id, t - 24 * HOUR).first()).n >= RULES.draftsPerDay) fail(429, 'upload_limit', 'That was a lot of tries for one day. Try again tomorrow');
  let beatId = null;
  if (b.beatId) {
    const beat = await env.DB.prepare(`SELECT id FROM beats WHERE id = ? AND status = 'live'`).bind(String(b.beatId)).first();
    beatId = beat?.id ?? null; // a beat taken down since is no reason to refuse the song
  }
  const kinds = { sound: photo ? [] : cleanTags(b.sound ?? []), writing: photo ? [] : cleanTags(b.writing ?? [], 'writing') }, tagged = b.sound !== undefined || b.writing !== undefined;
  const goal = photo ? '' : goingFor(b.goingFor), details = photo ? null : detailsWith(b.music);
  const cypher = b.cypherId && !photo ? await cypherFor(env, user, b.cypherId) : null;
  const shared = b.sharedId && !photo ? await sharedFor(env, user, b.sharedId) : null;
  if (cypher?.beat_id) beatId = cypher.beat_id;
  const people = await namedIds(env, user, b.feats);
  const guests = guestNames(b.guests, people.length);
  // Said before the phone spends its data on sending something that won't fit.
  if (Number(b.bytes) > 0) await checkRoom(env, user, Number(b.bytes));
  const id = newId('t_'), maps = !photo && flag(env, 'BARVIS_LEADS');
  const asks = await asking(env, user, id, people, t, false);
  await runAll(env, [
    env.DB.prepare(
      `INSERT INTO tracks (id, user_id, title, description, duration_ms, created_at, lyrics, genre, explicit, peaks, beat_id, beat_credit, battle_only, want_contest, kind, guests, sound_tags, writing_tags, going_for, facts, barvis_off, cypher_id, shared_id, hits)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(id, user.id, title, description, durationMs, t, lyrics, tagged ? genreOf(kinds) : genre(b.genre), b.explicit === true ? 1 : 0, peaks(b.peaks),
      beatId, beatCredit, b.battle === true && !photo ? 1 : 0, b.contestId && !photo ? String(b.contestId) : null, photo ? 'photo' : 'song', guests,
      tagText(kinds.sound), tagText(kinds.writing), goal, photo ? '' : cleanFacts(b.facts, { map: maps, durationMs }), b.barvis === false ? 1 : 0, cypher?.id ?? null, shared?.id ?? null, photo ? '' : hitText(b.hits)),
    ...setTags(env, id, description, t),
    ...asks,
  ]);
  if (details) await say(env, id, 'artist', details, { by: user.id });
  if (maps) await countMap(env, outcomeOf(b.facts, b.mapped, durationMs));
  return json({ id, audioUpload: `/v1/tracks/${id}/audio`, previewUpload: `/v1/tracks/${id}/preview` }, 201);
}

/** Whoever may say when a song hits that was posted before anybody measured it: its people, and the team. */
const mayMeasure = async (env, user, t) => t.user_id === user.id || rank(user) > 0 || !!(await env.DB.prepare(`SELECT 1 FROM track_feats WHERE track_id = ? AND user_id = ?`).bind(t.id, user.id).first());

/** GET /v1/tracks/:id/hits: for the cover to move with, asked for when it plays. */
export async function getHits(request, env, id) {
  const user = await requireUser(request, env);
  const t = await env.DB.prepare(`SELECT id, user_id, hits FROM tracks WHERE id = ? AND status = 'live'`).bind(id).first() || fail(404, 'no_track');
  return json(t.hits ? { hits: t.hits } : { hits: '', measure: await mayMeasure(env, user, t) }, 200, { 'cache-control': t.hits ? 'private, max-age=86400' : 'no-store' });
}

/** PUT /v1/tracks/:id/hits {hits}: once, for a song that has none. */
export async function putHits(request, env, id) {
  const user = await requireUser(request, env), b = await body(request);
  const t = await env.DB.prepare(`SELECT id, user_id, hits FROM tracks WHERE id = ? AND status = 'live' AND kind = 'song'`).bind(id).first() || fail(404, 'no_track');
  if (!(await mayMeasure(env, user, t))) fail(403, 'not_yours');
  const hits = hitText(b.hits) || fail(400, 'bad_field');
  await env.DB.prepare(`UPDATE tracks SET hits = ? WHERE id = ? AND hits = ''`).bind(hits, id).run();
  return json({ ok: true });
}

/** Whether one more song may go up today. What counts is what went up: a try the line cut short doesn't, a song taken down again does. */
async function room24(env, user, t) {
  const most = allowance(env, user).uploads;
  const up = (await env.DB.prepare(`SELECT COUNT(*) n FROM tracks WHERE user_id = ? AND live_at >= ?`).bind(user.id, t - 24 * HOUR).first()).n;
  if (up >= most) fail(429, 'upload_limit', `Up to ${most} songs a day`);
}

/** An Ogg page that carries an Opus stream: "OggS" then "OpusHead" in the first page. */
export function looksLikeOggOpus(bytes) {
  if (bytes.length < 47) return false;
  const tag = String.fromCharCode(...bytes.slice(0, 4));
  if (tag !== 'OggS') return false;
  const head = String.fromCharCode(...bytes.slice(28, 36));
  return head === 'OpusHead';
}

/** An upload that has to be Ogg Opus of at most [limit] bytes. */
export const isOpus = (head) => { if (!looksLikeOggOpus(head)) fail(415, 'not_opus', 'Songs go up as Ogg Opus'); };
export const incomingOpus = (request, limit) => incoming(request, limit, isOpus);

async function ownTrack(env, user, id) {
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(id).first();
  if (!track || track.status === 'removed') fail(404, 'no_track');
  if (track.user_id !== user.id) fail(403, 'not_yours');
  if (track.status === 'hidden' && (await held(env, 'track', id))) fail(404, 'no_track');
  return track;
}

/** PUT /v1/tracks/:id/audio and /preview, body is the Ogg Opus file. */
export async function uploadPart(request, env, id, part) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  if (track.status !== 'uploading') fail(409, 'already_published');
  const upload = await incomingOpus(request, partMost(part));
  await keepPart(env, user, track, part, upload);
  return json({ ok: true, bytes: upload.size });
}

const partMost = (part) => (part === 'audio' ? RULES.maxUploadBytes : RULES.maxPreviewBytes);

/** GET and PUT /v1/tracks/:id/audio/piece and /preview/piece: the same file a piece at a time (pieces.js). */
export async function partPiece(request, env, url, id, part, put) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  if (track.status !== 'uploading') fail(409, 'already_published');
  if (!put) return piecesSoFar(env, id, part, url);
  return addPiece(request, env, id, part, url, { most: partMost(part), check: isOpus, whole: (u, upload) => keepPart(env, u, track, part, upload) });
}

async function keepPart(env, user, track, part, upload) {
  const audio = part === 'audio', { id } = track;
  await store(env, user, {
    kind: audio ? 'song' : 'preview',
    upload,
    type: 'audio/ogg',
    link: (key) => [audio
      ? env.DB.prepare(`UPDATE tracks SET audio_key = ?, bytes = ? WHERE id = ?`).bind(key, upload.size, id)
      : env.DB.prepare(`UPDATE tracks SET preview_key = ? WHERE id = ?`).bind(key, id)],
  });
  await drop(env, [audio ? track.audio_key : track.preview_key]); // sent again: the first one goes
}

/** PUT /v1/tracks/:id/cover, body is the picture; DELETE takes it off. */
export async function cover(request, env, id, on) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  if (!on && track.kind === 'photo') fail(409, 'no_picture', 'A photo post needs its picture');
  await setPicture(request, env, user, { kind: 'cover', table: 'tracks', column: 'cover', id, old: track.cover, on });
  return json({ track: await trackView(env, id, user.id, { lyrics: true }) });
}

/** POST /v1/tracks/:id/publish: live, and into the judge queue with its guarantee. */
export async function publish(request, env, id) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  if (track.status !== 'uploading') fail(409, 'already_published');
  const photo = track.kind === 'photo';
  if (photo ? !track.cover : !track.audio_key) fail(409, photo ? 'no_picture' : 'no_audio');
  const t = now(env);
  await room24(env, user, t);
  const [feats, beat] = await env.DB.batch([
    env.DB.prepare(`SELECT user_id FROM feat_asks WHERE track_id = ? AND status = 'asked'`).bind(id),
    env.DB.prepare(`SELECT id, user_id, title FROM beats WHERE id = ? AND status = 'live'`).bind(track.beat_id || ''),
  ]);
  const b = beat.results[0];
  let contest = null;
  if (track.want_contest) {
    contest = await env.DB.prepare(
      `SELECT id FROM contests WHERE id = ?1 AND status = 'live' AND starts_at <= ?2 AND ends_at > ?2
          AND NOT EXISTS (SELECT 1 FROM tracks WHERE contest_id = ?1 AND user_id = ?3 AND status = 'live')`,
    ).bind(track.want_contest, t, user.id).first();
  }
  // A battle verse is judged by the battle's voters, not by the judge queue.
  await runAll(env, [
    env.DB.prepare(`UPDATE tracks SET status = 'live', live_at = ?, guarantee_until = ?, contest_id = ?, want_contest = NULL WHERE id = ?`)
      .bind(t, track.battle_only || photo ? 0 : t + RULES.guaranteeHours * HOUR, contest?.id ?? null, id),
    ...feats.results.map((f) => notice(env, { to: f.user_id, key: `feat:${id}`, kind: 'feat_ask', actor: user.id, track: id })),
    b && notice(env, { to: b.user_id, key: `beat:${id}`, kind: 'beat_used', actor: user.id, track: id, ref: b.id, body: b.title }),
    // For the producer, once for every artist who makes something of it.
    b && b.user_id !== user.id && prize(env, b.user_id, RULES.prizes.beatUsed, 'beat_used', `${b.id}:${user.id}`),
    ...(await mentions(env, track.description, user, { key: id, track: id, skip: feats.results.map((f) => f.user_id) })),
    ...(await cypherSong(env, user, track, t)),
    ...(await sharedSong(env, user, track, t)),
    queued(env, user, track),
    forget(env, 'hot'),
  ]);
  await rewardInviter(env, user);
  return json({ track: await trackView(env, id, user.id, { lyrics: true }), enteredContest: !!contest });
}

/** PATCH /v1/tracks/:id {title?, description?, lyrics?, genre?, explicit?, beatCredit?, sound?, writing?, goingFor?, barvis?, feats?, guests?}: with feats, whoever isn't among them is off it. */
export async function editTrack(request, env, id) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  const b = await body(request);
  if (b.collabId !== undefined) {
    if (Object.keys(b).length !== 1) fail(400, 'collab_only', 'Change the project link separately');
    if (b.collabId !== null && (track.kind !== 'song' || track.status !== 'live' || track.battle_only || track.is_calibration ||
      typeof b.collabId !== 'string' || !await env.DB.prepare(
        "SELECT 1 FROM shared_songs WHERE id = ? AND host_id = ? AND status = 'open'"
      ).bind(b.collabId, user.id).first())) fail(403, 'bad_collab', 'Choose an active project you host');
    await env.DB.prepare('UPDATE tracks SET collab_id = ? WHERE id = ? AND user_id = ?').bind(b.collabId, id, user.id).run();
    return json({ collabId: b.collabId });
  }
  const t = now(env);
  const title = b.title !== undefined && track.kind === 'song' ? str(b.title, { min: 1, max: 80, name: 'title' }) : track.title;
  const description = b.description !== undefined ? str(b.description, { max: 1000, name: 'description' }) : track.description;
  const lyrics = b.lyrics !== undefined ? str(b.lyrics, { max: RULES.lyricsMax, name: 'lyrics' }) : track.lyrics;
  const credit = b.beatCredit !== undefined ? str(b.beatCredit, { max: 80, name: 'beat credit' }) : track.beat_credit;
  const song = track.kind === 'song', was = kindsOf(track), tagged = song && (b.sound !== undefined || b.writing !== undefined);
  const kinds = tagged ? { sound: b.sound !== undefined ? cleanTags(b.sound) : was.sound, writing: b.writing !== undefined ? cleanTags(b.writing, 'writing') : was.writing } : was;
  // An older app knows only the one genre: where that changes, it decides again.
  const plain = !tagged && b.genre !== undefined ? genre(b.genre) : null, fresh = plain !== null && plain !== track.genre;
  const goal = song && b.goingFor !== undefined ? goingFor(b.goingFor) : track.going_for;
  const details = song ? detailsWith(b.music) : null;
  if (details) await roomToSay(env, id);
  const off = b.barvis !== undefined ? (b.barvis === false ? 1 : 0) : track.barvis_off;
  const next = { ...track, lyrics, going_for: goal, barvis_off: off, genre: tagged ? genreOf(kinds) : plain ?? track.genre, sound_tags: tagged ? tagText(kinds.sound) : fresh ? '' : track.sound_tags, writing_tags: tagged ? tagText(kinds.writing) : fresh ? '' : track.writing_tags };
  const heardOther = lyrics !== track.lyrics || goal !== track.going_for || JSON.stringify(kindsOf(next)) !== JSON.stringify(was);
  const stmts = [
    env.DB.prepare(`UPDATE tracks SET title = ?, description = ?, lyrics = ?, genre = ?, explicit = ?, beat_credit = ?, sound_tags = ?, writing_tags = ?, going_for = ?, barvis_off = ? WHERE id = ?`)
      .bind(title, description, lyrics, next.genre,
        b.explicit !== undefined ? (b.explicit === true ? 1 : 0) : track.explicit, credit, next.sound_tags, next.writing_tags, goal, off, id),
    ...(off && !track.barvis_off ? await letGo(env, 'track_id = ?', id) : []),
    heardOther && (await again(env, user, next)),
    ...(description !== track.description ? setTags(env, id, description, track.live_at || t) : []),
  ];
  if (b.feats !== undefined || b.guests !== undefined) {
    const [on, asked] = (await env.DB.batch([
      env.DB.prepare(`SELECT user_id FROM track_feats WHERE track_id = ?`).bind(id),
      env.DB.prepare(`SELECT user_id FROM feat_asks WHERE track_id = ? AND status = 'asked'`).bind(id),
    ])).map((r) => r.results.map((x) => x.user_id));
    let many = on.length + asked.length;
    if (b.feats !== undefined) {
      const people = await namedIds(env, user, b.feats);
      const wanted = new Set(people.map((p) => p.id));
      many = wanted.size;
      for (const f of on.filter((x) => !wanted.has(x))) stmts.push(env.DB.prepare(`DELETE FROM track_feats WHERE track_id = ? AND user_id = ?`).bind(id, f));
      for (const f of asked.filter((x) => !wanted.has(x))) {
        stmts.push(env.DB.prepare(`DELETE FROM feat_asks WHERE track_id = ? AND user_id = ? AND status = 'asked'`).bind(id, f), env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(f, `feat:${id}`));
      }
      stmts.push(...(await asking(env, user, id, people.filter((p) => !on.includes(p.id) && !asked.includes(p.id)), t, track.status === 'live')));
    }
    const guests = guestNames(b.guests !== undefined ? b.guests : JSON.parse(track.guests || '[]'), many);
    if (guests !== track.guests) stmts.push(env.DB.prepare(`UPDATE tracks SET guests = ? WHERE id = ?`).bind(guests, id));
  }
  await runAll(env, stmts);
  if (details) await say(env, id, 'artist', details, { by: user.id });
  return json({ track: await trackView(env, id, user.id, { lyrics: true }) });
}

/** POST /v1/tracks/:id/feat: a yes to being on a song. It is on their page from here on. */
export async function acceptFeat(request, env, id) {
  const user = await requireUser(request, env);
  const row = await env.DB.prepare(
    `SELECT a.by_id, EXISTS(SELECT 1 FROM assignments s WHERE s.track_id = a.track_id AND s.judge_id = a.user_id AND s.status IN ('open', 'rated')) judged
       FROM feat_asks a JOIN tracks t ON t.id = a.track_id AND t.status = 'live' WHERE a.track_id = ? AND a.user_id = ?`,
  ).bind(id, user.id).first();
  if (!row || (await blockedEither(env, user.id, row.by_id))) fail(404, 'no_ask', 'Nobody is asking you onto this one any more');
  const t = now(env);
  await runAll(env, [
    // Nobody rates a song they are on, whichever of the two came first.
    ...(row.judged ? unjudge(env, id, user.id) : []),
    env.DB.prepare(`INSERT OR IGNORE INTO track_feats (track_id, user_id, created_at) VALUES (?, ?, ?)`).bind(id, user.id, t),
    env.DB.prepare(`DELETE FROM feat_asks WHERE track_id = ? AND user_id = ?`).bind(id, user.id),
    env.DB.prepare(`UPDATE notices SET kind = 'feat' WHERE user_id = ? AND key = ?`).bind(user.id, `feat:${id}`),
    notice(env, { to: row.by_id, key: `feat_yes:${id}:${user.id}`, kind: 'feat_yes', actor: user.id, track: id }),
  ]);
  return json({ track: await trackView(env, id, user.id, { lyrics: true }) });
}

/** DELETE /v1/tracks/:id/feat: a no to being on a song, or someone's own name taken off it. */
export async function leaveFeat(request, env, id) {
  const user = await requireUser(request, env);
  const t = now(env);
  await runAll(env, [
    // Remembered either way, so that nobody is asked the same thing over and over.
    env.DB.prepare(`UPDATE feat_asks SET status = 'no', created_at = ? WHERE track_id = ? AND user_id = ?`).bind(t, id, user.id),
    env.DB.prepare(`INSERT OR IGNORE INTO feat_asks (track_id, user_id, by_id, status, created_at)
                    SELECT f.track_id, f.user_id, t.user_id, 'no', ?1 FROM track_feats f JOIN tracks t ON t.id = f.track_id WHERE f.track_id = ?2 AND f.user_id = ?3`).bind(t, id, user.id),
    env.DB.prepare(`DELETE FROM track_feats WHERE track_id = ? AND user_id = ?`).bind(id, user.id),
    env.DB.prepare(`DELETE FROM notices WHERE user_id = ? AND key = ?`).bind(user.id, `feat:${id}`),
  ]);
  return json({ ok: true });
}

/** GET /v1/tags: the songs that wait for the viewer's yes, newest first. */
export async function myAsks(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT a.track_id id, a.created_at at FROM feat_asks a JOIN tracks t ON t.id = a.track_id AND t.status = 'live' AND t.battle_only = 0
      WHERE a.user_id = ? AND a.status = 'asked' ${hiddenFromSql('a.by_id')} ORDER BY a.created_at DESC LIMIT 50`,
  ).bind(user.id, user.id, user.id).all()).results;
  const songs = await trackViews(env, rows.map((r) => r.id), user.id);
  return json({ asks: songs.map((track) => ({ track, at: rows.find((r) => r.id === track.id).at })) });
}

export async function visibleTrack(env, id, viewer) {
  const track = await env.DB.prepare(`SELECT t.* FROM tracks t JOIN users u ON u.id = t.user_id
    WHERE t.id = ? AND (? = 1 OR (u.banned = 0 AND u.deleted = 0))`).bind(id, rank(viewer) > 0).first();
  if (!track) fail(404, 'no_track');
  const own = viewer && viewer.id === track.user_id;
  // What the safety desk has isn't there for anybody, whoever posted it included.
  if (track.status !== 'live' && (await held(env, 'track', id))) fail(404, 'no_track');
  // The team hears what it hid, to decide about it.
  if (track.status !== 'live' && !own && !rank(viewer)) fail(404, 'no_track');
  if (track.is_calibration && rank(viewer) < 2) fail(404, 'no_track');
  if (viewer && !own) {
    const blocked = await env.DB.prepare(
      `SELECT 1 FROM blocks WHERE (blocker_id = ?1 AND blocked_id = ?2) OR (blocker_id = ?2 AND blocked_id = ?1)`,
    ).bind(viewer.id, track.user_id).first();
    if (blocked) fail(404, 'no_track');
    if (track.battle_only) await requireOpen(env, id, viewer);
  }
  return track;
}
/** Nobody hears the verse of a blind call before it is answered. The team does when somebody reported it, as with private words. */
async function requireOpen(env, id, viewer) {
  const r = await env.DB.prepare(`SELECT ${sealedSql('t')} sealed, EXISTS (SELECT 1 FROM reports r WHERE (r.target_type = 'track' AND r.target_id = t.id)
    OR (r.target_type = 'battle' AND r.target_id IN (SELECT w.id FROM battles w WHERE w.by_track = t.id))) told FROM tracks t WHERE t.id = ?`).bind(id).first();
  if (!r.sealed || (r.told && rank(viewer) > 0)) return;
  // An app from before blind calls shows whoever was called out a play button, and these words when it is tapped.
  const mine = await env.DB.prepare(`SELECT 1 FROM battles WHERE by_track = ? AND to_id = ? AND direct = 1 AND blind = 1 AND status = 'open' AND answer_by > ?`).bind(id, viewer.id, now(env)).first();
  fail(403, 'sealed', mine ? 'This battle is blind. Send your answer and both verses open together. Any beat works' : 'Nobody hears this one until somebody has answered it');
}

/** GET /v1/tracks/:id: the song with its words, the comment on top and the battle it is in. */
export async function getTrack(request, env, id) {
  const viewer = await requireUser(request, env);
  const row = await visibleTrack(env, id, viewer);
  const battle = await env.DB.prepare(
    `SELECT id FROM battles WHERE (by_track = ?1 OR to_track = ?1) AND status IN ('open', 'voting', 'done') ORDER BY created_at DESC LIMIT 1`,
  ).bind(id).first();
  const track = await trackView(env, id, viewer.id, { lyrics: true });
  track.pinnedComment = row.pinned_comment;
  track.battleId = battle?.id ?? null;
  return json({ track });
}

export async function deleteTrack(request, env, id) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  await drop(env, [track.audio_key, track.preview_key]);
  if (track.status === 'uploading') await dropPieces(env, id);
  await runAll(env, [
    env.DB.prepare(`DELETE FROM artist_spotlights WHERE track_id = ?`).bind(id),
    env.DB.prepare(`UPDATE tracks SET status = 'removed', title = 'Deleted song', description = '', lyrics = '', beat_credit = '', guests = '', bytes = 0, audio_key = NULL, preview_key = NULL, cover = NULL, shared = 0,
      sound_tags = '', writing_tags = '', going_for = '', facts = '', meant = '' WHERE id = ?`).bind(id),
    ...(await letGo(env, 'track_id = ?', id, { wipe: true })),
    ...forgetTags(env, [track]),
    env.DB.prepare(`DELETE FROM feat_asks WHERE track_id = ?`).bind(id),
    env.DB.prepare(`DELETE FROM editorial_collaborators WHERE track_id = ?`).bind(id),
    env.DB.prepare(`DELETE FROM notices WHERE track_id = ?`).bind(id),
    env.DB.prepare(`DELETE FROM track_tags WHERE track_id = ?`).bind(id),
    env.DB.prepare(`DELETE FROM playlist_tracks WHERE track_id = ?`).bind(id),
    env.DB.prepare(`UPDATE users SET pinned_track = NULL WHERE id = ? AND pinned_track = ?`).bind(user.id, id),
    // A battle can't go on without one of its verses.
    env.DB.prepare(`UPDATE battles SET status = 'cancelled' WHERE status IN ('open', 'voting') AND (by_track = ?1 OR to_track = ?1)`).bind(id),
    forget(env, 'hot'),
  ]);
  await dropPicture(env, track.cover);
  return json({ ok: true });
}

/** GET /v1/media/:trackId/(audio|preview), with Range for seeking. */
export async function media(request, env, id, part) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const key = part === 'audio' ? track.audio_key : track.preview_key;
  if (!key) fail(404, 'no_audio');
  return serveObject(request, env, key);
}

export async function serveObject(request, env, key, cache = 'private, no-store') {
  const range = parseRange(request.headers.get('range'));
  const obj = await bucket(env).get(key, range ? { range } : undefined);
  if (!obj) fail(404, 'no_audio');
  const headers = new Headers({
    'content-type': obj.httpMetadata?.contentType || 'application/octet-stream',
    'accept-ranges': 'bytes',
    'cache-control': cache,
  });
  if (range && obj.range) {
    const start = obj.range.offset;
    const len = obj.range.length;
    headers.set('content-range', `bytes ${start}-${start + len - 1}/${obj.size}`);
    headers.set('content-length', String(len));
    return new Response(obj.body, { status: 206, headers });
  }
  headers.set('content-length', String(obj.size));
  return new Response(obj.body, { status: 200, headers });
}

function parseRange(header) {
  const m = /^bytes=(\d+)-(\d*)$/.exec(header || '');
  if (!m) return null;
  const offset = Number(m[1]);
  return m[2] ? { offset, length: Number(m[2]) - offset + 1 } : { offset };
}

/** POST /v1/tracks/:id/play {source}: every listen counts for the number people see; for charts the first of a listener's day, and never the artist's own. */
export async function play(request, env, id) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const b = await body(request);
  const source = ['organic', 'push', 'crew', 'boost', 'radio', 'spotlight'].includes(b.source) ? b.source : 'organic';
  if (track.kind !== 'song') return json({ counted: false, plays: track.plays_n });
  // Heard on a train, told later: it counts for the day it was heard.
  const t = now(env);
  const at = Number(b.at);
  const when = Math.floor(at <= t && at > t - RULES.latePlayMs ? at : t);
  const first = track.user_id === viewer.id ? null : await countPlay(env, track, viewer.id, source, when, placeOf(request));
  return json(first?.counted ? first : await countAgain(env, track, viewer.id, when));
}

// A completion can only mark an existing first play. A client-supplied
// timestamp for a delayed listen cannot bypass the elapsed-time check.
export async function finish(request, env, id) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const { heardMs } = await body(request);
  const threshold = track.duration_ms * .9;
  if (track.kind !== 'song' || threshold <= 0 || !Number.isFinite(heardMs) || heardMs < threshold || track.user_id === viewer.id) {
    return json({ counted: false });
  }
  const t = now(env);
  const result = await env.DB.prepare(
    `UPDATE plays SET finished = 1 WHERE track_id = ?1 AND user_id = ?2 AND source = 'organic' AND finished = 0
        AND day = (SELECT MAX(day) FROM plays WHERE track_id = ?1 AND user_id = ?2)
        AND received_at BETWEEN ?3 AND ?4`,
  ).bind(id, viewer.id, t - 24 * HOUR, t - threshold + Math.min(5000, track.duration_ms / 2)).run();
  return json({ counted: result.meta.changes > 0 });
}

/** A listen that isn't the listener's first of the day, or is the artist's own. */
async function countAgain(env, track, who, at) {
  const [put, last] = await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO replays (track_id, user_id, day, n, last_at)
         SELECT ?1, ?2, ?3, 1, ?4 WHERE NOT EXISTS (SELECT 1 FROM plays WHERE track_id = ?1 AND user_id = ?2 AND day = ?3 AND ABS(?4 - created_at) < ?5)
         ON CONFLICT (track_id, user_id, day) DO UPDATE SET n = n + 1, last_at = MAX(last_at, excluded.last_at)
           WHERE ABS(excluded.last_at - last_at) >= ?5 AND n < ?6`,
    ).bind(track.id, who, dayOf(at), at, RULES.replay.gapMs, RULES.replay.perDay),
    env.DB.prepare(`SELECT plays_n FROM tracks WHERE id = ?`).bind(track.id),
  ]);
  return { counted: put.meta.changes > 0, plays: last.results[0].plays_n };
}

/** One play for each listener, song and day, however often it runs. From where it came is counted apart, for the artist's own songs all together. */
export async function countPlay(env, track, who, source, at, place) {
  const [put, ...rest] = await env.DB.batch([
    env.DB.prepare(`INSERT OR IGNORE INTO plays (track_id, user_id, day, week, source, created_at, received_at) VALUES (?, ?, ?, ?, ?, ?, ?)`)
      .bind(track.id, who, dayOf(at), weekOf(at), source, Math.floor(at), now(env)),
    // changes() is what the line above did: nothing, when this play was counted before.
    ...(place ? [env.DB.prepare(`INSERT INTO play_places (user_id, month, country, region, n) SELECT ?, ?, ?, ?, 1 WHERE changes() > 0 ON CONFLICT DO UPDATE SET n = n + 1`)
      .bind(track.user_id, dayOf(at).slice(0, 7), place.country, place.region)] : []),
    env.DB.prepare(`SELECT plays_n FROM tracks WHERE id = ?`).bind(track.id),
  ]);
  const counted = put.meta.changes > 0;
  const plays = rest.at(-1).results[0].plays_n;
  // The number as this very play left it, so no milestone is missed or told twice.
  const reached = counted && milestone(plays);
  if (reached) await runAll(env, [notice(env, { to: track.user_id, key: `plays:${track.id}`, kind: 'milestone', track: track.id, body: String(reached) })]);
  return { counted, plays };
}

export async function like(request, env, id, on) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const r = on
    ? await env.DB.prepare(`INSERT OR IGNORE INTO likes (user_id, track_id, created_at) VALUES (?, ?, ?)`).bind(viewer.id, id, now(env)).run()
    : await env.DB.prepare(`DELETE FROM likes WHERE user_id = ? AND track_id = ?`).bind(viewer.id, id).run();
  if (r.meta.changes > 0) {
    await runAll(env, [
      on && notice(env, { to: track.user_id, key: `like:${id}`, kind: 'like', actor: viewer.id, track: id }),
    ]);
  }
  return json({ ok: true });
}

/** PUT or DELETE /v1/tracks/:id/react/:kind */
export async function react(request, env, id, kind, on) {
  const viewer = await requireUser(request, env);
  if (!REACTIONS.includes(kind)) fail(400, 'bad_reaction');
  const track = await visibleTrack(env, id, viewer);
  const r = on
    ? await env.DB.prepare(`INSERT OR IGNORE INTO reactions (track_id, user_id, kind, created_at) VALUES (?, ?, ?, ?)`).bind(id, viewer.id, kind, now(env)).run()
    : await env.DB.prepare(`DELETE FROM reactions WHERE track_id = ? AND user_id = ? AND kind = ?`).bind(id, viewer.id, kind).run();
  if (r.meta.changes > 0) {
    await runAll(env, [
      on && notice(env, { to: track.user_id, key: `react:${id}:${viewer.id}`, kind: 'react', actor: viewer.id, track: id, body: kind }),
    ]);
  }
  return json({ ok: true });
}

/** GET /v1/tracks/:id/likes: who. */
export async function likers(request, env, id) {
  const viewer = await requireUser(request, env);
  await visibleTrack(env, id, viewer);
  const t = now(env);
  const rows = (await env.DB.prepare(
    `SELECT ${personCols('u', 'u')} FROM likes l JOIN users u ON u.id = l.user_id AND u.banned = 0 WHERE l.track_id = ?
        ${hiddenFromSql('l.user_id')} ORDER BY l.created_at DESC LIMIT 100`,
  ).bind(id, viewer.id, viewer.id).all()).results;
  return json({ users: rows.map((r) => person(r, 'u', t)) });
}

// Comments -----------------------------------------------------------------

/**
 * GET /v1/tracks/:id/comments. Judges' comments show only to the artist, with
 * no name. The same serves a battle's comments, whose id stands in the same place.
 */
export async function commentList(env, viewer, id, ownerId) {
  const own = ownerId === viewer.id;
  const t = now(env);
  const [rows, liked, byOwner] = await env.DB.batch([
    env.DB.prepare(
      `SELECT c.id, c.body, c.anonymous, c.created_at, c.user_id, c.parent_id, c.likes_n, c.helpful, ${personCols('u', 'u')},
              j.bars, j.delivery, j.impression, j.score, j.ear
         FROM comments c JOIN users u ON u.id = c.user_id LEFT JOIN judgments j ON c.anonymous = 1 AND j.comment_id = c.id
        WHERE c.track_id = ? AND c.status = 'live' ${own ? '' : 'AND c.anonymous = 0'}
          ${hiddenFromSql('c.user_id')}
        ORDER BY c.created_at DESC LIMIT 200`,
    ).bind(id, viewer.id, viewer.id),
    env.DB.prepare(`SELECT l.comment_id FROM comment_likes l JOIN comments c ON c.id = l.comment_id WHERE l.user_id = ? AND c.track_id = ?`).bind(viewer.id, id),
    env.DB.prepare(`SELECT l.comment_id FROM comment_likes l JOIN comments c ON c.id = l.comment_id WHERE l.user_id = ? AND c.track_id = ?`).bind(ownerId || '', id),
  ]);
  const mine = new Set(liked.results.map((r) => r.comment_id));
  const owners = new Set(byOwner.results.map((r) => r.comment_id));
  return rows.results.map((c) => ({
    id: c.id,
    body: c.body,
    at: c.created_at,
    judge: !!c.anonymous,
    author: c.anonymous ? null : person(c, 'u', t),
    parentId: c.parent_id,
    likes: c.likes_n,
    youLiked: mine.has(c.id),
    artistLiked: owners.has(c.id),
    mark: c.anonymous ? c.helpful : 0, // what the artist said about a judge's words
    ...(c.anonymous ? { bars: c.bars, delivery: c.delivery, impression: c.impression, score: c.score, rank: c.ear } : {}),
  }));
}

export async function listComments(request, env, id) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  const comments = await commentList(env, viewer, id, track.user_id);
  comments.push(...await ambassador.greeting(env,viewer,id));
  return privateJson({ comments, pinned: track.pinned_comment });
}

/** Writes a comment on [target] (a song or a battle) and tells whoever should know. */
export async function writeComment(env, viewer, b, { target, tellIds, track = null, ref = null }) {
  const text = str(b.body, { min: 1, max: 500, name: 'comment' });
  const t = now(env);
  const recent = (await env.DB.prepare(`SELECT COUNT(*) n FROM comments WHERE user_id = ? AND created_at > ?`).bind(viewer.id, t - 60_000).first()).n;
  if (recent >= RULES.commentsPerMinute) fail(429, 'slow_down', 'Slow down a little');
  let parent = null;
  if (b.parentId) {
    parent = await env.DB.prepare(`SELECT id, user_id, parent_id, anonymous FROM comments WHERE id = ? AND track_id = ? AND status = 'live'`).bind(String(b.parentId), target).first();
    if (!parent) fail(404, 'no_comment');
  }
  const cid = newId('c_');
  const told = parent && !parent.anonymous ? [parent.user_id] : [];
  await runAll(env, [
    // Replies to replies hang under the same first comment.
    env.DB.prepare(`INSERT INTO comments (id, track_id, user_id, body, created_at, parent_id) VALUES (?, ?, ?, ?, ?, ?)`)
      .bind(cid, target, viewer.id, text, t, parent ? parent.parent_id || parent.id : null),
    parent && !parent.anonymous && notice(env, { to: parent.user_id, key: `reply:${cid}`, kind: 'reply', actor: viewer.id, track, ref, body: text }),
    ...tellIds.filter((x) => !told.includes(x)).map((x) => notice(env, { to: x, key: `comment:${cid}`, kind: 'comment', actor: viewer.id, track, ref, body: text })),
    ...(await mentions(env, text, viewer, { key: cid, track, ref, skip: [...told, ...tellIds] })),
  ]);
  return cid;
}

/** POST /v1/tracks/:id/comments {body, parentId?} */
export async function postComment(request, env, id) {
  const viewer = await requireUser(request, env);
  const track = await visibleTrack(env, id, viewer);
  // Nobody writes to somebody under 18 here, however kindly.
  if (!(await env.DB.prepare(`SELECT ${grownSql('u')} yes FROM users u WHERE id = ?`).bind(track.user_id).first())?.yes) fail(403, 'comments_closed', 'Comments are off for this song');
  const cid = await writeComment(env, viewer, await body(request), { target: id, tellIds: [track.user_id], track: id });
  return json({ id: cid }, 201);
}

/** A comment with whose song or battle it is on. */
async function commentRow(env, cid) {
  const c = await env.DB.prepare(
    `SELECT c.*, t.user_id owner, b.by_id, b.to_id FROM comments c LEFT JOIN tracks t ON t.id = c.track_id LEFT JOIN battles b ON b.id = c.track_id WHERE c.id = ?`,
  ).bind(cid).first();
  if (!c || c.status !== 'live') fail(404, 'no_comment');
  return c;
}

export async function deleteComment(request, env, cid) {
  const viewer = await requireUser(request, env);
  if (cid.startsWith('welcome_')) {
    const id = cid.slice(8);
    const track = await visibleTrack(env,id,viewer);
    if (track.user_id !== viewer.id && rank(viewer)<2) fail(403,'not_yours');
    await env.DB.prepare("UPDATE ambassador_events SET withdrawn=1 WHERE track=? AND kind='first'").bind(id).run();
    return json({ok:true});
  }
  const c = await commentRow(env, cid);
  // The writer, or the artist on their own track, can take a comment down.
  if (c.user_id !== viewer.id && c.owner !== viewer.id && rank(viewer) < 2) fail(403, 'not_yours');
  await runAll(env, [
    // The writer's own word is final; what the artist takes down can still be asked back.
    env.DB.prepare(`UPDATE comments SET status = 'removed', body = ? WHERE id = ?`).bind(c.user_id === viewer.id ? '' : c.body, cid),
    env.DB.prepare(`UPDATE tracks SET pinned_comment = NULL WHERE id = ? AND pinned_comment = ?`).bind(c.track_id, cid),
    c.user_id !== viewer.id && c.owner !== viewer.id && logged(env, viewer, 'remove', 'comment', cid, { about: c.user_id, was: 'live' }),
    env.DB.prepare(`DELETE FROM notices WHERE key IN (?, ?, ?)`).bind(`comment:${cid}`, `reply:${cid}`, `mention:${cid}`),
  ]);
  return json({ ok: true });
}

/** PUT or DELETE /v1/comments/:id/like */
export async function likeComment(request, env, cid, on) {
  const viewer = await requireUser(request, env);
  const c = await commentRow(env, cid);
  if (c.anonymous && c.owner !== viewer.id) fail(404, 'no_comment');
  const r = on
    ? await env.DB.prepare(`INSERT OR IGNORE INTO comment_likes (comment_id, user_id, created_at) VALUES (?, ?, ?)`).bind(cid, viewer.id, now(env)).run()
    : await env.DB.prepare(`DELETE FROM comment_likes WHERE comment_id = ? AND user_id = ?`).bind(cid, viewer.id).run();
  if (r.meta.changes > 0) {
    await runAll(env, [
      // Telling an anonymous judge who liked it would say whose song it was; "helpful" does that job.
      on && !c.anonymous && notice(env, {
        to: c.user_id, key: `clike:${cid}`, kind: 'comment_like', actor: viewer.id,
        track: c.owner ? c.track_id : null, ref: c.owner ? null : c.track_id, body: c.body,
      }),
    ]);
  }
  return json({ ok: true });
}

/** PUT or DELETE /v1/comments/:id/pin: the artist keeps one comment on top. */
export async function pinComment(request, env, cid, on) {
  const viewer = await requireUser(request, env);
  const c = await commentRow(env, cid);
  if (c.owner !== viewer.id || c.anonymous) fail(403, 'not_yours');
  await env.DB.prepare(`UPDATE tracks SET pinned_comment = ? WHERE id = ?`).bind(on ? cid : null, c.track_id).run();
  return json({ ok: true });
}

/** GET /v1/users/:handle/tracks: what they posted, and what they are on. */
export async function userTracks(request, env, handle) {
  const viewer = await requireUser(request, env);
  if (ambassador.named(handle) && ambassador.enabled(env)) {
    await ambassador.profile(env,viewer);
    return privateJson({tracks:[]});
  }
  const u = await env.DB.prepare(`SELECT id FROM users WHERE handle = ?`).bind(handle).first();
  if (!u) fail(404, 'no_user');
  const own = u.id === viewer.id;
  const rows = (await env.DB.prepare(
    `SELECT id, at FROM (
       SELECT t.id, t.user_id, t.created_at at FROM tracks t WHERE t.user_id = ?1 AND t.is_calibration = 0 AND t.battle_only = 0
          AND ${own ? "t.status IN ('live','hidden')" : "t.status = 'live'"}
       UNION
       SELECT t.id, t.user_id, t.created_at at FROM track_feats f JOIN tracks t ON t.id = f.track_id AND t.status = 'live' AND t.battle_only = 0 WHERE f.user_id = ?1
     ) x WHERE x.user_id = ?2 OR (x.user_id NOT IN (SELECT blocked_id FROM blocks WHERE blocker_id = ?2) AND x.user_id NOT IN (SELECT blocker_id FROM blocks WHERE blocked_id = ?2))
      ORDER BY at DESC LIMIT 100`,
  ).bind(u.id, viewer.id).all()).results;
  return json({ tracks: await trackViews(env, rows.map((r) => r.id), viewer.id) });
}

/** GET /v1/tracks/:id/stats: for its artist, how the song is doing. */
export async function stats(request, env, id) {
  const user = await requireUser(request, env);
  const track = await ownTrack(env, user, id);
  const t = now(env);
  const [days, sources, people, judged] = await env.DB.batch([
    env.DB.prepare(`SELECT day, SUM(n) n FROM (SELECT day, 1 n FROM plays WHERE track_id = ?1 AND created_at > ?2 UNION ALL SELECT day, n FROM replays WHERE track_id = ?1 AND last_at > ?2) GROUP BY day ORDER BY day`).bind(id, t - 14 * 24 * HOUR),
    env.DB.prepare(`SELECT source, COUNT(*) n FROM plays WHERE track_id = ?1 GROUP BY source UNION ALL SELECT CASE WHEN user_id = ?2 THEN 'own' ELSE 'again' END s, SUM(n) FROM replays WHERE track_id = ?1 GROUP BY s`).bind(id, track.user_id),
    env.DB.prepare(`SELECT COUNT(DISTINCT user_id) n FROM plays WHERE track_id = ?`).bind(id),
    env.DB.prepare(
      `SELECT COUNT(*) n, SUM(bars * weight) b, SUM(delivery * weight) d, SUM(impression * weight) i, SUM(CASE WHEN bars IS NOT NULL THEN weight ELSE 0 END) w
         FROM judgments WHERE track_id = ? AND calibration = 0`,
    ).bind(id),
  ]);
  const byDay = new Map(days.results.map((r) => [r.day, r.n]));
  const m = judged.results[0];
  const part = (sum) => (m.w > 0 ? Math.round((sum / m.w) * 10) / 10 : null);
  return json({
    track: await trackView(env, id, user.id),
    days: Array.from({ length: 14 }, (_, i) => { const day = dayOf(t - (13 - i) * 24 * HOUR); return { day, plays: byDay.get(day) || 0 }; }),
    sources: Object.fromEntries(sources.results.map((r) => [r.source, r.n])),
    listeners: people.results[0].n,
    nextMilestone: RULES.playMilestones.find((x) => x > track.plays_n) ?? null,
    judged: { count: m.n, bars: part(m.b), delivery: part(m.d), impression: part(m.i) },
  });
}
