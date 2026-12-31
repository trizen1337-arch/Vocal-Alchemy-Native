// What can be worked out from the numbers a phone or a browser sent with a
// song (facts, hits), with arithmetic only. Every answer says how sure it is,
// and where there is too little to go by there is no answer.

const ABC = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
export const MEASURED = 'm1';

/** [[ms, how hard]] from three letters a hit (web/public/js/hits.js, Beat.kt). */
export function readHits(text) {
  const out = []; let at = 0;
  for (let i = 0; i + 2 < (text || '').length; i += 3) { at += ABC.indexOf(text[i]) * 64 + ABC.indexOf(text[i + 1]); const h = ABC.indexOf(text[i + 2]); if (h > 0) out.push([at * 10, h / 63]); }
  return out;
}

const FROM = 70, TO = 172, STEP = 0.1, MOST = 360, LEAST = 24;
/**
 * The pulse of [hits], or null. A pulse is one that the hits fall on again and again: on the beat, the half and the
 * quarter of it. Twice or half as fast fits as well, always, so whoever goes by this has to take 70 and 140 for one.
 */
export function pulse(hits) {
  const some = hits.slice(0, MOST);
  if (some.length < LEAST) return null;
  const all = some.reduce((n, h) => n + h[1], 0);
  const on = (hz) => { let x = 0, y = 0; const w = 2 * Math.PI * hz / 1000; for (const [ms, h] of some) { x += h * Math.cos(w * ms); y += h * Math.sin(w * ms); } return (x * x + y * y) / (all * all); };
  const n = Math.round((TO - FROM) / STEP), once = new Map();
  // Its double and its fourfold are asked about again for other tempos: once is enough.
  const at = (tenths) => { let v = once.get(tenths); if (v === undefined) { v = on(tenths / 600); once.set(tenths, v); } return v; };
  let best = null, top = 0;
  for (let i = 0; i <= n; i++) { const t = FROM * 10 + i, s = 0.4 * at(t) + 0.3 * at(2 * t) + 0.3 * at(4 * t); if (s > top) { top = s; best = t / 10; } }
  return top < 0.22 ? null : { bpm: best, sure: Math.round(Math.min(0.6, 0.15 + top * 0.7) * 100) / 100 };
}

const clamp = (x, a, b) => Math.min(b, Math.max(a, x));
const near = (x, by = 100) => Math.round(x * by) / by;
/**
 * {name: [value, sure]} of a song. [facts] as barvis.js keeps them, [hits] as text.
 *   lufs, spread   how loud, and how far apart loud and quiet are
 *   low, high      the share of the sound below 120 Hz and above 5 kHz
 *   width          how much of it is only at the sides, 0..1
 *   pace           hits a second
 *   bpm            the pulse
 *   energy         1..5, an estimate from the three that go with it, never surer than a guess
 */
export function measured(facts, hits) {
  const out = {}, h = readHits(hits), secs = facts?.seconds || (h.length ? h.at(-1)[0] / 1000 : 0);
  if (facts) {
    const part = (...i) => i.reduce((n, k) => n + 10 ** (facts.bands[k] / 10), 0);
    out.lufs = [near(facts.lufs, 10), 0.95]; out.spread = [near(facts.spread, 10), 0.9];
    out.low = [near(clamp(part(0, 1), 0, 1)), 0.85]; out.high = [near(clamp(part(5, 6), 0, 1)), 0.85];
    out.width = [near(clamp(10 ** (facts.sideDb / 10), 0, 1)), 0.8];
  }
  if (h.length >= LEAST && secs > 10) {
    out.pace = [near(h.length / secs, 10), 0.7];
    const p = pulse(h);
    if (p) out.bpm = [p.bpm, p.sure];
  }
  if (facts) {
    const loud = clamp((facts.lufs + 13) / 5, -1, 1), busy = out.pace ? clamp((out.pace[0] - 2.4) / 1.8, -1, 1) : 0, flat = clamp((8 - facts.spread) / 8, -1, 1);
    out.energy = [Math.round(clamp(3 + loud * 0.9 + busy * 0.9 + flat * 0.4, 1, 5)), out.pace ? 0.4 : 0.3];
  }
  return out;
}

const NOTE = { c: 0, d: 2, e: 4, f: 5, g: 7, a: 9, b: 11, h: 11 };
export const NOTES = ['C', 'C#', 'D', 'Eb', 'E', 'F', 'F#', 'G', 'Ab', 'A', 'Bb', 'B'];
export const SCALES = { minor: 'm', major: '', dorian: 'dorian', phrygian: 'phrygian', lydian: 'lydian', mixolydian: 'mixolydian', 'harmonic minor': 'harmonic', 'melodic minor': 'melodic', pentatonic: 'pentatonic', blues: 'blues' };
const DARK = new Set(['minor', 'dorian', 'phrygian', 'harmonic minor', 'melodic minor', 'blues']);
/** "Am", "F#", "Bb major", "c# harmonic minor" as {root, scale, minor}; null for anything else. "F#" alone names no scale, so none is made up. */
export function readKey(text) {
  const m = /^\s*([a-h])\s*(#|♯|b|♭|sharp|flat)?\s*(.*)$/i.exec(String(text ?? ''));
  if (!m) return null;
  const rest = m[3].trim().toLowerCase(), root = (NOTE[m[1].toLowerCase()] + (/^(#|♯|sharp)$/i.test(m[2] || '') ? 1 : m[2] ? 11 : 0)) % 12;
  const scale = !rest ? null : /^(m|min|minor|natural minor|aeolian)$/.test(rest) ? 'minor' : /^(maj|major|ionian)$/.test(rest) ? 'major' : /^harm/.test(rest) ? 'harmonic minor' : Object.keys(SCALES).find((s) => rest === s) ?? undefined;
  return scale === undefined ? null : { root, scale, minor: scale === null ? null : DARK.has(scale) };
}
export const keyName = (k) => `${NOTES[k.root]}${k.scale ? ` ${k.scale}` : ''}`;
/** A tempo as most would count it. */
export const folded = (bpm) => { let b = bpm; while (b < 70) b *= 2; while (b >= 140) b /= 2; return b; };
