import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

test('a block hides each from the other and cuts follows', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('troll');
  const id = await w.track(a);
  await w.call('PUT', '/v1/users/artist/follow', { token: b.token });
  await w.call('PUT', '/v1/users/troll/block', { token: a.token });
  assert.equal((await w.call('GET', `/v1/tracks/${id}`, { token: b.token })).status, 404);
  assert.equal((await w.call('GET', '/v1/users/artist', { token: b.token })).status, 404);
  assert.equal((await w.call('GET', '/v1/users/artist', { token: a.token })).body.user.followers, 0);
  assert.equal((await w.call('PUT', '/v1/users/artist/follow', { token: b.token })).status, 403);
  const feed = await w.call('GET', '/v1/feed/new', { token: b.token });
  assert.equal(feed.body.tracks.length, 0);
});

test('three separate reports hide a track until it is reviewed', async () => {
  const w = world();
  const admin = await w.user('owner');
  const a = await w.user('artist');
  const id = await w.track(a);
  const reporters = [await w.user('rep1'), await w.user('rep2'), await w.user('rep3')];
  for (const [i, r] of reporters.entries()) {
    const res = await w.call('POST', '/v1/reports', { token: r.token, json: { targetType: 'track', targetId: id, reason: 'copyright' } });
    assert.equal(res.status, 201);
    assert.equal(res.body.hidden, i === 2);
    // Reporting twice counts once.
    await w.call('POST', '/v1/reports', { token: r.token, json: { targetType: 'track', targetId: id, reason: 'copyright' } });
  }
  assert.equal((await w.call('GET', `/v1/tracks/${id}`, { token: reporters[0].token })).status, 404);
  assert.equal((await w.call('GET', `/v1/tracks/${id}`, { token: a.token })).body.track.status, 'hidden');

  assert.equal((await w.call('GET', '/v1/admin/reports', { token: a.token })).status, 403);
  const q = await w.call('GET', '/v1/admin/reports', { token: admin.token });
  assert.equal(q.body.items.length, 1);
  assert.equal(q.body.items[0].reports, 3);

  await w.call('POST', '/v1/admin/actions', { token: admin.token, json: { action: 'restore', targetType: 'track', targetId: id } });
  assert.equal((await w.call('GET', `/v1/tracks/${id}`, { token: reporters[0].token })).status, 200);
  assert.equal((await w.call('GET', '/v1/admin/reports', { token: admin.token })).body.items.length, 0);
});

test('a ban signs the account out everywhere', async () => {
  const w = world();
  const admin = await w.user('owner');
  const bad = await w.user('spammer');
  const id = await w.track(bad);
  await w.call('POST', '/v1/reports', { token: admin.token, json: { targetType: 'user', targetId: bad.id, reason: 'spam' } });
  const r = await w.call('POST', '/v1/admin/actions', { token: admin.token, json: { action: 'ban', targetType: 'track', targetId: id } });
  assert.equal(r.status, 200);
  assert.equal((await w.call('GET', '/v1/me', { token: bad.token })).status, 401);
  assert.equal((await w.call('GET', '/v1/feed/new', { token: admin.token })).body.tracks.length, 0);
});

test('takedown page and legal info', async () => {
  const w = world({ COPYRIGHT_AGENT: 'Agent <b>Name</b>' });
  const page = await w.call('GET', '/takedown');
  const html = new TextDecoder().decode(page.body);
  assert.match(html, /takedown@example\.com/);
  assert.match(html, /Agent &lt;b&gt;Name&lt;\/b&gt;/);
  const legal = await w.call('GET', '/v1/legal');
  assert.equal(legal.body.minimumAge, 13);
});

test('the writer or the artist can take a comment down', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const c = await w.user('other');
  const id = await w.track(a);
  const posted = await w.call('POST', `/v1/tracks/${id}/comments`, { token: b.token, json: { body: 'meh' } });
  assert.equal((await w.call('DELETE', `/v1/comments/${posted.body.id}`, { token: c.token })).status, 403);
  assert.equal((await w.call('DELETE', `/v1/comments/${posted.body.id}`, { token: a.token })).status, 200);
  assert.equal((await w.call('GET', `/v1/tracks/${id}/comments`, { token: b.token })).body.comments.length, 0);
});
