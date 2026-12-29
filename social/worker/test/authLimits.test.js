import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { RULES } from '../src/rules.js';
import { sixDigits } from '../src/auth.js';

const attacker = '203.0.113.7';
const other = '203.0.113.8';
const goodKey = keyOf('test-pass-123');

const postFrom = (w, ip, path, json) => w.call('POST', path, { headers: { 'cf-connecting-ip': ip }, json });
const login = (w, ip, handle, key = goodKey, code) => postFrom(w, ip, '/v1/login', { handle, key, code });
const signup = (w, ip, handle, inviteCode) => postFrom(w, ip, '/v1/signup', { handle, inviteCode, dateOfBirth: '1990-01-01', key: goodKey });
const claim = (w, ip, handle, code) => postFrom(w, ip, '/v1/password/claim', { handle, code, key: goodKey });
const remaining = (w, code) => w.sql('SELECT uses_left FROM invites WHERE code = ?', code).uses_left;
const parallel = (n, run) => Promise.all(Array.from({ length: n }, (_, i) => run(i)));
const count = (results, status) => results.filter(r => r.status === status).length;

test('concurrent login failures stay inside the source and handle budget', async () => {
  const w = world();
  await w.user('target');
  await w.user('neighbor');
  w.env.DB.far = true;
  const most = RULES.loginFailuresAllowed;
  const [results, legitimate] = await Promise.all([
    parallel(most * 2, i => login(w, attacker, i % 2 ? '@TARGET' : 'target', keyOf('wrong'))),
    login(w, other, 'target'),
  ]);
  assert.equal(legitimate.status, 200);
  assert.equal(count(results, 401), most);
  assert.equal(count(results, 429), most);
  assert.equal((await login(w, attacker, 'target')).status, 429);
  assert.equal((await login(w, attacker, 'neighbor')).status, 200);
  assert.equal((await login(w, other, 'target')).status, 200);
  assert.equal((await login(w, attacker, 'target')).status, 429);
  w.advance(RULES.loginWindowMs + 1);
  assert.equal((await login(w, attacker, 'target')).status, 200);
});

test('network spray has a concurrency-safe ceiling and cannot block a signed-in confirmation or deletion', async () => {
  const w = world();
  await w.user('owner');
  const target = await w.user('target');
  w.advance(RULES.confirmMs + 1);
  const most = RULES.addressFailuresAllowed;
  const results = await parallel(most + 8, i => login(w, attacker, `any${i}`, keyOf('wrong')));
  assert.equal(count(results, 401), most);
  assert.equal(count(results, 429), 8);
  assert.equal((await w.del('/v1/me', target)).body.error, 'confirm_first');
  const confirm = await w.call('POST', '/v1/me/confirm', {
    token: target.token, headers: { 'cf-connecting-ip': attacker }, json: { key: goodKey },
  });
  assert.equal(confirm.status, 200);
  assert.equal((await w.del('/v1/me', target)).status, 200);
});

test('unauthenticated requests cannot use a device confirmation budget', async () => {
  const w = world();
  const user = await w.user('target');
  const another = await login(w, other, 'target');
  assert.equal(another.status, 200);
  const most = RULES.loginFailuresAllowed;
  const ask = (token, key) => w.call('POST', '/v1/me/confirm', { token, json: { key } });
  const unauthed = await parallel(most + 1, () => ask(undefined, keyOf('wrong')));
  assert.equal(count(unauthed, 401), most + 1);
  const failures = await parallel(most + 1, () => ask(user.token, keyOf('wrong')));
  assert.equal(count(failures, 401), most);
  assert.equal(count(failures, 429), 1);
  assert.equal((await ask(another.body.token, goodKey)).status, 200);
});

test('rotating IPv6 addresses within one /64 share the login budget', async () => {
  const w = world();
  await w.user('target');
  const most = RULES.loginFailuresAllowed;
  const results = await parallel(most, i => login(w, `2001:db8:1:2::${i + 1}`, 'target', keyOf('wrong')));
  assert.equal(count(results, 401), most);
  assert.equal((await login(w, '2001:0db8:0001:0002::fe', 'target')).status, 429);
  assert.equal((await login(w, '2001:db8:1:3::1', 'target')).status, 200);
});

test('invalid authentication responses match for existing, missing and legacy accounts', async () => {
  const w = world({ AUTH_PEPPER: 'test-pepper' });
  await w.user('actual');
  await w.user('legacy');
  await w.env.DB.prepare("UPDATE users SET password_hash = NULL WHERE handle = 'legacy'").run();
  const failures = await Promise.all(['actual', 'missing', 'legacy'].map(handle => login(w, other, handle, keyOf('wrong'))));
  for (const result of failures) {
    assert.equal(result.status, 401);
    assert.deepEqual(result.body, failures[0].body);
  }
  const claims = await Promise.all(['actual', 'missing', 'legacy'].map(handle => claim(w, other, handle, 'WRONG')));
  for (const result of claims) {
    assert.equal(result.status, 403);
    assert.deepEqual(result.body, claims[0].body);
  }
});

test('sign-in failures cannot use another source or recovery allowance, and one recovery code creates one session', async () => {
  const w = world();
  const user = await w.user('target');
  const most = RULES.loginFailuresAllowed;
  await parallel(most, () => login(w, attacker, 'target', keyOf('wrong')));
  const failures = await parallel(most, () => claim(w, attacker, 'target', 'WRONG'));
  assert.equal(count(failures, 403), most);
  assert.equal((await claim(w, attacker, 'target', user.recovery)).status, 429);
  const results = await parallel(4, () => claim(w, other, 'target', user.recovery));
  assert.equal(count(results, 200), 1);
  assert.equal(count(results, 403), 3);
  assert.equal((await w.get('/v1/me', user)).status, 401);
  const recovered = results.find(r => r.status === 200);
  assert.equal((await w.get('/v1/me', recovered.body)).status, 200);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM sessions WHERE user_id = ?', user.id).n, 1);
});

test('only callers who prove the password can spend the account-wide two-step allowance', async () => {
  const w = world({ AUTH_PEPPER: 'test-pepper' });
  const user = await w.user('target');
  const { secret } = (await w.post('/v1/me/two-step', user)).body;
  const digits = () => sixDigits(secret, Math.floor(w.now() / 30_000));
  assert.equal((await w.put('/v1/me/two-step', user, { code: await digits() })).status, 200);
  w.advance(60_000);
  const most = RULES.loginFailuresAllowed;
  await parallel(most, i => login(w, `192.0.2.${i + 1}`, 'target', keyOf('wrong'), 'bad'));
  assert.equal((await login(w, other, 'target', goodKey, await digits())).status, 200);
  const wrongCodes = await parallel(most + 1, i => login(w, `192.0.2.${i + 20}`, 'target', goodKey, 'bad'));
  assert.equal(count(wrongCodes, 401), most);
  assert.equal(count(wrongCodes, 429), 1);
  w.advance(RULES.loginWindowMs + 1);
  assert.equal((await login(w, other, 'target', goodKey, await digits())).status, 200);
});

test('signup abuse stays local and failed signups do not use valid invites', async () => {
  const w = world();
  const owner = await w.user('owner');
  const { code } = (await w.post('/v1/invites', owner)).body;
  const most = RULES.addressFailuresAllowed;
  await parallel(most, i => signup(w, attacker, `guest${i}`, 'WRONG'));
  assert.equal((await signup(w, attacker, 'guest', code)).status, 429);
  assert.equal((await signup(w, other, 'owner', code)).status, 409);
  assert.equal(remaining(w, code), 1);
  assert.equal((await signup(w, other, 'guest', code)).status, 201);
  assert.equal(remaining(w, code), 0);
});

test('concurrent registrations consume only the invitations that created accounts', async () => {
  const w = world();
  const owner = await w.user('owner');
  const codes = (await parallel(2, () => w.post('/v1/invites', owner))).map(r => r.body.code);
  const results = await Promise.all(codes.map(code => signup(w, other, 'new_user', code)));
  assert.equal(count(results, 201), 1);
  assert.equal(count(results, 409), 1);
  const spare = codes[results.findIndex(r => r.status === 409)];
  assert.equal(remaining(w, spare), 1);
  const rivals = await parallel(4, i => signup(w, other, `rival${i}`, spare));
  assert.equal(count(rivals, 201), 1);
  assert.equal(count(rivals, 403), 3);
  assert.equal(remaining(w, spare), 0);
});

test('a signup database failure rolls back the account and invitation together', async t => {
  const w = world();
  const owner = await w.user('owner');
  const { code } = (await w.post('/v1/invites', owner)).body;
  w.env.DB.db.exec(`CREATE TRIGGER reject_test_session BEFORE INSERT ON sessions
    BEGIN SELECT RAISE(ABORT, 'test: session write failed'); END;`);
  const log = t.mock.method(console, 'error', () => {});
  const failed = await signup(w, other, 'new_user', code);
  assert.equal(log.mock.callCount(), 1);
  assert.equal(failed.status, 500);
  assert.equal(remaining(w, code), 1);
  assert.equal(w.sql("SELECT id FROM users WHERE handle = 'new_user'"), undefined);
  w.env.DB.db.exec('DROP TRIGGER reject_test_session');
  assert.equal((await signup(w, other, 'new_user', code)).status, 201);
});

test('concurrent invite creation respects the signed-in issuer allowance', async () => {
  const w = world();
  await w.user('owner');
  const issuer = await w.user('issuer');
  const results = await parallel(RULES.invitesOpen + 4, () => w.post('/v1/invites', issuer));
  assert.equal(count(results, 201), RULES.invitesOpen);
  assert.equal(count(results, 429), 4);
});

test('concurrent bootstrap requests create one owner and no stray memberships', async () => {
  const w = world();
  w.env.DB.far = true;
  const results = await Promise.all([
    signup(w, attacker, 'host1', w.env.OWNER_CODE),
    signup(w, other, 'host2', w.env.OWNER_CODE),
  ]);
  assert.equal(count(results, 201), 1);
  assert.equal(count(results, 403), 1);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM users WHERE owner = 1').n, 1);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM room_members WHERE role = ?', 'owner').n, 2);
});
