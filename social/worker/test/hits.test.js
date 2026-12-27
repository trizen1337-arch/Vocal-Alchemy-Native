// When a song hits, for its cover to move with.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

test('sent with the song, asked for when it plays, and measured once for an older one', async () => {
  const w = world(), boss = await w.user('boss'), a = await w.user('artist'), b = await w.user('fan'), g = await w.user('guest');
  const id = await w.track(a, 'New', 180_000, { hits: 'AAzAUf' }), old = await w.track(a, 'Old');
  assert.deepEqual((await w.get(`/v1/tracks/${id}/hits`, b)).body, { hits: 'AAzAUf' });
  assert.deepEqual((await w.get(`/v1/tracks/${old}/hits`, b)).body, { hits: '', measure: false });
  assert.equal((await w.put(`/v1/tracks/${old}/hits`, b, { hits: 'AAz' })).status, 403);
  w.sql(`INSERT INTO track_feats (track_id, user_id, created_at) VALUES (?, ?, 1) RETURNING track_id`, old, g.id);
  for (const u of [a, boss, g]) assert.equal((await w.get(`/v1/tracks/${old}/hits`, u)).body.measure, true);
  for (const bad of ['AA', 'A z', 'AAz'.repeat(2001), 7, '<b>']) assert.equal((await w.put(`/v1/tracks/${old}/hits`, a, { hits: bad })).status, 400);
  assert.equal((await w.put(`/v1/tracks/${old}/hits`, g, { hits: 'ABz' })).status, 200);
  await w.put(`/v1/tracks/${old}/hits`, a, { hits: 'ACz' });
  assert.equal((await w.get(`/v1/tracks/${old}/hits`, b)).body.hits, 'ABz', 'what is there stays');
  assert.equal((await w.get('/v1/tracks/t_nope/hits', b)).status, 404);
  assert.ok(!JSON.stringify((await w.get(`/v1/tracks/${id}`, b)).body).includes('AAzAUf'), 'it travels only when it is needed');
});
