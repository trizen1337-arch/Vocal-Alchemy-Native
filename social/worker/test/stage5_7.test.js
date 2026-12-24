import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { oggOpus } from './fakes.js';
import { DAY } from '../src/util.js';

test('crews: create, join by code, crew page, one crew push a week', async () => {
  const w = world();
  const owner = await w.user('sots');
  const mate = await w.user('mate');
  const outsider = await w.user('outsider');
  const c = await w.call('POST', '/v1/crews', { token: owner.token, json: { name: 'Unity Among Humans', slug: 'unity' } });
  assert.equal(c.status, 201);
  const code = c.body.crew.inviteCode;
  assert.equal((await w.call('GET', '/v1/crews/unity', { token: outsider.token })).body.crew.inviteCode, undefined);
  await w.call('POST', '/v1/crews/join', { token: mate.token, json: { code } });
  const page = await w.call('GET', '/v1/crews/unity', { token: mate.token });
  assert.deepEqual(page.body.crew.members.map((m) => m.handle), ['sots', 'mate']);

  const tid = await w.track(mate, 'crew song');
  const otid = await w.track(outsider, 'not crew');
  assert.equal((await w.call('POST', '/v1/crews/unity/push', { token: owner.token, json: { trackId: otid } })).status, 404);
  assert.equal((await w.call('POST', '/v1/crews/unity/push', { token: owner.token, json: { trackId: tid } })).status, 201);
  assert.equal((await w.call('POST', '/v1/crews/unity/push', { token: mate.token, json: { trackId: tid } })).body.error, 'push_used');
  const hot = await w.call('GET', '/v1/feed/hot', { token: outsider.token });
  assert.equal(hot.body.tracks.find((t) => t.id === tid).slot, 'crew');
});

test('a crew sign-up code makes the account and adds it to the crew', async () => {
  const w = world();
  const owner = await w.user('sots');
  await w.call('POST', '/v1/crews', { token: owner.token, json: { name: 'Crew', slug: 'crew' } });
  const inv = await w.call('POST', '/v1/crews/crew/invites', { token: owner.token });
  const r = await w.call('POST', '/v1/signup', { json: { handle: 'newmate', key: keyOf('test-pass-123'), ageOk: true, inviteCode: inv.body.code } });
  assert.equal(r.status, 201);
  const mine = await w.call('GET', '/v1/crews', { token: r.body.token });
  assert.deepEqual(mine.body.crews.map((c) => c.slug), ['crew']);
});

test('contests: cleared beat only, entries made during it, standings by judged rating', async () => {
  const w = world();
  const admin = await w.user('owner');
  const a = await w.user('artist');
  const b = await w.user('rival');
  const before = await w.track(a, 'old song');
  w.advance(1000);
  const bad = await w.call('POST', '/v1/admin/contests', { token: admin.token, json: { title: 'Week 1', startsAt: w.now(), endsAt: w.now() + 7 * DAY } });
  assert.equal(bad.body.error, 'beat_not_cleared');
  const c = await w.call('POST', '/v1/admin/contests', { token: admin.token, json: { title: 'Week 1', startsAt: w.now(), endsAt: w.now() + 7 * DAY, beatCleared: true, prize: 'Featured spot' } });
  assert.equal(c.status, 201);
  await w.call('PUT', c.body.beatUpload, { token: admin.token, bytes: oggOpus(500), headers: { 'content-type': 'audio/ogg' } });
  assert.equal((await w.call('GET', `/v1/contests/${c.body.id}/beat`, { token: a.token })).status, 200);
  assert.equal((await w.call('POST', `/v1/contests/${c.body.id}/enter`, { token: a.token, json: { trackId: before } })).body.error, 'made_before_contest');
  w.advance(1000);
  const ta = await w.track(a, 'entry a');
  const tb = await w.track(b, 'entry b');
  assert.equal((await w.call('POST', `/v1/contests/${c.body.id}/enter`, { token: a.token, json: { trackId: ta } })).status, 201);
  assert.equal((await w.call('POST', `/v1/contests/${c.body.id}/enter`, { token: b.token, json: { trackId: tb } })).status, 201);
  for (let i = 0; i < 5; i++) {
    await w.env.DB.prepare(`INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, week, created_at) VALUES (?, ?, 'j', ?, ?, 9, 1, 'w', ?)`)
      .bind(`jb${i}`, `ab${i}`, tb, b.id, w.now()).run();
  }
  const s = await w.call('GET', `/v1/contests/${c.body.id}`, { token: a.token });
  assert.deepEqual(s.body.entries.map((e) => e.track.title), ['entry b', 'entry a']);
  w.advance(8 * DAY);
  const late = await w.track(a, 'late');
  assert.equal((await w.call('POST', `/v1/contests/${c.body.id}/enter`, { token: a.token, json: { trackId: late } })).body.error, 'contest_closed');
});

test('collab: only connected people, one turn at a time', async () => {
  const w = world();
  const prod = await w.user('producer');
  const rapper = await w.user('rapper');
  const stranger = await w.user('stranger');
  // Someone you don't know has to say yes first, and nothing is sent before that.
  const ask = await w.call('POST', '/v1/collabs', { token: prod.token, json: { partner: 'rapper', title: 'Cold ask' } });
  assert.equal(ask.body.collab.status, 'asked');
  assert.equal((await w.call('PUT', `/v1/collabs/${ask.body.collab.id}/files?kind=beat&name=b.wav`, { token: prod.token, bytes: new Uint8Array(10) })).body.error, 'collab_done');
  assert.equal((await w.call('POST', `/v1/collabs/${ask.body.collab.id}/answer`, { token: prod.token, json: { yes: true } })).status, 409);
  assert.equal((await w.call('POST', `/v1/collabs/${ask.body.collab.id}/answer`, { token: rapper.token, json: { yes: true } })).body.collab.status, 'open');
  await w.call('PUT', '/v1/users/rapper/follow', { token: prod.token });
  await w.call('PUT', '/v1/users/producer/follow', { token: rapper.token });
  const c = await w.call('POST', '/v1/collabs', { token: prod.token, json: { partner: 'rapper', title: 'Beat 1' } });
  assert.equal(c.status, 201);
  const id = c.body.collab.id;
  const file = new Uint8Array(1000);
  assert.equal((await w.call('PUT', `/v1/collabs/${id}/files?kind=take&name=verse.wav`, { token: rapper.token, bytes: file })).body.error, 'not_your_turn');
  assert.equal((await w.call('PUT', `/v1/collabs/${id}/files?kind=beat&name=beat.wav`, { token: prod.token, bytes: file })).status, 201);
  assert.equal((await w.call('PUT', `/v1/collabs/${id}/files?kind=stem&name=drums.wav`, { token: prod.token, bytes: file })).status, 201);
  await w.call('POST', `/v1/collabs/${id}/pass`, { token: prod.token });
  assert.equal((await w.call('PUT', `/v1/collabs/${id}/files?kind=take&name=verse.wav`, { token: rapper.token, bytes: file })).status, 201);
  const view = await w.call('GET', `/v1/collabs/${id}`, { token: rapper.token });
  assert.deepEqual(view.body.collab.files.map((f) => [f.kind, f.turn]), [['beat', 1], ['stem', 1], ['take', 2]]);
  assert.equal((await w.call('GET', view.body.collab.files[0].download, { token: rapper.token })).status, 200);
  assert.equal((await w.call('GET', `/v1/collabs/${id}`, { token: stranger.token })).status, 404);
});

test('messages: crew members just write; a block stops them', async () => {
  const w = world();
  const a = await w.user('alpha');
  const b = await w.user('bravo');
  const s = await w.user('stranger');
  await w.call('PATCH', '/v1/me', { token: a.token, json: { messagesFrom: 'connected' } });
  assert.equal((await w.call('POST', '/v1/messages/alpha', { token: s.token, json: { body: 'yo' } })).body.error, 'not_connected');
  const crew = await w.call('POST', '/v1/crews', { token: a.token, json: { name: 'Crew', slug: 'crew' } });
  await w.call('POST', '/v1/crews/join', { token: b.token, json: { code: crew.body.crew.inviteCode } });
  assert.equal((await w.call('POST', '/v1/messages/alpha', { token: b.token, json: { body: 'session tonight?' } })).status, 201);
  const inbox = await w.call('GET', '/v1/messages', { token: a.token });
  assert.deepEqual(inbox.body.conversations.map((c) => [c.handle, c.unread]), [['bravo', 1]]);
  const thread = await w.call('GET', '/v1/messages/bravo', { token: a.token });
  assert.equal(thread.body.messages[0].body, 'session tonight?');
  assert.equal((await w.call('GET', '/v1/messages', { token: a.token })).body.conversations[0].unread, 0);
  await w.call('PUT', '/v1/users/bravo/block', { token: a.token });
  assert.equal((await w.call('POST', '/v1/messages/alpha', { token: b.token, json: { body: 'hello?' } })).status, 403);
});

test('money is off: no purchase goes through', async () => {
  const w = world();
  const a = await w.user('artist');
  const id = await w.track(a);
  const store = await w.call('GET', '/v1/store');
  assert.equal(store.body.enabled, false);
  const r = await w.call('POST', '/v1/purchases', { token: a.token, json: { productId: 'boost_24h', purchaseToken: 'tok-12345678', trackId: id } });
  assert.equal(r.body.error, 'payments_disabled');
});

test('with the flag on, nothing is sold until moderation is ready, nor without Play credentials', async () => {
  const w = world({ PAYMENTS_ENABLED: 'true', TAKEDOWN_CONTACT: '' });
  const a = await w.user('artist');
  const id = await w.track(a);
  const buy = () => w.call('POST', '/v1/purchases', { token: a.token, json: { productId: 'boost_24h', purchaseToken: 'tok-12345678', trackId: id } });
  assert.equal((await buy()).body.error, 'payments_disabled');
  w.env.TAKEDOWN_CONTACT = 'takedown@example.com';
  assert.equal((await buy()).body.error, 'payments_disabled'); // the owner has no two-step sign-in yet
  w.lockOwner();
  const r = await w.call('POST', '/v1/purchases', { token: a.token, json: { productId: 'boost_24h', purchaseToken: 'tok-12345678', trackId: id } });
  assert.equal(r.status, 402);
  assert.equal(r.body.error, 'play_not_configured');
});

test('verified purchases (test verifier): boost, premium, pro review; a token grants once', async () => {
  const w = world({ PAYMENTS_ENABLED: 'true', PLAY_VERIFIER: async () => ({ ok: true }) });
  const admin = await w.user('owner');
  w.lockOwner();
  const a = await w.user('artist');
  const id = await w.track(a);
  const boost = await w.call('POST', '/v1/purchases', { token: a.token, json: { productId: 'boost_72h', purchaseToken: 'tok-boost-1', trackId: id } });
  assert.equal(boost.status, 201);
  assert.equal(boost.body.grant.boostEndsAt - w.now(), 72 * 3600_000);
  assert.equal((await w.call('POST', '/v1/purchases', { token: admin.token, json: { productId: 'boost_72h', purchaseToken: 'tok-boost-1', trackId: id } })).body.error, 'token_used');

  const prem = await w.call('POST', '/v1/purchases', { token: a.token, json: { productId: 'premium_monthly', purchaseToken: 'tok-prem-1' } });
  assert.equal(prem.status, 201);
  assert.equal((await w.call('GET', '/v1/me', { token: a.token })).body.user.premium, true);

  const rev = await w.call('POST', '/v1/purchases', { token: a.token, json: { productId: 'pro_review', purchaseToken: 'tok-rev-1', trackId: id } });
  assert.equal(rev.status, 201);
  const q = await w.call('GET', '/v1/reviews/queue', { token: admin.token });
  assert.equal(q.body.reviews.length, 1);
  assert.equal((await w.call('POST', `/v1/reviews/${q.body.reviews[0].id}`, { token: admin.token, json: { body: 'too short' } })).status, 400);
  const long = 'The hook lands. '.repeat(20);
  assert.equal((await w.call('POST', `/v1/reviews/${q.body.reviews[0].id}`, { token: admin.token, json: { body: long } })).status, 200);
  const mine = await w.call('GET', `/v1/tracks/${id}/reviews`, { token: a.token });
  assert.equal(mine.body.reviews[0].status, 'delivered');
  // A review never shows up in the charts.
  assert.equal((await w.call('GET', '/v1/charts', { token: a.token })).body.entries.length, 0);
});

test('unknown routes and methods', async () => {
  const w = world();
  assert.equal((await w.call('GET', '/v1/nope')).status, 404);
  assert.equal((await w.call('DELETE', '/v1/health')).status, 405);
  assert.equal((await w.call('GET', '/v1/me')).status, 401);
});

test('without the song bucket, audio routes say storage is not ready', async () => {
  const w = world({ MEDIA: undefined });
  const a = await w.user('artist');
  const c = await w.call('POST', '/v1/tracks', { token: a.token, json: { title: 'x', durationMs: 60000 } });
  const up = await w.call('PUT', `/v1/tracks/${c.body.id}/audio`, { token: a.token, bytes: oggOpus(2000) });
  assert.equal(up.status, 503);
  assert.equal(up.body.error, 'storage_not_ready');
  assert.equal((await w.call('GET', '/v1/me', { token: a.token })).status, 200);
});
