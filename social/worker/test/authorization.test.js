import assert from 'node:assert/strict';
import test from 'node:test';
import { world } from './harness.js';
import { jpeg, oggOpus } from './fakes.js';

const status = async (promise, expected) => {
  const response = await promise;
  assert.equal(response.status, expected);
  return response;
};
const upload = (w, path, user, bytes, type) =>
  w.call('PUT', path, { token: user.token, bytes, headers: { 'content-type': type } });
const audio = (w, path, user) => upload(w, path, user, oggOpus(3000), 'audio/ogg');
const picture = (w, path, user) => upload(w, path, user, jpeg(900), 'image/jpeg');
const moderate = (w, owner, action, user, more = {}) => w.post('/v1/admin/actions', owner, {
  action, targetType: 'user', targetId: user.id, ...more,
});
const range = (w, path, user) => w.call('GET', path, { token: user?.token, headers: { range: 'bytes=0-3' } });
async function people(...names) {
  const w = world(), users = [];
  for (const name of names) users.push(await w.user(name));
  return [w, ...users];
}

test('banned artists disappear from signed-in audio and detail routes, with deliberate staff access', async () => {
  const [w, owner, artist, listener] = await people('owner', 'artist', 'listener');
  const track = await w.track(artist);
  const { body: { id: beat } } = await status(w.post('/v1/beats', artist, { title: 'Beat', durationMs: 60_000, rightsOk: true }), 201);
  await status(audio(w, `/v1/beats/${beat}/audio`, artist), 200);
  await status(w.post(`/v1/beats/${beat}/publish`, artist), 200);
  const media = [`/v1/media/${track}/audio`, `/v1/beats/${beat}/audio`];
  const detail = [`/v1/tracks/${track}`, `/v1/beats/${beat}`];
  for (const path of media) await status(range(w, path, listener), 206);
  await status(moderate(w, owner, 'ban', artist), 200);
  for (const path of detail) await status(w.get(path, listener), 404);
  for (const path of media) {
    await status(range(w, path, listener), 404);
    await status(range(w, path, owner), 206);
    await status(range(w, path, artist), 401);
  }
  await status(moderate(w, owner, 'unban', artist), 200);
  for (const path of media) await status(range(w, path, listener), 206);
});

test('restricted audio is not retained by HTTP caches, and signed-out, blocked and deleted access is denied', async () => {
  const [w, owner, artist, listener] = await people('owner', 'artist', 'listener');
  const track = await w.track(artist);
  const path = `/v1/media/${track}/audio`;
  const first = await status(range(w, path, listener), 206);
  assert.match(first.headers.get('cache-control'), /no-store/);
  await status(range(w, path), 401);
  await status(w.put('/v1/users/listener/block', artist), 200);
  await status(range(w, path, listener), 404);
  await status(w.del('/v1/users/listener/block', artist), 200);
  await status(w.del(`/v1/tracks/${track}`, artist), 200);
  await status(range(w, path, listener), 404);
});

test('a private room picture requires current membership and cannot be replayed from the generic image route', async () => {
  const [w, owner, host, guest, stranger] = await people('owner', 'host', 'guest', 'stranger');
  await w.mutual(host, guest);
  const { body: { room } } = await status(w.post('/v1/rooms', host, { name: 'Private room', kind: 'private', people: [guest.handle] }), 201);
  const path = `/v1/rooms/${room.id}/picture`;
  const first = (await status(picture(w, path, host), 200)).body.room.picture;
  const raw = () => '/i/' + w.sql('SELECT picture FROM rooms WHERE id = ?', room.id).picture;
  await status(w.get(raw()), 404);
  await status(w.get(first, stranger), 404);
  const allowed = await status(w.get(first, guest), 200);
  assert.match(allowed.headers.get('cache-control'), /no-store/);
  const next = (await status(picture(w, path, host), 200)).body.room.picture;
  assert.notEqual(first, next);
  await status(w.get(first, guest), 404);
  await status(w.get(next, guest), 200);
  await status(w.del(`/v1/rooms/${room.id}/members/${guest.handle}`, host), 200);
  await status(w.get(next, guest), 404);
  await status(w.get(next, host), 200);
});

test('private playlist covers and draft pictures require their owner, while publishing restores the normal image URL', async () => {
  const [w, owner, artist, listener] = await people('owner', 'artist', 'listener');
  const { body: { playlist } } = await status(w.post('/v1/playlists', artist, { title: 'Private', open: false }), 201);
  const p = (await status(picture(w, `/v1/playlists/${playlist.id}/cover`, artist), 200)).body.playlist.cover;
  await status(w.get('/i/' + w.sql('SELECT cover FROM playlists WHERE id = ?', playlist.id).cover), 404);
  await status(w.get(p, artist), 200);
  await status(w.get(p, listener), 404);
  const { body: { id } } = await status(w.post('/v1/tracks', artist, { title: 'Draft', durationMs: 60_000 }), 201);
  const draft = (await status(picture(w, `/v1/tracks/${id}/cover`, artist), 200)).body.track.cover;
  await status(w.get('/i/' + w.sql('SELECT cover FROM tracks WHERE id = ?', id).cover), 404);
  await status(w.get(draft, artist), 200);
  await status(w.get(draft, listener), 404);
  await status(audio(w, `/v1/tracks/${id}/audio`, artist), 200);
  await status(w.post(`/v1/tracks/${id}/publish`, artist), 200);
  const { body: { track } } = await status(w.get(`/v1/tracks/${id}`, listener), 200);
  await status(w.get(track.cover), 200);
});

test('block prevents bilateral DM reads, sends and legacy likes while allowing the sender to delete their own message', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  await w.mutual(a, b);
  const dm = (await status(w.post('/v1/messages/bravo', a, { body: 'Private' }), 201)).body.id;
  await status(w.put(`/v1/dm/${dm}/like`, b), 200);
  await status(w.put('/v1/users/alice/block', b), 200);
  for (const [from, to] of [[a, b], [b, a]]) {
    await status(w.get(`/v1/messages/${to.handle}`, from), 404);
    await status(w.post(`/v1/messages/${to.handle}`, from, { body: 'Blocked' }), 403);
  }
  await status(w.put(`/v1/dm/${dm}/like`, b), 404);
  await status(w.del(`/v1/dm/${dm}/like`, b), 404);
  await status(w.del(`/v1/dm/${dm}`, a), 200);
});

test('a blocked room author’s content is absent from quoted replies and cannot be reacted to', async () => {
  const [w, owner, a, b, c] = await people('owner', 'alice', 'bravo', 'charlie');
  const id = (await status(w.post('/v1/rooms', a, { kind: 'public', name: 'Test room' }), 201)).body.room.id;
  const path = `/v1/rooms/${id}`;
  for (const user of [b, c]) await status(w.post(path + '/join', user), 200);
  const original = (await status(w.post(path + '/messages', a, { body: 'Original' }), 201)).body.id;
  w.advance(1000);
  const reply = (await status(w.post(path + '/messages', c, { body: 'Reply', replyTo: original }), 201)).body.id;
  assert.equal((await w.get(path + '/messages', b)).body.messages.find((m) => m.id === reply).replyTo.body, 'Original');
  await status(w.put('/v1/users/alice/block', b), 200);
  const messages = (await w.get(path + '/messages', b)).body.messages;
  assert.deepEqual(messages.map((m) => m.id), [reply]);
  assert.equal(messages[0].replyTo, null);
  await status(w.put(`${path}/messages/${original}/like`, b), 404);
  await status(w.put(`${path}/messages/${reply}/like`, b), 200);
});

test('leaving a private room removes its old mentions from activity and notification detail', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  await w.mutual(a, b);
  const id = (await status(w.post('/v1/rooms', a, { kind: 'private', name: 'Private room', people: [b.handle] }), 201)).body.room.id;
  w.advance(1000);
  await status(w.post(`/v1/rooms/${id}/messages`, a, { body: 'For @bravo only' }), 201);
  const pulse = () => w.get('/v1/pulse?detail=1', b).then((r) => r.body);
  const activity = () => w.get('/v1/activity', b).then((r) => r.body.items);
  assert.ok((await pulse()).items.some((n) => n.ref === id));
  assert.ok((await activity()).some((n) => n.ref === id));
  await status(w.del(`/v1/rooms/${id}/members/bravo`, a), 200);
  assert.equal((await pulse()).items.some((n) => n.ref === id), false);
  assert.equal((await activity()).some((n) => n.ref === id), false);
});

test('banned senders no longer contribute old DM summaries, unread counts or detailed notifications', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  await status(w.post('/v1/messages/bravo', a, { body: 'Direct' }), 201);
  const pulse = () => w.get('/v1/pulse?detail=1', b).then((r) => r.body);
  assert.equal((await pulse()).messages.length, 1);
  await status(moderate(w, owner, 'ban', a), 200);
  assert.deepEqual((await w.get('/v1/chats?box=requests', b)).body.chats, []);
  assert.deepEqual((await w.get('/v1/messages', b)).body.conversations, []);
  const restricted = await pulse();
  assert.equal(restricted.chats, 0);
  assert.deepEqual(restricted.messages, []);
});

test('an open judging assignment follows access changes, and reassignment excludes the restricted track', async () => {
  const [w, owner, artist, listener] = await people('owner', 'artist', 'listener');
  await w.track(artist);
  const first = (await status(w.post('/v1/judge/next', listener), 200)).body.assignment;
  assert.ok(first);
  const path = `/v1/judge/${first.id}/audio`;
  await status(range(w, path, listener), 206);
  await status(range(w, path, owner), 404);
  await status(w.put('/v1/users/listener/block', artist), 200);
  await status(range(w, path, listener), 410);
  assert.equal((await w.post('/v1/judge/next', listener)).body.assignment, null);
});

test('a cypher backing beat follows the same bilateral block and ban checks as direct beat audio', async () => {
  const [w, owner, artist, host, listener] = await people('owner', 'artist', 'host', 'listener');
  const beat = (await status(w.post('/v1/beats', artist, { title: 'Beat', durationMs: 60_000, rightsOk: true }), 201)).body.id;
  await status(audio(w, `/v1/beats/${beat}/audio`, artist), 200);
  await status(w.post(`/v1/beats/${beat}/publish`, artist), 200);
  const { body: { cypher } } = await status(w.post('/v1/cyphers', host, { title: 'Session', beatId: beat, bpm: 120, bars: 8, spots: 2 }), 201);
  const path = `/v1/cyphers/${cypher.id}/beat`;
  await status(range(w, path, listener), 206);
  await status(w.put('/v1/users/listener/block', artist), 200);
  await status(range(w, path, listener), 404);
  await status(w.del('/v1/users/listener/block', artist), 200);
  await status(range(w, path, listener), 206);
  await status(moderate(w, owner, 'ban', artist), 200);
  await status(range(w, path, listener), 404);
});

test('a block committed before the send transaction prevents new messages and inbox state', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  await w.mutual(a, b);
  const db = w.env.DB;
  const batch = db.batch.bind(db);
  let intercepted = false;
  db.batch = async (statements) => {
    if (!intercepted && statements[0]?.sql.includes('INSERT INTO messages')) {
      intercepted = true;
      await status(w.put('/v1/users/alice/block', b), 200);
    }
    return batch(statements);
  };
  await status(w.post('/v1/messages/bravo', a, { body: 'Pending' }), 403);
  assert.equal(intercepted, true);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM messages').n, 0);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM dm_threads').n, 0);
});

test('websocket headers grant no transport or bypass, and mute preserves listening and recovery', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  const track = await w.track(a);
  const headers = { connection: 'Upgrade', upgrade: 'websocket' };
  const path = '/v1/messages/alice';
  await status(w.call('GET', path, { headers }), 401);
  const ordinary = await status(w.call('GET', path, { token: b.token, headers }), 200);
  assert.equal(ordinary.headers.get('upgrade'), null);
  await status(w.put('/v1/users/bravo/block', a), 200);
  await status(w.call('GET', path, { token: b.token, headers }), 404);
  await status(w.del('/v1/users/bravo/block', a), 200);
  await status(moderate(w, owner, 'mute', b, { hours: 2 }), 200);
  assert.equal((await w.post(path, b, { body: 'Muted' })).body.error, 'muted');
  await status(range(w, `/v1/media/${track}/audio`, b), 206);
  await status(w.get('/v1/me/identity', b), 200);
});

test('chat attachments are checked against the sender and each reader’s current blocks', async () => {
  const [w, owner, artist, sender, recipient] = await people('owner', 'artist', 'sender', 'recipient');
  await w.mutual(sender, recipient);
  const track = await w.track(artist), attach = `track:${track}`;
  await status(w.post('/v1/messages/recipient', sender, { attach }), 201);
  const read = () => w.get('/v1/messages/sender', recipient).then((r) => r.body.messages[0].attach);
  assert.equal((await read()).id, track);
  await status(w.put('/v1/users/artist/block', recipient), 200);
  assert.equal(await read(), null);
  await status(w.del('/v1/users/artist/block', recipient), 200);
  assert.equal((await read()).id, track);
  await status(w.put('/v1/users/artist/block', sender), 200);
  await status(w.post('/v1/messages/recipient', sender, { attach }), 404);
});

test('cypher collaborators can hear a submitted verse only while that author is visible', async () => {
  const [w, owner, host, artist] = await people('owner', 'host', 'artist');
  const cypher = (await status(w.post('/v1/cyphers', host, {
    title: 'Session', beatTitle: 'Bed', rightsOk: true, bpm: 120, bars: 8, spots: 2,
  }), 201)).body.cypher;
  await status(audio(w, `/v1/cyphers/${cypher.id}/beat`, host), 200);
  await status(w.post(`/v1/cyphers/${cypher.id}/join`, artist), 200);
  await status(audio(w, `/v1/cyphers/${cypher.id}/verse?ms=16000`, artist), 200);
  const path = `/v1/cyphers/${cypher.id}/verses/artist`;
  await status(range(w, path, host), 206);
  await status(w.put('/v1/users/artist/block', host), 200);
  await status(range(w, path, host), 404);
  await status(w.del('/v1/users/artist/block', host), 200);
  await status(range(w, path, host), 206);
  await status(moderate(w, owner, 'ban', artist), 200);
  await status(range(w, path, host), 404);
});

test('direct conversation and notification JSON responses are uncacheable', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  for (const path of ['/v1/messages/bravo', '/v1/messages', '/v1/chats', '/v1/activity', '/v1/pulse?detail=1']) {
    const got = await status(w.get(path, a), 200);
    assert.match(got.headers.get('cache-control') || '', /private.*no-store/, path);
  }
});

test('simultaneous first-message requests still require an answer before a second send', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  const db = w.env.DB;
  const batch = db.batch.bind(db);
  let intercepted = false;
  db.batch = async (statements) => {
    if (!intercepted && statements[0]?.sql.includes('INSERT INTO messages')) {
      intercepted = true;
      await status(w.post('/v1/messages/bravo', a, { body: 'First request' }), 201);
    }
    return batch(statements);
  };
  await status(w.post('/v1/messages/bravo', a, { body: 'Concurrent request' }), 403);
  assert.equal(intercepted, true);
  assert.equal(w.sql('SELECT COUNT(*) AS n FROM messages').n, 1);
  await status(w.post('/v1/messages/alice/answer', b, { yes: true }), 200);
  await status(w.post('/v1/messages/bravo', a, { body: 'After acceptance' }), 201);
});

test('an existing age hold covers legacy positive reactions as well as modern ones', async () => {
  const [w, owner, a, b] = await people('owner', 'alice', 'bravo');
  const dm = (await status(w.post('/v1/messages/bravo', a, { body: 'Direct' }), 201)).body.id;
  const room = (await status(w.post('/v1/rooms', a, { kind: 'public', name: 'Stage' }), 201)).body.room.id;
  await status(w.post(`/v1/rooms/${room}/join`, b), 200);
  const post = (await status(w.post(`/v1/rooms/${room}/messages`, a, { body: 'Room message' }), 201)).body.id;
  const targets = [`/v1/dm/${dm}`, `/v1/rooms/${room}/messages/${post}`];
  for (const path of targets) await status(w.put(path + '/like', b), 200);
  await status(w.post('/v1/admin/age-review', owner, { handle: b.handle, decision: 'hold' }), 200);
  await status(w.get('/v1/messages/alice', b), 200);
  for (const path of targets) {
    const modern = await status(w.put(path + '/reaction?emoji=%F0%9F%94%A5', b), 403);
    assert.equal(modern.body.error, 'age_restricted');
    const legacy = await status(w.put(path + '/like', b), 403);
    assert.equal(legacy.body.error, 'age_restricted');
    await status(w.del(path + '/like', b), 200);
  }
  await status(w.post('/v1/admin/age-review', owner, { handle: b.handle, decision: 'adult_reviewed' }), 200);
  for (const path of targets) await status(w.put(path + '/like', b), 200);
});
