// Who Barvis brings up when somebody looks for people to make a song with.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

const DAY = 86400_000;
async function town() {
  const w = world();
  const me = await w.user('sots'), p = {};
  w.lockOwner();
  for (const h of ['kaylo', 'verse', 'jay', 'marz', 'nova']) p[h] = await w.user(h);
  await w.track(me, 'South Wicked', 180_000, { sound: ['southern', 'boom bap'], writing: ['storytelling'] });
  const song = {};
  song.kaylo = await w.track(p.kaylo, 'Gold Teeth', 180_000, { sound: ['southern'], writing: ['storytelling'] });
  song.verse = await w.track(p.verse, 'Night Shift', 180_000, { sound: ['boom bap'], writing: ['lyrical'] });
  song.jay = await w.track(p.jay, 'Neon', 180_000, { sound: ['house'], writing: ['party'] });
  song.marz = await w.track(p.marz, 'First Day', 180_000, { sound: ['techno'], writing: ['love'] });
  const see = async (on = '', u = me) => { const r = await w.get(`/v1/fits${on && `?on=${on}`}`, u); assert.equal(r.status, 200, JSON.stringify(r.body)); return r.body.people; };
  return { w, me, p, song, see, names: async (on, u) => (await see(on, u)).map((x) => x.person.handle) };
}

test('three people, each with a song to hear and the reason in words, and no number anywhere', async () => {
  const { see, song } = await town();
  const l = await see();
  assert.equal(l.length, 3);
  assert.deepEqual(l.slice(0, 2).map((x) => x.person.handle).sort(), ['kaylo', 'verse'], 'whoever makes what you make comes first');
  const kaylo = l.find((x) => x.person.handle === 'kaylo');
  assert.equal(kaylo.track.id, song.kaylo);
  assert.ok(kaylo.track.audio, 'it can be played');
  assert.match(kaylo.why[0], /^(Southern and storytelling|Storytelling and southern), like yours$/);
  for (const x of l) {
    assert.deepEqual(Object.keys(x).sort(), ['person', 'track', 'why']);
    assert.ok(x.why.length >= 1 && x.why.length <= 2);
    assert.ok(x.why.every((y) => !/\d|%|score|rating/i.test(y)), x.why.join());
  }
  assert.equal(l[2].why.at(-1), 'New here, and already at it');
  assert.ok(!l.some((x) => ['sots', 'nova'].includes(x.person.handle)), 'not yourself, and nobody without a song');
});

test('a block, a no, and whoever would rather not be brought up', async () => {
  const { w, me, p, names } = await town();
  assert.ok((await names()).includes('kaylo'));
  await w.put('/v1/users/sots/block', p.kaylo);
  assert.ok(!(await names()).includes('kaylo'), 'also when it’s they who blocked');
  await w.patch('/v1/me', p.verse, { suggestMe: false });
  assert.equal((await w.get('/v1/me', p.verse)).body.user.suggestMe, false);
  assert.deepEqual((await names()).sort(), ['jay', 'marz']);
  // Asked onto a song: not again for that one, and after a no not for a while.
  const s = (await w.post('/v1/shared', me, { title: 'Together', anyone: false, needs: [], invite: ['jay'] })).body.song;
  assert.deepEqual(await names(`shared:${s.id}`), ['marz']);
  assert.deepEqual((await names()).sort(), ['jay', 'marz']);
  w.sql(`UPDATE shared_people SET state = 'no' WHERE song_id = ? AND user_id = ? RETURNING user_id`, s.id, p.jay.id);
  assert.deepEqual(await names(), ['marz']);
  w.advance(31 * DAY);
  w.sql(`UPDATE users SET last_active = ? WHERE handle = 'jay' RETURNING id`, w.now());
  assert.ok((await names()).includes('jay'));
});

test('people you both made songs with, and how the judges liked it stays with the artist', async () => {
  const { w, me, p, song, see } = await town();
  const feat = (track, u) => w.sql(`INSERT INTO track_feats (track_id, user_id, created_at) VALUES (?, ?, ?) RETURNING track_id`, track, u.id, w.now());
  const mine = w.sql(`SELECT id FROM tracks WHERE user_id = ?`, me.id).id;
  feat(mine, p.nova); feat(song.jay, p.nova);
  w.sql(`UPDATE tracks SET rate_w = 10, rate_sw = 95 WHERE id = ? RETURNING id`, song.jay);
  const jay = (await see()).find((x) => x.person.handle === 'jay');
  assert.ok(jay.why.includes('You’ve both made songs with nova'), jay.why.join());
  assert.ok(!/judge/i.test(JSON.stringify(jay.why)));
  await w.put('/v1/users/nova/block', me);
  const now = (await see()).find((x) => x.person.handle === 'jay');
  assert.ok(!now || !now.why.join().includes('nova'));
});

test('nobody to bring up is an empty list, and it needs a sign-in', async () => {
  const w = world(), a = await w.user('alone');
  assert.deepEqual((await w.get('/v1/fits', a)).body.people, []);
  assert.equal((await w.get('/v1/fits')).status, 401);
});
