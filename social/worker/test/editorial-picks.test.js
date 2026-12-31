import assert from 'node:assert/strict';
import test from 'node:test';
import { world } from './harness.js';
import { DAY } from '../src/util.js';
import { scheduled } from '../src/index.js';
import { readdirSync, readFileSync } from 'node:fs';

const save = (w, actor, type, trackId, on = true, note = 'Listen to the final verse') =>
  w.post(`/v1/admin/${type}`, actor, { trackId, on, note });
const state = (w, actor, id) => w.get(`/v1/editorial/tracks/${id}`, actor);
const assignment = (w, owner, user, key = 'curator', enabled = true, kind = 'permission') =>
  w.put(`/v1/admin/editorial/${user.handle}`, owner, { kind, key, enabled });
const actions = (w, id) => w.env.DB.db.prepare('SELECT action, admin_id FROM mod_actions WHERE target_id = ? ORDER BY rowid')
  .all(id).map((row) => [row.action, row.admin_id]);

test('only eligible owners and curators can approve, and curators have no Team Tools or safety access', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist'), member = await w.user('helper');
  const id = await w.track(artist);
  assert.equal((await state(w, null, id)).status, 401);
  await w.post('/v1/admin/roles', owner, { handle: member.handle, role: 'mod' });
  for (const permission of ['judge', 'reviewer']) {
    assert.equal((await assignment(w, owner, member, permission)).status, 200);
  }
  assert.equal((await assignment(w, owner, member, 'founding_curator', true, 'title')).status, 200);
  for (const type of ['feature', 'spotlight']) assert.equal((await save(w, member, type, id)).status, 403);
  assert.ok(!(await w.get(`/v1/team/track/${id}`, member)).body.can.includes('feature'));
  await w.post('/v1/admin/roles', owner, { handle: member.handle, role: 'user' });
  assert.equal((await assignment(w, owner, member)).status, 200);
  assert.equal((await w.get('/v1/me', member)).body.user.canCurate, true);
  assert.equal((await w.get(`/v1/users/${member.handle}`, artist)).body.user.canCurate, undefined);
  assert.equal((await w.get(`/v1/team/track/${id}`, member)).status, 403);
  assert.equal((await w.get('/v1/admin/reports', member)).status, 403);
  const before = await state(w, member, id);
  assert.match(before.headers.get('cache-control'), /no-store/);
  assert.deepEqual(before.body, { canApprove: true, featuredAt: null, spotlight: null });
  assert.equal((await save(w, member, 'feature', id)).status, 200);
  assert.equal((await assignment(w, owner, member, 'curator', false)).status, 200);
  assert.equal((await state(w, member, id)).status, 403);
  assert.equal((await save(w, member, 'feature', id, false)).status, 403);
  assert.equal((await state(w, owner, id)).body.featuredAt, w.now());
  assert.deepEqual(actions(w, id), [['feature', member.id]]);
});

test('both selections reject own songs, current and former credits, and linked collaborators', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist'), curator = await w.user('curator');
  await assignment(w, owner, curator);
  const own = await w.track(owner), song = await w.track(artist);
  const rejects = async (actor, id) => {
    assert.equal((await state(w, actor, id)).body.canApprove, false);
    for (const type of ['feature', 'spotlight']) assert.equal((await save(w, actor, type, id)).body.error, 'own_work');
  };
  await rejects(owner, own);
  await w.patch(`/v1/tracks/${song}`, artist, { feats: [curator.handle] });
  await rejects(curator, song);
  assert.equal((await w.post(`/v1/tracks/${song}/feat`, curator)).status, 200);
  await rejects(curator, song);
  assert.equal((await w.del(`/v1/tracks/${song}/feat`, curator)).status, 200);
  await rejects(curator, song);
  const authored = await w.track(artist);
  w.env.DB.db.prepare('INSERT INTO track_feats VALUES (?, ?, ?)').run(authored, curator.id, w.now());
  assert.equal((await w.patch(`/v1/tracks/${authored}`, artist, { feats: [] })).status, 200);
  await rejects(curator, authored);
  const collab = await w.track(artist);
  w.env.DB.db.prepare("INSERT INTO collabs (id,title,owner_id,partner_id,turn_id,created_at,updated_at) VALUES ('c_test','Together',?,?,?,?,?)")
    .run(artist.id, curator.id, artist.id, w.now(), w.now());
  w.env.DB.db.prepare("UPDATE tracks SET collab_id = 'c_test' WHERE id = ?").run(collab);
  await rejects(curator, collab);
  assert.equal((await w.patch(`/v1/tracks/${collab}`, artist, { collabId: null })).status, 200);
  await rejects(curator, collab);
  const linked = await w.track(artist);
  w.env.DB.db.prepare("INSERT INTO shared_songs (id, host_id, title, status, created_at, updated_at) VALUES ('ss_test', ?, 'Shared', 'open', ?, ?)")
    .run(artist.id, w.now(), w.now());
  w.env.DB.db.prepare("INSERT INTO shared_people (song_id, user_id, state, did, created_at) VALUES ('ss_test', ?, 'left', 1, ?)")
    .run(curator.id, w.now());
  assert.equal((await w.patch(`/v1/tracks/${linked}`, artist, { collabId: 'ss_test' })).status, 200);
  await rejects(curator, linked);
  assert.equal((await w.patch(`/v1/tracks/${linked}`, artist, { collabId: null })).status, 200);
  await rejects(curator, linked);
  for (const id of [own, song, authored, collab, linked]) assert.deepEqual(actions(w, id), []);
  assert.equal((await w.del('/v1/me', curator)).status, 200);
  assert.equal(w.sql('SELECT COUNT(*) n FROM editorial_collaborators WHERE user_id = ?', curator.id).n, 0);
});

test('collaboration and curator revocation are checked again at the database write', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist'), curator = await w.user('curator');
  await assignment(w, owner, curator);
  const id = await w.track(artist);
  const batch = w.env.DB.batch.bind(w.env.DB);
  for (const [type, change, error] of [
    ['feature', () => w.env.DB.db.prepare('INSERT INTO track_feats VALUES (?, ?, ?)').run(id, curator.id, w.now()), 'own_work'],
    ['spotlight', () => w.env.DB.db.prepare("UPDATE editorial_assignments SET enabled = 0 WHERE user_id = ? AND key = 'curator'").run(curator.id), 'team_only'],
  ]) {
    w.env.DB.batch = (stmts) => {
      w.env.DB.batch = batch;
      change();
      return batch(stmts);
    };
    assert.equal((await save(w, curator, type, id)).body.error, error);
    w.env.DB.db.prepare('DELETE FROM track_feats WHERE track_id = ?').run(id);
    w.env.DB.db.prepare('DELETE FROM editorial_collaborators WHERE track_id = ?').run(id);
  }
  assert.deepEqual(actions(w, id), []);
  assert.deepEqual((await state(w, owner, id)).body, { canApprove: true, featuredAt: null, spotlight: null });
});

test('recognition and rotating exposure are independent, with no organic or paid engagement mutations', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist'), fan = await w.user('listener');
  const one = await w.track(artist, 'First');
  const two = await w.track(artist, 'Second');
  w.advance(21 * DAY);
  const discover = async () => (await w.get('/v1/discover', fan)).body;
  const recognitions = async () => (await w.get('/v1/feed/featured', fan)).body.tracks.map((t) => t.id);
  const organic = async () => (await w.get('/v1/feed/hot', fan)).body.tracks.map((t) => t.id);
  const metrics = () => [
    w.sql('SELECT likes_n, plays_n, judged_count, rate_w, boost_plays_n FROM tracks WHERE id = ?', one),
    ...['likes', 'plays', 'judgments', 'credit_ledger'].map((table) => w.sql(`SELECT COUNT(*) AS n FROM ${table}`).n),
    w.sql('SELECT credits FROM users WHERE id = ?', artist.id),
  ];
  const initialMetrics = metrics(), hot = await organic();
  assert.ok(!hot.includes(one));
  assert.equal((await save(w, owner, 'feature', one)).status, 200);
  const recognized = w.now();
  w.advance(1);
  assert.deepEqual(await recognitions(), [one]);
  assert.ok((await discover()).featured.some((t) => t.id === one));
  assert.deepEqual((await discover()).spotlights, []);
  assert.deepEqual(await organic(), hot);
  assert.equal((await save(w, owner, 'spotlight', one)).status, 200);
  const end = (await state(w, owner, one)).body.spotlight.endsAt;
  w.advance(DAY);
  assert.equal((await save(w, owner, 'spotlight', one)).status, 200);
  assert.equal((await state(w, owner, one)).body.spotlight.endsAt, end, 'a duplicate click cannot extend exposure');
  assert.equal((await save(w, owner, 'spotlight', two)).status, 200);
  const promoted = await discover();
  assert.deepEqual(promoted.spotlights.map((p) => [p.track.id, p.track.slot]), [[two, 'spotlight']]);
  assert.ok(promoted.firstListen.every((t) => t.slot !== 'spotlight'));
  assert.ok(promoted.firstListen.some((t) => t.artist.handle === artist.handle));
  assert.equal((await save(w, owner, 'spotlight', one, false)).status, 200);
  assert.deepEqual((await discover()).spotlights.map((p) => p.track.id), [two], 'a stale removal cannot end the replacement');
  w.advance(7 * DAY);
  await w.get('/v1/pulse', owner);
  assert.deepEqual((await discover()).spotlights, []);
  assert.deepEqual(await recognitions(), [one]);
  assert.equal((await state(w, owner, one)).body.featuredAt, recognized);
  assert.equal((await save(w, owner, 'spotlight', two)).status, 200);
  assert.equal((await save(w, owner, 'feature', one, false)).status, 200);
  assert.deepEqual((await discover()).spotlights.map((p) => p.track.id), [two]);
  assert.deepEqual(await recognitions(), []);
  assert.deepEqual(metrics(), initialMetrics);
  assert.deepEqual(actions(w, one), [['feature', owner.id], ['spotlight', owner.id], ['unfeature', owner.id]]);
});

test('concurrent duplicate recognition and revocation audit once, with no private or removed song approval', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist'), curator = await w.user('curator');
  await assignment(w, owner, curator);
  const id = await w.track(artist);
  await w.put(`/v1/users/${curator.handle}/block`, artist);
  assert.equal((await state(w, curator, id)).status, 404);
  assert.equal((await save(w, curator, 'feature', id)).status, 404);
  await w.del(`/v1/users/${curator.handle}/block`, artist);
  const repeat = async (on) => {
    w.env.DB.far = true;
    const results = await Promise.all(Array.from({ length: 4 }, () => save(w, owner, 'feature', id, on)));
    w.env.DB.far = false;
    assert.deepEqual(results.map((r) => r.status), [200, 200, 200, 200]);
  };
  await repeat(true);
  await repeat(false);
  assert.deepEqual(actions(w, id), [['feature', owner.id], ['unfeature', owner.id]]);
  assert.equal(w.sql("SELECT COUNT(*) n FROM notices WHERE kind = 'featured' AND track_id = ?", id).n, 1);
  assert.equal((await save(w, owner, 'feature', id)).status, 200);
  await w.post('/v1/admin/actions', owner, { action: 'hide', targetType: 'track', targetId: id });
  for (const type of ['feature', 'spotlight']) assert.equal((await save(w, curator, type, id)).status, 404);
  assert.equal(w.sql('SELECT featured_at FROM tracks WHERE id = ?', id).featured_at, w.now());
  assert.equal((await save(w, owner, 'feature', id, false)).status, 200);
  await w.del(`/v1/tracks/${id}`, artist);
  assert.equal((await state(w, curator, id)).status, 404);
  assert.equal((await save(w, owner, 'feature', id)).status, 404);
});

test('warm Beta 5 Hot and Radio caches cannot turn recognition into promotion after upgrade', async () => {
  const w = world(), owner = await w.user('owner'), artist = await w.user('artist'), fan = await w.user('listener');
  const song = await w.track(artist, 'Permanent recognition', 30_000);
  w.advance(21 * DAY);
  // Heard by enough people, so that it isn't on the radio as one that waits for its first listeners.
  w.env.DB.db.exec(`UPDATE tracks SET plays_n = 60 WHERE id = '${song}'`);
  assert.equal((await save(w, owner, 'feature', song)).status, 200);
  w.advance(1);
  const cache = w.env.DB.db.prepare('INSERT INTO cache (key, value, until) VALUES (?, ?, ?)');
  cache.run('hot', JSON.stringify({ organic: [], pushed: [[song, artist.id, 0, 1]], boosted: [] }), w.now() + 120_000);
  cache.run('radio', JSON.stringify([[song, artist.id, 30_000, 0]]), w.now() + 300_000);

  assert.deepEqual((await w.get('/v1/feed/hot', fan)).body.tracks, []);
  assert.deepEqual((await w.get('/v1/radio', fan)).body.line, []);
  assert.deepEqual((await w.get('/v1/feed/featured', fan)).body.tracks.map((t) => t.id), [song]);
  assert.equal((await w.put(`/v1/radio/${song}`, owner, { note: 'Programmed separately' })).status, 201);
  assert.deepEqual((await w.get('/v1/radio', fan)).body.line.map((t) => t.id), [song], 'Radio invalidation uses the current cache');
});

test('only a person’s approval writes recognition, and neither the clock nor a spotlight that ends takes it away', async () => {
  const src = new URL('../src/', import.meta.url);
  const writers = readdirSync(src, { recursive: true }).filter((f) => f.endsWith('.js') &&
    /SET[^`;]*\bfeatured_at\s*=|INSERT INTO tracks[^`;]*\bfeatured_at\b/.test(readFileSync(new URL(f, src), 'utf8')));
  assert.deepEqual(writers, ['editorialPicks.js']);

  const w = world(), owner = await w.user('owner'), artist = await w.user('artist');
  const id = await w.track(artist);
  for (const type of ['feature', 'spotlight']) assert.equal((await save(w, owner, type, id)).status, 200);
  const at = w.sql('SELECT featured_at FROM tracks WHERE id = ?', id).featured_at;
  assert.ok(at);
  for (let day = 0; day < 9; day++) {
    w.advance(DAY);
    await scheduled({ scheduledTime: w.now() }, w.env);
    await w.get('/v1/discover', artist);
  }
  assert.equal(w.sql('SELECT featured_at FROM tracks WHERE id = ?', id).featured_at, at);
  assert.equal(w.sql('SELECT COUNT(*) n FROM artist_spotlights WHERE ends_at > ?', w.now()).n, 0);
  assert.equal(w.sql("SELECT COUNT(*) n FROM mod_actions WHERE action = 'unfeature'").n, 0);
});
