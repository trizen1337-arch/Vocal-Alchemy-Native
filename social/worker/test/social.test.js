import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { jpeg } from './fakes.js';

const DAY = 24 * 3600_000;

test('messages from someone new wait as a request until answered', async () => {
  const w = world();
  const a = await w.user('aaa');
  const s = await w.user('stranger');
  assert.equal((await w.get('/v1/messages/aaa', s)).body.how, 'request');
  assert.equal((await w.post('/v1/messages/aaa', s, { body: 'got a beat for you' })).status, 201);
  assert.equal((await w.post('/v1/messages/aaa', s, { body: 'hello??' })).body.error, 'waiting');
  const main = (await w.get('/v1/chats', a)).body;
  assert.deepEqual([main.chats.filter((c) => c.type === 'dm').length, main.requests], [0, 1]);
  assert.equal((await w.get('/v1/chats?box=requests', a)).body.chats[0].dm.handle, 'stranger');
  assert.equal((await w.get('/v1/messages/stranger', a)).body.request, true);
  // An answer lets them in.
  await w.post('/v1/messages/stranger', a, { body: 'send it' });
  assert.equal((await w.post('/v1/messages/aaa', s, { body: 'here' })).status, 201);
  assert.equal((await w.get('/v1/chats', a)).body.requests, 0);
  // Turning one down says nothing and stays shut.
  const t = await w.user('pushy');
  await w.post('/v1/messages/aaa', t, { body: 'buy followers' });
  await w.post('/v1/messages/pushy/answer', a, { yes: false });
  assert.equal((await w.get('/v1/chats?box=requests', a)).body.chats.length, 0);
  assert.equal((await w.post('/v1/messages/aaa', t, { body: 'again' })).body.error, 'waiting');
  assert.equal((await w.get('/v1/pulse', a)).body.chats, 1); // only the one that was let in
});

test('a conversation: read marks, hearts, songs sent along, taking a line back, mute', async () => {
  const w = world();
  const a = await w.user('aaa');
  const b = await w.user('bbb');
  await w.mutual(a, b);
  const song = await w.track(a, 'Check this');
  await w.post('/v1/messages/bbb', a, { body: 'yo' });
  w.advance(1000);
  const sent = (await w.post('/v1/messages/bbb', a, { attach: `track:${song}` })).body.id;
  assert.equal((await w.post('/v1/messages/bbb', a, { attach: 'track:t_nope' })).body.error, 'no_attachment');
  assert.equal((await w.get('/v1/chats', b)).body.chats.find((c) => c.type === 'dm').dm.last.body, 'Sent a song');
  assert.equal((await w.get('/v1/pulse', b)).body.chats, 1);
  const first = (await w.get('/v1/messages/bbb', a)).body;
  assert.equal(first.messages[0].read, false);
  w.advance(5000);
  const got = (await w.get('/v1/messages/aaa', b)).body;
  assert.equal(got.messages[1].attach.title, 'Check this');
  assert.equal((await w.get('/v1/pulse', b)).body.chats, 0);
  w.advance(5000);
  await w.put(`/v1/dm/${sent}/like`, b);
  assert.equal((await w.put(`/v1/dm/${sent}/like`, a)).status, 404); // not on your own
  const fire = `/v1/dm/${sent}/reaction?emoji=🔥`;
  assert.equal((await w.put(fire, a)).status, 404);
  assert.equal((await w.put(fire, b)).status, 200);
  await w.put(fire, b);
  assert.equal((await w.put(fire.replace('🔥','abc'), b)).status, 400);
  const changed = (await w.get(`/v1/messages/bbb?since=${first.cursor}`, a)).body.messages;
  assert.deepEqual(changed[1].reactions, [{ emoji: '🔥', count: 1, mine: false }]);
  await w.del(fire, b);
  assert.deepEqual((await w.get('/v1/messages/aaa', b)).body.messages[1].reactions, []);
  assert.deepEqual(changed.map((m) => [m.read, m.liked]), [[true, false], [true, true]]);
  w.advance(5000);
  assert.equal((await w.del(`/v1/dm/${sent}`, b)).status, 404);
  await w.del(`/v1/dm/${sent}`, a);
  assert.deepEqual((await w.get(`/v1/messages/aaa?since=${w.now() - 1000}`, b)).body.messages, [{ id: sent, gone: true }]);
  await w.put('/v1/messages/aaa/mute', b);
  await w.post('/v1/messages/bbb', a, { body: 'still there?' });
  assert.equal((await w.get('/v1/pulse', b)).body.chats, 0);
});

test('rooms: hearts, replies, only what changed, mute, pictures, who is online', async () => {
  const w = world();
  const a = await w.user('aaa');
  const b = await w.user('bbb');
  const room = (await w.post('/v1/rooms', a, { kind: 'public', name: 'Beat makers', topic: 'Loops' })).body.room;
  await w.post(`/v1/rooms/${room.id}/join`, b);
  const say = async (u, body, more = {}) => { w.advance(5000); return (await w.post(`/v1/rooms/${room.id}/messages`, u, { body, ...more })).body.id; };
  const one = await say(a, 'who has drums @bbb');
  const look = (await w.get(`/v1/rooms/${room.id}/messages`, b)).body;
  const two = await say(b, 'me', { replyTo: one });
  await w.put(`/v1/rooms/${room.id}/messages/${one}/like`, b);
  await w.put(`/v1/rooms/${room.id}/messages/${one}/like`, b);
  const path = `/v1/rooms/${room.id}/messages/${one}/reaction?emoji=👏🏽`;
  const outsider = await w.user('outsider');
  assert.equal((await w.put(path, outsider)).status, 403);
  assert.equal((await w.put(path.replace('👏🏽', '🔥🔥'), a)).status, 400);
  assert.equal((await w.put(path.replace('👏🏽', '❤️'), a)).status, 400);
  await w.put(path, a);
  await w.put(path, b);
  await w.put(path, b);
  const news = (await w.get(`/v1/rooms/${room.id}/messages?since=${look.cursor}`, a)).body;
  assert.deepEqual(news.messages.map((m) => [m.id, m.likes]), [[one, 1], [two, 0]]);
  assert.deepEqual(news.messages[0].reactions, [{ emoji: '👏🏽', count: 2, mine: true }]);
  w.advance(5000);
  await w.del(path, b);
  const delta = (await w.get(`/v1/rooms/${room.id}/messages?since=${news.cursor}`, b)).body;
  assert.deepEqual(delta.messages[0].reactions, [{ emoji: '👏🏽', count: 1, mine: false }]);
  assert.equal(news.messages[1].replyTo.body, 'who has drums @bbb');
  assert.equal(news.messages[0].role, 'owner');
  assert.ok((await w.get('/v1/activity', b)).body.items.some((n) => n.kind === 'mention' && n.ref === room.id));
  w.advance(60_000);
  await w.del(`/v1/rooms/${room.id}/messages/${two}`, a); // the owner may
  assert.deepEqual((await w.get(`/v1/rooms/${room.id}/messages?since=${w.now() - 1}`, b)).body.messages, [{ id: two, gone: true }]);
  assert.equal((await w.get(`/v1/rooms/${room.id}`, b)).body.online, 2);
  assert.equal((await w.call('PUT', `/v1/rooms/${room.id}/picture`, { token: b.token, bytes: jpeg() })).body.error, 'not_manager');
  assert.match((await w.call('PUT', `/v1/rooms/${room.id}/picture`, { token: a.token, bytes: jpeg() })).body.room.picture, /^\/i\//);
  await say(a, 'anyone');
  assert.equal((await w.get('/v1/pulse', b)).body.chats, 1);
  await w.put(`/v1/rooms/${room.id}/mute`, b);
  assert.equal((await w.get('/v1/pulse', b)).body.chats, 0);
  const listed = (await w.get('/v1/rooms?q=LOOPS', b)).body.rooms;
  assert.deepEqual([listed.length, listed[0].members, listed[0].joined, listed[0].muted, listed[0].last.body], [1, 2, true, true, 'anyone']);
  // A quiet look costs a handful of trips, not a query per line.
  w.env.DB.trips = 0;
  await w.get(`/v1/rooms/${room.id}/messages?since=${w.now()}`, b);
  assert.ok(w.env.DB.trips <= 6, `${w.env.DB.trips} trips to look at a quiet room`);
  w.env.DB.trips = 0;
  await w.get('/v1/chats', b);
  assert.ok(w.env.DB.trips <= 5, `${w.env.DB.trips} trips for the list of chats`);
});

test('private rooms start with the people picked, and the team’s own rooms are there from the start', async () => {
  const w = world();
  const a = await w.user('aaa');
  const b = await w.user('bbb');
  await w.user('ccc');
  await w.mutual(a, b);
  assert.equal((await w.post('/v1/rooms', a, { kind: 'private', name: 'Us', people: ['bbb', 'ccc'] })).body.error, 'not_connected');
  const r = (await w.post('/v1/rooms', a, { kind: 'private', name: 'Us', people: ['bbb'] })).body.room;
  assert.equal(r.members, 2);
  assert.ok((await w.get('/v1/chats', b)).body.chats.some((c) => c.room?.id === r.id));
  assert.equal((await w.patch(`/v1/rooms/${r.id}`, b, { name: 'Mine' })).body.error, 'not_manager');
  assert.equal((await w.patch(`/v1/rooms/${r.id}`, a, { name: 'The lab' })).body.room.name, 'The lab');
});

test('crews: asking in, roles, name tags, handing over, closing', async () => {
  const w = world();
  const a = await w.user('owner');
  const m = await w.user('mod');
  const b = await w.user('bbb');
  const c = await w.user('ccc');
  await w.post('/v1/crews', a, { name: 'Grit', slug: 'grit', hiring: true, about: 'Lyrics first' });
  assert.deepEqual((await w.get('/v1/crew-list?hiring=1', b)).body.crews.map((x) => [x.slug, x.role]), [['grit', null]]);
  assert.equal((await w.post('/v1/crews/grit/request', m, { note: 'let me in' })).body.crew.youAsked, true);
  assert.deepEqual((await w.get('/v1/crews/grit/requests', a)).body.requests.map((r) => [r.who.handle, r.note]), [['mod', 'let me in']]);
  assert.equal((await w.get('/v1/crews/grit/requests', m)).body.error, 'not_manager');
  await w.get('/v1/crews/grit/room', a); // the room exists before the others come
  await w.post('/v1/crews/grit/requests/mod', a, { yes: true });
  assert.ok((await w.get('/v1/chats', m)).body.chats.some((x) => x.room?.kind === 'crew'));
  assert.ok((await w.get('/v1/activity', m)).body.items.some((n) => n.kind === 'crew_in' && n.ref === 'grit'));
  await w.post('/v1/crews/grit/request', b);
  assert.equal((await w.post('/v1/crews/grit/members/mod', m, { role: 'mod' })).body.error, 'owner_only');
  await w.post('/v1/crews/grit/members/mod', a, { role: 'mod', title: 'MR Horrific' });
  assert.equal((await w.post('/v1/crews/grit/requests/bbb', m, { yes: false })).status, 200);
  assert.equal((await w.get('/v1/crews/grit', b)).body.crew.youAsked, false);
  await w.patch('/v1/crews/grit', m, { joining: 'open', about: 'Bars only' });
  assert.equal((await w.post('/v1/crews/grit/request', b)).body.crew.youAreMember, true);
  await w.patch('/v1/crews/grit', a, { joining: 'code' });
  assert.equal((await w.post('/v1/crews/grit/request', c)).body.error, 'code_only');
  assert.equal((await w.del('/v1/crews/grit/members/owner', m)).status, 400);
  assert.equal((await w.post('/v1/crews/grit/leave', a)).body.error, 'owner_stays');
  assert.equal((await w.call('PUT', '/v1/crews/grit/picture', { token: b.token, bytes: jpeg() })).body.error, 'not_manager');
  await w.call('PUT', '/v1/crews/grit/picture', { token: m.token, bytes: jpeg() });
  const page = (await w.post('/v1/crews/grit/members/mod', a, { role: 'owner' })).body.crew;
  assert.deepEqual(page.members.map((x) => [x.handle, x.role, x.title]), [['mod', 'owner', 'MR Horrific'], ['owner', 'mod', ''], ['bbb', 'member', '']]);
  await w.del('/v1/crews/grit/members/bbb', m);
  assert.equal((await w.get('/v1/crews/grit', a)).body.crew.members.length, 2);
  assert.ok(!(await w.get('/v1/chats', b)).body.chats.some((x) => x.room?.kind === 'crew'));
  assert.equal((await w.del('/v1/crews/grit', a)).body.error, 'owner_only');
  assert.equal((await w.del('/v1/crews/grit', m)).status, 200);
  assert.equal((await w.get('/v1/crews/grit', a)).status, 404);
  assert.equal((await w.post('/v1/crews', b, { name: 'Grit', slug: 'grit' })).status, 201); // the link is free again
});

test('a full crew stays full even when two people are let in at once', async () => {
  const w = world();
  const a = await w.user('owner');
  await w.post('/v1/crews', a, { name: 'Grit', slug: 'grit', joining: 'open' });
  const id = w.sql(`SELECT id FROM crews`).id;
  const put = w.env.DB.db.prepare(`INSERT INTO crew_members (crew_id, user_id, role, joined_at) VALUES (?, ?, 'member', 1)`);
  for (let i = 0; i < 48; i++) put.run(id, `ghost${i}`);
  const two = [await w.user('bbb'), await w.user('ccc')];
  w.env.DB.far = true;
  const r = await Promise.all(two.map((u) => w.post('/v1/crews/grit/request', u)));
  assert.deepEqual(r.map((x) => x.status).sort(), [200, 409]);
  assert.equal(r.find((x) => x.status === 409).body.error, 'crew_full');
});

test('playlists: yours, open or not, in your order, and the team’s own', async () => {
  const w = world();
  const boss = await w.user('boss');
  const b = await w.user('bbb');
  const songs = [await w.track(boss, '1'), await w.track(boss, '2'), await w.track(b, '3')];
  const p = (await w.post('/v1/playlists', b, { title: 'Late night', trackId: songs[0], open: false, official: true })).body.playlist;
  assert.deepEqual([p.songs, p.official, p.open], [1, false, false]);
  await w.put(`/v1/playlists/${p.id}/tracks/${songs[1]}`, b);
  await w.put(`/v1/playlists/${p.id}/tracks/${songs[1]}`, b);
  await w.put(`/v1/playlists/${p.id}/tracks/${songs[2]}`, b);
  assert.equal((await w.put(`/v1/playlists/${p.id}/tracks/${songs[2]}`, boss)).body.error, 'not_yours');
  await w.post(`/v1/playlists/${p.id}/order`, b, { trackIds: [songs[2], songs[0], songs[1]] });
  assert.deepEqual((await w.get(`/v1/playlists/${p.id}`, b)).body.tracks.map((t) => t.title), ['3', '1', '2']);
  assert.equal((await w.get(`/v1/playlists/${p.id}`, boss)).status, 404);
  assert.equal((await w.get('/v1/users/bbb/playlists', boss)).body.playlists.length, 0);
  await w.patch(`/v1/playlists/${p.id}`, b, { open: true });
  assert.equal((await w.get('/v1/users/bbb/playlists', boss)).body.playlists[0].songs, 3);
  assert.deepEqual((await w.get(`/v1/me/playlists?track=${songs[0]}`, b)).body.playlists.map((x) => x.has), [true]);
  await w.del(`/v1/tracks/${songs[0]}`, boss);
  assert.deepEqual([(await w.get(`/v1/playlists/${p.id}`, boss)).body.playlist.songs, (await w.get(`/v1/playlists/${p.id}`, boss)).body.tracks.length], [2, 2]);
  await w.post('/v1/playlists', boss, { title: 'Fresh bars', trackId: songs[2], official: true });
  assert.deepEqual((await w.get('/v1/playlists?official=1', b)).body.playlists.map((x) => x.title), ['Fresh bars']);
  await w.del(`/v1/playlists/${p.id}`, b);
  assert.equal((await w.get(`/v1/playlists/${p.id}`, b)).status, 404);
});

test('Discover, search over everything, @handles, tags and news', async () => {
  const w = world();
  const boss = await w.user('boss');
  const b = await w.user('kaydence');
  const c = await w.user('kay_flow');
  const id = await w.track(b, 'Midnight Oil', 60_000, { description: '#lofi' });
  await w.post('/v1/crews', c, { name: 'Midnight Crew', slug: 'midnight' });
  await w.post('/v1/admin/feature', boss, { trackId: id });
  assert.equal((await w.post('/v1/admin/feature', b, { trackId: id })).body.error, 'team_only');
  await w.post('/v1/admin/verify', boss, { handle: 'kaydence' });
  await w.post('/v1/playlists', boss, { title: 'Midnight mix', trackId: id, official: true });
  const d = (await w.get('/v1/discover', c)).body;
  assert.deepEqual([d.featured[0].id, d.featured[0].featured, d.playlists[0].title, d.artists[0].handle, d.tags[0].tag, d.counts.online, d.beatDay], [id, true, 'Midnight mix', 'kaydence', 'lofi', 3, null]);
  assert.ok((await w.get('/v1/activity', b)).body.items.some((n) => n.kind === 'featured'));
  const s = (await w.get('/v1/search?q=midnight', boss)).body;
  assert.deepEqual([s.songs.length, s.crews.length, s.playlists.length, s.artists.length], [1, 1, 1, 0]);
  assert.deepEqual((await w.get('/v1/search?q=kay&in=artists', boss)).body.artists.map((u) => u.handle).sort(), ['kay_flow', 'kaydence']);
  assert.equal((await w.get('/v1/search?q=%23lofi&in=songs', boss)).body.songs.length, 1);
  assert.equal((await w.get(`/v1/search?q=${'long'.repeat(40)}`, boss)).status, 200); // D1 refuses LIKE patterns over 50 bytes
  assert.equal((await w.get(`/v1/users?q=${'long'.repeat(40)}`, boss)).status, 200);
  await w.put('/v1/users/kay_flow/follow', boss);
  assert.deepEqual((await w.get('/v1/suggest?q=KA', boss)).body.users.map((u) => u.handle), ['kay_flow', 'kaydence']);
  assert.deepEqual((await w.get('/v1/suggest?q=kayd', boss)).body.users.map((u) => u.handle), ['kaydence']);
  const n = await w.post('/v1/admin/news', boss, { title: 'Beat of the day is here', target: 'beatday', pinned: true });
  await w.post('/v1/admin/news', boss, { title: 'Second', target: 'javascript:x', pinned: true });
  const pinned = (await w.get('/v1/news?pinned=1', b)).body.news;
  assert.deepEqual(pinned.map((x) => [x.title, x.target]), [['Second', '']]);
  await w.del(`/v1/admin/news/${n.body.id}`, boss);
  assert.equal((await w.get('/v1/news', b)).body.news.length, 1);
  assert.equal((await w.post('/v1/admin/news', b, { title: 'spam' })).body.error, 'admins_only');
});

test('what is reported or taken down leaves every list and count', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  const fans = [await w.user('f1x'), await w.user('f2x'), await w.user('f3x')];
  const id = await w.track(a);
  const cid = (await w.post(`/v1/tracks/${id}/comments`, fans[0], { body: 'trash' })).body.id;
  for (const u of [a, fans[1], fans[2]]) await w.post('/v1/reports', u, { targetType: 'comment', targetId: cid, reason: 'harassment' });
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.comments, 0);
  await w.post('/v1/admin/actions', boss, { action: 'restore', targetType: 'comment', targetId: cid });
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.comments, 1);
  const pl = (await w.post('/v1/playlists', a, { title: 'mean words', trackId: id })).body.playlist.id;
  await w.post('/v1/reports', fans[0], { targetType: 'playlist', targetId: pl, reason: 'hate' });
  await w.post('/v1/admin/actions', boss, { action: 'remove', targetType: 'playlist', targetId: pl });
  assert.equal((await w.get(`/v1/playlists/${pl}`, fans[0])).status, 404);
  await w.get('/v1/feed/hot', fans[0]);
  await w.post('/v1/admin/actions', boss, { action: 'remove', targetType: 'track', targetId: id });
  assert.equal((await w.get('/v1/feed/hot', fans[0])).body.tracks.length, 0);
  const s = (await w.get('/v1/admin/stats', boss)).body;
  assert.deepEqual([s.users, s.songs, s.reports, s.signups, s.payments, s.ready.contact, s.ready.ownerTwoStep, s.ready.ready], [5, 0, 0, false, false, true, false, false]);
  assert.equal((await w.get('/v1/admin/stats', a)).body.error, 'team_only');
  assert.ok(DAY);
});
