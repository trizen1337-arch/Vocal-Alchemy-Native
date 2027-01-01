import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { recordVerifiedAgeSignal } from '../src/age.js';

const text = response => Buffer.from(response.body).toString();
const host = 'https://deivox.win';

test('public artist and song links use canonical URLs and play without a session', async () => {
  const w = world({ PUBLIC_SITE_ORIGIN: host });
  const owner = await w.user('musician');
  await w.patch('/v1/me', owner, { displayName: '<Artist & Producer>', bio: 'Private display biography', links: [{ kind: 'site', url: 'https://unlisted.example' }] });
  const track = await w.track(owner, 'Open <Mix>');
  const hidden = await w.track(owner, 'Community only');
  assert.equal((await w.get('/artist/musician')).status, 404);
  const artist = await w.put('/v1/me/public-profile', owner);
  assert.equal(artist.body.url, host + '/artist/musician');
  const share = await w.put('/v1/tracks/' + track + '/share', owner);
  assert.equal(share.body.track.link, '/s/' + track);
  assert.equal(share.body.track.publicShareUrl, host + '/s/' + track);

  const profile = await w.get('/artist/MUSICIAN');
  assert.equal(profile.status, 200);
  assert.ok(text(profile).includes(host + '/artist/musician'));
  assert.match(text(profile), /&lt;Artist &amp; Producer&gt;/);
  assert.match(text(profile), /Open &lt;Mix&gt;/);
  assert.doesNotMatch(text(profile), /Community only|Private display biography|unlisted\.example|email/);
  const page = await w.get('/s/' + track);
  assert.ok(text(page).includes('rel="canonical" href="' + host + '/s/' + track + '"'));
  assert.equal(page.status, 200);
  assert.match(text(page), /property="og:type" content="music.song"/);
  assert.ok(text(page).includes(host + '/track/' + track));
  assert.equal((await w.get('/s/' + hidden + '/audio')).status, 404);
  const audio = await w.call('GET', '/s/' + track + '/audio', { headers: { Range: 'bytes=0-1' } });
  assert.equal(audio.status, 206);
  assert.equal(audio.body.length, 2);
  assert.equal(audio.headers.get('cache-control'), 'no-store');
  assert.equal((await w.call('HEAD', '/s/' + track + '/audio')).body.length, 0);
  await w.del('/v1/tracks/' + track + '/share', owner);
  assert.equal((await w.get('/s/' + track + '/audio')).status, 404);
  assert.doesNotMatch(text(await w.get('/artist/musician')), /Open &lt;Mix&gt;/);
  await w.del('/v1/me/public-profile', owner);
  assert.equal((await w.get('/artist/musician')).status, 404);
});

test('public routes filter age restrictions, bans, removed tracks and battle-only tracks', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('new_artist', { acceptedRules: false });
  assert.equal((await w.put('/v1/me/public-profile', b)).body.error, 'rules_required');
  const track = await w.track(a, 'Live song');
  await w.put('/v1/me/public-profile', a);
  await w.put('/v1/tracks/' + track + '/share', a);
  const assertUnavailable = async (artistToo = false) => {
    for (const suffix of ['', '/audio', '/art']) assert.equal((await w.get('/s/' + track + suffix)).status, 404);
    if (artistToo) assert.equal((await w.get('/artist/artist')).status, 404);
  };
  await w.env.DB.prepare('UPDATE tracks SET battle_only = 1 WHERE id = ?').bind(track).run();
  await assertUnavailable();
  await w.env.DB.prepare("UPDATE tracks SET battle_only = 0, status = 'draft' WHERE id = ?").bind(track).run();
  await assertUnavailable();
  await w.env.DB.prepare("UPDATE tracks SET status = 'live' WHERE id = ?").bind(track).run();
  await w.env.DB.prepare('UPDATE users SET banned = 1 WHERE id = ?').bind(a.id).run();
  await assertUnavailable(true);
  await w.env.DB.prepare('UPDATE users SET banned = 0, muted_until = ? WHERE id = ?').bind(w.now() + 120000, a.id).run();
  await assertUnavailable(true);
  w.advance(120001);
  await recordVerifiedAgeSignal(w.env, a.id, 'google_play', '13_15', w.now());
  await assertUnavailable(true);
});

test('preview artwork is gated by the same publication state as its page', async () => {
  const w = world();
  const owner = await w.user('artist');
  const track = await w.track(owner);
  // Sent up as people send them: a picture laid into storage by hand once hid that the page looked for it under another name.
  const cover = Uint8Array.of(137, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3, 4), avatar = Uint8Array.of(137, 80, 78, 71, 13, 10, 26, 10, 9, 9, 9);
  for (const [path, bytes] of [['/v1/tracks/' + track + '/cover', cover], ['/v1/me/avatar', avatar]]) {
    assert.equal((await w.call('PUT', path, { token: owner.token, bytes, headers: { 'content-type': 'image/png' } })).status, 200);
  }
  assert.equal((await w.get('/s/' + track + '/art')).status, 404);
  await w.put('/v1/tracks/' + track + '/share', owner);
  await w.put('/v1/me/public-profile', owner);
  assert.match(text(await w.get('/s/' + track)), /og:image/);
  assert.match(text(await w.get('/artist/artist')), /og:image/);
  for (const [path, bytes] of [['/s/' + track + '/art', cover], ['/artist/artist/art', avatar]]) {
    const art = await w.get(path);
    assert.deepEqual([art.status, art.headers.get('content-type'), [...art.body]], [200, 'image/png', [...bytes]]);
  }
  // Every picture the two pages show is there.
  for (const at of ['/s/' + track, '/artist/artist']) for (const [, src] of text(await w.get(at)).matchAll(/<img src="([^"]+)"/g)) assert.equal((await w.get(src)).status, 200, src);
  await w.del('/v1/me/public-profile', owner);
  assert.equal((await w.get('/artist/artist/art')).status, 404);
});

test('shared song plays during beta and only offers app handoff when public Android is enabled', async () => {
  const w = world({ PUBLIC_SITE_ORIGIN: host });
  const owner = await w.user('launch_artist');
  const id = await w.track(owner, 'Browser first');
  await w.put('/v1/tracks/' + id + '/share', owner);
  const route = '/s/' + id;
  for (const value of [undefined, 'false', 'true']) {
    w.env.PUBLIC_ANDROID_APP_HANDOFF = value;
    const response = await w.get(route);
    assert.equal(response.status, 200);
    const html = text(response);
    assert.ok(html.includes('<audio controls'));
    assert.equal(html.includes('deivox://track/' + id), value === 'true');
    assert.ok(!html.includes('http-equiv="refresh"'));
  }
});

test('only the song owner can create or revoke a public song link', async () => {
  const w = world();
  const owner = await w.user('song_owner');
  const other = await w.user('other_artist');
  const id = await w.track(owner, 'Owner consent');
  const path = '/v1/tracks/' + id + '/share';
  assert.equal((await w.call('PUT', path, { json: {} })).status, 401);
  assert.equal((await w.put(path, other)).status, 404);
  assert.equal((await w.get('/s/' + id)).status, 404);
  assert.equal((await w.put(path, owner)).status, 200);
  assert.equal((await w.del(path, other)).status, 404);
  assert.equal((await w.get('/s/' + id)).status, 200);
  assert.equal((await w.del(path, owner)).status, 200);
  assert.equal((await w.get('/s/' + id)).status, 404);
});

test('unset public origin preserves existing links', async () => {
  const { publicOrigin } = await import('../src/publicLinks.js');
  assert.equal(publicOrigin({}), 'https://deivox.risingsunresell.workers.dev');
});
