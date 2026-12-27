// Hot for credits and for other people's songs, gifts, and the review by a
// person of the team.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { wrongCounts } from './counts.js';
import { RULES } from '../src/rules.js';
import { form, KINDS } from '../src/reviewform.js';

const HOUR = 3600_000, DAY = 24 * HOUR, T = RULES.teamReview;
const credits = (w, u) => w.sql(`SELECT credits c FROM users WHERE id = ?`, u.id).c;
const rich = (w, u, n) => w.env.DB.db.exec(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES ('l${Math.random()}', '${u.id}', ${n} - (SELECT credits FROM users WHERE id = '${u.id}'), 'test', '2026-01-01', 0); UPDATE users SET credits = ${n} WHERE id = '${u.id}'`);
const fine = (w) => assert.deepEqual(wrongCounts(w.env.DB.db), []);
const kinds = async (w, u) => (await w.get('/v1/activity?feedback=1&shared=1&cypher=1&barvis=1', u)).body.items.map((x) => x.kind);

test('Hot, for somebody else: with their free sends, the artist hears of it and can switch it off', async () => {
  const w = world();
  const a = await w.user('artist'), f = await w.user('fan'), g = await w.user('foe');
  const one = await w.track(a, 'one'), two = await w.track(a, 'two');
  const s = (await w.get(`/v1/push?track=${one}`, f)).body;
  assert.deepEqual([s.available, s.song.mine, s.song.allowed, s.song.freeOk, s.song.artist], [true, false, true, true, 'artist']);
  assert.equal((await w.post(`/v1/tracks/${one}/push`, f)).status, 201);
  assert.ok((await kinds(w, a)).includes('sentup'));
  assert.ok(!(await w.get('/v1/activity', a)).body.items.some((x) => x.kind === 'sentup'), 'an app from before does not hear of what it cannot say');
  assert.equal((await w.post(`/v1/tracks/${one}/push`, a)).body.error, 'already_pushed');
  // It was the fan's send, not the artist's.
  assert.equal((await w.get('/v1/push', a)).body.available, true);
  assert.equal((await w.get('/v1/push', f)).body.available, false);
  // Blocked, and not wanted.
  await w.put('/v1/users/foe/block', a);
  assert.equal((await w.post(`/v1/tracks/${two}/push`, g)).status, 404);
  assert.equal((await w.patch('/v1/me', a, { othersMaySend: false })).body.user.othersMaySend, false);
  const h = await w.user('later');
  assert.equal((await w.post(`/v1/tracks/${two}/push`, h)).body.error, 'not_wanted');
  assert.equal((await w.post(`/v1/tracks/${two}/push`, a)).status, 201, 'their own they can always send');
  fine(w);
});

test('second accounts do not fill Hot with one artist: only so many free sends a week from others', async () => {
  const w = world();
  const a = await w.user('artist');
  const songs = []; for (let i = 0; i < 6; i++) songs.push(await w.track(a, `s${i}`));
  const got = []; for (let i = 0; i < 5; i++) got.push((await w.post(`/v1/tracks/${songs[i]}/push`, await w.user(`alt${i}`))).status);
  assert.deepEqual(got, [201, 201, 201, 409, 409]);
  assert.equal((await w.post(`/v1/tracks/${songs[5]}/push`, a)).status, 201);
});

test('out of free sends: what it costs, what is there, and room to be seen', async () => {
  const w = world();
  const a = await w.user('artist'), b = await w.user('fan');
  const one = await w.track(a, 'one'), two = await w.track(a, 'two');
  await w.post(`/v1/tracks/${one}/push`, a);
  let s = (await w.get(`/v1/push?track=${two}`, a)).body;
  assert.deepEqual([s.available, s.creditCost, s.credits, s.song.room], [false, RULES.creditPushCost, 0, false]);
  for (let i = 0; i < 4; i++) await w.track(b, `other ${i}`);
  w.advance(3 * 60_000);
  rich(w, a, 25);
  s = (await w.get(`/v1/push?track=${two}`, a)).body;
  assert.deepEqual([s.credits, s.song.room, s.creditPushesLeft], [25, true, RULES.creditPushesPerWeek]);
  assert.equal((await w.post(`/v1/tracks/${two}/push`, a, { with: 'credits' })).body.credits, 5);
});

test('a gift for credits: adds to what they have, by name or without one, and never twice for one price', async () => {
  const w = world();
  const a = await w.user('giver'), b = await w.user('friend');
  rich(w, a, 600);
  const g = (await w.get('/v1/gift/friend', a)).body;
  assert.deepEqual([g.to.handle, g.sizes.map((s) => s.credits), g.card, g.enough], ['friend', [120, 400], null, false]);
  assert.equal((await w.get('/v1/gift/giver', a)).body.error, 'yourself');
  assert.equal((await w.post('/v1/gift/friend', a, { days: 30 })).body.credits, 200);
  const first = w.sql(`SELECT premium_until p FROM users WHERE id = ?`, b.id).p;
  assert.equal(first, w.now() + 30 * DAY);
  assert.equal((await w.post('/v1/gift/friend', a, { days: 7, quiet: true })).status, 201);
  assert.equal(w.sql(`SELECT premium_until p FROM users WHERE id = ?`, b.id).p, first + 7 * DAY);
  assert.equal((await w.post('/v1/gift/friend', a, { days: 7 })).body.error, 'not_enough_credits');
  assert.equal(credits(w, a), 80);
  const said = (await w.get('/v1/activity?feedback=1', b)).body.items;
  assert.deepEqual(said.map((x) => [x.kind, x.who?.handle ?? null, x.body]).sort(), [['gifted', 'giver', '30'], ['gifted_quiet', null, '7']]);
  await w.put('/v1/users/giver/block', b);
  assert.equal((await w.post('/v1/gift/friend', a, { days: 7 })).status, 404);
  fine(w);
});

const WORDS = {
  writing: ['The story about the bus at night is clear, and the line with the window lands', 'Second verse repeats what the first one said about money'],
  delivery: ['You sound tired in the hook but wide awake from the second verse on', 'The whisper before the drop makes me lean in'],
  flow: ['The triplets at the start sit right in the pocket, then it stays there too long', 'You rush the end of nearly every fourth bar'],
  beat: ['Those keys and your low voice belong together, the flute gets in the way', 'The drums leave no air for your voice in the hook'],
  mix: ['The voice is buried once the bass comes in, turn it up by two', 'The snare hurts on headphones, take some top off it'],
  replay: ['I went back for the hook twice, the outro is what I would skip', 'One time was enough for now because nothing changes after the middle'],
};
const review = (n = 0, more = {}) => ({
  kind: 'rap', marks: Object.fromEntries(KINDS.rap.parts.map((p, i) => [p, 1 + ((i + n) % 5)])), words: Object.fromEntries(KINDS.rap.parts.map((p) => [p, WORDS[p][n]])),
  moments: [{ at: 42_000, text: 'the second verse comes in' }], best: ['The picture of the bus and the empty street', 'That whisper right before the beat drops'][n], fix: ['Bring the voice up over the bass in the hook', 'Leave a breath at the end of every fourth bar'][n], feature: false, ...more,
});
/** Listens to [ms] of it in steps, as a player would. */
async function listen(w, u, id, ms) {
  let r;
  for (let at = 0; at < ms;) { w.advance(5000); at += 5000; r = await w.post(`/v1/team/reviews/${id}/ping`, u, { positionMs: Math.min(at, 180_000) }); }
  return r.body;
}
async function office() {
  const w = world();
  const boss = await w.user('boss'); w.lockOwner();
  const mod = await w.user('mod_one'), a = await w.user('artist');
  assert.equal((await w.post('/v1/admin/roles', boss, { handle: 'mod_one', role: 'mod' })).status, 200);
  rich(w, a, 1000);
  return { w, boss, mod, a, song: await w.track(a, 'Night bus', 180_000) };
}

test('a review by the team, from paying for it to reading it', async () => {
  const { w, boss, mod, a, song } = await office();
  const p = (await w.get(`/v1/tracks/${song}/review`, a)).body;
  assert.deepEqual([p.price, p.hours, p.canAsk, p.done], [T.credits, T.hours, true, []]);
  assert.equal((await w.get(`/v1/tracks/${song}/review`, mod)).status, 404, 'only its artist');
  const asked = await w.post(`/v1/tracks/${song}/review`, a);
  assert.deepEqual([asked.status, asked.body.credits, asked.body.running.status], [201, 1000 - T.credits, 'waiting']);
  assert.equal((await w.post(`/v1/tracks/${song}/review`, a)).body.error, 'review_on');
  assert.equal(credits(w, a), 1000 - T.credits);
  // The whole team hears of it, and only the team sees the line.
  assert.ok((await kinds(w, mod)).includes('teamreview_new') && (await kinds(w, boss)).includes('teamreview_new'));
  assert.equal((await w.get('/v1/team/reviews', a)).status, 403);
  assert.equal((await w.get('/v1/me', mod)).body.user.waiting, 1);
  const [r] = (await w.get('/v1/team/reviews', mod)).body.waiting;
  assert.deepEqual([r.title, r.artist.handle], ['Night bus', 'artist']);

  // No page before the song is heard, whatever the slider says.
  const got = (await w.post(`/v1/team/reviews/${r.id}/take`, mod)).body;
  assert.equal(got.form, null);
  assert.equal((await w.post(`/v1/team/reviews/${r.id}/take`, boss)).body.error, 'taken');
  assert.equal((await w.del(`/v1/tracks/${song}/review`, a)).body.error, 'taken');
  assert.equal((await w.get(`/v1/tracks/${song}/review`, a)).body.running.status, 'taken');
  assert.equal((await w.post(`/v1/team/reviews/${r.id}/ping`, mod, { positionMs: 180_000 })).body.form, null);
  assert.equal((await w.post(`/v1/team/reviews/${r.id}`, mod, review())).body.error, 'not_heard');
  w.advance(5 * HOUR); // left it open over lunch
  assert.equal((await w.post(`/v1/team/reviews/${r.id}/ping`, mod, { positionMs: 180_000 })).body.form, null);
  const heard = await listen(w, mod, r.id, 185_000);
  assert.deepEqual(heard.form, JSON.parse(JSON.stringify(form())));

  // What doesn't make a review.
  const no = async (more) => (await w.post(`/v1/team/reviews/${r.id}`, mod, review(0, more))).body;
  assert.equal((await no({ moments: [] })).error, 'no_moment');
  assert.equal((await no({ words: { ...review().words, mix: 'fire bro' } })).error, 'too_short');
  assert.equal((await no({ marks: { ...review().marks, flow: 6 } })).error, 'bad_field');
  assert.equal((await no({ words: { ...review().words, mix: WORDS.writing[0] } })).error, 'said_twice');
  assert.equal((await no({ fix: 'you are talentless trash, quit rapping now' })).error, 'unkind');

  assert.equal((await w.post(`/v1/team/reviews/${r.id}`, mod, review(0, { feature: true }))).status, 201);
  const d = (await w.get(`/v1/tracks/${song}/review`, a)).body.done[0];
  assert.deepEqual([d.by.handle, d.shortlisted, d.parts.length, d.moments[0].at, d.fix], ['mod_one', true, 6, 42_000, review().fix]);
  assert.equal(d.parts[0].means, form().kinds[0].parts[0].steps[0]);
  assert.ok((await kinds(w, a)).includes('teamreview'));
  await w.put(`/v1/team/reviews/${d.id}/helped`, a, { yes: true });
  assert.ok((await kinds(w, mod)).includes('teamreview_helped'));

  // It is no rating, and featuring stays something a person decides.
  const t = w.sql(`SELECT judged_count j, rate_w r, plays_n p, featured_at f FROM tracks WHERE id = ?`, song);
  assert.deepEqual([t.j, t.r, t.p, t.f], [0, 0, 0, null]);
  assert.deepEqual((await w.get('/v1/team/reviews', boss)).body.shortlist.map((x) => [x.title, x.review.by.handle]), [['Night bus', 'mod_one']]);
  assert.equal((await w.del(`/v1/team/shortlist/${d.id}`, mod)).status, 403);
  await w.del(`/v1/team/shortlist/${d.id}`, boss);
  assert.deepEqual((await w.get('/v1/team/reviews', boss)).body.shortlist, []);
  fine(w);
});

test('the same words on another song are no review', async () => {
  const { w, mod, a, song } = await office();
  const other = await w.track(a, 'Day bus', 180_000);
  for (const [s, n] of [[song, 0], [other, 0]]) {
    await w.post(`/v1/tracks/${s}/review`, a);
    const [r] = (await w.get('/v1/team/reviews', mod)).body.waiting;
    await w.post(`/v1/team/reviews/${r.id}/take`, mod);
    await listen(w, mod, r.id, 185_000);
    const sent = await w.post(`/v1/team/reviews/${r.id}`, mod, review(n));
    if (s === song) { assert.equal(sent.status, 201); continue; }
    assert.equal(sent.body.error, 'used_before');
    // A word changed here and there is still the same one.
    assert.equal((await w.post(`/v1/team/reviews/${r.id}`, mod, review(1, { best: 'The picture of the bus and that empty street' }))).body.error, 'used_before');
    assert.equal((await w.post(`/v1/team/reviews/${r.id}`, mod, review(1))).status, 201);
  }
});

test('not done in time: the credits come back by themselves, once', async () => {
  const { w, mod, a, song } = await office();
  await w.post(`/v1/tracks/${song}/review`, a);
  const [r] = (await w.get('/v1/team/reviews', mod)).body.waiting;
  await w.post(`/v1/team/reviews/${r.id}/take`, mod);
  // Taken and left: back into the line after a day.
  w.advance(25 * HOUR); await w.get('/v1/pulse', a);
  assert.equal((await w.get('/v1/team/reviews', mod)).body.waiting.length, 1);
  w.advance(48 * HOUR); await w.get('/v1/pulse', a); w.advance(10 * 60_000); await w.get('/v1/pulse', a);
  assert.equal(credits(w, a), 1000);
  assert.ok((await kinds(w, a)).includes('teamreview_late'));
  const p = (await w.get(`/v1/tracks/${song}/review`, a)).body;
  assert.deepEqual([p.running, p.missed, p.canAsk], [null, { credits: T.credits }, true]);
  assert.equal((await w.post(`/v1/team/reviews/${r.id}/take`, mod)).status, 409);
  // Called off before anybody had it, and a song that was taken down.
  await w.post(`/v1/tracks/${song}/review`, a);
  assert.equal((await w.del(`/v1/tracks/${song}/review`, a)).body.credits, 1000);
  await w.post(`/v1/tracks/${song}/review`, a);
  await w.del(`/v1/tracks/${song}`, a);
  w.advance(10 * 60_000); await w.get('/v1/pulse', a);
  assert.equal(credits(w, a), 1000);
  fine(w);
});

test('nobody reviews their own song or one they are on, and no more is sold than the team can hear', async () => {
  const { w, boss, mod, a } = await office();
  const own = await w.track(mod, 'Mine', 180_000);
  rich(w, mod, 1000);
  await w.post(`/v1/tracks/${own}/review`, mod);
  assert.equal((await w.get('/v1/team/reviews', mod)).body.waiting.length, 0);
  assert.equal((await w.get('/v1/team/reviews', boss)).body.waiting.length, 1);
  const id = w.sql(`SELECT id FROM team_reviews`).id;
  assert.equal((await w.post(`/v1/team/reviews/${id}/take`, mod)).status, 409);
  // Alone on the team: nobody could.
  await w.put('/v1/users/boss/block', a); await w.put('/v1/users/mod_one/block', a);
  const lone = await w.track(a, 'Alone', 180_000);
  assert.deepEqual([(await w.get(`/v1/tracks/${lone}/review`, a)).body.why, (await w.post(`/v1/tracks/${lone}/review`, a)).body.error, credits(w, a)], ['nobody', 'nobody', 1000]);
  await w.del('/v1/users/boss/block', a);
  w.env.DB.db.exec(`WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < ${T.openMost - 1}) INSERT INTO team_reviews (id, track_id, user_id, cost, created_at, due_at) SELECT 'x' || i, 't' || i, 'u', 0, 0, 9e15 FROM n`);
  assert.deepEqual([(await w.get(`/v1/tracks/${lone}/review`, a)).body.why, (await w.post(`/v1/tracks/${lone}/review`, a)).body.error, credits(w, a)], ['full', 'line_full', 1000]);
});
