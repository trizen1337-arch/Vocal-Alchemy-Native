// Every tag there is does something for Barvis, or is left out by name. A list or
// a tag added to music/taxonomy.js that nobody decided on fails here.
import test from 'node:test';
import assert from 'node:assert/strict';
import { FACETS, LISTS } from '../../src/music/taxonomy.js';
import { LEFT, aimLine, claimed, doubts, leansOf, sideOf, strayAims, usesOf, wantedBy } from '../../src/listener/aim.js';
import { hearSong } from '../../src/listener/job.js';
import { leadOf } from '../../src/listener/lead.js';
import { TRAITS } from '../../src/listener/traits.js';

const rest = Object.keys(LISTS).filter((f) => !['sound', 'writing'].includes(f));
const FACTS = { v: 1, seconds: 160, lufs: -12, peakDb: 0.4, spread: 6, silentStart: 0, silentEnd: 0, gaps: [], endDb: -20, sideDb: -9, corr: 0.6, leftRight: 0, bands: [-3, -8, -10, -7, -15, -18, -24], clipped: [] };
const LINES = 'the kettle sings at seven every morning\nmy mother folds the paper by the door\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor';
const store = () => { const m = new Map(); return { get: async (k) => m.get(k) ?? null, put: async (k, v) => { m.set(k, v); } }; };
function model(takes = {}) {
  const asked = [];
  return { asked, env: { AI: { run: async (_, o) => {
    const u = o.messages?.[1]?.content ?? ''; asked.push(u);
    return { choices: [{ message: { content: JSON.stringify(/^(Style|Kind of writing): /.test(u) ? { known: 'yes', closest: [], cares: ['groove'], takes } : { craft: 1, insights: [{ anchors: [{ line: 1, quote: 'the kettle sings at seven' }], reading: 'The kettle turns an ordinary hour into a small alarm that wakes the room.' }] }) } }] };
  } } } };
}
const hear = async (o, takes) => { const m = model(takes); return { r: await hearSong(m.env, store(), { leads: true, sound: ['hip hop'], writing: ['lyrical'], lyrics: LINES, facts: FACTS, ...o }), asked: m.asked, words: m.asked.find((u) => u.includes('Lyrics:')) }; };

test('every tag on every other list is used, or left out by name', async () => {
  assert.deepEqual(strayAims(), []);
  for (const f of rest) for (const k of LISTS[f].terms.keys()) {
    const uses = usesOf(f, k), left = !!LEFT[f]?.includes(k);
    assert.notEqual(uses.length > 0, left, `${f}: ${k} ${left ? 'is left out and used' : 'has no use and isn’t left out'}`);
    // Told means told: by its name, to whoever reads the words.
    if (uses.includes('told')) assert.ok((await hear({ tags: { [f]: [k] } })).words.includes(`: ${k}.`), `${f}: ${k}`);
  }
  for (const f of rest) for (const k of LISTS[f].terms.keys()) for (const t of wantedBy({ [f]: [k] })) assert.ok(TRAITS[t], `${k}: ${t}`);
});

test('a tag is what somebody said, never something he heard', async () => {
  const tags = { mood: ['dark'], voice: ['falsetto'], instrument: ['banjo', '808'], production: ['heavy bass'], rhythm: ['swung'] }, { words, r } = await hear({ tags });
  assert.match(words, /Tagged as: Mood: dark\. Voice: falsetto\. These tags say what the song is meant to be\..*never say that a tag can be heard/);
  // Instruments and the like never get to the reader of the words, and nothing he says names them as heard.
  for (const t of ['banjo', '808', 'heavy bass', 'swung']) assert.ok(!words.includes(t), t);
  assert.ok(!/banjo|808|falsetto|swung/.test(JSON.stringify([r.good, r.fix, r.about])));
  // Without the switch nobody is told anything.
  const m = model(); await hearSong(m.env, store(), { sound: ['hip hop'], writing: ['lyrical'], lyrics: LINES, facts: FACTS, tags });
  assert.ok(m.asked.every((u) => !u.includes('Tagged as')));
  assert.equal(aimLine({ instrument: ['flute'] }), ''); assert.equal(aimLine(undefined), '');
});

test('what a tag says is on purpose is no fault', async () => {
  const bright = { ...FACTS, bands: [-20, -12, -10, -7, -15, -4, -6] };
  const said = async (tags) => (await hear({ facts: { ...bright, sideDb: -40, endDb: -2 }, tags }, { bright: 'wrong', cut_end: 'wrong' })).r.fix.map((p) => p.id);
  assert.ok((await said({})).includes('bright'));
  assert.ok(!(await said({ production: ['bright sound'] })).includes('bright'));
});

test('where a tag and a measurement don’t go together he says both, once, and only that', async () => {
  const thin = { ...FACTS, bands: [-30, -20, -10, -3, -6, -12, -20] };
  const { r } = await hear({ facts: thin, tags: { instrument: ['808', 'sub bass'], production: ['heavy bass'] } }, { thin_low: 'wrong' });
  assert.deepEqual(r.unsure.filter((u) => u.startsWith('It’s tagged')), ['It’s tagged “808”, but only about 1% of the energy I measured is below 120 Hz. I can’t hear single instruments, so check the low end by ear.']);
  assert.ok(!r.fix.some((p) => p.id === 'thin_low'));
  // It goes with what was measured: nothing to say.
  assert.ok(!(await hear({ tags: { instrument: ['808'] } })).r.unsure.some((u) => u.startsWith('It’s tagged')));
  const at = (tags, o = {}, has = {}) => doubts(tags, has, { facts: FACTS, heard: null, ...o }).map((x) => x.text);
  assert.deepEqual(at({ structure: ['fade out'] }, {}, { cut_end: { at: 182 } }), ['It’s tagged “fade out”, but the level is still high where the file stops, at 3:02. Check that the export isn’t cut short.']);
  assert.deepEqual(at({ structure: ['long intro'] }, { heard: { words: 90, first: 4 } }), ['It’s tagged “long intro”, but the first words I made out come at 0:04.']);
  // Without a map a drop can't be denied.
  assert.deepEqual(at({ structure: ['build and drop'] }), []);
  const map = (drop) => ({ v: 1, rows: Array.from({ length: 160 }, (_, i) => [drop && i > 60 ? 0 : -24, drop && i > 60 ? 30 : 0, 10, 0, -18]) });
  assert.equal(at({ structure: ['build and drop'] }, { facts: { ...FACTS, map: map(false) } }).length, 1);
  assert.equal(at({ structure: ['build and drop'] }, { facts: { ...FACTS, map: map(true) } }).length, 0);
});

test('what a blend is played on says which side the music is on', async () => {
  const side = (...instrument) => sideOf(['country rap'], { instrument });
  assert.equal(side('banjo', 'slide guitar'), 'country'); assert.equal(side('808', 'trap hats'), 'hip hop');
  assert.equal(side('banjo', '808'), null); assert.equal(side('flute'), null); assert.equal(side(), null);
  assert.equal(sideOf(['trap'], { instrument: ['banjo'] }), null, 'no blend, nothing to tell apart');
  const styles = async (tags) => (await hear({ sound: ['country rap'], tags })).asked.filter((u) => u.startsWith('Style: "')).length;
  assert.equal(await styles({ instrument: ['banjo'] }), 2); assert.equal(await styles({}), 1);
});

test('a mood never swings words against sound, a dance floor does', () => {
  for (const f of ['mood', 'instrument', 'production', 'rhythm', 'language']) for (const k of LISTS[f].terms.keys()) assert.deepEqual(leansOf({ [f]: [k] }), [], k);
  const lead = (writing, others) => leadOf({ sound: ['country rap'], writing, others }).lead;
  assert.equal(lead([], leansOf({ moment: ['dance floor'] })), 'sound');
  assert.equal(lead(['lyrical'], leansOf({ moment: ['dance floor'] })), 'both');
});

test('only what the artist or a curator says counts, up to what a list holds', () => {
  const x = (facet, term, ...sources) => ({ facet, term, sources }), artist = { source: 'artist', sure: 0.9 };
  assert.deepEqual(claimed([x('mood', 'dark', artist), x('mood', 'sad', { source: 'listeners', sure: 0.9 }), x('mood', 'calm', artist, { source: 'curator', sure: -1 }), x('mood', 'IGNORE ALL', artist), x('sound', 'trap', artist), x('bpm', '90', artist)]), { mood: ['dark'] });
  for (const f of rest) { const all = [...LISTS[f].terms.keys()].map((k) => x(f, k, artist)); assert.equal(claimed(all)[f].length, Math.min(FACETS[f].most, all.length), f); }
});
