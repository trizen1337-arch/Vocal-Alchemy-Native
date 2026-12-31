// What is known about a song or a beat, and who says so (DMTC,
// docs/listener-radio/ARCHITECTURE.md). Every source has its own rows, so
// nobody writes over anybody else: what the artist says, what Barvis guessed,
// what a curator decided, what listeners agree on, what was measured and what
// the beat maker wrote down. One small profile is made of all of them, and
// everything that recommends reads only that.
//
// What nobody knows is left out. It is never filled in, and never held against
// a song.

import { DAY, now, fail, marks } from '../util.js';
import { runAll } from '../notices.js';
import { kindsOf } from '../kinds.js';
import { hateful } from '../critique.js';
import { styleKey } from '../listener/style.js';
import { RULES } from '../rules.js';
import { FACETS, LISTS, TAXONOMY, canon, known, upward } from './taxonomy.js';
import { MEASURED, measured, readKey, keyName, folded } from './measure.js';

/** Goes up when a profile is put together another way; the ones from before are made again, a few at a time. */
export const PROFILE = TAXONOMY * 100 + 1;
export const SOURCES = ['artist', 'barvis', 'curator', 'audience', 'measured', 'generated'];
/** Numbers and names that are no list. Whose word goes first where they differ: whoever decided it, then whoever wrote it down, then what was measured. */
export const NUMBERS = ['bpm', 'key', 'meter', 'energy', 'lufs', 'spread', 'low', 'high', 'width', 'pace', 'room', 'groove'];
const FIRST = ['curator', 'generated', 'artist', 'audience', 'barvis', 'measured'];
const SURE = { artist: 0.9, beat: 0.85, barvis: 0.55, curator: 0.97, generated: 1 };

const parse = (text, or) => { try { return text ? JSON.parse(text) : or; } catch { return or; } };
const round = (x) => Math.round(x * 100) / 100;
const row = (source, facet, term, sure, version, value = '') => ({ source, facet, term, value: String(value), sure: round(sure), version });

/** The rows that follow from what is stored about a song or beat already. What people wrote in by hand (details, curators, the beat maker) has rows of its own. */
export function derived(t, { beat = null, guess = null, says = [] } = {}) {
  const out = [], kinds = kindsOf(t);
  for (const f of ['sound', 'writing']) for (const k of kinds[f]) out.push(row('artist', f, canon(f, k), SURE.artist, 'tags'));
  const b = t.bpm !== undefined ? t : beat, via = t.bpm !== undefined ? 'beat' : 'its beat';
  if (b) {
    if (b.bpm) out.push(row('artist', 'bpm', 'is', SURE.beat, via, b.bpm));
    const key = readKey(b.music_key);
    if (key) out.push(row('artist', 'key', 'is', key.scale ? SURE.beat : 0.5, via, keyName(key)));
  }
  for (const f of ['sound', 'writing']) if (!kinds[f].length) for (const k of guess?.[f] ?? []) if (known(f, k)) out.push(row('barvis', f, known(f, k), SURE.barvis, `barvis${guess.v ?? 1}`));
  for (const [name, [value, sure]] of Object.entries(measured(parse(t.facts, null), t.hits))) out.push(row('measured', name, 'is', sure, MEASURED, value));
  // A few people saying the same is worth something, and never as much as the artist's own word.
  for (const s of says) if (s.yes + s.no >= RULES.music.saysFrom && s.yes > s.no) out.push(row('audience', s.facet, s.term, Math.min(0.7, s.yes / (s.yes + s.no + 2)), `${s.yes}/${s.yes + s.no}`));
  return out;
}

/** One small profile out of all the rows: {x: {facet: {word: how sure}}, n: {number: [value, how sure, source]}}. */
export function merge(rows) {
  const x = {}, n = {}, no = new Set(rows.filter((r) => r.source === 'curator' && r.sure < 0).map((r) => `${r.facet}:${r.term}`));
  for (const r of rows) {
    if (r.sure <= 0) continue;
    if (FACETS[r.facet]) {
      if (no.has(`${r.facet}:${r.term}`)) continue;
      const f = (x[r.facet] ??= {});
      f[r.term] = round(1 - (1 - (f[r.term] ?? 0)) * (1 - Math.min(r.sure, 0.99)));
    }
  }
  for (const name of NUMBERS) {
    const all = rows.filter((r) => r.facet === name && r.sure > 0).sort((a, b) => FIRST.indexOf(a.source) - FIRST.indexOf(b.source));
    if (!all.length) continue;
    const [a] = all, value = ['key', 'meter'].includes(name) ? a.value : Number(a.value);
    let sure = a.sure;
    // Two that don't know of each other and say the same are surer together.
    if (name === 'bpm') for (const o of all.slice(1)) if (Math.abs(folded(Number(o.value)) - folded(value)) < 1.5) sure = round(1 - (1 - sure) * (1 - o.sure));
    n[name] = [value, sure, a.source];
  }
  return { x, n };
}

const SONG = `SELECT t.id, t.user_id, t.genre, t.sound_tags, t.writing_tags, t.facts, t.hits, b.bpm beat_bpm, b.music_key beat_key,
  (SELECT n.result FROM barvis_notes n WHERE n.track_id = t.id AND n.kind = 'short' AND n.state = 'done' ORDER BY n.done_at DESC LIMIT 1) heard
  FROM tracks t LEFT JOIN beats b ON b.id = t.beat_id AND b.status = 'live'`;
const BEAT = `SELECT b.id, b.user_id, b.genre, b.bpm, b.music_key FROM beats b`;
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const plain = (rows) => rows.map((r) => [r.term, r.value, r.sure]).sort((a, b) => (a[0] < b[0] ? -1 : 1));

/** Makes the profiles of these songs and beats, from what is stored by now. Doing it twice changes nothing. */
export async function build(env, ids) {
  const t = now(env), made = new Map();
  for (let i = 0; i < ids.length; i += 40) {
    const some = ids.slice(i, i + 40), m = marks(some);
    const [songs, beats, facts, says] = (await env.DB.batch([
      env.DB.prepare(`${SONG} WHERE t.id IN (${m}) AND t.kind = 'song' AND t.status != 'removed'`).bind(...some),
      env.DB.prepare(`${BEAT} WHERE b.id IN (${m}) AND b.status != 'removed'`).bind(...some),
      env.DB.prepare(`SELECT * FROM music_facts WHERE of_id IN (${m})`).bind(...some),
      env.DB.prepare(`SELECT s.track_id, s.facet, s.term, SUM(s.yes) yes, SUM(1 - s.yes) no FROM music_says s JOIN users u ON u.id = s.user_id AND u.banned = 0 AND u.deleted = 0 WHERE s.track_id IN (${m}) GROUP BY s.track_id, s.facet, s.term`).bind(...some),
    ])).map((r) => r.results);
    const stmts = [];
    for (const it of [...songs, ...beats]) {
      const had = facts.filter((f) => f.of_id === it.id), byHand = had.filter((f) => !isDerived(f));
      const own = new Set(byHand.map((f) => `${f.source}|${f.facet}|${f.term}`));
      const fresh = derived(it, { beat: it.beat_bpm || it.beat_key ? { bpm: it.beat_bpm, music_key: it.beat_key } : null, guess: parse(it.heard, null)?.guess, says: says.filter((s) => s.track_id === it.id) }).filter((r) => !own.has(`${r.source}|${r.facet}|${r.term}`));
      const lists = (l) => Map.groupBy(l, (r) => `${r.source}|${r.facet}`);
      const old = lists(had.filter(isDerived)), next = lists(fresh);
      for (const k of new Set([...old.keys(), ...next.keys()])) {
        const a = plain(old.get(k) ?? []), b = plain(next.get(k) ?? []);
        if (same(a, b)) continue;
        const [source, facet] = k.split('|');
        stmts.push(...change(env, it.id, source, facet, next.get(k) ?? [], { was: a, version: (next.get(k) ?? old.get(k))[0].version, at: t, only: derivedVersions(source) }));
      }
      const data = merge([...byHand, ...fresh]);
      made.set(it.id, data);
      stmts.push(env.DB.prepare(`INSERT INTO music_profiles (of_id, user_id, data, version, stale, built_at) VALUES (?1, ?2, ?3, ?4, 0, ?5)
        ON CONFLICT (of_id) DO UPDATE SET data = ?3, version = ?4, stale = 0, built_at = ?5`).bind(it.id, it.user_id, JSON.stringify(data), PROFILE, t));
    }
    await runAll(env, stmts);
  }
  return made;
}
/** Rows that [build] makes and takes away by itself, by where they come from. */
const DERIVED = { artist: ['tags', 'beat', 'its beat'], barvis: null, measured: null, audience: null };
const isDerived = (r) => r.source in DERIVED && (!DERIVED[r.source] || DERIVED[r.source].includes(r.version));
const derivedVersions = (source) => DERIVED[source];

/** Statements that put [rows] in place of what a source has said in one list, and write down what was there. */
function change(env, id, source, facet, rows, { was, version, by = null, at, only = null }) {
  const became = plain(rows);
  return [
    env.DB.prepare(`DELETE FROM music_facts WHERE of_id = ? AND source = ? AND facet = ?${only ? ` AND version IN (${marks(only)})` : ''}`).bind(id, source, facet, ...(only ?? [])),
    ...rows.map((r) => env.DB.prepare(`INSERT OR REPLACE INTO music_facts (of_id, source, facet, term, value, sure, version, by_id, at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, source, facet, r.term, r.value, r.sure, r.version, by, at)),
    // The first time something is found out by itself, the row says when. A history begins where something changes, or somebody decides.
    ...(!was.length && !by ? [] : [env.DB.prepare(`INSERT INTO music_history (of_id, source, facet, was, became, version, by_id, at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, source, facet, JSON.stringify(was), JSON.stringify(became), version, by, at),
    env.DB.prepare(`DELETE FROM music_history WHERE of_id = ?1 AND id <= (SELECT id FROM music_history WHERE of_id = ?1 ORDER BY id DESC LIMIT 1 OFFSET ?2)`).bind(id, RULES.music.historyMost)]),
  ];
}

/** Everything somebody says by hand about a song, checked: {facet: [words]} and {energy, bpm, key, meter}. A word nobody has said before may only be a sound or a kind of writing, which are tags of their own. */
export function cleanDetails(b, { most = true } = {}) {
  const out = {};
  for (const [f, x] of Object.entries(FACETS)) {
    if (b[f] === undefined) continue;
    if (!Array.isArray(b[f])) fail(400, 'bad_details');
    const own = ['sound', 'writing'].includes(f), words = [];
    for (const w of b[f].slice(0, 40)) {
      const k = known(f, w) ?? (own ? styleKey(w).slice(0, 30).trim() : null);
      if (!k || k.length < 2 || hateful(k)) fail(400, 'bad_detail', `“${String(w).slice(0, 40)}” isn’t one of them`);
      if (!words.includes(k)) words.push(k);
    }
    if (most && words.length > x.most) fail(400, 'too_many_details', `Up to ${x.most} of each`);
    out[f] = words;
  }
  const n = (name, ok, say) => { if (b[name] === undefined) return; if (b[name] === null || b[name] === '') { out[name] = null; return; } const v = ok(b[name]); if (v === null || v === undefined) fail(400, 'bad_detail', say); out[name] = v; };
  n('energy', (v) => (Number.isInteger(v) && v >= 1 && v <= 5 ? v : null), 'Energy goes from 1 to 5');
  n('bpm', (v) => (Number(v) >= 40 && Number(v) <= 240 ? round(Number(v)) : null), 'BPM goes from 40 to 240');
  n('key', (v) => { const k = readKey(v); return k && keyName(k); }, 'A key reads like Am, F# major or C dorian');
  n('meter', (v) => (/^([2-9]|1[0-5])\/(4|8|16)$/.test(v) ? v : null), 'A time signature reads like 4/4 or 6/8');
  return out;
}

/** So many changes a day are plenty, and each is written down. */
export async function roomToSay(env, id) {
  if (await changesSince(env, id, 'artist', now(env) - 24 * 3600_000) >= RULES.music.changesPerDay) fail(429, 'enough_changes', 'That’s a lot of changes for one day. Try again tomorrow');
}
/** What an artist says of a song beside its tags, sent along with a post or a change of it. Its tags have fields of their own there. */
export function detailsWith(b) {
  if (b === undefined || b === null) return null;
  if (typeof b !== 'object' || Array.isArray(b)) fail(400, 'bad_details');
  const { sound, writing, ...said } = cleanDetails(b);
  return Object.keys(said).length ? said : null;
}

/** Writes what [source] says in the lists that [said] has; the others stay. Gives the new profile. */
export async function say(env, id, source, said, { by = null, version = 'hand', sure = SURE[source], no = false } = {}) {
  const t = now(env), had = (await env.DB.prepare(`SELECT * FROM music_facts WHERE of_id = ? AND source = ?`).bind(id, source).all()).results, stmts = [];
  for (const [facet, v] of Object.entries(said)) {
    const mine = had.filter((r) => r.facet === facet && !isDerived(r));
    const rows = v === null ? [] : Array.isArray(v) ? v.map((w) => (typeof w === 'string' ? row(source, facet, w, no ? -1 : sure, version) : row(source, facet, w.term, w.sure ?? sure, version))) : [row(source, facet, 'is', sure, version, v)];
    if (same(plain(mine), plain(rows))) continue;
    const only = [...new Set([...mine.map((r) => r.version), version])];
    stmts.push(...change(env, id, source, facet, rows, { was: plain(mine), version, by, at: t, only }));
  }
  if (stmts.length) await runAll(env, stmts);
  return (await build(env, [id])).get(id) ?? null;
}

/** How often a source changed what it says of a song since [from]: tags that move all day chase attention, they don't describe a song. */
export const changesSince = async (env, id, source, from) => (await env.DB.prepare(`SELECT COUNT(DISTINCT at) n FROM music_history WHERE of_id = ? AND source = ? AND at > ? AND version = 'hand'`).bind(id, source, from).first()).n;

/** The profiles of [ids] as they are; ones that are missing or old are made on the way, up to [most]. */
export async function profiles(env, ids, { most = 40 } = {}) {
  const out = new Map(), redo = [];
  for (let i = 0; i < ids.length; i += 90) {
    const some = ids.slice(i, i + 90);
    const rows = (await env.DB.prepare(`SELECT of_id, data, version, stale FROM music_profiles WHERE of_id IN (${marks(some)})`).bind(...some).all()).results, by = new Map(rows.map((r) => [r.of_id, r]));
    for (const id of some) { const r = by.get(id); if (r) out.set(id, JSON.parse(r.data)); if (!r || r.stale || r.version !== PROFILE) redo.push(id); }
  }
  if (redo.length) for (const [id, p] of await build(env, redo.slice(0, most))) out.set(id, p);
  return out;
}

/**
 * A few that have none yet or an old one, newest first: how songs from before all this get theirs, without anybody
 * waiting. Everything is looked through until all have one, and then once a day; in between only what is new or marked.
 */
export async function catchUp(env, most = RULES.music.catchUp) {
  const t = now(env), key = `music-all-${PROFILE}`, all = await env.DB.prepare(`SELECT 1 FROM cache WHERE key = ? AND until > ?`).bind(key, t).first();
  const rows = (await env.DB.prepare(`SELECT id FROM (
      SELECT t.id, t.live_at at FROM tracks t LEFT JOIN music_profiles p ON p.of_id = t.id WHERE t.status = 'live' AND t.kind = 'song' AND t.live_at > ?3 AND (p.of_id IS NULL OR p.version != ?1)
      UNION SELECT b.id, b.live_at FROM beats b LEFT JOIN music_profiles p ON p.of_id = b.id WHERE b.status = 'live' AND b.live_at > ?3 AND (p.of_id IS NULL OR p.version != ?1)
      UNION SELECT p.of_id, COALESCE(t.live_at, b.live_at) FROM music_profiles p LEFT JOIN tracks t ON t.id = p.of_id AND t.status = 'live' LEFT JOIN beats b ON b.id = p.of_id AND b.status = 'live' WHERE p.stale = 1 AND COALESCE(t.id, b.id) IS NOT NULL
    ) ORDER BY at DESC LIMIT ?2`).bind(PROFILE, most, all ? t - 2 * DAY : 0).all()).results;
  if (rows.length) await build(env, rows.map((r) => r.id));
  if (!all && rows.length < most) await env.DB.prepare(`INSERT OR REPLACE INTO cache (key, value, until) VALUES (?, '1', ?)`).bind(key, t + DAY).run();
  return rows.length;
}

/** Who says what, for a page: [{facet, term, value, sources: [{source, sure, version}]}], most agreed on first. */
export async function saidOf(env, id) {
  const rows = (await env.DB.prepare(`SELECT source, facet, term, value, sure, version, at FROM music_facts WHERE of_id = ?`).bind(id).all()).results;
  const by = Map.groupBy(rows, (r) => `${r.facet}|${r.term}`);
  return [...by.values()].map((l) => ({ facet: l[0].facet, term: l[0].term === 'is' ? null : l[0].term, value: l[0].term === 'is' ? [...l].sort((a, b) => FIRST.indexOf(a.source) - FIRST.indexOf(b.source))[0].value : null,
    sources: l.sort((a, b) => FIRST.indexOf(a.source) - FIRST.indexOf(b.source)).map((r) => ({ source: r.source, sure: r.sure, version: r.version, ...(r.term === 'is' && { value: r.value }), at: r.at })) }));
}

/** Everything a word belongs to, with how much of it: "uk drill" is some drill and a little hip hop. */
export function spread(facet, words) {
  const out = new Map();
  for (const [w, sure] of Object.entries(words ?? {})) for (const [k, steps] of upward(facet, w)) out.set(k, Math.max(out.get(k) ?? 0, sure * 0.6 ** steps));
  return out;
}
export { LISTS };
