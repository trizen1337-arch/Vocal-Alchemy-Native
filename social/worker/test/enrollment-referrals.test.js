import assert from 'node:assert/strict';
import test from 'node:test';
import { world, keyOf } from './harness.js';
import { FakeD1 } from './fakes.js';
import { wrongCounts } from './counts.js';
import { DAY, sha256 } from '../src/util.js';

const settings = '/v1/admin/enrollment';
const panel = '/v1/career/referrals';
const policy = { open: true, generate: true, rewards: false, suspended: false,
  credits: 3, minDays: 7, minSongs: 1, dailyUserCap: 3, dailyTotalCap: 3 };
const signup = (handle, extra) => ({ handle, key: keyOf('test-pass-123'), dateOfBirth: '1990-01-01', ...extra });
const join = (w, handle, extra) => w.post('/v1/signup', null, signup(handle, extra));
const set = async (w, owner, parts = {}) => {
  const r = await w.put(settings, owner, { ...policy, ...parts });
  assert.equal(r.status, 200, JSON.stringify(r.body));
};
const proof = (w, user, subject = user.id) => w.env.DB.db.prepare(
  'UPDATE users SET google_subject = ?, verified_email = ? WHERE id = ?',
).run(subject, user.handle + '@gmail.com', user.id);
const grant = async (w, user) => {
  w.env.PUBLIC_SITE_ORIGIN = 'https://deivox.win';
  const r = await w.post(panel, user);
  assert.equal(r.status, 200, JSON.stringify(r.body));
  assert.equal(r.body.link, 'https://deivox.win/account?referral=' + encodeURIComponent(r.body.code));
  return r.body.code;
};
async function accepted(w, response) {
  assert.equal(response.status, 201, JSON.stringify(response.body));
  const u = { ...response.body.user, token: response.body.token };
  const {version} = (await w.get('/v1/community-rules')).body;
  assert.equal((await w.post('/v1/me/rules', u, { version, accepted: true })).status, 200);
  return u;
}
const boot = async () => {
  const w = world({ AUTH_PEPPER: 'test-only-referral-key', GOOGLE_CLIENT_ID: 'client', GOOGLE_CLIENT_SECRET: 'secret',
    GOOGLE_REDIRECT_URI: 'https://example.test/v1/google/callback' });
  const owner = await w.user('owner');
  w.lockOwner();
  const artist = await w.user('referrer');
  proof(w, artist);
  return { w, owner, artist };
};

test('open enrollment preserves readiness and owner control, and invites remain redeemable', async () => {
  const {w, owner, artist} = await boot();
  assert.equal((await w.get('/v1/enrollment')).body.open, false);
  assert.equal((await join(w, 'closed')).body.error, 'invite_required');
  assert.equal((await w.get(settings, artist)).status, 403);
  assert.equal((await w.put(settings, artist, policy)).status, 403);
  await set(w, owner);
  assert.equal((await w.get('/v1/enrollment')).body.open, true);
  assert.equal((await join(w, 'openuser')).status, 201);
  assert.equal((await join(w, 'young', {dateOfBirth:'2020-01-01'})).body.error, 'age_required');
  w.env.TAKEDOWN_CONTACT = '';
  assert.equal((await join(w, 'guarded')).body.error, 'invite_required');
  w.env.TAKEDOWN_CONTACT = 'help@example.test';
  await set(w, owner, { open: false });
  const { code } = (await w.post('/v1/invites', owner, { uses: 1 })).body;
  assert.equal((await join(w, 'invalid', { inviteCode: 'wrong' })).body.error, 'bad_invite');
  assert.equal((await join(w, 'invited', { inviteCode: code })).status, 201);
  assert.equal((await join(w, 'used', { inviteCode: code })).body.error, 'bad_invite');
  assert.equal((await w.get('/v1/me', artist)).body.user.id, artist.id);
});

test('Google finishes registration with a referral and cannot reattribute an existing account', async () => {
  const {w, owner, artist} = await boot();
  await set(w, owner);
  const code = await grant(w, artist);
  async function flow(state, subject) {
    const poll = 'P'.repeat(43);
    w.env.DB.db.prepare(`INSERT INTO google_flows (state,verifier_hash,pkce,nonce,expires_at,subject,verified_email)
      VALUES (?,?,'','',?,?,?)`).run(state, await sha256(poll), w.now() + 30_000, subject, subject + '@gmail.com');
    return { state, poll };
  }
  const payload = await flow('A'.repeat(43), 'google-recruit');
  const finish = (input) => w.post('/v1/google/finish', null, input);
  const r = await finish({ ...payload, signup: signup('googleuser', { referralCode: code }) });
  assert.equal(r.status, 201, JSON.stringify(r.body));
  assert.equal(w.sql('SELECT referrer_id FROM referral_signups WHERE recruit_id = ?', r.body.user.id).referrer_id, artist.id);
  assert.equal((await finish({ ...payload, signup: signup('replayed', { referralCode: code }) })).status, 400);
  const again = await flow('B'.repeat(43), 'google-recruit');
  assert.equal((await finish({ ...again, signup: signup('newhandle', { referralCode: code }) })).body.error, 'google_already_linked');
  assert.equal((await finish(again)).body.user.id, r.body.user.id);
  assert.equal(w.sql('SELECT COUNT(*) n FROM referral_signups').n, 1);
  assert.equal(w.sql('SELECT COUNT(*) n FROM credit_ledger WHERE reason = ?', 'referral').n, 0);
});

test('concurrent signup consumes the final referral slot once and rejects unavailable, expired and banned referrals', async () => {
  const {w, owner, artist} = await boot();
  await set(w, owner);
  const code = await grant(w, artist);
  w.env.DB.db.prepare('UPDATE referral_codes SET remaining = 1').run();
  w.env.DB.far = true;
  const results = await Promise.all(['lastone', 'lasttwo'].map((h) => join(w, h, { referralCode: code })));
  w.env.DB.far = false;
  assert.deepEqual(results.map((r) => r.status).sort(), [201, 403]);
  assert.equal(results.find((r) => r.status === 403).body.error, 'bad_referral');
  assert.equal(w.sql('SELECT COUNT(*) n FROM referral_signups').n, 1);
  assert.equal((await w.post(panel, artist)).status, 403);
  w.env.DB.db.prepare('UPDATE referral_codes SET expires_at = ?').run(w.now());
  assert.equal((await join(w, 'expired', { referralCode: code })).body.error, 'bad_referral');
  const newCode = await grant(w, artist);
  w.env.DB.db.prepare('UPDATE users SET banned = 1 WHERE id = ?').run(artist.id);
  assert.equal((await join(w, 'bannedref', { referralCode: newCode })).body.error, 'bad_referral');
});

test('only qualified referrals pay, global budget and idempotency are atomic, and suspension preserves history', async () => {
  const {w, owner, artist} = await boot();
  const other = await w.user('otherref');
  proof(w, other);
  await set(w, owner);
  const a = await accepted(w, await join(w, 'newfirst', { referralCode: await grant(w, artist) }));
  const b = await accepted(w, await join(w, 'newsecond', { referralCode: await grant(w, other) }));
  const id = (u) => w.sql('SELECT id FROM referral_signups WHERE recruit_id=?', u.id).id;
  const claim = (u, recruit) => w.post(panel + '/' + id(recruit) + '/claim', u);
  assert.equal((await claim(artist, a)).status, 409);
  assert.equal((await claim(artist, b)).status, 404);
  for (const u of [a, b]) { proof(w, u); await w.track(u); }
  await set(w, owner, { rewards: true });
  assert.equal((await claim(artist, a)).status, 409, 'minimum age');
  w.advance(7 * DAY);
  assert.equal((await w.post('/v1/me/confirm', owner, { key: keyOf('test-pass-123') })).status, 200);
  const before = (await w.get(panel, artist)).body;
  assert.deepEqual(before.claimable, [id(a)]);
  assert.ok(!JSON.stringify(before).includes(a.handle));
  w.env.DB.far = true;
  const paid = await Promise.all([claim(artist, a), claim(artist, a), claim(other, b)]);
  w.env.DB.far = false;
  assert.ok(paid.some((r) => r.status === 200));
  assert.equal(w.sql("SELECT COUNT(*) n FROM credit_ledger WHERE reason='referral'").n, 1);
  const used = (await w.get(panel, artist)).body.earned ? artist : other;
  assert.equal((await w.get(panel, used)).body.earned, 3);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
  await set(w, owner, { rewards: true, suspended: true });
  assert.equal((await w.get('/v1/enrollment')).body.open, false);
  assert.equal((await w.get(panel, artist)).body.code, null);
  assert.equal((await join(w, 'suspended')).body.error, 'invite_required');
  assert.equal((await w.get(panel, used)).body.earned, 3);
  assert.equal(w.sql('SELECT COUNT(*) n FROM referral_signups').n, 2);
});

test('migration retains old invitations, membership and balances without enabling rewards', () => {
  const db = new FakeD1((file, sql) => {
    if (!file.startsWith('0042_')) return;
    sql.exec(`INSERT INTO users (id,handle,created_at,recovery_hash,credits,premium_until)
      VALUES ('old','old',0,'test',77,100);
      INSERT INTO invites (code,created_by,uses_left,created_at) VALUES ('OLD','old',2,1);`);
  }).db;
  assert.deepEqual(Object.values(db.prepare("SELECT credits,premium_until FROM users WHERE id='old'").get()), [77,100]);
  assert.equal(db.prepare("SELECT uses_left FROM invites WHERE code='OLD'").get().uses_left, 2);
  assert.equal(db.prepare('SELECT COUNT(*) n FROM enrollment_policy').get().n, 0);
});

test('self-referral and identity reuse do not pay after account recreation', async () => {
  const {w, owner, artist} = await boot();
  await set(w, owner, { rewards: true });
  const code = await grant(w, artist);
  assert.equal((await join(w, artist.handle, { referralCode: code })).body.error, 'handle_taken');
  const enrolled = await accepted(w, await join(w, 'firstacct', { inviteCode: code }));
  proof(w, enrolled, 'same-provider-subject');
  await w.track(enrolled);
  w.advance(7 * DAY);
  const id = (u) => w.sql('SELECT id FROM referral_signups WHERE recruit_id = ?', u.id).id;
  const pay = (u) => w.post(panel + '/' + id(u) + '/claim', artist);
  assert.equal((await pay(enrolled)).body.paid, 3);

  assert.equal((await w.post("/v1/me/confirm", enrolled, { key: keyOf("test-pass-123") })).status, 200);
  assert.equal((await w.del('/v1/me', enrolled)).status, 200);
  const next = await accepted(w, await join(w, 'secondacct', { referralCode: code }));
  proof(w, next, 'same-provider-subject');
  await w.track(next);
  w.advance(7 * DAY);
  assert.equal((await pay(next)).status, 409);
  assert.equal(w.sql("SELECT COUNT(*) n FROM credit_ledger WHERE reason='referral'").n, 1);
  assert.equal((await w.get(panel, artist)).body.earned, 3);
});

test('legacy invite and referral can be supplied together in closed enrollment without stacking the same referrer', async () => {
  const {w, owner, artist} = await boot();
  await set(w, owner, { open: false, rewards: true });
  const referralCode = await grant(w, artist);
  assert.equal((await join(w, 'referalone', { referralCode })).body.error, 'invite_required');
  const { code: inviteCode } = (await w.post('/v1/invites', artist, { uses: 1 })).body;
  const joined = await accepted(w, await join(w, 'bothcodes', { referralCode, inviteCode }));
  proof(w, joined);
  await w.track(joined);
  w.advance(7 * DAY);
  const id = w.sql('SELECT id FROM referral_signups WHERE recruit_id = ?', joined.id).id;
  assert.equal((await w.post(panel + '/' + id + '/claim', artist)).status, 409);
  assert.equal(w.sql("SELECT COUNT(*) n FROM credit_ledger WHERE reason='friend'").n, 1);
  assert.equal(w.sql("SELECT COUNT(*) n FROM credit_ledger WHERE reason='referral'").n, 0);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('emergency suspension applied during signup leaves the code and invitation unspent', async () => {
  const {w, owner, artist} = await boot();
  await set(w, owner);
  const referralCode = await grant(w, artist);
  const {code: inviteCode} = (await w.post('/v1/invites', owner, { uses: 1 })).body;
  const batch = w.env.DB.batch.bind(w.env.DB);
  w.env.DB.batch = async (stmts) => {
    if (stmts[0].sql.includes('INSERT INTO users')) {
      w.env.DB.batch = batch;
      await set(w, owner, { suspended: true });
    }
    return batch(stmts);
  };
  assert.equal((await join(w, 'midway', { referralCode, inviteCode })).body.error, 'bad_referral');
  assert.equal(w.sql('SELECT remaining FROM referral_codes WHERE code=?', referralCode).remaining, 5);
  assert.equal(w.sql('SELECT uses_left FROM invites WHERE code=?', inviteCode).uses_left, 1);
  assert.equal(w.sql("SELECT COUNT(*) n FROM users WHERE handle='midway'").n, 0);
});

test('the per-referrer budget holds under contention independently of the global cap', async () => {
  const {w, owner, artist} = await boot();
  await set(w, owner, { rewards: true, dailyTotalCap: 12 });
  const referralCode = await grant(w, artist);
  const recruits = [];
  for (const handle of ['firstjoin', 'secondjoin']) {
    const recruit = await accepted(w, await join(w, handle, { referralCode }));
    proof(w, recruit);
    await w.track(recruit);
    recruits.push(w.sql('SELECT id FROM referral_signups WHERE recruit_id = ?', recruit.id).id);
  }
  w.advance(7 * DAY);
  const pay = (id) => w.post(panel + '/' + id + '/claim', artist);
  w.env.DB.far = true;
  const result = await Promise.all(recruits.map(pay));
  w.env.DB.far = false;
  assert.deepEqual(result.map((r) => r.status).sort(), [200, 409]);
  w.advance(DAY);
  assert.equal((await pay(recruits[result.findIndex((r) => r.status === 409)])).body.paid, 3);
  assert.equal((await w.get(panel, artist)).body.earned, 6);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});
