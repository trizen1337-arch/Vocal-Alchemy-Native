import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { scheduled } from '../src/index.js';
import { weigh, sift, chosen, depthOf, plainLine } from '../src/listener/bars.js';
import { askBars, CRAFT, craftOf } from '../src/listener/bars-ask.js';
import { readLyrics } from '../src/listener/words.js';
import { RULES } from '../src/rules.js';
import { neurons, used, canHear } from '../src/ai.js';

const W = RULES.writer;
const LINES = ['The kettle clicks at seven and the window starts to sweat', "I count the coins for coffee and I haven't slept yet"];
const GOOD = ["The landlord's at the door again, collecting on a debt", 'My mother signs the paper with a borrowed cigarette', 'The bus is running late and I can hear it getting wet', "I iron out the collar of a shirt I'll soon regret"];
const BAD = ['Wet debt, set jet, pet vet, net bet', 'Rise to the top and never give up, no regret', 'I count the coins for coffee and I haven\'t slept yet', 'A sentence that goes nowhere near the sound of it at all', 'Short yet'];
const back = (x) => ({ choices: [{ message: { content: JSON.stringify(x) } }] });
/** A model that gives good and bad bars, and picks by itself. */
function model({ bars = [...BAD, ...GOOD], pick = [2, 1], down = false } = {}) {
  const said = { asked: [], picked: 0 };
  return { said, run: async (name, o) => {
    if (down) throw new Error('3040: out of capacity');
    const u = o.messages[1].content; said.asked.push(o.messages);
    if (u.includes('Bars to choose from')) { said.picked++; return back({ best: pick.map((n) => ({ n, why: 'puts a price on the morning.' })) }); }
    return back({ bars: bars.map((bar) => ({ idea: 'x', bar })) });
  } };
}
/** The world's own call, with the answer laid out flat. */
const flat = async (w, method, path, json, u) => { const r = await w.call(method, path, { json, token: u?.token }); return { ...r.body, status: r.status }; };
const beat = { bpm: 90, lo: 11, hi: 16, style: 'Boom bap', part: 'Verse', mood: 'minor' };

test('a bar is weighed: it fits the beat, rhymes with the line above, and says something', () => {
  const song = { want: 'next', lines: LINES, room: [11, 16], rhyme: "haven't slept yet", aim: 3 };
  for (const g of GOOD) assert.ok(weigh(g, song), g);
  for (const b of BAD) assert.equal(weigh(b, song), null, b);
  assert.equal(weigh('It bends the way my father bent, and never paid it back yet', song), null, 'the same word is no rhyme');
  const pile = sift([...BAD, ...GOOD, GOOD[0], { idea: '', bar: `3. "${GOOD[1]}"` }], song);
  assert.deepEqual(new Set(pile.map((p) => p.text)), new Set(GOOD));
  // Finishing a line means that line.
  const half = { ...song, want: 'finish', line: 'My mother signs' };
  assert.ok(weigh(GOOD[1], half)); assert.equal(weigh(GOOD[0], half), null);
  assert.equal(plainLine('  2) “Hello  there” '), 'Hello there');
});
test('the picker only picks from the pile, and without him the scale decides', () => {
  const pile = sift(GOOD, { want: 'next', lines: LINES, room: [11, 16], rhyme: 'slept yet' });
  assert.deepEqual(chosen({ best: [{ n: 9 }, { n: 2, why: 'Turns the day around.' }, { n: 2 }] }, pile).map((b) => [b.text, b.why]), [[pile[1].text, 'Turns the day around']]);
  assert.equal(chosen(null, pile).length, 3);
});
test('every style the app makes beats in has a craft of its own', () => {
  for (const s of ['Trap', 'Boom bap', 'Drill', 'Lo-fi', 'R&B', 'Rock', 'Metal', 'Country']) assert.ok(craftOf(s), s);
  const says = Object.keys(CRAFT).map((k) => askBars({ want: 'next', lines: LINES, line: '', craft: CRAFT[k], aim: 2, part: 'hook', beat: '90 BPM', room: [8, 12], rhyme: 'slept yet' }, 'sense')[1].content);
  assert.equal(new Set(says).size, says.length); assert.match(says[0], /This is the hook/);
});
test('asking for a bar: weighed, picked, and nothing of it is kept', async () => {
  const w = await world(), u = await w.user('mara'), ai = model();
  assert.equal((await flat(w, 'POST', '/v1/barvis/bars', { want: 'next', lines: LINES, beat }, u)).status, 503);
  w.env.AI = ai;
  assert.equal((await flat(w, 'POST', '/v1/barvis/bars', { want: 'next', lines: LINES, beat })).status, 401);
  const r = await flat(w, 'POST', '/v1/barvis/bars', { want: 'next', lines: LINES, beat, about: 'mornings' }, u);
  assert.equal(r.status, 200); assert.equal(r.bars.length, 2); assert.equal(r.left, W.perDay - 1);
  for (const b of r.bars) { assert.ok(GOOD.includes(b.text)); assert.equal(b.why, 'puts a price on the morning'); assert.ok(b.syllables >= 11 && b.rhyme >= 0); }
  const asked = ai.said.asked[0][1].content;
  assert.match(asked, /Boom bap/); assert.match(asked, /90 BPM, in a minor key/); assert.match(asked, /This is a verse/); assert.match(asked, /haven.?t slept yet/); assert.match(asked, /mornings/);
  // Not a word of it lies anywhere.
  for (const { name } of (await w.env.DB.prepare(`SELECT name FROM sqlite_master WHERE type = 'table'`).all()).results) assert.ok(!JSON.stringify((await w.env.DB.prepare(`SELECT * FROM ${name}`).all()).results).includes('kettle'), name);
  for (const bad of [{ want: 'poem' }, { want: 'next', lines: [] }, { want: 'finish', lines: LINES }]) assert.equal((await flat(w, 'POST', '/v1/barvis/bars', { beat, ...bad }, u)).status, 400);
});
test('so many a day, and what came to nothing does not count', async () => {
  const w = await world(), u = await w.user('mara'), ask = () => flat(w, 'POST', '/v1/barvis/bars', { want: 'next', lines: LINES, beat }, u);
  w.env.AI = model({ down: true }); assert.equal((await ask()).status, 503);
  w.env.AI = model({ bars: BAD }); assert.equal((await ask()).status, 422);
  w.env.AI = model();
  assert.equal((await ask()).left, W.perDay - 1);
  await w.env.DB.prepare(`UPDATE writer_days SET n = ?`).bind(W.perDay - 1).run();
  assert.equal((await ask()).left, 0);
  const no = await ask(); assert.equal(no.status, 429); assert.equal(no.error, 'enough_today'); assert.match(no.message, /Members get up to 30/);
  // A member has more of them.
  await w.sql(`UPDATE users SET premium_until = ? WHERE id = ?`, w.now() + 5 * 86400_000, u.id);
  const m = await ask(); assert.equal(m.status, 200); assert.equal(m.left, W.memberPerDay - W.perDay - 1); assert.equal(m.member, true);
  // And all of them together: the free share is never used up, whoever asks.
  const v = await w.user('nico'), more = (u) => flat(w, 'POST', '/v1/barvis/bars', { want: 'start', lines: [], beat }, u);
  await w.env.DB.prepare(`UPDATE ai_days SET writes = ?`).bind(RULES.ai.freeWrites - 10).run();
  assert.match((await more(v)).message, /all he can/);
  // Members find some left, up to the share for writing.
  assert.equal((await ask()).status, 200);
  await w.env.DB.prepare(`UPDATE ai_days SET writes = ?`).bind(RULES.ai.writes - 10).run();
  assert.match((await ask()).message, /all he can/);
  assert.equal((await w.env.DB.prepare(`SELECT COALESCE(SUM(n), 0) n FROM writer_days WHERE user_id = ?`).bind(v.id).first()).n, 0);
  await w.env.DB.prepare(`UPDATE ai_days SET writes = 100, hears = ?`).bind(RULES.ai.stop - 150).run();
  assert.equal((await more(v)).status, 429);
  w.advance(86400_000); w.env.AI = model({ bars: GOOD }); assert.equal((await more(v)).status, 200);
});
test('how deep a song is written is kept as numbers, and he aims by the deepest', () => {
  const deep = depthOf(readLyrics("I came up on the corner where the kettle never settled\nEvery letter that they sent us had the pressure of a devil\nPut the medal in the middle of a vessel made of metal\nI was several kinds of tired when I levelled with the rebel"));
  assert.ok(deep.rhyme >= 1); assert.deepEqual(Object.keys(deep), ['rhyme', 'inside', 'syllables']);
  assert.equal(depthOf(readLyrics('one line')), null);
});
test('everything that asks a model is on the meter, and he stops before anything is billed', async () => {
  const w = await world(), u = await w.user('mara'), D = '@cf/deepseek-ai/deepseek-v4.1-flash-1214';
  const input = { messages: [{ content: 'x'.repeat(3500) }], max_tokens: 1000 };
  assert.equal(Math.round(neurons(D, input, { usage: { prompt_tokens: 1000, completion_tokens: 1000 } })), 136);
  assert.ok(neurons(D, input, {}) >= 130); assert.ok(neurons('@cf/new/dear', input, { usage: { prompt_tokens: 1000, completion_tokens: 1000 } }) > 500);
  assert.equal(Math.round(neurons('@cf/openai/whisper-large-v3-turbo', {}, { transcription_info: { duration: 180 } })), 140);
  w.env.AI = model();
  await flat(w, 'POST', '/v1/barvis/bars', { want: 'next', lines: LINES, beat }, u);
  const a = await used(w.env); assert.ok(a.writes > 0 && a.writes < 600 && a.hears === 0, JSON.stringify(a));
  assert.ok(await canHear(w.env));
  await w.env.DB.prepare(`UPDATE ai_days SET hears = ?`).bind(RULES.ai.stop - RULES.ai.song).run();
  assert.equal(await canHear(w.env), false);
  assert.ok(RULES.ai.stop + RULES.ai.song < 10_000); assert.equal(RULES.ai.paid, 0);
  // No way around it in the code either.
  const { readdirSync, readFileSync } = await import('node:fs');
  for (const f of readdirSync(new URL('../src/', import.meta.url), { recursive: true }).filter((f) => f.endsWith('.js') && f !== 'ai.js')) assert.ok(!/env\.AI\.run/.test(readFileSync(new URL(`../src/${f}`, import.meta.url), 'utf8')), f);
});
