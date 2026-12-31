// The parts of one song and how each is delivered. A sung hook, a rapped verse
// and one that is both can stand in the same song, so what is judged first is
// settled part by part (lead.js says it for the song as a whole).
//
// Only plain code, on the words as they were heard and when, and on the map.
// How fast the words come and how much of them comes back is what tells rapping
// from singing here. The mix alone can't: what a voice does is lost under a beat.

import { clean } from './heard.js';
import { hooksOf } from './map.js';

const wordsOf = (text) => (text || '').toLowerCase().match(/[\p{L}\p{N}']+/gu) ?? [];
/** Seconds without a word that end a part, the least a part may last, and how many a song gets. */
const PAUSE = 5, LEAST = 10, MOST = 8;
/** Syllables a second: the words a second of lead.js, which were set on whole songs, at 1.3 syllables a word. Between them it could be either. */
const FAST = 4.9, SLOW = 4.2;
/** Long words take longer to say, so a part full of them isn't slower. Groups of vowels, a silent e at the end aside (not the one in "needle"); a script without these letters counts 1.3. */
const beatsOf = (w) => (/[a-z]/.test(w) ? Math.max(1, (w.replace(/([^aeiou]l)e$|e$/, (m, l) => (l ? m : '')).match(/[aeiouy\u00e0-\u00ff]+/g) ?? []).length) : 1.3);

/** What is known of [from, to): syllables a second while there are words, how many of them stood in the part before, how many there are. */
function measure(rows, from, to) {
  const mine = rows.filter((r) => (r.start + r.end) / 2 >= from && (r.start + r.end) / 2 < to), l = mine.flatMap((r) => wordsOf(r.text)), long = mine.reduce((n, r) => n + r.end - r.start, 0);
  const seen = new Set(); let back = 0;
  for (let i = 0; i + 1 < l.length; i++) { const k = `${l[i]} ${l[i + 1]}`; if (seen.has(k)) back++; seen.add(k); }
  return { rate: long ? l.reduce((n, w) => n + beatsOf(w), 0) / long : 0, back: l.length > 1 ? back / (l.length - 1) : 0, words: l.length, long };
}
/** 'rapped', 'sung', 'both', or null where there is too little to go by. [sure] is false close to a border. */
function howOf({ rate, back, words, long }) {
  // A few words held for a long time are sung; a few words quickly said are nothing to go by.
  if (words < 8 && words >= 3 && long >= 5 && rate <= 2) return { how: 'sung', sure: false };
  if (words < 8 || long < 4) return { how: null, sure: false };
  // Slow words alone can also be slow rap, or a verse he only caught half of, so it takes both to be sure.
  // Words that keep coming back are sung more often than not, at any speed short of rap's.
  if (rate >= FAST && back < 0.35) return { how: 'rapped', sure: rate >= FAST + 0.4 };
  if (rate <= SLOW && (back >= 0.12 || rate <= SLOW - 0.5)) return { how: 'sung', sure: back >= 0.12 && rate <= SLOW - 0.6 };
  return { how: 'both', sure: false };
}

/**
 * [{from, to, how, sure, hook, rate}], in order. [segments] are {start, end, text}. [] when nothing was heard: then a
 * song is judged as a whole.
 */
export function sectionsOf(segments) {
  const rows = clean(segments).filter((s) => s.end > s.start && wordsOf(s.text).length).sort((a, b) => a.start - b.start);
  if (rows.length < 4) return [];
  const hooks = hooksOf(rows), end = rows.at(-1).end, marks = new Set();
  for (let i = 1; i < rows.length; i++) if (rows[i].start - rows[i - 1].end >= PAUSE) marks.add(rows[i].start);
  for (const [a, b] of hooks) for (const at of [a, b]) { const r = rows.find((x) => x.start >= at - 1); if (r) marks.add(r.start); }
  // Where the pace changes and stays changed: the line that parts the words before from those after best.
  const split = (from, to) => {
    const inside = rows.filter((r) => r.start >= from && r.end <= to + 0.01); let best = null;
    for (const r of inside) {
      if (r.start - from < LEAST || to - r.start < LEAST) continue;
      const a = measure(rows, from, r.start), b = measure(rows, r.start, to), d = Math.abs(a.rate - b.rate) * Math.sqrt(Math.min(a.long, b.long));
      if (d >= 2.5 && (!best || d > best.d)) best = { at: r.start, d };
    }
    if (!best) return;
    marks.add(best.at); split(from, best.at); split(best.at, to);
  };
  const cut = () => [rows[0].start, ...[...marks].filter((m) => m > rows[0].start).sort((a, b) => a - b), end];
  const first = cut(); for (let i = 0; i + 1 < first.length; i++) split(first[i], first[i + 1]);
  let parts = []; const at = cut();
  for (let i = 0; i + 1 < at.length; i++) parts.push({ from: at[i], to: at[i + 1] });
  const know = (p) => { const m = measure(rows, p.from, p.to), hook = hooks.some(([a, b]) => Math.min(b, p.to) - Math.max(a, p.from) >= (p.to - p.from) * 0.5); return { ...p, ...howOf(m), hook, rate: Math.round(m.rate * 10) / 10, long: m.long }; };
  parts = parts.map(know);
  // Neighbours that are delivered alike are one part, and what is too short goes to the neighbour it is most like.
  for (;;) {
    let i = parts.findIndex((p, k) => k && p.how === parts[k - 1].how && p.hook === parts[k - 1].hook);
    if (i < 0) {
      const least = parts.length > 1 ? parts.reduce((m, p, k) => (p.to - p.from < parts[m].to - parts[m].from ? k : m), 0) : -1;
      if (least < 0 || (parts[least].to - parts[least].from >= LEAST && parts.length <= MOST)) break;
      const l = parts[least - 1], r = parts[least + 1]; i = !l ? 1 : !r ? least : Math.abs(l.rate - parts[least].rate) <= Math.abs(r.rate - parts[least].rate) ? least : least + 1;
    }
    parts.splice(i - 1, 2, know({ from: parts[i - 1].from, to: parts[i].to }));
  }
  // A short stretch that is 'both' between a sung part and a rapped one is a border set a line or two off.
  for (let i = parts.length - 2; i > 0; i--) {
    const [l, p, r] = parts.slice(i - 1, i + 2);
    if (p.how !== 'both' || p.to - p.from >= LEAST * 1.5 || ![['sung', 'rapped'], ['rapped', 'sung']].some(([a, b]) => l.how === a && r.how === b)) continue;
    const at = [...rows.map((x) => x.start).filter((x) => x > p.from && x < p.to), p.from, p.to].map((x) => ({ x, d: Math.abs(measure(rows, l.from, x).rate - measure(rows, x, r.to).rate) })).reduce((m, x) => (x.d > m.d ? x : m)).x;
    parts.splice(i - 1, 3, know({ from: l.from, to: at }), know({ from: at, to: r.to })); i--;
  }
  return parts.map(({ long, ...p }) => p);
}

/**
 * What one part is judged by first. The song's own [lead] (lead.js: its tags, then the ear) is where it starts, and what
 * is heard in the part moves it: all the way where that is clear, to both where it isn't.
 */
export function leadIn(part, lead) {
  const own = part.how === 'sung' ? 'sound' : part.how === 'rapped' ? 'words' : null;
  if (!own) return part.how === 'both' && lead === 'words' ? 'both' : lead;
  return own === lead || part.sure ? own : 'both';
}

/**
 * The parts with what each is judged by, and what that makes of the song: by the seconds that go to each. One sung hook
 * in a rapper's song changes what is said of the hook, not of the song. [worked]: the artist says that the words are
 * worked on, so that however it is sung it isn't judged by the sound alone.
 */
export function leadsOf(segments, lead, worked = false) {
  const found = sectionsOf(segments);
  // Delivered one way from start to end: lead.js has weighed that already, against the tags.
  if (new Set(found.map((p) => p.how)).size < 2) return { parts: found.map((p) => ({ ...p, lead })), lead };
  const parts = found.map((p) => ({ ...p, lead: leadIn(p, lead) })), long = (l) => parts.filter((p) => p.lead === l).reduce((n, p) => n + p.to - p.from, 0);
  const sound = (long('sound') + long('both') / 2) / (long('sound') + long('both') + long('words'));
  return { parts, lead: sound >= 0.6 ? (worked ? 'both' : 'sound') : sound <= 0.4 ? 'words' : 'both' };
}
/** What happens in the words where the sound changes at [at]: they come in, they stop, or null. */
export function wordsAt(segments, at) {
  const rows = clean(segments).sort((a, b) => a.start - b.start), near = (t) => Math.abs(t - at) <= 1.5;
  for (let i = 0; i < rows.length; i++) {
    if (near(rows[i].start) && (!i || rows[i].start - rows[i - 1].end >= 4)) return i ? 'back' : 'in';
    if (near(rows[i].end) && (i === rows.length - 1 || rows[i + 1].start - rows[i].end >= 4)) return 'stop';
  }
  return null;
}
/** The part [at] falls in, or null. */
export const partAt = (parts, at) => (at === null || at === undefined ? null : (parts || []).findLast((p) => at >= p.from - 1) || null);
