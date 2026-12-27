// When a song hits: measured from its sound, written down in three letters a
// hit, and what a cover makes of it (beat.js). The app does the same (Beat.kt).

const ABC = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
const STEP_MS = 10, LONGEST = 4095, MOST = 2000;

/** Three letters a hit: how long after the one before, in hundredths of a second, and how hard. */
export function writeHits(hits) {
  let last = 0, out = '', n = 0;
  for (const [ms, hard] of hits) {
    let gap = Math.round(ms / STEP_MS) - last;
    while (gap > LONGEST && n < MOST) { out += '__A'; gap -= LONGEST; last += LONGEST; n++; }
    if (n >= MOST) break;
    out += ABC[gap >> 6] + ABC[gap & 63] + ABC[Math.max(1, Math.min(63, Math.round(hard * 63)))]; last += gap; n++;
  }
  return out;
}
/** Back again: [[ms, hard]]. */
export function readHits(text) {
  const out = []; let at = 0;
  for (let i = 0; i + 2 < (text || '').length; i += 3) { at += ABC.indexOf(text[i]) * 64 + ABC.indexOf(text[i + 1]); const h = ABC.indexOf(text[i + 2]); if (h > 0) out.push([at * STEP_MS, h / 63]); }
  return out;
}

/** How loud it is every hundredth of a second, below [hz] if that is given. */
function level(left, right, frames, rate, hz) {
  const hop = Math.round(rate * STEP_MS / 1000), n = Math.floor(frames / hop), out = new Float32Array(n), k = hz ? 1 - Math.exp((-2 * Math.PI * hz) / rate) : 1;
  let a = 0, b = 0;
  for (let i = 0, f = 0; i < n; i++) { let sum = 0; for (let j = 0; j < hop; j++, f++) { a += k * ((left[f] + right[f]) / 2 - a); b += k * (a - b); sum += b * b; } out[i] = Math.sqrt(sum / hop); }
  // A deep note swings slower than a hundredth of a second, and would look like many small ones.
  return hz ? out.map((x, i) => (out[Math.max(0, i - 1)] + x + out[Math.min(n - 1, i + 1)]) / 3) : out;
}
/** Where it jumps up, against how loud the seconds around it are. */
function jumps(e) {
  const n = e.length, top = e.reduce((m, x) => Math.max(m, x), 0), out = [];
  if (top < 1e-4) return out;
  const near = new Float32Array(n), W = 200;  // the loudest within two seconds
  for (let i = 0; i < n; i += 20) { let m = 0; for (let j = Math.max(0, i - W); j < Math.min(n, i + W); j++) m = Math.max(m, e[j]); near.fill(m, i, i + 20); }
  const rise = (i) => { let low = i < 8 ? 0 : Infinity; for (let j = Math.max(0, i - 8); j < i; j++) low = Math.min(low, e[j]); return e[i] - low; };
  let lastAt = -100;
  for (let i = 0; i < n; i++) {
    if (near[i] < top * 0.08) continue;
    const r = rise(i);
    if (r < near[i] * 0.3) continue;
    let best = true;
    for (let j = Math.max(0, i - 8); j <= Math.min(n - 1, i + 8); j++) if (j !== i && (rise(j) > r || (rise(j) === r && j < i))) { best = false; break; }
    if (!best || i - lastAt < 12) continue;
    // It began where it was halfway up.
    let from = i; while (from > 0 && i - from < 7 && e[from - 1] > e[i] - r / 2) from--;
    out.push([from * STEP_MS, Math.min(1, r / near[i])]); lastAt = i;
  }
  return out;
}
/** When the song hits: its drums and bass, and where there are none, whatever starts. */
export function hitsOf(left, right, frames, rate = 48_000) {
  const low = jumps(level(left, right, frames, rate, 130)), seconds = frames / rate;
  return writeHits(low.length >= seconds * 0.3 ? low : jumps(level(left, right, frames, rate, 0)));
}

/** How far the picture is out of its place at [ms]: 0 at rest, 1 on the hardest hit. [side] changes with every hit. */
export function swayAt(hits, ms) {
  let lo = 0, hi = hits.length;
  while (lo < hi) { const m = (lo + hi) >> 1; if (hits[m][0] <= ms) lo = m + 1; else hi = m; }
  if (!lo) return { out: 0, side: 1 };
  // The one before still fades while the next comes, so nothing jumps.
  const fade = (i) => { const age = ms - hits[i][0]; return hits[i][1] * Math.min(1, age / 28 + 0.12) * Math.exp(-age / 170); };
  return { out: Math.max(fade(lo - 1), lo > 1 ? fade(lo - 2) : 0), side: lo % 2 ? 1 : -1 };
}
