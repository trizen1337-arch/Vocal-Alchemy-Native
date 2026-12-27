// What can be counted in a lyric. English only; anything else comes back as
// not known, and Barvis says so and leaves the words alone.

import { SOUNDS } from './sounds.js';

/** Finds a word by halving, straight in the text: making a table of 25,000 words would cost more than the whole reading. */
const seen = new Map();
function lookUp(word) {
  if (seen.has(word)) return seen.get(word);
  let lo = 0, hi = SOUNDS.length, found;
  while (lo < hi) {
    const mid = (lo + hi) >> 1, from = SOUNDS.lastIndexOf(' ', mid - 1) + 1, colon = SOUNDS.indexOf(':', from), w = SOUNDS.slice(from, colon);
    if (w === word) { const end = SOUNDS.indexOf(' ', colon); found = SOUNDS.slice(colon + 1, end < 0 ? undefined : end); break; }
    if (w < word) { const end = SOUNDS.indexOf(' ', colon); lo = end < 0 ? hi : end + 1; } else hi = from;
  }
  if (seen.size > 5000) seen.clear();
  seen.set(word, found);
  return found;
}
const sounds = () => ({ get: lookUp, has: (w) => lookUp(w) !== undefined });

export const plainWord = (w) => w.normalize('NFKD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[’‘`´]/g, "'").replace(/[^a-z0-9']/g, '').replace(/^'+|'+$/g, '');
/** Words as they are compared: "goin'" is "going", "’cause" is "cause". */
export const wordsIn = (s) => s.split(/[\s\-–—/]+/).map(plainWord).filter(Boolean).map((w) => (/[a-z]{2}in$/.test(w) && !sounds().has(w) ? `${w}g` : w)).map((w) => w.replace(/'/g, ''));

/** How a word sounds: its vowels front to back, what comes after the last, and how many vowels are left from the stressed one on. */
export function soundOf(word) {
  let w = word.replace(/'/g, ''), key = sounds().get(w);
  if (!key && /s$/.test(w)) { const k = sounds().get(w.slice(0, -1)); if (k) key = k.replace(/(\.[^-]*)?(?=-|$)/, (m) => `${m || '.'}s`); }
  if (!key && /ing$/.test(w)) { const k = sounds().get(w.slice(0, -3)) || sounds().get(`${w.slice(0, -3)}e`); if (k) key = `${k.split(/[.-]/)[0]}i.n-1`; }
  if (!key) return guess(w);
  const [, vowels, tail = '', back = '0'] = key.match(/^([^.-]*)(?:\.([^-]*))?(?:-(\d))?$/) || [];
  return vowels ? { vowels, tail, from: vowels.length - 1 - Number(back) } : null;
}
/** By spelling, for what no dictionary has. */
function guess(w) {
  const m = [...w.matchAll(/[aeiouy]+/g)];
  if (!m.length || /\d/.test(w)) return null;
  const map = { a: 'A', e: 'e', i: 'i', o: 'o', u: 'a', y: 'y', ee: 'y', ea: 'y', ie: 'y', oo: 'U', ou: 'w', ow: 'w', ai: 'E', ay: 'E', oa: 'O', ey: 'y' };
  let parts = m.map((x) => ({ v: map[x[0]] || map[x[0][0]], at: x.index, n: x[0].length }));
  if (parts.length > 1 && /[^aeiouy]e$/.test(w)) { parts.pop(); const p = parts[parts.length - 1]; p.v = { A: 'E', i: 'I', o: 'O', a: 'U', e: 'y' }[p.v] || p.v; }
  const end = parts[parts.length - 1];
  const tail = w.slice(end.at + end.n).replace(/e$/, '').replace(/[td]+/g, 't').replace(/[kgcq]+/g, 'k').replace(/[pb]+/g, 'p').replace(/[sz]+/g, 's').replace(/[mn]+/g, 'n').replace(/[fv]+/g, 'f');
  return { vowels: parts.map((p) => p.v).join(''), tail, from: parts.length - 1, guessed: true };
}
export const syllables = (word) => soundOf(word)?.vowels.length ?? 1;

const near = (a, b) => a === b || (a.replace(/s$/, '') === b.replace(/s$/, '')) || (a.length > 0 && b.length > 0 && a[0] === b[0]);
/** How many vowels two line ends share, from the back; 0 where they don't rhyme. The same word twice isn't a rhyme. */
export function rhymes(a, b) {
  const x = ending(a), y = ending(b);
  if (!x || !y || x.last === y.last) return 0;
  if (x.vowels.at(-1) !== y.vowels.at(-1)) return 0;
  // "buried" and "heavy": two vowels that go along carry a rhyme in rap, whatever comes after them.
  if (!near(x.tail, y.tail) && !(x.vowels.length > 1 && x.vowels.at(-2) === y.vowels.at(-2) && (!x.tail || !y.tail))) return 0;
  // Two unstressed ends ("running" and "talking") rhyme only where the vowel before goes along.
  let n = 1;
  while (n < 6 && n < x.vowels.length && n < y.vowels.length && x.vowels.at(-1 - n) === y.vowels.at(-1 - n)) n++;
  return Math.max(x.weak, y.weak) >= n ? 0 : n;
}
/**
 * The loose rhyme rap lives on: "path" and "match", "provided" and "hiding". The stressed vowel is the same, as many
 * syllables follow, and what closes them is of a kind. Only for saying that a line does rhyme, never for praising it.
 */
export function loose(a, b) {
  const p = a.at(-1), q = b.at(-1), x = p && soundOf(p), y = q && soundOf(q);
  if (!x || !y || p === q || x.vowels[x.from] !== y.vowels[y.from]) return false;
  const after = x.vowels.length - 1 - x.from;
  if (after !== y.vowels.length - 1 - y.from) return false;
  if (after) return true;
  const kind = (t) => (!t || /^t?s$/.test(t) ? 'open' : /^[nl]/.test(t) ? t[0] : 'closed'), k = kind(x.tail), l = kind(y.tail);
  return k === l || (k !== 'n' && k !== 'l' && l !== 'n' && l !== 'l' && !(k === 'open' && !x.tail && l === 'closed') && !(l === 'open' && !y.tail && k === 'closed'));
}
/** The last few words of a line as one run of vowels. */
function ending(words) {
  const w = words.slice(-4), last = w.at(-1), s = last && soundOf(last);
  if (!s) return null;
  return { last, vowels: w.map((x) => soundOf(x)?.vowels ?? '?').join(''), tail: s.tail, weak: Math.min(s.vowels.length - 1 - s.from, 1) };
}

const ENGLISH = new Set('the and you my it that with for of is on this they what your i we was'.split(' '));
const LABEL = /^\s*[[(]?\s*(intro|verse|hook|chorus|refrain|bridge|outro|pre-?chorus|pre-?hook|post-?chorus|break|drop|interlude)\b[^\])]{0,24}[\])]?\s*:?\s*$/i;
export const SMALL = new Set("a an the and or but if so of to in on at by for from with as is it its im i me my we us our you your u ur he she they them his her their this that these those be been am are was were do does did dont not no yeah oh ooh ayy uh huh la na hey got get just like all up out off down what when who how why".split(' '));

/** Lines, parts, what comes back, and how it rhymes. */
export function readLyrics(text) {
  const lines = [], all = String(text || '').split(/\r?\n/); let part = null, block = 0, gap = true;
  for (const [i, raw] of all.entries()) {
    const m = raw.match(LABEL);
    // "South" on a line of its own, with a verse under it, is who sings it.
    if (!m && raw.trim() && !all[i - 1]?.trim() && i + 2 < all.length && !all[i + 1].trim() && all[i + 2].trim() && raw.trim().split(/\s+/).length <= 2 && !/[,.!?]$/.test(raw.trim())) { part = null; gap = true; continue; }
    if (m) { part = m[1].toLowerCase().replace('-', ''); block++; gap = true; continue; }
    if (!raw.trim()) { gap = true; continue; }
    if (gap && lines.length && !(lines.at(-1).block === block && !part) && lines.at(-1).block === block) part = null;
    if (gap) block++;
    gap = false;
    const words = wordsIn(raw.replace(/\([^)]*\)/g, ' ')).length ? wordsIn(raw.replace(/\([^)]*\)/g, ' ')) : wordsIn(raw);
    if (words.length) lines.push({ n: lines.length + 1, text: raw.trim(), words, part, block });
  }
  const count = lines.reduce((s, l) => s + l.words.length, 0);
  const out = { lines, count, known: 0, english: true };
  if (count < 12) return { ...out, short: true };
  const table = sounds();
  out.known = lines.reduce((s, l) => s + l.words.filter((w) => table.has(w)).length, 0) / count;
  // Spanish and French have plenty of words that stand in an English dictionary, but not these.
  out.english = out.known >= 0.6 && lines.reduce((s, l) => s + l.words.filter((w) => ENGLISH.has(w)).length, 0) / count >= 0.04;

  // What comes back: a line that was there before, give or take a word.
  // Short lines have to be the same: "I am the breath" isn't "I am the river".
  const same = (a, b) => { if (Math.min(a.length, b.length) <= 5) return a.join(' ') === b.join(' '); const x = new Set(a), y = new Set(b); let k = 0; for (const w of x) if (y.has(w)) k++; return k / Math.max(x.size, y.size) >= 0.75; };
  lines.forEach((l, i) => { const at = lines.findIndex((o, j) => j < i && same(o.words, l.words)); l.first = at < 0 ? null : lines[at].first ?? lines[at].n; });
  const again = lines.filter((l) => l.first);
  out.repeated = again.reduce((s, l) => s + l.words.length, 0) / count;
  const tally = new Map(); for (const l of again) tally.set(l.first, (tally.get(l.first) || 1) + 1);
  const top = [...tally].sort((a, b) => b[1] - a[1] || a[0] - b[0])[0];
  const named = lines.find((l) => /^(hook|chorus|refrain)$/.test(l.part || ''));
  // A line that only answers itself ("two step, two step") is a chant; a hook comes back in another block.
  const back = again.filter((l) => l.block !== lines[l.first - 1].block);
  out.hook = named ? { line: named.n, times: tally.get(named.n) || 1, named: true } : back.length ? { line: Math.min(...back.map((l) => l.first)), times: tally.get(back[0].first), named: false } : null;
  out.mostRepeated = top ? { line: top[0], times: top[1] } : null;
  out.distinct = new Set(lines.flatMap((l) => l.words)).size / count;

  // Rhymes at the ends, over the lines that aren't repeats.
  const fresh = lines.filter((l) => !l.first);
  fresh.forEach((l, i) => {
    let best = 0, on = null;
    for (const o of [fresh[i - 1], fresh[i - 2], fresh[i - 3], fresh[i + 1], fresh[i + 2], fresh[i + 3]]) if (o && Math.abs(o.block - l.block) < 1) { const r = rhymes(l.words, o.words); if (r > best) { best = r; on = o.n; } if (loose(l.words, o.words)) l.loose = true; }
    l.rhyme = best; l.rhymesWith = on;
  });
  // Inside the lines: words that rhyme with another one in the same line or the one before.
  let inside = 0, big = 0;
  fresh.forEach((l, i) => {
    const pool = [...(fresh[i - 1]?.block === l.block ? fresh[i - 1].words : []), ...l.words].filter((w) => !SMALL.has(w));
    const mine = l.words.filter((w) => !SMALL.has(w));
    big += mine.length;
    l.inside = mine.filter((w) => pool.some((o) => o !== w && rhymes([w], [o]) > 0)).length;
    inside += l.inside;
  });
  out.fresh = fresh.length;
  out.endRhymes = fresh.length ? fresh.filter((l) => l.rhyme || l.loose).length / fresh.length : 0;
  out.longRhymes = fresh.length ? fresh.filter((l) => l.rhyme >= 2).length / fresh.length : 0;
  out.inside = big ? inside / big : 0;
  let runs = []; for (const l of fresh) { const r = runs.at(-1); if (l.rhyme && r?.length && r.at(-1).block === l.block && r.at(-1).n === l.n - 1) r.push(l); else runs.push(l.rhyme ? [l] : []); }
  const run = runs.sort((a, b) => b.length - a.length)[0];
  out.bestRun = run?.length >= 4 ? { from: run[0].n, to: run.at(-1).n } : null;
  const syl = fresh.map((l) => l.words.reduce((s, w) => s + syllables(w), 0));
  fresh.forEach((l, i) => { l.syllables = syl[i]; });
  const mean = syl.reduce((a, b) => a + b, 0) / Math.max(1, syl.length);
  out.syllables = mean;
  out.uneven = mean ? Math.sqrt(syl.reduce((s, x) => s + (x - mean) ** 2, 0) / syl.length) / mean : 0;
  return out;
}
