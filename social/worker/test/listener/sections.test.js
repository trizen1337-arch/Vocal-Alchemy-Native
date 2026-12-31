// A song's parts: sung, rapped or both, each judged by what it is.
import test from 'node:test';
import assert from 'node:assert/strict';
import { sectionsOf, leadIn, leadsOf, partAt, wordsAt } from '../../src/listener/sections.js';
import { listen } from '../../src/listener/listen.js';
import { slips } from '../../src/listener/found.js';

const VOCAB = 'river mountain signal paper window copper lantern harbor thunder velvet marble winter silver garden ladder ocean ember shadow timber falcon needle candle meadow canyon'.split(' ');
let at = 7; const next = () => { at ^= at << 13; at ^= at >>> 17; at ^= at << 5; return VOCAB[(at >>> 0) % VOCAB.length]; };
/** [n] lines of [long] seconds with [words] words each. [again] is a line that keeps coming back. */
const lines = (from, n, long, words, again = null) => Array.from({ length: n }, (_, i) => ({ start: from + i * long, end: from + (i + 1) * long, text: again || Array.from({ length: words }, next).join(' ') }));
// Two syllables a word: 7 words in 2.5 seconds is 5.6 a second, 5 in 4 seconds 2.5.
const rap = (from, n = 14) => lines(from, n, 2.5, 7), hook = (from) => lines(from, 5, 4, 0, 'hold me river hold me now');
const song = () => [...rap(10), ...hook(45), ...rap(65), ...hook(100)];

test('a rapped song with a sung hook comes apart where it changes', () => {
  const p = sectionsOf(song());
  assert.deepEqual(p.map((x) => x.how), ['rapped', 'sung', 'rapped', 'sung']);
  for (const [i, t] of [10, 45, 65, 100].entries()) assert.ok(Math.abs(p[i].from - t) <= 4, `${p[i].from} for ${t}`);
  assert.ok(p.every((x, i) => !i || x.from === p[i - 1].to));
});
test('it does not hang on which words they are', () => { for (let i = 0; i < 200; i++) assert.deepEqual(sectionsOf(song()).map((x) => x.how), ['rapped', 'sung', 'rapped', 'sung'], `round ${i}`); });
test('a song that is one thing stays one part, and next to nothing heard gives none', () => {
  assert.equal(sectionsOf(rap(5, 40)).length, 1);
  for (const x of [null, [], rap(5, 2), [{ start: 5, end: 5, text: 'a b c' }], [{ start: 1, end: 9, text: 'Thank you.' }]]) assert.deepEqual(sectionsOf(x), []);
});
test('never more than eight parts, none shorter than ten seconds', () => {
  const s = []; for (let i = 0; i < 12; i++) s.push(...(i % 2 ? lines(i * 20, 5, 4, 5) : lines(i * 20, 8, 2.5, 7)));
  const p = sectionsOf(s);
  assert.ok(p.length <= 8 && p.length > 1, String(p.length));
  assert.ok(p.every((x) => x.to - x.from >= 10));
});
test('a few words held long are sung, and an outro nobody said is left out', () => {
  const p = sectionsOf([...rap(10), { start: 60, end: 75, text: 'no more no more' }, { start: 90, end: 94, text: 'Thank you.' }]);
  assert.equal(p.at(-1).how, 'sung'); assert.ok(p.at(-1).to <= 75);
});
test('the tags are where it starts, and what is heard moves it', () => {
  const part = (how, sure = true) => ({ how, sure });
  assert.equal(leadIn(part('sung'), 'words'), 'sound'); assert.equal(leadIn(part('rapped'), 'sound'), 'words');
  assert.equal(leadIn(part('sung', false), 'words'), 'both'); assert.equal(leadIn(part('rapped', false), 'sound'), 'both');
  assert.equal(leadIn(part('both', false), 'words'), 'both'); assert.equal(leadIn(part('both', false), 'both'), 'both');
  // A singer's song isn't read for its words because the ear couldn't tell.
  assert.equal(leadIn(part('both', false), 'sound'), 'sound');
  for (const l of ['words', 'sound', 'both']) assert.equal(leadIn(part(null, false), l), l);
});
test('parts that agree make one lead, parts that don’t make both, and no parts leave it alone', () => {
  assert.equal(leadsOf(rap(5, 30), 'words').lead, 'words'); assert.equal(leadsOf(song(), 'words').lead, 'words', 'two short hooks don’t make it a singer’s song');
  assert.equal(leadsOf([...hook(5), ...hook(25), ...rap(50, 20)], 'words').lead, 'both'); assert.equal(leadsOf([...hook(5), ...hook(25), ...hook(45), ...rap(70, 8)], 'both').lead, 'sound');
  for (const l of ['words', 'sound', 'both']) assert.equal(leadsOf(rap(5, 30), l).lead, l);
  assert.deepEqual(leadsOf(null, 'sound'), { parts: [], lead: 'sound' });
  const { parts } = leadsOf(song(), 'words');
  assert.equal(partAt(parts, 50).how, 'sung'); assert.equal(partAt(parts, 2), null); assert.equal(partAt(parts, null), null);
});
test('in a sung part the words come last, in a rapped one the sound does', () => {
  const { parts, lead } = leadsOf(song(), 'words');
  const style = { name: 'hip hop', takes: {}, meant: [], unknown: [] }, heard = { at: { 1: 50, 2: 20 }, words: 90 };
  const words = { good: [{ line: 1, quote: 'hold me', say: 'about the hook' }, { line: 2, quote: 'copper', say: 'about the verse' }], weak: [], details: [], craft: true };
  const r = listen({ facts: null, lyrics: { lines: [{ n: 1, text: 'x' }, { n: 2, text: 'y' }], english: true }, heard, words, style, lead: { lead, parts }, segments: song() });
  assert.deepEqual(r.good.map((g) => g.text), ['about the verse', 'about the hook']);
  assert.equal(r.leads.length, 4); assert.equal(r.leads[1].by, 'sound');
  assert.equal(listen({ facts: null, lyrics: null, heard, words, style, lead: null }).leads, undefined);
});
test('it says what the words do where the sound changes, and only then', () => {
  const s = [...rap(10), ...rap(60)]; // words until 45, and again from 60
  assert.equal(wordsAt(s, 10.5), 'in'); assert.equal(wordsAt(s, 59), 'back'); assert.equal(wordsAt(s, 46), 'stop');
  for (const t of [0, 30, 52, 80, 200]) assert.equal(wordsAt(s, t), null); assert.equal(wordsAt(null, 5), null);
});
test('typed words that somebody else’s verse stands in for are no lost voice, and a lost one points at its time', () => {
  const f = { seconds: 180, lufs: -10, peakDb: -1, spread: 6, silentStart: 0, silentEnd: 0, endDb: -40, sideDb: -10, corr: 1, leftRight: 0, bands: [-5, -6, -8, -9, -14, -16, -20], gaps: [], clipped: [] }, dip = { from: 27, to: 30, share: 0.3, rest: 0.8 };
  assert.deepEqual(slips(f, { dip, at: { 27: 71 }, untyped: { from: 64, to: 139 } }), []);
  assert.equal(slips(f, { dip, at: { 27: 71 }, untyped: { from: 100, to: 139 } })[0].at, 71);
  const r = listen({ facts: f, lyrics: null, heard: { dip, at: { 27: 71 }, words: 90 }, words: { good: [], weak: [], details: [], craft: true }, style: { name: 'x', takes: {}, meant: [], unknown: [] } });
  assert.equal(r.fix[0].at, 71);
});
