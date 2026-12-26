// What was made out of the singing, held against what was written. Speech
// recognition mishears rap, more so with some accents than with others, and
// now and then it passes over a whole verse that anyone can hear. So this
// never says "nobody can understand you": it says which written words came
// through, and looks for the stretch that did worse than the rest of the same
// song by the same voice.

import { wordsIn } from './words.js';

const NOISE = /^[\s*[(♪]*(music|instrumental|applause|laughter|thank you\.?|thanks for watching!?)[\s*\])♪.]*$/i;
const close = (a, b) => a === b || (a[0] === b[0] && a.length > 3 && b.length > 3 && (a.startsWith(b.slice(0, -1)) || b.startsWith(a.slice(0, -1))));
const NUMBER = { one: '1', two: '2', three: '3', four: '4', five: '5', six: '6', seven: '7', eight: '8', nine: '9', ten: '10', mister: 'mr', missus: 'mrs', cause: 'because', gonna: 'going', yeah: 'yes' };
const same = (w) => NUMBER[w] || w;

/** [segments] are {start, end, text} from the recognizer. */
export function clean(segments) {
  return (segments || []).filter((s) => s.text && !NOISE.test(s.text)).map((s) => ({ start: +s.start, end: +s.end, words: wordsIn(s.text), text: s.text.trim() })).filter((s) => s.words.length);
}

export function compare(lyrics, segments, seconds) {
  const segs = clean(segments);
  const heard = segs.flatMap((s) => s.words.map((w, i) => ({ w: same(w), at: s.start + ((s.end - s.start) * i) / s.words.length })));
  const out = { words: heard.length, first: heard[0]?.at ?? null, last: heard.at(-1)?.at ?? null, segs };
  if (!lyrics?.lines.length || lyrics.short || heard.length < 8) return out;
  const wrote = lyrics.lines.flatMap((l) => l.words.map((w) => ({ w: same(w), l })));
  // The longest run of words both have, in order. Each pair of different words is looked at once.
  const n = wrote.length, m = heard.length, wide = m + 1, best = new Uint16Array((n + 1) * wide), hits = new Map();
  for (const x of wrote) if (!hits.has(x.w)) hits.set(x.w, Uint8Array.from(heard, (h) => (close(x.w, h.w) ? 1 : 0)));
  for (let i = n - 1; i >= 0; i--) {
    const row = hits.get(wrote[i].w), here = i * wide, next = here + wide;
    for (let j = m - 1; j >= 0; j--) best[here + j] = row[j] ? best[next + j + 1] + 1 : Math.max(best[next + j], best[here + j + 1]);
  }
  for (let i = 0, j = 0; i < n && j < m;) {
    if (hits.get(wrote[i].w)[j]) { wrote[i].at = heard[j].at; i++; j++; } else if (best[(i + 1) * wide + j] >= best[i * wide + j + 1]) i++; else j++;
  }
  const rows = lyrics.lines.map((l) => { const mine = wrote.filter((x) => x.l === l), got = mine.filter((x) => x.at !== undefined); return { n: l.n, all: mine.length, got: got.length, at: got.length ? got[0].at : null }; });
  // Lines nothing at all came through of, three or more in a row, were passed over by the recognizer rather than buried: no word is said about them.
  const skipped = new Set(); let run = [];
  for (const r of [...rows, { got: 1 }]) { if (r.got / (r.all || 1) < 0.2 && r.n) run.push(r); else { if (run.length >= 3) run.forEach((x) => skipped.add(x.n)); run = []; } }
  const kept = rows.filter((r) => !skipped.has(r.n));
  out.wrote = n;
  out.got = wrote.filter((x) => x.at !== undefined).length;
  out.of = kept.reduce((s, r) => s + r.all, 0);
  out.share = out.of ? kept.reduce((s, r) => s + r.got, 0) / out.of : 0;
  out.skipped = [...skipped];
  out.at = Object.fromEntries(rows.filter((r) => r.at !== null).map((r) => [r.n, r.at]));
  // The worst four lines in a row, if the rest of the song did clearly better.
  let worst = null;
  for (let i = 0; i + 4 <= kept.length; i++) { const four = kept.slice(i, i + 4); if (four[3].n - four[0].n !== 3) continue; const s = four.reduce((a, r) => a + r.got, 0) / four.reduce((a, r) => a + r.all, 0); if (!worst || s < worst.share) worst = { from: four[0].n, to: four[3].n, share: s }; }
  if (worst) {
    const rest = kept.filter((r) => r.n < worst.from || r.n > worst.to), s = rest.reduce((a, r) => a + r.got, 0) / Math.max(1, rest.reduce((a, r) => a + r.all, 0));
    if (rest.length >= 4 && s >= 0.75 && worst.share <= s - 0.35) out.dip = { ...worst, rest: s };
  }
  return out;
}
