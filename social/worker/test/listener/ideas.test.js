// What to try next (BARVIS_IDEAS). The songs here were made up for the tests.
import test from 'node:test';
import assert from 'node:assert/strict';
import { isIdea, leaveIt, soundIdea, sureRows } from '../../src/listener/ideas.js';
import { asLines } from '../../src/listener/heard.js';
import { readLyrics } from '../../src/listener/words.js';
import { checkIdeas } from '../../src/listener/craft.js';
import { askWords } from '../../src/listener/words-ask.js';
import { hearSong } from '../../src/listener/job.js';

const seg = (start, text, sure) => ({ start, end: start + 4, text, ...(sure !== undefined && { sure }) });
const HOOK = 'carry the river back to my door';
const SONG = [seg(0, 'morning came in with a bill to pay', -0.2), seg(5, HOOK, -0.9), seg(10, 'coffee gone cold on the window sill', -0.9), seg(40, HOOK, -0.9), seg(46, 'my brother is calling the grimblox again', -0.2)];

test('he trusts a line that comes back, and one the recognizer was sure of', () => {
  assert.deepEqual(sureRows(asLines(SONG)), [true, true, false, true, false], 'the last has a word that is none');
  const circles = [seg(0, HOOK), seg(4, HOOK), seg(8, HOOK)];
  assert.deepEqual(sureRows(asLines(circles)), [false, false, false], 'the same words right after each other may be the recognizer going in circles');
  assert.deepEqual(sureRows(asLines(SONG.map(({ sure, ...s }) => s))), [false, true, false, true, false], 'a transcript from before has no certainty in it');
});

test('an idea says what to do', () => {
  for (const t of ['Repeat “to my door” in the last hook.', 'In the last hook, repeat “to my door”.', 'After “a, b”, leave a gap.', 'End the song on “to my door”.']) assert.equal(isIdea(t), true, t);
  for (const t of ['Compare the two lines.', 'Leave it alone.', 'Repeat it and see whether it works.', 'The narrator repeats the line.', 'Leave the line as is.']) assert.equal(isIdea(t), false, t);
  for (const t of ['I want to die tonight', 'thinking about suicide', 'wanna be dead']) assert.equal(leaveIt(t), true, t);
  assert.equal(leaveIt("I ain't trying to die"), false);
});

const lyrics = readLyrics(asLines(SONG).text), sure = new Set([1, 2, 4]);
const reading = 'The narrator asks for something that cannot be carried, so the wish is bigger than the house.';
const said = (quote, line, idea, more = []) => checkIdeas({ craft: 1, insights: [{ anchors: [{ line, quote }, ...more], reading, test: idea }] }, { lyrics, sure });

test('an idea stands on lines he heard clearly', () => {
  const r = said('carry the river back', 2, 'End the song on “to my door” and cut what follows, so people leave with the wish.');
  assert.deepEqual(r.tries, [{ line: 2, quote: 'to my door', say: 'End the song on “to my door” and cut what follows, so people leave with the wish.' }]);
  assert.equal(r.good[0].say, `${reading} That’s how I read it.`);
  assert.equal(said('coffee gone cold', 3, 'Repeat “coffee gone cold” at the end, so the morning comes back.').tries.length, 0);
  assert.match(said('coffee gone cold', 3, null).good[0].say, /^If I heard those words right: /);
  assert.equal(said('carry the river back', 2, 'Cut “coffee gone cold” so the hook comes sooner for people.').tries.length, 0, 'it quotes a line he isn’t sure of');
  assert.equal(said('carry the river back', 2, 'Cut “tea gone cold” so the hook comes sooner for people.').tries.length, 0, 'it quotes what isn’t there');
  assert.equal(said('carry the river back', 2, 'Repeat it louder, because your flow is rushed there.').tries.length, 0, 'it speaks of the sound');
  assert.equal(said('carry the river back', 2, 'Compare “to my door” with the first line of the song.').tries.length, 0);
  assert.equal(said('carry the river back', 2, null, [{ line: 4, quote: 'back to my door' }]).good.length, 0, 'the same line twice is no development');
  const plea = (r) => checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 2, quote: 'carry the river back' }], reading: r }] }, { lyrics, sure }).good.length;
  assert.deepEqual(['The wish sounds like something the narrator has said before.', 'Your voice sounds like something the narrator has said before.'].map(plea), [1, 0]);
  const typed = checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 3, quote: 'coffee gone cold' }], reading, test: 'Repeat “coffee gone cold” at the end, so the morning comes back.' }] }, { lyrics });
  assert.equal(typed.tries.length, 1, 'typed lines can all be trusted');
});

test('no idea makes more of a line about wanting to die', () => {
  const l = readLyrics('some nights I want to die\nthen the kettle sings to me\nand the morning takes its time\nwith the light upon the floor');
  const r = checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 1, quote: 'some nights I want to die' }], reading, test: 'Repeat “some nights I want to die” in the last hook, so it stays with people.' }] }, { lyrics: l });
  assert.deepEqual([r.good.length, r.tries.length], [1, 0]);
  assert.equal(checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 2, quote: 'the kettle sings' }], reading, test: 'End on “some nights I want to die” so it stays with people.' }] }, { lyrics: l }).tries.length, 0);
});

test('the model is told which lines to stand on, and nothing changes while it is off', () => {
  const style = { name: 'folk' }, on = askWords({ style, goal: '', lyrics, typed: false, ideas: true, sure })[1].content, off = askWords({ style, goal: '', lyrics, typed: false })[1].content;
  assert.match(on, /\n2\. \* carry the river/); assert.match(on, /\n3\. coffee gone/); assert.match(on, /Every insight carries its own test/);
  assert.match(off, /No edits, section claims/); assert.doesNotMatch(off, /\* carry|friend in the studio/);
});

test('an idea for the sound is about something he named', () => {
  assert.equal(soundIdea([]), null);
  assert.match(soundIdea([{ id: 'drop', at: 60, back: 72 }]).text, /^Leave one word or ad-lib on its own right before 1:12/);
  assert.doesNotMatch(soundIdea([{ id: 'drops', at: 60 }], { voice: false }).text, /voice/);
  assert.equal(soundIdea([{ id: 'steady', at: null }], { meant: ['repeats'] }), null, 'it stays the same on purpose');
  for (const id of ['hook_same', 'hook_down', 'drops', 'drop', 'thin', 'lift', 'hook_up', 'steady']) for (const voice of [true, false]) assert.doesNotMatch(soundIdea([{ id, at: 9, back: 20 }], { voice }).text, /undefined|NaN/);
});

const env = (idea) => { const asked = [], stmt = { bind: () => stmt, run: async () => ({ meta: { changes: 1 } }), first: async () => null, all: async () => ({ results: [] }) };
  return { asked, DB: { prepare: () => stmt }, AI: { run: async (m, i) => { asked.push(i.messages[1].content); return { response: JSON.stringify({ craft: 1, insights: [{ anchors: [{ line: 2, quote: 'carry the river back' }], reading, test: idea }] }) }; } } }; };
const styles = { get: async () => ({ name: 'folk', known: 'yes', takes: {}, cares: [] }), put: async () => {} };

test('a whole song: what to try stands under "Worth a look", with its time', async () => {
  const idea = 'End the song on “to my door” and cut what follows, so people leave with the wish.';
  const on = await hearSong(env(idea), styles, { sound: ['folk'], writing: ['personal'], heard: SONG, ideas: true });
  assert.deepEqual(on.fix.map((p) => [p.id, p.quote, p.at, p.text]), [['idea', 'to my door', 5, idea]]);
  const off = await hearSong(env(idea), styles, { sound: ['folk'], writing: ['personal'], heard: SONG });
  assert.deepEqual([off.fix.length, JSON.stringify(off).includes('End the song')], [0, false]);
  const few = env(idea); await hearSong(few, styles, { sound: ['folk'], writing: ['personal'], heard: SONG.filter((s) => s.start !== 40).map((s) => ({ ...s, sure: -0.9 })), ideas: true });
  assert.match(few.asked.at(-1), /No edits, section claims/, 'too little he is sure of: he keeps to what he did before');
});
