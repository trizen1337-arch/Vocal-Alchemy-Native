// Listening: what somebody has played, likes and has asked for, stations that
// go on by themselves, and what goes with a song or an artist. The recommending
// is in dmie.js; this is where it meets the database, and where it is made sure
// that nobody is shown what they may not hear.

import { fail, json, privateJson, body, now, rand, marks, cached, forget, weekOf, DAY } from '../util.js';
import { requireUser, rank } from '../auth.js';
import { permissionSql } from '../editorialAccess.js';
import { independentWork } from '../editorialConflicts.js';
import { readAgeCapabilities } from '../age.js';
import { plainFor } from '../ages.js';
import { trackViews, person, personCols, beatViews } from '../views.js';
import { hiddenIds, hiddenFromSql, blockedEither, withFollowing } from '../graph.js';
import { visibleTrack } from '../tracks.js';
import { openBeat } from '../beats.js';
import { playlistViews } from '../playlists.js';
import { runAll, notice } from '../notices.js';
import { logged } from '../team.js';
import { RULES } from '../rules.js';
import { FACETS, LISTS, TAXONOMY, known, upward, below, neighbours, termOf } from './taxonomy.js';
import { NUMBERS, profiles, build, say, saidOf, cleanDetails, changesSince, roomToSay } from './profile.js';
import { dress, choose, reason, observe, tasteOf, likeness, vector, say as word, shared } from './dmie.js';
import { readMade, pocketOf } from './contracts.js';

const M = RULES.music;
/** What may ever be on a station or be suggested. Quiet pages and other songs that are to stay unlisted have tables of their own and are not in `tracks`; everything held back has another status. */
export const LIVE = `t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND t.audio_key IS NOT NULL AND u.banned = 0 AND u.deleted = 0`;
const list = (text) => (text || '').split(',').filter((x) => /^t_[0-9a-z]{1,30}$/.test(x)).slice(0, 80);

// The pool ------------------------------------------------------------------

const HELD = new WeakMap();
/**
 * The songs that can be suggested, dressed. Everybody's comes from one row that is made again every ten minutes; this
 * copy of the Worker keeps it as long as the row is the same. With more songs than fit, half are the newest and half
 * are drawn anew every day, so nobody is left out for good.
 */
export async function pool(env) {
  const t = now(env), held = HELD.get(env.DB);
  if (held && held.until > t) return held.pool;
  const rows = await cached(env, 'music-pool', M.poolMs, async () => {
    const day = Math.floor(t / DAY);
    const { results } = await env.DB.prepare(`WITH open AS (
        SELECT t.id, t.user_id, t.live_at, t.explicit, t.plays_n, u.followers_n, (t.rowid * 7919 + ?1 * 104729) % 100003 dice FROM tracks t JOIN users u ON u.id = t.user_id WHERE ${LIVE}
      ), each_ AS (SELECT *, ROW_NUMBER() OVER (PARTITION BY user_id ORDER BY dice, id) nth FROM open
      ), some AS (SELECT *, ROW_NUMBER() OVER (ORDER BY live_at DESC) newest, ROW_NUMBER() OVER (ORDER BY dice, id) drawn FROM each_ WHERE nth <= ?2)
      SELECT s.id, s.user_id, s.explicit, (s.plays_n < ?4 AND s.followers_n < ?5) quiet, p.data FROM some s LEFT JOIN music_profiles p ON p.of_id = s.id WHERE s.newest <= ?3 / 2 OR s.drawn <= ?3 LIMIT ?3`)
      .bind(day, M.poolEach, M.pool, M.quietPlays, M.quietFollowers).all();
    // One row holds two million bytes at most. What doesn't fit waits for another day's draw.
    let room = 1_500_000; const fits = results.filter((r) => (room -= (r.data?.length ?? 0) + 90) > 0);
    return { until: t + M.poolMs, songs: fits.map((r) => [r.id, r.user_id, r.explicit ? 1 : 0, r.quiet ? 1 : 0, r.data ? JSON.parse(r.data) : null]) };
  });
  const made = dress(rows.songs.map(([id, by, explicit, quiet, p]) => ({ id, by, explicit: !!explicit, quiet: !!quiet, p: p ?? { x: {}, n: {} } })));
  HELD.set(env.DB, { until: rows.until, pool: made });
  return made;
}
export const forgetPool = (env) => { HELD.delete(env.DB); return forget(env, 'music-pool'); };

const has = (p, facet, term) => Object.keys(p?.x?.[facet] ?? {}).some((w) => upward(facet, w).some(([k]) => k === term));

// How somebody listens ---------------------------------------------------------

const EMPTY = { personal: 1, clean: 0, since: 0, shown_from: 0, wants: '{}', taste: '', taste_at: 0, mix: '', tell: 0, told: '' };
const parse = (text, or) => { try { return text ? JSON.parse(text) : or; } catch { return or; } };
/** What this listener chose. An account with an age hold gets nothing personal and nothing explicit, whatever is stored. */
async function listenerOf(env, user) {
  const [row, able] = await Promise.all([env.DB.prepare(`SELECT * FROM listening WHERE user_id = ?`).bind(user.id).first(), readAgeCapabilities(env, user)]);
  const l = row ?? EMPTY, wants = parse(l.wants, {});
  return { ...l, id: user.id, user, personal: !!l.personal && !able.youthFiltering && !plainFor(env, user), clean: !!l.clean || able.youthFiltering, young: able.youthFiltering, wants: { more: wants.more ?? [], less: wants.less ?? [] } };
}
const put = (env, id, set) => {
  const cols = Object.keys(set);
  return env.DB.prepare(`INSERT INTO listening (user_id, ${cols.join(', ')}) VALUES (?1, ${cols.map((_, i) => `?${i + 2}`).join(', ')}) ON CONFLICT (user_id) DO UPDATE SET ${cols.map((c, i) => `${c} = ?${i + 2}`).join(', ')}`).bind(id, ...Object.values(set));
};

/** What they tend to play, worked out from listens and likes that are kept anyway, at most every few hours. Null when it's off or there is too little. */
async function taste(env, l) {
  if (!l.personal) return null;
  const t = now(env);
  if (l.taste_at > t - M.tasteMs) return parse(l.taste, null);
  const from = Math.max(l.since, t - M.tasteDays * DAY);
  const { results } = await env.DB.prepare(`WITH mine AS (
      SELECT track_id, SUM(CASE WHEN source = 'radio' THEN 0.4 ELSE 1 END + finished) w FROM (SELECT * FROM plays WHERE user_id = ?1 AND created_at > ?2 ORDER BY created_at DESC LIMIT 400) GROUP BY track_id
      UNION ALL SELECT track_id, 2.5 FROM (SELECT * FROM likes WHERE user_id = ?1 AND created_at > ?2 ORDER BY created_at DESC LIMIT 200))
    SELECT SUM(MIN(m.w, 5)) w, t.user_id, p.data FROM mine m JOIN tracks t ON t.id = m.track_id AND t.user_id != ?1 JOIN music_profiles p ON p.of_id = m.track_id GROUP BY m.track_id ORDER BY w DESC LIMIT 200`).bind(l.id, from).all();
  const made = tasteOf(results.map((r) => ({ p: JSON.parse(r.data), weight: r.w, by: r.user_id })));
  await put(env, l.id, { taste: made ? JSON.stringify(made) : '', taste_at: t }).run();
  return made;
}
const wantsOf = (l) => ({ more: new Set(l.wants.more), less: new Set(l.wants.less) });
const resting = async (env, id, days = M.restDays) => new Set((await env.DB.prepare(`SELECT DISTINCT track_id FROM plays WHERE user_id = ? AND created_at > ? LIMIT 500`).bind(id, now(env) - days * DAY).all()).results.map((r) => r.track_id));

/** Songs they like or came back to, and haven't heard too often of late: something known between things that are new. */
async function knownTo(env, l) {
  if (!l.personal) return new Map();
  const { results } = await env.DB.prepare(`SELECT id, MAX(liked) liked, SUM(n) n FROM (
      SELECT track_id id, 1 liked, 0 n FROM (SELECT * FROM likes WHERE user_id = ?1 AND created_at > ?2 ORDER BY created_at DESC LIMIT 200)
      UNION ALL SELECT track_id, 0, COUNT(*) FROM (SELECT * FROM plays WHERE user_id = ?1 AND created_at > ?2 ORDER BY created_at DESC LIMIT 400) GROUP BY track_id HAVING MAX(finished) = 1 OR COUNT(*) >= 2)
    GROUP BY id HAVING n < ?3`).bind(l.id, Math.max(l.since, l.shown_from, now(env) - M.tasteDays * DAY), M.worn).all();
  return new Map(results.map((r) => [r.id, r.liked ? 'liked' : 'played']));
}

/**
 * This week's mix: chosen the first time somebody looks, and the same until Monday, so that there is something to come
 * back to and something new to come back for. Only the ids and their reasons are kept.
 */
async function mixOf(env, l) {
  const week = weekOf(now(env)), held = parse(l.mix, null);
  if (held?.week === week) return held;
  const p = await taste(env, l), known = await knownTo(env, l), rest = await resting(env, l.id, M.mixRestDays);
  // What they know may have been on lately; only the last days count for that.
  const lately = await resting(env, l.id);
  for (const id of known.keys()) if (!lately.has(id)) rest.delete(id);
  const got = await suggest(env, l, { target: p, words: 'like what you play', n: M.mix, rest, known, seats: M.mixSeats }), made = { week, ids: got.line.map((t) => t.id), why: got.why };
  // A town with hardly any songs yet has no mix to keep: it is looked for again the next time.
  if (made.ids.length >= RULES.radio.stationFrom) await put(env, l.id, { mix: JSON.stringify(made) }).run();
  return made;
}
/** Those who asked for it hear that there is a new mix, once a week. It is made when they open it. */
export async function tellMix(env) {
  const week = weekOf(now(env));
  const { results } = await env.DB.prepare(`SELECT l.user_id id FROM listening l JOIN users u ON u.id = l.user_id AND u.banned = 0 AND u.deleted = 0 WHERE l.tell = 1 AND l.told < ? LIMIT ?`).bind(week, M.tellEach).all();
  if (!results.length || (await pool(env)).songs.length < RULES.radio.stationFrom) return;
  await runAll(env, results.flatMap(({ id }) => [notice(env, { to: id, key: 'mix', kind: 'mix', ref: 'week' }), env.DB.prepare(`UPDATE listening SET told = ? WHERE user_id = ?`).bind(week, id)]));
}

/** What came out lately by artists they follow or like, and they haven't heard yet, newest first and one of each. */
async function newFrom(env, l, n = 12) {
  const rows = (await env.DB.prepare(`SELECT id FROM (SELECT t.id, t.live_at, ROW_NUMBER() OVER (PARTITION BY t.user_id ORDER BY t.live_at DESC) nth FROM tracks t JOIN users u ON u.id = t.user_id
      WHERE ${LIVE} AND t.live_at > ?2 AND t.user_id != ?1 AND t.user_id IN (SELECT followee_id FROM follows WHERE follower_id = ?1 UNION SELECT x.user_id FROM likes k JOIN tracks x ON x.id = k.track_id WHERE k.user_id = ?1 AND k.created_at > ?3)
        AND NOT EXISTS (SELECT 1 FROM plays p WHERE p.track_id = t.id AND p.user_id = ?1)) WHERE nth = 1 ORDER BY live_at DESC LIMIT ?4`)
    .bind(l.id, now(env) - M.newDays * DAY, l.personal ? l.since : Number.MAX_SAFE_INTEGER, n).all()).results;
  return trackViews(env, await hearable(env, rows.map((r) => r.id), l.id, { clean: l.clean }), l.id);
}

const nameOf = async (env, key) => {
  if (!key.startsWith('by:')) { const [f, w] = [key.slice(0, key.indexOf(':')), key.slice(key.indexOf(':') + 1)]; return { key, facet: f, name: word(w) }; }
  const u = await env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id = ? AND u.banned = 0 AND u.deleted = 0`).bind(key.slice(3)).first();
  return u ? { key, facet: 'by', name: u.u_name || `@${u.u_handle}`, person: person(u, 'u') } : null;
};
async function settingsView(env, l) {
  const p = await taste(env, l), all = async (keys) => (await Promise.all(keys.map((k) => nameOf(env, k)))).filter(Boolean);
  return {
    personal: l.personal, clean: l.clean, fixed: l.young, tell: !!l.tell,
    more: await all(l.wants.more), less: await all(l.wants.less),
    // Everything that is kept about it, in words.
    taste: p ? Object.entries(p.x).flatMap(([facet, x]) => Object.entries(x).filter(([, v]) => v >= 0.25).slice(0, 6).map(([w, v]) => ({ key: `${facet}:${w}`, facet, name: word(w), much: v }))).sort((a, b) => b.much - a.much).slice(0, 24) : [],
  };
}

/** GET /v1/listen/settings */
export async function settings(request, env) {
  const user = await requireUser(request, env);
  return privateJson(await settingsView(env, await listenerOf(env, user)));
}
/** PUT /v1/listen/settings {personal?, clean?, tell?} or {want: 'sound:trap' | 'by:<person>', says: 'more' | 'less' | null} */
export async function setSettings(request, env) {
  const user = await requireUser(request, env), l = await listenerOf(env, user), b = await body(request), set = {};
  if (b.personal !== undefined) { if (typeof b.personal !== 'boolean') fail(400, 'bad_field'); set.personal = b.personal ? 1 : 0; set.mix = ''; if (!b.personal) Object.assign(set, { taste: '', taste_at: 0 }); }
  if (b.tell !== undefined) { if (typeof b.tell !== 'boolean') fail(400, 'bad_field'); set.tell = b.tell ? 1 : 0; set.told = weekOf(now(env)); }
  if (b.clean !== undefined) { if (typeof b.clean !== 'boolean') fail(400, 'bad_field'); set.clean = b.clean ? 1 : 0; set.mix = ''; }
  if (b.want !== undefined) {
    const key = String(b.want), i = key.indexOf(':'), f = key.slice(0, i), w = key.slice(i + 1);
    if (f === 'by' ? !/^u_[0-9a-z]{1,30}$/.test(w) : !FACETS[f] || !termOf(f, w)) fail(400, 'bad_want');
    if (![null, 'more', 'less'].includes(b.says ?? null)) fail(400, 'bad_field');
    const next = { more: l.wants.more.filter((k) => k !== key), less: l.wants.less.filter((k) => k !== key) };
    if (b.says) next[b.says] = [...next[b.says], key].slice(-M.wantsMost);
    set.wants = JSON.stringify(next);
  }
  if (Object.keys(set).length) await put(env, user.id, set).run();
  return privateJson(await settingsView(env, await listenerOf(env, user)));
}
/** DELETE /v1/listen/taste: starts over. What was worked out, what they asked for, and everything heard until now stop counting. */
export async function resetTaste(request, env) {
  const user = await requireUser(request, env);
  await put(env, user.id, { taste: '', taste_at: 0, wants: '{}', mix: '', since: now(env) }).run();
  return privateJson(await settingsView(env, await listenerOf(env, user)));
}

// History and likes ----------------------------------------------------------------

/** The songs with these ids that this viewer may hear by now. Asked for every answer: a pool or a list can be minutes old. */
async function hearable(env, ids, viewer, { clean = false } = {}) {
  const ok = new Set();
  for (let i = 0; i < ids.length; i += 90) {
    const some = ids.slice(i, i + 90);
    for (const r of (await env.DB.prepare(`SELECT t.id FROM tracks t JOIN users u ON u.id = t.user_id WHERE ${LIVE} ${clean ? 'AND t.explicit = 0' : ''} AND t.id IN (${marks(some)}) ${hiddenFromSql('t.user_id')}`).bind(...some, viewer, viewer).all()).results) ok.add(r.id);
  }
  return ids.filter((id) => ok.has(id));
}
const PAGE = 40;
/** GET /v1/listen/history?before= : what they played, the last time of each. Only they can see it. */
export async function history(request, env, url) {
  const user = await requireUser(request, env), l = await listenerOf(env, user);
  const { rows, next } = await played(env, l, Number(url.searchParams.get('before')) || Infinity, PAGE);
  const tracks = await trackViews(env, await hearable(env, rows.map((r) => r.id), user.id, { clean: l.young }), user.id), at = new Map(rows.map((r) => [r.id, r.at]));
  return privateJson({ plays: tracks.map((track) => ({ track, at: at.get(track.id) })), next });
}
async function played(env, l, before, n) {
  const rows = (await env.DB.prepare(`SELECT track_id id, MAX(created_at) at FROM plays WHERE user_id = ?1 AND created_at > ?2 GROUP BY track_id HAVING at < ?3 ORDER BY at DESC LIMIT ?4`)
    .bind(l.id, l.shown_from, Math.min(before, Number.MAX_SAFE_INTEGER), n + 1).all()).results;
  return { rows: rows.slice(0, n), next: rows.length > n ? rows[n - 1].at : null };
}
/** DELETE /v1/listen/history: the list is empty from now on. The artists keep their play counts, which never say who it was. */
export async function clearHistory(request, env) {
  const user = await requireUser(request, env);
  await put(env, user.id, { shown_from: now(env) }).run();
  return json({ ok: true });
}
/** GET /v1/listen/liked?before= : the songs they liked, newest first. */
export async function liked(request, env, url) {
  const user = await requireUser(request, env), l = await listenerOf(env, user), before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const rows = (await env.DB.prepare(`SELECT track_id id, created_at at FROM likes WHERE user_id = ? AND created_at < ? ORDER BY created_at DESC LIMIT ?`).bind(user.id, before, PAGE + 1).all()).results;
  const tracks = await trackViews(env, await hearable(env, rows.slice(0, PAGE).map((r) => r.id), user.id, { clean: l.young }), user.id);
  return privateJson({ tracks, next: rows.length > PAGE ? rows[PAGE - 1].at : null });
}

// Suggesting ----------------------------------------------------------------

/** Chooses, checks, dresses: {line, why}. */
async function suggest(env, l, { target = null, words = '', n = 12, slot = null, own = false, ...how } = {}) {
  const songs = await pool(env), hidden = await hiddenIds(env, l.id), only = how.only ?? (() => true);
  const got = choose(songs, {
    wants: wantsOf(l), random: () => rand(env), ...how, target, n: n + 6,
    only: (s) => !hidden.has(s.by) && (own || s.by !== l.id) && !(l.clean && s.explicit) && only(s),
  });
  const ok = new Set(await hearable(env, got.map((g) => g.id), l.id, { clean: l.clean })), picks = got.filter((g) => ok.has(g.id)).slice(0, n);
  const line = await trackViews(env, picks.map((g) => g.id), l.id, slot ? { slots: Object.fromEntries(picks.map((g) => [g.id, slot])) } : {});
  return { line, why: Object.fromEntries(picks.map((g) => [g.id, reason(g, songs, target ? { profile: target, words } : null)]).filter(([, w]) => w.text)) };
}

/** People whose songs are most like [target], one song each, and why. [skip] are not among them. */
async function alikeArtists(env, l, target, skip, n = 8) {
  const songs = await pool(env), hidden = await hiddenIds(env, l.id), v = vector(target), best = new Map();
  for (const s of songs.songs) {
    if (skip.has(s.by) || hidden.has(s.by) || (l.clean && s.explicit)) continue;
    const { score, known: k } = likeness(v, s.v, { rare: songs.rare });
    if (k >= 0.5 && score > 0.22 && score > (best.get(s.by)?.score ?? 0)) best.set(s.by, { score, s });
  }
  const top = [...best].sort((a, b) => b[1].score - a[1].score).slice(0, n + 4);
  if (!top.length) return [];
  const ok = new Set(await hearable(env, top.map(([, x]) => x.s.id), l.id, { clean: l.clean }));
  const rows = (await env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.banned = 0 AND u.deleted = 0 AND u.id IN (${marks(top)})`).bind(...top.map(([id]) => id)).all()).results;
  const people = await withFollowing(env, rows, l.id), who = new Map(people.map((p) => [p.id, p]));
  return top.filter(([id, x]) => who.has(id) && ok.has(x.s.id)).slice(0, n).map(([id, x]) => ({ person: who.get(id), why: shared(target, x.s.p, songs.rare).slice(0, 2).map(([, w]) => word(w)) }));
}

/** What an artist's songs have in common. */
async function artistProfile(env, id) {
  const rows = (await env.DB.prepare(`SELECT t.id FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.user_id = ? AND ${LIVE} ORDER BY t.live_at DESC LIMIT 30`).bind(id).all()).results;
  const got = await profiles(env, rows.map((r) => r.id));
  // Here every song counts the same: it is all one artist.
  return tasteOf(rows.map((r, i) => ({ p: got.get(r.id), weight: 2, by: i })));
}

// Stations -------------------------------------------------------------------

const LEVEL = { calm: [1, 2, 'Calm', 'Slow and soft'], steady: [3, 3, 'Steady', 'In the middle'], high: [4, 5, 'High energy', 'Loud, fast or both'] };
const FACET_ABOUT = { sound: (n) => `${n}, by everybody who makes it`, mood: (n) => `Songs that feel ${n.toLowerCase()}`, moment: (n) => `Good for: ${n.toLowerCase()}`, voice: (n) => `${n}`, instrument: (n) => `Songs with ${n.toLowerCase()}`, rhythm: (n) => `${n}`, production: (n) => `${n}`, writing: (n) => `Songs that are ${n.toLowerCase()}`, structure: (n) => n, language: (n) => `Sung or rapped in ${n}` };
const capital = (s) => s[0].toUpperCase() + s.slice(1);
const named = (facet, term) => capital(facet === 'sound' || facet === 'instrument' ? word(term) : term);

/** What a station is, or a 404. [make] gives what [suggest] needs. */
async function stationOf(env, l, key) {
  const i = key.indexOf(':'), kind = i < 0 ? key : key.slice(0, i), of = i < 0 ? '' : key.slice(i + 1);
  if (kind === 'you') {
    const p = await taste(env, l);
    return { name: 'Your station', about: p ? 'From what you play and like' : l.personal ? 'It learns from what you play. Until then, a bit of everything' : 'Suggestions from your listening are off, so this is a bit of everything', by: 'computed', make: { target: p, words: 'like what you play', known: await knownTo(env, l), seats: M.yours } };
  }
  if (kind === 'week') return { name: 'Your week', about: 'New every Monday, and the same all week', by: 'computed', week: true, make: { target: await taste(env, l), words: 'like what you play', known: await knownTo(env, l), seats: M.yours } };
  if (kind === 'new') return { name: 'First listeners', about: 'Songs that hardly anybody has heard yet', by: 'computed', make: { only: (s) => s.quiet, seats: 'W' } };
  if (kind === 'mix') return { name: 'Across the map', about: 'Every song from another corner, with something in common', by: 'computed', across: true };
  if (kind === 'say') { // as somebody asked Barvis for it: "dark", "gospel", "music for driving". What nobody knows is their own station.
    const ws = of.toLowerCase().split(/\s+/).filter(Boolean).slice(0, 6);
    for (let n = ws.length; n; n--) for (let a = 0; a + n <= ws.length; a++) for (const f of ['sound', 'mood', 'moment', 'voice', 'writing', 'instrument', 'rhythm', 'production', 'language']) { const term = known(f, ws.slice(a, a + n).join(' ')); if (term) return stationOf(env, l, `${f}:${term}`); }
    return stationOf(env, l, 'you');
  }
  if (kind === 'energy' && LEVEL[of]) { const [a, b, name, about] = LEVEL[of]; return { name, about, by: 'computed', make: { only: (s) => s.p.n.energy?.[0] >= a && s.p.n.energy[0] <= b, seats: 'MMFMWMFMMW' } }; }
  if (FACETS[kind]) {
    const term = known(kind, of);
    if (!term) fail(404, 'no_station');
    return { name: named(kind, term), about: FACET_ABOUT[kind](named(kind, term)), by: 'computed', facet: kind, term, make: { only: (s) => has(s.p, kind, term), seats: 'MMFMWMFMMW', target: { x: { [kind]: { [term]: 1 } }, n: {} }, words: '' }, plain: true };
  }
  if (kind === 'song') {
    const t = await visibleTrack(env, of, l.user);
    if (t.kind !== 'song') fail(404, 'no_station');
    const p = (await profiles(env, [of])).get(of) ?? { x: {}, n: {} };
    return { name: `Like “${t.title}”`, about: 'Starts with that song and goes on from there', by: 'computed', first: of, make: { target: p, words: `like “${t.title}”`, own: true } };
  }
  if (kind === 'artist') {
    const u = await env.DB.prepare(`SELECT id, handle, display_name FROM users WHERE handle = ? AND banned = 0 AND deleted = 0`).bind(of.toLowerCase()).first();
    if (!u || (u.id !== l.id && await blockedEither(env, l.id, u.id))) fail(404, 'no_station');
    const name = u.display_name || `@${u.handle}`;
    return { name: `${name} and others`, about: `Songs by ${name}, and by people who sound related`, by: 'computed', artist: u.id, make: { target: await artistProfile(env, u.id) ?? { x: {}, n: {} }, words: `like ${name}`, own: true } };
  }
  if (kind === 'list') {
    const p = await env.DB.prepare(`SELECT p.*, u.handle FROM playlists p JOIN users u ON u.id = p.user_id WHERE p.id = ? AND p.status = 'live' AND p.open = 1 AND p.official = 1`).bind(of).first();
    if (!p) fail(404, 'no_station');
    return { name: p.title, about: p.about || 'Put together by the Deivox team', by: 'team', list: p.id };
  }
  return fail(404, 'no_station');
}

/**
 * GET /v1/radio/station?key=&not=&skip= : the next songs of a station. [not] is what was just played, [skip] what was
 * skipped: the player tells it each time, and it is written down nowhere.
 */
export async function station(request, env, url) {
  const user = await requireUser(request, env), l = await listenerOf(env, user), key = (url.searchParams.get('key') || '').slice(0, 80);
  const s = await stationOf(env, l, key), not = new Set(list(url.searchParams.get('not'))), skipped = list(url.searchParams.get('skip')).slice(-5), n = RULES.radio.station;
  const head = { key, name: s.name, about: s.about, by: s.by };
  if (s.list) {
    // Picked by hand: every song of the list, in another order each day, and nothing else.
    const rows = (await env.DB.prepare(`SELECT track_id id FROM playlist_tracks WHERE playlist_id = ? LIMIT 200`).bind(s.list).all()).results, day = Math.floor(now(env) / DAY);
    const dice = (id) => { let h = day * 31; for (const c of id) h = Math.imul(h ^ c.charCodeAt(0), 16777619) >>> 0; return h; };
    let ids = (await hearable(env, rows.map((r) => r.id), user.id, { clean: l.clean })).sort((a, b) => dice(a) - dice(b));
    if (ids.some((id) => !not.has(id))) ids = ids.filter((id) => !not.has(id));
    ids = ids.slice(0, n);
    return privateJson({ station: head, line: await trackViews(env, ids, user.id, { slots: Object.fromEntries(ids.map((id) => [id, 'radio'])) }), why: Object.fromEntries(ids.map((id) => [id, { kind: 'team', text: 'Picked by the team' }])) });
  }
  if (s.week) {
    const mix = await mixOf(env, l), ids = await hearable(env, mix.ids.filter((id) => !not.has(id)), user.id, { clean: l.clean });
    // When it is over, their own station goes on from there.
    if (ids.length) return privateJson({ station: head, line: await trackViews(env, ids, user.id, { slots: Object.fromEntries(ids.map((id) => [id, 'radio'])) }), why: Object.fromEntries(ids.filter((id) => mix.why[id]).map((id) => [id, mix.why[id]])) });
  }
  const make = { ...s.make }, songs = await pool(env);
  if (s.across) {
    // From whatever was on last, or from anywhere: a bridge each time.
    let start = songs.songs.find((x) => x.id === [...not].at(-1)) ?? songs.songs[Math.floor(rand(env) * songs.songs.length)];
    // Its title is said out loud, so it has to be one they may hear.
    if (start && !(await hearable(env, [start.id], user.id, { clean: l.clean })).length) start = null;
    const title = start && (await env.DB.prepare(`SELECT title FROM tracks WHERE id = ? AND status = 'live'`).bind(start.id).first())?.title;
    Object.assign(make, { target: start?.p ?? null, words: title ? `like “${title}”` : 'too', seats: 'BBFBWBBFBW' });
  }
  if (skipped.length) make.avoid = songs.songs.filter((x) => skipped.includes(x.id)).map((x) => x.v);
  const rest = await resting(env, user.id), ask = (more) => suggest(env, l, { n, slot: 'radio', rest, from: not.size, ...make, ...more });
  let got = await ask({ not });
  // Everything there is has been on: from the top, only not the last ones again.
  if (got.line.length < Math.min(4, n)) { const late = new Set([...not].slice(-3)); const more = await ask({ not: new Set([...late, ...got.line.map((x) => x.id)]) }); got = { line: [...got.line, ...more.line].slice(0, n), why: { ...more.why, ...got.why } }; }
  if (!not.size && s.first) {
    const [first] = await trackViews(env, await hearable(env, [s.first], user.id, { clean: l.clean }), user.id, { slots: { [s.first]: 'radio' } });
    if (first) got.line = [first, ...got.line.filter((x) => x.id !== s.first)].slice(0, n);
  }
  if (s.artist && !l.wants.less.includes(`by:${s.artist}`)) {
    // Two of their own among each dozen, the ones that weren't on yet.
    const rows = (await env.DB.prepare(`SELECT t.id FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.user_id = ? AND ${LIVE} LIMIT 100`).bind(s.artist).all()).results.map((r) => r.id).filter((id) => !not.has(id));
    const own = []; while (own.length < 2 && rows.length) own.push(...rows.splice(Math.floor(rand(env) * rows.length) % rows.length, 1));
    const theirs = await trackViews(env, await hearable(env, own, user.id, { clean: l.clean }), user.id, { slots: Object.fromEntries(own.map((id) => [id, 'radio'])) });
    const others = got.line.filter((x) => x.artist.id !== s.artist);
    got.line = [...theirs.slice(0, 1), ...others.slice(0, 5), ...theirs.slice(1), ...others.slice(5)].slice(0, n);
  }
  if (s.plain) for (const [id, w] of Object.entries(got.why)) if (w.kind === 'match') delete got.why[id];
  return privateJson({ station: head, line: got.line, why: Object.fromEntries(Object.entries(got.why).filter(([id]) => got.line.some((x) => x.id === id))) });
}

/** How many songs there are of each word, everything under it included. The same for everybody. */
const counted = async (env) => {
  const { songs } = await pool(env), out = {};
  for (const s of songs) for (const [f, x] of Object.entries(s.p.x ?? {})) { const all = new Set(Object.keys(x).flatMap((w) => upward(f, w).map(([k]) => k))), c = (out[f] ??= new Map()); for (const w of all) { const e = c.get(w) ?? { n: 0, by: new Set() }; e.n++; e.by.add(s.by); c.set(w, e); } }
  return out;
};
const enough = (e) => e && e.n >= RULES.radio.stationFrom && e.by.size >= 2;

/** GET /v1/radio/stations: every station there is enough music for, in groups. Which of them comes first in a group turns every day; nothing is ranked by plays. */
export async function stations(request, env) {
  const user = await requireUser(request, env), l = await listenerOf(env, user);
  return privateJson({ groups: await stationGroups(env, l) });
}
async function stationGroups(env, l) {
  const c = await counted(env), { songs } = await pool(env), t = now(env), p = await taste(env, l);
  const cards = (facet, keep = () => true) => [...(c[facet] ?? new Map())].filter(([w, e]) => termOf(facet, w) && enough(e) && keep(w)).sort((a, b) => b[1].by.size - a[1].by.size || (a[0] < b[0] ? -1 : 1)).map(([w, e]) => ({ key: `${facet}:${w}`, name: named(facet, w), songs: e.n }));
  const lists = (await env.DB.prepare(`SELECT p.id FROM playlists p WHERE p.status = 'live' AND p.official = 1 AND p.open = 1 AND p.songs_n >= ? ORDER BY p.updated_at DESC LIMIT 12`).bind(RULES.radio.stationFrom).all()).results;
  const team = await playlistViews(env, lists.map((r) => r.id), l.id), energy = Object.entries(LEVEL).map(([k, [a, b, name]]) => ({ key: `energy:${k}`, name, songs: songs.filter((s) => s.p.n?.energy?.[0] >= a && s.p.n.energy[0] <= b).length })).filter((s) => s.songs >= RULES.radio.stationFrom);
  const top = [
    { key: 'you', name: 'Your station', about: p ? 'From what you play and like' : l.personal ? 'It learns from what you play' : 'A bit of everything' },
    ...(songs.length >= RULES.radio.stationFrom * 2 ? [{ key: 'week', name: 'Your week', about: 'New every Monday' }] : []),
    ...(songs.filter((s) => s.quiet).length >= RULES.radio.stationFrom ? [{ key: 'new', name: 'First listeners', about: 'Songs hardly anybody has heard' }] : []),
    ...(songs.length >= RULES.radio.stationFrom * 2 ? [{ key: 'mix', name: 'Across the map', about: 'Every song from another corner' }] : []),
  ];
  return [
    { id: 'top', name: 'Stations', stations: top },
    { id: 'team', name: 'Put together by the team', by: 'team', stations: team.map((x) => ({ key: `list:${x.id}`, name: x.title, songs: x.songs, cover: x.cover ?? null })) },
    { id: 'mood', name: 'By feel', stations: [...energy, ...cards('mood')].slice(0, 24) },
    { id: 'moment', name: 'For the moment', stations: cards('moment').slice(0, 20) },
    { id: 'sound', name: 'By sound', stations: cards('sound').slice(0, 60) },
    { id: 'voice', name: 'By voice', stations: cards('voice').slice(0, 16) },
  ].filter((g) => g.stations.length);
}

// The front page, what goes with what, and looking around -----------------------------

/** GET /v1/listen: everything the listening page opens with. */
export async function home(request, env) {
  const user = await requireUser(request, env), l = await listenerOf(env, user);
  const p = await taste(env, l), rest = await resting(env, user.id), { rows } = await played(env, l, Infinity, 12);
  const again = await trackViews(env, await hearable(env, rows.map((r) => r.id), user.id, { clean: l.clean }), user.id);
  const you = await suggest(env, l, { target: p, words: 'like what you play', n: 12, rest, known: await knownTo(env, l), seats: M.yours }), taken = new Set(you.line.map((t) => t.id));
  // One song they liked or finished lately, and what goes with it.
  const last = l.personal && await env.DB.prepare(`SELECT track_id id FROM (SELECT track_id, created_at at FROM likes WHERE user_id = ?1 AND created_at > ?2 UNION ALL SELECT track_id, created_at FROM plays WHERE user_id = ?1 AND finished = 1 AND created_at > ?2) x JOIN tracks t ON t.id = x.track_id AND t.user_id != ?1 ORDER BY at DESC LIMIT 1`).bind(user.id, Math.max(l.since, now(env) - 30 * DAY)).first();
  let because = null;
  if (last && (await hearable(env, [last.id], user.id, { clean: l.clean })).length) {
    const [track] = await trackViews(env, [last.id], user.id), q = (await profiles(env, [last.id])).get(last.id);
    if (q && Object.keys(q.x).length) { const g = await suggest(env, l, { target: q, words: `like “${track.title}”`, n: 8, not: new Set([last.id, ...[...taken].slice(0, 4)]), rest, seats: 'MMMMBMMF' }); if (g.line.length >= 3) because = { track, ...g }; }
  }
  const fresh = await suggest(env, l, { target: p, n: 10, not: taken, rest, only: (s) => s.quiet, seats: 'F' });
  const groups = await stationGroups(env, l), newest = await newFrom(env, l);
  return privateJson({ personal: l.personal, again, newest, you, because, fresh: fresh.line, artists: p ? await alikeArtists(env, l, p, new Set([user.id, ...(await followed(env, user.id))])) : [], stations: groups });
}
const followed = async (env, id) => (await env.DB.prepare(`SELECT followee_id x FROM follows WHERE follower_id = ? LIMIT 2000`).bind(id).all()).results.map((r) => r.x);

/** GET /v1/tracks/:id/related: songs and artists that go with it, each with why. */
export async function related(request, env, id) {
  const user = await requireUser(request, env), l = await listenerOf(env, user), t = await visibleTrack(env, id, user);
  const p = (await profiles(env, [id])).get(id);
  if (t.kind !== 'song' || !p || !(Object.keys(p.x).length || p.n.bpm)) return privateJson({ line: [], why: {}, artists: [], known: false });
  const got = await suggest(env, l, { target: p, words: `like “${t.title}”`, n: 10, not: new Set([id]), only: (s) => s.by !== t.user_id, seats: 'MMFMBMMFMB' });
  return privateJson({ ...got, artists: await alikeArtists(env, l, p, new Set([t.user_id, user.id])), known: true });
}

/** GET /v1/users/:handle/music: what an artist's songs have in common, and who sounds related. */
export async function artistMusic(request, env, handle) {
  const user = await requireUser(request, env), l = await listenerOf(env, user);
  const u = await env.DB.prepare(`SELECT id FROM users WHERE handle = ? AND banned = 0 AND deleted = 0`).bind(handle).first();
  if (!u || (u.id !== user.id && await blockedEither(env, user.id, u.id))) fail(404, 'no_user');
  const p = await artistProfile(env, u.id);
  if (!p) return privateJson({ words: [], artists: [], station: null });
  const words = ['sound', 'mood', 'voice', 'instrument'].flatMap((f) => Object.entries(p.x[f] ?? {}).filter(([, v]) => v >= 0.34).slice(0, f === 'sound' ? 4 : 2).map(([w]) => ({ facet: f, term: w, name: named(f, w) })));
  return privateJson({ words, bpm: p.n.bpm?.[1] >= 0.5 ? p.n.bpm[0] : null, artists: await alikeArtists(env, l, p, new Set([u.id, user.id])), station: words.length ? `artist:${handle}` : null });
}

const about = (facet, term, c) => ({ facet, term, name: named(facet, term), songs: c?.[facet]?.get(term)?.n ?? 0 });
/** GET /v1/explore: every word that has songs. GET /v1/explore?facet=&term=&sort=mix|new&before= : one word, what is around it, and its songs. */
export async function explore(request, env, url) {
  const user = await requireUser(request, env), l = await listenerOf(env, user), c = await counted(env), facet = url.searchParams.get('facet');
  if (!facet) {
    return privateJson({ lists: Object.entries(FACETS).map(([f, x]) => {
      const { groups } = LISTS[f], there = [...(c[f] ?? new Map()).keys()].filter((w) => termOf(f, w));
      return { facet: f, name: x.name, words: there.map((w) => ({ ...about(f, w, c), group: groups.find((g) => g.terms.includes(w))?.name ?? null, top: !termOf(f, w).up.length })).sort((a, b) => b.songs - a.songs || (a.name < b.name ? -1 : 1)) };
    }).filter((x) => x.words.length) });
  }
  if (!FACETS[facet]) fail(400, 'bad_field');
  const term = known(facet, url.searchParams.get('term') || '');
  if (!term) fail(404, 'no_word');
  const with_ = (keys) => keys.map((k) => about(facet, k, c)).filter((x) => x.songs);
  const base = { word: about(facet, term, c), group: with_(upward(facet, term).slice(1).map(([k]) => k)), under: with_(below(facet, term)), near: with_(neighbours(facet, term)), station: enough(c[facet]?.get(term)) ? `${facet}:${term}` : null };
  if (url.searchParams.get('sort') === 'new') {
    const under = [...LISTS[facet].terms.keys()].filter((k) => upward(facet, k).some(([x]) => x === term)), before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
    const rows = (await env.DB.prepare(`SELECT DISTINCT t.id, t.live_at FROM music_facts f JOIN tracks t ON t.id = f.of_id JOIN users u ON u.id = t.user_id WHERE f.facet = ?1 AND f.sure > 0 AND f.term IN (SELECT value FROM json_each(?2)) AND ${LIVE} ${l.clean ? 'AND t.explicit = 0' : ''} AND t.live_at < ?3
      AND NOT EXISTS (SELECT 1 FROM music_facts n WHERE n.of_id = f.of_id AND n.facet = f.facet AND n.term = f.term AND n.sure < 0) ${hiddenFromSql('t.user_id').replaceAll('?', '?4')} ORDER BY t.live_at DESC LIMIT 31`).bind(facet, JSON.stringify(under), before, user.id).all()).results;
    return privateJson({ ...base, tracks: await trackViews(env, rows.slice(0, 30).map((r) => r.id), user.id), next: rows.length > 30 ? rows[29].live_at : null });
  }
  const got = await suggest(env, l, { n: 24, own: true, only: (s) => has(s.p, facet, term), target: { x: { [facet]: { [term]: 1 } }, n: {} }, seats: 'MMFMW' });
  return privateJson({ ...base, tracks: got.line, next: null });
}

/** GET /v1/music/words: every list, for pickers. The same for everybody, and it changes only with a new version. */
export function words() {
  return json({ version: TAXONOMY, lists: Object.entries(FACETS).map(([facet, x]) => ({
    facet, name: x.name, most: x.most, groups: LISTS[facet].groups.map((g) => ({ name: capital(word(g.name)), words: g.terms })),
    words: [...LISTS[facet].terms.values()].map((t) => ({ key: t.key, name: named(facet, t.key), also: t.also, ...(t.up.length && { up: t.up }), ...(t.near.length && { near: t.near }) })),
  })) }, 200, { 'cache-control': 'public, max-age=3600' });
}

// What a song is -------------------------------------------------------------------

async function onSong(env, id, user) {
  const t = id.startsWith('e_') ? await openBeat(env, id, user) : await visibleTrack(env, id, user);
  if (!id.startsWith('e_') && t.kind !== 'song') fail(404, 'no_track');
  return t;
}
const ORDER = Object.keys(FACETS);
/** Who may set a word right for everybody: an assigned curator, who needs no other role, or the team. Never on work of their own. */
async function decides(env, t, user) {
  const may = rank(user) > 0 || !!await env.DB.prepare(`SELECT 1 FROM users u WHERE u.id = ? AND ${permissionSql('u', 'curator')}`).bind(user.id).first();
  return { may, free: may && (t.id.startsWith('t_') ? !!await env.DB.prepare(`SELECT 1 FROM tracks t WHERE t.id = ?1 AND ${independentWork('t', '?2')}`).bind(t.id, user.id).first() : t.user_id !== user.id) };
}
/** What curators decided so far, list by list: a list is always sent whole. */
const decidedIn = (said) => { const out = {}; for (const s of said) for (const x of s.sources) if (x.source === 'curator' && s.term) (out[s.facet] ??= { is: [], not: [] })[x.sure < 0 ? 'not' : 'is'].push(s.term); return out; };
async function musicView(env, t, user) {
  const p = (await profiles(env, [t.id])).get(t.id) ?? { x: {}, n: {} }, said = await saidOf(env, t.id), mine = t.user_id === user.id, song = t.id.startsWith('t_'), decide = (await decides(env, t, user)).free;
  const says = song ? (await env.DB.prepare(`SELECT facet, term, yes FROM music_says WHERE track_id = ? AND user_id = ?`).bind(t.id, user.id).all()).results : [];
  // What only the makers of it need stays apart from what the music is like.
  const raw = (f) => said.find((s) => s.facet === f)?.value ?? null, made = said.find((s) => s.facet === 'recipe');
  const twins = made ? (await env.DB.prepare(`SELECT o.of_id id, COUNT(*) n FROM music_facts m JOIN music_facts o ON o.source = 'generated' AND o.facet = 'print' AND o.term = m.term AND o.of_id != m.of_id JOIN beats b ON b.id = o.of_id AND b.status = 'live'
    WHERE m.of_id = ? AND m.source = 'generated' AND m.facet = 'print' GROUP BY o.of_id HAVING n >= 3 LIMIT 5`).bind(t.id).all()).results.length : 0;
  return {
    pocket: pocketOf(p, JSON.parse(raw('form') || '[]')),
    made: made ? { by: made.sources[0].version, clear: raw('clear') === 'yes', twins, ...(mine && { recipe: made.value }) } : null,
    words: said.filter((s) => FACETS[s.facet] && s.term && !s.sources.some((x) => x.sure < 0)).map((s) => ({ ...s, name: named(s.facet, s.term) })).sort((a, b) => ORDER.indexOf(a.facet) - ORDER.indexOf(b.facet) || b.sources[0].sure - a.sources[0].sure), numbers: said.filter((s) => NUMBERS.includes(s.facet)),
    notes: observe(p), yours: mine, ...(decide && { decided: decidedIn(said) }), youSaid: says.map((s) => ({ facet: s.facet, term: s.term, yes: !!s.yes })),
    canSay: song && !mine && !!(await heardIt(env, t, user)), unknown: Object.keys(FACETS).filter((f) => !p.x[f]),
  };
}
const heardIt = async (env, t, user) => !await env.DB.prepare(`SELECT 1 FROM track_feats WHERE track_id = ? AND user_id = ?`).bind(t.id, user.id).first() && await env.DB.prepare(`SELECT 1 FROM plays WHERE track_id = ? AND user_id = ? LIMIT 1`).bind(t.id, user.id).first();

/** GET /v1/tracks/:id/music and /v1/beats/:id/music: what is known of the music, and who says so. */
export async function music(request, env, id) {
  const user = await requireUser(request, env);
  return privateJson({ music: await musicView(env, await onSong(env, id, user), user) });
}
/**
 * PUT the same: the artist says how it feels, what is in it, how fast it is ({mood: [...], bpm, ...}, list by list; a
 * list that isn't sent stays, null takes a number back). A curator or somebody of the team sends {as: 'curator', is?: {...}, not?:
 * {...}}, which goes before everything else. A beat can bring {made}: what the beat maker wrote down (contracts.js).
 */
export async function setMusic(request, env, id) {
  const user = await requireUser(request, env), t = await onSong(env, id, user), b = await body(request);
  if (b.as === 'curator') {
    const d = await decides(env, t, user);
    if (!d.may) fail(403, 'team_only', 'Only the team can do that');
    if (!d.free) fail(403, 'own_work', 'Somebody who isn’t on it has to decide that');
    const yes = cleanDetails(b.is ?? {}, { most: false }), no = cleanDetails(b.not ?? {}, { most: false });
    const last = async () => (await env.DB.prepare(`SELECT MAX(id) n FROM music_history WHERE of_id = ? AND source = 'curator'`).bind(id).first()).n, before = await last();
    for (const f of new Set([...Object.keys(yes), ...Object.keys(no)])) {
      if (!FACETS[f]) { await say(env, id, 'curator', { [f]: yes[f] ?? null }, { by: user.id }); continue; }
      await say(env, id, 'curator', { [f]: [...(yes[f] ?? []).map((term) => ({ term })), ...(no[f] ?? []).filter((w) => !yes[f]?.includes(w)).map((term) => ({ term, sure: -1 }))] }, { by: user.id });
    }
    // What the team decides about somebody's work stands in its record, like everything else it does.
    if ((await last()) !== before) await runAll(env, [logged(env, user, 'music', id.startsWith('e_') ? 'beat' : 'track', id, { about: t.user_id })]);
  } else {
    if (t.user_id !== user.id) fail(403, 'not_yours');
    await roomToSay(env, id);
    const said = cleanDetails(b);
    // Those two are the song's tags and are changed with them. A beat has no tags, so there they belong here.
    if (id.startsWith('t_')) { delete said.sound; delete said.writing; }
    if (Object.keys(said).length) await say(env, id, 'artist', said, { by: user.id });
    if (b.made !== undefined) { if (!id.startsWith('e_')) fail(400, 'not_a_beat'); const made = b.made === null ? null : readMade(b.made); await putMade(env, id, made, user); }
  }
  return privateJson({ music: await musicView(env, t, user) });
}
/** What the beat maker wrote down about a beat, all of it together: a beat has one recipe. */
export async function putMade(env, id, made, user) {
  const had = (await env.DB.prepare(`SELECT DISTINCT facet FROM music_facts WHERE of_id = ? AND source = 'generated'`).bind(id).all()).results.map((r) => r.facet);
  const next = made?.facts ?? {}, said = { ...Object.fromEntries(had.map((f) => [f, null])), ...next };
  if (Object.keys(said).length) await say(env, id, 'generated', said, { by: user.id, version: made?.version ?? 'none' });
}
/** PUT /v1/tracks/:id/music/says {facet, term, yes: true | false | null}: one listener on one word. */
export async function saySo(request, env, id) {
  const user = await requireUser(request, env), t = await onSong(env, id, user), b = await body(request), at = now(env);
  if (!id.startsWith('t_')) fail(404, 'no_track');
  if (t.user_id === user.id || !await heardIt(env, t, user)) fail(403, 'not_heard', 'Listen to it first');
  const term = known(String(b.facet), String(b.term));
  if (!term || ['writing', 'language', 'structure'].includes(b.facet)) fail(400, 'bad_word');
  if (b.yes === null) await env.DB.prepare(`DELETE FROM music_says WHERE track_id = ? AND user_id = ? AND facet = ? AND term = ?`).bind(id, user.id, b.facet, term).run();
  else {
    if (typeof b.yes !== 'boolean') fail(400, 'bad_field');
    if ((await env.DB.prepare(`SELECT COUNT(*) n FROM music_says WHERE user_id = ? AND created_at > ?`).bind(user.id, at - DAY).first()).n >= M.saysPerDay) fail(429, 'enough_today');
    await env.DB.prepare(`INSERT INTO music_says (track_id, user_id, facet, term, yes, created_at) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO UPDATE SET yes = excluded.yes, created_at = excluded.created_at`).bind(id, user.id, b.facet, term, b.yes ? 1 : 0, at).run();
  }
  await build(env, [id]);
  return privateJson({ music: await musicView(env, t, user) });
}
/** GET /v1/tracks/:id/music/history, for its artist and the team: what was changed, by which source. */
export async function musicHistory(request, env, id) {
  const user = await requireUser(request, env), t = await onSong(env, id, user);
  if (t.user_id !== user.id && !rank(user)) fail(403, 'not_yours');
  const rows = (await env.DB.prepare(`SELECT source, facet, was, became, version, at FROM music_history WHERE of_id = ? ORDER BY id DESC LIMIT 40`).bind(id).all()).results;
  return privateJson({ changes: rows.map((r) => ({ ...r, was: JSON.parse(r.was), became: JSON.parse(r.became) })) });
}

// Beats ---------------------------------------------------------------------------

/** GET /v1/beats/match?track=|like=&room=1 : beats that go with a song, with another beat, or with what somebody makes. */
export async function beatMatch(request, env, url) {
  const user = await requireUser(request, env), p = url.searchParams, of = p.get('track') || p.get('like');
  let target, words;
  if (of) { const t = await onSong(env, of, user); target = (await profiles(env, [of])).get(of); words = `like “${t.title}”`; } else { target = await artistProfile(env, user.id); words = 'like what you make'; }
  const rows = (await env.DB.prepare(`SELECT b.id, b.user_id, p.data, (b.uses_n < 3) quiet FROM beats b JOIN users u ON u.id = b.user_id AND u.banned = 0 AND u.deleted = 0 JOIN music_profiles p ON p.of_id = b.id WHERE b.status = 'live' AND b.id != ? ${hiddenFromSql('b.user_id')} ORDER BY b.live_at DESC LIMIT 600`).bind(of || '', user.id, user.id).all()).results;
  const beats = dress(rows.map((r) => ({ id: r.id, by: r.user_id, quiet: !!r.quiet, p: JSON.parse(r.data) })));
  const got = choose(beats, { target: target && Object.keys(target.x).length + Object.keys(target.n).length ? target : null, n: 12, random: () => rand(env), only: (s) => p.get('room') !== '1' || !s.p.n.room || s.p.n.room[0] >= 0.5 });
  return privateJson({ beats: await beatViews(env, got.map((g) => g.id), user.id), why: Object.fromEntries(got.map((g) => [g.id, reason(g, beats, target ? { profile: target, words } : null)]).filter(([, w]) => w.text && w.kind !== 'fresh')) });
}
