import test from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';

test('public rules, explicit versioned acceptance, and settings without agreement', async () => {
  const w = world();
  await w.user('owner');
  const member = await w.user('member', { acceptedRules: false });
  const { version } = (await w.get('/v1/community-rules')).body;
  const rules = await w.get('/rules');
  assert.match(Buffer.from(rules.body).toString(), new RegExp('Version ' + version));
  assert.equal((await w.post('/v1/me/rules', null, { accepted: true, version })).status, 401);
  assert.equal((await w.post('/v1/me/rules', member, { version })).body.error, 'acceptance_required');
  assert.equal((await w.post('/v1/me/rules', member, { accepted: true, version: 'old' })).body.error, 'rules_changed');
  assert.equal((await w.get('/v1/me', member)).status, 200);
  assert.equal((await w.patch('/v1/me', member, { hideOnline: true })).status, 200);
  assert.equal((await w.patch('/v1/me', member, { bio: 'An artist' })).body.error, 'rules_required');
  assert.equal((await w.post('/v1/rooms/m_public/messages', member, { body: 'Hello' })).body.error, 'rules_required');

  const original = w.now();
  w.env.DB.db.prepare('INSERT INTO community_rules_acceptances VALUES (?, ?, ?)').run(member.id, 'old', original - 1000);
  assert.equal((await w.post('/v1/rooms/m_public/messages', member, { body: 'Hello' })).body.error, 'rules_required');

  const agree = () => w.post('/v1/me/rules', member, { version, accepted: true });
  const records = await Promise.all([agree(), agree()]);
  assert.deepEqual(records.map(r => r.body), [{ version, acceptedAt: original }, { version, acceptedAt: original }]);
  w.advance(10000);
  assert.equal((await agree()).body.acceptedAt, original);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM community_rules_acceptances WHERE user_id = ?', member.id).n, 2);
  assert.equal((await w.patch('/v1/me', member, { bio: 'An artist' })).status, 200);
  await w.post('/v1/rooms/m_public/join', member);
  assert.equal((await w.post('/v1/rooms/m_public/messages', member, { body: 'Hello' })).status, 201);
});

test('an agreement is asked for once, can be taken back, and nothing goes up until it is given again', async () => {
  const w = world();
  await w.user('owner');
  const member = await w.user('member'), other = await w.user('other');
  const agreed = async (u) => (await w.get('/v1/me', u)).body.user.rulesAccepted;
  const say = (body, u = member) => w.post('/v1/rooms/m_public/messages', u, { body });
  for (const u of [member, other]) await w.post('/v1/rooms/m_public/join', u);
  assert.equal(await agreed(member), true);
  assert.equal((await say('One')).status, 201);
  w.advance(30 * 86400000);
  assert.equal((await say('A month later, without being asked')).status, 201);

  assert.equal((await w.del('/v1/me/rules', null)).status, 401);
  assert.equal((await w.del('/v1/me/rules', member)).status, 200);
  assert.equal((await w.del('/v1/me/rules', member)).status, 200);
  assert.equal(await agreed(member), false);
  assert.equal((await say('Two')).body.error, 'rules_required');
  assert.equal((await w.patch('/v1/me', member, { bio: 'An artist' })).body.error, 'rules_required');
  assert.equal((await w.patch('/v1/me', member, { hideOnline: true })).status, 200);
  assert.equal(await agreed(other), true);
  assert.equal((await say('Still here', other)).status, 201);
  assert.equal((await w.get('/v1/users/member', other)).body.user?.rulesAccepted, undefined);

  const { version } = (await w.get('/v1/community-rules')).body;
  assert.equal((await w.post('/v1/me/rules', member, { version, accepted: true })).status, 200);
  assert.equal(await agreed(member), true);
  assert.equal((await say('Three')).status, 201);
});

test('UGC routes require rules before storage or publishing, including method override', async () => {
  const w = world();
  await w.user('owner');
  const member = await w.user('member', { acceptedRules: false });
  for (const [method, path] of [
    ['POST', '/v1/tracks'], ['PUT', '/v1/tracks/track/audio/piece'], ['POST', '/v1/tracks/track/publish'],
    ['POST', '/v1/tracks/track/comments'], ['PUT', '/v1/me/avatar'], ['PUT', '/v1/beats/beat/cover'],
    ['POST', '/v1/battles/battle/comments'], ['POST', '/v1/matches/match/verse'],
    ['POST', '/v1/messages/owner'], ['POST', '/v1/rooms/m_public/messages'],
    ['PUT', '/v1/cyphers/cypher/verse/piece'], ['PUT', '/v1/shared/project/files/vocals/piece'],
    ['POST', '/v1/shared/project/versions'], ['PUT', '/v1/collabs/project/files'],
  ]) {
    const response = await w.call(method, path, { token: member.token, json: {} });
    assert.equal(response.body.error, 'rules_required', path);
  }
  const override = await w.call('POST', '/v1/me', {
    token: member.token, headers: { 'x-http-method-override': 'PATCH' }, json: { bio: 'An artist' },
  });
  assert.equal(override.body.error, 'rules_required');
  assert.equal(await w.del('/v1/me', member).then(r => r.status), 200);
});

test('owner provisions and rotates an ordinary Play reviewer without invites or consent on their behalf', async () => {
  const w = world();
  const owner = await w.user('owner');
  const member = await w.user('member');
  const path = '/v1/admin/play-reviewer/play_review';
  const key = keyOf('a-test-password');
  assert.equal((await w.put(path, null, { key })).status, 401);
  assert.equal((await w.put(path, member, { key })).status, 403);
  assert.equal((await w.put('/v1/admin/play-reviewer/member', owner, { key })).status, 409);
  const invites = w.sql('SELECT COUNT(*) AS n FROM invites').n;
  const created = await w.put(path, owner, { key, role: 'admin', accepted: true });
  assert.equal(created.status, 201);
  assert.deepEqual(created.body, { handle: 'play_review', rotated: false });
  const login = key => w.post('/v1/login', null, { handle: 'play_review', key });
  const signedIn = await login(key);
  assert.equal(signedIn.status, 200);
  const reviewer = signedIn.body;
  assert.equal(reviewer.user.role, 'user');
  assert.equal(reviewer.user.owner, false);
  assert.equal((await w.post('/v1/admin/roles', owner, { handle: 'play_review', role: 'admin' })).status, 403);
  assert.equal((await w.post('/v1/admin/roles', reviewer, { handle: 'member', role: 'mod' })).status, 403);
  assert.equal((await w.post('/v1/rooms/m_public/messages', reviewer, { body: 'Hello' })).body.error, 'rules_required');
  assert.equal((await w.post('/v1/me/rules', reviewer, { version: '1', accepted: true })).status, 200);
  await w.post('/v1/rooms/m_public/join', reviewer);
  assert.equal((await w.post('/v1/rooms/m_public/messages', reviewer, { body: 'Hello' })).status, 201);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM invites').n, invites);

  const next = keyOf('new-test-password');
  w.advance(11 * 60_000);
  assert.equal((await w.put(path, owner, { key: next })).body.error, 'confirm_first');
  assert.equal((await w.post('/v1/me/confirm', owner, { key: keyOf('test-pass-123') })).status, 200);
  assert.equal((await w.put(path, owner, { key: next })).body.rotated, true);
  assert.equal((await w.get('/v1/me', reviewer)).status, 401);
  assert.equal((await login(key)).body.error, 'bad_login');
  const rotated = await login(next);
  assert.equal(rotated.body.user.id, reviewer.user.id);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM community_rules_acceptances WHERE user_id = ?', reviewer.user.id).n, 1);
  await w.env.DB.prepare('UPDATE users SET banned = 1 WHERE id = ?').bind(reviewer.user.id).run();
  assert.equal((await login(next)).body.error, 'banned');
  assert.equal((await w.put(path, owner, { key })).body.error, 'reviewer_unavailable');
});
