import test from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync, sign } from 'node:crypto';
import { world, keyOf } from './harness.js';
import { ageCapabilities, classifyBirthday, recordVerifiedAgeSignal } from '../src/age.js';
import { sha256 } from '../src/util.js';

const at = Date.UTC(2026, 11, 21);
const dob = '1990-01-01';
const authKey = keyOf('test-pass-123');

test('neutral birthday classification handles exact boundaries and invalid dates', () => {
  const bands = {
    '2013-12-22': 'under_13', '2013-12-21': '13_15', '2010-12-22': '13_15',
    '2010-12-21': '16_17', '2008-12-22': '16_17', '2008-12-21': 'adult',
    '2008-02-30': 'unknown', '2027-01-01': 'unknown', '90-01-01': 'unknown',
  };
  for (const [date, band] of Object.entries(bands)) assert.equal(classifyBirthday(date, at), band, date);
  assert.equal(classifyBirthday(undefined, at), 'unknown');
  assert.equal(ageCapabilities({ age_band: 'adult' }, '16_17').publish, false);
  assert.equal(ageCapabilities({ age_band: 'unknown' }).publish, true);
  assert.equal(ageCapabilities({ age_band: 'adult', age_hold: 1 }).contact, false);
  assert.equal(ageCapabilities({ age_band: 'adult', banned: 1 }).universalSafety, true);
});

test('underage and invalid DOB create no account or invite redemption, and stored data omits DOB', async () => {
  const w = world();
  const owner = await w.user('owner');
  const { code } = (await w.post('/v1/invites', owner)).body;
  const join = dateOfBirth => w.post('/v1/signup', null, { handle: 'next_one', key: authKey, inviteCode: code, dateOfBirth, ageOk: true });
  for (const date of ['2016-03-09', '2012-03-09', '2009-03-09', '2000-02-30', undefined]) {
    assert.equal((await join(date)).body.error, 'age_required');
  }
  assert.equal(w.sql('SELECT uses_left FROM invites WHERE code = ?', code).uses_left, 1);
  const result = await join(dob);
  assert.equal(result.status, 201);
  const user = w.sql("SELECT * FROM users WHERE handle = 'next_one'");
  assert.equal(user.age_band, 'adult');
  assert.equal(user.age_source, 'self_declared');
  assert.equal(user.age_recorded_at, w.now());
  assert.doesNotMatch(JSON.stringify(user), /1990-01-01/);
  assert.doesNotMatch(JSON.stringify(result.body.user), /age_band|age_source|dateOfBirth/);

  const member = { token: result.body.token };
  await w.patch('/v1/me', member, { age_band: 'adult', age_source: 'verified' });
  assert.equal(w.sql("SELECT age_source FROM users WHERE handle = 'next_one'").age_source, 'self_declared');
  assert.equal((await w.post('/v1/admin/age-review', member, { handle: 'next_one', decision: 'adult_reviewed' })).status, 403);
  assert.equal((await w.post('/v1/admin/age-review', owner, { handle: 'next_one', decision: 'hold' })).status, 200);
  assert.equal((await w.post('/v1/tracks', member, { title: 'Song' })).body.error, 'age_restricted');
  assert.equal((await w.post('/v1/admin/age-review', owner, { handle: 'next_one', decision: 'adult_reviewed' })).status, 200);
  assert.equal((await w.post('/v1/tracks', member, { title: 'Song' })).body.error, 'rules_required');
});

test('stored rate-limit address is keyed and stays the same within an IPv6 prefix', async () => {
  const attempt = (w, ip) => w.call('POST', '/v1/login', {
    headers: { 'cf-connecting-ip': ip }, json: { handle: 'someone', key: authKey },
  });
  const w = world({ AUTH_ADDRESS_KEY: 'test-one' });
  await attempt(w, '2001:db8:1:2::1');
  await attempt(w, '2001:db8:1:2::2');
  const buckets = w.env.DB.db.prepare('SELECT DISTINCT handle FROM login_failures').all().map(r => r.handle);
  assert.equal(buckets.length, 2);
  const bucket = buckets.find(h => !h.endsWith(':someone'));
  assert.ok(!bucket.includes(await sha256('2001:db8:1:2')));
  const other = world({ AUTH_ADDRESS_KEY: 'test-two' });
  await attempt(other, '2001:db8:1:2::1');
  assert.equal(other.env.DB.db.prepare('SELECT 1 FROM login_failures WHERE handle = ?').get(bucket), undefined);
});

const clientId = 'test.apps.googleusercontent.com';
const redirect = 'https://social.test/v1/google/callback';
const pair = generateKeyPairSync('rsa', { modulusLength: 2048 });
const encode = x => Buffer.from(JSON.stringify(x)).toString('base64url');

function googleWorld() {
  return world({
    GOOGLE_CLIENT_ID: clientId, GOOGLE_CLIENT_SECRET: 'test-secret', GOOGLE_REDIRECT_URI: redirect,
  });
}

async function authorize(w, { user, subject = 'unique_subject', wrongNonce = false } = {}) {
  const result = await w.post('/v1/google/start', user, { link: !!user });
  assert.equal(result.status, 200);
  const flow = result.body;
  const query = new URL(flow.url).searchParams;
  assert.equal(query.get('scope'), 'openid');
  assert.equal(query.get('code_challenge_method'), 'S256');
  assert.equal(query.get('state'), flow.state);
  w.env.googleFetch = async (url, options) => {
    if (url.endsWith('/certs')) return Response.json({ keys: [{ ...pair.publicKey.export({ format: 'jwk' }), kid: 'test', alg: 'RS256' }] });
    assert.equal(url, 'https://oauth2.googleapis.com/token');
    assert.equal(options.body.get('redirect_uri'), redirect);
    assert.notEqual(options.body.get('code_verifier'), query.get('code_challenge'));
    const seconds = Math.floor(w.now() / 1000);
    const input = encode({ alg: 'RS256', kid: 'test' }) + '.' + encode({
      iss: 'https://accounts.google.com', aud: clientId, nonce: wrongNonce ? 'wrong' : query.get('nonce'),
      sub: subject, iat: seconds, exp: seconds + 100,
    });
    return Response.json({ id_token: input + '.' + sign('sha256', Buffer.from(input), pair.privateKey).toString('base64url') });
  };
  const callback = '/v1/google/callback?state=' + flow.state + '&code=test-code';
  assert.equal((await w.get(callback)).status, wrongNonce ? 400 : 200);
  assert.equal((await w.get(callback)).status, 400);
  return { state: flow.state, poll: flow.poll };
}

test('Google enrollment honors invitations, DOB, one-time proof and community rules', async () => {
  const w = googleWorld();
  const owner = await w.user('owner');
  const flow = await authorize(w);
  const finish = more => w.post('/v1/google/finish', null, { ...flow, ...more });
  assert.equal((await finish({ poll: 'x'.repeat(43) })).body.error, 'google_expired');
  assert.equal((await finish()).body.signupRequired, true);
  const { code } = (await w.post('/v1/invites', owner)).body;
  const signup = { handle: 'google_artist', dateOfBirth: dob, key: authKey, inviteCode: code };
  assert.equal((await finish({ signup: { ...signup, dateOfBirth: '2014-01-01' } })).body.error, 'age_required');
  const created = await finish({ signup });
  assert.equal(created.status, 201);
  assert.equal((await finish()).body.error, 'google_expired');
  assert.equal((await w.post('/v1/tracks', created.body, { title: 'Song' })).body.error, 'rules_required');
  assert.equal((await w.post('/v1/login', null, { handle: 'google_artist', key: authKey })).status, 200);
  const next = await authorize(w);
  const results = await Promise.all([w.post('/v1/google/finish', null, next), w.post('/v1/google/finish', null, next)]);
  assert.deepEqual(results.map(r => r.status).sort(), [200, 400]);
  assert.equal(results.find(r => r.status === 200).body.user.id, created.body.user.id);
});

test('Google link requires the same confirmed session, verifies nonce, and never auto-links', async () => {
  const w = googleWorld();
  const owner = await w.user('owner');
  const member = await w.user('member');
  assert.equal((await w.post('/v1/google/start', owner, { link: true })).status, 403);
  const incorrect = await authorize(w, { wrongNonce: true });
  assert.equal((await w.post('/v1/google/finish', null, incorrect)).status, 202);
  const flow = await authorize(w, { user: member });
  assert.equal((await w.post('/v1/google/finish', null, flow)).status, 401);
  assert.equal((await w.post('/v1/google/finish', member, flow)).body.linked, true);
  const next = await authorize(w);
  assert.equal((await w.post('/v1/google/finish', null, next)).body.user.id, member.id);
  assert.equal((await w.del('/v1/me/google', member)).status, 200);
  const afterUnlink = await authorize(w);
  assert.equal((await w.post('/v1/google/finish', null, afterUnlink)).body.signupRequired, true);
});

test('verified platform observation is private, conservative and ordered', async () => {
  const w = world();
  await w.user('owner');
  const adult = await w.user('adult');
  await recordVerifiedAgeSignal(w.env, adult.id, 'google_play', '16_17', at);
  await recordVerifiedAgeSignal(w.env, adult.id, 'os', 'adult', at + 1);
  await recordVerifiedAgeSignal(w.env, adult.id, 'google_play', 'adult', at - 1);
  assert.equal((await w.post('/v1/tracks', adult, { title: 'Song' })).body.error, 'age_restricted');
  assert.doesNotMatch(JSON.stringify((await w.get('/v1/me', adult)).body), /16_17|google_play/);
  await recordVerifiedAgeSignal(w.env, adult.id, 'google_play', 'adult', at + 2);
  assert.equal((await w.post('/v1/tracks', adult, { title: 'Song', durationMs: 180000 })).status, 201);
});
