import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from '../harness.js';
import { MEASURED } from './cases.js';
import { checkCraft, phrasingDetail, rhymeDetail } from '../../src/listener/craft.js';
import { hearSong, readSong } from '../../src/listener/job.js';
import { asText, deepAsText, instrumentalFull } from '../../src/listener/listen.js';
import { readLyrics } from '../../src/listener/words.js';
import { askDeep, askWords } from '../../src/listener/words-ask.js';

const PHILOSOPHY = `I keep the moon in the drawer with my unpaid bills
the tide comes in every time I open it
I call it interest when the water climbs the walls
the house remembers what the ledger will forget

I set the drawer out on the street before the rain
the tide comes in but it can reach no higher
the people take the paper and they leave the wood
I keep the stain where you would hang a family picture`;
const RHYMES = `I fold the cold and put it by the lantern light
the river takes the names and sends them to the shore
the letters stay awake beside the kitchen night
I draw another circle round the old front door`;
const identity = { line: 3, quote: 'I call it interest' };
const debt = {
  anchors: [identity, { line: 2, quote: 'the tide comes in' }],
  reading: 'Interest names both the debt and the attention paid to its rise. The tide gives the cost a physical height as the drawer opens',
  test: 'Replace interest in a copy with a plain word for debt and compare whether the second meaning still has room',
};
const stain = {
  anchors: [{ line: 8, quote: 'I keep the stain' }],
  reading: 'The stain takes the place of a family portrait, making a trace of damage serve as the thing the narrator chooses to remember',
  test: 'Try ending on the stain in one copy and on the portrait in another. Compare which version leaves memory unresolved',
};
const arc = {
  anchors: [{ line: 1, quote: 'the moon in the drawer' }, { line: 5, quote: 'the drawer out on the street' }],
  reading: 'The drawer starts as a private place for debt and becomes an object other people can handle. That moves the burden from concealment into public view',
};
const reply = (insights = [], relationship) => ({ craft: 1, insights, ...(relationship ? { arc: relationship } : {}) });
const facts = MEASURED.kitchen.facts;
const styles = { get: async (name) => ({ name: name.split(':')[1], known: 'yes', cares: [], takes: {} }) };
const provider = (result) => {
  const calls = [];
  const w = world({ AI: { run: async (model, input) => { calls.push({ model, input }); return { response: JSON.stringify(input.messages[1].content.startsWith("The artist's line") ? { meant: [] } : result) }; } } });
  return { calls, env: w.env };
};

test('philosophical lyrics support specific double readings and reversible experiments', async () => {
  const { env, calls } = provider(reply([debt]));
  const note = await hearSong(env, styles, { lyrics: PHILOSOPHY, sound: ['art folk'], goal: 'Keep both readings alive', facts });
  assert.equal(calls.length, 2, 'one existing intent call and one lyric call');
  assert.equal(calls.filter((c) => c.input.messages[1].content.includes('{"craft":1')).length, 1);
  assert.equal(note.good[0].quote, identity.quote);
  assert.match(note.good[0].text, /attention paid to its rise.*physical height/);
  assert.match(note.good[0].text, /Replace interest in a copy.*stated aim/);
  assert.equal(note.about, null);
  assert.equal(note.fix.length, 0);
});

test('a full review adds cross-section relationships, two prioritized options and measured evidence', async () => {
  const short = provider(reply([debt]));
  const full = provider(reply([debt, stain], arc));
  const track = { lyrics: PHILOSOPHY, sound: ['spoken word'], facts };
  const [brief, deep] = await Promise.all([hearSong(short.env, styles, track), readSong(full.env, styles, track)]);
  assert.equal(short.calls.length, 1);
  assert.equal(full.calls.length, 1);
  assert.match(deep.path, /moon in the drawer.*out on the street.*public view/);
  assert.deepEqual(deep.parts.map((p) => p.best?.quote), ['I call it interest', 'I keep the stain']);
  assert.match(deep.next, /Start with.*Replace interest.*Then, if useful.*ending on the stain/);
  assert.ok(deep.numbers.some((s) => s.includes('LUFS')));
  assert.doesNotMatch(asText(brief), /public view|ending on the stain/);
  assert.doesNotMatch(deepAsText(deep), /Spotify|I felt|listeners will/);
});

test('rhyme and phrasing examples separate written construction from performance', () => {
  assert.match(rhymeDetail(readLyrics(RHYMES).lines), /“fold” and “cold”.*line 1/);
  assert.match(rhymeDetail(readLyrics('I sit under the light\nwe walk down to the shore\nI keep a lamp all night\nwe close the heavy door').lines), /alternate.*“light”.*“night”.*“shore”.*“door”/);
  const lyric = readLyrics('I look down\nthe people in the hallway carry water past the kitchen window again');
  assert.match(phrasingDetail(lyric.lines), /On the page.*syllables.*pause/);
});

test('freestyle and partial lyrics keep transcript readings tentative and suppress edit advice', async () => {
  const { env, calls } = provider(reply([{ ...debt, anchors: [identity] }]));
  const recognized = PHILOSOPHY.split('\n').filter(Boolean).map((text, i) => ({ text, start: i * 2, end: i * 2 + 1 }));
  const note = await hearSong(env, styles, { lyrics: 'the tide comes in', heard: recognized, sound: ['freestyle'] });
  assert.equal(calls.length, 1);
  assert.equal(note.good[0].line, null);
  assert.equal(note.good[0].at, 4);
  assert.match(note.good[0].text, /If I heard those words right/);
  assert.doesNotMatch(note.good[0].text, /Replace interest/);
  assert.match(note.unsure.join(' '), /supplied fragment.*provisional/);
  assert.equal(note.fix.length, 0);
});

test('collaboration retains missing-lyric detection and reads only the supplied sections', async () => {
  const own = PHILOSOPHY.split('\n').filter(Boolean);
  const guest = ['someone carried candles beneath the copper bridge',
    'echoes tangled softly between empty market windows',
    'pigeons scattered rapidly beyond creaking wooden gates',
    'shadows stretched sideways across painted pavement signs',
    'every window reflected another locked cellar doorway',
    'boats drifted slowly toward unfamiliar distant harbor lights',
    'someone folded letters inside borrowed velvet coats'];
  const heard = [...own.slice(0, 4), ...guest, ...own.slice(4)].map((text, i) => ({ text, start: i * 3, end: i * 3 + 2 }));
  const { env } = provider(reply([debt, stain], arc));
  const song = { lyrics: PHILOSOPHY, heard, sound: ['alternative'] };
  const [short, full] = await Promise.all([hearSong(env, styles, song), readSong(env, styles, song)]);
  assert.match(short.unsure.join(' '), /words that aren’t in the lyrics you typed/);
  assert.match(full.path, /outside the supplied text/);
  assert.doesNotMatch(full.path, /guest sang|performer|candles/);
});

test('deliberately unconventional instrumental production gets optional arrangement and stereo checks', () => {
  const note = instrumentalFull({ ...facts, silentStart: 3, silentEnd: 5, gaps: [[20, 23]], corr: -0.25 }, {
    sound: ['experimental ambient'], writing: [],
  });
  assert.deepEqual(note.parts.map((p) => p.name), ['intro', 'break', 'outro']);
  assert.match(note.parts[1].does, /0:20 to 0:23.*Shorten the pause in a copy/);
  assert.match(note.next, /negatively correlated.*matched level/);
  assert.doesNotMatch(deepAsText(note), /missing hook|too long|wrong tempo|limiter/);
});

test('silence or insufficient evidence means no invented feedback or inference', async () => {
  const { env, calls } = provider(reply());
  const note = await hearSong(env, styles, { lyrics: '', heard: [], sound: ['ambient'] });
  assert.equal(calls.length, 0);
  assert.deepEqual(note.good, []);
  assert.deepEqual(note.fix, []);
  assert.match(note.unsure.join(' '), /no words|available evidence/);
});

test('unverified anchors, impossible diagnoses, repeated points and generic edits are screened', () => {
  const invalid = [
    { ...debt, anchors: [{ line: 2, quote: identity.quote }] },
    { ...debt, anchors: [{ line: 3, quote: 'call it inter' }] },
    { ...debt, reading: 'The compressor makes the louder phrases surge through the mix' },
    { ...debt, reading: 'Every listener will understand how the tide creates tension' },
    { ...debt, reading: 'You clearly wanted the drawer to reveal your childhood' },
  ];
  const lyrics = readLyrics(PHILOSOPHY);
  const check = checkCraft(reply([...invalid, { ...debt, test: 'Try to add more imagery to the lyrics' }, debt]), { lyrics });
  assert.equal(check.good.length, 1);
  assert.equal(check.good[0].quote, identity.quote);
  assert.doesNotMatch(check.good[0].say, /imagery|compressor|Every listener/);
  assert.deepEqual(check.weak, []);
});

for (const [style, goal, reading] of [
  ['country', 'Use plain words and one focused exercise', 'The stain stands in for a family picture and keeps the memory tied to the room'],
  ['avant-garde hip hop', 'Discuss extended metaphor at an advanced level', 'The stain replaces inherited portraiture with an index of damage, leaving the domestic scene unresolved'],
  ['soul', 'Keep it spare and leave the ending open', 'The portrait is absent but the stain stays, so the ending can leave the listener with a trace rather than an answer'],
]) {
  test(`explicit preferences and genre are supplied for ${style} without assumed expertise`, async () => {
    const { env, calls } = provider(reply([{ ...stain, reading, test: undefined }]));
    const note = await hearSong(env, styles, { lyrics: PHILOSOPHY, goal, sound: [style] });
    assert.equal(note.wentBy, style);
    assert.ok(note.good[0].text.includes(reading));
    assert.ok(calls.some(({ input }) => input.messages[1].content.includes(goal)));
    assert.ok(calls.every(({ input }) => !input.messages[0].content.includes('beginner artist')));
    assert.equal(note.fix.length, 0);
  });
}

test('a deliberate empty reading avoids filler and a full review requires substantive evidence', async () => {
  const { env } = provider(reply());
  const note = await hearSong(env, styles, { lyrics: 'we are here\nwe are close\nwe are waiting\nwe are still', sound: ['folk'] });
  assert.deepEqual(note.fix, []);
  assert.deepEqual(note.good, []);
  const full = await readSong(env, styles, { lyrics: 'we are here\nwe are close\nwe are waiting\nwe are still', sound: ['folk'], facts });
  assert.equal(full, null, 'a lyric full read needs more than a set of export numbers');
});

test('what the live model really writes still reaches the artist: many quotes, essays, a sentence where the 1 belongs', async () => {
  const essay = `${debt.reading.replace(/\.?$/, '.')} ${'The later lines return to the same object and give it another weight without settling which reading holds. '.repeat(5)}`;
  const many = { ...debt, anchors: [...debt.anchors, { line: 1, quote: 'the moon in the drawer' }, { line: 5, quote: 'the drawer out on the street' }], reading: essay };
  const { env } = provider({ craft: 'The lyric builds its argument by turning an object over.', insights: [many] });
  const note = await hearSong(env, styles, { lyrics: PHILOSOPHY, sound: ['art folk'], facts });
  assert.equal(note.good[0].id, 'words');
  assert.equal(note.missed.length, 0);
  assert.ok(note.good[0].text.includes(debt.reading.split('. ')[0]));
  assert.ok(note.good[0].text.length < 700, 'an essay is cut at a sentence');
  const wrong = provider(reply([{ ...many, anchors: [...many.anchors, { line: 2, quote: 'words nobody wrote' }] }]));
  assert.ok(!(await hearSong(wrong.env, styles, { lyrics: PHILOSOPHY, sound: ['art folk'], facts })).good.some((p) => p.id === 'words'), 'one made-up quote still drops the insight');
});

test('both lyric prompts name the limits that the check holds answers to', () => {
  const lyrics = readLyrics(PHILOSOPHY), style = { name: 'folk' };
  for (const m of [askWords({ style, goal: '', lyrics }), askDeep({ style, goal: '', lyrics })]) assert.match(m[1].content, /at most 40 words[\s\S]*Write no digits/);
});
