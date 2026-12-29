import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

async function mutual(w, a, b) {
  await w.call('PUT', `/v1/users/${b.handle}/follow`, { token: a.token });
  await w.call('PUT', `/v1/users/${a.handle}/follow`, { token: b.token });
}

test('public rooms: create, find, join, talk, leave', async () => {
  const w = world();
  const host = await w.user('host');
  const guest = await w.user('guest');
  const c = await w.call('POST', '/v1/rooms', { token: host.token, json: { kind: 'public', name: 'Detroit cyphers', topic: 'Bars only' } });
  assert.equal(c.status, 201);
  const id = c.body.room.id;
  assert.equal((await w.call('POST', '/v1/rooms', { token: guest.token, json: { kind: 'public', name: 'detroit CYPHERS' } })).body.error, 'room_name_taken');

  const dir = await w.call('GET', '/v1/rooms?q=cypher', { token: guest.token });
  assert.equal(dir.body.rooms.length, 1);
  assert.equal(dir.body.rooms[0].joined, false);

  // Reading is open, posting needs a join.
  const peek = await w.call('GET', `/v1/rooms/${id}/messages`, { token: guest.token });
  assert.equal(peek.body.canPost, false);
  assert.equal((await w.call('POST', `/v1/rooms/${id}/messages`, { token: guest.token, json: { body: 'yo' } })).body.error, 'join_first');
  await w.call('POST', `/v1/rooms/${id}/join`, { token: guest.token });
  assert.equal((await w.call('POST', `/v1/rooms/${id}/messages`, { token: guest.token, json: { body: 'yo' } })).status, 201);
  w.advance(1000);
  await w.call('POST', `/v1/rooms/${id}/messages`, { token: host.token, json: { body: 'welcome' } });

  const chats = await w.call('GET', '/v1/chats', { token: guest.token });
  const row = chats.body.chats.find((x) => x.type === 'room');
  assert.equal(row.room.unread, 1);
  assert.equal(row.room.last.body, 'welcome');

  const since = (await w.call('GET', `/v1/rooms/${id}/messages`, { token: guest.token })).body.messages;
  assert.deepEqual(since.map((m) => m.body), ['yo', 'welcome']);
  const after = await w.call('GET', `/v1/rooms/${id}/messages?after=${since[0].at}`, { token: guest.token });
  assert.deepEqual(after.body.messages.map((m) => m.body), ['welcome']);
  assert.equal((await w.call('GET', '/v1/chats', { token: guest.token })).body.chats[0].room.unread, 0);

  // The owner leaving hands the room on instead of closing it.
  await w.call('POST', `/v1/rooms/${id}/leave`, { token: host.token });
  const info = await w.call('GET', `/v1/rooms/${id}`, { token: guest.token });
  assert.equal(info.body.room.role, 'owner');
});

test('private rooms: only invited people, only people you can reach', async () => {
  const w = world();
  const a = await w.user('aaa');
  const b = await w.user('bbb');
  const stranger = await w.user('ccc');
  const c = await w.call('POST', '/v1/rooms', { token: a.token, json: { kind: 'private', name: 'Album talk' } });
  const id = c.body.room.id;
  assert.equal((await w.call('GET', `/v1/rooms/${id}`, { token: b.token })).status, 404);
  assert.equal((await w.call('POST', `/v1/rooms/${id}/members`, { token: a.token, json: { handle: 'bbb' } })).body.error, 'not_connected');
  await mutual(w, a, b);
  assert.equal((await w.call('POST', `/v1/rooms/${id}/members`, { token: a.token, json: { handle: 'bbb' } })).status, 201);
  assert.equal((await w.call('POST', `/v1/rooms/${id}/messages`, { token: b.token, json: { body: 'in' } })).status, 201);
  assert.equal((await w.call('POST', `/v1/rooms/${id}/join`, { token: stranger.token })).status, 404);
  assert.equal((await w.call('GET', `/v1/rooms/${id}/messages`, { token: stranger.token })).status, 404);
  // Members can't add people; the owner can remove them.
  assert.equal((await w.call('POST', `/v1/rooms/${id}/members`, { token: b.token, json: { handle: 'ccc' } })).body.error, 'not_manager');
  await w.call('DELETE', `/v1/rooms/${id}/members/bbb`, { token: a.token });
  assert.equal((await w.call('GET', `/v1/rooms/${id}`, { token: b.token })).status, 404);
});

test('crew rooms, blocks, removals, reports and the slow-down', async () => {
  const w = world();
  await w.user('admin'); // first account is the admin; keep it out of the way
  const owner = await w.user('owner');
  const mate = await w.user('mate');
  const outsider = await w.user('outsider');
  const c = await w.call('POST', '/v1/crews', { token: owner.token, json: { name: 'Unity', slug: 'unity' } });
  await w.call('POST', '/v1/crews/join', { token: mate.token, json: { code: c.body.crew.inviteCode } });
  const [ownerInbox, mateInbox] = await Promise.all([owner, mate].map((user) =>
    w.call('GET', '/v1/chats', { token: user.token })));
  const listed = ownerInbox.body.chats.find(({ room }) => room?.kind === 'crew').room;
  assert.equal(mateInbox.body.chats.filter(({ room }) => room?.id === listed.id).length, 1);
  assert.equal((await w.call('GET', '/v1/chats', { token: outsider.token })).body.chats.length, 0);
  assert.equal((await w.call('GET', '/v1/rooms', { token: outsider.token })).body.rooms.some(({ id }) => id === listed.id), false);
  const r = await w.call('GET', '/v1/crews/unity/room', { token: mate.token });
  assert.equal(r.body.room.id, listed.id);
  assert.equal(r.body.room.kind, 'crew');
  assert.equal(r.body.room.members, 2);
  const id = r.body.room.id;
  assert.equal((await w.call('GET', '/v1/crews/unity/room', { token: outsider.token })).status, 404);
  const sent = await w.call('POST', `/v1/rooms/${id}/messages`, { token: mate.token, json: { body: 'first' } });
  assert.equal(sent.status, 201);
  assert.equal((await w.call('GET', '/v1/chats', { token: owner.token })).body.chats[0].room.unread, 1);

  // A block hides the other person's lines.
  await w.call('PUT', '/v1/users/mate/block', { token: owner.token });
  assert.equal((await w.call('GET', `/v1/rooms/${id}/messages`, { token: owner.token })).body.messages.length, 0);
  await w.call('DELETE', '/v1/users/mate/block', { token: owner.token });

  // Reports reach room messages too.
  const rep = await w.call('POST', '/v1/reports', { token: owner.token, json: { targetType: 'room_message', targetId: sent.body.id, reason: 'spam' } });
  assert.equal(rep.status, 201);

  // The owner removes a line; the writer can't remove the owner's.
  const o = await w.call('POST', `/v1/rooms/${id}/messages`, { token: owner.token, json: { body: 'mine' } });
  assert.equal((await w.call('DELETE', `/v1/rooms/${id}/messages/${o.body.id}`, { token: mate.token })).status, 403);
  assert.equal((await w.call('DELETE', `/v1/rooms/${id}/messages/${sent.body.id}`, { token: owner.token })).status, 200);
  assert.deepEqual((await w.call('GET', `/v1/rooms/${id}/messages`, { token: mate.token })).body.messages.map((m) => m.body), ['mine']);

  for (let i = 0; i < 19; i++) await w.call('POST', `/v1/rooms/${id}/messages`, { token: mate.token, json: { body: `m${i}` } });
  assert.equal((await w.call('POST', `/v1/rooms/${id}/messages`, { token: mate.token, json: { body: 'too fast' } })).body.error, 'slow_down');
  w.advance(61_000);
  assert.equal((await w.call('POST', `/v1/rooms/${id}/messages`, { token: mate.token, json: { body: 'ok now' } })).status, 201);
  await w.call('POST', '/v1/crews/unity/leave', { token: mate.token });
  assert.equal((await w.call('GET', `/v1/rooms/${id}/messages`, { token: mate.token })).status, 404);
  assert.equal((await w.call('GET', '/v1/chats', { token: mate.token })).body.chats.some(({ room }) => room?.id === id), false);
});

test('one chat list for rooms and direct messages', async () => {
  const w = world();
  const a = await w.user('aaa');
  const b = await w.user('bbb');
  await mutual(w, a, b);
  await w.call('POST', '/v1/messages/bbb', { token: a.token, json: { body: 'hey' } });
  w.advance(1000);
  await w.call('POST', '/v1/rooms', { token: b.token, json: { kind: 'public', name: 'Beats' } });
  const list = (await w.call('GET', '/v1/chats', { token: b.token })).body.chats;
  assert.deepEqual(list.map((x) => x.type), ['room', 'dm']);
  assert.equal(list[1].dm.handle, 'aaa');
  assert.equal(list[1].dm.unread, 1);
  assert.equal(list[1].dm.last.body, 'hey');
});
