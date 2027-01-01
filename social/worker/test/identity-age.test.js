import test from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync, sign } from 'node:crypto';
import { world, keyOf } from './harness.js';
import { ageCapabilities, classifyBirthday, recordVerifiedAgeSignal } from '../src/age.js';
import { sixDigits } from '../src/auth.js';
import { RULES } from '../src/rules.js';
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
  const join = (dateOfBirth, handle = 'next_one') => w.post('/v1/signup', null, { handle, key: authKey, inviteCode: code, dateOfBirth, ageOk: true });
  for (const handle of ['two words', 'ab', 'a'.repeat(21)]) {
    const invalid = await join(dob, handle);
    assert.equal(invalid.status, 400);
    assert.equal(invalid.body.error, 'bad_handle');
    assert.match(invalid.body.message, /Replace spaces with underscores/);
  }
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

async function authorize(w, { user, subject = 'unique_subject', wrongNonce = false, email, verified = true, hostedDomain, beta = false } = {}) {
  const result = await w.post('/v1/google/start', user, { link: !!user && !beta, beta, consent: beta });
  assert.equal(result.status, 200);
  const flow = result.body;
  const query = new URL(flow.url).searchParams;
  assert.equal(query.get('scope'), 'openid email');
  assert.equal(query.get('code_challenge_method'), 'S256');
  assert.equal(query.get('state'), flow.state);
  w.env.googleFetch = async (url, options) => {
    // Node takes 'error' here; a Worker of our compatibility date throws at it (tools/rehearsal/google.mjs).
    assert.equal(options.redirect, 'manual');
    if (url.endsWith('/certs')) return Response.json({ keys: [{ ...pair.publicKey.export({ format: 'jwk' }), kid: 'test', alg: 'RS256' }] });
    assert.equal(url, 'https://oauth2.googleapis.com/token');
    assert.equal(options.body.get('redirect_uri'), redirect);
    assert.notEqual(options.body.get('code_verifier'), query.get('code_challenge'));
    const seconds = Math.floor(w.now() / 1000);
    const input = encode({ alg: 'RS256', kid: 'test' }) + '.' + encode({
      iss: 'https://accounts.google.com', aud: clientId, nonce: wrongNonce ? 'wrong' : query.get('nonce'),
      sub: subject, iat: seconds, exp: seconds + 100, email, email_verified: verified, hd: hostedDomain,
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
  // Where 16 and 17 may join, Google isn't how, and it says so.
  Object.assign(w.env, { YOUNG_ACCOUNTS: '16_17', YOUNG_PLACES: 'any', MAIL: { send: async () => {} }, MAIL_FROM: 'a@b.test', SITE_URL: 'https://deivox.test' });
  const sixteen = new Date(w.now()); sixteen.setUTCFullYear(sixteen.getUTCFullYear() - 16); sixteen.setUTCDate(1);
  assert.equal((await finish({ signup: { ...signup, dateOfBirth: sixteen.toISOString().slice(0, 10) } })).body.error, 'young_password');
  delete w.env.YOUNG_ACCOUNTS; delete w.env.YOUNG_PLACES;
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
  assert.equal((await w.post('/v1/google/finish', null, incorrect)).body.error, 'google_cancelled');
  assert.equal((await w.post('/v1/google/finish', null, incorrect)).body.error, 'google_expired');
  const flow = await authorize(w, { user: member });
  assert.equal((await w.post('/v1/google/finish', null, flow)).status, 401);
  assert.equal((await w.post('/v1/google/finish', member, flow)).body.linked, true);
  const next = await authorize(w);
  assert.equal((await w.post('/v1/google/finish', null, next)).body.user.id, member.id);
  assert.equal((await w.del('/v1/me/google', member)).status, 200);
  const afterUnlink = await authorize(w);
  assert.equal((await w.post('/v1/google/finish', null, afterUnlink)).body.signupRequired, true);
});

test('backing out at Google, a failed exchange and an expired flow each say so, and a new start works', async () => {
  const w = googleWorld();
  await w.user('owner');
  const start = async () => (await w.post('/v1/google/start')).body;
  const finish = (flow, more) => w.post('/v1/google/finish', null, { state: flow.state, poll: flow.poll, ...more });
  const back = (flow, query) => w.get(`/v1/google/callback?state=${flow.state}&${query}`);

  const waiting = await start();
  assert.equal((await finish(waiting)).body.pending, true);
  // A return with neither a code nor an error says nothing, so the flow goes on.
  assert.equal((await back(waiting, 'x=1')).status, 400);
  assert.equal((await finish(waiting)).body.pending, true);
  assert.equal((await back(waiting, 'error=access_denied')).status, 400);
  // Only the device that began it hears of it, and it can't be used after.
  assert.equal((await finish({ ...waiting, poll: 'x'.repeat(43) })).body.error, 'google_expired');
  w.env.googleFetch = () => assert.fail('a flow that was called off never reaches Google');
  assert.equal((await back(waiting, 'code=late')).status, 400);
  const cancelled = await finish(waiting);
  assert.equal(cancelled.status, 409);
  assert.equal(cancelled.body.error, 'google_cancelled');
  assert.match(cancelled.body.message, /Start it again/);

  const refused = await start();
  w.env.googleFetch = async () => new Response('no', { status: 400 });
  assert.equal((await back(refused, 'code=used')).status, 400);
  assert.equal((await finish(refused)).body.error, 'google_cancelled');

  // A finished flow can't be called off by a late error.
  const done = await authorize(w);
  assert.equal((await back(done, 'error=access_denied')).status, 400);
  assert.equal((await finish(done)).body.signupRequired, true);

  const late = await start();
  w.advance(11 * 60_000);
  const expired = await finish(late);
  assert.equal(expired.body.error, 'google_expired');
  assert.match(expired.body.message, /Start it again/);
  assert.equal((await finish(await authorize(w))).body.signupRequired, true);
});

test('one flow survives changing between joining and signing in', async () => {
  const w = googleWorld();
  const owner = await w.user('owner');
  const { code } = (await w.post('/v1/invites', owner)).body;
  const signup = { handle: 'switcher', dateOfBirth: dob, key: authKey, inviteCode: code };
  const flow = await authorize(w);
  const finish = (f, more) => w.post('/v1/google/finish', null, { ...f, ...more });
  assert.equal((await finish(flow)).body.signupRequired, true);
  const made = await finish(flow, { signup });
  assert.equal(made.status, 201);
  const again = await authorize(w);
  assert.equal((await finish(again, { signup: { ...signup, handle: 'second' } })).body.error, 'google_already_linked');
  assert.equal((await finish(again)).body.user.id, made.body.user.id);
  assert.equal(w.sql("SELECT COUNT(*) n FROM users WHERE handle = 'second'").n, 0);
});

test('being slowed down says nothing about whether an email has an account', async () => {
  const w = googleWorld();
  await w.user('owner');
  const member = await w.user('existing');
  await w.post('/v1/google/finish', member, await authorize(w, { user: member, email: existingEmail }));
  assert.equal((await enableEmail(w, member)).status, 200);
  const guess = (email) => w.call('POST', '/v1/login', { headers: { 'cf-connecting-ip': '203.0.113.9' }, json: { email, key: keyOf('wrong') } });
  const seen = async (email) => { const out = []; for (let i = 0; i <= RULES.loginFailuresAllowed; i++) { const r = await guess(email); out.push([r.status, r.body.error]); } return out; };
  const known = await seen(existingEmail);
  assert.deepEqual(await seen('nobody.here@gmail.com'), known);
  assert.deepEqual(known.at(-1), [429, 'too_many_tries']);
  // One unknown address used up doesn't stop another, and none is written down as typed.
  assert.equal((await guess('third@gmail.com')).status, 401);
  assert.doesNotMatch(JSON.stringify(w.env.DB.db.prepare('SELECT handle FROM login_failures').all()), /gmail|nobody/);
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

const existingEmail = 'existing@gmail.com';
const emailKey = keyOf('email-alias-proof');
const enableEmail = (w, user, extra = {}) => w.put('/v1/me/email', user, {
  email: existingEmail, key: authKey, emailKey, ...extra,
});
const emailLogin = (w, key = emailKey, code) => w.post('/v1/login', null, { email: ' Existing@GMAIL.com ', key, code });

test('an existing artist uses email, handle and Google without changing ownership or history', async () => {
  const w = googleWorld();
  const owner = await w.user('owner');
  const member = await w.user('existing');
  const track = await w.track(member, 'Keep this mix');
  await w.mutual(owner, member);
  assert.equal((await w.post('/v1/messages/owner', member, { body: 'Keep this message' })).status, 201);
  const rules = w.sql('SELECT accepted_at FROM community_rules_acceptances WHERE user_id = ?', member.id).accepted_at;
  assert.equal((await enableEmail(w, member)).body.error, 'verify_email_first');
  const link = await authorize(w, { user: member, email: existingEmail });
  assert.equal((await w.post('/v1/google/finish', member, link)).body.linked, true);
  assert.equal((await emailLogin(w)).body.error, 'bad_login');
  assert.equal((await enableEmail(w, member, { key: keyOf('wrong') })).body.error, 'bad_password');
  assert.equal((await enableEmail(w, member)).body.emailSignIn, true);
  const aliases = [
    await emailLogin(w),
    await w.post('/v1/login', null, { handle: 'existing', key: authKey }),
    await w.post('/v1/google/finish', null, await authorize(w, { email: existingEmail })),
  ];
  for (const result of aliases) {
    assert.equal(result.status, 200);
    assert.equal(result.body.user.id, member.id);
    assert.doesNotMatch(JSON.stringify(result.body.user), /existing@gmail\.com|google_subject|verified_email/);
  }
  assert.equal(w.sql('SELECT user_id FROM tracks WHERE id = ?', track).user_id, member.id);
  assert.equal(w.sql('SELECT from_id FROM messages WHERE body = ?', 'Keep this message').from_id, member.id);
  assert.equal(w.sql('SELECT followers_n FROM users WHERE id = ?', member.id).followers_n, 1);
  assert.equal(w.sql('SELECT accepted_at FROM community_rules_acceptances WHERE user_id = ?', member.id).accepted_at, rules);
});

test('matching email cannot transfer identity or create a duplicate and links only after password sign-in', async () => {
  const w = googleWorld();
  const owner = await w.user('owner'), member = await w.user('existing'), other = await w.user('other');
  const link = await authorize(w, { user: member, email: existingEmail, subject: 'oldsubject' });
  assert.equal((await w.post('/v1/google/finish', member, link)).body.linked, true);
  assert.equal((await enableEmail(w, member)).status, 200);
  assert.equal((await w.del('/v1/me/google', member)).status, 200);
  const flow = await authorize(w, { email: existingEmail, subject: 'newsubject' });
  assert.equal((await w.post('/v1/google/finish', null, flow)).body.error, 'existing_signin_required');
  const { code } = (await w.post('/v1/invites', owner)).body;
  const blocked = await w.post('/v1/google/finish', null, { ...flow, signup: {
    handle: 'duplicate', dateOfBirth: dob, key: authKey, inviteCode: code,
  } });
  assert.equal(blocked.body.error, 'existing_signin_required');
  assert.equal(w.sql('SELECT uses_left FROM invites WHERE code = ?', code).uses_left, 1);
  const conflict = await authorize(w, { user: other, email: existingEmail, subject: 'newsubject' });
  assert.equal((await w.post('/v1/google/finish', other, conflict)).body.error, 'email_conflict');
  assert.equal(w.sql('SELECT google_subject FROM users WHERE id = ?', other.id).google_subject, null);
  const signedIn = await emailLogin(w);
  const explicit = await authorize(w, { user: signedIn.body, email: existingEmail, subject: 'newsubject' });
  assert.equal((await w.post('/v1/google/finish', signedIn.body, explicit)).body.linked, true);
  assert.equal(w.sql('SELECT google_subject FROM users WHERE id = ?', member.id).google_subject, 'newsubject');
});

test('third-party email claims cannot enroll an alias and removing the last credential is rejected', async () => {
  const w = googleWorld();
  await w.user('owner');
  const member = await w.user('existing');
  const link = await authorize(w, { user: member, email: 'mail@example.com' });
  assert.equal((await w.post('/v1/google/finish', member, link)).body.linked, true);
  assert.equal((await w.get('/v1/me/identity', member)).body.verifiedEmail, null);
  w.advance(RULES.confirmMs + 1);
  assert.equal((await w.del('/v1/me/google', member)).body.error, 'confirm_first');
  assert.equal((await w.post('/v1/me/confirm', member, { key: authKey })).status, 200);
  await w.env.DB.prepare('UPDATE users SET password_hash = NULL WHERE id = ?').bind(member.id).run();
  assert.equal((await w.del('/v1/me/google', member)).body.error, 'last_signin_method');
  assert.ok(w.sql('SELECT google_subject FROM users WHERE id = ?', member.id).google_subject);
});

test('email shares two-step verification and password changes or recovery retire the old alias proof', async () => {
  const w = googleWorld();
  w.env.AUTH_PEPPER = 'test-auth-pepper';
  await w.user('owner');
  const member = await w.user('existing');
  const link = await authorize(w, { user: member, email: existingEmail });
  assert.equal((await w.post('/v1/google/finish', member, link)).body.linked, true);
  assert.equal((await enableEmail(w, member)).status, 200);
  const { secret } = (await w.post('/v1/me/two-step', member)).body;
  const digits = () => sixDigits(secret, Math.floor(w.now() / 30_000));
  assert.equal((await w.put('/v1/me/two-step', member, { code: await digits() })).status, 200);
  assert.equal((await emailLogin(w)).body.error, 'code_needed');
  w.advance(30_000);
  assert.equal((await emailLogin(w, emailKey, await digits())).status, 200);
  const next = keyOf('new-password'), nextAlias = keyOf('new-email-key');
  assert.equal((await w.post('/v1/me/password', member, { key: next, email: existingEmail, emailKey: nextAlias })).status, 200);
  assert.equal((await emailLogin(w)).body.error, 'bad_login');
  assert.equal((await emailLogin(w, nextAlias)).body.error, 'code_needed');
  assert.equal((await w.post('/v1/me/password', member, { key: authKey })).status, 200);
  assert.equal((await emailLogin(w, nextAlias)).body.error, 'bad_login');
  assert.equal((await enableEmail(w, member)).status, 200);
  assert.equal((await w.post('/v1/password/claim', null, { handle: 'existing', code: member.recovery, key: next })).status, 200);
  assert.equal((await emailLogin(w)).body.error, 'bad_login');
  assert.equal((await w.post('/v1/login', null, { handle: 'existing', key: next })).body.user.id, member.id);
});

test('email and handle guesses share the same source-and-account limit', async () => {
  const w = googleWorld();
  await w.user('owner');
  const member = await w.user('existing');
  const flow = await authorize(w, { user: member, email: existingEmail });
  assert.equal((await w.post('/v1/google/finish', member, flow)).body.linked, true);
  assert.equal((await enableEmail(w, member)).status, 200);
  const from = (ip, payload) => w.call('POST', '/v1/login', {
    headers: { 'cf-connecting-ip': ip }, json: payload,
  });
  const attacker = '203.0.113.9';
  for (let i = 0; i < RULES.loginFailuresAllowed; i++) {
    const identity = i % 2 ? { handle: 'EXISTING' } : { email: existingEmail };
    assert.equal((await from(attacker, { ...identity, key: keyOf('wrong') })).status, 401);
  }
  assert.equal((await from(attacker, { email: existingEmail, key: emailKey })).status, 429);
  assert.equal((await from(attacker, { handle: 'existing', key: authKey })).status, 429);
  assert.equal((await from('203.0.113.10', { email: existingEmail, key: emailKey })).body.user.id, member.id);
});

test('Play beta has separate consent, allows verified non-Gmail Google contact, and never links identity', async () => {
  const w = googleWorld();
  const owner = await w.user('owner');
  const artist = await w.user('artist');
  const other = await w.user('other');
  const start = await w.post('/v1/google/start', artist, { beta: true });
  assert.equal(start.body.error, 'beta_consent_required');
  const flow = await authorize(w, { user: artist, beta: true, email: 'artist@example.net' });
  assert.equal((await w.post('/v1/google/finish', other, { ...flow, consent: true })).status, 403);
  assert.equal((await w.post('/v1/google/finish', artist, { ...flow })).body.error, 'beta_consent_required');
  const applied = await w.post('/v1/google/finish', artist, { ...flow, consent: true });
  assert.deepEqual(applied.body.application, { email: 'artist@example.net', status: 'pending' });
  assert.equal(applied.body.optIn, null);
  assert.equal(w.sql('SELECT google_subject, verified_email FROM users WHERE id = ?', artist.id).google_subject, null);
  assert.equal(w.sql('SELECT verified_email FROM users WHERE id = ?', artist.id).verified_email, null);
  assert.equal((await w.get('/v1/play-beta/manage', other)).status, 403);
  const admin = (action, more) => w.post('/v1/play-beta/manage', owner, { action, ...more });
  await admin('inventory', { capacity: 2, externalSeats: 0, inventoryReady: true });
  assert.equal((await admin('approve', { email: 'artist@example.net' })).body.entry.status, 'approved');
  assert.equal((await w.get('/v1/play-beta', artist)).body.optIn, null);
  assert.equal((await admin('enroll', { email: 'artist@example.net' })).body.error, 'confirm_play_state');
  await admin('enroll', { email: 'artist@example.net', confirmed: true });
  assert.match((await w.get('/v1/play-beta', artist)).body.optIn, /4701677003797973693$/);
  const duplicate = await authorize(w, { user: other, beta: true, email: 'artist@example.net', subject: 'other' });
  assert.equal((await w.post('/v1/google/finish', other, { ...duplicate, consent: true })).status, 409);
  const unverified = await authorize(w, { user: other, beta: true, email: 'other@example.net', verified: false });
  assert.equal((await w.post('/v1/google/finish', other, { ...unverified, consent: true })).body.error, 'beta_email_unverified');
  await w.post('/v1/play-beta/withdraw', artist);
  assert.equal((await w.get('/v1/play-beta', artist)).body.optIn, null);
  assert.equal(w.sql("SELECT holds_seat FROM play_beta_entries WHERE email = 'artist@example.net'").holds_seat, 1);
  await admin('release', { email: 'artist@example.net', confirmed: true });
  assert.equal(w.sql("SELECT holds_seat FROM play_beta_entries WHERE email = 'artist@example.net'").holds_seat, 0);
});

test('Play capacity counts confirmed external and manual seats atomically through simultaneous approvals', async () => {
  const w = googleWorld();
  const owner = await w.user('owner');
  const admin = (action, more) => w.post('/v1/play-beta/manage', owner, { action, ...more });
  assert.equal(w.sql('SELECT capacity FROM play_beta_pool').capacity, 100);
  await admin('inventory', { capacity: 3, externalSeats: 2, inventoryReady: true });
  await admin('manual', { email: 'manual@example.net', fromInventory: true, confirmed: true });
  assert.equal(w.sql('SELECT external_seats FROM play_beta_pool').external_seats, 1);
  for (const email of ['a@example.net', 'b@example.net']) w.env.DB.db.prepare("INSERT INTO play_beta_entries(email,status,updated_at) VALUES (?, 'pending', 1)").run(email);
  w.env.DB.far = true;
  const decisions = await Promise.all(['a@example.net', 'b@example.net'].map(email => admin('approve', { email })));
  assert.deepEqual(decisions.map(x => x.body.entry.status).sort(), ['approved', 'waitlisted']);
  const csv = await w.get('/v1/play-beta/export', owner);
  const list = Buffer.from(csv.body).toString().trim();
  assert.match(list, /^[ab]@example\.net$/);
  assert.equal((await admin('inventory', { capacity: 2, externalSeats: 1, inventoryReady: true })).status, 409);
});

test('legacy age unknown requires a neutral adult birthday before a Play beta request', async () => {
  const w = googleWorld();
  await w.user('owner');
  const artist = await w.user('artist');
  await w.env.DB.prepare("UPDATE users SET age_band = 'unknown' WHERE id = ?").bind(artist.id).run();
  const flow = await authorize(w, { user: artist, beta: true, email: 'artist@example.net' });
  const apply = dateOfBirth => w.post('/v1/google/finish', artist, { ...flow, consent: true, dateOfBirth });
  assert.equal((await apply('2014-01-01')).status, 403);
  assert.equal((await apply('1990-01-01')).status, 200);
  assert.equal(w.sql('SELECT age_band FROM users WHERE id = ?', artist.id).age_band, 'unknown');
});
