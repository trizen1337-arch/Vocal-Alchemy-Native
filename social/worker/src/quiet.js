// Quiet pages. A grown-up with an account posts songs to a page that opens only
// for people who have its link. It can be listened to and nothing else: no
// comments, messages, follows, likes, names of accounts or ways out of it. It
// earns nothing, is in no list, and never says why somebody chose to have one.
//
// On only together with the safety desk, for people the owner let in by hand.

import { fail, json, privateJson, body, now, newId, randomToken, str, int, flag, marks, DAY } from './util.js';
import { requireUser, requireFresh, rank } from './auth.js';
import { RULES } from './rules.js';
import { runAll } from './notices.js';
import { userByHandle } from './graph.js';
import { store, drop } from './storage.js';
import { incomingOpus, serveObject, peaks } from './tracks.js';
import { setStatus, target } from './moderation.js';
import { tellTeam } from './team.js';
import { deskOn, held, takeIn, REASON } from './safety.js';
import { page, playerOf, esc, songRow } from './share.js';
import { publicOrigin } from './publicLinks.js';

const Q = RULES.quiet;
export const LOOKS = 8;
export const quietOn = (env) => flag(env, 'FAMILY_PAGES') && deskOn(env);

const asked = (env, id) => env.DB.prepare(`SELECT 1 FROM quiet_people WHERE user_id = ?`).bind(id).first();
/** Somebody the owner let in, while the pages are on. */
async function insider(request, env, { fresh = false } = {}) {
  if (!quietOn(env)) fail(404, 'not_found');
  const user = await requireUser(request, env);
  if (!(await asked(env, user.id))) fail(403, 'not_invited', 'Quiet pages are by invitation for now');
  if (fresh) requireFresh(env, user);
  return user;
}

/** A name that says nothing about where to find somebody. */
export function plain(value, name, max) {
  const s = str(String(value ?? '').replace(/\s+/g, ' '), { min: 1, max, name });
  if (/@|https?:|www\.|\b[\w-]+\.(com|net|org|io|me|gg|tv|app|link)\b/i.test(s) || (s.match(/\d/g) ?? []).length > 6) fail(400, 'no_contact', 'Leave out links, @names and phone numbers');
  return s;
}
const look = (v) => (v === undefined ? 0 : int(v, { min: 0, max: LOOKS - 1, name: 'cover' }));

async function ownPage(env, user, id) {
  const p = await env.DB.prepare(`SELECT * FROM quiet_pages WHERE id = ? AND user_id = ? AND status != 'removed'`).bind(id, user.id).first();
  return p || fail(404, 'no_page');
}
async function ownSong(env, user, id) {
  const s = await env.DB.prepare(`SELECT * FROM quiet_songs WHERE id = ? AND user_id = ? AND status != 'removed'`).bind(id, user.id).first();
  if (!s || (await held(env, 'quiet', id))) fail(404, 'no_song');
  return s;
}

const songView = (s) => ({ id: s.id, title: s.title, look: s.look, durationMs: s.duration_ms, peaks: s.peaks, beat: s.beat, status: s.status, plays: s.plays_n, at: s.live_at ?? s.created_at });
async function pageViews(env, rows) {
  if (!rows.length) return [];
  const songs = (await env.DB.prepare(
    `SELECT * FROM quiet_songs s WHERE page_id IN (${marks(rows)}) AND status IN ('live', 'hidden')
      AND NOT EXISTS (SELECT 1 FROM holds h WHERE h.target_type = 'quiet' AND h.target_id = s.id AND h.state != 'released') ORDER BY live_at DESC`,
  ).bind(...rows.map((p) => p.id)).all()).results;
  return rows.map((p) => ({
    id: p.id, name: p.name, look: p.look, paused: p.status === 'hidden', link: p.key && p.status === 'live' ? `${publicOrigin(env)}/q/${p.key}` : null, closed: !p.key,
    songs: songs.filter((s) => s.page_id === p.id).map(songView),
  }));
}
const answer = async (env, id, status = 200) => {
  const res = privateJson({ page: (await pageViews(env, [await env.DB.prepare(`SELECT * FROM quiet_pages WHERE id = ?`).bind(id).first()]))[0] });
  return status === 200 ? res : new Response(res.body, { status, headers: res.headers });
};

// For whoever has one -----------------------------------------------------------

/** GET /v1/quiet: whether they may have pages, and those they have. */
export async function mine(request, env) {
  if (!quietOn(env)) return privateJson({ on: false, invited: false, pages: [] });
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(`SELECT * FROM quiet_pages WHERE user_id = ? AND status != 'removed' ORDER BY created_at`).bind(user.id).all()).results;
  return privateJson({ on: true, invited: !!(await asked(env, user.id)), most: Q.pages, pages: await pageViews(env, rows) });
}

/** POST /v1/quiet/pages {name, look?} */
export async function makePage(request, env) {
  const user = await insider(request, env, { fresh: true }), b = await body(request);
  const id = newId('qp_'), name = plain(b.name, 'name', 40);
  const made = await env.DB.prepare(
    `INSERT INTO quiet_pages (id, user_id, name, look, key, created_at) SELECT ?1, ?2, ?3, ?4, ?5, ?6 WHERE (SELECT COUNT(*) FROM quiet_pages WHERE user_id = ?2 AND status != 'removed') < ?7`,
  ).bind(id, user.id, name, look(b.look), randomToken(24), now(env), Q.pages).run();
  if (!made.meta.changes) fail(409, 'too_many', `Up to ${Q.pages} pages`);
  return answer(env, id, 201);
}
/** PATCH /v1/quiet/pages/:id {name?, look?, link?: 'new' | 'close'}. A new link ends the old one at once. */
export async function editPage(request, env, id) {
  const user = await insider(request, env, { fresh: true }), p = await ownPage(env, user, id), b = await body(request);
  const key = b.link === 'new' ? randomToken(24) : b.link === 'close' ? null : b.link === undefined ? p.key : fail(400, 'bad_field');
  await env.DB.prepare(`UPDATE quiet_pages SET name = ?, look = ?, key = ? WHERE id = ?`)
    .bind(b.name === undefined ? p.name : plain(b.name, 'name', 40), b.look === undefined ? p.look : look(b.look), key, id).run();
  return answer(env, id);
}
/** DELETE /v1/quiet/pages/:id: the page and every song on it, for good. Works with the pages switched off, too. */
export async function dropPage(request, env, id) {
  const user = await requireUser(request, env);
  await ownPage(env, user, id);
  await wipe(env, `page_id = ?`, id);
  await env.DB.prepare(`DELETE FROM quiet_pages WHERE id = ?`).bind(id).run();
  return json({ ok: true });
}

/** POST /v1/quiet/pages/:id/songs {title, durationMs, look?, peaks?, beatId?, agreed: true} */
export async function makeSong(request, env, id) {
  const user = await insider(request, env, { fresh: true });
  await ownPage(env, user, id);
  const b = await body(request), t = now(env);
  // What it says is in web/public/js/quiet.js: it is theirs to share, there are no explicit words, and nothing in it says who or where someone is.
  if (b.agreed !== true) fail(400, 'agree_first', 'Confirm that you may share this song');
  const n = await env.DB.prepare(`SELECT (SELECT COUNT(*) FROM quiet_songs WHERE page_id = ?1 AND status IN ('live', 'hidden')) here, (SELECT COUNT(*) FROM quiet_songs WHERE user_id = ?2 AND created_at > ?3) today`).bind(id, user.id, t - DAY).first();
  if (n.here >= Q.songs) fail(409, 'too_many', `Up to ${Q.songs} songs on a page`);
  if (n.today >= Q.perDay) fail(429, 'upload_limit', 'That was a lot for one day. Try again tomorrow');
  const beat = b.beatId ? await env.DB.prepare(`SELECT title FROM beats WHERE id = ? AND status = 'live'`).bind(String(b.beatId)).first() : null;
  const song = newId('qs_');
  await env.DB.prepare(`INSERT INTO quiet_songs (id, page_id, user_id, title, look, duration_ms, peaks, beat, agreed_at, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
    .bind(song, id, user.id, plain(b.title, 'title', 60), look(b.look), int(b.durationMs, { min: 1000, max: RULES.maxTrackMs, name: 'length' }), peaks(b.peaks), beat?.title ?? '', t, t).run();
  return json({ id: song, audioUpload: `/v1/quiet/songs/${song}/audio` }, 201);
}
/** PUT /v1/quiet/songs/:id/audio, the Ogg Opus file: with it in, the song is on the page. */
export async function songAudio(request, env, id) {
  const user = await insider(request, env, { fresh: true }), s = await ownSong(env, user, id);
  if (s.status !== 'uploading') fail(409, 'already_published');
  const upload = await incomingOpus(request, RULES.maxUploadBytes);
  await store(env, user, {
    kind: 'quiet', upload, type: 'audio/ogg',
    link: (key) => [env.DB.prepare(`UPDATE quiet_songs SET audio_key = ?, bytes = ?, status = 'live', live_at = ? WHERE id = ? AND status = 'uploading'`).bind(key, upload.size, now(env), id)],
    linked: [`SELECT 1 FROM quiet_songs WHERE id = ? AND audio_key = files.key`, id],
    refuse: () => fail(409, 'already_published'),
  });
  return answer(env, s.page_id);
}
/** DELETE /v1/quiet/songs/:id: gone for good, at once. */
export async function dropSong(request, env, id) {
  const user = await requireUser(request, env);
  await ownSong(env, user, id);
  await wipe(env, `id = ?`, id);
  return json({ ok: true });
}
/** Deletes songs with their files. What the safety desk has keeps its bare line: the copy there is whole by now. */
async function wipe(env, where, ...p) {
  const rows = (await env.DB.prepare(`SELECT id, audio_key FROM quiet_songs WHERE ${where}`).bind(...p).all()).results;
  await drop(env, rows.map((r) => r.audio_key));
  await env.DB.batch([
    env.DB.prepare(`UPDATE quiet_songs SET status = 'removed', title = '', beat = '', peaks = '', audio_key = NULL, bytes = 0 WHERE ${where}`).bind(...p),
    env.DB.prepare(`DELETE FROM quiet_songs WHERE ${where} AND NOT EXISTS (SELECT 1 FROM holds WHERE target_type = 'quiet' AND target_id = quiet_songs.id AND state != 'released')`).bind(...p),
  ]);
}
/** With the account (profile.js): the pages, the songs and the invitation. */
export async function leavingQuiet(env, userId) {
  await wipe(env, `user_id = ?`, userId);
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM quiet_pages WHERE user_id = ?`).bind(userId),
    env.DB.prepare(`DELETE FROM quiet_people WHERE user_id = ?`).bind(userId),
  ]);
}
/** Uploads that never came, and what the team took down a month ago. */
export async function sweepQuiet(env) {
  const t = now(env);
  for (const r of (await env.DB.prepare(`SELECT id FROM quiet_songs WHERE (status = 'uploading' AND created_at < ?) OR (status = 'removed' AND removed_at < ? AND audio_key IS NOT NULL) LIMIT 20`).bind(t - DAY, t - RULES.keepRemovedDays * DAY).all()).results) await wipe(env, `id = ?`, r.id);
}

/** GET /v1/quiet/songs/:id/audio: for whose it is, and for the team once somebody reported the page. */
export async function hear(request, env, id) {
  const user = await requireUser(request, env);
  const s = await env.DB.prepare(`SELECT * FROM quiet_songs WHERE id = ?`).bind(id).first();
  if (!s?.audio_key || (await held(env, 'quiet', id)) || (s.user_id !== user.id && !(await reviewing(env, user, s.page_id)))) fail(404, 'no_song');
  return serveObject(request, env, s.audio_key);
}
const reviewing = async (env, user, pageId) => rank(user) > 0 && !!(await env.DB.prepare(`SELECT 1 FROM reports WHERE target_type = 'quiet_page' AND target_id = ? LIMIT 1`).bind(pageId).first());
/** GET /v1/quiet/pages/:id: the same people. */
export async function getPage(request, env, id) {
  const user = await requireUser(request, env);
  const p = await env.DB.prepare(`SELECT * FROM quiet_pages WHERE id = ? AND status != 'removed'`).bind(id).first();
  if (!p || (p.user_id !== user.id && !(await reviewing(env, user, id)))) fail(404, 'no_page');
  const [v] = await pageViews(env, [p]);
  return privateJson({ page: p.user_id === user.id ? { ...v, yours: true } : { ...v, link: null, yours: false } });
}

// For the owner -------------------------------------------------------------------

/** GET /v1/admin/quiet: who may have pages. */
export async function people(request, env) {
  await ownerOnly(request, env);
  const rows = (await env.DB.prepare(`SELECT u.handle, p.at, (SELECT COUNT(*) FROM quiet_pages WHERE user_id = u.id AND status != 'removed') pages, (SELECT COUNT(*) FROM quiet_songs WHERE user_id = u.id AND status IN ('live', 'hidden')) songs
    FROM quiet_people p JOIN users u ON u.id = p.user_id WHERE u.deleted = 0 ORDER BY p.at DESC`).all()).results;
  return privateJson({ most: Q.families, people: rows });
}
/** POST /v1/admin/quiet {handle, on}. Taking it back closes their links; their songs stay theirs to delete. */
export async function invite(request, env) {
  const user = await ownerOnly(request, env);
  requireFresh(env, user);
  const b = await body(request), who = await userByHandle(env, String(b.handle || '').replace(/^@/, ''));
  if (b.on === false) await env.DB.prepare(`DELETE FROM quiet_people WHERE user_id = ?`).bind(who.id).run();
  else {
    await env.DB.prepare(`INSERT OR IGNORE INTO quiet_people (user_id, at) SELECT ?, ? WHERE (SELECT COUNT(*) FROM quiet_people) < ?`).bind(who.id, now(env), Q.families).run();
    if (!(await asked(env, who.id))) fail(409, 'too_many', `Up to ${Q.families} people for now`);
  }
  return people(request, env);
}
async function ownerOnly(request, env) {
  const user = await requireUser(request, env);
  if (!quietOn(env) || !user.owner) fail(404, 'not_found');
  return user;
}

// For whoever has the link --------------------------------------------------------

async function linked(env, key) {
  if (!quietOn(env) || !/^[\w-]{32}$/.test(key)) return null;
  return env.DB.prepare(`SELECT p.* FROM quiet_pages p JOIN users u ON u.id = p.user_id JOIN quiet_people i ON i.user_id = u.id
    WHERE p.key = ? AND p.status = 'live' AND u.banned = 0 AND u.deleted = 0 AND u.age_hold = 0 AND u.muted_until <= ?`).bind(key, now(env)).first();
}
const linkedSong = async (env, key, id) => {
  const p = await linked(env, key);
  const s = p && await env.DB.prepare(`SELECT * FROM quiet_songs WHERE id = ? AND page_id = ? AND status = 'live' AND audio_key IS NOT NULL`).bind(id, p.id).first();
  return s ? { p, s } : null;
};
// The name of the tab is what a chat shows of a link, so it says nothing.
const show = (path, inside, status) => page('Deivox', { home: path, quiet: true, body: inside }, status);
const nothing = () => show('#', `<div class="mid"><h1>This page is closed</h1><p>Whoever sent you the link can send you a new one.</p></div>`, 404);
const art = (n, how = '') => `<div class="art${how}"><img src="/v1/looks/${n}" alt=""></div>`;

/** GET /q/:key */
export async function quietPage(env, key) {
  const p = await linked(env, key);
  if (!p) return nothing();
  const songs = (await env.DB.prepare(`SELECT id, title, look, duration_ms FROM quiet_songs WHERE page_id = ? AND status = 'live' ORDER BY live_at DESC`).bind(p.id).all()).results;
  return show(`/q/${key}`, `<div class="mid">${art(p.look, ' round')}<h1>${esc(p.name)}</h1></div>
    <h2>Songs</h2>${songs.map((s) => songRow(`/q/${key}/${s.id}`, art(s.look, ' small'), s.title, s.duration_ms)).join('') || '<p>No songs yet.</p>'}`);
}
/** GET /q/:key/:song */
export async function quietSong(env, key, id) {
  const x = await linkedSong(env, key, id);
  if (!x) return nothing();
  const { p, s } = x, path = `/q/${key}/${s.id}`;
  return show(`/q/${key}`, `${art(s.look)}<h1>${esc(s.title)}</h1><p>${esc(p.name)}${s.beat ? `, on the beat “${esc(s.beat)}”` : ''}</p>
    ${playerOf(`${path}/audio`, s.duration_ms, s.peaks)}
    <a class="go" href="/q/${key}">All songs</a><p class="mid" style="margin-top:18px"><a href="${path}/report">Something’s wrong with this</a></p>`);
}
/** GET /q/:key/:song/audio */
export async function quietAudio(request, env, key, id) {
  const x = await linkedSong(env, key, id) || fail(404, 'no_song');
  const res = await serveObject(request, env, x.s.audio_key, 'private, no-store');
  res.headers.set('x-robots-tag', 'noindex, nofollow');
  return res;
}
/** POST /q/:key/:song/heard: one more, and not a word about who. */
export async function quietHeard(env, key, id) {
  const x = await linkedSong(env, key, id) || fail(404, 'no_song');
  await env.DB.prepare(`UPDATE quiet_songs SET plays_n = plays_n + 1 WHERE id = ?`).bind(x.s.id).run();
  return json({ counted: true });
}
/** GET /q/:key/:song/report: two buttons and nothing to type. */
export async function askReport(env, key, id) {
  const x = await linkedSong(env, key, id);
  if (!x) return nothing();
  const button = (why, says) => `<button class="go" style="width:100%;border:0;font:inherit;font-weight:700;cursor:pointer" name="why" value="${why}">${says}</button>`;
  return show(`/q/${key}`, `<h1>What’s wrong with it?</h1><p>The page closes right away, until somebody at Deivox has looked. Nobody is told that it was you.</p>
    <form method="post" action="/q/${key}/${x.s.id}/report">${button('safety', 'It’s sexual, and about someone under 18')}${button('other', 'Something else shouldn’t be here')}</form><a class="go" href="/q/${key}/${x.s.id}">Go back</a>`);
}
/** POST /q/:key/:song/report: one is enough to close the whole page. */
export async function takeReport(request, env, key, id) {
  const x = await linkedSong(env, key, id);
  if (!x) return nothing();
  const why = new URLSearchParams((await request.text()).slice(0, 200)).get('why'), { p, s } = x, t = now(env);
  const write = (type, target, reason, note) => env.DB.prepare(
    `INSERT INTO reports (id, reporter_id, target_type, target_id, reason, note, created_at) VALUES (?, 'link', ?, ?, ?, ?, ?)
     ON CONFLICT (reporter_id, target_type, target_id) DO UPDATE SET reason = excluded.reason, note = excluded.note, status = 'open', created_at = excluded.created_at`,
  ).bind(newId('r_'), type, target, reason, note, t);
  if (why === 'safety') {
    await write('quiet', s.id, REASON, 'From somebody with the link').run();
    const { t: kind, row } = await target(env, 'quiet', s.id);
    await takeIn(env, { id: 'link', byLink: true }, 'quiet', s.id, kind, row);
  } else {
    const { t: kind, row } = await target(env, 'quiet_page', p.id);
    await runAll(env, [write('quiet_page', p.id, 'other', `From somebody with the link, about “${s.title}”`), ...setStatus(env, 'quiet_page', kind, row, 'hidden')]);
    await tellTeam(env, { not: [p.user_id] });
  }
  return show('#', `<div class="mid"><h1>Thank you</h1><p>The page is closed. Somebody at Deivox will look at it.</p><p>If a child is in danger right now, call your local emergency number first.</p></div>`);
}

// Covers -------------------------------------------------------------------------

const COLORS = [['#4a3f8f', '#55d4e6'], ['#1d5f7a', '#edbb5f'], ['#7a2f55', '#ffb3c7'], ['#2c6b4f', '#c8f08f'], ['#8a4b1f', '#ffd9a0'], ['#263052', '#a496ff'], ['#5b2a7a', '#ffe27a'], ['#0f5c5c', '#ff9e7a']];
/** GET /v1/looks/:n: a drawn cover, so that nobody has to put up a photo. */
export function drawn(n) {
  const c = COLORS[Number(n)];
  if (!/^\d$/.test(n) || !c) fail(404, 'no_look');
  const i = Number(n), shapes = [
    [...Array(5)].map((_, k) => `<circle cx="100" cy="100" r="${18 + k * 18}" fill="none" stroke="${c[1]}" stroke-width="6" opacity="${1 - k * 0.17}"/>`),
    [...Array(7)].map((_, k) => { const h = [50, 90, 130, 70, 110, 150, 60][k]; return `<rect x="${24 + k * 22}" y="${100 - h / 2}" width="12" height="${h}" rx="6" fill="${c[1]}"/>`; }),
    [`<path d="M20 130 Q60 40 100 100 T180 70" fill="none" stroke="${c[1]}" stroke-width="14" stroke-linecap="round"/><circle cx="60" cy="150" r="14" fill="${c[1]}"/>`],
    [...Array(9)].map((_, k) => `<circle cx="${50 + (k % 3) * 50}" cy="${50 + Math.floor(k / 3) * 50}" r="${8 + ((k * 5) % 13)}" fill="${c[1]}"/>`),
  ][i % 4].join('');
  return new Response(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200"><rect width="200" height="200" fill="${c[0]}"/>${shapes}</svg>`, {
    headers: { 'content-type': 'image/svg+xml', 'cache-control': 'public, max-age=86400', 'x-content-type-options': 'nosniff', 'content-security-policy': "default-src 'none'" },
  });
}
