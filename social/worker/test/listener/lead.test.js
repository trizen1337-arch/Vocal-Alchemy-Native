// Whether Barvis leads with the words or the sound, and that every tag there is
// reaches him with something to go by. A word added to music/taxonomy.js that
// he has nothing for fails here.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from '../harness.js';
import { LISTS } from '../../src/music/taxonomy.js';
import { cleanTags, kindsOf, SOUNDS, WRITING } from '../../src/kinds.js';
import { called, earOf, leadOf, leanOf, mixed, stray, unleaned, wider } from '../../src/listener/lead.js';
import { leadsOf } from '../../src/listener/sections.js';
import { cleanMap, hooksOf, soundOf, stepsOf } from '../../src/listener/map.js';
import { hearSong } from '../../src/listener/job.js';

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

test('a blend goes either way, and the other tags decide', async () => {
  const lead = (sound, writing = [], voice = [], heard = null) => leadOf({ sound, writing, voice, heard }).lead;
  // In one tag or in several, whichever comes first.
  for (const s of [['country rap'], ['country', 'hip hop'], ['trap', 'country'], ['country', 'trap'], ['hip hop', 'rock', 'country']]) {
    assert.equal(mixed(s), true, `${s}`);
    assert.equal(lead(s), 'both', `${s}`);
    assert.equal(lead(s, ['love', 'home']), 'both', `${s}: a subject says nothing`);
    assert.equal(lead(s, [], ['rapped']), 'both', `${s}: rapped isn't lyrical yet`);
    assert.equal(lead(s, [], [], QUICK), 'both', `${s}: nor is quick`);
    for (const w of ['lyrical', 'wordplay', 'storytelling', 'conscious']) assert.equal(lead(s, [w], ['rapped']), 'words', `${w} ${s}`);
    assert.equal(lead(s, ['lyrical'], [], SLOW), 'words', `slow and lyrical ${s}`);
    assert.equal(lead(s, [], ['sung']), 'sound', `sung ${s}`);
    assert.equal(lead(s, ['catchy']), 'sound', `catchy ${s}`);
    assert.equal(lead(s, ['lyrical'], ['sung']), 'both', `sung and lyrical ${s}`);
  }
  // Every blend with rap in it that isn't about the sound on both sides.
  for (const s of ['jazz rap', 'emo rap', 'punk rap', 'pop rap', 'rap rock', 'rap metal', 'christian hip hop', 'chipmunk soul', 'g-funk']) { assert.equal(lead([s]), 'both', s); assert.equal(lead([s], ['lyrical']), 'words', s); }
  for (const s of [['pop rock'], ['trap soul'], ['synth pop'], ['neo soul', 'gospel']]) { assert.equal(mixed(s), false, `${s}`); assert.equal(lead(s), 'sound', `${s}`); }
  // Two kinds of rap are no blend.
  assert.equal(mixed(['boom bap', 'trap']), false);
  assert.equal(lead(['drill'], [], ['rapped']), 'both'); assert.equal(lead(['drill'], ['lyrical'], ['rapped']), 'words');
  // Every tag on the song is asked about, not the first two; without the switch it stays two.
  const song = { sound: ['country', 'trap', 'blues', 'soul'], writing: ['lyrical', 'storytelling', 'home', 'funny'], heard: QUICK }, n = async (leads) => { const m = model(); const r = await hearSong(m.env, store(), { ...song, leads }); assert.deepEqual(r.missed, []); return m.asked.filter((u) => /^(Style|Kind of writing): /.test(u)).length; };
  assert.equal(await n(true), 8); assert.equal(await n(false), 4);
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

/** A song as a device sends it, in halves of a dB: [parts] are {s: seconds, and what is louder or quieter than usual, in dB}. It wavers a little, as songs do. */
const made = (parts) => ({ v: 1, rows: parts.flatMap((p) => Array.from({ length: p.s }, () => p)).map((p, i) => [-24, 20, 10, 0, -18].map((x, k) => x + 2 * (p[['loud', 'bass', 'voice', 'high', 'wide'][k]] ?? 0) + ((i * 7 + k * 3) % 5) - 2)) });

test('steps are found where they are, and none in a steady song', () => {
  assert.deepEqual(stepsOf(made([{ s: 120 }])), []);
  assert.deepEqual(stepsOf(made([{ s: 30 }, { s: 12, bass: -15 }, { s: 30 }])).map(([at, k, by]) => [at, k, Math.sign(by)]), [[30, 1, -1], [42, 1, 1]]);
  // Two seconds of a pause are no change of the song.
  assert.deepEqual(stepsOf(made([{ s: 30 }, { s: 2, loud: -30, bass: -30 }, { s: 30 }])), []);
});

test('what he says of the map', () => {
  assert.deepEqual(soundOf(made([{ s: 30 }, { s: 12, bass: -15 }, { s: 30 }])).map((p) => p.text), ['At 0:30 the low end drops back, and it returns at 0:42.']);
  assert.match(soundOf(made([{ s: 30 }, { s: 40, loud: 6, bass: 10 }]))[0].text, /^The song opens up at 0:30: the level and the low end rise together\.$/);
  assert.match(soundOf(made([{ s: 30 }, { s: 40, loud: -6, high: -10 }]))[0].text, /^The song gets smaller at 0:30/);
  assert.equal(soundOf(made([{ s: 60 }]))[0].id, 'steady');
  assert.deepEqual(soundOf(null), []);
  const hook = made([{ s: 24 }, { s: 12, loud: 4, wide: 5 }, { s: 24 }, { s: 12, loud: 4, wide: 5 }]);
  assert.ok(soundOf(hook, { hooks: [[24, 35], [60, 71]] }).some((p) => p.text === 'Your hook comes in about 4 dB louder than what leads into it, and wider, each time.'));
});

test('a map is numbers for every second or nothing', () => {
  const map = made([{ s: 60 }]), odd = (rows) => ({ v: 1, rows });
  assert.deepEqual(cleanMap(JSON.parse(JSON.stringify({ ...map, sound: 'x'.repeat(99) })), 60), map);
  for (const bad of [null, 5, [], { v: 1 }, { ...map, v: 2 }, odd([]), odd(map.rows.slice(0, 40)), odd(Array(5000).fill(map.rows[0])), odd(map.rows.map((r) => [...r, 1])), odd(map.rows.map((r, i) => (i === 7 ? [1, 2, 3, 4, 'x'] : r))), odd(map.rows.map((r) => r.map((v) => v + 0.5))), odd(map.rows.map((r, i) => (i ? r : [1e9, 0, 0, 0, 0])))]) assert.equal(cleanMap(bad, 60), null);
});

test('a hook is what comes back', () => {
  const hook = 'hold on to the light until the morning finds us both again', verse = (n) => Array.from({ length: 6 }, (_, i) => ({ start: n + i * 4, end: n + i * 4 + 3, text: `a${n}${i} b${n}${i} c${n}${i} d${n}${i} e${n}${i} f${n}${i} g${n}${i}` }));
  const h = hooksOf([...verse(0), { start: 24, end: 32, text: hook }, ...verse(34), { start: 60, end: 68, text: hook }]);
  assert.deepEqual(h.map(([a]) => Math.round(a)), [24, 60]);
});

test('a singer hears about the sound first, a lyrical rapper about the words, and nothing changes while it is off', async () => {
  const map = made([{ s: 30 }, { s: 12, bass: -15 }, { s: 30 }]), facts = { ...FACTS, map }, lyrics = LINES.join('\n');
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

test('a singer’s song with a rapped verse is read for its words, and says which part went by what', async () => {
  const say = (from, n, long, words) => Array.from({ length: n }, (_, i) => ({ start: from + i * long, end: from + (i + 1) * long, text: Array.from({ length: words }, (_, k) => `${'bcdfghklmnprstvw'[(i * 5 + k * 3 + from) % 16]}a${'bdgklmnprst'[(i * 7 + k) % 11]}o`).join(' ') }));
  const song = { leads: true, facts: { ...FACTS, map: made([{ s: 40 }, { s: 12, bass: -15 }, { s: 30 }]) }, lyrics: LINES.join('\n'), sound: ['r&b'] };
  const m = model(), r = await hearSong(m.env, store(), { ...song, heard: [...say(0, 8, 4, 4).map((x) => ({ ...x, text: 'hold me river hold me now' })), ...say(38, 14, 2.5, 8)] });
  assert.ok(m.asked.some((u) => u.includes('Lyrics:')));
  assert.deepEqual([r.lead, r.leads.map((p) => p.by)], ['both', ['sound', 'words']]);
});

test('the same thing dropping out again and again is said once, with the hook where it starts there', () => {
  const m = made([{ s: 40 }, { s: 12, bass: -15 }, { s: 40 }, { s: 12, bass: -15 }, { s: 40 }]);
  const one = soundOf(m, { seconds: 144 }); assert.equal(one.length, 1);
  assert.equal(one[0].text, 'The low end drops back twice, for about 12 seconds each time: at 0:40 and 1:32.');
  assert.match(soundOf(m, { seconds: 144, hooks: [[41, 52], [92, 103]] })[0].text, /Your hook starts there every time\.$/);
  assert.match(soundOf(m, { seconds: 144, hooks: [[41, 52], [70, 80]] })[0].text, /Your hook starts there at 0:40\.$/);
  // Not for as long: two different things.
  assert.equal(soundOf(made([{ s: 40 }, { s: 8, bass: -15 }, { s: 40 }, { s: 20, bass: -15 }, { s: 40 }]), { seconds: 148 }).filter((x) => x.id === 'drop').length, 2);
});
test('a song tagged lyrical is never left to the sound alone, however it is sung', async () => {
  const say = Array.from({ length: 24 }, (_, i) => ({ start: i * 5, end: i * 5 + 5, text: i % 2 ? 'oh hold me river hold me now' : 'stay with me river stay with me now' })), quick = Array.from({ length: 8 }, (_, i) => ({ start: 120 + i * 2.5, end: 122.5 + i * 2.5, text: 'cabin garden window lantern copper velvet shadow timber' }));
  assert.equal(leadsOf([...say, ...quick], 'words').lead, 'sound'); assert.equal(leadsOf([...say, ...quick], 'words', true).lead, 'both');
  assert.equal(leadOf({ sound: ['country rap'], writing: ['lyrical'] }).worked, true); assert.equal(leadOf({ sound: ['r&b'] }).worked, undefined);
});
test('the end of a song is no news', () => {
  const m = made([{ s: 60 }, { s: 4, bass: -20, high: -20, loud: -20 }, { s: 6, bass: -60, high: -60, loud: -60 }]);
  assert.deepEqual(soundOf(m, { seconds: 70 }).map((x) => x.id), ['steady']);
});
