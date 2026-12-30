// A picture's address is no way around the team (ledger PR-002): what was hidden, taken down or belongs to a
// banned account is gone from it at once, and the team can take one picture off and leave the rest.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { oggOpus, jpeg } from './fakes.js';

const DAY = 24 * 3600_000;
const pic = async (w, u, path, size = 900) => { const r = await w.call('PUT', path, { token: u.token, bytes: jpeg(size) }); assert.equal(r.status, 200, `${path} ${JSON.stringify(r.body)}`); return r.body; };
const code = async (w, path, u) => (await w.get(path, u)).status;
const act = (w, u, action, targetType, targetId, more = {}) => w.post('/v1/admin/actions', u, { action, targetType, targetId, ...more });
const done = async (r) => { const x = await r; assert.equal(x.status, 200, JSON.stringify(x.body)); return x.body; };
const people = async (w, ...names) => { const out = []; for (const n of names) out.push(await w.user(n)); return out; };
/** Nothing in the bucket that the ledger doesn't know, and the other way round. */
const balanced = (w) => assert.equal(w.sql(`SELECT COALESCE(SUM(bytes), 0) b FROM files`).b, [...w.env.MEDIA.objects.values()].reduce((a, o) => a + o.bytes.length, 0));

test('the cover of a hidden or removed song is gone for everybody, and comes back with the song', async () => {
  const w = world();
  const [boss, u, fan] = await people(w, 'boss', 'poster', 'fan');
  const id = await w.track(u);
  const cover = (await pic(w, u, `/v1/tracks/${id}/cover`)).track.cover;
  const all = async () => [await code(w, cover), await code(w, cover, fan), await code(w, cover, u)];
  assert.deepEqual(await all(), [200, 200, 200]);
  for (const [action, want] of [['hide', 404], ['restore', 200], ['remove', 404], ['restore', 200]]) {
    await done(act(w, boss, action, 'track', id));
    assert.deepEqual(await all(), [want, want, want], action);
  }
  // Three people report it, and it hides by itself.
  const more = await people(w, 'one', 'two');
  for (const x of [fan, ...more]) await w.post('/v1/reports', x, { targetType: 'track', targetId: id, reason: 'spam' });
  assert.equal(await code(w, cover), 404);
});

test('a ban takes every picture of the account off, and lifting it brings them back', async () => {
  const w = world();
  const [boss, u] = await people(w, 'boss', 'poster');
  const id = await w.track(u);
  const beat = (await w.post('/v1/beats', u, { title: 'b', durationMs: 60_000, rightsOk: true })).body.id;
  await w.call('PUT', `/v1/beats/${beat}/audio`, { token: u.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } });
  await w.post(`/v1/beats/${beat}/publish`, u);
  const list = (await w.post('/v1/playlists', u, { title: 'Mine' })).body.playlist.id;
  await w.post('/v1/crews', u, { name: 'Crew', slug: 'crew' });
  const room = (await w.post('/v1/rooms', u, { kind: 'public', name: 'Room' })).body.room.id;
  for (const p of ['/v1/me/avatar', '/v1/me/banner', `/v1/tracks/${id}/cover`, `/v1/beats/${beat}/cover`, `/v1/playlists/${list}/cover`, '/v1/crews/crew/picture', '/v1/crews/crew/banner', `/v1/rooms/${room}/picture`]) await pic(w, u, p);
  const ids = w.env.DB.db.prepare(`SELECT id FROM images`).all().map((r) => `/i/${r.id}`);
  assert.equal(ids.length, 8);
  const all = async () => [...new Set(await Promise.all(ids.map((p) => code(w, p))))];
  assert.deepEqual(await all(), [200]);
  await done(act(w, boss, 'ban', 'user', u.id));
  assert.deepEqual(await all(), [404]);
  await done(act(w, boss, 'unban', 'user', u.id));
  assert.deepEqual(await all(), [200]);
});

test('what Deivox put up itself stays when whoever of the team did it is banned', async () => {
  const w = world();
  const [boss, helper] = await people(w, 'boss', 'helper');
  await done(w.post('/v1/admin/roles', boss, { handle: 'helper', role: 'admin' }));
  const news = (await w.post('/v1/admin/news', boss, { title: 'Hi', body: 'There' })).body;
  await w.call('PUT', `/v1/admin/news/${news.id ?? news.news.id}/picture`, { token: boss.token, bytes: jpeg(900) });
  // Simulate a legacy post and picture made when delegated admins could publish News.
  w.env.DB.db.prepare('UPDATE news SET user_id = ?').run(helper.id);
  w.env.DB.db.prepare('UPDATE images SET user_id = ?').run(helper.id);
  const at = `/i/${w.sql(`SELECT id FROM images`).id}`;
  await done(act(w, boss, 'ban', 'user', helper.id));
  assert.equal(await code(w, at), 200);
});

test('a phone asks again after an hour and is told whether the picture is still up', async () => {
  const w = world();
  const [boss, u] = await people(w, 'boss', 'poster');
  const at = (await pic(w, u, '/v1/me/avatar')).user.avatar;
  const first = await w.get(at);
  assert.equal(first.headers.get('cache-control'), 'private, max-age=3600');
  const again = () => w.call('GET', at, { headers: { 'if-none-match': first.headers.get('etag') } });
  const same = await again();
  assert.deepEqual([same.status, same.body.length], [304, 0]);
  await done(act(w, boss, 'picture_off', 'user', u.id, { which: 'avatar' }));
  assert.equal((await again()).status, 404);
});

test('a mod takes a profile picture off, sees it, and can put it back; the person hears why, never from whom', async () => {
  const w = world();
  const [boss, mod, u, fan] = await people(w, 'boss', 'mod', 'poster', 'fan');
  await done(w.post('/v1/admin/roles', boss, { handle: 'mod', role: 'mod' }));
  const at = (await pic(w, u, '/v1/me/avatar')).user.avatar;
  const banner = (await pic(w, u, '/v1/me/banner')).user.banner;
  let card = (await w.get(`/v1/team/user/${u.id}`, mod)).body;
  assert.deepEqual(card.pictures, ['avatar', 'banner'].map((which) => ({ which, path: `/v1/team/user/${u.id}/picture/${which}`, off: false })));
  assert.ok(card.can.includes('picture_off') && !card.can.includes('picture_on'));

  await done(act(w, mod, 'picture_off', 'user', u.id, { which: 'avatar', reason: 'sexual', note: 'Not here' }));
  assert.deepEqual([await code(w, at), await code(w, banner)], [404, 200]);
  assert.equal((await w.get('/v1/users/poster', fan)).body.user.avatar, null);
  const told = (await w.get('/v1/activity', u)).body.items.find((x) => x.kind === 'team');
  assert.equal(told.body, 'picture_off|user|sexual|avatar|poster|Not here');
  assert.ok(!JSON.stringify(told).includes('"mod"'));
  assert.equal(w.sql(`SELECT note FROM mod_actions WHERE action = 'picture_off'`).note, 'avatar: sexual: Not here');

  // The team still sees it, nobody else does.
  const kept = card.pictures[0].path;
  const seen = await w.get(kept, mod);
  assert.deepEqual([seen.status, seen.body.length, seen.headers.get('cache-control')], [200, 900, 'private, no-store']);
  assert.deepEqual([await code(w, kept, fan), await code(w, kept, u), await code(w, kept)], [403, 403, 401]);
  card = (await w.get(`/v1/team/user/${u.id}`, mod)).body;
  assert.equal(card.pictures[0].off, true);
  assert.ok(card.can.includes('picture_on'));

  await done(act(w, mod, 'picture_on', 'user', u.id, { which: 'avatar' }));
  assert.equal(await code(w, at), 200);
  assert.equal((await act(w, mod, 'picture_on', 'user', u.id, { which: 'avatar' })).status, 409);
  balanced(w);
});

test('who may, and what for', async () => {
  const w = world();
  const [boss, mod, admin, u] = await people(w, 'boss', 'mod', 'admin', 'poster');
  await done(w.post('/v1/admin/roles', boss, { handle: 'mod', role: 'mod' }));
  await done(w.post('/v1/admin/roles', boss, { handle: 'admin', role: 'admin' }));
  for (const x of [u, admin, mod, boss]) await pic(w, x, '/v1/me/avatar');
  const off = async (who, whose, more = { which: 'avatar' }) => (await act(w, who, 'picture_off', 'user', whose.id, more)).status;
  assert.equal(await off(u, mod), 403);
  assert.equal(await off(mod, admin), 403);
  assert.equal(await off(mod, mod), 403);
  assert.equal(await off(admin, boss), 403);
  assert.equal(await off(mod, u, { which: 'handle' }), 400);
  assert.equal(await off(mod, u, {}), 400);
  assert.equal(await off(mod, u, { which: 'banner' }), 409);
  assert.equal(await off(mod, u), 200);
  const photo = (await w.post('/v1/tracks', u, { kind: 'photo', description: 'x' })).body.id;
  await pic(w, u, `/v1/tracks/${photo}/cover`);
  await w.post(`/v1/tracks/${photo}/publish`, u);
  assert.equal((await act(w, mod, 'picture_off', 'track', photo, { which: 'cover' })).body.error, 'use_hide');
  // Muted, nobody puts a new one up.
  await done(act(w, mod, 'mute', 'user', u.id, { hours: 1 }));
  assert.equal((await w.call('PUT', '/v1/me/avatar', { token: u.token, bytes: jpeg(500) })).body.error, 'muted');
});

test('covers, playlists, crews and public rooms too; a private room only once somebody in it reported it', async () => {
  const w = world();
  const [boss, u, mate] = await people(w, 'boss', 'poster', 'mate');
  await w.mutual(u, mate);
  const id = await w.track(u);
  const list = (await w.post('/v1/playlists', u, { title: 'Mine' })).body.playlist.id;
  await w.post('/v1/crews', u, { name: 'Crew', slug: 'crew' });
  const crew = w.sql(`SELECT id FROM crews`).id;
  const open = (await w.post('/v1/rooms', u, { kind: 'public', name: 'Open' })).body.room.id;
  const shut = (await w.post('/v1/rooms', u, { kind: 'private', name: 'Shut', members: ['mate'] })).body.room.id;
  for (const [type, target, which, path] of [['track', id, 'cover', `/v1/tracks/${id}/cover`], ['playlist', list, 'cover', `/v1/playlists/${list}/cover`], ['crew', crew, 'banner', '/v1/crews/crew/banner'], ['room', open, 'picture', `/v1/rooms/${open}/picture`]]) {
    await pic(w, u, path);
    const at = `/i/${w.sql(`SELECT id FROM images ORDER BY rowid DESC LIMIT 1`).id}`;
    assert.equal(await code(w, at), 200, type);
    await done(act(w, boss, 'picture_off', type, target, { which }));
    assert.equal(await code(w, at), 404, type);
    await done(act(w, boss, 'picture_on', type, target, { which }));
    assert.equal(await code(w, at), 200, type);
  }
  await pic(w, u, `/v1/rooms/${shut}/picture`);
  assert.equal(await code(w, `/v1/team/room/${shut}/picture/picture`, boss), 404);
  assert.equal((await act(w, boss, 'picture_off', 'room', shut, { which: 'picture' })).status, 404);
});

test('what was taken off goes for good after 30 days, and with the account at once', async () => {
  const w = world();
  const [boss, u] = await people(w, 'boss', 'poster');
  await pic(w, u, '/v1/me/avatar', 700);
  await pic(w, u, '/v1/me/banner', 800);
  await done(act(w, boss, 'picture_off', 'user', u.id, { which: 'avatar' }));
  // A new one goes up in its place, and the old one can't push it out.
  const next = (await pic(w, u, '/v1/me/avatar', 500)).user.avatar;
  assert.equal((await act(w, boss, 'picture_on', 'user', u.id, { which: 'avatar' })).body.error, 'is_up');
  balanced(w);
  w.advance(31 * DAY);
  await w.get('/v1/pulse', u);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM images`).n, 2);
  assert.equal(await code(w, next), 200);
  balanced(w);
  await done(act(w, boss, 'picture_off', 'user', u.id, { which: 'banner' }));
  await done(w.post('/v1/me/confirm', u, { key: keyOf('test-pass-123') }));
  await done(w.del('/v1/me', u));
  assert.deepEqual([w.sql(`SELECT COUNT(*) n FROM images`).n, w.env.MEDIA.objects.size], [0, 0]);
});

test('each picture is found by its own index, however many there are', () => {
  const w = world();
  const sql = `SELECT 1 FROM tracks WHERE cover = ? AND status NOT IN ('hidden', 'removed')`;
  for (const [table, col] of [['users', 'avatar'], ['users', 'banner'], ['tracks', 'cover'], ['beats', 'cover'], ['playlists', 'cover'], ['crews', 'picture'], ['crews', 'banner'], ['rooms', 'picture']]) {
    const plan = w.env.DB.db.prepare(`EXPLAIN QUERY PLAN ${sql.replace('tracks', table).replace('cover', col).replace(table === 'users' ? / AND.*$/ : /$^/, '')}`).all('x').map((r) => r.detail).join();
    assert.match(plan, new RegExp(`SEARCH ${table} USING (COVERING )?INDEX ${table}_${col}`), `${table}.${col}: ${plan}`);
  }
});
