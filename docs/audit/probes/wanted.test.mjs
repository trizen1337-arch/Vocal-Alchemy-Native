// Audit C-001. How the server should behave once the ledger's entries are fixed.
// Each test is marked `todo`: it fails today, and that doesn't turn a run red. When you fix an entry, move its test into
// social/worker/test and drop the mark. It uses the server's own harness: no network, no account, nothing live.
//   node --test docs/audit/probes/wanted.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from '../../../social/worker/test/harness.js';

const jpg = new Uint8Array(400); jpg.set([0xff, 0xd8, 0xff, 0xe0]);
const pic = (w, u, path) => w.call('PUT', path, { token: u.token, bytes: jpg, headers: { 'content-type': 'image/jpeg' } });

test('PR-002 the cover of a removed song is gone for the public', { todo: true }, async () => {
  const w = world(); const boss = await w.user('boss'), u = await w.user('poster'); const id = await w.track(u);
  const cover = (await pic(w, u, `/v1/tracks/${id}/cover`)).body.track.cover;
  await w.post('/v1/admin/actions', boss, { action: 'remove', targetType: 'track', targetId: id });
  assert.equal((await w.get(cover)).status, 404);
});
test('PR-002 the picture of a banned account is gone for the public', { todo: true }, async () => {
  const w = world(); const boss = await w.user('boss'), u = await w.user('poster');
  const avatar = (await pic(w, u, '/v1/me/avatar')).body.user.avatar;
  await w.post('/v1/admin/actions', boss, { action: 'ban', targetType: 'user', targetId: u.id });
  assert.equal((await w.get(avatar)).status, 404);
});
test('PR-003 there is a reason for something involving someone under 18', { todo: true }, async () => {
  const w = world(); await w.user('boss'); const u = await w.user('poster'), m = await w.user('mate'); const id = await w.track(u);
  assert.equal((await w.post('/v1/reports', m, { targetType: 'track', targetId: id, reason: 'child_safety' })).status, 201);
});
test('PR-003 deleting the account leaves reported and removed material on hold', { todo: true }, async () => {
  const w = world(); const boss = await w.user('boss'), u = await w.user('goner'), m = await w.user('mate'); const id = await w.track(u);
  await w.post('/v1/reports', m, { targetType: 'track', targetId: id, reason: 'sexual' });
  await w.post('/v1/admin/actions', boss, { action: 'remove', targetType: 'track', targetId: id });
  await w.del('/v1/me', u);
  assert.notEqual(w.sql('SELECT COUNT(*) n FROM files WHERE user_id=?', u.id).n, 0);
});
test('PR-005 nobody joins without accepting the rules', { todo: true }, async () => {
  const w = world(); await w.user('boss'); const inviteCode = (await w.post('/v1/invites', w._admin)).body.code;
  assert.equal((await w.call('POST', '/v1/signup', { json: { handle: 'norules', key: keyOf('a'), ageOk: true, inviteCode } })).status, 400);
});
test('PR-019 a deleted account leaves nothing in leagues and pitches', { todo: true }, async () => {
  const w = world(); await w.user('boss'); const u = await w.user('goner'); const id = await w.track(u);
  const next = (await w.get('/v1/leagues', u)).body.next;
  await w.post('/v1/leagues/acapella', u, { week: next, rounds: 1 }); await w.post(`/v1/pitches/${id}`, u);
  await w.del('/v1/me', u);
  assert.equal(w.sql('SELECT COUNT(*) n FROM league_entries WHERE artist=?', u.id).n, 0);
  assert.equal(w.sql('SELECT COUNT(*) n FROM playlist_pitches WHERE artist=?', u.id).n, 0);
});
test('PR-021 a song needs a word about rights, as a beat does', { todo: true }, async () => {
  const w = world(); await w.user('boss');
  assert.equal((await w.post('/v1/tracks', w._admin, { title: 'x', durationMs: 5000 })).status, 400);
});
