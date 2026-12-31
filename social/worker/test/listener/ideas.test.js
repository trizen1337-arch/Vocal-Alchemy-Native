// What to try next (BARVIS_IDEAS). The songs here were made up for the tests.
import test from 'node:test';
import assert from 'node:assert/strict';
import { gradeRows, isIdea, leaveIt, soundIdea, sureRows } from '../../src/listener/ideas.js';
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

test('a line with a word lost in it still makes sense, a broken one doesn’t', () => {
  const rows = [seg(0, HOOK, -0.6), seg(5, 'my brother is calling the grimblox again', -0.6), seg(10, 'grimblox vunder tashko in the plorn', -0.6), seg(15, 'the light upon the floor', -1.2), seg(20, "I ain't gonna say y'all don't", -0.6)];
  assert.deepEqual(gradeRows(asLines(rows)), ['sense', 'sense', 'broken', 'broken', 'sense']);
  assert.equal(gradeRows(asLines([seg(0, "I ain't gonna say y'all don't", -0.2)]))[0], 'clear', 'what people say is no odd word');
});

test('an idea says what to do', () => {
  for (const t of ['Repeat “to my door” in the last hook.', 'In the last hook, repeat “to my door”.', 'After “a, b”, leave a gap.', 'End the song on “to my door”.']) assert.equal(isIdea(t), true, t);
  for (const t of ['Compare the two lines.', 'Leave it alone.', 'Repeat it and see whether it works.', 'The narrator repeats the line.', 'Leave the line as is.']) assert.equal(isIdea(t), false, t);
  for (const t of ['I want to die tonight', 'thinking about suicide', 'wanna be dead']) assert.equal(leaveIt(t), true, t);
  assert.equal(leaveIt("I ain't trying to die"), false);
});

const lyrics = readLyrics([...asLines(SONG).text.split('\n'), 'vunder tashko plorn in it'].join('\n')), grades = new Map([[1, 'clear'], [2, 'clear'], [3, 'sense'], [4, 'clear'], [5, 'sense'], [6, 'broken']]);
const reading = 'The narrator asks for something that cannot be carried, so the wish is bigger than the house.', means = 'the coffee was forgotten because the morning went wrong';
const said = (quote, line, idea, { more = [], means: m, reading: r = reading } = {}) => checkIdeas({ craft: 1, insights: [{ anchors: [{ line, quote }, ...more], means: m, reading: r, test: idea }] }, { lyrics, grades });

test('an idea on a line he heard clearly', () => {
  const r = said('carry the river back', 2, 'End the song on “to my door” and cut what follows, so people leave with the wish.');
  assert.deepEqual(r.tries, [{ line: 2, quote: 'to my door', say: 'End the song on “to my door” and cut what follows, so people leave with the wish.' }]);
  assert.equal(r.good[0].say, `${reading} That’s how I read it.`);
  for (const t of ['Cut “tea gone cold” so the hook comes sooner for people.', 'Cut “vunder tashko” so the hook comes sooner for people.', 'Repeat it louder, because your flow is rushed there.', 'Compare “to my door” with the first line of the song.']) assert.equal(said('carry the river back', 2, t).tries.length, 0, t);
  assert.equal(said('carry the river back', 2, null, { more: [{ line: 4, quote: 'back to my door' }] }).good.length, 0, 'the same line twice is no development');
  assert.deepEqual(['The wish sounds like something the narrator has said before.', 'Your voice sounds like something the narrator has said before.'].map((x) => said('carry the river back', 2, null, { reading: x }).good.length), [1, 0]);
});

test('a line he isn’t sure of counts by what it is trying to say, and he says how he took it', () => {
  const idea = 'Repeat “coffee gone cold” at the end, so the morning comes back.', r = said('coffee gone cold', 3, idea, { means });
  assert.equal(r.good[0].say, `What I took from it: ${means}. ${reading}`);
  assert.deepEqual(r.tries, [{ line: 3, quote: 'coffee gone cold', say: `${idea} I may have a word of that line wrong.` }]);
  for (const m of [null, undefined, '', 'Your flow is rushed in this part of the song.']) assert.equal(said('coffee gone cold', 3, idea, { means: m }).good.length, 0, 'he can’t say what it means, so it isn’t used');
  assert.equal(said('vunder tashko', 6, idea, { means }).good.length, 0, 'a broken line never counts');
  const twice = readLyrics('carry the river back to my door\ncarry the river back to my floor\nthe worst part is how quiet it is\nand the lamp was on the whole time'), g = new Map([[1, 'clear'], [2, 'sense'], [3, 'clear'], [4, 'sense']]);
  const of = (line, quote, r) => checkIdeas({ craft: 1, insights: [{ anchors: [{ line, quote }], means: 'the river has come all the way into the house', reading: r }] }, { lyrics: twice, grades: g }).good.length;
  assert.deepEqual([of(1, 'back to my door', reading), of(2, 'back to my floor', reading), of(4, 'the lamp was on', reading)], [1, 0, 1], 'nearly a line that is there already: misheard, not changed');
  const short = readLyrics('do not call my phone\nleave my life\nleave my name\nand the lamp was on the whole time'), sg = new Map([1, 2, 3, 4].map((n) => [n, 'sense']));
  assert.equal(checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 2, quote: 'leave my life' }], means: 'the narrator wants to be left alone for good', reading }] }, { lyrics: short, grades: sg }).good.length, 1, 'of a few words, one that changes is as likely meant');
  assert.deepEqual([of(3, 'how quiet it is', 'Naming quiet as the worst part turns the fear inward, and people hear it as a dare.'), of(3, 'how quiet it is', 'This is all trash and pathetic, and that is that for now.')], [1, 0]);
  const typed = checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 3, quote: 'coffee gone cold' }], reading, test: idea }] }, { lyrics });
  assert.equal(typed.tries[0].say, idea, 'typed lines are what they are');
});

test('the model’s best idea goes first, it ends in one place, and nothing is cut after the last line', () => {
  const tries = (a, b) => checkIdeas({ craft: 1, insights: [[2, 'carry the river back', a], [3, 'coffee gone cold', b]].map(([line, quote, test]) => ({ anchors: [{ line, quote }], reading: `${reading.slice(0, -1)}, as “${quote}” has it.`, test })) }, { lyrics: readLyrics(asLines(SONG).text) }).tries.map((t) => [t.quote, t.say]);
  const again = 'Repeat “to my door” in the last hook, so it stays with people.', gap = 'Leave a gap after “coffee gone cold” so the morning sits there.';
  assert.deepEqual(tries(again, gap), [['to my door', again]]);
  assert.deepEqual(tries('Cut everything after “calling the grimblox again” and end the song there, on the phone.', gap), [['coffee gone cold', gap]]);
  assert.deepEqual(tries('Cut the lines after “on the window sill” and end that verse on “to my door” so the wish is the last thing heard.', gap), [['to my door', 'End that verse on “to my door” so the wish is the last thing heard.']]);
});

test('no idea makes more of a line about wanting to die', () => {
  const l = readLyrics('some nights I want to die\nthen the kettle sings to me\nand the morning takes its time\nwith the light upon the floor');
  const r = checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 1, quote: 'some nights I want to die' }], reading, test: 'Repeat “some nights I want to die” in the last hook, so it stays with people.' }] }, { lyrics: l });
  assert.deepEqual([r.good.length, r.tries.length], [1, 0]);
  assert.equal(checkIdeas({ craft: 1, insights: [{ anchors: [{ line: 2, quote: 'the kettle sings' }], reading, test: 'End on “some nights I want to die” so it stays with people.' }] }, { lyrics: l }).tries.length, 0);
});

test('the model is told which lines to stand on, and nothing changes while it is off', () => {
  const style = { name: 'folk' }, on = askWords({ style, goal: '', lyrics, typed: false, ideas: true, grades })[1].content, off = askWords({ style, goal: '', lyrics, typed: false })[1].content;
  assert.match(on, /\n2\. \* carry the river/); assert.match(on, /\n3\. coffee gone/); assert.match(on, /\n6\. \? vunder/); assert.match(on, /"means":/); assert.match(on, /Every insight carries its own test/);
  assert.match(off, /No edits, section claims/); assert.doesNotMatch(off, /\* carry|friend in the studio|"means"/);
  assert.doesNotMatch(askWords({ style, goal: '', lyrics, ideas: true })[1].content, /"means"|A machine heard/);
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
  const few = env(idea); await hearSong(few, styles, { sound: ['folk'], writing: ['personal'], heard: SONG.map((s) => ({ ...s, start: s.start / 10, end: s.end / 10, sure: -1.2 })), ideas: true });
  assert.match(few.asked.at(-1), /No edits, section claims/, 'too little he could make out: he keeps to what he did before');
});
