import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

test('sign in with handle and password, any letter case', async () => {
  const w = world();
  await w.user('Sots');
  const ok = await w.call('POST', '/v1/login', { json: { handle: 'sots', password: 'test-pass-123' } });
  assert.equal(ok.status, 200);
  assert.equal(ok.body.user.handle, 'Sots');
  assert.equal((await w.call('GET', '/v1/me', { token: ok.body.token })).status, 200);
  const bad = await w.call('POST', '/v1/login', { json: { handle: 'Sots', password: 'wrong-pass' } });
  assert.equal(bad.body.error, 'bad_login');
  assert.equal((await w.call('POST', '/v1/login', { json: { handle: 'nobody', password: 'whatever1' } })).body.error, 'bad_login');
});

test('short passwords are refused at sign-up', async () => {
  const w = world();
  const r = await w.call('POST', '/v1/signup', { json: { handle: 'shorty', password: 'abc', ageOk: true } });
  assert.equal(r.body.error, 'weak_password');
});

test('guessing is slowed: 8 misses lock the handle for 15 minutes', async () => {
  const w = world();
  await w.user('target');
  for (let i = 0; i < 8; i++) await w.call('POST', '/v1/login', { json: { handle: 'target', password: `guess-${i}xx` } });
  const locked = await w.call('POST', '/v1/login', { json: { handle: 'target', password: 'test-pass-123' } });
  assert.equal(locked.body.error, 'too_many_tries');
  w.advance(16 * 60_000);
  assert.equal((await w.call('POST', '/v1/login', { json: { handle: 'target', password: 'test-pass-123' } })).status, 200);
});

test('change password needs the current one', async () => {
  const w = world();
  const u = await w.user('changer');
  assert.equal((await w.call('POST', '/v1/me/password', { token: u.token, json: { current: 'nope-nope', password: 'new-pass-456' } })).body.error, 'bad_password');
  assert.equal((await w.call('POST', '/v1/me/password', { token: u.token, json: { current: 'test-pass-123', password: 'new-pass-456' } })).status, 200);
  assert.equal((await w.call('POST', '/v1/login', { json: { handle: 'changer', password: 'new-pass-456' } })).status, 200);
});

test('an account without a password can set one only inside an opened window', async () => {
  const w = world();
  const u = await w.user('oldtimer');
  w.env.DB.db.exec(`UPDATE users SET password_hash = NULL WHERE id = '${u.id}'`);
  assert.equal((await w.call('POST', '/v1/login', { json: { handle: 'oldtimer', password: 'anything1' } })).body.error, 'no_password');
  assert.equal((await w.call('POST', '/v1/password/claim', { json: { handle: 'oldtimer', password: 'fresh-pass-1' } })).body.error, 'no_claim');
  w.env.DB.db.exec(`INSERT INTO password_claims (user_id, expires_at) VALUES ('${u.id}', ${w.now() + 3600_000})`);
  const c = await w.call('POST', '/v1/password/claim', { json: { handle: 'oldtimer', password: 'fresh-pass-1' } });
  assert.equal(c.status, 200);
  // The window is spent, the old session is signed out, and the password works.
  assert.equal((await w.call('POST', '/v1/password/claim', { json: { handle: 'oldtimer', password: 'other-pass-2' } })).body.error, 'no_claim');
  assert.equal((await w.call('GET', '/v1/me', { token: u.token })).status, 401);
  assert.equal((await w.call('POST', '/v1/login', { json: { handle: 'oldtimer', password: 'fresh-pass-1' } })).status, 200);
});

test('an admin reset code sets a new password once, even over an old one', async () => {
  const w = world();
  const admin = await w.user('boss');
  const u = await w.user('forgetful');
  assert.equal((await w.call('POST', '/v1/admin/password-reset', { token: u.token, json: { handle: 'boss' } })).body.error, 'admins_only');
  const r = await w.call('POST', '/v1/admin/password-reset', { token: admin.token, json: { handle: 'forgetful' } });
  assert.equal(r.status, 201);
  assert.match(r.body.code, /^[A-Z2-9]{8}$/);
  // No code, or a wrong one, doesn't work; the right one does, once.
  assert.equal((await w.call('POST', '/v1/password/claim', { json: { handle: 'forgetful', password: 'new-pass-789' } })).body.error, 'no_claim');
  assert.equal((await w.call('POST', '/v1/password/claim', { json: { handle: 'forgetful', password: 'new-pass-789', code: 'WRONG234' } })).body.error, 'no_claim');
  const ok = await w.call('POST', '/v1/password/claim', { json: { handle: 'forgetful', password: 'new-pass-789', code: r.body.code.toLowerCase() } });
  assert.equal(ok.status, 200);
  assert.equal((await w.call('POST', '/v1/password/claim', { json: { handle: 'forgetful', password: 'again-pass-1', code: r.body.code } })).body.error, 'no_claim');
  assert.equal((await w.call('POST', '/v1/login', { json: { handle: 'forgetful', password: 'new-pass-789' } })).status, 200);
});

test('reset codes run out after a day', async () => {
  const w = world();
  const admin = await w.user('boss');
  await w.user('late');
  const r = await w.call('POST', '/v1/admin/password-reset', { token: admin.token, json: { handle: 'late' } });
  w.advance(25 * 3600_000);
  assert.equal((await w.call('POST', '/v1/password/claim', { json: { handle: 'late', password: 'new-pass-789', code: r.body.code } })).body.error, 'no_claim');
});
