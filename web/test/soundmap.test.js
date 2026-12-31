// The sound map on the website: whatever goes wrong while a song is measured,
// the song goes up, it is tried once more, and why it failed is said in a word.
// With the site built (or EAR_AT set) the app's own code is tried on hard cases.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { hear } from '../public/js/encode.js';
import { outcomeOf } from '../../social/worker/src/listener/map.js';

const RATE = 48_000, none = new Float32Array(RATE * 6);
console.warn = () => {};
/** A measuring that does what [how] says, by the number of the try. */
const fake = (how) => { let n = 0; return async () => { const h = how[n++] ?? {}; if (h.load) throw h.load; if (h.hang) await new Promise(() => {}); return { id: 'v9', open: () => ({ add: () => { if (h.add) throw h.add; }, why: () => h.why ?? null, json: () => { if (h.json) throw h.json; return h.facts === undefined ? '{"seconds":6,"map":{"v":1,"rows":[]}}' : h.facts; } }) }; }; };
const run = (how, more = {}) => hear(none, none, none.length, { load: fake(how), ...more });
const soon = (ms) => new Promise((ok) => setTimeout(ok, ms));

test('it works the first time, or the second, and never tries a third', async () => {
  let r = await run([{}]); assert.deepEqual([r.why, r.tries, r.app, !!r.facts.map], [null, 1, 'v9', true]);
  for (const bad of [{ load: new TypeError('Failed to fetch') }, { add: new Error('x') }, { json: new Error('x') }, { why: 'memory', facts: 'null' }, { facts: '{"seconds":6}' }]) { r = await run([bad, {}]); assert.deepEqual([r.why, r.tries, !!r.facts?.map], [null, 2, true], JSON.stringify(bad)); }
  r = await run([{ load: new Error('x') }, { load: new Error('x') }, {}]); assert.deepEqual([r.facts, r.why, r.tries], [null, 'load', 2]);
  r = await run([{ add: new RangeError('Array buffer allocation failed') }, { add: new RangeError('Array buffer allocation failed') }]); assert.deepEqual([r.facts, r.why], [null, 'memory']);
  r = await run([{ add: new Error('x') }, { add: new Error('x') }]); assert.equal(r.why, 'code');
});
test('what won’t get better isn’t tried again, and the numbers without a map are kept', async () => {
  for (const why of ['short', 'silent', 'damaged', 'time']) { const r = await run([{ why, facts: 'null' }, {}]); assert.deepEqual([r.why, r.tries, r.facts], [why, 1, null]); }
  const r = await run([{ facts: '{"seconds":6}' }, { add: new Error('x') }]); assert.deepEqual([r.facts, r.why, r.tries], [{ seconds: 6 }, 'code', 2]);
});
test('it ends when the song can’t wait any longer', async () => {
  const from = Date.now(), r = await run([{ hang: true }], { late: soon(50) });
  assert.deepEqual([r.facts, r.why, r.tries], [null, 'time', 1]); assert.ok(Date.now() - from < 1500);
  // The line comes back too late for a second try.
  let n = 0; const slow = await hear(none, none, none.length, { late: soon(30), load: async () => { n++; await soon(60); throw new Error('x'); } }); assert.deepEqual([slow.why, n], ['time', 1]);
});
test('a post that is taken back stops it, and that is the only thing it throws', async () => {
  const stop = new AbortController(); stop.abort();
  const long = new Float32Array(RATE * 60), busy = async () => ({ id: 'v9', open: () => ({ add: () => { const t = performance.now(); while (performance.now() - t < 8); }, why: () => null, json: () => 'null' }) });
  await assert.rejects(hear(long, long, long.length, { signal: stop.signal, load: busy }), { name: 'AbortError' });
});

// The real code ---------------------------------------------------------------
const built = await readFile(new URL('../public/studio/build.json', import.meta.url), 'utf8').then((t) => new URL(`../public/studio/v/${JSON.parse(t).id}/barvis.js`, import.meta.url).href, () => null);
const at = process.env.EAR_AT || built;
if (at) await import(at);
const real = async () => ({ id: 'real', open: () => globalThis.deivoxSongFacts() });
/** [s] seconds of whatever [f] gives for a moment and a side. */
async function song(s, f, rate = RATE) { const n = Math.floor(s * rate), l = new Float32Array(n), r = new Float32Array(n); for (let i = 0; i < n; i++) { l[i] = f(i / rate, 0); r[i] = f(i / rate, 1); } const h = await hear(l, r, n, { load: real }); return { ...h, out: outcomeOf(h.facts, { why: h.why || '', app: h.app, on: 'web' }, (n * 1000) / rate) }; }
const tone = (t, high = 0.3) => high * Math.sin(1382 * t);

test('hard cases with the app’s own code', { skip: !at && 'the site isn’t built here' }, async () => {
  const cases = {
    'an ordinary song': [30, tone, 'worked', null], 'five seconds': [5, tone, 'worked', null], 'under five': [4.9, tone, 'missing', 'short'], 'a blip': [0.02, tone, 'missing', 'short'], 'nothing at all': [0, tone, 'missing', 'short'],
    silence: [30, () => 0, 'missing', 'silent'], 'a long quiet way in': [80, (t) => tone(t, t < 40 ? 0.002 : 0.3), 'worked', null], 'silence in the middle': [40, (t) => (t > 15 && t < 22 ? 0 : tone(t)), 'worked', null],
    'one side only': [20, (t, r) => (r ? 0 : tone(t)), 'worked', null], 'sides that cancel out': [20, (t, r) => (r ? -1 : 1) * tone(t), 'worked', null], 'cut off all the way': [30, (t) => Math.max(-0.98, Math.min(0.98, tone(t, 20))), 'worked', null],
    'a few broken samples': [30, (t) => (Math.abs(t - 12) < 0.0005 ? NaN : tone(t)), 'worked', null], 'mostly broken': [20, (t) => (t % 1 < 0.4 ? Infinity : tone(t)), 'failed', 'damaged'], noise: [20, () => Math.random() * 2 - 1, 'worked', null],
  };
  for (const [name, [s, f, state, why]] of Object.entries(cases)) { const r = await song(s, f); assert.deepEqual([r.out.state, r.why, r.tries], [state, why, 1], name); if (state === 'worked') assert.equal(r.facts.map.rows.length, Math.floor(s), name); }
});
test('each reason, from the app’s own code, when that is what happens', { skip: !at && 'the site isn’t built here' }, async () => {
  // The clock is the one thing the code asks the page for, so that is where it is made to go wrong.
  const was = performance.now, broke = async (f) => { let n = 0; const own = was.bind(performance); const load = async () => ({ id: 'real', open: () => { const m = globalThis.deivoxSongFacts(); return { ...m, add: (b, c) => { performance.now = () => f(++n, own()); try { m.add(b, c); } finally { performance.now = was; } } }; } }); const s = new Float32Array(RATE * 20).map((_, i) => tone(i / RATE)); return hear(s, s, s.length, { load }); };
  for (const [why, tries, f] of [['time', 1, (n) => n * 5000], ['memory', 2, () => { throw new RangeError('Array buffer allocation failed'); }], ['memory', 2, () => { throw new RangeError('Invalid array length'); }], ['code', 2, () => { throw new TypeError('x is not a function'); }]]) {
    const r = await broke(f); assert.deepEqual([r.why, r.tries, r.facts], [why, tries, null]); assert.deepEqual(outcomeOf(r.facts, { why: r.why, app: '1', on: 'web' }, 20_000), { state: 'failed', why, app: '1', platform: 'web' });
  }
});
test('the longest song there may be', { skip: !at && 'the site isn’t built here' }, async () => {
  // Fifteen minutes, the same half minute over and over, so that the test needs little memory itself.
  const m = globalThis.deivoxSongFacts(), n = RATE / 4, both = Float32Array.from({ length: n * 2 }, (_, i) => tone((i >> 1) / RATE)), from = performance.now();
  for (let k = 0; k < 15 * 60 * 4; k++) m.add(both, n);
  const f = JSON.parse(m.json()), took = performance.now() - from;
  assert.equal(m.why(), null); assert.equal(f.map.rows.length, 900); assert.equal(outcomeOf(f, { why: '' }, 900_000).state, 'worked'); assert.ok(took < 45_000, `${took} ms`);
});
