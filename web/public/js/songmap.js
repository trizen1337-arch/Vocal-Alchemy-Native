// What a song does over time, by measuring it: once a second how loud it is, how much bass, voice range and top there
// is, how wide it is and how many hits come. Then where one of these steps up or down and stays there. No AI, and it
// runs where the song is (browser or phone). It says what changed and when. It doesn't know which instrument it was.

const N = 2048, C = Float32Array.from({ length: N / 2 }, (_, k) => Math.cos((2 * Math.PI * k) / N)), S = Float32Array.from({ length: N / 2 }, (_, k) => -Math.sin((2 * Math.PI * k) / N));
function fft(re, im) {
  for (let i = 1, j = 0; i < N; i++) { let b = N >> 1; for (; j & b; b >>= 1) j ^= b; j ^= b; if (i < j) { let t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; } }
  for (let l = 2; l <= N; l <<= 1) { const h = l / 2, q = N / l; for (let k = 0; k < h; k++) { const c = C[k * q], s = S[k * q]; for (let i = k; i < N; i += l) { const j = i + h, p = re[j] * c - im[j] * s, r = re[j] * s + im[j] * c; re[j] = re[i] - p; im[j] = im[i] - r; re[i] += p; im[i] += r; } } }
}
const dB = (x) => 10 * Math.log10(x + 1e-9), median = (a) => { const s = [...a].sort((x, y) => x - y), n = s.length; return n ? (s[(n - 1) >> 1] + s[n >> 1]) / 2 : 0; };

/** One row for each second of the song: {loud, bass, voice, high, wide, hits}. [L] and [R] at the rate [F], 24,000 is plenty. */
export function measure(L, R, F) {
  const hop = F / 20, w = Float32Array.from({ length: N }, (_, i) => 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / N)), bin = (f) => Math.round((f * N) / F);
  const B = { bass: [bin(40), bin(150)], voice: [bin(400), bin(3500)], high: [bin(5000), bin(11500)] }, sec = Math.floor((L.length - N) / F), out = [], flux = [];
  let last = new Float32Array(N / 2);
  for (let s = 0; s < sec; s++) {
    const e = { bass: 0, voice: 0, high: 0 }; let mid = 0, side = 0;
    for (let i = s * F; i < (s + 1) * F; i++) { const a = (L[i] + R[i]) / 2, b = (L[i] - R[i]) / 2; mid += a * a; side += b * b; }
    for (let t = 0; t < 20; t++) {
      const o = Math.round(s * F + t * hop), re = new Float32Array(N), im = new Float32Array(N), now = new Float32Array(N / 2); let fl = 0;
      for (let i = 0; i < N; i++) re[i] = ((L[o + i] + R[o + i]) / 2) * w[i];
      fft(re, im);
      for (let k = B.bass[0]; k < B.high[1]; k++) { const p = (re[k] * re[k] + im[k] * im[k]) / ((N * N) / 16); if (k < B.bass[1]) e.bass += p; else if (k >= B.voice[0] && k < B.voice[1]) e.voice += p; else if (k >= B.high[0]) e.high += p; now[k] = Math.log(1 + 3e4 * p); if (now[k] > last[k]) fl += now[k] - last[k]; }
      last = now; flux.push(fl);
    }
    out.push({ loud: dB((mid + side) / F), bass: dB(e.bass / 20), voice: dB(e.voice / 20), high: dB(e.high / 20), wide: dB(side / F) - dB(mid / F), hits: 0 });
  }
  const th = median(flux) * 1.35 + 1e-6;
  flux.forEach((v, i) => { if (v > th && v >= Math.max(flux[i - 1] || 0, flux[i - 2] || 0) && v > Math.max(flux[i + 1] || 0, flux[i + 2] || 0)) out[Math.floor(i / 20)].hits++; });
  const top = Math.max(...out.map((x) => x.loud));
  for (const x of out) { for (const k of ['loud', 'bass', 'voice', 'high']) x[k] = Math.max(x[k], top - 50); x.wide = Math.max(-40, Math.min(6, x.wide)); }
  return out;
}

/** How big a step has to be, in dB (hits: a second), to be worth a word. */
export const STEP = { loud: 3, bass: 5, voice: 5, high: 5, wide: 6, hits: 1.6 };
const LONG = 5;

/**
 * Where something steps up or down and stays for at least [LONG] seconds: [{at, what, by}], [by] in dB. A song that
 * moves a lot anyway needs a bigger step, so that its normal pulse isn't taken for a change.
 */
export function steps(rows, step = STEP) {
  const out = [], n = rows.length;
  for (const what of Object.keys(step)) {
    const x = rows.map((r) => r[what]), rough = median(x.slice(1).map((v, i) => Math.abs(v - x[i]))), least = Math.max(step[what], 2.2 * rough), d = new Float64Array(n);
    for (let t = 3; t <= n - 3; t++) d[t] = t < n ? median(x.slice(t, t + LONG)) - median(x.slice(Math.max(0, t - LONG), t)) : 0;
    for (let t = 3; t < n - 2; t++) {
      if (Math.abs(d[t]) < least) continue;
      let e = t; while (e + 1 < n - 2 && Math.sign(d[e + 1]) === Math.sign(d[t]) && Math.abs(d[e + 1]) >= least) e++;
      // Inside that stretch, the second that splits it best into a before and an after.
      const lo = Math.max(0, t - LONG), hi = Math.min(n, e + LONG), A = median(x.slice(lo, Math.max(lo + 3, t - 1))), Z = median(x.slice(Math.min(hi - 3, e + 1), hi));
      let at = t, m = Infinity; for (let i = Math.max(2, t - 2); i <= Math.min(n - 2, e + 2); i++) { let c = 0; for (let j = lo; j < hi; j++) c += Math.abs(x[j] - (j < i ? A : Z)); if (c < m) { m = c; at = i; } }
      out.push({ at, what, by: Math.round((Z - A) * 10) / 10 }); t = e;
    }
  }
  return out.sort((a, b) => a.at - b.at);
}

/** The steps that come together, as one moment: [{at, up: {what: dB}, down: {what: dB}}]. */
export function moments(rows, step) {
  const out = [];
  for (const s of steps(rows, step)) { const l = out.at(-1), m = l && s.at - l.at <= 2 ? l : (out.push({ at: s.at, up: {}, down: {} }), out.at(-1)); (s.by > 0 ? m.up : m.down)[s.what] = Math.abs(s.by); }
  return out;
}

const KEYS = ['loud', 'bass', 'voice', 'high', 'wide', 'hits'];
/** The map as it is sent with a song: {v, steps: [[second, which, dB]], rows: [[six numbers for every two seconds]]}. */
export function mapOf(L, R, F) {
  const rows = measure(L, R, F), r1 = (x) => Math.round(x * 10) / 10, two = [];
  for (let i = 0; i < rows.length; i += 2) two.push(KEYS.map((k) => r1((rows[i][k] + (rows[i + 1] ?? rows[i])[k]) / 2)));
  return { v: 1, steps: steps(rows).slice(0, 80).map((s) => [s.at, KEYS.indexOf(s.what), s.by]), rows: two };
}
