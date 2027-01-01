// Joining with an email address (src/emailJoin.js).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';

const BORN = '1990-01-01', outbox = [];
const ON = { MAIL: { send: async (m) => { outbox.push(m); } }, MAIL_FROM: 'hello@deivox.test', SITE_URL: 'https://deivox.test', OPEN_SIGNUPS: 'true' };
const code = () => /^\d{6}/.exec(outbox.at(-1).text)[0];
async function town(vars = ON) {
  const w = world(vars), boss = await w.user('boss');
  w.lockOwner();
  const { code: invite } = (await w.post('/v1/invites', boss, { uses: 20 })).body;
  const start = (email, dateOfBirth = BORN) => w.post('/v1/email/start', null, { email, dateOfBirth });
  const join = (email, emailCode, more = {}) => w.post('/v1/signup', null, { handle: 'newone', key: keyOf('test-pass-123'), emailKey: keyOf('mail:test-pass-123'), inviteCode: invite, dateOfBirth: BORN, email, emailCode, ...more });
  return { w, boss, invite, start, join };
}

test('without a sender it is not there', async () => {
  const { w, start, join } = await town({});
  assert.equal((await w.get('/v1/enrollment')).body.email, false);
  assert.equal((await start('a@b.test')).body.error, 'email_unavailable');
  assert.equal((await join('a@b.test', '123456')).body.error, 'email_unavailable');
});

test('a code from the mail makes an account that signs in by email or handle', async () => {
  const { w, start, join } = await town();
  assert.equal((await w.get('/v1/enrollment')).body.email, true);
  assert.equal((await start('not an address')).body.error, 'bad_email');
  assert.deepEqual((await start('New@One.test')).body, { ok: true });
  assert.equal(outbox.at(-1).to, 'new@one.test');
  const right = code(), wrong = right === '000000' ? '000001' : '000000';
  assert.ok(!/one\.test/i.test(JSON.stringify(w.sql('SELECT * FROM email_codes'))) && !JSON.stringify(w.sql('SELECT * FROM email_codes')).includes(right));
  assert.equal((await w.post('/v1/email/check', null, { email: 'new@one.test', emailCode: wrong })).body.error, 'bad_email_code');
  assert.deepEqual((await w.post('/v1/email/check', null, { email: 'new@one.test', emailCode: right })).body, { ok: true });
  assert.equal((await join('new@one.test', wrong)).body.error, 'bad_email_code');
  assert.equal((await join('other@one.test', right)).body.error, 'email_expired');
  // A handle that's taken doesn't cost the code.
  assert.equal((await join('new@one.test', right, { handle: 'boss' })).body.error, 'handle_taken');
  const r = await join('new@one.test', right);
  assert.equal(r.status, 201, JSON.stringify(r.body));
  assert.ok(r.body.recoveryCode);
  assert.equal(w.sql('SELECT COUNT(*) n FROM email_codes').n, 0);
  assert.equal((await w.post('/v1/login', null, { email: 'new@one.test', key: keyOf('mail:test-pass-123') })).status, 200);
  assert.equal((await w.post('/v1/login', null, { handle: 'newone', key: keyOf('test-pass-123') })).status, 200);
  assert.deepEqual((({ verifiedEmail, emailSignIn }) => [verifiedEmail, emailSignIn])((await w.get('/v1/me/identity', { token: r.body.token })).body), ['new@one.test', true]);
  // Starting again with an address that has an account says so only to whoever reads its mail.
  w.advance(1000);
  assert.deepEqual((await start('new@one.test')).body, { ok: true });
  assert.equal((await w.post('/v1/email/check', null, { email: 'new@one.test', emailCode: code() })).body.error, 'email_taken');
});

test('a code runs out, after a quarter of an hour and after ten tries, and mail is limited', async () => {
  const { w, start, join } = await town();
  await start('a@one.test');
  w.advance(15 * 60_000 + 1);
  assert.equal((await join('a@one.test', code())).body.error, 'email_expired');
  await start('a@one.test');
  const right = code(), wrong = right === '000000' ? '000001' : '000000';
  for (let i = 0; i < 10; i++) assert.equal((await w.post('/v1/email/check', null, { email: 'a@one.test', emailCode: wrong })).body.error, 'bad_email_code');
  assert.equal((await join('a@one.test', right)).body.error, 'email_expired');
  let last;
  for (let i = 0; i < 5; i++) { w.advance(16 * 60_000); last = await start('a@one.test'); }
  assert.equal(last.status, 429);
});

test('absent or null email stays a username signup when mail is on', async () => {
  const { w, invite } = await town();
  const base = { key: keyOf('test-pass-123'), dateOfBirth: BORN, inviteCode: invite };
  const absent = await w.post('/v1/signup', null, { ...base, handle: 'no_mail' });
  assert.equal(absent.status, 201, JSON.stringify(absent.body));
  const nil = await w.post('/v1/signup', null, { ...base, handle: 'null_mail', email: null, emailCode: null, emailKey: null });
  assert.equal(nil.status, 201, JSON.stringify(nil.body));
  const row = w.sql(`SELECT verified_email, email_password_hash FROM users WHERE handle = 'null_mail'`);
  assert.equal(row.verified_email, null);
  assert.equal(row.email_password_hash, null);
});

test('somebody under 18 is sent to the username way before any mail goes out', async () => {
  const { w, start, join } = await town({ ...ON, YOUNG_ACCOUNTS: '13_15,16_17', YOUNG_PLACES: 'any' }), before = outbox.length;
  assert.equal((await start('teen@one.test', '2012-03-09')).body.error, 'young_password');
  assert.equal((await start('child@one.test', '2017-03-09')).body.error, 'age_required');
  assert.equal(outbox.length, before);
  // A different birthday on the form than at the start.
  await start('teen@one.test');
  assert.equal((await join('teen@one.test', code(), { dateOfBirth: '2012-03-09' })).body.error, 'young_password');
  const r = await join(null, null, { dateOfBirth: '2012-03-09' });
  assert.equal(r.status, 201, JSON.stringify(r.body));
  assert.equal(w.sql('SELECT verified_email e FROM users WHERE handle = ?', 'newone').e, null);
  // Where under 18 is closed they hear what everybody that age does.
  w.env.YOUNG_ACCOUNTS = '';
  assert.equal((await start('teen@one.test', '2012-03-09')).body.error, 'age_required');
});
