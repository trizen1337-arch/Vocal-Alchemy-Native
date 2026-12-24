import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';
import { weekOf } from '../src/util.js';

test('ISO weeks start on Monday', () => {
  assert.equal(weekOf(Date.UTC(2026, 11, 21)), '2026-W52'); // Monday
  assert.equal(weekOf(Date.UTC(2026, 11, 27, 23)), '2026-W52'); // Sunday
  assert.equal(weekOf(Date.UTC(2026, 11, 28)), '2026-W53');
  assert.equal(weekOf(Date.UTC(2027, 0, 4)), '2027-W01');
  assert.equal(weekOf(Date.UTC(2024, 11, 30)), '2025-W01');
});

test('first account is the admin; later ones need an invite while closed', async () => {
  const w = world();
  const owner = await w.user('sots');
  const me = await w.call('GET', '/v1/me', { token: owner.token });
  assert.equal(me.body.user.role, 'admin');
  assert.equal(me.body.open, false);

  const noCode = await w.call('POST', '/v1/signup', { json: { handle: 'stranger', ageOk: true } });
  assert.equal(noCode.status, 403);
  assert.equal(noCode.body.error, 'invite_required');

  const inv = await w.call('POST', '/v1/invites', { token: owner.token, json: { uses: 1 } });
  const ok = await w.call('POST', '/v1/signup', { json: { handle: 'crewmate', ageOk: true, inviteCode: inv.body.code } });
  assert.equal(ok.status, 201);
  const again = await w.call('POST', '/v1/signup', { json: { handle: 'another', ageOk: true, inviteCode: inv.body.code } });
  assert.equal(again.body.error, 'bad_invite');
});

test('sign-up needs the 13-and-up answer and a clean handle', async () => {
  const w = world();
  assert.equal((await w.call('POST', '/v1/signup', { json: { handle: 'kid' + 'x', ageOk: false } })).body.error, 'age_required');
  assert.equal((await w.call('POST', '/v1/signup', { json: { handle: 'bad handle!', ageOk: true } })).body.error, 'bad_handle');
});

test('open sign-ups stay shut until a takedown contact exists', async () => {
  const w = world({ OPEN_SIGNUPS: 'true', TAKEDOWN_CONTACT: '' });
  await w.user('owner');
  const r = await w.call('POST', '/v1/signup', { json: { handle: 'stranger', ageOk: true } });
  assert.equal(r.body.error, 'invite_required');
  w.env.TAKEDOWN_CONTACT = 'takedown@example.com';
  const r2 = await w.call('POST', '/v1/signup', { json: { handle: 'stranger', ageOk: true } });
  assert.equal(r2.status, 201);
});

test('recovery code moves the account and is spent', async () => {
  const w = world();
  const u = await w.user('sots');
  const moved = await w.call('POST', '/v1/signin', { json: { handle: 'sots', recoveryCode: u.recovery } });
  assert.equal(moved.status, 200);
  assert.notEqual(moved.body.recoveryCode, u.recovery);
  // Old phone is signed out.
  assert.equal((await w.call('GET', '/v1/me', { token: u.token })).status, 401);
  assert.equal((await w.call('POST', '/v1/signin', { json: { handle: 'sots', recoveryCode: u.recovery } })).status, 401);
});

test('upload, publish, play, like and comment', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const id = await w.track(a, 'South Wicked');

  const view = await w.call('GET', `/v1/tracks/${id}`, { token: b.token });
  assert.equal(view.status, 200);
  assert.equal(view.body.track.title, 'South Wicked');
  assert.equal(view.body.track.artist.handle, 'artist');
  assert.equal(view.body.track.judged, undefined); // only the artist sees judging

  const audio = await w.call('GET', view.body.track.audio, { token: b.token, headers: { range: 'bytes=0-99' } });
  assert.equal(audio.status, 206);
  assert.equal(audio.body.length, 100);
  assert.equal(audio.headers.get('content-range'), 'bytes 0-99/3000');

  assert.equal((await w.call('POST', `/v1/tracks/${id}/play`, { token: b.token, json: {} })).body.counted, true);
  assert.equal((await w.call('POST', `/v1/tracks/${id}/play`, { token: b.token, json: {} })).body.counted, false);
  await w.call('PUT', `/v1/tracks/${id}/like`, { token: b.token });
  await w.call('POST', `/v1/tracks/${id}/comments`, { token: b.token, json: { body: 'Hard' } });
  const after = await w.call('GET', `/v1/tracks/${id}`, { token: a.token });
  assert.equal(after.body.track.likes, 1);
  assert.equal(after.body.track.plays, 1);
  assert.equal(after.body.track.comments, 1);
  assert.equal(after.body.track.judged.count, 0);
});

test('uploads must be Ogg Opus and fit the storage limit', async () => {
  const w = world();
  const a = await w.user('artist');
  const c = await w.call('POST', '/v1/tracks', { token: a.token, json: { title: 'x', durationMs: 60000 } });
  const wav = new TextEncoder().encode('RIFF....WAVEfmt ' + ' '.repeat(100));
  assert.equal((await w.call('PUT', `/v1/tracks/${c.body.id}/audio`, { token: a.token, bytes: wav })).status, 415);
  assert.equal((await w.call('POST', `/v1/tracks/${c.body.id}/publish`, { token: a.token })).body.error, 'no_audio');
  // Pretend the account is nearly full.
  await w.env.DB.prepare(`INSERT INTO tracks (id, user_id, title, duration_ms, status, bytes, created_at) VALUES ('t_full', ?, 'big', 1000, 'live', ?, 0)`)
    .bind(a.id, 1024 ** 3 - 100).run();
  assert.equal((await w.call('PUT', `/v1/tracks/${c.body.id}/audio`, { token: a.token, bytes: oggOpus(5000) })).body.error, 'storage_full');
});

test('ten uploads a day', async () => {
  const w = world();
  const a = await w.user('artist');
  for (let i = 0; i < 10; i++) {
    assert.equal((await w.call('POST', '/v1/tracks', { token: a.token, json: { title: `s${i}`, durationMs: 60000 } })).status, 201);
  }
  assert.equal((await w.call('POST', '/v1/tracks', { token: a.token, json: { title: 'one more', durationMs: 60000 } })).status, 429);
});

test('follows and profiles', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  await w.call('PUT', '/v1/users/artist/follow', { token: b.token });
  const p = await w.call('GET', '/v1/users/artist', { token: b.token });
  assert.equal(p.body.user.followers, 1);
  assert.equal(p.body.user.youFollow, true);
  const list = await w.call('GET', '/v1/users/artist/followers', { token: a.token });
  assert.deepEqual(list.body.users.map((u) => u.handle), ['fan']);
  const s = await w.call('GET', '/v1/users?q=art', { token: b.token });
  assert.deepEqual(s.body.users.map((u) => u.handle), ['artist']);
});

test('uploads stop for everyone before the free 10 GB runs out', async () => {
  const w = world({ SITE_STORAGE_CAP_BYTES: '10000' });
  const a = await w.user('artist');
  const b = await w.user('other');
  await w.track(a); // 3000 bytes
  await w.track(b); // 6000 total
  const c = await w.call('POST', '/v1/tracks', { token: b.token, json: { title: 'big', durationMs: 60000 } });
  const r = await w.call('PUT', `/v1/tracks/${c.body.id}/audio`, { token: b.token, bytes: oggOpus(5000) });
  assert.equal(r.status, 507);
  assert.equal(r.body.error, 'site_full');
});
