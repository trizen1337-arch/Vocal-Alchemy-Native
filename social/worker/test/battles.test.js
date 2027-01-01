import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';

const HOUR = 3600_000;
const verse = (w, u, title, more = {}) => w.track(u, title, 60_000, { battle: true, ...more });

/** Listens to both sides as long as a vote needs and votes for [side]. */
async function vote(w, id, u, side) {
  for (const s of ['by', 'to']) {
    await w.post(`/v1/battles/${id}/heard`, u, { side: s, ms: 0 });
    w.advance(31_000);
    await w.post(`/v1/battles/${id}/heard`, u, { side: s, ms: 30_000 });
  }
  return w.post(`/v1/battles/${id}/vote`, u, { side });
}

async function battle(w, a, b) {
  const id = (await w.post('/v1/battles', a, { trackId: await verse(w, a, `${a.handle} verse`), to: b.handle })).body.battle.id;
  await w.post(`/v1/battles/${id}/answer`, b, { trackId: await verse(w, b, `${b.handle} verse`) });
  return id;
}

test('a call-out: their beat, an answer, votes nobody can be led by, a winner and crowns', async () => {
  const w = world();
  const a = await w.user('alpha');
  const b = await w.user('bravo');
  const fans = [];
  for (let i = 0; i < 4; i++) fans.push(await w.user(`fan${i}`));
  const tv = await verse(w, a, 'my verse');
  const made = await w.post('/v1/battles', a, { trackId: tv, to: '@bravo', title: 'Round 1' });
  assert.equal(made.status, 201);
  const id = made.body.battle.id;
  assert.equal(made.body.battle.calledOut.handle, 'bravo');
  assert.deepEqual((await w.get('/v1/activity', b)).body.items.map((n) => [n.kind, n.ref]), [['called_out', id]]);
  // A battle verse is not in the feeds or on the page, and is not handed to judges.
  assert.equal((await w.get('/v1/feed/new', b)).body.tracks.length, 0);
  assert.equal((await w.get('/v1/users/alpha/tracks', b)).body.tracks.length, 0);
  assert.equal((await w.post('/v1/judge/next', b)).body.assignment, null);

  assert.equal((await w.post(`/v1/battles/${id}/answer`, fans[0], { trackId: await verse(w, fans[0], 'me!') })).body.error, 'not_yours');
  assert.equal((await w.post(`/v1/battles/${id}/vote`, fans[0], { side: 'by' })).body.error, 'voting_closed');
  const on = await w.post(`/v1/battles/${id}/answer`, b, { trackId: await verse(w, b, 'your verse') });
  assert.equal(on.body.battle.status, 'voting');
  assert.ok((await w.get('/v1/activity', a)).body.items.some((n) => n.kind === 'battle_on'));

  // Not before both sides were heard, and heard time can't outrun the clock.
  assert.equal((await w.post(`/v1/battles/${id}/vote`, fans[0], { side: 'by' })).body.error, 'keep_listening');
  await w.post(`/v1/battles/${id}/heard`, fans[0], { side: 'by', ms: 0 });
  assert.equal((await w.post(`/v1/battles/${id}/heard`, fans[0], { side: 'by', ms: 30_000 })).body.ready, false);
  // Both at the same time doesn't count double.
  await w.post(`/v1/battles/${id}/heard`, fans[0], { side: 'to', ms: 0 });
  w.advance(31_000);
  const one = (await w.post(`/v1/battles/${id}/heard`, fans[0], { side: 'by', ms: 30_000 })).body;
  const two = (await w.post(`/v1/battles/${id}/heard`, fans[0], { side: 'to', ms: 30_000 })).body;
  assert.deepEqual([one.ready, two.ready], [true, false]);
  w.advance(31_000);
  assert.equal((await w.post(`/v1/battles/${id}/heard`, fans[0], { side: 'to', ms: 30_000 })).body.ready, true);

  assert.equal((await w.get(`/v1/battles/${id}`, fans[0])).body.battle.byShare, null);
  const voted = (await w.post(`/v1/battles/${id}/vote`, fans[0], { side: 'by' })).body.battle;
  assert.deepEqual([voted.yourVote, voted.byShare, voted.votes], ['by', 1, 1]);
  assert.equal((await w.post(`/v1/battles/${id}/vote`, fans[0], { side: 'to' })).body.error, 'already_voted');
  assert.equal((await w.post(`/v1/battles/${id}/vote`, a, { side: 'by' })).body.error, 'self');
  assert.equal((await w.get(`/v1/battles/${id}`, fans[1])).body.battle.byShare, null);
  assert.equal((await vote(w, id, fans[1], 'by')).body.battle.votes, 2);
  await vote(w, id, fans[2], 'to');

  w.advance(49 * HOUR);
  const done = (await w.get(`/v1/battles/${id}`, fans[3])).body.battle;
  assert.deepEqual([done.status, done.winner, Math.round(done.byShare * 100)], ['done', 'by', 67]);
  assert.equal((await w.get('/v1/users/alpha', b)).body.user.crowns, 3);
  assert.deepEqual((await w.get('/v1/users/bravo', a)).body.user.battles, { n: 1, wins: 0, losses: 1 });
  assert.ok((await w.get('/v1/activity', a)).body.items.some((n) => n.kind === 'battle_won' && n.body === '67'));
  assert.ok((await w.get('/v1/activity', b)).body.items.some((n) => n.kind === 'battle_lost' && n.body === '33'));
  // Counting twice changes nothing.
  w.env.DB.db.exec(`UPDATE battles SET status = 'voting'; DELETE FROM cache`);
  await w.get('/v1/battles?tab=live', a);
  assert.equal((await w.get('/v1/users/alpha', b)).body.user.crowns, 3);
});

test('an open call: whoever answers first, and lists for each stage', async () => {
  const w = world();
  const a = await w.user('alpha');
  const b = await w.user('bravo');
  const c = await w.user('carol');
  const id = (await w.post('/v1/battles', a, { trackId: await verse(w, a, 'anyone?') })).body.battle.id;
  assert.deepEqual((await w.get('/v1/battles?tab=open', b)).body.battles.map((x) => x.id), [id]);
  assert.equal((await w.post(`/v1/battles/${id}/answer`, a, { trackId: await verse(w, a, 'me again') })).body.error, 'self');
  const [vb, vc] = [await verse(w, b, 'b'), await verse(w, c, 'c')];
  w.env.DB.far = true;
  const both = await Promise.all([w.post(`/v1/battles/${id}/answer`, b, { trackId: vb }), w.post(`/v1/battles/${id}/answer`, c, { trackId: vc })]);
  assert.deepEqual(both.map((r) => r.status).sort(), [200, 409]);
  assert.equal((await w.get('/v1/battles?tab=live', c)).body.battles.length, 1);
  assert.equal((await w.get('/v1/battles?tab=mine', a)).body.battles.length, 1);
  assert.equal((await w.get('/v1/feed/hot?battles=1', c)).body.battles.length, 1);
  assert.equal((await w.get('/v1/feed/new?battles=1', c)).body.battles.length, 1);
});

test('saying no, taking it back, running out of time, and a verse that disappears', async () => {
  const w = world();
  const a = await w.user('alpha');
  const b = await w.user('bravo');
  const call = async (title) => (await w.post('/v1/battles', a, { trackId: await verse(w, a, title), to: 'bravo' })).body.battle;
  const no = await call('no');
  assert.equal((await w.post(`/v1/battles/${no.id}/decline`, a)).body.error, 'not_yours');
  await w.post(`/v1/battles/${no.id}/decline`, b);
  assert.ok((await w.get('/v1/activity', a)).body.items.some((n) => n.kind === 'battle_declined'));
  const back = await call('back');
  await w.del(`/v1/battles/${back.id}`, a);
  assert.equal((await w.get('/v1/activity', b)).body.items.filter((n) => n.ref === back.id).length, 0);
  const late = await call('late');
  w.advance(73 * HOUR);
  await w.get('/v1/pulse', b);
  assert.equal((await w.get(`/v1/battles/${late.id}`, a)).body.battle.status, 'expired');
  const [x, y, z] = [await call('1'), await call('2'), await call('3')];
  assert.equal((await w.post('/v1/battles', a, { trackId: await verse(w, a, '4'), to: 'bravo' })).body.error, 'battle_limit');
  assert.equal((await w.post('/v1/battles', a, { trackId: x.by.id, to: 'bravo' })).body.error, 'battle_limit');
  await w.del(`/v1/tracks/${x.by.id}`, a);
  assert.equal((await w.get(`/v1/battles/${x.id}`, a)).body.battle.status, 'cancelled');
  assert.equal((await w.post('/v1/battles', a, { trackId: y.by.id })).body.error, 'track_in_battle');
  assert.ok(z);
});

test('blocks: no calls, no answers, no votes seen', async () => {
  const w = world();
  const a = await w.user('alpha');
  const b = await w.user('bravo');
  const c = await w.user('carol');
  const id = await battle(w, a, b);
  await w.put('/v1/users/alpha/block', c);
  assert.equal((await w.get('/v1/battles', c)).body.battles.length, 0);
  assert.equal((await w.get(`/v1/battles/${id}`, c)).status, 404);
  assert.equal((await w.post('/v1/battles', a, { trackId: await verse(w, a, 'hey'), to: 'carol' })).status, 404);
  assert.equal((await w.post(`/v1/battles/${id}/comments`, c, { body: 'boo' })).status, 404);
});

test('a vote from one side’s own crew counts half, a tie pays nobody, comments work', async () => {
  const w = world();
  const a = await w.user('alpha');
  const b = await w.user('bravo');
  const mate = await w.user('mate');
  const fan = await w.user('fan');
  await w.post('/v1/crews', a, { name: 'Alphas', slug: 'alphas' });
  await w.post('/v1/crews/join', mate, { code: (await w.get('/v1/crews/alphas', a)).body.crew.inviteCode });
  const id = await battle(w, a, b);
  await vote(w, id, mate, 'by');
  assert.equal(Math.round((await vote(w, id, fan, 'to')).body.battle.byShare * 100), 33);
  const cid = (await w.post(`/v1/battles/${id}/comments`, fan, { body: 'close one' })).body.id;
  assert.equal((await w.get(`/v1/battles/${id}/comments`, a)).body.comments[0].id, cid);
  assert.equal((await w.get(`/v1/battles/${id}`, a)).body.battle.comments, 1);
  await w.del(`/v1/comments/${cid}`, fan);
  assert.equal((await w.get(`/v1/battles/${id}`, a)).body.battle.comments, 0);
  // Fewer than three votes: a result, but no crowns for a friend's click.
  w.advance(49 * HOUR);
  assert.equal((await w.get(`/v1/battles/${id}`, a)).body.battle.winner, 'to');
  assert.equal((await w.get('/v1/users/bravo', a)).body.user.crowns, 0);
  const tie = await battle(w, a, b);
  w.advance(49 * HOUR);
  assert.equal((await w.get(`/v1/battles/${tie}`, a)).body.battle.winner, 'draw');
  assert.deepEqual((await w.get('/v1/top/battlers?when=all', a)).body.entries.map((e) => e.artist.handle), ['bravo', 'alpha']);
  assert.equal((await w.get('/v1/top/battles', a)).body.entries.length, 1);
});

test('a blind call: nobody hears the verse before it is answered, then both open', async () => {
  const w = world(), a = await w.user('alpha'), b = await w.user('bravo'), fan = await w.user('fan'), mod = await w.user('mod');
  w.sql(`UPDATE users SET role = 'mod' WHERE id = '${mod.id}'`);
  assert.equal((await w.get('/v1/features')).body.blindBattles, true);
  const words = { battle: true, lyrics: 'nobody reads this yet', description: 'about them', peaks: 'abcd' };
  const send = async (title, to, blind = true) => { const t = await w.track(a, title, 60_000, words); return { t, id: (await w.post('/v1/battles', a, { trackId: t, to, blind })).body.battle.id }; };
  const heardBy = async (x, u) => [!!(await w.get(`/v1/battles/${x.id}`, u)).body.battle.by.audio, (await w.get(`/v1/media/${x.t}/audio`, u)).status === 200];
  const { t, id } = await send('under wraps', 'bravo');

  for (const u of [b, fan, mod]) {
    const seen = (await w.get(`/v1/battles/${id}`, u)).body.battle;
    assert.deepEqual([seen.blind, seen.by.sealed, seen.by.title, seen.by.audio, seen.by.preview, seen.by.peaks, seen.by.description], [true, true, 'under wraps', null, null, '', '']);
    for (const at of [`/v1/media/${t}/audio`, `/v1/media/${t}/preview`, `/v1/tracks/${t}`, `/v1/tracks/${t}/comments`]) assert.equal((await w.get(at, u)).body.error, 'sealed', `${u.handle} ${at}`);
    assert.ok(!JSON.stringify((await w.get('/v1/battles?tab=open', u)).body).includes('nobody reads this yet'));
  }
  assert.notEqual((await w.get(`/v1/media/${t}/audio`)).status, 200, 'not without an account either');
  assert.deepEqual(await heardBy({ t, id }, a), [true, true], 'their own');

  await w.post(`/v1/battles/${id}/answer`, b, { trackId: await verse(w, b, 'back at you') });
  for (const u of [b, fan, mod]) assert.deepEqual(await heardBy({ t, id }, u), [true, true]);
  assert.equal((await w.get(`/v1/battles/${id}`, fan)).body.battle.by.sealed, undefined);

  // Passed on, taken back or run out, it stays closed.
  const passed = await send('passed on', 'bravo'); await w.post(`/v1/battles/${passed.id}/decline`, b);
  assert.deepEqual(await heardBy(passed, b), [false, false]);
  const back = await send('taken back'); await w.call('DELETE', `/v1/battles/${back.id}`, { token: a.token });
  assert.deepEqual(await heardBy(back, fan), [false, false]);
  // Out in the open in a later one, it is open.
  assert.equal((await w.post('/v1/battles', a, { trackId: passed.t })).status, 201);
  assert.equal((await w.get(`/v1/media/${passed.t}/audio`, fan)).status, 200);
});

test('a blind call tells whoever was called out what to do, for as long as they can, and takes an answer on any beat', async () => {
  const w = world(), a = await w.user('alpha'), b = await w.user('bravo'), fan = await w.user('fan');
  const call = async (title) => { const t = await verse(w, a, title); return { t, id: (await w.post('/v1/battles', a, { trackId: t, to: 'bravo', blind: true })).body.battle.id }; };
  const told = async (x, u) => { const r = await w.get(`/v1/media/${x.t}/audio`, u); assert.deepEqual([r.status, r.body.error], [403, 'sealed']); return r.body.message; };
  const first = await call('first'), todo = /^This battle is blind\. Send your answer and both verses open together\. Any beat works/, shut = /^Nobody hears this one until/;
  assert.match(await told(first, b), todo);
  assert.match(await told(first, fan), shut);
  // The call is on one beat and the answer on another.
  const beat = async (u, title) => { const id = (await w.post('/v1/beats', u, { title, durationMs: 90_000, rightsOk: true })).body.id; assert.equal((await w.call('PUT', `/v1/beats/${id}/audio`, { token: u.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } })).status, 200); assert.equal((await w.post(`/v1/beats/${id}/publish`, u, {})).status, 200); return id; };
  w.sql(`UPDATE battles SET beat_id = '${await beat(a, 'theirs')}' WHERE id = '${first.id}'`);
  const answer = await verse(w, b, 'on my own beat', { beatId: await beat(b, 'mine') });
  assert.equal((await w.post(`/v1/battles/${first.id}/answer`, b, { trackId: answer })).status, 200);
  assert.equal((await w.get(`/v1/media/${first.t}/audio`, b)).status, 200);

  const second = await call('second');
  await w.post(`/v1/battles/${second.id}/decline`, b);
  assert.match(await told(second, b), shut, 'passed on, there is nothing left to answer');
});

test('a blind call: what was reported the team hears, a song that is out can’t be blind, and an older app sends it open', async () => {
  const w = world(), a = await w.user('alpha'), fan = await w.user('fan'), mod = await w.user('mod');
  w.sql(`UPDATE users SET role = 'mod' WHERE id = '${mod.id}'`);
  const t = await verse(w, a, 'closed'), id = (await w.post('/v1/battles', a, { trackId: t, blind: true })).body.battle.id;
  await w.post('/v1/reports', fan, { targetType: 'battle', targetId: id, reason: 'spam' });
  assert.equal((await w.get(`/v1/media/${t}/audio`, mod)).status, 200);
  assert.ok((await w.get(`/v1/battles/${id}`, mod)).body.battle.by.audio);
  assert.equal((await w.get(`/v1/media/${t}/audio`, fan)).body.error, 'sealed', 'a report opens it to nobody else');

  const out = await w.track(a, 'out already', 60_000);
  assert.equal((await w.post('/v1/battles', a, { trackId: out, blind: true })).body.error, 'not_blind');
  assert.equal((await w.post('/v1/battles', a, { trackId: out })).status, 201);
  const old = await verse(w, a, 'from an older app'), open = (await w.post('/v1/battles', a, { trackId: old })).body.battle;
  assert.equal(open.blind, false);
  assert.equal((await w.get(`/v1/media/${old}/audio`, fan)).status, 200);
});
