import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus, jpeg } from './fakes.js';

const DAY = 24 * 3600_000;

async function beat(w, u, title, more = {}) {
  const id = (await w.post('/v1/beats', u, { title, durationMs: 90_000, rightsOk: true, ...more })).body.id;
  await w.call('PUT', `/v1/beats/${id}/audio`, { token: u.token, bytes: oggOpus(4000), headers: { 'content-type': 'audio/ogg' } });
  assert.equal((await w.post(`/v1/beats/${id}/publish`, u)).status, 200);
  return id;
}

test('beats: rights first, then found by name, producer, kind and speed', async () => {
  const w = world();
  const p = await w.user('producer');
  const r = await w.user('rapper');
  assert.equal((await w.post('/v1/beats', p, { title: 'x', durationMs: 90_000 })).body.error, 'rights_required');
  assert.equal((await w.post('/v1/beats', p, { title: 'x', durationMs: 90_000, rightsOk: true, bpm: 500 })).body.error, 'bad_bpm');
  const draft = (await w.post('/v1/beats', p, { title: 'draft', durationMs: 90_000, rightsOk: true })).body.id;
  assert.equal((await w.post(`/v1/beats/${draft}/publish`, p)).body.error, 'no_audio');
  const slow = await beat(w, p, 'Dusty Road', { bpm: 82, genre: 'boom-bap', key: 'F minor' });
  w.advance(1000);
  const fast = await beat(w, r, 'Night Drive', { bpm: 142, genre: 'trap' });
  const titles = async (q) => (await w.get(`/v1/beats${q}`, r)).body.beats.map((b) => b.title);
  assert.deepEqual(await titles(''), ['Night Drive', 'Dusty Road']);
  assert.deepEqual(await titles('?genre=boom-bap'), ['Dusty Road']);
  assert.deepEqual(await titles('?q=DUSTY'), ['Dusty Road']);
  assert.deepEqual(await titles('?q=producer'), ['Dusty Road']);
  assert.deepEqual(await titles('?from=120&to=160'), ['Night Drive']);
  assert.deepEqual(await titles('?by=@producer'), ['Dusty Road']);
  assert.equal((await w.get(`/v1/beats/${draft}`, r)).status, 404);
  await w.put(`/v1/beats/${slow}/save`, r);
  await w.put(`/v1/beats/${slow}/save`, r);
  assert.deepEqual(await titles('?saved=1'), ['Dusty Road']);
  assert.equal((await w.get(`/v1/beats/${slow}/audio`, r)).status, 200);
  await w.post(`/v1/beats/${slow}/take`, r);
  await w.post(`/v1/beats/${slow}/take`, r);
  await w.post(`/v1/beats/${slow}/take`, p); // your own doesn't count
  const b = (await w.get(`/v1/beats/${slow}`, r)).body.beat;
  assert.deepEqual([b.saves, b.taken, b.youSaved, b.yours, b.key, b.bpm], [1, 1, true, false, 'F minor', 82]);
  assert.deepEqual(await titles('?sort=top'), ['Dusty Road', 'Night Drive']);
  await w.put('/v1/users/producer/block', r);
  assert.deepEqual(await titles(''), ['Night Drive']);
  assert.equal((await w.get(`/v1/beats/${slow}/audio`, r)).status, 404);
  assert.ok(fast);
});

test('a song on a beat links back, tells the producer, and outlives the beat', async () => {
  const w = world();
  const p = await w.user('producer');
  const r = await w.user('rapper');
  const id = await beat(w, p, 'Dusty Road');
  const song = await w.track(r, 'On the road', 60_000, { beatId: id });
  assert.deepEqual([(await w.get(`/v1/tracks/${song}`, p)).body.track.beat.title, (await w.get(`/v1/tracks/${song}`, p)).body.track.beat.by.handle], ['Dusty Road', 'producer']);
  assert.deepEqual((await w.get(`/v1/beats/${id}`, p)).body.songs.map((t) => t.id), [song]);
  assert.ok((await w.get('/v1/activity', p)).body.items.some((n) => n.kind === 'beat_used' && n.trackId === song));
  assert.equal((await w.del(`/v1/beats/${id}`, r)).body.error, 'not_yours');
  await w.call('PUT', `/v1/beats/${id}/cover`, { token: p.token, bytes: jpeg() });
  await w.del(`/v1/beats/${id}`, p);
  assert.equal((await w.get(`/v1/tracks/${song}`, p)).body.track.beat, null);
  assert.equal((await w.get(`/v1/tracks/${song}`, p)).body.track.status, 'live');
});

test('beat of the day: one a day, the best songs win, and it takes turns', async () => {
  const w = world();
  const p = await w.user('producer');
  assert.equal((await w.get('/v1/beatday', p)).body.today, null);
  const one = await beat(w, p, 'one');
  const two = await beat(w, p, 'two');
  const [a, b] = [await w.user('aaa'), await w.user('bbb')];
  await w.post('/v1/admin/roles', p, { handle: 'bbb', role: 'mod' });
  await w.put(`/v1/beats/${one}/save`, a);
  assert.equal((await w.get('/v1/beatday', a)).body.today.beat.id, one);
  const ta = await w.track(a, 'a on one', 60_000, { beatId: one });
  const tb = await w.track(b, 'b on one', 60_000, { beatId: one });
  await w.track(b, 'b on two', 60_000, { beatId: two });
  await w.post(`/v1/tracks/${tb}/play`, a, {});
  assert.deepEqual((await w.get('/v1/beatday', a)).body.today.songs.map((t) => t.id), [tb, ta]);
  w.advance(DAY);
  const next = (await w.get('/v1/beatday', a)).body;
  assert.equal(next.today.beat.id, two); // the first had its day
  assert.deepEqual(next.yesterday.songs.map((t) => t.id), [tb, ta]);
  assert.equal((await w.get('/v1/users/bbb', a)).body.user.crowns, 0); // judges still have a day
  w.advance(DAY);
  await w.get('/v1/pulse', a);
  assert.equal((await w.get('/v1/users/bbb', a)).body.user.crowns, 3);
  assert.equal((await w.get('/v1/users/aaa', a)).body.user.crowns, 2);
  assert.ok((await w.get('/v1/activity', b)).body.items.some((n) => n.kind === 'beatday_won' && n.body === '1'));
  assert.equal((await w.post('/v1/admin/beatday', a, { beatId: one })).body.error, 'team_only');
  assert.equal((await w.post('/v1/admin/beatday', p, { beatId: one })).body.error, 'own_work');
  assert.equal((await w.post('/v1/admin/beatday', b, { beatId: one })).status, 200);
  assert.equal((await w.get('/v1/beatday', a)).body.today.beat.id, one);
});
