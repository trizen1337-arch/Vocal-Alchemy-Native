import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world } from './harness.js';
import { scheduled } from '../src/index.js';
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
  for (let i = 0; i < B.perDay; i++) w.sql(`INSERT INTO barvis_notes (id, track_id, user_id, kind, why, state, created_at, due_at, started_at) VALUES (?, ?, 'u_x', 'short', 'member', 'done', ?, ?, ?)`, `bv_${i}`, `t_${i}`, t, t, t);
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
