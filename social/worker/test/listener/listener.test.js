import test from 'node:test';
import assert from 'node:assert/strict';
import { hear } from './show.js';
import { CASES, WROTE, MEASURED, styleOf, lyricsOf, yard } from './cases.js';
import { readLyrics, rhymes, loose, wordsIn } from '../../src/listener/words.js';
import { compare } from '../../src/listener/heard.js';
import { find } from '../../src/listener/found.js';
import { check } from '../../src/listener/check.js';
import { yardstick, readStyle } from '../../src/listener/style.js';
import { hearSong, readSong } from '../../src/listener/job.js';
import { listen, asText, deepAsText } from '../../src/listener/listen.js';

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
  // What rap rhymes on: the stressed vowel, and an end of the same kind.
  const l = (a, b) => loose(wordsIn(a), wordsIn(b));
  for (const [x, y] of [['path', 'match'], ['past', 'craft'], ['provided', 'hiding'], ['undecided', 'reciting'], ['earth', 'worst'], ['sky', 'tides'], ['peace', 'beat']]) assert.ok(l(x, y), `${x} ${y}`);
  for (const [x, y] of [['running', 'talking'], ['orange', 'table'], ['same', 'same'], ['sky', 'side by side with time'], ['land', 'path'], ['sun', 'float']]) assert.ok(!l(x, y), `${x} ${y}`);
  const b = readLyrics(lyricsOf({ words: 'breath' }));
  assert.equal(b.mostRepeated.times, 3);
  assert.equal(readLyrics('la la').short, true);
  assert.equal(readLyrics('Yo no quiero que te vayas de mi lado nunca mas\nporque sin ti la noche se me hace muy larga\ny el silencio de la casa ya no me deja dormir').english, false);
});

test('who sings a verse, written over it, is no line of the song', () => {
  const r = readLyrics('Marlo\n\nthe kettle sings at seven every morning\nmy mother folds the paper by the door\n\nJune\n\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor');
  assert.equal(r.lines.length, 4);
  assert.equal(readLyrics('Run\nthe kettle sings at seven every morning\nmy mother folds the paper by the door and waits').lines.length, 3);
});

test('a verse that was sung and not typed is named, a badly heard one is not', () => {
  const typed = readLyrics('the kettle sings at seven every morning\nmy mother folds the paper by the door\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor\nthe river never asked me for a reason\nit carries every summer to the sea');
  const seg = (start, text) => ({ start, end: start + 3, text }), own = [seg(0, 'the kettle sings at seven every morning'), seg(3, 'my mother folds the paper by the door'), seg(6, 'I count the coins for coffee and a ticket')], rest = [seg(60, 'and leave the rest of heaven on the floor'), seg(63, 'the river never asked me for a reason'), seg(66, 'it carries every summer to the sea')];
  const guest = ['who put the lantern under water baby', 'nobody listens when the engine dies', 'we painted numbers over broken windows', 'tomorrow borrowed yesterday’s disguise', 'a hundred pigeons circle round the station', 'her brother gambled everything he owned', 'some letters only travel in december'].map((t, i) => seg(12 + i * 3, t));
  const u = compare(typed, [...own, ...guest, ...rest], 70).untyped;
  assert.ok(u && u.from === 12 && u.to === 33);
  assert.equal(compare(typed, [...own, ...rest], 70).untyped, null);
  const garbled = 'cattle rings eleven afternoon another moulds favor buy more account groin coughing thick pet cleaver nest eleven door'.split(' ');
  assert.equal(compare(typed, [seg(0, garbled.slice(0, 9).join(' ')), seg(3, garbled.slice(9).join(' '))], 70).untyped ?? null, null);
});

test('without typed lyrics there are times instead of line numbers, and nothing is called weak', async () => {
  const say = (o) => ({ choices: [{ message: { content: JSON.stringify(o) } }] }), heard = MEASURED.kitchen.heard, q = heard.find((s) => s.text.split(' ').length >= 5), quote = q.text.split(' ').slice(0, 5).join(' ');
  const AI = { run: async (m, { messages }) => (/^(Style: "|Kind)/.test(messages[1].content) ? say({ known: 'yes', cares: [], takes: {} }) : say({ strong: [{ line: 1, quote, why: 'It puts you in the room with the people before anything is explained.' }], weak: [{ line: 1, quote, what: 'loose_end', why: 'It is brought up here and never comes back later on.', try: 'Let it come back near the end.' }] })) };
  const r = await hearSong({ AI }, { get: async () => null, put: async () => {} }, { facts: MEASURED.kitchen.facts, heard, sound: ['boom bap'] });
  const p = r.good.find((g) => g.quote);
  assert.equal(p.line, null);
  assert.ok(Math.abs(p.at - q.start) < 0.01);
  assert.ok(!r.fix.some((f) => f.id === 'loose_end') && !r.puzzled.length);
  assert.doesNotMatch(asText(r), /line \d/);
});

test('she and he only where the line has one', () => {
  const lyrics = readLyrics('Mama said walk like you know the road\nthe porch light burned until the morning came\nhe left his boots beside the kitchen stove'), style = yardstick({});
  const one = (line, quote, why) => check({ strong: [{ line, quote, why }] }, { lyrics, style }).good.length;
  assert.equal(one(1, 'walk like you know the road', 'Her advice looks easy until you try to follow it.'), 1);
  assert.equal(one(1, 'walk like you know the road', 'His advice looks easy until you try to follow it.'), 0);
  assert.equal(one(2, 'burned until the morning came', 'She waited up all night and never says a word about it.'), 0);
  assert.equal(one(3, 'boots beside the kitchen stove', 'He is gone and his things are still in the way.'), 1);
});

test('what he can’t place is his limit, not a fault', () => {
  const c = CASES['kitchen conscious'], lyrics = readLyrics(lyricsOf(c)), style = yard(c), l = lyrics.lines[0];
  const words = check({ weak: [{ line: 1, quote: l.words.slice(0, 4).join(' '), what: 'unclear', why: 'It could go two ways and nothing near it settles which one.', try: 'Pick the one that is meant.' }] }, { lyrics, style });
  assert.equal(words.weak.length, 1);
  const r = listen({ facts: null, lyrics, heard: null, words, style });
  assert.deepEqual(r.fix.filter((x) => x.id === 'unclear'), []);
  assert.equal(r.puzzled.length, 1);
  assert.doesNotMatch(r.puzzled[0].text, /Pick the one/);
});

test('the full read: every part, lines only from their own part, three things to work on at most, null when the model is down', async () => {
  const lyrics = lyricsOf(CASES['kitchen conscious']), read = readLyrics(lyrics), blocks = [...new Set(read.lines.map((l) => l.block))], say = (o) => ({ choices: [{ message: { content: JSON.stringify(o) } }] });
  const at = (b) => read.lines.filter((l) => l.block === b);
  const parts = blocks.map((b, i) => ({ part: i + 1, does: 'It sets the table for what comes after.', best: { line: at(b)[0].n, quote: at(b)[0].text, why: 'It puts a thing you can touch where a big word would have been.' }, work: { line: at(b).at(-1).n, quote: at(b).at(-1).text, what: 'loose_end', why: 'It is brought up here and nothing later picks it up again.', try: 'Let it come back near the end.' } }));
  if (parts.length > 1) parts[1].best = { ...parts[0].best };
  const AI = { run: async (m, { messages }) => (messages[1].content.includes('look at again') ? say({ lines: read.lines.map((l) => ({ line: l.n, holds: 'weak', why: 'You looked and nothing is there.' })) }) : messages[1].content.includes('Part 1\n') ? say({ about: 'mornings in a kitchen', path: 'It goes from the table to the street and back to the table.', parts, next: 'My favorite: bring the table back in the last line.' }) : say({ known: 'yes', cares: [], takes: {} })) };
  const none = { get: async () => null, put: async () => {} }, song = { facts: MEASURED.kitchen.facts, heard: MEASURED.kitchen.heard, lyrics, sound: ['boom bap'] };
  const r = await readSong({ AI }, none, song);
  assert.equal(r.parts.length, blocks.length);
  assert.ok(r.parts[0].best);
  if (parts.length > 1) assert.equal(r.parts[1].best, null, 'a line of another part');
  assert.ok(r.parts.filter((p) => p.work).length <= 3);
  assert.ok(r.numbers.length >= 4);
  assert.doesNotMatch(deepAsText(r), /undefined|NaN|null/);
  assert.equal(await readSong({ AI: { run: async () => { throw new Error('down'); } } }, none, song), null);
  assert.equal(await readSong({ AI }, none, { ...song, lyrics: '' }), null, 'it needs typed lyrics');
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
  let asked = 0, again = 0;
  const AI = { run: async (m, { messages }) => {
    asked++;
    const u = messages[1].content;
    if (u.startsWith('Style: "') || u.startsWith('Kind of writing')) return say({ known: 'yes', cares: ['message'], closest: [], takes: styleOf('conscious rap', 'Kind of writing').takes });
    if (u.startsWith('The artist\'s line')) return say({ meant: ['quiet_parts', 'made_up'] });
    if (u.includes('look at again')) { asked--; again++; return say({ lines: [] }); }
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
