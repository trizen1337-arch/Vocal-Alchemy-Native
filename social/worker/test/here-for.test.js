// What somebody came for: to listen, to make music, or both.
import test from 'node:test';
import assert from 'node:assert/strict';
import { keyOf, world } from './harness.js';

const signup = async (w, handle, more) => w.call('POST', '/v1/signup', { json: {
  handle, key: keyOf('test-pass-123'), dateOfBirth: '1990-01-01', inviteCode: (await w.post('/v1/invites', w._admin, { uses: 1 })).body.code, ...more } });

test('joining says what for, and an app that does not ask is for making music', async () => {
  const w = world(), owner = await w.user('sots');
  assert.equal((await w.get('/v1/me', owner)).body.user.hereFor, 'make');
  for (const hereFor of ['listen', 'make', 'both']) {
    const r = await signup(w, `came_${hereFor}`, { hereFor });
    assert.equal(r.status, 201); assert.equal(r.body.user.hereFor, hereFor);
  }
  assert.equal((await signup(w, 'older_app', {})).body.user.hereFor, 'make');
  const { status, body } = await signup(w, 'nonsense', { hereFor: 'admin' });
  assert.deepEqual([status, body.error?.code ?? body.code ?? body.error], [400, 'bad_field']);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM users WHERE handle = 'nonsense'`).n, 0);
});

test('it changes both ways at any time, touches nothing else, and nobody else is told', async () => {
  const w = world(), owner = await w.user('sots'), nova = await w.user('nova');
  const song = await w.track(nova, 'Kept');
  const before = (await w.get('/v1/me', nova)).body.user;
  const r = await w.patch('/v1/me', nova, { hereFor: 'listen' });
  assert.equal(r.status, 200); assert.deepEqual({ ...r.body.user, hereFor: 'make' }, before);
  assert.equal((await w.get(`/v1/tracks/${song}`, owner)).status, 200, 'what was posted stays');
  await w.patch('/v1/me', nova, { hideOnline: true });
  assert.equal((await w.get('/v1/me', nova)).body.user.hereFor, 'listen', 'another setting leaves it alone');
  assert.equal((await w.patch('/v1/me', nova, { hereFor: 'x' })).status, 400);
  assert.equal((await w.patch('/v1/me', nova, { hereFor: 'both' })).body.user.hereFor, 'both');
  assert.ok(!('hereFor' in (await w.get('/v1/users/nova', owner)).body.user));
});
