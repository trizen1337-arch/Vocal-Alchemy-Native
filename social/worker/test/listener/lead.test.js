// Whether Barvis leads with the words or the sound, and that every tag there is
// reaches him with something to go by. A word added to music/taxonomy.js that
// he has nothing for fails here.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from '../harness.js';
import { LISTS } from '../../src/music/taxonomy.js';
import { cleanTags, kindsOf, SOUNDS, WRITING } from '../../src/kinds.js';
import { called, earOf, leadOf, leanOf, stray, unleaned, wider } from '../../src/listener/lead.js';
import { cleanMap, hooksOf, soundOf } from '../../src/listener/map.js';
import { hearSong } from '../../src/listener/job.js';
import { mapOf, measure, steps } from '../../../../web/public/js/songmap.js';

const LINES = 'the kettle sings at seven every morning\nmy mother folds the paper by the door\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor'.split('\n');
/** [each] seconds a line: quick is rap, slow is singing. Every line has words of its own when [range]. */
const said = (each, n = 40, range = true) => Array.from({ length: n }, (_, i) => ({ start: i * each, end: (i + 1) * each - 0.1, text: range ? LINES[i % 4].split(' ').map((w, k) => (k % 2 ? `${w}${i}x` : w)).join(' ') : LINES[i % 4] }));
const QUICK = said(1.8), SLOW = said(4, 40, false);
const FACTS = { v: 1, seconds: 160, lufs: -12, peakDb: 0.4, spread: 6, silentStart: 0, silentEnd: 0, gaps: [], endDb: -20, sideDb: -9, corr: 0.6, leftRight: 0, bands: [-3, -8, -10, -7, -15, -18, -24], clipped: [] };
const words = (facet) => [...LISTS[facet].terms.values()];
function model(known = () => 'yes') {
  const asked = [];
  return { asked, env: { AI: { run: async (_, o) => {
    const u = o.messages?.[1]?.content ?? '';
    asked.push(u);
    const style = /^(Style|Kind of writing): "([^"]+)"/.exec(u);
    return { choices: [{ message: { content: JSON.stringify(style ? { known: known(style[2]), closest: [], cares: ['groove'], takes: {} } : { craft: 1, insights: [{ anchors: [{ line: 1, quote: 'the kettle sings at seven' }], reading: 'The kettle turns an ordinary hour into the start of something.', test: '' }] }) } }] };
  } } } };
}
const store = () => { const m = new Map(); return { get: async (k) => m.get(k) ?? null, put: async (k, v) => { m.set(k, v); } }; };

test('every tag has a lean, and no number is left over from a word that is gone', () => {
  assert.deepEqual(unleaned(), []);
  assert.deepEqual(stray(), []);
  for (const f of ['sound', 'writing', 'voice']) for (const t of words(f)) { const x = leanOf(f, t.key); assert.ok(x === null || (x >= 0 && x <= 1), `${f}: ${t.key}`); }
});

test('every tag, and every other way to say it, is saved as itself and comes back', async () => {
  const w = world(), ann = await w.user('ann'), id = await w.track(ann, 'One', 60_000);
  for (const f of ['sound', 'writing']) {
    for (const t of words(f)) for (const say of [t.key, ...t.also]) assert.deepEqual(cleanTags([say], f), [t.key], `${f}: ${say}`);
    const all = words(f).map((t) => t.key);
    for (let i = 0; i < all.length; i += 4) {
      const some = all.slice(i, i + 4), r = await w.patch(`/v1/tracks/${id}`, ann, { [f]: some });
      assert.deepEqual(r.body.track?.[f], some, `${some}: ${JSON.stringify(r.body).slice(0, 120)}`);
    }
  }
});

test('every tag reaches Barvis, by a name that says what it is', async () => {
  for (const t of words('sound')) {
    const m = model(); await hearSong(m.env, store(), { leads: true, sound: [t.key], heard: SLOW });
    assert.ok(m.asked.some((u) => u.startsWith('Style: "')), t.key);
  }
  for (const t of words('writing')) {
    const m = model(); await hearSong(m.env, store(), { leads: true, sound: ['trap'], writing: [t.key], heard: QUICK });
    assert.ok(m.asked.some((u) => u.startsWith(`Kind of writing: "${called('writing', t.key)}"`)), t.key);
  }
  assert.equal(called('sound', 'bounce'), 'bounce (a kind of hip hop)');
  assert.equal(called('writing', 'trust'), 'songs about trust');
  assert.equal(called('sound', 'my own thing'), 'my own thing');
});

test('a style the model has never heard of is taken for what it belongs to', async () => {
  assert.deepEqual(wider('flint rap').slice(0, 2), ['detroit rap', 'hip hop']);
  const m = model((n) => (n.startsWith('flint') ? 'no' : 'yes')), r = await hearSong(m.env, store(), { leads: true, sound: ['flint rap'], heard: QUICK });
  assert.ok(m.asked.some((u) => u.startsWith('Style: "detroit rap')));
  assert.ok(!r.unsure.some((x) => /well enough/.test(x)));
});

test('what a song is judged by first', () => {
  const lead = (o) => leadOf(o).lead;
  assert.equal(lead({ sound: ['r&b'] }), 'sound');
  assert.equal(lead({ sound: ['neo soul', 'gospel'], writing: ['love'] }), 'sound');
  assert.equal(lead({ sound: ['boom bap'], writing: ['lyrical'] }), 'words');
  assert.equal(lead({ sound: ['hip hop'], writing: ['storytelling', 'personal'] }), 'words');
  assert.equal(lead({ sound: ['singer-songwriter'] }), 'words');
  // Tags that pull different ways, and an ear that disagrees: both, lightly.
  assert.equal(lead({ sound: ['r&b', 'boom bap'] }), 'both');
  assert.equal(lead({ sound: ['house'], writing: ['spoken word'] }), 'both');
  assert.equal(lead({ sound: ['r&b'], heard: QUICK }), 'both');
  assert.equal(lead({ sound: ['boom bap'], heard: SLOW }), 'both');
  // The artist said it is sung: that comes before his ears.
  assert.equal(lead({ sound: ['melodic'], voice: ['sung'], heard: QUICK }), 'sound');
  assert.equal(lead({ sound: ['hip hop'], voice: ['instrumental'] }), 'sound');
  assert.equal(lead({ sound: ['trap'], voice: ['rapped', 'fast flow'] }), 'both');
  // Nothing tagged: his ears can say it is rapped, never that the words don't matter.
  assert.equal(lead({ heard: QUICK }), 'words');
  assert.equal(lead({ heard: SLOW }), 'both');
  assert.equal(lead({}), 'both');
  // A guess of his own counts only as far as his ears go with it.
  assert.equal(lead({ sound: ['r&b'], guessed: true }), 'both');
  assert.equal(lead({ sound: ['r&b'], guessed: true, heard: SLOW }), 'sound');
  // Somebody's own tag says nothing here, so the rest decides.
  assert.equal(lead({ sound: ['swamp glow'], heard: QUICK }), 'words');
  assert.equal(lead({ sound: ['swamp glow'], writing: ['lyrical'] }), 'words');
});

test('whoever says the words are worked on is never judged by the sound alone', () => {
  const worked = words('writing').map((t) => t.key).filter((k) => leanOf('writing', k) >= 0.85);
  assert.ok(worked.includes('lyrical') && worked.includes('conscious') && worked.includes('battle'));
  for (const s of words('sound')) for (const w of worked) for (const heard of [null, QUICK, SLOW]) assert.notEqual(leadOf({ sound: [s.key], writing: [w], heard }).lead, 'sound', `${s.key} + ${w}`);
});

test('songs from before the long lists', () => {
  for (const s of SOUNDS) assert.equal(typeof leanOf('sound', s), 'number', s);
  for (const s of WRITING) assert.notEqual(leanOf('writing', s), undefined, s);
  for (const genre of ['boom-bap', 'trap', 'drill', 'melodic', 'lo-fi', 'gospel', 'r-and-b', 'rock', 'electronic', 'conscious', 'storytelling', 'freestyle']) {
    const k = kindsOf({ genre }); assert.ok(k.sound.length + k.writing.length, genre);
    assert.ok(['words', 'sound', 'both'].includes(leadOf(k).lead));
  }
  assert.equal(leadOf(kindsOf({ genre: 'r-and-b' })).lead, 'sound');
  assert.equal(leadOf(kindsOf({ genre: 'conscious' })).lead, 'words');
});

const F = 24000;
/** A made-up song: a chord and hiss at the sides, a bass and a voice band, [parts] say how strong each is and for how long. */
function made(parts) {
  const n = F * parts.reduce((s, p) => s + p.s, 0) + 4096, L = new Float32Array(n), R = new Float32Array(n); let seed = 5, t = 0;
  const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647) * 2 - 1;
  for (const p of [...parts, { ...parts.at(-1), s: 1 }]) for (let i = 0; i < p.s * F && t < n; i++, t++) {
    const x = t / F, bass = 0.25 * (p.bass ?? 1) * Math.sin(2 * Math.PI * 60 * x), mid = 0.12 * Math.sin(2 * Math.PI * 440 * x) + 0.08 * Math.sin(2 * Math.PI * 990 * x), side = 0.05 * (p.wide ?? 1) * rnd(), g = p.loud ?? 1, top = 0.03 * rnd();
    L[t] = g * (bass + mid + side + top); R[t] = g * (bass + mid - side + top);
  }
  return [L, R];
}

test('the map finds what was changed, when, and nothing in a steady song', () => {
  const [l, r] = made([{ s: 40 }]); assert.deepEqual(steps(measure(l, r, F)), []);
  const s = steps(measure(...made([{ s: 20 }, { s: 12, bass: 0.05 }, { s: 20 }]), F)).filter((x) => x.what === 'bass');
  assert.equal(s.length, 2); assert.ok(Math.abs(s[0].at - 20) <= 1 && s[0].by < 0 && Math.abs(s[1].at - 32) <= 1 && s[1].by > 0);
});

test('what he says of the map, and what he leaves', () => {
  const map = mapOf(...made([{ s: 24 }, { s: 12, bass: 0.05 }, { s: 24 }]), F);
  assert.deepEqual(cleanMap(JSON.parse(JSON.stringify(map))), map);
  assert.match(soundOf(map).map((p) => p.text).join(' '), /At 0:2[345] .*the low end.* and (it returns|they return) at 0:3[567]/);
  assert.equal(soundOf(mapOf(...made([{ s: 40 }]), F))[0].id, 'steady');
  assert.deepEqual(soundOf(null), []);
  for (const bad of [null, 5, { v: 1 }, { ...map, v: 2 }, { ...map, steps: [[1, 9, 3]] }, { ...map, rows: [['x', 1, 1, 1, 1, 1]] }, { ...map, rows: Array(5000).fill([0, 0, 0, 0, 0, 0]) }]) assert.equal(cleanMap(bad), null);
  // A hook that comes back louder and wider, twice.
  const hook = mapOf(...made([{ s: 24, loud: 0.5 }, { s: 12, wide: 4 }, { s: 24, loud: 0.5 }, { s: 12, wide: 4 }]), F);
  assert.ok(soundOf(hook, { hooks: [[24, 35], [60, 71]] }).some((p) => /^Your hook comes in about \d+ dB louder .*wider, each time\.$/.test(p.text)));
});

test('a hook is what comes back', () => {
  const hook = 'hold on to the light until the morning finds us both again', verse = (n) => Array.from({ length: 6 }, (_, i) => ({ start: n + i * 4, end: n + i * 4 + 3, text: `a${n}${i} b${n}${i} c${n}${i} d${n}${i} e${n}${i} f${n}${i} g${n}${i}` }));
  const h = hooksOf([...verse(0), { start: 24, end: 32, text: hook }, ...verse(34), { start: 60, end: 68, text: hook }]);
  assert.deepEqual(h.map(([a]) => Math.round(a)), [24, 60]);
});

test('a singer hears about the sound first, a lyrical rapper about the words, and nothing changes while it is off', async () => {
  const map = mapOf(...made([{ s: 24 }, { s: 12, bass: 0.05 }, { s: 24 }]), F), facts = { ...FACTS, map }, lyrics = LINES.join('\n');
  const m = model(), sung = await hearSong(m.env, store(), { leads: true, facts, lyrics, sound: ['r&b'], heard: SLOW });
  assert.deepEqual([sung.lead, sung.good[0].id], ['sound', 'drop']);
  assert.ok(!m.asked.some((u) => u.includes('Lyrics:')), 'no words are read, so nothing is spent on them');
  const rap = await hearSong(model().env, store(), { leads: true, facts, lyrics, sound: ['boom bap'], writing: ['lyrical'], heard: QUICK });
  assert.deepEqual([rap.lead, rap.good[0].id], ['words', 'words']);
  const both = await hearSong(model().env, store(), { leads: true, facts, lyrics, sound: ['trap'], writing: ['lyrical'], heard: QUICK });
  assert.deepEqual([both.lead, both.good[0].id, both.good[1].id], ['both', 'words', 'drop']);
  // Without a map from the device the words are still read.
  const old = await hearSong(model().env, store(), { leads: true, facts: FACTS, lyrics, sound: ['r&b'], heard: SLOW });
  assert.ok(old.good.some((p) => p.id === 'words'));
  const off = await hearSong(model().env, store(), { facts, lyrics, sound: ['r&b'], heard: SLOW }), was = await hearSong(model().env, store(), { facts: FACTS, lyrics, sound: ['r&b'], heard: SLOW });
  assert.deepEqual(off, was); assert.equal(off.lead, undefined);
});
