// What Barvis says about what a song does over time. The device that has the
// song sends a few numbers for every second of it (SongFacts.kt, the same code
// on the phone and the website). Where something steps up or down is worked
// out here, and the sentences are written around that, so none can say more
// than was measured. It doesn't know which instrument it was.

import { RULES } from '../rules.js';

const time = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const KEYS = ['loud', 'bass', 'voice', 'high', 'wide'];
const list = (xs) => (xs.length < 2 ? xs.join('') : `${xs.slice(0, -1).join(', ')} and ${xs.at(-1)}`);

/** What may be wrong with a map, in a word, or null. What a device sends is only believed as far as it goes with itself. */
export function wrongWith(m, { seconds, durationMs = 0, curve = null, bands = null }) {
  if (m?.v !== 1 || !Array.isArray(m.rows) || m.rows.length < 5 || m.rows.length > RULES.maxTrackMs / 1000 + 1
    || !m.rows.every((r) => Array.isArray(r) && r.length === KEYS.length && r.every((v) => Number.isInteger(v) && v >= -300 && v <= 200))) return 'shape';
  if (Math.abs(m.rows.length - seconds) > 2 || (durationMs && Math.abs(m.rows.length - durationMs / 1000) > 2.5)) return 'length';
  // The loudness was measured beside it, three seconds at a time. A map that goes its own way is some other song's, or half of one.
  if (Array.isArray(curve) && curve.length >= 10 && Math.abs(curve.length + 2 - m.rows.length) <= 3 && curve.every(Number.isFinite)) {
    const top = Math.max(...curve), off = [];
    for (let s = 0; s < Math.min(curve.length, m.rows.length - 2); s++) if (curve[s] > top - 25) off.push(10 * Math.log10((10 ** (m.rows[s][0] / 20) + 10 ** (m.rows[s + 1][0] / 20) + 10 ** (m.rows[s + 2][0] / 20)) / 3) - curve[s]);
    const mid = median(off);
    // The two weigh the bass differently: on real songs they part by more than 6 dB in a second or two at most.
    if (off.filter((x) => Math.abs(x - mid) > 6).length > off.length * 0.05) return 'implausible';
    // Stuck: the same row again and again while the song goes on changing.
    for (let s = 1, from = 0; s <= m.rows.length; s++) if (s === m.rows.length || m.rows[s].some((v, k) => v !== m.rows[from][k])) { const part = curve.slice(from, s - 2); if (s - from >= 10 && Math.max(...part) - Math.min(...part) >= 2) return 'implausible'; from = s; }
  }
  // And so was how the low end stands against the top, over the whole song.
  if (Array.isArray(bands) && bands.length === 7 && bands.every(Number.isFinite)) {
    const pool = (k) => 10 * Math.log10(m.rows.reduce((n, r) => n + 10 ** (r[k] / 20), 0)), two = (a, b) => 10 * Math.log10(10 ** (a / 10) + 10 ** (b / 10));
    if (Math.max(...bands) > -90 && two(bands[5], bands[6]) > -80 && Math.abs(pool(1) - pool(3) - (two(bands[0], bands[1]) - two(bands[5], bands[6]))) > 2) return 'implausible';
  }
  return null;
}
/** The map as it is kept, or null: a wrong one is worse than none. */
export const cleanMap = (m, seconds, more = {}) => (wrongWith(m, { seconds, ...more }) ? null : { v: 1, rows: m.rows.map((r) => [...r]) });

/** Why a device had none, by its own word. The first two are songs with nothing to map. */
const WHY = new Set(['short', 'silent', 'time', 'memory', 'damaged', 'code', 'load']);
/**
 * How it went with the map of a new song: {state: 'worked' | 'failed' | 'missing', why, app, platform}. [said] is what the
 * app says of its own measuring. An app from before there were maps says nothing and sends none: that is no failure.
 */
export function outcomeOf(facts, said, durationMs) {
  const word = (x, most) => (typeof x === 'string' && /^[\w.+() -]*$/.test(x) ? x.slice(0, most).trim() : ''), known = !!said && typeof said === 'object';
  const from = { app: known ? word(said.app, 24) : '', platform: known && ['android', 'web'].includes(said.on) ? said.on : '' };
  if (facts?.map) { const why = wrongWith(facts.map, { seconds: facts.seconds, durationMs, curve: facts.curve, bands: facts.bands }); return { state: why ? 'failed' : 'worked', why: why ?? '', ...from }; }
  if (!known) return { state: 'missing', why: 'older app', ...from };
  const why = WHY.has(said.why) ? said.why : 'code';
  return { state: ['short', 'silent'].includes(why) ? 'missing' : 'failed', why, ...from };
}

const median = (a) => { const s = [...a].sort((x, y) => x - y), n = s.length; return n ? (s[(n - 1) >> 1] + s[n >> 1]) / 2 : 0; };
/** How big a step has to be, in dB, to be worth a word, and for how many seconds it has to stay. */
const STEP = { loud: 3, bass: 5, voice: 5, high: 5, wide: 6 }, LONG = 5;
/** The rows in dB. What is next to silence counts as equally silent, so that a pause isn't full of steps. */
function levels(map) {
  const rows = map.rows.map((r) => Object.fromEntries(KEYS.map((k, i) => [k, r[i] / 2])));
  for (const k of ['loud', 'bass', 'voice', 'high']) { const top = Math.max(...rows.map((r) => r[k])); for (const r of rows) r[k] = Math.max(r[k], top - 50); }
  return rows;
}
/** Where something steps up or down and stays: [[second, what, dB]]. A song that moves a lot anyway needs a bigger step, so that its pulse isn't taken for a change. */
export function stepsOf(map) {
  const rows = levels(map), n = rows.length, out = [];
  for (const [k, what] of KEYS.entries()) {
    const x = rows.map((r) => r[what]), rough = median(x.slice(1).map((v, i) => Math.abs(v - x[i]))), least = Math.max(STEP[what], 2.2 * rough), d = new Float64Array(n);
    for (let t = 3; t <= n - 3; t++) d[t] = median(x.slice(t, t + LONG)) - median(x.slice(Math.max(0, t - LONG), t));
    for (let t = 3; t < n - 2; t++) {
      if (Math.abs(d[t]) < least) continue;
      let e = t; while (e + 1 < n - 2 && Math.sign(d[e + 1]) === Math.sign(d[t]) && Math.abs(d[e + 1]) >= least) e++;
      // Inside that stretch, the second that splits it best into a before and an after.
      const lo = Math.max(0, t - LONG), hi = Math.min(n, e + LONG), before = median(x.slice(lo, Math.max(lo + 3, t - 1))), after = median(x.slice(Math.min(hi - 3, e + 1), hi));
      let at = t, m = Infinity; for (let i = Math.max(2, t - 2); i <= Math.min(n - 2, e + 2); i++) { let c = 0; for (let j = lo; j < hi; j++) c += Math.abs(x[j] - (j < i ? before : after)); if (c < m) { m = c; at = i; } }
      if (Math.abs(after - before) >= STEP[what]) out.push([at, k, Math.round((after - before) * 10) / 10]);
      t = e;
    }
  }
  return out.sort((a, b) => a[0] - b[0]);
}

/** Steps that come together are one moment. */
function moments(steps) {
  const out = [];
  for (const [at, k, by] of steps) { let m = out.at(-1); if (!m || at - m.at > 2) out.push(m = { at, up: {}, down: {} }); (by > 0 ? m.up : m.down)[KEYS[k]] = Math.abs(by); }
  return out;
}
const over = (rows, a, b) => { const r = rows.slice(Math.floor(a), Math.max(Math.floor(a) + 1, Math.ceil(b))); return Object.fromEntries(KEYS.map((k) => [k, r.reduce((n, x) => n + x[k], 0) / Math.max(1, r.length)])); };

const FALL = { bass: 'the low end', high: 'the top end', loud: 'the level', wide: 'the width' };
const size = (m) => Math.max(...Object.entries({ ...m.up, ...m.down }).map(([k, v]) => Math.min(v, 20) / STEP[k]), 0);

/** [hooks] are [from, to] of the lines that come back. At most three things, the biggest first, told in the order they come. */
export function soundOf(map, { hooks = [], seconds = 0 } = {}) {
  if (!map) return [];
  const rows = levels(map), top = Math.max(...rows.map((r) => r.loud)), last = Math.min(seconds || rows.length, rows.findLastIndex((r) => r.loud > top - 40) + 1);
  // Every song gets smaller when it ends. The last ten seconds that can be heard are that, and not something to name.
  const out = [], ms = moments(stepsOf(map)).filter((m) => m.at > 3 && m.at < last - 10), used = new Set();
  // Something falls away and comes back.
  for (const [i, m] of ms.entries()) {
    if (used.has(i)) continue;
    const down = Object.keys(m.down).filter((k) => FALL[k]);
    if (!down.length) continue;
    const j = ms.findIndex((x, z) => z > i && x.at - m.at >= 4 && x.at - m.at <= 40 && down.some((k) => x.up[k] >= m.down[k] * 0.5));
    if (j < 0) continue;
    const back = down.filter((k) => ms[j].up[k] >= m.down[k] * 0.5); used.add(i); used.add(j);
    out.push({ id: 'drop', at: m.at, back: ms[j].at, keys: back, big: size(m) + 1, text: `At ${time(m.at)} ${list(back.map((k) => FALL[k]))} ${back.length > 1 ? 'drop' : 'drops'} back, and ${back.length > 1 ? 'they return' : 'it returns'} at ${time(ms[j].at)}.` });
  }
  for (const [i, m] of ms.entries()) {
    if (used.has(i)) continue;
    const up = Object.keys(m.up).filter((k) => FALL[k]), down = Object.keys(m.down).filter((k) => FALL[k]);
    if (up.length >= 2 && !down.length) out.push({ id: 'lift', at: m.at, big: size(m), text: `The song opens up at ${time(m.at)}: ${list(up.map((k) => FALL[k]))} ${up.length > 1 ? 'rise' : 'rises'} together.` });
    else if (down.length >= 2 && !up.length) out.push({ id: 'thin', at: m.at, big: size(m), text: `The song gets smaller at ${time(m.at)}: ${list(down.map((k) => FALL[k]))} ${down.length > 1 ? 'fall' : 'falls'} together.` });
  }
  again(out, hooks);
  // The hook against what comes right before it.
  const gains = hooks.filter(([a, b]) => a >= 12 && b - a >= 5).map(([a, b]) => { const h = over(rows, a, b), v = over(rows, a - 12, a - 1); return { at: a, loud: h.loud - v.loud, wide: h.wide - v.wide }; });
  if (gains.length >= 2) {
    const loud = gains.reduce((n, g) => n + g.loud, 0) / gains.length, wide = gains.reduce((n, g) => n + g.wide, 0) / gains.length, all = (f) => gains.every(f);
    if (loud >= 1.5 && all((g) => g.loud > 0.5)) out.push({ id: 'hook_up', at: gains[0].at, big: 4, text: `Your hook comes in about ${Math.round(loud)} dB louder than what leads into it${wide >= 3 ? ', and wider' : ''}, each time.` });
    else if (loud <= -1.5 && all((g) => g.loud < -0.5)) out.push({ id: 'hook_down', at: gains[0].at, big: 4, text: `Your hook comes in about ${Math.round(-loud)} dB quieter than what leads into it, each time.` });
    else if (Math.abs(loud) < 1 && Math.abs(wide) < 2) out.push({ id: 'hook_same', at: gains[0].at, big: 2, text: 'Your hook sits at about the same level and width as what leads into it.' });
  }
  if (!out.length) out.push({ id: 'steady', at: null, big: 0, text: 'The sound stays about the same from start to end: no part gets clearly bigger or smaller.' });
  return out.sort((a, b) => b.big - a.big).slice(0, 3).sort((a, b) => (a.at ?? 0) - (b.at ?? 0)).map(({ big, keys, ...p }) => p);
}

const HOW_OFTEN = ['', '', 'twice', 'three times', 'four times', 'five times', 'six times'];
/** The same thing dropping out for as long, again and again, is one idea in the arrangement: said once, and whether the hook starts there. */
function again(out, hooks) {
  for (const d of out.filter((x) => x.id === 'drop')) {
    if (!out.includes(d)) continue;
    const same = out.filter((x) => x.id === 'drop' && x.keys.join() === d.keys.join() && Math.abs(x.back - x.at - (d.back - d.at)) <= 2).sort((a, b) => a.at - b.at);
    if (same.length < 2 || same.length >= HOW_OFTEN.length || same.some((x, i) => i && x.at < same[i - 1].back)) continue;
    const at = (l) => list(l.map((x) => time(x.at))), hook = same.filter((x) => hooks.some(([a]) => Math.abs(a - x.at) <= 3)), long = Math.round(same.reduce((n, x) => n + x.back - x.at, 0) / same.length), many = d.keys.length > 1;
    const said = !hook.length ? '' : hook.length === same.length ? ' Your hook starts there every time.' : ` Your hook starts there at ${at(hook)}.`;
    for (const x of same) out.splice(out.indexOf(x), 1);
    out.push({ id: 'drops', at: same[0].at, big: Math.max(...same.map((x) => x.big)) + same.length, text: `${list(d.keys.map((k) => FALL[k])).replace(/^t/, 'T')} ${many ? 'drop' : 'drops'} back ${HOW_OFTEN[same.length]}, for about ${long} seconds each time: at ${at(same)}.${said}` });
  }
}

/** When the lines that come back are sung or said, by what was heard: [[from, to]]. */
export function hooksOf(segments) {
  const w = (segments || []).flatMap((s) => { const l = (s.text || '').toLowerCase().match(/[\p{L}\p{N}']+/gu) ?? []; return l.map((x, i) => ({ x, at: s.start + ((s.end - s.start) * i) / l.length })); });
  const seen = new Map(); for (let i = 0; i + 2 < w.length; i++) { const k = `${w[i].x} ${w[i + 1].x} ${w[i + 2].x}`; if (!seen.has(k)) seen.set(k, []); seen.get(k).push(i); }
  const back = new Uint8Array(w.length); for (const l of seen.values()) for (const i of l) if (l.some((j) => Math.abs(w[i].at - w[j].at) > 25)) back.fill(1, i, i + 3);
  const out = []; for (let i = 0; i < w.length; i++) { if (!back[i]) continue; const l = out.at(-1); if (l && w[i].at - l[1] < 4) { l[1] = w[i].at; l[2]++; } else out.push([w[i].at, w[i].at, 1]); }
  return out.filter(([a, b, n]) => b - a >= 6 && n >= 12).map(([a, b]) => [a, b]);
}
