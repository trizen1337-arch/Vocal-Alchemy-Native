// What goes with what (DMIE, docs/listener-radio/ARCHITECTURE.md). Songs are
// held against each other by what they are, never by how well they do: plays,
// likes, ratings, boosts, membership and the charts are not in here. How often a
// song was heard is looked at for one thing, to keep seats for songs that
// hardly anybody has heard yet.
//
// It is arithmetic on profiles that are made once. No model is asked.

import { spread } from './profile.js';
import { FACETS, neighbours, familiesOf } from './taxonomy.js';
import { folded, readKey } from './measure.js';
import { RULES } from '../rules.js';

const M = RULES.music;

/** A profile ready to be held against others: {facet: Map(word → weight)}, neighbours in it with a little weight, and its numbers. */
export function vector(profile) {
  const lists = {};
  for (const f of Object.keys(FACETS)) {
    const own = spread(f, profile?.x?.[f]);
    if (!own.size) continue;
    const all = new Map(own);
    for (const [w, sure] of Object.entries(profile.x[f])) for (const n of neighbours(f, w)) if (!own.has(n)) all.set(n, Math.max(all.get(n) ?? 0, sure * 0.35));
    lists[f] = all;
  }
  return { lists, n: profile?.n ?? {} };
}

/** How little a word says: one that most songs have tells two of them apart badly. [count] of [all] songs have it. */
export const rarity = (count, all) => (all ? Math.log(1 + (all + 1) / ((count ?? 0) + 1)) / Math.log(2 + all) : 1);

function alike(a, b, rare) {
  let dot = 0, x = 0, y = 0;
  for (const [w, v] of a) { const r = v * rare(w); x += r * r; if (b.has(w)) dot += r * b.get(w) * rare(w); }
  for (const [w, v] of b) { const r = v * rare(w); y += r * r; }
  return x && y ? dot / Math.sqrt(x * y) : 0;
}
const bell = (d, wide) => Math.exp(-((d / wide) ** 2));
/** How well two keys go together: the same notes, a fifth apart, or not much. */
export function keysFit(a, b) {
  const p = readKey(a), q = readKey(b);
  if (!p || !q) return null;
  const home = (k) => (k.minor ? (k.root + 3) % 12 : k.root), d = ((home(p) - home(q)) * 7 % 12 + 12) % 12, steps = Math.min(d, 12 - d);
  const v = steps === 0 ? 1 : steps === 1 ? 0.7 : steps === 2 ? 0.4 : 0.15;
  return p.minor === null || q.minor === null ? 0.5 + (v - 0.5) * 0.4 : v;
}
/** [name, weight, how alike 0..1 or null]: what two sets of numbers say. */
const COUNTED = {
  bpm: [0.35, (a, b) => { const x = folded(a), y = folded(b), d = Math.min(Math.abs(x - y), Math.abs(x * 2 - y), Math.abs(x - y * 2)); return bell(d, 9); }],
  energy: [0.5, (a, b) => [1, 0.75, 0.35, 0.1, 0][Math.abs(a - b)]],
  key: [0.08, keysFit],
  pace: [0.12, (a, b) => bell(a - b, 1.6)],
  groove: [0.15, (a, b) => bell(a - b, 5)],
  low: [0.12, (a, b) => bell(a - b, 0.22)],
  high: [0.08, (a, b) => bell(a - b, 0.12)],
};

/**
 * How alike two songs are, 0..1, and in what. Only what is known of both is held against each other: a gap is no
 * difference. With little to go by the answer stays in the middle of nowhere rather than high.
 */
export function likeness(a, b, { rare = () => () => 1, leave = [] } = {}) {
  let sum = 0, weight = 0; const parts = {};
  const add = (name, w, v) => { parts[name] = v; sum += w * v; weight += w; };
  for (const [f, x] of Object.entries(FACETS)) if (!leave.includes(f) && a.lists[f] && b.lists[f]) add(f, x.weight, alike(a.lists[f], b.lists[f], rare(f)));
  for (const [name, [w, how]] of Object.entries(COUNTED)) {
    const p = a.n[name], q = b.n[name];
    if (!p || !q || leave.includes(name)) continue;
    const v = how(p[0], q[0]);
    if (v !== null) add(name, w * Math.min(p[1], q[1]), v);
  }
  return { score: weight ? (sum / weight) * (weight / (weight + 0.6)) : 0, known: weight, parts };
}

// The pool ------------------------------------------------------------------

/**
 * Songs to choose from, dressed for it. [rows]: {id, by, quiet, explicit, picked, p: profile}. [rare] comes from how
 * often each word is in them.
 */
export function dress(rows) {
  const count = {}, all = rows.map((r) => ({ ...r, v: vector(r.p) }));
  for (const s of all) for (const [f, l] of Object.entries(s.v.lists)) { const c = (count[f] ??= new Map()); for (const w of l.keys()) c.set(w, (c.get(w) ?? 0) + 1); }
  const kept = {};
  const rare = (f) => (kept[f] ??= ((c) => { const seen = new Map(); return (w) => { let v = seen.get(w); if (v === undefined) { v = rarity(c?.get(w), all.length); seen.set(w, v); } return v; }; })(count[f]));
  return { songs: all, rare, count };
}

const familyOf = (p) => new Set(Object.keys(p?.x?.sound ?? {}).flatMap(familiesOf));
const share = (a, b) => [...a].some((x) => b.has(x));

/**
 * [n] of [pool] in the order they are heard.
 *   target   the profile they should be like, or null for "anything"
 *   only     which songs may come at all
 *   wants    {more: Set, less: Set} of "facet:word" and "by:artist", as the listener said it
 *   not      ids that were just played; rest: ids heard in the last days
 *   known    songs they like or have played, by id: 'liked' or 'played'. Only a seat marked A asks for one
 *   avoid    vectors of songs that were just skipped: less like those, for now
 *   random   0..1
 * Each seat asks for something else (RULES.music.seats), so that neither the most alike nor the best known take all of them.
 */
export function choose(pool, { target = null, only = () => true, wants = null, not = new Set(), rest = new Set(), n = 12, seats = M.seats, random = Math.random, from = 0, before = [], avoid = [], known: had = new Map() } = {}) {
  const words = (s) => Object.entries(s.p?.x ?? {}).flatMap(([f, l]) => Object.keys(l).flatMap((w) => [`${f}:${w}`]));
  const v = target && vector(target), home = familyOf(target);
  const open = [];
  for (const s of pool.songs) {
    if (not.has(s.id) || !only(s)) continue;
    let lean = 0;
    if (wants) {
      if (wants.less.has(`by:${s.by}`)) continue;
      const w = words(s);
      if (w.some((x) => wants.less.has(x))) lean -= 0.5;
      if (w.some((x) => wants.more.has(x)) || wants.more.has(`by:${s.by}`)) lean += 0.2;
    }
    if (avoid.length) lean -= 0.35 * Math.max(...avoid.map((a) => likeness(a, s.v, { rare: pool.rare }).score));
    const l = target ? likeness(v, s.v, { rare: pool.rare }) : null;
    open.push({ s, l, lean, tired: rest.has(s.id) ? 0.45 : 0, like: l ? l.score : 0.5, across: target && home.size && s.p?.x?.sound && !share(familyOf(s.p), home) ? likeness(v, s.v, { rare: pool.rare, leave: ['sound', 'writing', 'language'] }) : null });
  }
  // The same dice for a song in one go, so that a seat doesn't hang on the order of the list.
  const dice = new Map(open.map((o) => [o.s.id, random()]));
  const out = [], used = new Map(), last = [...before];
  const fits = (o, apart, most) => (used.get(o.s.by) ?? 0) < most && !last.slice(-apart || last.length).includes(o.s.by);
  const best = (list, worth) => { let top = null, v = -Infinity; for (const o of list) { const x = worth(o); if (x > v) { v = x; top = o; } } return top; };
  const SEAT = {
    M: [() => true, (o) => o.like + dice.get(o.s.id) * (target ? 0.16 : 1)],
    F: [(o) => o.s.quiet, (o) => o.like * 0.8 + dice.get(o.s.id) * 0.45],
    B: [(o) => o.across && o.across.known >= 0.3 && o.across.score > 0.25, (o) => o.across.score + dice.get(o.s.id) * 0.2],
    W: [() => true, (o) => dice.get(o.s.id)],
    A: [(o) => had.has(o.s.id), (o) => o.like * 0.5 + dice.get(o.s.id) * 0.6],
  };
  // From one song to the next the energy may move, but not from a whisper to a shout.
  let level = null;
  const jump = (o) => (level === null || !o.s.p?.n?.energy ? 0 : M.jump * Math.max(0, Math.abs(o.s.p.n.energy[0] - level) - 1));
  while (out.length < n && open.length) {
    const seat = seats[(from + out.length) % seats.length];
    // With few artists the rules give way one by one, and never the other way round: silence helps nobody.
    let pick = null, as = seat;
    for (const [apart, most] of [[M.apart, M.perArtist], [2, M.perArtist + 1], [1, 99], [0, 99]]) {
      const free = apart ? open.filter((o) => fits(o, apart, most)) : open;
      const [ok, worth] = SEAT[seat], list = free.filter(ok), value = (o) => worth(o) + o.lean - o.tired - jump(o);
      pick = best(list, value);
      if (!pick && free.length) { as = 'M'; pick = best(free, (o) => SEAT.M[1](o) + o.lean - o.tired - jump(o)); }
      if (pick) break;
    }
    if (!pick) break;
    open.splice(open.indexOf(pick), 1);
    used.set(pick.s.by, (used.get(pick.s.by) ?? 0) + 1);
    last.push(pick.s.by);
    level = pick.s.p?.n?.energy?.[0] ?? level;
    out.push({ id: pick.s.id, by: pick.s.by, seat: as, had: had.get(pick.s.id) ?? null, like: pick.l, across: pick.across, song: pick.s });
  }
  return out;
}

// Why -----------------------------------------------------------------------

const cap = (s) => s[0].toUpperCase() + s.slice(1);
const NAMES = { 'r&b': 'R&B', 'uk drill': 'UK drill', 'ny drill': 'NY drill', 'uk garage': 'UK garage', 'k-pop': 'K-pop', 'j-pop': 'J-pop', idm: 'IDM', '808': '808s', edm: 'EDM', 'edm trap': 'EDM trap', 'contemporary r&b': 'contemporary R&B', 'alternative r&b': 'alternative R&B', '90s r&b': '90s R&B', 'christian hip hop': 'Christian hip hop', christian: 'Christian', latin: 'Latin' };
export const say = (w) => NAMES[w] ?? w;
const listed = (l) => (l.length > 1 ? `${l.slice(0, -1).join(', ')} and ${l.at(-1)}` : l[0]);
const ENERGY = ['', 'very calm', 'calm', 'steady', 'lively', 'full of energy'];

/** The words two songs share, the most telling first. */
export function shared(a, b, rare, facets = ['sound', 'mood', 'voice', 'instrument', 'rhythm', 'production', 'moment']) {
  const out = [];
  for (const f of facets) {
    const p = a.x?.[f], q = b.x?.[f];
    if (!p || !q) continue;
    const one = spread(f, p), two = spread(f, q);
    for (const [w, v] of one) if (two.has(w)) out.push([f, w, v * two.get(w) * rare(f)(w) * FACETS[f].weight]);
  }
  out.sort((x, y) => y[2] - x[2]);
  // "uk drill, drill and hip hop" says one thing three times.
  const said = [];
  for (const [f, w] of out) if (!said.some(([g, x]) => g === f && (up(f, x).includes(w) || up(f, w).includes(x)))) said.push([f, w]);
  return said;
}
const up = (f, w) => [...spread(f, { [w]: 1 }).keys()].slice(1);

/** Why this one, in a line anybody can check against the song. [to] is what it was chosen for: {profile, words: 'like “Song”'} . */
export function reason(pick, pool, to = null) {
  const p = pick.song.p;
  if (pick.seat === 'A') return { kind: 'again', text: pick.had === 'liked' ? 'You like this one' : 'You’ve played this before' };
  if (pick.seat === 'F') return { kind: 'fresh', text: 'Not many have heard this one yet' };
  if (pick.seat === 'W') return { kind: 'wild', text: 'Something else for a change' };
  if (pick.seat === 'B' && to?.profile) {
    const s = shared(to.profile, p, pool.rare, ['mood', 'voice', 'instrument', 'rhythm', 'production', 'moment']).slice(0, 2).map(([, w]) => say(w));
    const e = to.profile.n?.energy, f = p.n?.energy, sound = Object.keys(p.x?.sound ?? {})[0];
    const same = s.length ? listed(s) : e && f && e[0] === f[0] ? ENERGY[e[0]] : pick.across?.parts?.bpm > 0.8 ? 'about the same tempo' : null;
    return { kind: 'bridge', text: same ? `${sound ? `${cap(say(sound))}, but also ${same}` : `Another sound, also ${same}`}` : 'Another sound that goes with it' };
  }
  if (to?.profile) {
    const s = shared(to.profile, p, pool.rare).slice(0, 2).map(([, w]) => say(w));
    if (s.length) return { kind: 'match', text: `${cap(listed(s))}, ${to.words}` };
    if (pick.like?.parts?.bpm > 0.8 && p.n?.bpm) return { kind: 'match', text: `About the same tempo, ${to.words}` };
  }
  return { kind: 'any', text: null };
}

/** A line or two about the music of a song, from what is known of it. Nothing about how good it is. */
export function observe(p) {
  if (!p) return [];
  const out = [], n = p.n ?? {}, top = (f, k) => Object.entries(p.x?.[f] ?? {}).sort((a, b) => b[1] - a[1]).slice(0, k).map(([w]) => say(w));
  const sound = top('sound', 3), mood = top('mood', 2);
  if (sound.length > 1) { const fam = [...new Set(Object.keys(p.x.sound).flatMap(familiesOf))]; out.push(fam.length > 1 ? `${cap(listed(fam.slice(0, 3).map(say)))} meet in this one` : `${cap(listed(sound))}`); } else if (sound.length) out.push(cap(sound[0]));
  const feel = [...mood, ...(n.energy?.[1] >= 0.5 && !(n.energy[0] <= 2 ? /calm|chill|peaceful/ : /hype|energetic|aggressive/).test(mood.join()) ? [ENERGY[n.energy[0]]] : [])]; // "Calm, sad and very calm" says it twice
  if (feel.length) out.push(cap(listed(feel)));
  if (n.bpm) out.push(`${n.bpm[2] === 'measured' ? 'About ' : ''}${Math.round(n.bpm[0])} BPM${n.key ? ` in ${n.key[0]}` : ''}${n.meter && n.meter[0] !== '4/4' ? `, in ${n.meter[0]}` : ''}`);
  else if (n.key) out.push(`In ${n.key[0]}`);
  if (n.pace) out.push(n.pace[0] >= 4 ? `Busy: about ${n.pace[0]} hits a second` : n.pace[0] <= 1.5 ? 'It leaves a lot of room between the hits' : null);
  if (n.groove) out.push(n.groove[0] <= 1 ? 'Its drums sit right on the beat' : n.groove[0] >= 6 ? 'Its drums push against the beat' : null);
  if (n.spread && n.spread[0] >= 12) out.push('Its quiet and its loud parts are far apart');
  return out.filter(Boolean);
}

// What somebody likes to hear ----------------------------------------------------

/** What a listener's taste may be worked out from. What a song is about and which language it is in are theirs to say, never ours to conclude. */
export const TASTE_FROM = ['sound', 'mood', 'voice', 'instrument', 'production', 'rhythm'];
/**
 * A short list out of [heard]: [{p: profile, weight}]. It keeps words and a tempo, no songs, no times. An artist's
 * songs count once each and less with every further one, so that one artist on repeat isn't a taste.
 */
export function tasteOf(heard) {
  const sum = new Map(), n = { bpm: [0, 0, 0], energy: [0, 0, 0] }, by = new Map(); let all = 0;
  for (const { p, weight, by: who } of heard) {
    const k = by.get(who) ?? 0; by.set(who, k + 1);
    const w = weight / (1 + k * 0.5); all += w;
    for (const f of TASTE_FROM) for (const [word, sure] of Object.entries(p?.x?.[f] ?? {})) sum.set(`${f}:${word}`, (sum.get(`${f}:${word}`) ?? 0) + w * sure);
    for (const name of ['bpm', 'energy']) if (p?.n?.[name]) { const v = name === 'bpm' ? folded(p.n[name][0]) : p.n[name][0], s = w * p.n[name][1]; n[name][0] += s; n[name][1] += s * v; n[name][2] += s * v * v; }
  }
  if (all < 2) return null;
  const top = [...sum].filter(([, v]) => v > 0.3).sort((a, b) => b[1] - a[1]).slice(0, M.tasteMost), most = {};
  for (const [k, v] of top) { const f = k.slice(0, k.indexOf(':')); most[f] = Math.max(most[f] ?? 0, v); }
  const x = {};
  for (const [k, v] of top) { const i = k.indexOf(':'), f = k.slice(0, i); (x[f] ??= {})[k.slice(i + 1)] = Math.round((v / most[f]) * 100) / 100; }
  const nums = {};
  for (const [name, wide] of [['bpm', 16], ['energy', 1]]) { const [w, a, b] = n[name]; if (w < 2) continue; const mid = a / w, off = Math.sqrt(Math.max(0, b / w - mid * mid)); nums[name] = [Math.round(mid), Math.round(Math.min(0.8, bell(off, wide * 1.5)) * 100) / 100, 'taste']; }
  return { x, n: nums };
}
