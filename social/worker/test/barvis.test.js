import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world } from './harness.js';
import { FakeD1 } from './fakes.js';
import { scheduled } from '../src/index.js';
import { work } from '../src/barvis.js';
import { activeTrack, claim, scopedReview } from '../src/barvis-queue.js';
import { neurons, ReviewDeferred, run, take, settle } from '../src/ai.js';
import { packetsOf, pieces } from '../src/listener/pieces.js';
import { RULES } from '../src/rules.js';
import { GENRES } from '../src/rules.js';

const B = RULES.barvis, DAY = 86400_000;
const FACTS = { v: 1, seconds: 60, lufs: -12, peakDb: 0.4, spread: 6, curve: [-13, -12], silentStart: 0, silentEnd: 0, gaps: [], endDb: -20, floorDb: -12, hiss: 0, bands: [-3, -8, -10, -7, -15, -18, -24], sideDb: -9, corr: 0.9, leftRight: 0, clipped: [] };
const LYRICS = 'the kettle sings at seven every morning\nmy mother folds the paper by the door\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor\n\nthe river never asked me for a reason\nit carries every summer to the sea';

/** A model that behaves: [style] says how it takes things, [words] what it says to lyrics. */
function model({ takes = {}, words = null, deep = null, down = () => false, again = null, ear = () => ({}), segments = LYRICS.split('\n').filter(Boolean).map((text, i) => ({ start: i * 4, end: i * 4 + 3, text })) } = {}) {
  const said = { ears: 0, styles: 0, words: 0, deep: 0, asked: [] };
  return { said, run: async (name, o) => {
    if (down(name)) throw new Error('3040: out of capacity');
    if (/whisper/.test(name)) { said.ears++; return { segments: said.ears === 1 ? segments : [], transcription_info: { language: 'en' } }; }
    const u = o.messages?.[1].content, back = (x) => ({ choices: [{ message: { content: JSON.stringify(x) } }] });
    if (/^@?.*clef/.test(name)) { said.ear = (said.ear || 0) + 1; return { answers: ear(o) }; }
    said.asked.push(u);
    if (u.includes('Lines to look at again')) { said.again = (said.again || 0) + 1; return back({ lines: /again: ([\d, ]+)/.exec(u)[1].split(', ').map((n) => ({ line: Number(n), holds: 'weak', why: 'You looked for more in it and there is nothing.', ...again?.[n] })) }); }
    if (/^(Style|Kind of writing): "/.test(u)) { said.styles++; return back({ known: 'yes', closest: [], cares: ['story'], takes }); }
    if (/^The artist's line/.test(u)) return back({ meant: [] });
    if (u.includes('Part 1\n')) { said.deep++; return back(deep || { about: 'mornings and leaving', path: 'It starts at the table and ends by the water.', parts: [{ part: 1, does: 'It puts you in the kitchen before anything happens.', best: { line: 1, quote: 'the kettle sings at seven', why: 'It puts a time on the day, and says every day is this one.' }, work: { line: 4, quote: 'the rest of heaven on the floor', what: 'loose_end', why: 'Heaven comes up here and nothing before or after picks it up.', try: 'Bring it back once, near the end.' } }, { part: 2, does: 'It leaves the house and hands the talking to the river.', best: { line: 5, quote: 'the river never asked me', why: 'It says who did ask without naming them.' }, work: null }], next: 'Let the kettle come back in the last line.' }); }
    said.words++;
    return back(words || { about: 'mornings and leaving', sounds_like: 'folk', fits: 'yes', details: ['the kettle', 'the paper by the door'], strong: [{ line: 1, quote: 'the kettle sings at seven', why: 'It puts a time on the day, and says every day is this one.' }], weak: [{ line: 4, quote: 'the rest of heaven on the floor', what: 'loose_end', why: 'Heaven comes up here and nothing before or after picks it up.', try: 'Bring it back once, near the end.' }] });
  } };
}
const song = readFileSync(new URL('./listener/songs/short.opus', import.meta.url));
/** The fakes' song is a stub; he needs one with sound in it. */
async function post(w, u, title, more = {}) {
  const c = await w.post('/v1/tracks', u, { title, durationMs: 60_000, lyrics: LYRICS, sound: ['boom bap'], writing: ['storytelling'], facts: FACTS, ...more });
  assert.equal(c.status, 201, JSON.stringify(c.body));
  await w.call('PUT', `/v1/tracks/${c.body.id}/audio`, { token: u.token, bytes: song, headers: { 'content-type': 'audio/ogg' } });
  assert.equal((await w.post(`/v1/tracks/${c.body.id}/publish`, u)).status, 200);
  return c.body.id;
}
const tick = (w) => scheduled({}, w.env);
const on = async (w, u, id) => (await w.get(`/v1/tracks/${id}/barvis`, u)).body.barvis;
async function people(AI = model(), ...handles) {
  const w = world({ AI }), out = { w };
  for (const h of ['boss', ...handles]) out[h] = await w.user(h);
  return out;
}
const member = (w, u, days = 30) => w.sql(`UPDATE users SET premium_until = ? WHERE id = ?`, w.now() + days * DAY, u.id);

test('the first song of anybody, every song of a member', async () => {
  const { w, ann, bob } = await people(model(), 'ann', 'bob');
  const one = await post(w, ann, 'One');
  assert.deepEqual([(await on(w, ann, one)).short.state, (await on(w, ann, one)).ask], ['waiting', undefined]);
  await tick(w);
  const b = await on(w, ann, one);
  assert.equal(b.short.state, 'done');
  assert.equal(b.short.note.by, 'Barvis');
  assert.equal(b.short.note.automatic, true);
  assert.ok(b.short.note.good[0].quote && b.short.note.fix[0].quote);
  assert.equal(b.short.note.wentBy, 'boom bap, storytelling');
  const two = await post(w, ann, 'Two');
  assert.deepEqual([(await on(w, ann, two)).short.state, (await on(w, ann, two)).ask], ['none', { open: false, why: 'members' }]);
  assert.equal((await w.post(`/v1/tracks/${two}/barvis`, ann, { kind: 'short' })).body.error, 'members_only');
  member(w, bob);
  for (let i = 0; i < B.memberPerDay + 1; i++) await post(w, bob, `B${i}`);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM barvis_notes WHERE user_id = ?`, bob.id).n, B.memberPerDay);
  // The one that went by him can be sent to him the next day.
  const last = w.sql(`SELECT id FROM tracks WHERE title = ?`, 'B' + B.memberPerDay).id;
  assert.deepEqual((await on(w, bob, last)).ask, { open: false, why: 'today' });
  w.advance(DAY + 1000);
  assert.equal((await w.post(`/v1/tracks/${last}/barvis`, bob, { kind: 'short' })).status, 201);
  // Deleting the first song doesn't make the next one the first.
  await w.del(`/v1/tracks/${one}`, ann);
  const three = await post(w, ann, 'Three');
  assert.equal((await on(w, ann, three)).ask.why, 'members');
});

test('only the artist and who is on the song see it, and it counts for nothing', async () => {
  const { w, ann, bob, cat } = await people(model(), 'ann', 'bob', 'cat');
  const id = await post(w, ann, 'Ours', { feats: ['bob'] });
  const before = JSON.stringify(w.env.DB.db.prepare(`SELECT id, credits, judge_rank, crowns, judgments FROM users ORDER BY id`).all());
  await tick(w);
  assert.equal((await w.get(`/v1/tracks/${id}/barvis`, bob)).status, 404, 'asked isn’t on it yet');
  await w.post(`/v1/tracks/${id}/feat`, bob);
  const his = await on(w, bob, id);
  assert.deepEqual([his.mine, his.short.state, his.offer, his.ask], [false, 'done', undefined, undefined]);
  for (const x of [cat, w._admin]) assert.equal((await w.get(`/v1/tracks/${id}/barvis`, x)).status, 404);
  assert.equal((await w.put(`/v1/tracks/${id}/barvis`, bob, { useful: true })).status, 404, 'only the artist answers it');
  // Nothing of it is in what others are shown.
  for (const path of [`/v1/tracks/${id}`, `/v1/tracks/${id}/comments`, '/v1/feed/new', '/v1/users/ann', '/v1/users/ann/tracks', '/v1/charts']) assert.doesNotMatch(JSON.stringify((await w.get(path, cat)).body), /barvis|goingFor|kettle sings at seven"/i, path);
  const t = (await w.get(`/v1/tracks/${id}`, ann)).body.track;
  assert.deepEqual([t.judged.count, t.judged.rating, t.comments, t.plays], [0, null, 0, 0]);
  assert.equal(JSON.stringify(w.env.DB.db.prepare(`SELECT id, credits, judge_rank, crowns, judgments FROM users ORDER BY id`).all()), before);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM comments`).n + w.sql(`SELECT COUNT(*) n FROM judgments`).n + w.sql(`SELECT COUNT(*) n FROM plays`).n, 0);
});

test('a notice when he is done, only for apps that know him, and none when he failed', async () => {
  const { w, ann } = await people(model(), 'ann');
  await post(w, ann, 'One');
  w.advance(60_000);
  await tick(w);
  const kinds = async (q) => (await w.get(`/v1/activity${q}`, ann)).body.items.map((n) => n.kind);
  assert.ok((await kinds('?barvis=1')).includes('barvis'));
  assert.ok(!(await kinds('')).includes('barvis'));
  assert.equal((await w.get('/v1/pulse?barvis=1', ann)).body.activity - (await w.get('/v1/pulse', ann)).body.activity, 1);

  const p = await people(model({ down: () => true }), 'ann');
  const id = await post(p.w, p.ann, 'One', { facts: undefined });
  for (let i = 0; i < 5; i++) { await tick(p.w); p.w.advance(20 * 60_000); }
  assert.equal((await on(p.w, p.ann, id)).short.state, 'failed');
  assert.equal(p.w.sql(`SELECT tries FROM barvis_notes`).tries, 3);
  assert.ok(!(await p.w.get('/v1/activity?barvis=1', p.ann)).body.items.some((n) => /barvis/.test(n.kind)));
  // It isn't held against the one free song.
  assert.deepEqual((await on(p.w, p.ann, id)).ask, { open: true, why: 'first' });
});

test('three tries; the last one shows what did work', async () => {
  const { w, ann } = await people(model({ down: (m) => /deepseek/.test(m) }), 'ann');
  const id = await post(w, ann, 'One');
  for (let i = 0; i < 3; i++) { assert.equal((await on(w, ann, id)).short.state, 'waiting'); await tick(w); w.advance(20 * 60_000); }
  const b = (await on(w, ann, id)).short;
  assert.equal(b.state, 'done');
  assert.match(b.note.unsure.join(' '), /couldn’t get to the lyrics/);
});

test('he is lost halfway: the song is taken up again, and never by two at once', async () => {
  const { w, ann } = await people(model(), 'ann');
  const id = await post(w, ann, 'One');
  w.sql(`UPDATE barvis_notes SET state = 'busy', tries = 1, due_at = ?`, w.now() + B.lostMs);
  await tick(w);
  assert.equal((await on(w, ann, id)).short.state, 'waiting');
  w.advance(B.lostMs + 1);
  await Promise.all([tick(w), tick(w)]);
  assert.equal((await on(w, ann, id)).short.state, 'done');
  assert.equal(w.env.AI.said.words, 1);
});

test('forty songs a day, and the rest tomorrow', async () => {
  const { w, ann } = await people(model(), 'ann');
  const t = Date.UTC(2026, 11, 22, 10);
  w.set(t);
  w.sql(`INSERT INTO ai_days (day, review_starts) VALUES ('2026-12-22', ?)`, B.perDay);
  const id = await post(w, ann, 'One');
  await tick(w);
  assert.equal((await on(w, ann, id)).short.state, 'later');
  assert.equal(w.env.AI.said.words, 0);
  w.set(Date.UTC(2026, 11, 23, 0, 1));
  await tick(w);
  assert.equal((await on(w, ann, id)).short.state, 'done');
});
test('when the free share of the day is as good as gone, a song waits until tomorrow', async () => {
  const { w, ann } = await people(model(), 'ann');
  w.set(Date.UTC(2026, 11, 22, 10));
  w.sql(`INSERT INTO ai_days (day, hears) VALUES ('2026-12-22', ?)`, RULES.ai.stop - RULES.ai.song + 1);
  const id = await post(w, ann, 'One');
  await tick(w);
  assert.equal((await on(w, ann, id)).short.state, 'later'); assert.equal(w.env.AI.said.words, 0);
  w.set(Date.UTC(2026, 11, 23, 0, 1)); await tick(w);
  assert.equal((await on(w, ann, id)).short.state, 'done');
  assert.ok((await w.env.DB.prepare(`SELECT hears FROM ai_days WHERE day = '2026-12-23'`).first()).hears > 0);
});

test('new words or tags, and he listens again: once a day, without hearing the song twice', async () => {
  const AI = model(), { w, ann } = await people(AI, 'ann'), id = await post(w, ann, 'One');
  await tick(w);
  const ears = AI.said.ears;
  await w.patch(`/v1/tracks/${id}`, ann, { title: 'Same words' });
  assert.equal((await on(w, ann, id)).short.state, 'done');
  await w.patch(`/v1/tracks/${id}`, ann, { sound: ['folk'], goingFor: 'a quiet one for my mother' });
  await w.patch(`/v1/tracks/${id}`, ann, { lyrics: `${LYRICS}\nand nobody comes home` });
  const b = await on(w, ann, id);
  assert.equal(b.short.state, 'later');
  assert.ok(b.short.note, 'the old one stays until the new one is there');
  assert.equal(w.sql(`SELECT COUNT(*) n FROM barvis_notes WHERE state = 'waiting'`).n, 1);
  await tick(w);
  assert.equal(AI.said.words, 1);
  w.advance(DAY);
  await tick(w);
  assert.equal(AI.said.words, 2);
  assert.equal(AI.said.ears, ears);
  assert.equal((await on(w, ann, id)).short.note.wentBy, 'folk, storytelling');
  assert.match(AI.said.asked.at(-1), /The artist was going for: a quiet one for my mother/);
  assert.match(AI.said.asked.at(-1), /nobody comes home/);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM barvis_notes WHERE result != ''`).n, 1);
});

test('switched off for one song, for all, or for a battle verse', async () => {
  const { w, ann } = await people(model(), 'ann');
  member(w, ann);
  const off = await post(w, ann, 'Leave it', { barvis: false }), verse = await post(w, ann, 'Verse', { battle: true }), one = await post(w, ann, 'One');
  assert.deepEqual([(await on(w, ann, off)).off, (await on(w, ann, off)).short.state], ['song', 'off']);
  assert.equal((await on(w, ann, verse)).short.state, 'none');
  await w.patch(`/v1/tracks/${one}`, ann, { barvis: false });
  assert.equal(w.sql(`SELECT state FROM barvis_notes WHERE track_id = ?`, one).state, 'gone');
  await w.patch(`/v1/tracks/${one}`, ann, { barvis: true });
  assert.equal((await w.post(`/v1/tracks/${one}/barvis`, ann, { kind: 'short' })).status, 201);
  assert.equal((await w.patch('/v1/me', ann, { barvisOff: true })).body.user.barvisOff, true);
  assert.equal((await on(w, ann, one)).off, 'all');
  await post(w, ann, 'Two');
  await tick(w);
  assert.equal(w.env.AI.said.words, 0);
  assert.equal((await w.get('/v1/barvis', ann)).body.off, true);
});

test('the full read: shown what it costs, paid once, given back when it fails, included weekly allowance', async () => {
  const AI = model(), { w, ann, bob } = await people(AI, 'ann', 'bob'), id = await post(w, ann, 'One');
  const credits = (u) => w.sql(`SELECT credits FROM users WHERE id = ?`, u.id).credits, give = (u, n) => w.sql(`UPDATE users SET credits = ? WHERE id = ?`, n, u.id);
  give(ann, 100);
  assert.deepEqual((await on(w, ann, id)).offer, { credits: B.full.credits, cents: B.full.cents, free: false, have: 100, open: true, why: null });
  assert.equal((await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full' })).body.error, 'not_free');
  const r = await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' });
  assert.deepEqual([r.status, r.body.credits, credits(ann)], [201, 100 - B.full.credits, 100 - B.full.credits]);
  assert.equal((await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' })).body.error, 'barvis_on_it');
  assert.equal(credits(ann), 100 - B.full.credits);
  await tick(w);
  const full = (await on(w, ann, id)).full;
  assert.equal(full.state, 'done');
  assert.equal(full.note.parts.length, 2);
  assert.ok(full.note.numbers.length >= 4 && full.note.next);
  assert.equal((await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' })).body.error, 'not_enough_credits');
  // A credit ledger that adds up.
  assert.equal(w.sql(`SELECT SUM(delta) n FROM credit_ledger WHERE user_id = ? AND reason = 'spent_read'`, ann.id).n, -B.full.credits);

  give(ann, 100);
  AI.run = async () => { throw new Error('down'); };
  await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' });
  assert.equal(credits(ann), 100 - B.full.credits);
  for (let i = 0; i < 4; i++) { await tick(w); w.advance(20 * 60_000); }
  assert.equal(credits(ann), 100);
  assert.ok((await w.get('/v1/activity?barvis=1', ann)).body.items.some((n) => n.kind === 'barvis_back'));

  member(w, bob);
  give(bob, 0);
  const his = await post(w, bob, 'Mine'), bare = await post(w, bob, 'Bare', { lyrics: '' });
  assert.equal((await on(w, bob, his)).offer.free, true);
  assert.deepEqual([(await on(w, bob, bare)).offer.open, (await on(w, bob, bare)).offer.why], [false, 'lyrics']);
  assert.equal((await w.post(`/v1/tracks/${bare}/barvis`, bob, { kind: 'full' })).body.error, 'no_lyrics');
  assert.equal((await w.post(`/v1/tracks/${his}/barvis`, bob, { kind: 'full' })).status, 201);
  assert.equal((await on(w, bob, his)).includedRemaining, 2);
  // Deleted while it waits: what was paid comes back, and what was free is free again.
  give(ann, 100);
  await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' });
  await w.del(`/v1/tracks/${id}`, ann);
  assert.equal(credits(ann), 100);
  w.advance(8 * DAY);
  assert.equal((await on(w, bob, his)).offer.free, true);
});

test('“That’s on purpose” and “Was this useful?”: kept for the song, and undone again', async () => {
  const { w, ann } = await people(model({ takes: { short: 'wrong' } }), 'ann');
  const id = await post(w, ann, 'One');
  await tick(w);
  const note = (await on(w, ann, id)).short.note, short = note.fix.find((p) => p.id === 'short'), line = note.fix.find((p) => p.id === 'loose_end');
  assert.ok(short && line);
  const say = (b) => w.put(`/v1/tracks/${id}/barvis`, ann, b);
  assert.equal((await say({ point: 'zz' })).status, 404);
  assert.equal((await say({ useful: 'very' })).status, 400);
  let now = (await say({ point: short.key })).body.barvis.short.note;
  assert.equal(now.fix.find((p) => p.key === short.key).meant, true);
  now = (await say({ point: short.key, purpose: false })).body.barvis.short.note;
  assert.equal(now.fix.find((p) => p.key === short.key).meant, false);
  await say({ point: short.key }); await say({ point: line.key });
  assert.equal((await say({ useful: false })).body.barvis.short.note.useful, false);
  // Listening again, he doesn't bring up either.
  await w.patch(`/v1/tracks/${id}`, ann, { goingFor: 'short and done' });
  w.advance(DAY); await tick(w);
  const again = (await on(w, ann, id)).short.note;
  assert.ok(!again.fix.some((p) => ['short', 'loose_end'].includes(p.id)));
  assert.equal(again.useful, null);
});

test('five artists say it’s no mistake, more than half of those told: the style softens, and the team has the last word', async () => {
  const names = ['a_one', 'a_two', 'a_three', 'a_four', 'a_five', 'a_six'], p = await people(model({ takes: { short: 'wrong', cut_end: 'wrong' } }), ...names, 'late'), { w } = p;
  const key = 's:boom bap', take = () => JSON.parse(w.sql(`SELECT answer FROM styles WHERE key = ?`, key).answer).takes.short;
  const ids = {};
  for (const n of names) { ids[n] = await post(w, p[n], `Song of ${n}`); await tick(w); }
  assert.equal(w.env.AI.said.styles, 2, 'a style is asked about once');
  const object = async (n) => { const b = (await on(w, p[n], ids[n])).short.note; await w.put(`/v1/tracks/${ids[n]}/barvis`, p[n], { point: b.fix.find((x) => x.id === 'short').key }); };
  for (const n of names.slice(0, 4)) await object(n);
  assert.equal(take(), 'wrong');
  await object(names[4]);
  assert.equal(take(), 'depends');
  assert.equal(w.sql(`SELECT changed_by FROM styles WHERE key = ?`, key).changed_by, 'artists');
  const last = await post(w, p.late, 'Later one'); await tick(w);
  assert.ok(!(await on(w, p.late, last)).short.note.fix.some((x) => x.id === 'short'));

  const admin = w._admin, url = `/v1/admin/styles/${encodeURIComponent(key)}`;
  assert.equal((await w.get('/v1/admin/styles', p.late)).status, 403);
  const list = (await w.get('/v1/admin/styles', admin)).body.styles;
  assert.deepEqual(list.map((s) => [s.name, s.kind, s.within]).sort(), [['boom bap', 'sound', null], ['storytelling', 'writing', 'boom bap']]);
  const s = (await w.get(url, admin)).body.style;
  assert.deepEqual([s.changedBy, s.traits.find((t) => t.id === 'short').purpose, s.judges.asks], ['artists', 5, null]);
  assert.equal((await w.patch(url, admin, { takes: { short: 'maybe' } })).status, 400);
  const set = (await w.patch(url, admin, { takes: { short: 'wrong' }, cares: ['hook'] })).body.style;
  assert.deepEqual([set.traits.find((t) => t.id === 'short').take, set.traits.find((t) => t.id === 'short').fixed, set.cares, set.changedBy], ['wrong', true, ['hook'], 'boss']);
  await object(names[5]);
  assert.equal(take(), 'wrong', 'what the team decided stays');
  assert.equal(w.sql(`SELECT COUNT(*) n FROM mod_actions WHERE action = 'style'`).n, 1);
});

test('tags: ours, one’s own, the old genres, and what three artists use is offered to all', async () => {
  const { w, ann, bob, cat } = await people(model(), 'ann', 'bob', 'cat');
  const kinds = async () => (await w.get('/v1/kinds', ann)).body;
  assert.ok((await kinds()).sound.includes('hip hop') && (await kinds()).writing.includes('lyrical') && (await kinds()).each === 2);
  const get = async (u, id) => (await w.get(`/v1/tracks/${id}`, u)).body.track;
  const id = await w.track(ann, 'One', 60_000, { sound: ['Velvet Drill', 'BOOM BAP'], writing: ['Conscious'], goingFor: '  loud   and  proud ' });
  let t = await get(ann, id);
  assert.deepEqual([t.sound, t.writing, t.genre, t.goingFor], [['velvet drill', 'boom bap'], ['conscious'], 'boom-bap', 'loud and proud']);
  assert.equal((await get(bob, id)).goingFor, undefined);
  for (const bad of [['a', 'b', 'c'], ['x'], 'trap', ['kys']]) assert.equal((await w.post('/v1/tracks', ann, { title: 'x', durationMs: 60_000, sound: bad })).status, 400, String(bad));
  // An app from before knows one genre.
  const old = await w.track(bob, 'Old', 60_000, { genre: 'conscious' });
  t = await get(bob, old);
  assert.deepEqual([t.genre, t.sound, t.writing], ['conscious', [], ['conscious']]);
  await w.patch(`/v1/tracks/${old}`, bob, { sound: ['velvet drill'] });
  t = await get(bob, old);
  assert.deepEqual([t.genre, t.sound, t.writing], ['conscious', ['velvet drill'], ['conscious']]);
  await w.patch(`/v1/tracks/${old}`, bob, { genre: 'trap' });
  t = await get(bob, old);
  assert.deepEqual([t.genre, t.sound, t.writing], ['trap', ['trap'], []]);
  await w.patch(`/v1/tracks/${old}`, bob, { sound: ['velvet drill'], writing: [] });
  assert.ok(!(await kinds()).sound.includes('velvet drill'));
  await w.track(cat, 'Three', 60_000, { sound: ['velvet drill'] });
  w.advance(DAY);
  assert.ok((await kinds()).sound.includes('velvet drill'));
  assert.ok(GENRES.includes(t.genre));
  assert.equal((await w.get('/v1/search?q=velvet%20dril&in=songs', cat)).body.songs.length, 3);
});

test('facts that make no sense are left out, and without the model he isn’t here', async () => {
  const w = world(), boss = await w.user('boss');
  const id = await w.track(boss, 'One', 60_000, { facts: { ...FACTS, lufs: 'loud' } });
  assert.equal(w.sql(`SELECT facts FROM tracks WHERE id = ?`, id).facts, '');
  const b = await on(w, boss, id);
  assert.deepEqual([b.here, b.short.state, b.ask, b.offer], [false, 'none', undefined, undefined]);
  assert.equal((await w.post(`/v1/tracks/${id}/barvis`, boss, { kind: 'short' })).body.error, 'barvis_away');
  await tick(w);
  const two = await w.track(boss, 'Two', 60_000, { facts: { ...FACTS, clipped: Array(5000).fill(3), bands: FACTS.bands, extra: 'x'.repeat(9000) } });
  assert.ok(w.sql(`SELECT facts FROM tracks WHERE id = ?`, two).facts.length < 6000);
});

test('cutting a song: nothing lost, every piece a file of its own', () => {
  const all = packetsOf(song).slice(2), cut = pieces(new Uint8Array(song), 3, 2);
  assert.ok(cut.length > 1);
  assert.deepEqual(cut.flatMap((p) => packetsOf(p.file).slice(2)).map((p) => p.length), all.map((p) => p.length));
  assert.ok(cut.every((p) => p.seconds <= 3.01 && p.file[0] === 0x4f));
  assert.ok(Math.abs(cut.at(-1).from + cut.at(-1).seconds - (all.length * 20) / 1000) < 0.05);
  assert.deepEqual(pieces(new Uint8Array(100)), []);
});

test('a line that means two things is a strength, and nobody reads otherwise', async () => {
  const AI = model({ again: { 4: { holds: 'works', how: 'double', why: "You let 'heaven' sound like the change on the floor and the thing people pray for." } } }), { w, ann } = await people(AI, 'ann'), id = await post(w, ann, 'One');
  await tick(w); const b = await on(w, ann, id);
  assert.ok(!b.short.note.fix.some((p) => p.quote) && !b.short.note.puzzled.length);
  assert.ok(b.short.note.good.some((p) => /rest of heaven/.test(p.quote) && /reads as|sound/.test(p.text)));
  assert.equal(AI.said.again, 1);
  // One that is only in order is neither praised nor blamed.
  const fair = await people(model({ again: { 4: { holds: 'works', how: 'link', why: 'You set up the line that comes after it with this one.' } } }), 'cal'), id3 = await post(fair.w, fair.cal, 'Three');
  await tick(fair.w); const c = (await on(fair.w, fair.cal, id3)).short.note; assert.ok(![...c.fix, ...c.good, ...c.puzzled].some((p) => /rest of heaven/.test(p.quote || '')));
  // Without an answer to the second question the criticism isn't said.
  const quiet = model({ again: { 4: { holds: 'who knows' } } }), x = await people(quiet, 'bob'), id2 = await post(x.w, x.bob, 'Two');
  await tick(x.w); assert.ok(!(await on(x.w, x.bob, id2)).short.note.fix.some((p) => p.quote));
});

test('nobody tagged it: he goes by his ears, says so, and changes nothing on the song', async () => {
  const names = ['hip hop'], AI = model({ ear: (o) => (o.audio ? Object.fromEntries(Object.entries(o.questions).map(([k, q]) => [k, { noul: names.some((n) => q.instructions.includes(`loves ${n} `)) ? 0.95 : 0.1 }])) : Object.fromEntries(Object.entries(o.questions).map(([k, q]) => [k, { noul: /mainly personal/.test(q.instructions) ? 0.8 : /mainly storytelling/.test(q.instructions) ? 0.7 : 0.2 }]))) });
  const { w, ann } = await people(AI, 'ann'), id = await post(w, ann, 'One', { sound: [], writing: [] });
  await tick(w); const n = (await on(w, ann, id)).short.note;
  assert.equal(n.wentBy, 'hip hop, personal, storytelling');
  assert.match(n.unsure.join(' '), /Hip hop, personal and storytelling: that’s my guess/);
  const t = (await w.get(`/v1/tracks/${id}`, ann)).body.track; assert.deepEqual([t.sound, t.writing], [[], []]);
  assert.equal(AI.said.ear, 2);
});

test('existing membership grants and expires all Barvis benefits at the same price', async () => {
  const { w, boss, ann } = await people(model(), 'ann');
  assert.equal(RULES.shop.memberCents, 399);
  const id = await post(w, ann, 'Trial');
  assert.equal((await on(w, ann, id)).offer.free, false);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'ann', days: 2 })).status, 200);
  assert.equal((await on(w, ann, id)).includedRemaining, 3);
  w.advance(2 * DAY);
  assert.equal((await on(w, ann, id)).offer.free, false);
});

test('Membership caps automatic and manual reviews and never spends credits on concurrent included requests', async () => {
  const { w, boss, ann } = await people(model(), 'ann');
  member(w, ann);
  w.sql('UPDATE users SET credits = 500 WHERE id = ?', ann.id);
  const ids = [];
  for (let i = 0; i <= B.memberPerDay; i++) ids.push(await post(w, ann, 'Song ' + i));
  const last = ids.at(-1);
  assert.equal((await on(w, ann, last)).ask.why, 'today');
  assert.equal((await w.get('/v1/barvis', ann)).body.next, 'today');
  const send = (id, kind = 'full') => w.post('/v1/tracks/' + id + '/barvis', ann, { kind });
  assert.equal((await send(last, 'short')).status, 403);
  const before = w.sql('SELECT credits FROM users WHERE id = ?', ann.id).credits;
  const results = await Promise.all(ids.slice(0, 5).map(id => send(id)));
  assert.equal(results.filter(r => r.status === 201).length, B.memberFullPerWeek);
  assert.equal((await on(w, ann, last)).includedRemaining, 0);
  assert.equal((await send(last)).status, 402);
  assert.equal(w.sql('SELECT credits FROM users WHERE id = ?', ann.id).credits, before);
  w.advance(DAY);
  assert.equal((await send(last, 'short')).status, 201);
  w.advance(6 * DAY);
  assert.equal((await on(w, ann, last)).includedRemaining, B.memberFullPerWeek);
});

// Pause an inference call so cancellation and reclaim run while that worker
// still has a provider request in flight.
function pauseModel(AI, matches, { fail = false } = {}) {
  const original = AI.run;
  const entered = Promise.withResolvers(), released = Promise.withResolvers();
  let paused = false;
  AI.run = async (name, input) => {
    if (!paused && matches(name, input)) {
      paused = true;
      entered.resolve();
      await released.promise;
      if (fail) throw new Error('provider timed out after accepting the request');
    }
    return original(name, input);
  };
  return { entered: entered.promise, release: released.resolve };
}

test('parallel scheduler invocations share the final daily slot and restart at UTC midnight', async () => {
  const { w, ann, bob } = await people(model(), 'ann', 'bob');
  await post(w, ann, 'First');
  await post(w, bob, 'Second');
  w.env.BARVIS_DAILY_LIMIT = '1';
  w.env.DB.far = true;
  w.set(Date.UTC(2026, 11, 22, 23, 59));
  await Promise.all([tick(w), tick(w)]);
  assert.equal(w.sql("SELECT COUNT(*) n FROM barvis_notes WHERE started_at IS NOT NULL").n, 1);
  assert.equal(w.sql("SELECT COUNT(*) n FROM barvis_notes WHERE state = 'done'").n, 1);
  w.sql("DELETE FROM barvis_notes WHERE state = 'done'");
  await tick(w);
  assert.equal(w.sql("SELECT COUNT(*) n FROM barvis_notes WHERE state = 'waiting'").n, 1);
  w.advance(60_000);
  await tick(w);
  assert.equal(w.sql("SELECT COUNT(*) n FROM barvis_notes WHERE state = 'done'").n, 1);
  assert.deepEqual(w.env.DB.db.prepare('SELECT review_starts FROM ai_days ORDER BY day').all().map((r) => r.review_starts), [1, 1]);
});

test('a scheduler invocation still processes at most two jobs', async () => {
  const { w, ann } = await people(model(), 'ann');
  member(w, ann);
  for (let i = 0; i < 3; i++) await post(w, ann, `Song ${i}`);
  await tick(w);
  assert.equal(w.sql("SELECT COUNT(*) n FROM barvis_notes WHERE state = 'done'").n, 2);
});

test('concurrent review reservations honor existing writing reservations and retain failed inference charges', async () => {
  const { w, ann, bob } = await people(model(), 'ann', 'bob');
  await post(w, ann, 'A');
  await post(w, bob, 'B');
  w.env.DB.far = true;
  const claims = await Promise.all([claim(w.env), claim(w.env)]);
  assert.equal(new Set(claims.map((n) => n.id)).size, 2);
  const scopes = await Promise.all(claims.map(async (n) => scopedReview(w.env, n, await activeTrack(w.env, n))));
  const EAR = '@cf/cloudflare/clef-omni', charge = neurons(EAR, {}, {});
  assert.ok(await take(w.env, 100));
  w.sql('UPDATE ai_days SET hears = ?', RULES.ai.stop - 100 - charge);
  let calls = 0;
  w.env.AI.run = async () => { calls++; throw new Error('uncertain outcome'); };
  const results = await Promise.allSettled(scopes.map((env) => run(env, EAR, {})));
  assert.equal(calls, 1);
  assert.equal(results.filter((r) => r.reason instanceof ReviewDeferred).length, 1);
  assert.deepEqual({ ...w.sql('SELECT hears, writes FROM ai_days') }, { hears: RULES.ai.stop - 100, writes: 100 });
  assert.equal(await take(w.env, 1), false);
  await settle(w.env, 100, 63);
  w.env.AI.run = async () => { calls++; return { answers: {} }; };
  await run(scopes[0], EAR, {});
  assert.equal(calls, 2);
  assert.deepEqual({ ...w.sql('SELECT hears, writes FROM ai_days') }, { hears: RULES.ai.stop - 100 + charge, writes: 63 });
});

test('usage from a provider that returns after midnight settles the original reservation day', { timeout: 10_000 }, async () => {
  const AI = model(), { w, ann } = await people(AI, 'ann');
  await post(w, ann, 'A');
  w.set(Date.UTC(2026, 11, 22, 23, 59));
  const n = await claim(w.env), env = scopedReview(w.env, n, await activeTrack(w.env, n));
  const use = { usage: { prompt_tokens: 130, completion_tokens: 50 } };
  AI.run = async () => use;
  const pause = pauseModel(AI, () => true);
  const provider = '@cf/deepseek-ai/deepseek-v4.1-flash-1214', input = { messages: [{ content: 'example' }], max_tokens: 100 };
  const pending = run(env, provider, input);
  await pause.entered;
  assert.ok(w.sql('SELECT hears FROM ai_days ORDER BY day DESC').hears > neurons(provider, input, use));
  w.advance(60_000);
  assert.ok(await take(w.env, 11));
  pause.release();
  await pending;
  assert.ok(Math.abs(w.sql("SELECT hears FROM ai_days WHERE day = '2026-12-22'").hears - neurons(provider, input, use)) < 1e-9);
  assert.deepEqual({ ...w.sql("SELECT hears, writes FROM ai_days WHERE day = '2026-12-23'") }, { hears: 0, writes: 11 });
});

test('a reservation outage fails closed and the same review can resume without losing a retry', async () => {
  const AI = model(), { w, ann } = await people(AI, 'ann');
  const id = await post(w, ann, 'A');
  const prepare = w.env.DB.prepare.bind(w.env.DB);
  w.env.DB.prepare = (sql) => {
    if (/INSERT INTO ai_days/.test(sql)) throw new Error('D1 unavailable');
    return prepare(sql);
  };
  await work(w.env);
  assert.deepEqual({ ...w.sql('SELECT state, tries, attempts FROM barvis_notes') }, { state: 'waiting', tries: 0, attempts: 1 });
  assert.equal(AI.said.ears, 0);
  assert.equal(AI.said.words, 0);
  w.env.DB.prepare = prepare;
  w.advance(B.againMs);
  await work(w.env);
  assert.equal((await on(w, ann, id)).short.state, 'done');
  assert.deepEqual({ ...w.sql('SELECT tries, attempts FROM barvis_notes') }, { tries: 1, attempts: 2 });
});

test('retrying a review uses the original slot and entitlement and reuses a successful transcription', async () => {
  let failing = true;
  const AI = model({ down: (name) => /deepseek/.test(name) && failing });
  const original = AI.run, providers = [];
  AI.run = (name, input) => { providers.push(name); return original(name, input); };
  const { w, ann } = await people(AI, 'ann');
  member(w, ann);
  w.env.BARVIS_DAILY_LIMIT = '1';
  await post(w, ann, 'A');
  await work(w.env);
  const first = w.sql('SELECT id, started_at, heard_for FROM barvis_notes');
  const meter = w.sql('SELECT hears FROM ai_days ORDER BY day DESC').hears;
  assert.ok(first.heard_for && meter > 0);
  assert.equal(providers.filter((name) => /deepseek/.test(name)).length, 6);
  failing = false;
  w.advance(B.againMs);
  await work(w.env);
  assert.deepEqual(w.sql('SELECT id, started_at, heard_for FROM barvis_notes'), first);
  assert.deepEqual({ ...w.sql('SELECT state, tries, attempts, why FROM barvis_notes') }, { state: 'done', tries: 2, attempts: 2, why: 'member' });
  assert.equal(providers.filter((name) => /whisper/.test(name)).length, 1);
  assert.ok(w.sql('SELECT hears FROM ai_days ORDER BY day DESC').hears > meter);
});

test('a reclaimed worker reuses completed stages and only the new lease can publish or notify', { timeout: 10_000 }, async () => {
  const AI = model({ takes: { short: 'wrong' } }), { w, ann } = await people(AI, 'ann');
  const id = await post(w, ann, 'A');
  w.env.DB.db.exec(`CREATE TABLE notice_writes (kind TEXT);
    CREATE TRIGGER count_notice_insert AFTER INSERT ON notices BEGIN INSERT INTO notice_writes VALUES (NEW.kind); END;
    CREATE TRIGGER count_notice_update AFTER UPDATE ON notices BEGIN INSERT INTO notice_writes VALUES (NEW.kind); END;`);
  const pause = pauseModel(AI, (_, input) => input.messages?.[1].content.includes('Lines to look at again'));
  const original = work(w.env);
  await pause.entered;
  assert.equal(AI.said.words, 1);
  assert.ok(w.sql('SELECT heard, checkpoints FROM barvis_notes').heard);
  assert.notEqual(w.sql('SELECT checkpoints FROM barvis_notes').checkpoints, '{}');
  assert.equal(await work(w.env), false);
  w.advance(B.lostMs + 1);
  await work(w.env);
  const done = w.sql('SELECT state, result, done_at, attempts, checkpoints FROM barvis_notes');
  assert.equal(done.state, 'done');
  assert.equal(done.attempts, 2);
  assert.equal(done.checkpoints, '{}');
  assert.equal(AI.said.ears, 1);
  assert.equal(AI.said.words, 1);
  pause.release();
  await original;
  await work(w.env);
  assert.deepEqual(w.sql('SELECT state, result, done_at, attempts, checkpoints FROM barvis_notes'), done);
  assert.equal(w.sql("SELECT COUNT(*) n FROM notice_writes WHERE kind = 'barvis'").n, 1);
  assert.equal((await on(w, ann, id)).short.note.automatic, true);
});

for (const [operation, cancel] of [
  ['song opt-out', (w, ann, id) => w.patch(`/v1/tracks/${id}`, ann, { barvis: false })],
  ['account opt-out', (w, ann) => w.patch('/v1/me', ann, { barvisOff: true })],
  ['track deletion', (w, ann, id) => w.del(`/v1/tracks/${id}`, ann)],
]) {
  test(`${operation} fences an in-flight paid review and concurrent cancellation refunds once`, { timeout: 10_000 }, async () => {
    const AI = model(), { w, ann } = await people(AI, 'ann');
    const id = await post(w, ann, 'A');
    w.sql('UPDATE users SET credits = 100 WHERE id = ?', ann.id);
    assert.equal((await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' })).status, 201);
    w.sql("UPDATE barvis_notes SET tries = ? WHERE kind = 'full'", B.tries - 1);
    const pause = pauseModel(AI, (name) => /whisper/.test(name), { fail: true });
    const running = work(w.env);
    await pause.entered;
    w.env.DB.far = true;
    const canceled = await Promise.all([cancel(w, ann, id), cancel(w, ann, id)]);
    assert.ok(canceled.some((r) => r.status === 200));
    pause.release();
    await running;
    assert.equal(AI.said.words + AI.said.deep, 0);
    assert.equal(AI.said.ears, 0, 'the failed provider call cannot be retried after cancellation');
    assert.equal(w.sql("SELECT COUNT(*) n FROM barvis_notes WHERE state = 'gone' AND heard = '' AND result = '' AND checkpoints = '{}'").n, 2);
    assert.equal(w.sql("SELECT COUNT(*) n FROM credit_ledger WHERE reason = 'read_back'").n, 1);
    assert.equal(w.sql('SELECT credits FROM users WHERE id = ?', ann.id).credits, 100);
    assert.equal(w.sql("SELECT COUNT(*) n FROM notices WHERE kind LIKE 'barvis%'").n, 0);
    assert.ok(w.sql('SELECT hears FROM ai_days ORDER BY day DESC').hears > 0, 'the in-flight provider attempt remains charged');
  });
}

test('migration preserves existing reviews and shared meter rows and seeds distinct starts', () => {
  const db = new FakeD1((file, sqlite) => {
    if (!file.startsWith('0037')) return;
    sqlite.exec(`INSERT INTO ai_days (day, hears, writes) VALUES ('2026-12-22', 23, 17);
      INSERT INTO barvis_notes (id, track_id, user_id, kind, why, state, tries, result, heard, created_at, due_at, started_at)
      VALUES ('legacy', 'song', 'artist', 'short', 'first', 'done', 2, '{"by":"Barvis"}', '[]',
        1797897600000, 1797897600000, 1797897600000)`);
  });
  const review = db.db.prepare('SELECT * FROM barvis_notes').get();
  assert.equal(review.state, 'done');
  assert.equal(review.result, '{"by":"Barvis"}');
  assert.equal(review.tries, 2);
  assert.equal(review.heard_for, '');
  assert.deepEqual({ ...db.db.prepare("SELECT hears, writes, review_starts FROM ai_days WHERE day = '2026-12-22'").get() },
    { hears: 23, writes: 17, review_starts: 1 });
});

test('an exhausted stage budget defers across midnight without consuming another daily slot', async () => {
  const AI = model(), { w, ann } = await people(AI, 'ann');
  const id = await post(w, ann, 'A');
  const original = AI.run;
  AI.run = async (name, input) => {
    if (name.includes('whisper')) w.sql('UPDATE ai_days SET hears = ?', RULES.ai.stop);
    return original(name, input);
  };
  await work(w.env);
  assert.deepEqual({ ...w.sql('SELECT state, tries, attempts FROM barvis_notes') }, { state: 'waiting', tries: 0, attempts: 1 });
  assert.equal((await on(w, ann, id)).short.state, 'later');
  assert.equal(AI.said.ears, 1);
  assert.equal(AI.said.styles, 0);
  w.set(Date.UTC(2026, 11, 22));
  await work(w.env);
  assert.equal((await on(w, ann, id)).short.state, 'done');
  assert.equal(AI.said.ears, 1);
  assert.deepEqual(w.env.DB.db.prepare('SELECT review_starts FROM ai_days ORDER BY day').all().map((r) => r.review_starts), [1, 0]);
});

test('replacing audio while inference is running invalidates the publication snapshot and transcription', { timeout: 10_000 }, async () => {
  const AI = model(), { w, ann } = await people(AI, 'ann');
  const id = await post(w, ann, 'A');
  const pause = pauseModel(AI, (_, input) => input.messages?.[1].content.includes('Lines to look at again'));
  const running = work(w.env);
  await pause.entered;
  const old = w.sql('SELECT heard_for FROM barvis_notes').heard_for;
  // Uploads always use a fresh object key. Simulate a linked replacement
  // between the provider response and the publication batch.
  await w.env.MEDIA.put('song/replacement', song);
  w.sql('UPDATE tracks SET audio_key = ? WHERE id = ?', 'song/replacement', id);
  pause.release();
  await running;
  assert.equal((await on(w, ann, id)).short.state, 'waiting');
  assert.equal(w.sql("SELECT COUNT(*) n FROM notices WHERE kind = 'barvis'").n, 0);
  w.advance(B.againMs);
  await work(w.env);
  assert.equal((await on(w, ann, id)).short.state, 'done');
  assert.equal(AI.said.ears, 2);
  assert.notEqual(w.sql('SELECT heard_for FROM barvis_notes').heard_for, old);
});

test('admission, metering and publication work with the actual SQLite UTC clock', async () => {
  const { w, ann } = await people(model(), 'ann');
  w.set(Date.now());
  const id = await post(w, ann, 'Actual clock');
  delete w.env.clock;
  await work(w.env);
  assert.equal((await on(w, ann, id)).short.state, 'done');
  assert.equal(w.sql('SELECT review_starts FROM ai_days').review_starts, 1);
});

test('explicit instrumentals can buy a full measurement review with the existing debit and no inference', async () => {
  let calls = 0;
  const AI = { run: async () => { calls++; throw new Error('instrumental review must use measurements only'); } };
  const { w, ann } = await people(AI, 'ann');
  const id = await post(w, ann, 'Instrumental', { lyrics: '', goingFor: 'Instrumental, with an abrupt stop', facts: { ...FACTS, gaps: [[22, 25]] } });
  w.sql('UPDATE users SET credits = 100 WHERE id = ?', ann.id);
  assert.equal((await on(w, ann, id)).offer.open, true);
  assert.equal((await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full' })).status, 402);
  assert.equal((await w.post(`/v1/tracks/${id}/barvis`, ann, { kind: 'full', with: 'credits' })).status, 201);
  await work(w.env);
  const note = (await on(w, ann, id)).full.note;
  assert.ok(note.numbers.some((n) => n.includes('LUFS')));
  assert.match(note.parts.find((p) => p.name === 'break').does, /0:22 to 0:25/);
  assert.equal(calls, 0);
  assert.equal(w.sql('SELECT credits FROM users WHERE id = ?', ann.id).credits, 100 - B.full.credits);

  const supplied = await post(w, ann, 'Written text', { lyrics: '私は言葉を書いた', goingFor: 'Instrumental, with samples' });
  assert.equal((await on(w, ann, supplied)).offer.open, false, 'a declaration does not override supplied lyrics');
});

test('with BARVIS_LEADS on he goes by what the artist said of the voice, and by the map the device sent', async () => {
  const ai = model({ takes: {} }), { w, ann } = await people(ai, 'ann');
  w.env.BARVIS_LEADS = 'true';
  const BANDS = [-4, -4, -8, -9, -14, -13, -13]; // as they stand in the map
  const map = { v: 1, rows: Array.from({ length: 60 }, (_, i) => [-24, i >= 20 && i < 32 ? -10 : 20, 10, 0, -18]) };
  const id = await post(w, ann, 'Sung', { sound: ['r&b'], writing: [], facts: { ...FACTS, bands: BANDS, map } });
  w.sql(`INSERT INTO music_facts (of_id, source, facet, term, value, sure, version, by_id, at) VALUES (?, 'artist', 'voice', 'sung', '', 0.9, 'hand', NULL, 1)`, id);
  await tick(w);
  const { note } = (await on(w, ann, id)).short;
  assert.equal(note.lead, 'sound');
  const offered = async () => (await w.get('/v1/kinds?v=2', ann)).body;
  assert.deepEqual([(await offered()).each, (await offered()).barvis], [4, 4], 'he goes by every tag');
  assert.match(note.good[0].text, /^At 0:20 the low end drops back, and it returns at 0:32\.$/);
  assert.equal(ai.said.words, 0, 'the words weren’t read');
  // A map that makes no sense is dropped, and the song still goes up with the rest of its numbers.
  const bad = await post(w, ann, 'Odd', { facts: { ...FACTS, map: { v: 1, rows: 'x'.repeat(50_000) } } });
  assert.deepEqual(Object.keys(JSON.parse(w.sql(`SELECT facts FROM tracks WHERE id = ?`, bad).facts)).includes('map'), false);
  // Off, the map isn't kept, and the same song is read as before.
  const off = await people(model({ takes: {} }), 'ann'), two = await post(off.w, off.ann, 'Sung', { sound: ['r&b'], writing: [], facts: { ...FACTS, map } });
  await tick(off.w);
  assert.equal((await on(off.w, off.ann, two)).short.note.lead, undefined);
  assert.equal((await off.w.get('/v1/kinds?v=2', off.ann)).body.barvis, 2);
  assert.equal('map' in JSON.parse(off.w.sql(`SELECT facts FROM tracks WHERE id = ?`, two).facts), false);
});

test('with BARVIS_IDEAS on, how sure the recognizer was stays with the words', async () => {
  const lines = ['the kettle sings at seven every day', 'the paper lands beside the open door', 'my father folds the morning into halves', 'and nobody has asked him what it says'];
  const segments = lines.map((text, i) => ({ start: i * 5, end: i * 5 + 4, text, avg_logprob: -0.2 })), idea = 'End the song on “the paper lands” and cut what follows, so people leave with the morning.';
  const words = { craft: 1, insights: [{ anchors: [{ line: 2, quote: 'the paper lands' }], reading: 'The narrator lets a small thing arrive on its own, so the day starts without anyone choosing it.', test: idea }] };
  const ai = model({ takes: {}, words, segments }), { w, ann } = await people(ai, 'ann');
  w.env.BARVIS_IDEAS = 'true';
  const id = await post(w, ann, 'Heard only', { lyrics: '' });
  await tick(w);
  assert.deepEqual(JSON.parse(w.sql('SELECT heard FROM barvis_notes WHERE track_id = ?', id).heard)[0], [0, 4, lines[0], -0.2]);
  const { note } = (await on(w, ann, id)).short, point = note.fix.find((p) => p.id === 'idea');
  assert.deepEqual([point.quote, point.at, point.text], ['the paper lands', 5, idea]);
  // Off, three things a stretch are kept, as before, and no idea is given.
  const off = await people(model({ takes: {}, words, segments }), 'ann'), two = await post(off.w, off.ann, 'Heard only', { lyrics: '' });
  await tick(off.w);
  assert.equal(JSON.parse(off.w.sql('SELECT heard FROM barvis_notes WHERE track_id = ?', two).heard)[0].length, 3);
  assert.equal((await on(off.w, off.ann, two)).short.note.fix.some((p) => p.id === 'idea'), false);
});
