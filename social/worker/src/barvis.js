// Barvis listens: automatic feedback on a song. listener/ works out what he
// says; this is who gets it, when, and what becomes of it.
//
// It is always signed Barvis and marked automatic. Only the artist and whoever
// is on the song see it, and it counts for no chart, score, credit or rank:
// nothing in here writes to any of those tables but to take the price of a
// full read, or to give it back.
//
// A song waits as a row in the database, and a timer (index.js, scheduled)
// takes the oldest once a minute. So a phone never waits for a model, and
// nothing is lost when one is away.

import { fail, json, body, now, newId, dayOf, str, bucket, flag, HOUR, DAY } from './util.js';
import { requireUser, requireTeam, requireAdmin, rank } from './auth.js';
import { logged } from './team.js';
import { reviewPlan } from './members.js';
import { run, ReviewDeferred, reviewStage } from './ai.js';
import { notice, runAll } from './notices.js';
import { activeTrack, authorized, cancelClaim, cancelReviews, claim, heardIdentity, queueTired, refund, sameReviewInput, scopedReview, settleClaim, waitForReview } from './barvis-queue.js';
import { RULES } from './rules.js';
import { kindsOf, offered, allOffered } from './kinds.js';
import { saidOf } from './music/profile.js';
import { claimed } from './listener/aim.js';
import { cleanMap } from './listener/map.js';
import { readCritique, belongs } from './critique.js';
import { allStages, hearSong, readSong, keyOf } from './listener/job.js';
import { instrumentalFull } from './listener/listen.js';
import { compare } from './listener/heard.js';
import { readLyrics, wordsIn } from './listener/words.js';
import { pieces, base64 } from './listener/pieces.js';
import { TRAITS, CARES } from './listener/traits.js';
import { STYLE_MODEL } from './listener/style.js';
import { hearSound, readWriting } from './listener/ear.js';

const B = RULES.barvis;
const EARS = '@cf/openai/whisper-large-v3-turbo';

/** Whether he is here at all: only where the model is. */
export const here = (env) => !!env.AI;

// What is kept of a song ------------------------------------------------------

/** What a device says it measured, or '' when that makes no sense. It is only ever shown to whoever sent it. [map]: whether the numbers for every second are kept too; bad ones cost only themselves. */
export function cleanFacts(x, { map: keep = false, durationMs = 0 } = {}) {
  if (!x || typeof x !== 'object') return '';
  const n = (v, lo, hi) => (Number.isFinite(v) ? Math.round(Math.min(hi, Math.max(lo, v)) * 100) / 100 : null);
  const f = {
    v: 1, seconds: n(x.seconds, 0, 7200), lufs: n(x.lufs, -99, 20), peakDb: n(x.peakDb, -99, 40), spread: n(x.spread, 0, 99), silentStart: n(x.silentStart, 0, 7200), silentEnd: n(x.silentEnd, 0, 7200),
    endDb: n(x.endDb, -200, 20), sideDb: n(x.sideDb, -200, 20), corr: n(x.corr, -1, 1), leftRight: n(x.leftRight, -99, 99),
    bands: Array.isArray(x.bands) && x.bands.length === 7 ? x.bands.map((b) => n(b, -200, 0)) : null,
    gaps: (Array.isArray(x.gaps) ? x.gaps : []).slice(0, 20).map((g) => (Array.isArray(g) ? [n(g[0], 0, 7200), n(g[1], 0, 7200)] : [null, null])),
    clipped: (Array.isArray(x.clipped) ? x.clipped : []).slice(0, RULES.maxTrackMs / 1000).map((s) => n(s, 0, 7200)),
  };
  const map = keep ? cleanMap(x.map, f.seconds, { durationMs, curve: x.curve, bands: f.bands }) : null;
  return JSON.stringify(f).includes('null') || !f.seconds ? '' : JSON.stringify({ ...f, ...(map && { map }) });
}

const parse = (text, or) => { try { return text ? JSON.parse(text) : or; } catch { return or; } };
const lineOf = (quote) => `line:${wordsIn(quote).join(' ')}`;

// Who gets it -----------------------------------------------------------------

const waitingRow = (env, { track, user, kind, why, at, cost = 0, id = newId('bv_') }, only, ...bound) => env.DB.prepare(
  `INSERT OR IGNORE INTO barvis_notes (id, track_id, user_id, kind, why, cost, created_at, due_at) SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8 WHERE (${only})
    AND EXISTS (SELECT 1 FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ?2 AND u.id = ?3
      AND t.status = 'live' AND t.barvis_off = 0 AND u.barvis_off = 0 AND u.banned = 0 AND u.deleted = 0)`,
).bind(id, track.id, user.id, kind, why, cost, now(env), at, ...bound);

const FIRSTS = `(SELECT COUNT(DISTINCT track_id) FROM barvis_notes WHERE user_id = ?3 AND kind = 'short' AND why != 'back' AND state != 'failed' AND track_id != ?2)`;
const TODAYS = `(SELECT COUNT(*) FROM barvis_notes WHERE user_id = ?3 AND kind = 'short' AND why = 'member' AND state != 'failed' AND created_at > ?9)`;

const FULLS = "kind = 'full' AND why = 'free' AND state NOT IN ('failed', 'gone')";
const WEEKLY = `(SELECT COUNT(*) FROM barvis_notes WHERE user_id = ?3 AND ${FULLS} AND created_at > ?9) < ?10`;

// An explicit declaration avoids guessing whether unrecognized vocals exist.
const audioOnlyFull = (track) => /^instrumental(?:\b|$)/i.test(track.going_for.trim())
  && !track.lyrics.trim() && parse(track.facts, null);

const hearable = (track) => track.kind === 'song' && !track.battle_only && !track.is_calibration;

/** A place in his queue for a song that goes up, as a statement; null where he has no business. */
export function queued(env, user, track) {
  if (!here(env) || user.barvis_off || track.barvis_off || !hearable(track)) return null;
  const t = now(env);
  const { shortPerDay } = reviewPlan(env, user);
  return shortPerDay
    ? waitingRow(env, { track, user, kind: 'short', why: 'member', at: t }, `${TODAYS} < ?10`, t - DAY, shortPerDay)
    : waitingRow(env, { track, user, kind: 'short', why: 'first', at: t }, `${FIRSTS} < ?9`, B.freeSongs);
}

/** After its words or tags changed he listens again, once a day for each song. Only where he has listened before. */
export async function again(env, user, track) {
  if (!here(env) || user.barvis_off || track.barvis_off || track.status !== 'live' || !hearable(track)) return null;
  const last = await env.DB.prepare(`SELECT created_at, state FROM barvis_notes WHERE track_id = ? AND kind = 'short' AND state IN ('waiting', 'busy', 'done', 'failed') ORDER BY created_at DESC LIMIT 1`).bind(track.id).first();
  // One that waits will read what is there when its turn comes.
  if (!last || last.state === 'waiting') return null;
  return waitingRow(env, { track, user, kind: 'short', why: 'again', at: Math.max(now(env), last.created_at + DAY) }, '1');
}

/** Nothing more waits for a song that is gone, or that he is to leave alone. What was paid comes back. */
export function letGo(env, where, bound, options) {
  return cancelReviews(env, where, [bound], options);
}

// What he does ----------------------------------------------------------------

/** What is known of a style, as job.js wants it. */
const styleStore = (env) => ({
  get: async (key) => {
    try {
      const r = await env.DB.prepare(`SELECT answer FROM styles WHERE key = ?`).bind(key).first();
      return parse(r?.answer, null);
    } catch (error) {
      throw new ReviewDeferred('style lookup unavailable', { cause: error });
    }
  },
  put: async (key, s) => {
    const lease = env.barvisLease(now(env));
    try {
      await env.DB.prepare(`INSERT OR IGNORE INTO styles (key, name, kind, answer, by_model, updated_at)
        SELECT ?, ?, ?, ?, ?, ? WHERE EXISTS (${lease.sql})`)
        .bind(key, s.name, key.startsWith('s:') ? 'sound' : 'writing', JSON.stringify(s), STYLE_MODEL.split('/').pop(), now(env), ...lease.args).run();
    } catch (error) {
      throw new ReviewDeferred('style storage unavailable', { cause: error });
    }
  },
});

/** With BARVIS_IDEAS, how sure the recognizer was of a stretch stays with it. */
const sureOf = (env, s) => (flag(env, 'BARVIS_IDEAS') && Number.isFinite(s.avg_logprob) ? [Math.round(s.avg_logprob * 100) / 100] : []);

function transcribe(env, piece, language, start, pass = 'main') {
  return reviewStage(env, [EARS, pass, start, piece.seconds, language], async () => {
    for (let i = 0; ; i++) {
      try {
        const r = await run(env, EARS, { audio: base64(piece.file), ...(language && { language }) }, { seconds: piece.maxSeconds });
        if (!Array.isArray(r?.segments)) throw new Error('transcription missing segments');
        return { segments: r.segments, language: r.transcription_info?.language || null };
      } catch (e) {
        if (e instanceof ReviewDeferred || i) throw e;
      }
    }
  });
}

/** The words of a song with their times, [[start, end, text]]. Cut at quiet spots, a few pieces at a time. */
async function hearWords(env, track, typed, known) {
  if (track.duration_ms > B.listenMs) return null;
  const obj = await bucket(env).get(track.audio_key);
  if (!obj) return null;
  const cut = pieces(new Uint8Array(await new Response(obj.body).arrayBuffer()));
  if (!cut.length) return null;
  const middle = cut[cut.length >> 1], first = known ? null : await transcribe(env, middle, null, middle.from);
  const language = known ? 'en' : first.language;
  const out = new Map(), put = (p, r) => out.set(p, r.segments.map((s) => [r1(p.from + s.start), r1(p.from + s.end), String(s.text || '').trim(), ...sureOf(env, s)]).filter((s) => s[2]));
  if (first) put(middle, first);
  const rest = cut.filter((p) => !out.has(p));
  for (let i = 0; i < rest.length; i += 3) await allStages(rest.slice(i, i + 3).map(async (p) => put(p, await transcribe(env, p, language, p.from))));
  const all = () => cut.flatMap((p) => out.get(p));
  // Now and then a whole verse is passed over that anyone can hear. Asked in shorter pieces it usually comes.
  if (known) {
    const c = compare(typed, asSegments(all()), track.duration_ms / 1000);
    if (c.skipped?.length) {
      const near = (n, step) => { for (let i = n + step; i > 0 && i <= typed.lines.length; i += step) if (c.at[i] !== undefined && !c.skipped.includes(i)) return c.at[i]; return step < 0 ? 0 : track.duration_ms / 1000; };
      const [a, z] = [near(c.skipped[0], -1), near(c.skipped.at(-1), 1)];
      for (const p of cut.filter((x) => x.from < z && x.from + x.seconds > a).slice(0, 3)) {
        const small = pieces(p.file, 10, 6), got = [];
        for (const s of small) got.push(...(await transcribe(env, s, language, p.from + s.from, 'refine')).segments.map((x) => [r1(p.from + s.from + x.start), r1(p.from + s.from + x.end), String(x.text || '').trim(), ...sureOf(env, x)]).filter((x) => x[2]));
        const words = (l) => l.reduce((n, x) => n + x[2].split(/\s+/).length, 0);
        if (words(got) > words(out.get(p))) out.set(p, got);
      }
    }
  }
  return all();
}
/** How it sounds, by its middle: half a minute is enough to tell rock from rap. */
function hearClip(env, track) {
  const key = track.preview_key || track.audio_key;
  return hearSound(env, key, async () => {
    const obj = await bucket(env).get(key).catch(() => null);
    if (!obj || obj.size > 6e6) return null;
    return base64(new Uint8Array(await new Response(obj.body).arrayBuffer()));
  });
}
const r1 = (x) => Math.round(x * 10) / 10;
const asSegments = (heard) => heard?.map(([start, end, text, sure]) => ({ start, end, text, ...(sure !== undefined && { sure }) })) ?? null;

/** Gives every point a name of its own, for "That's on purpose". */
function named(r) {
  const put = (list, letter) => (list || []).forEach((p, i) => { p.key = `${letter}${i}`; });
  put(r.good, 'g'); put(r.fix, 'f'); put(r.puzzled, 'p');
  if (r.ask) r.ask.key = 'a0';
  (r.parts || []).forEach((p, i) => { if (p.work) p.work.key = `w${i}`; if (p.puzzled) p.puzzled.key = `q${i}`; });
  return r;
}
const pointsOf = (r) => [...(r.fix || []), ...(r.puzzled || []), ...(r.ask ? [r.ask] : []), ...(r.parts || []).flatMap((p) => [p.work, p.puzzled].filter(Boolean))];

async function transcript(env, n, track, last) {
  const typed = readLyrics(track.lyrics), known = typed.count >= 12 && typed.english;
  const identity = heardIdentity(track, EARS, known ? 'en' : 'auto');
  let heard = n.heard_for === identity ? parse(n.heard, null) : null;
  if (!heard) {
    const earlier = await env.DB.prepare(
      `SELECT heard FROM barvis_notes WHERE track_id = ? AND user_id = ? AND heard_for = ?
        AND state IN ('done', 'busy', 'waiting', 'failed') AND heard != '' ORDER BY created_at DESC LIMIT 1`,
    ).bind(track.id, n.user_id, identity).first().catch((error) => {
      throw new ReviewDeferred('transcription lookup unavailable', { cause: error });
    });
    heard = parse(earlier?.heard, null);
  }
  if (!heard) {
    try { heard = await hearWords(env, track, typed, known); }
    catch (e) {
      if (e instanceof ReviewDeferred || !last) throw e;
      return null;
    }
  }
  if (heard && n.heard_for !== identity) {
    const lease = authorized(env, n, track, now(env));
    try {
      const saved = await env.DB.prepare(`UPDATE barvis_notes SET heard = ?, heard_for = ? WHERE ${lease.sql}`)
        .bind(JSON.stringify(heard), identity, ...lease.args).run();
      if (!saved.meta.changes) throw new ReviewDeferred('transcription lease unavailable');
    } catch (error) {
      throw new ReviewDeferred('transcription checkpoint unavailable', { cause: error });
    }
  }
  return heard;
}

/** Takes the next admitted song. A resource interruption stops this tick. */
export async function work(env) {
  if (!here(env)) return false;
  let n, track;
  try {
    n = await claim(env);
    if (!n) return false;
    track = await activeTrack(env, n);
    if (!track) { await runAll(env, cancelClaim(env, n)); return true; }
  } catch {
    console.error(JSON.stringify({ at: 'barvis', event: 'admission_unavailable' }));
    return false;
  }
  const last = n.tries >= B.tries;
  try {
    const instrumental = n.kind === 'full' && audioOnlyFull(track);
    if (instrumental) {
      const kinds = kindsOf(track);
      await finish(env, n, track, named(instrumentalFull(instrumental, kinds)), kinds);
      return true;
    }
    if (n.kind === 'full') {
      const lyrics = readLyrics(track.lyrics);
      if (lyrics.count < 12 || !lyrics.english) throw new Error('the lyrics required for this review are unavailable');
    }
    const scoped = scopedReview(env, n, track);
    const heard = await transcript(scoped, n, track, last);
    const kinds = kindsOf(track), meant = parse(track.meant, []);
    const song = { facts: parse(track.facts, null), lyrics: track.lyrics, goal: track.going_for, ...kinds, heard: asSegments(heard), meant: meant.filter((m) => TRAITS[m]) };
    // Nobody said what kind of song it is: then he goes by his ears, and says so.
    if (!kinds.sound.length || !kinds.writing.length) {
      const text = song.lyrics?.trim() || (heard || []).map((h) => h[2]).join('\n');
      const [s, w] = await allStages([kinds.sound.length ? [] : hearClip(scoped, track), kinds.writing.length ? [] : readWriting(scoped, text)]);
      if (s.length) song.sound = s;
      if (w.length) song.writing = w;
      if (s.length + w.length) { song.guessed = [...s, ...w]; song.guess = { v: 1, ...(s.length && { sound: s }), ...(w.length && { writing: w }) }; }
    }
    // Whether to lead with the words or the sound: off until it is let out. Then every other list the artist, or a curator, tagged it from counts too.
    if (flag(env, 'BARVIS_LEADS')) {
      song.leads = true;
      song.tags = claimed(await saidOf(env, track.id));
    }
    // What to try next, on lines he heard clearly and on the sound (listener/ideas.js): off until it is let out.
    if (flag(env, 'BARVIS_IDEAS')) song.ideas = true;
    const store = styleStore(scoped);
    const r = n.kind === 'full' ? await readSong(scoped, store, song) : await hearSong(scoped, store, song);
    if (!r) throw new Error('the model gave nothing to go by');
    // The third time, what did work is shown, and it says what is missing. With nothing at all there is nothing to show.
    if (r.missed?.length && (!last || (!song.facts && !heard))) throw new Error(`missing: ${r.missed}`);
    if (track.duration_ms > B.listenMs) r.unsure?.push('It’s long, so I didn’t listen for every word.');
    // What was on purpose the last time still is.
    const lines = new Set(meant.filter((m) => m.startsWith('line:'))), stays = (p) => (p?.quote ? !lines.has(lineOf(p.quote)) : !(p?.id === 'idea_sound' && meant.includes(p.id)));
    if (r.fix) { r.fix = r.fix.filter(stays); r.puzzled = r.puzzled.filter(stays); }
    for (const p of r.parts || []) { if (!stays(p.work)) p.work = null; if (!stays(p.puzzled)) p.puzzled = null; }
    // What he took it for is kept with the rest, so that it is worked out once (music/profile.js).
    await finish(env, n, track, { ...named(r), ...(song.guess && { guess: song.guess }) }, kinds);
  } catch (e) {
    try {
      if (!(e instanceof ReviewDeferred)) {
        console.error(JSON.stringify({ at: 'barvis', note: n.id, tries: n.tries, event: 'processing_incomplete' }));
        const retry = await (last
          ? failReview(env, n, track)
          : waitForReview(env, n, now(env) + B.againMs * n.tries, { track }).run());
        if (retry.meta.changes) return true;
      }
      // The authorized snapshot may have changed, or a reservation/storage
      // operation may be unavailable. Neither uses up a provider retry.
      const current = await activeTrack(env, n);
      if (current) {
        const retry = now(env) + B.againMs;
        const due = sameReviewInput(track, current) ? Math.max(retry, e?.retryAt ?? 0) : retry;
        await waitForReview(env, n, due, { defer: true }).run();
      } else await runAll(env, cancelClaim(env, n));
    } catch {
      console.error(JSON.stringify({ at: 'barvis', note: n.id, event: 'recovery_unavailable' }));
    }
    return false;
  }
  return true;
}

async function failReview(env, n, track) {
  const t = now(env);
  const { begin, guard, only } = settleClaim(env, n, authorized(env, n, track, t));
  const out = await runAll(env, [
    begin,
    n.cost > 0 && refund(env, guard),
    n.kind === 'full' && notice(env, { to: n.user_id, key: `barvis:${n.track_id}`, kind: 'barvis_back', track: n.track_id, body: String(n.cost), only }),
    env.DB.prepare(`UPDATE barvis_notes SET state = 'failed', done_at = ?, checkpoints = '{}' WHERE ${guard.sql}`).bind(t, ...guard.args),
  ]);
  return out.at(-1);
}

async function finish(env, n, track, r, kinds) {
  const t = now(env), told = [];
  const { begin, guard, only } = settleClaim(env, n, authorized(env, n, track, t));
  if (n.kind === 'short') {
    const keys = [...kinds.sound.map((s) => keyOf(s, 'Style')), ...kinds.writing.map((w) => keyOf(w, 'Kind of writing', kinds.sound[0]))];
    for (const id of new Set(r.fix.map((p) => p.id).filter((x) => TRAITS[x]))) for (const key of keys) told.push(env.DB.prepare(
      `INSERT OR IGNORE INTO style_says (key, trait, user_id, says, created_at)
       SELECT key, ?2, ?3, 'told', ?4 FROM styles WHERE key = ?1 AND json_extract(answer, '$.takes.' || ?2) = 'wrong' AND EXISTS (${only.sql})`,
    ).bind(key, id, n.user_id, t, ...only.args));
  }
  try {
    const out = await runAll(env, [
      begin,
      env.DB.prepare(`UPDATE barvis_notes SET state = 'old', result = '', heard = '', heard_for = '', says = '', checkpoints = '{}'
        WHERE track_id = ? AND kind = ? AND state IN ('done', 'failed') AND id != ? AND EXISTS (${only.sql})`).bind(n.track_id, n.kind, n.id, ...only.args),
      ...told,
      notice(env, { to: n.user_id, key: `barvis:${n.track_id}`, kind: 'barvis', track: n.track_id, body: n.kind, only }),
      env.DB.prepare(`UPDATE barvis_notes SET state = 'done', result = ?, done_at = ?, checkpoints = '{}' WHERE ${guard.sql}`)
        .bind(JSON.stringify(r), t, ...guard.args),
    ]);
    if (!out.at(-1).meta.changes) throw new ReviewDeferred('publication lease unavailable');
  } catch (error) {
    throw new ReviewDeferred('publication unavailable', { cause: error });
  }
}

// What people see -------------------------------------------------------------

/** A song for whoever may read what he says: its artist, and who is on it. */
async function theirs(request, env, id, own = false) {
  const user = await requireUser(request, env);
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(id).first();
  const mine = track?.user_id === user.id;
  const on = !mine && !own && track?.status === 'live' && (await env.DB.prepare(`SELECT 1 FROM track_feats WHERE track_id = ? AND user_id = ?`).bind(id, user.id).first());
  if (!track || track.status === 'removed' || (!mine && !on)) fail(404, 'no_track');
  return { user, track, mine };
}

function shown(n) {
  if (!n?.result) return null;
  const r = JSON.parse(n.result), says = parse(n.says, {}), purpose = says.purpose || [];
  for (const p of pointsOf(r)) p.meant = purpose.includes(p.key);
  delete r.guess;
  return { ...r, at: n.done_at, useful: says.useful ?? null, automatic: true };
}

async function view(env, user, track, mine) {
  const rows = (await env.DB.prepare(`SELECT kind, state, started_at, due_at, result, says, done_at FROM barvis_notes
    WHERE track_id = ? AND state IN ('waiting', 'busy', 'done', 'failed') ORDER BY created_at DESC`).bind(track.id).all()).results;
  const t = now(env), full = B.full, off = track.barvis_off ? 'song' : (mine ? user : await env.DB.prepare(`SELECT barvis_off FROM users WHERE id = ?`).bind(track.user_id).first())?.barvis_off ? 'all' : null;
  const tired = rows.some((n) => n.state === 'waiting') && await queueTired(env);
  const state = (kind) => {
    const list = rows.filter((n) => n.kind === kind), open = list.find((n) => ['waiting', 'busy'].includes(n.state)), done = list.find((n) => n.state === 'done');
    return { state: open ? (open.state === 'waiting' && ((tired && open.started_at === null) || open.due_at > t + HOUR) ? 'later' : 'waiting') : done ? 'done' : list.length ? 'failed' : 'none', note: shown(done) };
  };
  const out = { here: here(env), off, mine, short: off ? { state: 'off', note: null } : state('short'), full: off ? { state: 'off', note: null } : state('full') };
  if (!mine || off || !here(env) || track.status !== 'live' || !hearable(track)) return out;
  const plan = reviewPlan(env, user), { shortPerDay, fullPerWeek } = plan;
  // A song from before, or one that went by him: he can be sent to it.
  if (['none', 'failed'].includes(out.short.state)) {
    const [firsts, today] = [(await env.DB.prepare(`SELECT COUNT(DISTINCT track_id) n FROM barvis_notes WHERE user_id = ? AND kind = 'short' AND why != 'back' AND state != 'failed' AND track_id != ?`).bind(user.id, track.id).first()).n,
      (await env.DB.prepare(`SELECT COUNT(*) n FROM barvis_notes WHERE user_id = ? AND kind = 'short' AND why = 'member' AND state != 'failed' AND created_at > ?`).bind(user.id, t - DAY).first()).n];
    out.ask = shortPerDay ? { open: today < shortPerDay, why: today < shortPerDay ? 'member' : 'today' } : { open: firsts < B.freeSongs, why: firsts < B.freeSongs ? 'first' : 'members' };
  }
  const l = readLyrics(track.lyrics);
  const used = fullPerWeek ? (await env.DB.prepare(`SELECT COUNT(*) n FROM barvis_notes WHERE user_id = ? AND ${FULLS} AND created_at > ?`).bind(user.id, t - 7 * DAY).first()).n : 0;
  const free = used < fullPerWeek;
  if (fullPerWeek) out.includedRemaining = Math.max(0, fullPerWeek - used);
  const instrumental = !!audioOnlyFull(track);
  out.offer = { credits: full.credits, cents: full.cents, free, have: user.credits, open: instrumental || (l.count >= 12 && l.english),
    why: instrumental ? null : l.count < 12 ? 'lyrics' : l.english ? null : 'language' };
  return out;
}

/** GET /v1/tracks/:id/barvis */
export async function onSong(request, env, id) {
  const { user, track, mine } = await theirs(request, env, id);
  return json({ barvis: await view(env, user, track, mine) });
}

/** POST /v1/tracks/:id/barvis {kind: 'short' | 'full', with?: 'free' | 'credits'}: sends him to a song. */
export async function send(request, env, id) {
  const { user, track } = await theirs(request, env, id, true);
  const b = await body(request);
  if (!here(env)) fail(503, 'barvis_away', 'Barvis isn’t here yet');
  if (user.barvis_off || track.barvis_off) fail(409, 'barvis_off', 'Barvis is switched off');
  if (track.status !== 'live' || !hearable(track)) fail(409, 'not_a_song', 'He only listens to songs');
  const now_ = await view(env, user, track, true), t = now(env);
  if (b.kind === 'short') {
    if (!now_.ask) fail(409, 'barvis_on_it', 'He has listened to this one, or he’s about to');
    if (!now_.ask.open) fail(403, now_.ask.why === 'members' ? 'members_only' : 'enough_today', now_.ask.why === 'members' ? 'Members get Barvis on every song' : 'That’s enough songs for one day');
    // Recheck in the insert so parallel requests cannot claim the same slot.
    const made = await queued(env, user, track).run();
    if (!made.meta.changes) fail(409, 'review_changed', 'Your review allowance changed. Refresh this song.');
  } else if (b.kind === 'full') {
    if (now_.full.state === 'waiting' || now_.full.state === 'later') fail(409, 'barvis_on_it', 'He’s on it already');
    if (!now_.offer.open) fail(409, 'no_lyrics', now_.offer.why === 'lyrics' ? 'Type your lyrics in first. He reads them line by line' : 'He only reads English so far');
    const free = now_.offer.free, cost = free ? 0 : B.full.credits;
    // Nobody pays without having been shown that it costs something.
    if (!free && b.with !== 'credits') fail(402, 'not_free', `That takes ${cost} credits`);
    const nid = newId('bv_');
    const [made] = await env.DB.batch([
      waitingRow(env, { track, user, kind: 'full', why: free ? 'free' : 'credits', at: t, cost, id: nid },
        ...(free ? [WEEKLY, t - 7 * DAY, reviewPlan(env, user).fullPerWeek] : ['(SELECT credits FROM users WHERE id = ?3) >= ?6'])),
      ...(cost ? [
        env.DB.prepare(`UPDATE users SET credits = credits - ?1 WHERE id = ?2 AND EXISTS (SELECT 1 FROM barvis_notes WHERE id = ?3)`).bind(cost, user.id, nid),
        env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) SELECT ?1, ?2, ?3, 'spent_read', ?4, ?5 WHERE EXISTS (SELECT 1 FROM barvis_notes WHERE id = ?6)`).bind(newId('l_'), user.id, -cost, dayOf(t), t, nid),
      ] : []),
    ]);
    if (!made.meta.changes) {
      if (free) fail(409, 'review_changed', 'Your review allowance changed. Refresh this song.');
      if (user.credits < cost) fail(402, 'not_enough_credits', `That takes ${cost} credits. You have ${user.credits}`);
      fail(409, 'barvis_on_it', 'He’s on it already');
    }
  } else fail(400, 'bad_field');
  const fresh = await env.DB.prepare(`SELECT * FROM users WHERE id = ?`).bind(user.id).first();
  return json({ barvis: await view(env, fresh, track, true), credits: fresh.credits }, 201);
}

/** PUT /v1/tracks/:id/barvis {useful?: true | false | null, kind?} or {point, purpose: true | false, kind?}: what the artist says to it. */
export async function say(request, env, id) {
  const { user, track } = await theirs(request, env, id, true);
  const b = await body(request);
  const n = await env.DB.prepare(`SELECT id, kind, result, says FROM barvis_notes WHERE track_id = ? AND kind = ? AND state = 'done' ORDER BY created_at DESC LIMIT 1`).bind(id, b.kind === 'full' ? 'full' : 'short').first();
  if (!n) fail(404, 'no_note');
  const r = JSON.parse(n.result), says = parse(n.says, {}), t = now(env), stmts = [], learned = [];
  const mark = (trait, to) => { if (TRAITS[trait]) { learned.push(trait); stmts.push(env.DB.prepare(`UPDATE style_says SET says = ?1, created_at = ?2 WHERE trait = ?3 AND user_id = ?4 AND key IN (SELECT value FROM json_each(?5))`).bind(to, t, trait, user.id, JSON.stringify(keysOf(track)))); } };
  if (b.useful !== undefined) {
    if (![true, false, null].includes(b.useful)) fail(400, 'bad_field');
    says.useful = b.useful;
    if (n.kind === 'short') for (const p of r.fix) if (!(says.purpose || []).includes(p.key)) mark(p.id, b.useful === false ? 'no' : 'told');
  } else {
    const p = pointsOf(r).find((x) => x.key === b.point) || fail(404, 'no_point');
    const on = b.purpose !== false, meant = new Set(parse(track.meant, [])), what = TRAITS[p.id] && !p.quote ? p.id : p.quote ? lineOf(p.quote) : p.id;
    says.purpose = (says.purpose || []).filter((k) => k !== p.key);
    if (on) { says.purpose.push(p.key); meant.add(what); } else meant.delete(what);
    stmts.push(env.DB.prepare(`UPDATE tracks SET meant = ? WHERE id = ?`).bind(JSON.stringify([...meant].slice(-40)), id));
    if (n.kind === 'short') mark(p.id, on ? 'purpose' : says.useful === false ? 'no' : 'told');
  }
  await runAll(env, [env.DB.prepare(`UPDATE barvis_notes SET says = ? WHERE id = ?`).bind(JSON.stringify(says), n.id), ...stmts]);
  for (const trait of learned) await learn(env, keysOf(track), trait);
  return json({ barvis: await view(env, user, track, true) });
}

/** GET /v1/barvis: the last song he has listened to, and whether he comes to the next one. */
export async function mine(request, env) {
  const user = await requireUser(request, env);
  const n = await env.DB.prepare(
    `SELECT n.track_id, n.state, n.done_at, t.title FROM barvis_notes n JOIN tracks t ON t.id = n.track_id AND t.status = 'live' AND t.barvis_off = 0
      WHERE n.user_id = ? AND n.state IN ('done', 'waiting', 'busy') ORDER BY n.state = 'done' DESC, COALESCE(n.done_at, n.created_at) DESC LIMIT 1`,
  ).bind(user.id).first();
  const t = now(env), { shortPerDay } = reviewPlan(env, user);
  const c = await env.DB.prepare(`SELECT COUNT(DISTINCT CASE WHEN state != 'failed' AND why != 'back' THEN track_id END) firsts, COALESCE(SUM(why = 'member' AND state != 'failed' AND created_at > ?), 0) today FROM barvis_notes WHERE user_id = ? AND kind = 'short'`).bind(t - DAY, user.id).first();
  // What becomes of the next song they post: 'member', 'first', or why he won't come: 'today', 'members'.
  const next = shortPerDay ? (c.today < shortPerDay ? 'member' : 'today') : c.firsts < B.freeSongs ? 'first' : 'members';
  return json({ here: here(env), off: !!user.barvis_off, next, latest: n && !user.barvis_off ? { trackId: n.track_id, title: n.title, done: n.state === 'done', at: n.done_at } : null });
}

/** GET /v1/kinds, ?v=2 for the long lists: the tags on offer when posting. */
export async function kinds(request, env) {
  await requireUser(request, env);
  // An app that knows the long lists asks for them; one from before draws every tag side by side and takes two of each.
  if (new URL(request.url).searchParams.get('v') === '2') return json({ ...(await allOffered(env)), each: B.tagsEach, barvis: flag(env, 'BARVIS_LEADS') ? B.tagsEach : B.goesBy });
  return json({ ...(await offered(env)), each: 2 });
}

// How he learns ---------------------------------------------------------------

const keysOf = (track) => { const k = kindsOf(track); return [...k.sound.map((s) => keyOf(s, 'Style')), ...k.writing.map((w) => keyOf(w, 'Kind of writing', k.sound[0]))]; };

/** When enough artists of a style say that something is no mistake in it, it stops being one. Never the other way round, and not where the team has decided. */
async function learn(env, keys, trait) {
  for (const key of keys) {
    const c = await env.DB.prepare(`SELECT COUNT(*) told, COALESCE(SUM(says != 'told'), 0) no FROM style_says WHERE key = ? AND trait = ?`).bind(key, trait).first();
    if (c.no < B.learnFrom || c.no * 2 <= c.told) continue;
    const r = await env.DB.prepare(`SELECT answer FROM styles WHERE key = ?`).bind(key).first(), s = r && parse(r.answer, null);
    if (s?.takes?.[trait] !== 'wrong' || s.fixed?.includes(trait)) continue;
    s.takes[trait] = 'depends';
    await env.DB.prepare(`UPDATE styles SET answer = ?, changed_by = 'artists', updated_at = ? WHERE key = ? AND answer = ?`).bind(JSON.stringify(s), now(env), key, r.answer).run();
  }
}

/** GET /v1/admin/styles */
export async function styles(request, env) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const [rows, says] = (await env.DB.batch([
    env.DB.prepare(`SELECT * FROM styles ORDER BY updated_at DESC LIMIT 300`),
    env.DB.prepare(`SELECT key, COUNT(DISTINCT user_id) told, COUNT(DISTINCT CASE WHEN says != 'told' THEN user_id END) no FROM style_says GROUP BY key`),
  ])).map((r) => r.results);
  const by = new Map(says.map((s) => [s.key, s]));
  return json({ styles: rows.map((r) => ({ key: r.key, name: r.name, kind: r.kind, within: r.key.split('@')[1] ?? null, changedBy: !r.changed_by ? null : r.changed_by === 'artists' ? 'artists' : 'team', at: r.updated_at, told: by.get(r.key)?.told ?? 0, no: by.get(r.key)?.no ?? 0 })) });
}

/** What judges ask for in songs of a style, counted, never quoted. Only from enough of them. */
async function judgesOn(env, r) {
  const column = r.kind === 'sound' ? 'sound_tags' : 'writing_tags';
  const rows = (await env.DB.prepare(
    `SELECT j.judge_id, c.body, t.lyrics FROM judgments j JOIN comments c ON c.id = j.comment_id AND c.status = 'live' JOIN tracks t ON t.id = j.track_id
      WHERE EXISTS (SELECT 1 FROM json_each(NULLIF(t.${column}, '')) WHERE value = ?) ORDER BY j.created_at DESC LIMIT 300`,
  ).bind(r.name).all()).results;
  const judges = new Set(rows.map((x) => x.judge_id)).size;
  if (judges < B.judgesFrom) return { judges, needs: B.judgesFrom, asks: null };
  const asks = { bars: 0, delivery: 0, song: 0, keep: 0 };
  for (const x of rows) { const c = readCritique(x.body, { lyrics: x.lyrics }); if (c.kind !== 'useful') continue; if (c.fixes.length) belongs(c.parts).forEach((on, i) => { if (on) asks[['bars', 'delivery', 'song'][i]]++; }); if (c.keeps.length) asks.keep++; }
  return { judges, needs: B.judgesFrom, comments: rows.length, asks };
}

async function styleView(env, user, r) {
  const s = JSON.parse(r.answer);
  const [told, who] = [(await env.DB.prepare(`SELECT trait, COUNT(*) told, SUM(says = 'purpose') purpose, SUM(says = 'no') no FROM style_says WHERE key = ? GROUP BY trait`).bind(r.key).all()).results,
    r.changed_by && r.changed_by !== 'artists' ? await env.DB.prepare(`SELECT handle FROM users WHERE id = ?`).bind(r.changed_by).first() : null];
  return {
    key: r.key, name: r.name, kind: r.kind, within: r.key.split('@')[1] ?? null, known: s.known, cares: s.cares, at: r.updated_at, changedBy: r.changed_by === 'artists' ? 'artists' : who?.handle ?? null, can: rank(user) > 1,
    traits: Object.entries(TRAITS).map(([id, says]) => ({ id, says, take: s.takes[id] ?? 'depends', fixed: !!s.fixed?.includes(id), ...(({ told: n = 0, purpose = 0, no = 0 } = {}) => ({ told: n, purpose, no }))(told.find((x) => x.trait === id)) })),
    allCares: CARES, judges: await judgesOn(env, r),
  };
}

/** GET and PATCH /v1/admin/styles/:key {takes?: {trait: take}, cares?: []}: the yardstick of one style. */
export async function style(request, env, key, change) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const get = () => env.DB.prepare(`SELECT * FROM styles WHERE key = ?`).bind(key).first();
  const r = (await get()) || fail(404, 'no_style');
  if (!change) return json({ style: await styleView(env, user, r) });
  requireAdmin(user);
  const b = await body(request), s = JSON.parse(r.answer), said = [];
  for (const [trait, take] of Object.entries(b.takes || {})) {
    if (!TRAITS[trait] || !['wanted', 'fine', 'wrong', 'depends'].includes(take)) fail(400, 'bad_field');
    s.takes[trait] = take; s.fixed = [...new Set([...(s.fixed || []), trait])]; said.push(`${trait.replaceAll('_', ' ')}: ${take}`);
  }
  if (b.cares !== undefined) {
    if (!Array.isArray(b.cares) || b.cares.length > 3 || b.cares.some((c) => !CARES[c])) fail(400, 'bad_field');
    s.cares = b.cares; said.push(`comes for: ${b.cares.join(', ')}`);
  }
  if (!said.length) fail(400, 'bad_field');
  await runAll(env, [
    env.DB.prepare(`UPDATE styles SET answer = ?, changed_by = ?, updated_at = ? WHERE key = ?`).bind(JSON.stringify(s), user.id, now(env), key),
    logged(env, user, 'style', 'style', key, { note: `${r.name}: ${said.join('; ')}` }),
  ]);
  return json({ style: await styleView(env, user, await get()) });
}

export const goingFor = (v) => (v ? str(String(v).replace(/\s+/g, ' '), { max: B.goalMax, name: 'line' }) : '');
