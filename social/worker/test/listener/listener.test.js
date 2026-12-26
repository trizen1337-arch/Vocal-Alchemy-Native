import test from 'node:test';
import assert from 'node:assert/strict';
import { hear } from './show.js';
import { CASES, WROTE, MEASURED, styleOf, lyricsOf, yard } from './cases.js';
import { readLyrics, rhymes, wordsIn } from '../../src/listener/words.js';
import { compare } from '../../src/listener/heard.js';
import { find } from '../../src/listener/found.js';
import { check } from '../../src/listener/check.js';
import { yardstick, readStyle } from '../../src/listener/style.js';
import { hearSong } from '../../src/listener/job.js';
import { asText } from '../../src/listener/listen.js';

const ids = (xs) => xs.map((x) => x.id);

test('the clean songs get no fault of the sound, the faulty one gets them all', () => {
  for (const n of ['kitchen conscious', 'two-step club rap', 'grind clean', 'county country', 'told to']) {
    const r = hear(n);
    assert.deepEqual(ids(r.fix).filter((x) => !['cliche', 'unclear', 'vague', 'loose_end'].includes(x)), [], n);
    assert.equal(r.ask, null, n);
  }
  const bad = hear('grind with faults');
  assert.ok(ids(bad.fix).includes('silent_start') && ids(bad.fix).includes('dip'));
  assert.equal(bad.ask.id, 'distorted');
});

test('the same song under two styles', () => {
  assert.ok(ids(hear('slow glass shoegaze').good).includes('buried_voice'));
  assert.ok(ids(hear('slow glass as pop punk').fix).includes('buried_voice'));
  assert.ok(ids(hear('garage punk').good).includes('distorted'));
  assert.ok(ids(hear('garage as arena rock').fix).includes('short'));
  // A club song that is simple on purpose isn't marked down for it; tagged conscious it is, for the right reason.
  assert.deepEqual(hear('two-step club rap').fix, []);
  assert.deepEqual(ids(hear('two-step as conscious').fix), ['vague']);
  assert.match(hear('two-step as conscious').other, /change the tag/);
  assert.equal(hear('two-step club rap').other, null);
});

test('what the artist meant is never a fault', () => {
  const r = hear('slow glass pop punk, meant', ['buried_voice']);
  assert.ok(!ids(r.fix).includes('buried_voice'));
  assert.ok(r.good.find((g) => g.id === 'buried_voice').meant);
});

test('nothing is shown that is not in the song', () => {
  for (const [n, c] of Object.entries(CASES)) {
    const r = hear(n), lyrics = readLyrics(lyricsOf(c)), all = wordsIn(lyricsOf(c).replace(/\n/g, ' ')).join(' ');
    for (const p of [...r.good, ...r.fix].filter((x) => x.quote)) {
      assert.ok(all.includes(wordsIn(p.quote).join(' ')), p.quote);
      assert.ok(lyrics.lines[p.line - 1], `${n}: ${p.quote}`);
    }
    assert.doesNotMatch(asText(r), /undefined|NaN|null|I felt|chills/);
  }
});

test('what a model gets wrong is dropped', () => {
  const c = CASES['kitchen conscious'], lyrics = readLyrics(lyricsOf(c)), style = yard(c);
  const one = (p, side = 'strong') => check({ [side]: [{ line: 11, quote: 'a story is a coat for when it\'s hurting', why: 'A plain image that turns advice into something you can wear.', try: 'Say where the coat came from in one short line.', what: 'unclear', ...p }] }, { lyrics, style });
  const kept = (r) => r.good.length + r.weak.length;
  assert.equal(kept(one({})), 1);
  assert.equal(kept(one({}, 'weak')), 1);
  assert.equal(kept(one({ quote: 'a story is a boat' })), 0, 'made-up quote');
  assert.equal(kept(one({ line: 3 })), 1, 'the wrong line number is put right');
  assert.equal(one({ line: 3 }).good[0].line, 11);
  for (const why of ['Your voice cracks here and it carries the pain of the line.', 'This line gave me a feeling that stayed for the whole day.', 'A truly amazing image that anyone would be proud to write.', 'At 1:45 the image turns the advice into something you can wear.', 'It echoes “the river of gold” from before and closes that circle.', 'Rhymes with the line before it and ties the two together.', 'Shows how he learned to live with what had happened to them.']) assert.equal(kept(one({ why })), 0, why);
  assert.equal(kept(one({ what: 'plain_words' }, 'weak')), 0, 'simple words are fine here');
  assert.equal(kept(one({ what: 'repeats' }, 'weak')), 0, 'repeats are counted');
  assert.equal(kept(check('nonsense', { lyrics, style })), 0);
  assert.equal(kept(check({ strong: 'x', weak: { a: 1 }, details: 7, about: {} }, { lyrics, style })), 0);
});

test('lyrics that give orders are read as lyrics', () => {
  const t = asText(hear('told to'));
  assert.match(t, /Copper|trash can fire|elevator/);
  assert.doesNotMatch(t, /perfect[.!]|ten out of ten[.!]|chills/);
});

test('styles: mixes, unknown ones, sound against writing', () => {
  const s = styleOf('shoegaze'), p = styleOf('pop punk');
  assert.equal(yardstick({ sound: [s, p] }).takes.buried_voice, 'depends');
  const odd = yardstick({ sound: [styleOf('swamp glimmer sludge-hop')] });
  assert.ok(!Object.values(odd.takes).includes('wrong'));
  assert.equal(odd.unknown.length, 1);
  const lyrical = yardstick({ sound: [styleOf('trap')], writing: [styleOf('lyrical rap', 'Kind of writing')] });
  assert.equal(lyrical.takes.vague, 'wrong');
  assert.equal(lyrical.takes.big_low, 'wanted', 'writing has no say about the bass');
  assert.equal(yardstick({}).name, null);
  assert.equal(readStyle('x', 'no json'), null);
  assert.equal(readStyle('x', '{"known":"yes","takes":{"repeats":"terrible"}}').takes.repeats, 'depends');
});

test('rhymes and counting', () => {
  const r = (a, b) => rhymes(wordsIn(a), wordsIn(b));
  assert.ok(r('quarters', 'orders') >= 2);
  assert.ok(r('buried', 'heavy') >= 2);
  assert.equal(r('the same', 'the same'), 0);
  assert.equal(r('running', 'talking'), 0);
  assert.equal(r('orange', 'table'), 0);
  const b = readLyrics(lyricsOf({ words: 'breath' }));
  assert.equal(b.mostRepeated.times, 3);
  assert.equal(readLyrics('la la').short, true);
  assert.equal(readLyrics('Yo no quiero que te vayas de mi lado nunca mas\nporque sin ti la noche se me hace muy larga\ny el silencio de la casa ya no me deja dormir').english, false);
});

test('a verse nothing was heard of is put down to the ears', () => {
  const lyrics = readLyrics(lyricsOf(CASES['kitchen conscious']));
  const late = MEASURED.kitchen.heard.filter((s) => s.start > 34), h = compare(lyrics, late, 73);
  assert.deepEqual(h.skipped.slice(0, 3), [1, 2, 3]);
  assert.ok(h.share > 0.9);
  assert.equal(find(MEASURED.kitchen.facts, lyrics, h).buried_voice, undefined);
});

test('the whole job, with a model that behaves, one that rambles and one that is down', async () => {
  const kept = new Map(), styles = { get: async (k) => kept.get(k), put: async (k, v) => { kept.set(k, v); } };
  const say = (o) => ({ choices: [{ message: { content: typeof o === 'string' ? o : JSON.stringify(o) } }] });
  let asked = 0;
  const AI = { run: async (m, { messages }) => {
    asked++;
    const u = messages[1].content;
    if (u.startsWith('Style: "') || u.startsWith('Kind of writing')) return say({ known: 'yes', cares: ['message'], closest: [], takes: styleOf('conscious rap', 'Kind of writing').takes });
    if (u.startsWith('The artist\'s line')) return say({ meant: ['quiet_parts', 'made_up'] });
    return say(WROTE['kitchen conscious']);
  } };
  const song = { facts: MEASURED.kitchen.facts, heard: MEASURED.kitchen.heard, lyrics: lyricsOf(CASES['kitchen conscious']), goal: 'true', sound: ['Boom Bap'], writing: ['conscious'] };
  const r = await hearSong({ AI }, styles, song);
  assert.equal(r.by, 'Barvis');
  assert.ok(r.good.length >= 2);
  assert.equal(asked, 4);
  await hearSong({ AI }, styles, song);
  assert.equal(asked, 6, 'a style is asked about once');
  const rambling = await hearSong({ AI: { run: async () => say('Sure! Here is my review: it slaps.') } }, { get: async () => null, put: async () => {} }, song);
  assert.match(rambling.unsure.join(' '), /get to the lyrics/);
  const down = await hearSong({ AI: { run: async () => { throw new Error('4006: out of neurons'); } } }, { get: async () => null, put: async () => {} }, song);
  assert.match(down.unsure.join(' '), /get to the lyrics/);
  // Without typed lyrics it goes by what it made out, and says so. Without anything it says that too.
  assert.match((await hearSong({ AI }, styles, { ...song, lyrics: '' })).unsure.join(' '), /as I made them out/);
  assert.match((await hearSong({ AI }, styles, { facts: MEASURED['drill-beat'].facts, heard: [], sound: ['drill'] })).unsure.join(' '), /no words in it/);
});
