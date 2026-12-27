import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { wrongCounts } from './counts.js';

const HOUR = 3600_000;
const DAY = 24 * HOUR;
const fine = (w) => assert.deepEqual(wrongCounts(w.env.DB.db), []);

async function town() {
  const w = world();
  const boss = await w.user('boss');
  const [admin, mod, mod2, a, b] = [await w.user('admin'), await w.user('modone'), await w.user('modtwo'), await w.user('artist'), await w.user('fan')];
  await w.post('/v1/admin/roles', boss, { handle: 'admin', role: 'admin' });
  for (const h of ['modone', 'modtwo']) assert.equal((await w.post('/v1/admin/roles', boss, { handle: h, role: 'mod' })).status, 200);
  const act = (u, action, targetType, targetId, more = {}) => w.post('/v1/admin/actions', u, { action, targetType, targetId, ...more });
  const can = async (u, type, id) => (await w.get(`/v1/team/${type}/${id}`, u)).body.can;
  const news = async (u) => (await w.get('/v1/activity', u)).body.items;
  return { w, boss, admin, mod, mod2, a, b, act, can, news };
}

test('who can do what: mods undoable things, admins the rest, the owner money and admins', async () => {
  const { w, boss, admin, mod, a, b, act, can } = await town();
  const id = await w.track(a, 'Song');
  assert.equal((await w.get(`/v1/team/track/${id}`, b)).body.error, 'team_only');
  assert.deepEqual(await can(mod, 'track', id), ['radio', 'feature', 'shelf', 'hide', 'warn', 'mute']);
  assert.deepEqual(await can(admin, 'track', id), ['radio', 'feature', 'shelf', 'hide', 'remove', 'warn', 'mute', 'ban']);
  assert.deepEqual(await can(mod, 'user', a.id), ['warn', 'mute']);
  assert.deepEqual(await can(admin, 'user', a.id), ['warn', 'mute', 'ban', 'verify', 'member', 'reset', 'role']);
  assert.deepEqual(await can(boss, 'user', a.id), ['warn', 'mute', 'ban', 'verify', 'member', 'reset', 'role', 'credits']);
  for (const x of ['remove', 'ban', 'unban']) assert.equal((await act(mod, x, 'track', id)).body.error, 'ask_admin', x);
  for (const [path, body] of [['roles', { handle: 'fan', role: 'mod' }], ['membership', { handle: 'fan', days: 7 }], ['password-reset', { handle: 'fan' }], ['verify', { handle: 'fan' }], ['news', { title: 'hey' }], ['contests', { title: 'xxxx' }], ['credits', { handle: 'fan', credits: 5 }]]) {
    assert.equal((await w.post(`/v1/admin/${path}`, mod, body)).status, 403, path);
  }
  assert.equal((await w.get('/v1/admin/problems', mod)).status, 403);
  assert.equal((await w.get('/v1/admin/team', mod)).status, 403);
  assert.equal((await w.post('/v1/admin/credits', admin, { handle: 'fan', credits: 5 })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', admin, { handle: 'fan', role: 'admin' })).body.error, 'owner_only');
  assert.equal((await w.post('/v1/admin/roles', admin, { handle: 'fan', role: 'mod' })).status, 200);
  // Mods see what is theirs to do, and no more.
  assert.deepEqual(Object.keys((await w.get('/v1/admin/stats', mod)).body).sort(), ['picks', 'rank', 'reports', 'reviews', 'shelves', 'week']);
  assert.deepEqual((await w.get('/v1/admin/team', admin)).body.people.map((p) => [p.handle, p.role]).slice(0, 2), [['boss', 'owner'], ['admin', 'admin']]);
  assert.deepEqual([(await w.get('/v1/me', mod)).body.user.team, (await w.get('/v1/me', b)).body.user.team, (await w.get('/v1/me', a)).body.user.team], [1, 1, undefined]);
});

test('nobody decides about themselves, their equals or whoever is above them', async () => {
  const { w, boss, admin, mod, mod2, a, act, can } = await town();
  const mine = await w.track(mod, 'Mine');
  assert.deepEqual(await can(mod, 'track', mine), ['radio', 'feature', 'shelf']);
  assert.match((await w.get(`/v1/team/track/${mine}`, mod)).body.why, /yours/);
  assert.equal((await act(mod, 'hide', 'track', mine)).body.error, 'yours');
  await w.post('/v1/reports', a, { targetType: 'track', targetId: mine, reason: 'spam' });
  assert.equal((await act(mod, 'dismiss', 'track', mine)).body.error, 'yours');
  assert.equal((await act(mod2, 'dismiss', 'track', mine)).body.error, 'ask_admin');
  assert.equal((await act(mod2, 'mute', 'user', admin.id, { hours: 24 })).body.error, 'owner_only');
  assert.equal((await act(admin, 'warn', 'user', boss.id, { reason: 'spam' })).body.error, 'owner_only');
  assert.equal((await act(admin, 'dismiss', 'track', mine)).status, 200);
  assert.equal((await act(admin, 'mute', 'user', mod.id, { hours: 24 })).status, 200);
  assert.equal((await act(boss, 'warn', 'user', admin.id, { reason: 'other' })).status, 200);
  assert.equal((await act(boss, 'mute', 'user', boss.id, { hours: 1 })).body.error, 'self');
});

test('hiding: the artist hears why, the team can still hear it, and it comes back as it was', async () => {
  const { w, admin, mod, mod2, a, b, act, can, news } = await town();
  const id = await w.track(a, 'Pipe|dream');
  await w.post('/v1/reports', b, { targetType: 'track', targetId: id, reason: 'copyright', note: 'my beat' });
  assert.deepEqual((await news(mod)).map((n) => n.kind).slice(0, 1), ['reports']);
  assert.equal((await w.get('/v1/me', mod)).body.user.waiting, 1);
  const q = (await w.get('/v1/admin/reports', mod)).body;
  assert.deepEqual([q.rank, q.items.length, q.items[0].ownerHandle, q.items[0].why], [1, 1, 'artist', null]);
  assert.equal((await act(mod, 'hide', 'track', id, { reason: 'nonsense' })).body.error, 'bad_reason');
  assert.equal((await act(mod, 'hide', 'track', id, { reason: 'copyright', note: 'Whose beat|is it?' })).status, 200);
  assert.equal((await w.get('/v1/me', mod)).body.user.waiting, 0);
  assert.equal((await w.get(`/v1/tracks/${id}`, b)).status, 404);
  assert.equal((await w.get(`/v1/tracks/${id}`, mod2)).status, 200);
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.status, 'hidden');
  const n = (await news(a))[0];
  assert.deepEqual([n.kind, n.body, n.who], ['team', 'hide|track|copyright||Pipe/dream|Whose beat/is it?', null]);
  assert.deepEqual(await can(mod2, 'track', id), ['restore', 'warn', 'mute']);
  assert.equal((await act(mod2, 'restore', 'track', id)).status, 200);
  assert.equal((await w.get(`/v1/tracks/${id}`, b)).status, 200);
  assert.match((await news(a))[0].body, /^restore\|track/);
  assert.equal((await act(mod2, 'restore', 'track', id)).body.error, 'is_up');
  // An admin takes it down for good, which only an admin takes back.
  await act(admin, 'remove', 'track', id, { reason: 'copyright' });
  assert.deepEqual(await can(mod, 'track', id), ['warn', 'mute']);
  assert.equal((await act(mod, 'restore', 'track', id)).body.error, 'ask_admin');
  assert.equal((await act(admin, 'restore', 'track', id)).status, 200);
  // What someone deleted themselves stays deleted.
  const c = (await w.post(`/v1/tracks/${id}/comments`, b, { body: 'gone soon' })).body.id;
  await w.del(`/v1/comments/${c}`, b);
  assert.equal((await act(admin, 'restore', 'comment', c)).body.error, 'not_ours');
  // The record has it all, newest first.
  const log = (await w.get('/v1/admin/log', mod)).body.items;
  assert.deepEqual(log.filter((x) => x.type === 'track').map((x) => [x.by, x.action, x.name]), [
    ['admin', 'restore', 'Pipe|dream'], ['admin', 'remove', 'Pipe|dream'], ['modtwo', 'restore', 'Pipe|dream'], ['modone', 'hide', 'Pipe|dream']]);
  assert.ok(!log.some((x) => x.action === 'role'));
  assert.ok((await w.get('/v1/admin/log', admin)).body.items.some((x) => x.action === 'role'));
  assert.equal((await w.get('/v1/admin/log', b)).body.error, 'team_only');
  fine(w);
});

test('a hidden battle goes on where it was', async () => {
  const { w, mod, a, b, act } = await town();
  const [x, y] = [await w.track(a, 'one'), await w.track(b, 'two')];
  const id = (await w.post('/v1/battles', a, { trackId: x, to: 'fan', title: 'Go' })).body.battle.id;
  await w.post(`/v1/battles/${id}/answer`, b, { trackId: y });
  assert.equal((await act(mod, 'hide', 'battle', id, { reason: 'hate' })).status, 200);
  assert.equal((await w.get('/v1/battles?tab=voting', mod)).body.battles?.some((q) => q.id === id) ?? false, false);
  assert.equal((await act(mod, 'restore', 'battle', id)).status, 200);
  assert.equal(w.sql(`SELECT status s FROM battles WHERE id = ?`, id).s, 'voting');
});

test('muted: listening and liking go on, posting and writing wait, and it ends by itself', async () => {
  const { w, mod, a, b, act, news } = await town();
  const id = await w.track(b, 'Theirs');
  const own = await w.track(a, 'Own');
  assert.equal((await act(mod, 'mute', 'user', a.id, { hours: 0 })).status, 400);
  assert.equal((await act(mod, 'mute', 'user', a.id, { hours: 24, reason: 'harassment' })).status, 200);
  assert.equal((await news(a))[0].body, 'mute|user|harassment|24|artist|');
  assert.equal((await w.get('/v1/me', a)).body.user.mutedUntil, w.now() + DAY);
  const no = async (method, path, json) => {
    const r = await w.call(method, path, { token: a.token, json });
    assert.equal(r.body.error, 'muted', `${method} ${path}`);
    assert.match(r.body.message, /another 24 hours/);
  };
  await no('POST', `/v1/tracks/${id}/comments`, { body: 'x' });
  await no('POST', '/v1/tracks', { title: 'New', durationMs: 60_000 });
  await no('POST', '/v1/messages/fan', { body: 'x' });
  await no('POST', '/v1/rooms/m_public/messages', { body: 'x' });
  await no('POST', '/v1/rooms', { kind: 'public', name: 'x' });
  await no('POST', '/v1/battles', { trackId: own });
  await no('POST', '/v1/playlists', { title: 'x' });
  await no('PATCH', '/v1/me', { bio: 'x' });
  await no('PUT', '/v1/me/avatar');
  const shout = await w.call('POST', '/v1/me', { token: a.token, json: { bio: 'x' }, headers: { 'x-http-method-override': 'PATCH' } });
  assert.equal(shout.body.error, 'muted', 'however it is said');
  for (const [m, p, j] of [['GET', '/v1/feed/new'], ['PUT', `/v1/tracks/${id}/like`], ['POST', `/v1/tracks/${id}/play`, {}], ['PUT', '/v1/users/fan/follow'], ['POST', '/v1/reports', { targetType: 'track', targetId: id, reason: 'spam' }],
    ['POST', '/v1/judge/next', {}], ['POST', '/v1/activity/seen', {}], ['POST', '/v1/me/confirm', { key: 'x' }]]) assert.notEqual((await w.call(m, p, { token: a.token, json: j })).body.error, 'muted', p);
  assert.equal((await w.del(`/v1/tracks/${own}`, a)).status, 200);
  // Judging without words is fine.
  const r = (await w.get('/v1/me', a)).status;
  assert.equal(r, 200);
  const next = (await w.post('/v1/judge/next', a)).body.assignment;
  w.advance(next.needMs + 1000);
  await w.post(`/v1/judge/${next.id}/ping`, a, { positionMs: next.needMs + 500 });
  assert.equal((await w.post(`/v1/judge/${next.id}/rate`, a, { score: 3, comment: 'bad' })).body.error, 'muted');
  assert.equal((await w.post(`/v1/judge/${next.id}/rate`, a, { score: 3 })).status, 200);
  w.advance(DAY);
  assert.equal((await w.post(`/v1/tracks/${id}/comments`, a, { body: 'sorry' })).status, 201);
  await act(mod, 'mute', 'user', a.id, { hours: 720 });
  assert.equal((await act(mod, 'unmute', 'user', a.id)).status, 200);
  assert.equal((await w.post(`/v1/tracks/${id}/comments`, a, { body: 'back' })).status, 201);
  fine(w);
});

test('private words are for the team only when someone reported them, and a judge stays a judge', async () => {
  const { w, admin, mod, a, b, act } = await town();
  await w.mutual(a, b);
  const m = (await w.post('/v1/messages/fan', a, { body: 'between us' })).body.id;
  assert.equal((await w.get(`/v1/team/message/${m}`, admin)).status, 404);
  assert.equal((await act(admin, 'remove', 'message', m)).status, 404);
  await w.post('/v1/reports', b, { targetType: 'message', targetId: m, reason: 'harassment' });
  assert.equal((await w.get(`/v1/team/message/${m}`, mod)).body.item.text, 'between us');
  const room = (await w.post('/v1/rooms', a, { kind: 'private', name: 'ours', people: ['fan'] })).body.room.id;
  const rm = (await w.post(`/v1/rooms/${room}/messages`, a, { body: 'in here' })).body.id;
  assert.equal((await w.get(`/v1/team/room_message/${rm}`, admin)).status, 404);
  assert.equal((await w.get(`/v1/team/room/${room}`, admin)).status, 404);

  const id = await w.track(a, 'Judged');
  const done = await w.judgeOnce(b, 3, 'weak bars');
  const c = w.sql(`SELECT id FROM comments WHERE anonymous = 1`).id;
  assert.equal(done.result.status, 200);
  await w.post('/v1/reports', a, { targetType: 'comment', targetId: c, reason: 'harassment' });
  const card = (await w.get(`/v1/team/comment/${c}`, mod)).body;
  assert.deepEqual([card.person.name, card.person.handle, card.person.id, card.item.text], ['A judge', null, null, 'weak bars']);
  assert.ok(!JSON.stringify(card).includes('fan'));
  const q = (await w.get('/v1/admin/reports', mod)).body.items.find((x) => x.targetId === c);
  assert.deepEqual([q.ownerHandle, q.ownerId, q.judge], [null, null, true]);
  // Words taken away cost the judge some weight, once, and it comes back with them.
  const weight = () => w.sql(`SELECT penalty p FROM users WHERE handle = 'fan'`).p;
  await act(mod, 'hide', 'comment', c, { reason: 'harassment' });
  await act(admin, 'remove', 'comment', c);
  assert.equal(weight(), 0.8);
  await act(admin, 'restore', 'comment', c);
  assert.equal(weight(), 1);
  // A mod whose own song it was about doesn't get to answer that way.
  const theirs = await w.track(mod, 'Of a mod');
  w.advance(HOUR);
  let j; do { j = await w.judgeOnce(b, 2, 'nah'); } while (j && j.result.body.revealed?.trackId !== theirs);
  const c2 = w.sql(`SELECT id FROM comments WHERE track_id = ? AND anonymous = 1`, theirs).id;
  assert.equal((await act(mod, 'mute', 'comment', c2, { hours: 24 })).body.error, 'yours');
  assert.ok(id);
  fine(w);
});

test('playlists of ours: any of the team fills them, the artist hears of it, and only an admin deletes', async () => {
  const { w, admin, mod, mod2, a, b, news } = await town();
  const id = await w.track(a, 'Pick me');
  assert.equal((await w.post('/v1/playlists', a, { title: 'Fake', official: true })).body.playlist.official, false);
  const p = (await w.post('/v1/playlists', mod, { title: 'Fresh this week', official: true })).body.playlist;
  assert.equal(p.official, true);
  assert.deepEqual((await w.get(`/v1/me/playlists?track=${id}`, mod2)).body.official.map((x) => [x.title, x.has]), [['Fresh this week', false]]);
  assert.equal((await w.get(`/v1/me/playlists?track=${id}`, a)).body.official, undefined);
  assert.equal((await w.put(`/v1/playlists/${p.id}/tracks/${id}`, mod2)).status, 200);
  await w.put(`/v1/playlists/${p.id}/tracks/${id}`, mod2);
  assert.equal((await w.get(`/v1/me/playlists?track=${id}`, mod2)).body.official[0].has, true);
  assert.deepEqual((await news(a)).map((n) => [n.kind, n.body, n.ref]), [['shelf', 'Fresh this week', p.id]]);
  assert.deepEqual((await w.get(`/v1/team/track/${id}`, mod)).body.item.shelves, ['Fresh this week']);
  assert.equal((await w.put(`/v1/playlists/${p.id}/tracks/${id}`, b)).status, 403);
  assert.equal((await w.del(`/v1/playlists/${p.id}`, mod2)).status, 403);
  // Whoever made it can go; it stays Deivox's.
  await w.put(`/v1/radio/${id}`, mod, { note: 'words of a mod' });
  const boss = w._admin;
  assert.equal((await w.del('/v1/me', mod)).status, 200);
  assert.deepEqual((({ user_id, status, title }) => [user_id, status, title])(w.sql(`SELECT * FROM playlists WHERE id = ?`, p.id)), [boss.id, 'live', 'Fresh this week']);
  assert.equal(w.sql(`SELECT note n FROM radio`).n, '');
  assert.equal((await w.del(`/v1/playlists/${p.id}`, admin)).status, 200);
  assert.deepEqual((await w.get('/v1/admin/log', mod2)).body.items.map((x) => x.action), ['remove', 'radio', 'shelf', 'official']);
});

test('mods keep the open rooms clean, and leave private ones alone', async () => {
  const { w, mod, a, b } = await town();
  const say = async (room, u, body) => (await w.post(`/v1/rooms/${room}/messages`, u, { body })).body.id;
  await w.post('/v1/rooms/m_public/join', a);
  const x = await say('m_public', a, 'spam');
  assert.equal((await w.get('/v1/rooms/m_public', mod)).body.room.canManage, true);
  assert.equal((await w.get('/v1/rooms/m_public', b)).body.room.canManage, false);
  assert.equal((await w.del(`/v1/rooms/m_public/messages/${x}`, mod)).status, 200);
  assert.deepEqual((await w.get('/v1/admin/log', mod)).body.items.map((q) => [q.action, q.type]), [['remove', 'room_message']]);
  const y = await say('m_public', a, 'spam again');
  assert.equal((await w.post('/v1/admin/actions', mod, { action: 'hide', targetType: 'room_message', targetId: y, reason: 'spam' })).status, 200);
});

test('credits from the owner, and roles tell whoever gets one', async () => {
  const { w, boss, a, news } = await town();
  assert.equal((await w.post('/v1/admin/credits', boss, { handle: 'artist', credits: 0 })).status, 400);
  assert.equal((await w.post('/v1/admin/credits', boss, { handle: 'artist', credits: 9999 })).status, 400);
  assert.equal((await w.post('/v1/admin/credits', boss, { handle: 'artist', credits: 50, note: 'For the bug you found' })).status, 200);
  assert.equal((await w.get('/v1/me', a)).body.user.credits, 50);
  await w.post('/v1/admin/roles', boss, { handle: 'artist', role: 'mod' });
  assert.deepEqual((await news(a)).map((n) => [n.kind, n.body]).sort(), [['gift', '50|For the bug you found'], ['role', 'mod']]);
  w.advance(HOUR);
  assert.equal((await w.post('/v1/admin/credits', boss, { handle: 'artist', credits: 50 })).body.error, 'confirm_first');
  fine(w);
});
