// What Barvis says about what a song does over time. The numbers come from the
// device that has the song (web/public/js/songmap.js); the sentences are
// written here around them, so none can say more than was measured.

const time = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const KEYS = ['loud', 'bass', 'voice', 'high', 'wide', 'hits'];
const list = (xs) => (xs.length < 2 ? xs.join('') : `${xs.slice(0, -1).join(', ')} and ${xs.at(-1)}`);
const num = (v, lo, hi) => (Number.isFinite(v) ? Math.round(Math.min(hi, Math.max(lo, v)) * 10) / 10 : null);

/** What a device sent, kept only if all of it is numbers: {v, steps: [[second, which, dB]], rows: [[six numbers for every two seconds]]}. */
export function cleanMap(m) {
  if (m?.v !== 1 || !Array.isArray(m.steps) || !Array.isArray(m.rows) || m.steps.length > 80 || m.rows.length > 1000) return null;
  const steps = m.steps.map((s) => (Array.isArray(s) && KEYS[s[1]] ? [num(s[0], 0, 7200), s[1], num(s[2], -99, 99)] : [null])), rows = m.rows.map((r) => (Array.isArray(r) && r.length === 6 ? r.map((v) => num(v, -120, 40)) : [null]));
  return [...steps, ...rows].flat().includes(null) ? null : { v: 1, steps, rows };
}

/** Steps that come together are one moment. */
function moments(steps) {
  const out = [];
  for (const [at, k, by] of steps) { let m = out.at(-1); if (!m || at - m.at > 2) out.push(m = { at, up: {}, down: {} }); (by > 0 ? m.up : m.down)[KEYS[k]] = Math.abs(by); }
  return out;
}
const over = (map, a, b) => { const r = map.rows.slice(Math.floor(a / 2), Math.max(Math.floor(a / 2) + 1, Math.ceil(b / 2))); return Object.fromEntries(KEYS.map((k, i) => [k, r.reduce((n, x) => n + x[i], 0) / r.length])); };

const FALL = { bass: 'the low end', high: 'the top end', loud: 'the level', wide: 'the width' };
const size = (m) => Math.max(...Object.entries({ ...m.up, ...m.down }).map(([k, v]) => (k === 'hits' ? 0 : Math.min(v, 20) / { loud: 3, bass: 5, voice: 5, high: 5, wide: 6 }[k])), 0);

/** [hooks] are [from, to] of the lines that come back. At most three things, the biggest first, told in the order they come. */
export function soundOf(map, { hooks = [], seconds = 0 } = {}) {
  if (!map) return [];
  const out = [], ms = moments(map.steps).filter((m) => m.at > 3 && (!seconds || m.at < seconds - 6)), used = new Set();
  // Something falls away and comes back.
  for (const [i, m] of ms.entries()) {
    if (used.has(i)) continue;
    const down = Object.keys(m.down).filter((k) => FALL[k]);
    if (!down.length) continue;
    const j = ms.findIndex((x, z) => z > i && x.at - m.at <= 40 && down.some((k) => x.up[k] >= m.down[k] * 0.5));
    if (j < 0) continue;
    const back = down.filter((k) => ms[j].up[k] >= m.down[k] * 0.5); used.add(i); used.add(j);
    out.push({ id: 'drop', at: m.at, big: size(m) + 1, text: `At ${time(m.at)} ${list(back.map((k) => FALL[k]))} ${back.length > 1 ? 'drop' : 'drops'} back, and ${back.length > 1 ? 'they return' : 'it returns'} at ${time(ms[j].at)}.` });
  }
  for (const [i, m] of ms.entries()) {
    if (used.has(i)) continue;
    const up = Object.keys(m.up).filter((k) => FALL[k]), down = Object.keys(m.down).filter((k) => FALL[k]);
    if (up.length >= 2 && !down.length) out.push({ id: 'lift', at: m.at, big: size(m), text: `The song opens up at ${time(m.at)}: ${list(up.map((k) => FALL[k]))} ${up.length > 1 ? 'rise' : 'rises'} together.` });
    else if (down.length >= 2 && !up.length) out.push({ id: 'thin', at: m.at, big: size(m), text: `The song gets smaller at ${time(m.at)}: ${list(down.map((k) => FALL[k]))} ${down.length > 1 ? 'fall' : 'falls'} together.` });
  }
  // The hook against what comes right before it.
  const gains = hooks.filter(([a, b]) => a >= 12 && b - a >= 5).map(([a, b]) => { const h = over(map, a, b), v = over(map, a - 12, a - 1); return { at: a, loud: h.loud - v.loud, wide: h.wide - v.wide }; });
  if (gains.length >= 2) {
    const loud = gains.reduce((n, g) => n + g.loud, 0) / gains.length, wide = gains.reduce((n, g) => n + g.wide, 0) / gains.length, all = (f) => gains.every(f);
    if (loud >= 1.5 && all((g) => g.loud > 0.5)) out.push({ id: 'hook_up', at: gains[0].at, big: 4, text: `Your hook comes in about ${Math.round(loud)} dB louder than what leads into it${wide >= 3 ? ', and wider' : ''}, each time.` });
    else if (loud <= -1.5 && all((g) => g.loud < -0.5)) out.push({ id: 'hook_down', at: gains[0].at, big: 4, text: `Your hook comes in about ${Math.round(-loud)} dB quieter than what leads into it, each time.` });
    else if (Math.abs(loud) < 1 && Math.abs(wide) < 2) out.push({ id: 'hook_same', at: gains[0].at, big: 2, text: 'Your hook sits at about the same level and width as what leads into it.' });
  }
  if (!out.length) out.push({ id: 'steady', at: null, big: 0, text: 'The sound stays about the same from start to end: no part gets clearly bigger or smaller.' });
  return out.sort((a, b) => b.big - a.big).slice(0, 3).sort((a, b) => (a.at ?? 0) - (b.at ?? 0)).map(({ big, ...p }) => p);
}

/** When the lines that come back are sung or said, by what was heard: [[from, to]]. */
export function hooksOf(segments) {
  const w = (segments || []).flatMap((s) => { const l = (s.text || '').toLowerCase().match(/[\p{L}\p{N}']+/gu) ?? []; return l.map((x, i) => ({ x, at: s.start + ((s.end - s.start) * i) / l.length })); });
  const seen = new Map(); for (let i = 0; i + 2 < w.length; i++) { const k = `${w[i].x} ${w[i + 1].x} ${w[i + 2].x}`; if (!seen.has(k)) seen.set(k, []); seen.get(k).push(i); }
  const back = new Uint8Array(w.length); for (const l of seen.values()) for (const i of l) if (l.some((j) => Math.abs(w[i].at - w[j].at) > 25)) back.fill(1, i, i + 3);
  const out = []; for (let i = 0; i < w.length; i++) { if (!back[i]) continue; const l = out.at(-1); if (l && w[i].at - l[1] < 4) { l[1] = w[i].at; l[2]++; } else out.push([w[i].at, w[i].at, 1]); }
  return out.filter(([a, b, n]) => b - a >= 6 && n >= 12).map(([a, b]) => [a, b]);
}
