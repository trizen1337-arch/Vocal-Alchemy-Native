import assert from 'node:assert/strict';
import test from 'node:test';
import { world, keyOf } from './harness.js';
import { FakeD1 } from './fakes.js';
import { requireEditorialPermission, requireReviewer } from '../src/editorial.js';

const route = (user) => `/v1/admin/editorial/${user.handle}`;
const permission = (w, actor, user, key, enabled = true) =>
  w.put(route(user), actor, { kind: 'permission', key, enabled });
const title = (w, actor, user, key, enabled = true) =>
  w.put(route(user), actor, { kind: 'title', key, enabled });
const own = async (w, user) => (await w.get('/v1/me/editorial', user)).body.editorial;

test('owner independently grants, stacks and revokes editorial permissions and honorary titles', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist');
  assert.deepEqual(await own(w, artist), { handle: 'artist', permissions: [], effective: [], titles: [] });
  assert.equal((await title(w, owner, artist, 'founding_curator')).status, 200);
  assert.equal((await title(w, owner, artist, 'founding_judge')).status, 200);
  assert.deepEqual((await own(w, artist)).effective, []);
  await assert.rejects(requireEditorialPermission(w.env, artist, 'curator'), { status: 403, code: 'editorial_permission_required' });
  await assert.rejects(requireEditorialPermission(w.env, artist, 'judge'), { status: 403, code: 'editorial_permission_required' });
  assert.equal((await w.get('/v1/team/reviews', artist)).status, 403);
  assert.equal((await permission(w, owner, artist, 'judge')).status, 200);
  await requireEditorialPermission(w.env, artist, 'judge');
  assert.equal((await w.get('/v1/team/reviews', artist)).status, 403);
  assert.equal((await permission(w, owner, artist, 'curator')).status, 200);
  await requireEditorialPermission(w.env, artist, 'curator');
  assert.equal((await w.get('/v1/team/reviews', artist)).status, 403);
  assert.equal((await permission(w, owner, artist, 'reviewer')).status, 200);
  assert.equal((await permission(w, owner, artist, 'reviewer')).status, 200);
  assert.deepEqual(await own(w, artist), {
    handle: 'artist', permissions: ['reviewer', 'judge', 'curator'], effective: ['reviewer', 'judge', 'curator'],
    titles: ['founding_judge', 'founding_curator'],
  });
  assert.equal((await w.get('/v1/team/reviews', artist)).status, 200);
  assert.equal((await permission(w, owner, artist, 'judge', false)).status, 200);
  await assert.rejects(requireEditorialPermission(w.env, artist, 'judge'), { status: 403, code: 'editorial_permission_required' });
  assert.equal((await title(w, owner, artist, 'founding_curator', false)).status, 200);
  assert.deepEqual((await w.get(route(artist), owner)).body.editorial, {
    handle: 'artist', permissions: ['reviewer', 'curator'], effective: ['reviewer', 'curator'], titles: ['founding_judge'],
  });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM mod_actions WHERE person_id = ? AND action = 'editorial_permission'
      AND note = 'reviewer granted'`, artist.id).n, 1);
  assert.deepEqual(w.sql('SELECT role, credits, judge_rank FROM users WHERE id = ?', artist.id),
    w.sql('SELECT role, credits, judge_rank FROM users WHERE id = ?', (await w.user('control')).id));
});

test('editorial assignments require fresh owner credentials and do not grant staff access or leak private data', async () => {
  const w = world(), owner = await w.user('owner'), admin = await w.user('admin'), artist = await w.user('artist');
  assert.equal((await w.post('/v1/admin/roles', owner, { handle: admin.handle, role: 'admin' })).status, 200);
  assert.equal((await permission(w, null, artist, 'curator')).status, 401);
  assert.equal((await permission(w, admin, artist, 'curator')).body.error, 'owner_only');
  assert.equal((await permission(w, artist, artist, 'reviewer')).body.error, 'owner_only');
  assert.equal((await w.get(route(artist), admin)).status, 403);
  assert.equal((await w.post('/v1/admin/roles', admin, { handle: artist.handle, role: 'reviewer' })).body.error, 'owner_only');
  for (const payload of [
    { kind: 'permission', key: 'founding_judge', enabled: true },
    { kind: 'title', key: 'reviewer', enabled: true },
    { kind: 'permission', key: 'mod', enabled: true },
    { kind: '__proto__', key: 'reviewer', enabled: true },
    { kind: 'permission', key: 'reviewer', enabled: 'true' },
  ]) assert.equal((await w.put(route(artist), owner, payload)).body.error, 'bad_editorial_assignment');
  w.advance(60 * 60 * 1000);
  assert.equal((await permission(w, owner, artist, 'curator')).body.error, 'confirm_first');
  assert.equal((await w.post('/v1/me/confirm', owner, { key: keyOf('test-pass-123') })).status, 200);
  for (const key of ['curator', 'judge', 'reviewer']) assert.equal((await permission(w, owner, artist, key)).status, 200);
  for (const path of ['/v1/admin/team', '/v1/admin/reports', `/v1/team/user/${admin.id}`]) {
    assert.equal((await w.get(path, artist)).status, 403);
  }
  assert.equal((await w.post('/v1/admin/feature', artist, { trackId: 'none' })).status, 404);
  assert.equal((await w.del('/v1/team/shortlist/none', artist)).status, 403);
  assert.equal((await w.get('/v1/me/editorial', artist)).headers.get('cache-control'), 'private, no-store');
  const publicProfile = (await w.get('/v1/users/artist', admin)).body.user;
  assert.ok(publicProfile);
  for (const key of ['editorial', 'permissions', 'effective', 'titles', 'verifiedEmail']) assert.equal(publicProfile[key], undefined);
});

test('review revocation removes queue access and releases paid work without changing the artist balance', async () => {
  const w = world(), owner = await w.user('owner'), reviewer = await w.user('reviewer'), artist = await w.user('artist');
  await permission(w, owner, reviewer, 'reviewer');
  await permission(w, owner, reviewer, 'judge');
  w.env.DB.db.prepare('UPDATE users SET credits = 1000 WHERE id = ?').run(artist.id);
  const song = await w.track(artist);
  const charge = await w.post(`/v1/tracks/${song}/review`, artist);
  assert.equal(charge.status, 201);
  const id = charge.body.running.id;
  const queue = '/v1/team/reviews';
  assert.equal((await w.get(queue, reviewer)).body.waiting[0].id, id);
  assert.equal((await w.post(`${queue}/${id}/take`, reviewer)).status, 200);
  assert.equal(w.sql('SELECT credits FROM users WHERE id = ?', artist.id).credits, charge.body.credits);
  assert.equal((await permission(w, owner, reviewer, 'reviewer', false)).status, 200);
  assert.equal((await w.get(queue, reviewer)).status, 403);
  assert.equal((await w.get(`${queue}/${id}`, reviewer)).status, 403);
  assert.equal((await w.post(`${queue}/${id}/ping`, reviewer, { positionMs: 100 })).status, 403);
  assert.equal((await w.post(`${queue}/${id}`, reviewer)).status, 403);
  assert.equal(w.sql('SELECT credits FROM users WHERE id = ?', artist.id).credits, charge.body.credits);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM credit_ledger WHERE user_id = ?', artist.id).n, 1);
  assert.equal((await w.get(queue, owner)).body.waiting[0].id, id);
  assert.deepEqual((await own(w, reviewer)).effective, ['judge']);
});

test('a moderator retains moderation when the owner revokes inherited review access', async () => {
  const w = world(), owner = await w.user('owner'), mod = await w.user('moderator');
  await w.post('/v1/admin/roles', owner, { handle: mod.handle, role: 'mod' });
  assert.equal((await w.get('/v1/team/reviews', mod)).status, 200);
  assert.equal((await w.get('/v1/admin/reports', mod)).status, 200);
  await permission(w, owner, mod, 'reviewer', false);
  assert.equal((await w.get('/v1/team/reviews', mod)).status, 403);
  assert.equal((await w.get('/v1/admin/reports', mod)).status, 200);
  assert.deepEqual((await own(w, mod)).effective, []);
  await permission(w, owner, mod, 'reviewer');
  assert.equal((await w.get('/v1/team/reviews', mod)).status, 200);
});

test('an age hold suppresses editorial permissions and deletion removes assignments', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist');
  await permission(w, owner, artist, 'reviewer');
  await title(w, owner, artist, 'founding_reviewer');
  assert.equal((await w.post('/v1/admin/age-review', owner, { handle: artist.handle, decision: 'hold' })).status, 200);
  assert.equal((await w.get('/v1/team/reviews', artist)).status, 403);
  assert.deepEqual((await own(w, artist)).effective, []);
  assert.equal((await w.del('/v1/me', artist)).status, 200);
  assert.equal(w.sql('SELECT COUNT(*) n FROM editorial_assignments WHERE user_id = ?', artist.id).n, 0);
  assert.equal((await w.get(route(artist), owner)).status, 404);
});

test('delegated moderation changes cannot create or revoke editorial review access', async () => {
  const w = world(), owner = await w.user('owner'), admin = await w.user('admin');
  const legacy = await w.user('legacy'), artist = await w.user('artist');
  const role = (actor, user, value) => w.post('/v1/admin/roles', actor, { handle: user.handle, role: value });
  assert.equal((await role(owner, admin, 'admin')).status, 200);
  assert.equal((await role(owner, legacy, 'mod')).status, 200);
  assert.equal((await role(admin, artist, 'mod')).status, 200);
  assert.equal((await w.get('/v1/admin/reports', artist)).status, 200);
  assert.equal((await w.get('/v1/team/reviews', artist)).status, 403);
  assert.equal((await role(admin, legacy, 'user')).status, 200);
  assert.equal((await w.get('/v1/admin/reports', legacy)).status, 403);
  assert.equal((await w.get('/v1/team/reviews', legacy)).status, 200);
  assert.equal((await permission(w, owner, legacy, 'reviewer', false)).status, 200);
  assert.equal((await w.get('/v1/team/reviews', legacy)).status, 403);
});

test('a review cannot be claimed when the owner revokes access during the request', async () => {
  const w = world(), owner = await w.user('owner'), reviewer = await w.user('reviewer'), artist = await w.user('artist');
  await permission(w, owner, reviewer, 'reviewer');
  w.env.DB.db.prepare('UPDATE users SET credits = 1000 WHERE id = ?').run(artist.id);
  const song = await w.track(artist);
  const review = (await w.post(`/v1/tracks/${song}/review`, artist)).body.running.id;

  const original = w.env.DB.prepare.bind(w.env.DB);
  let revoked = false;
  w.env.DB.prepare = (sql) => {
    const statement = original(sql);
    if (!sql.includes("UPDATE team_reviews AS r SET status = 'taken'")) return statement;
    const bind = statement.bind.bind(statement);
    statement.bind = (...args) => {
      const prepared = bind(...args);
      const run = prepared.run.bind(prepared);
      prepared.run = async () => {
        assert.equal((await permission(w, owner, reviewer, 'reviewer', false)).status, 200);
        revoked = true;
        return run();
      };
      return prepared;
    };
    return statement;
  };

  assert.equal((await w.post(`/v1/team/reviews/${review}/take`, reviewer)).status, 409);
  assert.equal(revoked, true);
  assert.deepEqual({ ...w.sql('SELECT status, by_id FROM team_reviews WHERE id = ?', review) }, { status: 'waiting', by_id: null });
});

test('migration preserves existing role, balance and reviewer eligibility', async () => {
  const DB = new FakeD1((file, db) => {
    if (!file.startsWith('0039_')) return;
    const row = db.prepare("INSERT INTO users (id, handle, role, credits, created_at, recovery_hash) VALUES (?, ?, ?, ?, ?, 'fixture')");
    row.run('u_legacy', 'legacy', 'reviewer', 321, 1);
    row.run('u_mod', 'moderator', 'mod', 123, 1);
  });
  const w = world({ DB });
  for (const [id, role, credits] of [['u_legacy', 'reviewer', 321], ['u_mod', 'mod', 123]]) {
    assert.deepEqual({ ...w.sql('SELECT role, credits FROM users WHERE id = ?', id) }, { role, credits });
    await requireReviewer(w.env, { id });
  }
  assert.equal(w.sql('SELECT COUNT(*) n FROM editorial_assignments').n, 0);
});

test('dedicated Play reviewer accounts cannot receive editorial grants', async () => {
  const w = world(), owner = await w.user('owner'), reviewer = await w.user('playtester');
  w.env.DB.db.prepare('UPDATE users SET play_reviewer = 1 WHERE id = ?').run(reviewer.id);
  assert.equal((await permission(w, owner, reviewer, 'reviewer')).body.error, 'play_reviewer_role');
  assert.equal((await permission(w, owner, reviewer, 'judge')).body.error, 'play_reviewer_role');
  assert.deepEqual((await own(w, reviewer)).effective, []);
});
