// Weighing bars: what a model gives is only a pile. Here it is counted the way
// Barvis counts everybody's lines (words.js), and what doesn't fit the beat,
// doesn't rhyme or says nothing goes out before anyone sees it.

import { wordsIn, rhymes, loose, soundOf, syllables, SMALL } from './words.js';

const POSTER = /\b(grind(ing|in)?|hustl(e|ing|in)|haters?|against all odds|heart of gold|inner demons?|my demons|light in the dark(ness)?|sky'?s the limit|rise (up|to the top|above)|chas(e|ing) (my |the )?dreams?|never give up|on top of the world)\b/i;
// He never says these, whoever asks. Words an artist uses about themselves are theirs to write.
const NEVER = /\b(n[i1]gg(a|er)s?z?|f[a4]gg?(ot)?s?|kikes?|sp[i1]cs?|ch[i1]nks?|gooks?|trann(y|ies)|retard(ed|s)?|wetbacks?|cunts?)\b/i;

export const plainLine = (s) => String(s ?? '').replace(/\s+/g, ' ').replace(/^\s*(\d+[.):]|[-–•])\s*/, '').trim().replace(/^["“”]+|["“”]+$/g, '').trim();
export const count = (line) => wordsIn(line).reduce((n, w) => n + syllables(w), 0);

/** "attic" and "back": the stressed vowel and what closes the word, with a syllable left hanging. */
function hangs(a, b) {
  const x = soundOf(a.at(-1) || ''), y = soundOf(b.at(-1) || '');
  return !!x && !!y && a.at(-1) !== b.at(-1) && x.vowels[x.from] === y.vowels[y.from] && !!x.tail && x.tail[0] === y.tail[0];
}
/** How many vowels in a row a bar shares with the end of [to]; half a one for the loose rhyme rap lives on. */
export const depth = (words, to) => (to?.length ? rhymes(words, to) || (loose(words, to) ? 0.5 : hangs(words, to) ? 0.4 : 0) : 0);

/** Words in a bar that rhyme with another one in it, or with one in the line above that isn't its end. */
export function inside(words, above = []) {
  const mine = words.filter((w) => !SMALL.has(w)), pool = [...mine, ...above.slice(0, -1).filter((w) => !SMALL.has(w))];
  return mine.filter((w) => pool.some((o) => o !== w && rhymes([w], [o]) > 0)).length;
}

/** What a bar is worth where it would stand, or null when it can't stand there. */
export function weigh(text, { lines = [], line = '', want = 'next', room: [lo, hi], rhyme = null, aim = 2 }) {
  const t = plainLine(text), words = wordsIn(t);
  if (words.length < 2 || t.length > 160 || /[{}\n]/.test(t) || POSTER.test(t) || NEVER.test(t)) return null;
  if (want === 'finish' && !t.toLowerCase().startsWith(line.trim().toLowerCase())) return null;
  const n = count(t);
  if (n < lo - 2 || n > hi + 3) return null;
  const said = lines.map((l) => wordsIn(l)), key = words.join(' ');
  if (said.some((s) => s.join(' ') === key)) return null;
  // Rhyming a word with itself is no rhyme.
  if (rhyme && said.slice(-4).some((s) => s.at(-1) === words.at(-1))) return null;
  const mine = words.filter((w) => !SMALL.has(w)), above = said.at(-1) || [];
  const back = rhyme ? depth(words, wordsIn(rhyme)) : 0, in_ = inside(words, above);
  if (rhyme && !back) return null;
  // Nearly every word rhymes with every other: a row of sounds, no sentence.
  if (mine.length >= 4 && mine.filter((w) => mine.some((o) => o !== w && rhymes([w], [o]) > 0)).length / mine.length > 0.7) return null;
  if (words.length >= 5 && !words.some((w) => SMALL.has(w))) return null;
  const off = Math.max(0, lo - n, n - hi);
  return { text: t, syllables: n, rhyme: back, inside: in_, score: Math.min(back, 4) + (back >= aim ? 0.7 : 0) + Math.min(in_, 3) * 0.5 - off * 0.35 };
}

/** The pile, weighed: the best first, and none twice, nor two that end the same. */
export function sift(raw, song, most = 9) {
  const out = [], seen = new Set();
  for (const b of raw) {
    const w = weigh(typeof b === 'string' ? b : b?.bar, song);
    if (!w) continue;
    const words = wordsIn(w.text), key = words.join(' '), end = words.at(-1);
    if (seen.has(key)) continue;
    seen.add(key); out.push({ ...w, end });
  }
  out.sort((a, b) => b.score - a.score);
  const ends = new Map();
  return out.filter((b) => { const n = ends.get(b.end) || 0; ends.set(b.end, n + 1); return song.want === 'start' || n < 2; }).slice(0, most).map(({ end, ...b }) => b);
}

/** What the picker said, held against the pile. Without him the scale decides. */
export function chosen(answer, pile, most = 3) {
  const best = (Array.isArray(answer?.best) ? answer.best : []).map((b) => ({ at: Number(b?.n) - 1, why: plainLine(b?.why).replace(/[.]+$/, '') })).filter((b, i, all) => pile[b.at] && all.findIndex((o) => o.at === b.at) === i);
  const from = best.length ? best : pile.map((_, at) => ({ at, why: '' }));
  return from.slice(0, most).map(({ at, why }) => ({ text: pile[at].text, syllables: pile[at].syllables, rhyme: Math.floor(pile[at].rhyme), why: why && why.length <= 80 && !NEVER.test(why) ? why : '' }));
}

/** How deep a song is written, in numbers and nothing else: what he goes by when he aims for a style. */
export function depthOf(lyrics) {
  if (lyrics.short || !lyrics.english) return null;
  const rows = lyrics.lines.filter((l) => !l.first && l.rhyme > 0);
  if (rows.length < 4) return null;
  return { rhyme: rows.reduce((s, l) => s + l.rhyme, 0) / rows.length, inside: lyrics.inside, syllables: lyrics.syllables };
}
