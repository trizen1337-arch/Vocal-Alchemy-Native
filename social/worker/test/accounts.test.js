import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { FakeD1 } from './fakes.js';
import { world, keyOf, T0 } from './harness.js';
import { sixDigits } from '../src/auth.js';

const DAY = 24 * 3600_000;
const login = (w, handle, password, more = {}) => w.post('/v1/login', null, { handle, key: keyOf(password), ...more });

test('the first account needs the owner code, and then owns the place', async () => {
  const w = world();
  const join = (inviteCode) => w.post('/v1/signup', null, { handle: 'early', key: keyOf('x'), dateOfBirth: '1990-01-01', inviteCode });
  assert.equal((await join()).body.error, 'setup_needed');
  assert.equal((await join('guess')).body.error, 'setup_needed');
  delete w.env.OWNER_CODE;
  assert.equal((await join('')).body.error, 'setup_needed');
  w.env.OWNER_CODE = 'Right-One';
  const ok = await join('right one');
  assert.equal(ok.status, 201);
  assert.equal(ok.body.user.role, 'admin');
  assert.equal(ok.body.user.owner, true);
  // Only the first: the code does nothing after that.
  assert.equal((await w.post('/v1/signup', null, { handle: 'second', key: keyOf('x'), dateOfBirth: '1990-01-01', inviteCode: 'right one' })).body.error, 'bad_invite');
});

test('sign in with handle and password, any letter case', async () => {
  const w = world();
  await w.user('Sots');
  const ok = await login(w, 'sots', 'test-pass-123');
  assert.equal(ok.status, 200);
  assert.equal(ok.body.user.handle, 'Sots');
  assert.equal((await w.get('/v1/me', ok.body)).status, 200);
  assert.equal((await login(w, 'Sots', 'wrong')).body.error, 'bad_login');
  assert.equal((await login(w, 'nobody', 'whatever')).body.error, 'bad_login');
});

test('the password itself is never taken, only what the phone made of it', async () => {
  const w = world();
  await w.user('sots');
  assert.equal((await w.post('/v1/login', null, { handle: 'sots', password: 'test-pass-123' })).body.error, 'update_app');
  assert.equal((await w.post('/v1/login', null, { handle: 'sots', key: 'short' })).body.error, 'bad_key');
  const { password_hash: hash } = w.sql(`SELECT password_hash FROM users`);
  assert.match(hash, /^k2\$10000\$[0-9a-f]{32}\$[0-9a-f]{64}$/);
});

test('a pepper is mixed in, also for passwords made before it, and is needed from then on', async () => {
  const w = world();
  await w.user('sots');
  w.env.AUTH_PEPPER = 'a long secret that is not in the database';
  assert.equal((await login(w, 'sots', 'test-pass-123')).status, 200);
  assert.match(w.sql(`SELECT password_hash h FROM users`).h, /^k2p\$/);
  assert.equal((await login(w, 'sots', 'test-pass-123')).status, 200);
  w.env.AUTH_PEPPER = 'another one';
  assert.equal((await login(w, 'sots', 'test-pass-123')).body.error, 'bad_login');
  delete w.env.AUTH_PEPPER;
  assert.equal((await login(w, 'sots', 'test-pass-123')).status, 503);
});

test('guessing is slowed for a handle and for an address', async () => {
  const w = world();
  await w.user('target');
  for (let i = 0; i < 8; i++) await login(w, 'target', `guess-${i}`);
  assert.equal((await login(w, 'target', 'test-pass-123')).body.error, 'too_many_tries');
  w.advance(16 * 60_000);
  assert.equal((await login(w, 'target', 'test-pass-123')).status, 200);
  // Forty different handles from one address.
  const from = (handle, ip) => w.call('POST', '/v1/login', { json: { handle, key: keyOf('nope') }, headers: { 'cf-connecting-ip': ip } });
  for (let i = 0; i < 40; i++) await from(`someone${i}`, '203.0.113.7');
  assert.equal((await from('fresh', '203.0.113.7')).body.error, 'too_many_tries');
  assert.equal((await from('fresh', '203.0.113.8')).body.error, 'bad_login');
});

test('two-step codes match the standard', async () => {
  // RFC 6238, the SHA-1 test secret "12345678901234567890", last six digits.
  const secret = 'GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ';
  assert.equal(await sixDigits(secret, Math.floor(59 / 30)), '287082');
  assert.equal(await sixDigits(secret, Math.floor(1111111109 / 30)), '081804');
  assert.equal(await sixDigits(secret, Math.floor(20000000000 / 30)), '353130');
});

test('two-step sign-in: a code from the app, once, and never without it', async () => {
  const w = world({ AUTH_PEPPER: 'pepper' });
  const u = await w.user('owner');
  const start = await w.post('/v1/me/two-step', u);
  assert.match(start.body.link, /^otpauth:\/\/totp\/Deivox:owner\?secret=[A-Z2-7]{32}&issuer=Deivox$/);
  assert.ok(!w.sql(`SELECT totp_secret s FROM users`).s.includes(start.body.secret)); // sealed in the database
  const digits = (back = 0) => sixDigits(start.body.secret, Math.floor(w.now() / 30_000) - back);
  // Not on until a code from it comes back.
  assert.equal((await login(w, 'owner', 'test-pass-123')).status, 200);
  assert.equal((await w.put('/v1/me/two-step', u, { code: '000000' })).body.error, 'bad_code');
  assert.equal((await w.put('/v1/me/two-step', u, { code: await digits() })).body.twoStep, true);
  assert.equal((await login(w, 'owner', 'test-pass-123')).body.error, 'code_needed');
  assert.equal((await login(w, 'owner', 'wrong')).body.error, 'bad_login');
  // The code that turned it on is used up; the next one works, once.
  assert.equal((await login(w, 'owner', 'test-pass-123', { code: await digits() })).body.error, 'bad_code');
  w.advance(30_000);
  const code = await digits();
  assert.equal((await login(w, 'owner', 'test-pass-123', { code })).status, 200);
  assert.equal((await login(w, 'owner', 'test-pass-123', { code })).body.error, 'bad_code');
  // A phone clock half a minute behind is fine, two minutes is not.
  w.advance(120_000);
  assert.equal((await login(w, 'owner', 'test-pass-123', { code: await digits(4) })).body.error, 'bad_code');
  assert.equal((await login(w, 'owner', 'test-pass-123', { code: await digits(1) })).status, 200);
});

test('changes that matter ask for the password again', async () => {
  const w = world();
  const u = await w.user('changer');
  w.advance(11 * 60_000);
  const change = () => w.post('/v1/me/password', u, { key: keyOf('new-pass-456') });
  assert.equal((await change()).body.error, 'confirm_first');
  assert.equal((await w.post('/v1/me/recovery-code', u)).body.error, 'confirm_first');
  assert.equal((await w.post('/v1/me/two-step', u)).body.error, 'confirm_first');
  assert.equal((await w.del('/v1/me', u)).body.error, 'confirm_first');
  assert.equal((await w.post('/v1/me/confirm', u, { key: keyOf('nope') })).body.error, 'bad_password');
  assert.equal((await w.post('/v1/me/confirm', u, { key: keyOf('test-pass-123') })).status, 200);
  assert.equal((await change()).status, 200);
  assert.equal((await login(w, 'changer', 'new-pass-456')).status, 200);
  assert.equal((await login(w, 'changer', 'test-pass-123')).body.error, 'bad_login');
});

test('phones: listed by name, signed out one at a time or all, and by a new password', async () => {
  const w = world();
  const u = await w.user('phones');
  const tablet = (await login(w, 'phones', 'test-pass-123', { device: 'Galaxy Tab <S9>' })).body;
  const old = (await login(w, 'phones', 'test-pass-123', { device: 'Old phone' })).body;
  const list = (await w.get('/v1/me/devices', u)).body.devices;
  assert.deepEqual(list.map((d) => d.device).sort(), ['', 'Galaxy Tab S9', 'Old phone']);
  assert.equal(list.filter((d) => d.here).length, 1);
  // A sign-in somewhere new shows in the activity.
  assert.ok((await w.get('/v1/activity', u)).body.items.some((n) => n.kind === 'signed_in' && n.body === 'Old phone'));
  await w.del(`/v1/me/devices/${list.find((d) => d.device === 'Old phone').id}`, u);
  assert.equal((await w.get('/v1/me', old)).status, 401);
  assert.equal((await w.get('/v1/me', tablet)).status, 200);
  await w.post('/v1/me/password', u, { key: keyOf('fresh') });
  assert.equal((await w.get('/v1/me', tablet)).status, 401);
  assert.equal((await w.get('/v1/me', u)).status, 200);
});

test('a phone not used for 90 days, or signed in for a year, signs in again', async () => {
  const w = world();
  const u = await w.user('idle');
  w.advance(89 * DAY);
  assert.equal((await w.get('/v1/me', u)).status, 200);
  w.advance(91 * DAY);
  assert.equal((await w.get('/v1/me', u)).body.error, 'signed_out');
  const again = (await login(w, 'idle', 'test-pass-123')).body;
  for (let i = 0; i < 7; i++) { w.advance(50 * DAY); assert.equal((await w.get('/v1/me', again)).status, 200); }
  w.advance(50 * DAY);
  assert.equal((await w.get('/v1/me', again)).status, 401);
});

test('the recovery code gets an account back once, signs out everything and hands over a new one', async () => {
  const w = world();
  const u = await w.user('lost');
  assert.match(u.recovery, /^[A-Z2-9]{4}(-[A-Z2-9]{4}){3}$/);
  w.env.DB.db.exec(`UPDATE users SET totp_on = 1, totp_secret = 'ABC'`);
  const claim = (code) => w.post('/v1/password/claim', null, { handle: 'lost', key: keyOf('brand new'), code });
  assert.equal((await claim('')).body.error, 'no_claim');
  assert.equal((await claim('AAAA-BBBB-CCCC-DDDD')).body.error, 'no_claim');
  const ok = await claim(u.recovery.toLowerCase().replaceAll('-', ' '));
  assert.equal(ok.status, 200);
  assert.notEqual(ok.body.recoveryCode, u.recovery);
  assert.equal((await claim(u.recovery)).body.error, 'no_claim');
  assert.equal((await w.get('/v1/me', u)).status, 401);
  assert.equal((await login(w, 'lost', 'brand new')).status, 200); // and two-step is off until it is set up again
});

test('an account without a password can only be claimed with a code', async () => {
  const w = world();
  await w.user('boss');
  const u = await w.user('oldtimer');
  w.env.DB.db.exec(`UPDATE users SET password_hash = NULL WHERE id = '${u.id}'`);
  assert.equal((await login(w, 'oldtimer', 'anything')).body.error, 'bad_login');
  // The old way: a window without a code. It opens nothing any more.
  w.env.DB.db.exec(`INSERT INTO password_claims (user_id, expires_at) VALUES ('${u.id}', ${w.now() + 3600_000})`);
  assert.equal((await w.post('/v1/password/claim', null, { handle: 'oldtimer', key: keyOf('mine now') })).body.error, 'no_claim');
  assert.equal((await w.post('/v1/password/claim', null, { handle: 'oldtimer', key: keyOf('mine now'), code: 'null' })).body.error, 'no_claim');
  // Signed in, it can set one without being asked for the one it doesn't have.
  w.advance(3600_000);
  const first = await w.post('/v1/me/password', u, { key: keyOf('first one') });
  assert.equal(first.status, 200);
  assert.equal((await login(w, 'oldtimer', 'first one')).status, 200);
  // It comes with a recovery code, and a later change leaves that alone.
  assert.match(first.body.recoveryCode, /^([A-Z2-9]{4}-){3}[A-Z2-9]{4}$/);
  assert.deepEqual((await w.post('/v1/me/password', u, { key: keyOf('second one') })).body, { ok: true });
  const back = await w.post('/v1/password/claim', null, { handle: 'oldtimer', key: keyOf('third one'), code: first.body.recoveryCode });
  assert.equal(back.status, 200);
});

test('an admin reset code works once, for a day, and never on the owner or another admin', async () => {
  const w = world();
  const owner = await w.user('boss');
  const mod = await w.user('mod');
  const u = await w.user('forgetful');
  assert.equal((await w.post('/v1/admin/password-reset', u, { handle: 'boss' })).body.error, 'admins_only');
  assert.equal((await w.post('/v1/admin/roles', owner, { handle: 'mod', role: 'admin' })).status, 200);
  assert.equal((await w.post('/v1/admin/password-reset', mod, { handle: 'boss' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/password-reset', owner, { handle: 'boss' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/password-reset', mod, { handle: 'mod' })).body.error, 'owner_only');
  const claim = (code) => w.post('/v1/password/claim', null, { handle: 'forgetful', key: keyOf('new-pass-789'), code });
  const r = await w.post('/v1/admin/password-reset', mod, { handle: 'forgetful' });
  assert.match(r.body.code, /^[A-Z2-9]{8}$/);
  assert.equal((await claim('WRONG234')).body.error, 'no_claim');
  assert.equal((await claim(r.body.code.toLowerCase())).status, 200);
  assert.equal((await claim(r.body.code)).body.error, 'no_claim');
  assert.equal((await login(w, 'forgetful', 'new-pass-789')).status, 200);
  const late = await w.post('/v1/admin/password-reset', mod, { handle: 'forgetful' });
  w.advance(25 * 3600_000);
  assert.equal((await claim(late.body.code)).body.error, 'no_claim');
  // Making a reset code is one of the things that ask for the password again.
  assert.equal((await w.post('/v1/admin/password-reset', mod, { handle: 'forgetful' })).body.error, 'confirm_first');
});

test('nobody touches the owner, and only the owner makes or removes admins', async () => {
  const w = world();
  const owner = await w.user('boss');
  const mod = await w.user('mod');
  const other = await w.user('other');
  await w.post('/v1/admin/roles', owner, { handle: 'mod', role: 'admin' });
  await w.post('/v1/admin/roles', owner, { handle: 'other', role: 'admin' });
  const ban = (by, who, action = 'ban') => w.post('/v1/admin/actions', by, { action, targetType: 'user', targetId: who.id });
  assert.equal((await ban(mod, owner)).body.error, 'owner_only');
  assert.equal((await ban(mod, other)).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', mod, { handle: 'boss', role: 'user' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', mod, { handle: 'other', role: 'user' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', owner, { handle: 'boss', role: 'user' })).body.error, 'owner_only');
  assert.equal((await w.del('/v1/me', owner)).body.error, 'owner_stays');
  assert.equal((await ban(owner, other)).status, 200);
  const fan = await w.user('fan');
  assert.equal((await w.post('/v1/admin/roles', mod, { handle: 'fan', role: 'admin' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', mod, { handle: 'fan', role: 'reviewer' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', owner, { handle: 'fan', role: 'reviewer' })).status, 200);
  assert.equal((await ban(mod, fan)).status, 200);
});

test('invites: five unused at a time, and they run out after a month', async () => {
  const w = world();
  await w.user('boss');
  const u = await w.user('crew');
  const codes = [];
  for (let i = 0; i < 5; i++) codes.push((await w.post('/v1/invites', u, { uses: 1 })).body.code);
  assert.equal((await w.post('/v1/invites', u, { uses: 1 })).body.error, 'invite_limit');
  await w.user('friend', { invite: codes[0] });
  assert.equal((await w.post('/v1/invites', u, { uses: 1 })).status, 201);
  w.advance(31 * DAY);
  assert.equal((await w.post('/v1/signup', null, { handle: 'tardy', key: keyOf('x'), dateOfBirth: '1990-01-01', inviteCode: codes[1] })).body.error, 'bad_invite');
});

test('deleting an account takes its songs, pictures and files with it and frees the handle', async () => {
  const w = world();
  const boss = await w.user('boss');
  const u = await w.user('leaver');
  const mate = await w.user('mate');
  const id = await w.track(u);
  await w.call('PUT', '/v1/me/avatar', { token: u.token, bytes: new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3]) });
  await w.put('/v1/users/leaver/follow', mate);
  await w.put('/v1/users/mate/follow', u);
  await w.post('/v1/crews', u, { name: 'Ours', slug: 'ours' });
  const code = (await w.get('/v1/crews/ours', u)).body.crew.inviteCode;
  await w.post('/v1/crews/join', mate, { code });
  await w.post(`/v1/tracks/${id}/comments`, mate, { body: 'hard' });
  assert.ok(w.env.MEDIA.objects.size > 0);
  assert.equal((await w.del('/v1/me', u)).status, 200);
  assert.equal(w.env.MEDIA.objects.size, 0);
  assert.equal(w.sql(`SELECT bytes b FROM usage WHERE who = '*'`).b, 0);
  assert.equal((await w.get('/v1/me', u)).status, 401);
  assert.equal((await w.get(`/v1/tracks/${id}`, mate)).status, 404);
  assert.equal((await w.get('/v1/users/leaver', mate)).status, 404);
  assert.equal((await w.get('/v1/me', mate)).body.user.followers, 0);
  assert.equal((await w.get('/v1/crews/ours', mate)).body.crew.yourRole, 'owner');
  assert.equal((await w.user('leaver')).handle, 'leaver');
  assert.equal((await w.get('/v1/me', boss)).status, 200);
});

test("the live server's one account comes through the update: still signed in, the owner, and asked for a password", async () => {
  const token = 'token-from-the-first-version';
  const DB = new FakeD1((file, db) => {
    if (!file.startsWith('0005')) return;
    db.prepare(`INSERT INTO users (id, handle, display_name, role, created_at, recovery_hash) VALUES ('u_1', 'sots', 'SotS', 'admin', ?, 'old')`).run(T0 - DAY);
    db.prepare(`INSERT INTO sessions (token_hash, user_id, created_at, last_seen) VALUES (?, 'u_1', ?, ?)`).run(createHash('sha256').update(token).digest('hex'), T0 - DAY, T0 - DAY);
  });
  const w = world({ DB, AUTH_PEPPER: 'p'.repeat(64), OWNER_CODE: undefined, TAKEDOWN_CONTACT: '' });
  const me = { token };
  const first = (await w.get('/v1/me', me)).body.user;
  assert.equal(first.owner, true);
  assert.equal(first.hasPassword, false);
  assert.deepEqual((await w.get('/v1/rooms?tab=public', me)).body.rooms.map((r) => r.name).sort(), ['Collabs', 'Public chat']);
  const set = await w.post('/v1/me/password', me, { key: keyOf('mine at last') });
  assert.match(set.body.recoveryCode, /^([A-Z2-9]{4}-){3}[A-Z2-9]{4}$/);
  assert.equal((await w.get('/v1/me', me)).body.user.hasPassword, true);
  assert.equal((await login(w, 'sots', 'mine at last')).status, 200);
  // And the first friend can be let in.
  const invite = await w.post('/v1/invites', me, { uses: 1 });
  assert.equal((await w.call('POST', '/v1/signup', { json: { handle: 'lyrical', key: keyOf('x'), dateOfBirth: '1990-01-01', inviteCode: invite.body.code } })).status, 201);
  assert.equal((await w.get('/v1/feed/hot', me)).status, 200);
  assert.equal((await w.get('/v1/pulse?detail=1', me)).status, 200);
});
