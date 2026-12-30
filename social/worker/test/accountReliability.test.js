import test from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { rewardInviter } from '../src/career.js';
import { RULES } from '../src/rules.js';

test('open enrollment rejects malformed supplied invites and concurrent redemption attributes only one artist', async () => {
  const w = world({ OPEN_SIGNUPS: 'true' });
  const owner = await w.user('owner');
  w.lockOwner();
  const join = (handle, inviteCode) => w.post('/v1/signup', null, {
    handle, inviteCode, displayName: 'DJ Moon & Co.', dateOfBirth: '1990-01-01', key: keyOf('local password'),
  });
  assert.equal((await join('invalid', '!!!')).body.error, 'bad_invite');
  assert.equal((await join('bad!', '')).body.error, 'bad_handle');
  assert.equal((await join('Uninvited')).status, 201);
  assert.equal((await join('unINVITED')).body.error, 'handle_taken');
  const { code } = (await w.post('/v1/invites', owner)).body;
  const results = await Promise.all(['First', 'Second'].map(h => join(h, code)));
  assert.deepEqual(results.map(r => r.status).sort(), [201, 403]);
  assert.equal((await join('third', code)).body.error, 'bad_invite');
  assert.equal(w.sql('SELECT COUNT(*) n FROM users WHERE invited_by = ?', owner.id).n, 1);
  assert.equal(w.sql('SELECT display_name FROM users WHERE invited_by = ?', owner.id).display_name, 'DJ Moon & Co.');
  assert.equal(w.sql('SELECT uses_left FROM invites WHERE code = ?', code).uses_left, 0);
});

test('referral payout rolls back with a failed credit, retries once and honors historical claims', async () => {
  const w = world();
  const owner = await w.user('owner');
  const artist = await w.user('artist');
  const user = w.sql('SELECT * FROM users WHERE id = ?', artist.id);
  const credits = () => w.sql('SELECT credits FROM users WHERE id = ?', owner.id).credits;
  const before = credits();
  w.env.DB.db.exec("CREATE TRIGGER interrupt BEFORE INSERT ON credit_ledger BEGIN SELECT RAISE(ABORT,'offline'); END");
  await assert.rejects(rewardInviter(w.env, user), /offline/);
  w.env.DB.db.exec('DROP TRIGGER interrupt');
  assert.equal(w.sql('SELECT COUNT(*) n FROM career_claims WHERE step = ?', 'friend:' + artist.id).n, 0);
  await Promise.all([rewardInviter(w.env, user), rewardInviter(w.env, user)]);
  assert.equal(credits(), before + RULES.career.friend);
  assert.equal(w.sql("SELECT COUNT(*) n FROM credit_ledger WHERE reason = 'friend'").n, 1);
  const legacy = await w.user('legacy');
  w.env.DB.db.prepare('INSERT INTO career_claims(user_id,step,created_at) VALUES (?,?,?)').run(owner.id, 'friend:' + legacy.id, w.now());
  await rewardInviter(w.env, w.sql('SELECT * FROM users WHERE id = ?', legacy.id));
  assert.equal(credits(), before + RULES.career.friend);
});

test('populated recovery preserves identity, relationships, balances and referral history across devices', async () => {
  const w = world();
  const owner = await w.user('owner');
  const member = await w.user('artist');
  const track = await w.track(member, 'Owned song');
  await w.mutual(owner, member);
  assert.equal((await w.post('/v1/messages/owner', member, { body: 'Existing message' })).status, 201);
  w.env.DB.db.prepare('UPDATE users SET credits = 431, crowns = 7, premium_until = ? WHERE id = ?')
    .run(w.now() + 86400000, member.id);
  const snapshot = () => ({
    account: w.sql(`SELECT id, handle, display_name, role, owner, invited_by, credits, crowns, premium_until,
      followers_n, following_n, age_band FROM users WHERE id = ?`, member.id),
    song: w.sql('SELECT user_id FROM tracks WHERE id = ?', track),
    message: w.sql('SELECT from_id, to_id FROM messages WHERE body = ?', 'Existing message'),
    referral: w.sql('SELECT * FROM career_claims WHERE user_id = ? AND step = ?', owner.id, 'friend:' + member.id),
    reward: w.sql("SELECT * FROM credit_ledger WHERE user_id = ? AND reason = 'friend'", owner.id),
  });
  const before = snapshot();
  assert.ok(before.referral && before.reward && before.message && before.song);
  const login = key => w.post('/v1/login', null, { handle: 'ARTIST', key });
  const other = await login(keyOf('test-pass-123'));
  assert.equal(other.status, 200);
  const key = keyOf('new local password');
  const reset = () => w.post('/v1/password/claim', null, { handle: 'artist', key, code: member.recovery });
  const results = await Promise.all([reset(), reset()]);
  assert.deepEqual(results.map(r => r.status).sort(), [200, 403]);
  const current = results.find(r => r.status === 200).body;
  assert.equal(current.user.id, member.id);
  for (const device of [member, other.body]) assert.equal((await w.get('/v1/me', device)).status, 401);
  assert.equal((await w.post('/v1/signout', current)).status, 200);
  assert.equal((await w.get('/v1/me', current)).status, 401);
  assert.equal((await login(key)).body.user.id, member.id);
  assert.deepEqual(snapshot(), before);
});
