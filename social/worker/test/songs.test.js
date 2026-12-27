import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { oggOpus, jpeg } from './fakes.js';

const DAY = 24 * 3600_000;
const kinds = async (w, u) => (await w.get('/v1/activity', u)).body.items.map((n) => n.kind);
const pic = (w, u, path) => w.call('PUT', path, { token: u.token, bytes: jpeg() });

test('a song carries its cover, words, genre, feats, tags and beat credit', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('guest');
  const c = await w.user('stranger');
  await w.mutual(a, b);
  const song = { lyrics: 'line one\nline two', genre: 'boom-bap', explicit: true, description: 'New one #FreeStyle #freestyle #369 with @guest', feats: ['@guest'], beatCredit: 'prod. Somebody', peaks: '09az' };
  assert.equal((await w.post('/v1/tracks', a, { title: 'x', durationMs: 60_000, ...song, feats: ['nobody_here'] })).body.error, 'no_user');
  assert.equal((await w.post('/v1/tracks', a, { title: 'x', durationMs: 60_000, genre: 'polka' })).body.error, 'bad_genre');
  const id = await w.track(a, 'Title', 60_000, song);
  assert.equal((await pic(w, a, `/v1/tracks/${id}/cover`)).status, 200);
  assert.equal((await pic(w, c, `/v1/tracks/${id}/cover`)).body.error, 'not_yours');
  const t = (await w.get(`/v1/tracks/${id}`, b)).body.track;
  assert.equal(t.lyrics, song.lyrics);
  assert.deepEqual([t.genre, t.explicit, t.beatCredit, t.peaks, t.kind], ['boom-bap', true, 'prod. Somebody', '09az', 'song']);
  // Asked first: nobody is put on a song without a yes.
  assert.deepEqual([t.feats, t.asksYou], [[], true]);
  assert.deepEqual((await kinds(w, b)).filter((k) => k !== 'follow'), ['feat_ask']);
  assert.equal((await w.get('/v1/users/guest/tracks', c)).body.tracks.length, 0);
  assert.deepEqual((await w.post(`/v1/tracks/${id}/feat`, b)).body.track.feats.map((f) => f.handle), ['guest']);
  assert.equal((await w.call('GET', t.cover)).headers.get('content-type'), 'image/jpeg');
  assert.deepEqual((await w.get('/v1/feed/tag/freestyle', c)).body.tracks.map((x) => x.id), [id]);
  // One line for being on it, not a second for the @mention of the same person.
  assert.deepEqual((await kinds(w, b)).filter((k) => k !== 'follow'), ['feat']);
  // It is on the guest's page too, until they take their name off.
  assert.equal((await w.get('/v1/users/guest/tracks', c)).body.tracks.length, 1);
  await w.del(`/v1/tracks/${id}/feat`, b);
  assert.equal((await w.get('/v1/users/guest/tracks', c)).body.tracks.length, 0);
  const edited = await w.patch(`/v1/tracks/${id}`, a, { title: 'Better title', description: '#drill now', lyrics: '' });
  assert.equal(edited.body.track.title, 'Better title');
  assert.equal((await w.get('/v1/feed/tag/freestyle', c)).body.tracks.length, 0);
  assert.equal((await w.get('/v1/feed/tag/drill', c)).body.tracks.length, 1);
  assert.equal((await w.patch(`/v1/tracks/${id}`, b, { title: 'mine' })).body.error, 'not_yours');
});

test('pictures: only real ones, only small ones', async () => {
  const w = world();
  const a = await w.user('artist');
  assert.equal((await w.call('PUT', '/v1/me/avatar', { token: a.token, bytes: oggOpus() })).body.error, 'not_a_picture');
  assert.equal((await w.call('PUT', '/v1/me/avatar', { token: a.token, bytes: jpeg(800 * 1024) })).body.error, 'picture_too_big');
  const me = (await pic(w, a, '/v1/me/avatar')).body.user;
  assert.match(me.avatar, /^\/i\/g/);
  const old = me.avatar;
  const next = (await pic(w, a, '/v1/me/avatar')).body.user.avatar;
  assert.notEqual(next, old); // a new address, so nobody keeps seeing the old one
  assert.equal((await w.call('GET', old)).status, 404);
  assert.equal((await w.call('GET', next)).headers.get('cache-control'), 'public, max-age=31536000, immutable');
});

test('a photo post: a picture with words, liked and talked about, never judged, played or in the charts', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const made = await w.post('/v1/tracks', a, { kind: 'photo', description: 'Show Friday #live' });
  assert.equal((await w.post(`/v1/tracks/${made.body.id}/publish`, a)).body.error, 'no_picture');
  await pic(w, a, `/v1/tracks/${made.body.id}/cover`);
  assert.equal((await w.post(`/v1/tracks/${made.body.id}/publish`, a)).body.track.kind, 'photo');
  await w.put(`/v1/tracks/${made.body.id}/like`, b);
  assert.equal((await w.get('/v1/feed/new?photos=1', b)).body.tracks.length, 1);
  assert.equal((await w.get('/v1/feed/new', b)).body.tracks.length, 0); // the first app doesn't know them
  assert.equal((await w.get('/v1/feed/hot', b)).body.tracks.length, 0);
  assert.equal((await w.post('/v1/judge/next', b)).body.assignment, null);
  assert.equal((await w.post(`/v1/tracks/${made.body.id}/play`, b)).body.counted, false);
  assert.equal((await w.post(`/v1/tracks/${made.body.id}/push`, a)).status, 404);
  assert.equal((await w.del(`/v1/tracks/${made.body.id}/cover`, a)).body.error, 'no_picture');
});

test('reactions, likes and who liked it', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const c = await w.user('fan2');
  const id = await w.track(a);
  await w.put(`/v1/tracks/${id}/react/fire`, b);
  await w.put(`/v1/tracks/${id}/react/fire`, b);
  await w.put(`/v1/tracks/${id}/react/goat`, b);
  await w.put(`/v1/tracks/${id}/react/fire`, c);
  assert.equal((await w.put(`/v1/tracks/${id}/react/meh`, c)).body.error, 'bad_reaction');
  let t = (await w.get(`/v1/tracks/${id}`, b)).body.track;
  assert.deepEqual(t.reactions, { fire: 2, goat: 1 });
  assert.deepEqual(t.yourReactions.sort(), ['fire', 'goat']);
  await w.del(`/v1/tracks/${id}/react/fire`, b);
  t = (await w.get(`/v1/tracks/${id}`, b)).body.track;
  assert.deepEqual(t.reactions, { fire: 1, goat: 1 });
  await w.put(`/v1/tracks/${id}/like`, b);
  await w.put(`/v1/tracks/${id}/like`, b);
  await w.put(`/v1/tracks/${id}/like`, c);
  assert.deepEqual((await w.get(`/v1/tracks/${id}/likes`, a)).body.users.map((u) => u.handle).sort(), ['fan', 'fan2']);
  // Two likes are one line: the newest name and how many more.
  const likes = (await w.get('/v1/activity', a)).body.items.filter((n) => n.kind === 'like');
  assert.equal(likes.length, 1);
  assert.equal(likes[0].more, 1);
  await w.del(`/v1/tracks/${id}/like`, b);
  await w.del(`/v1/tracks/${id}/like`, b);
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.likes, 1);
});

test('comments: replies under one thread, likes, one pinned, and the counter stays right', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const c = await w.user('other');
  const id = await w.track(a);
  const first = (await w.post(`/v1/tracks/${id}/comments`, b, { body: 'hard @other' })).body.id;
  const reply = (await w.post(`/v1/tracks/${id}/comments`, a, { body: 'thanks', parentId: first })).body.id;
  const deep = (await w.post(`/v1/tracks/${id}/comments`, c, { body: 'agreed', parentId: reply })).body.id;
  let list = (await w.get(`/v1/tracks/${id}/comments`, b)).body.comments;
  assert.deepEqual(list.map((x) => x.parentId).filter(Boolean), [first, first]);
  await w.put(`/v1/comments/${first}/like`, a);
  await w.put(`/v1/comments/${first}/like`, c);
  assert.equal((await w.put(`/v1/comments/${first}/pin`, b)).body.error, 'not_yours');
  await w.put(`/v1/comments/${first}/pin`, a);
  const r = (await w.get(`/v1/tracks/${id}/comments`, c)).body;
  list = r.comments;
  const top = list.find((x) => x.id === first);
  assert.deepEqual([top.likes, top.youLiked, top.artistLiked, r.pinned], [2, true, true, first]);
  assert.deepEqual((await kinds(w, b)).filter((k) => ['reply', 'comment_like'].includes(k)).sort(), ['comment_like', 'reply']);
  assert.ok((await kinds(w, c)).includes('mention'));
  await w.del(`/v1/comments/${first}`, a);
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.comments, 2);
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.pinnedComment, null);
  assert.ok(deep);
  for (let i = 0; i < 12; i++) await w.post(`/v1/tracks/${id}/comments`, b, { body: `spam ${i}` });
  assert.equal((await w.post(`/v1/tracks/${id}/comments`, b, { body: 'more' })).body.error, 'slow_down');
});

test('the artist’s own numbers: plays by day and source, next milestone, judged in three parts', async () => {
  const w = world();
  const a = await w.user('artist');
  const id = await w.track(a);
  const fans = [];
  for (let i = 0; i < 10; i++) fans.push(await w.user(`fan${i}`));
  for (const f of fans.slice(0, 6)) await w.post(`/v1/tracks/${id}/play`, f, { source: 'organic' });
  w.advance(DAY);
  for (const f of fans.slice(4)) await w.post(`/v1/tracks/${id}/play`, f, { source: 'crew' });
  const s = (await w.get(`/v1/tracks/${id}/stats`, a)).body;
  assert.deepEqual(s.days.slice(-2).map((d) => d.plays), [6, 6]);
  assert.equal(s.days.length, 14);
  assert.deepEqual(s.sources, { crew: 6, organic: 6 });
  assert.equal(s.listeners, 10);
  assert.equal(s.nextMilestone, 50);
  assert.equal((await w.get(`/v1/tracks/${id}/stats`, fans[0])).body.error, 'not_yours');
  const m = (await w.get('/v1/activity', a)).body.items.find((n) => n.kind === 'milestone');
  assert.equal(m.body, '10');
});

test('the artist’s statistics: totals, months, visitors, where the listeners are and the hottest songs', async () => {
  const w = world();
  const a = await w.user('artist');
  const fans = [];
  for (let i = 0; i < 6; i++) fans.push(await w.user(`fan${i}`));
  const old = await w.track(a, 'Old one');
  const hot = await w.track(a, 'Hot one');
  const play = (id, u, cf) => w.call('POST', `/v1/tracks/${id}/play`, { token: u.token, json: {}, cf });
  const mine = (q = '') => w.get(`/v1/me/stats${q}`, a).then((r) => { assert.equal(r.status, 200); return r.body; });
  const none = await mine();
  assert.deepEqual([none.plays, none.nextMilestone, none.months.length, none.days.length, none.top, none.places], [0, 10, 1, 30, [], null]);
  assert.ok(w.now() - none.since < DAY);
  w.advance(61_000); // it is made afresh once a minute at most
  // December: four listen to the old one and come by; one from abroad.
  for (const [i, f] of fans.slice(0, 4).entries()) { await play(old, f, { country: i ? 'US' : 'CA', region: i ? 'Michigan' : 'Ontario' }); await w.get('/v1/users/artist', f); await w.get('/v1/users/artist', f); }
  await w.get('/v1/users/artist', a); // your own page is no visit
  await w.put(`/v1/tracks/${old}/like`, fans[0]);
  await w.post(`/v1/tracks/${old}/comments`, fans[1], { body: 'Yes' });
  await w.put('/v1/users/artist/follow', fans[0]);
  const dec = await mine();
  assert.deepEqual(dec.months, [{ month: '2026-12', plays: 4, listeners: 4, likes: 1, comments: 1, followers: 1, visitors: 4 }]);
  assert.equal(dec.places, null, 'four listeners are too few to say where they are');
  assert.deepEqual([dec.week, dec.followers, dec.days.at(-1).plays], [{ plays: 4, before: 0 }, 1, 4]);
  // January: six, twice each on different days, a play counted once a day.
  w.set(Date.UTC(2027, 0, 5, 12));
  for (const f of fans) { await play(hot, f, { country: 'US', region: 'Texas' }); await play(hot, f, { country: 'US', region: 'Texas' }); }
  w.advance(DAY);
  for (const f of fans.slice(0, 3)) await play(hot, f, { country: 'US', region: 'Ohio' });
  await play(old, fans[5], { country: 'XX' });
  await play(old, fans[4]);
  const jan = await mine();
  assert.equal(jan.month, '2027-01');
  assert.deepEqual(jan.months.map((m) => [m.month, m.plays, m.listeners, m.visitors]), [['2027-01', 11, 6, 0], ['2026-12', 4, 4, 4]]);
  assert.deepEqual(jan.places, [{ country: 'US', region: 'Texas', n: 6 }, { country: 'US', region: 'Ohio', n: 3 }]);
  assert.deepEqual(jan.top.map((x) => [x.track.title, x.plays]), [['Hot one', 9], ['Old one', 2]]);
  assert.deepEqual([jan.plays, jan.nextMilestone], [15, 50]);
  const back = await mine('?month=2026-12');
  assert.deepEqual([back.month, back.places, back.top.map((x) => x.track.title)], ['2026-12', null, ['Old one']]);
  assert.equal((await mine('?month=2019-01')).month, '2027-01', 'only months there are');
  // The first of the month at noon in UTC is still the last one for nobody, but at three in the morning it is for Detroit.
  w.set(Date.UTC(2027, 1, 1, 3));
  assert.equal((await mine()).month, '2027-02');
  assert.equal((await mine('?tz=-300')).month, '2027-01');
  // What is kept of a place names nobody.
  assert.deepEqual(Object.keys(w.sql('SELECT * FROM play_places LIMIT 1')).sort(), ['country', 'month', 'n', 'region', 'user_id']);
  // Someone who leaves takes their visits along.
  await w.post('/v1/me/confirm', fans[0], { key: keyOf('test-pass-123') });
  assert.equal((await w.del('/v1/me', fans[0])).status, 200);
  assert.equal(w.sql('SELECT COUNT(DISTINCT visitor_id) n FROM visits').n, 3);
});

test('a public link only while the artist wants one, with everything on the page escaped', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const id = await w.track(a, '<script>alert(1)</script>');
  assert.equal((await w.call('GET', `/s/${id}`)).status, 404);
  assert.equal((await w.call('GET', `/s/${id}/audio`)).status, 404);
  assert.equal((await w.put(`/v1/tracks/${id}/share`, b)).status, 404);
  assert.equal((await w.put(`/v1/tracks/${id}/share`, a)).body.track.link, `/s/${id}`);
  const page = await w.call('GET', `/s/${id}`);
  const html = new TextDecoder().decode(page.body);
  assert.equal(page.status, 200);
  assert.ok(html.includes('&lt;script&gt;') && html.split('<script>').length === 2, 'the page’s own script and no other');
  assert.match(page.headers.get('content-security-policy'), /default-src 'none'/);
  assert.equal((await w.call('GET', `/s/${id}/audio`, { headers: { range: 'bytes=0-9' } })).status, 206);
  await w.del(`/v1/tracks/${id}/share`, a);
  assert.equal((await w.call('GET', `/s/${id}`)).status, 404);
});

test('profiles: links checked, a pinned song, a record and a crew, and what only the owner sees', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const id = await w.track(a, 'Best one');
  await w.post('/v1/crews', a, { name: 'Unity', slug: 'unity', hiring: true });
  const link = (kind, url) => w.patch('/v1/me', a, { links: [{ kind, url }] });
  assert.equal((await link('spotify', 'https://spotify.com.evil.example/x')).body.error, 'bad_links');
  assert.equal((await link('instagram', 'javascript:alert(1)')).body.error, 'bad_links');
  assert.equal((await link('youtube', 'http://youtu.be/abc')).body.user.links[0].url, 'https://youtu.be/abc');
  assert.equal((await link('site', 'myband.example/tour')).body.user.links[0].url, 'https://myband.example/tour');
  await w.patch('/v1/me', a, { city: 'Bay City MI', pinnedTrackId: id, bio: 'Bars', hideOnline: true });
  const p = (await w.get('/v1/users/artist', b)).body.user;
  assert.deepEqual([p.city, p.pinned.id, p.crew.slug, p.crew.hiring, p.online, p.rookie], ['Bay City MI', id, 'unity', true, false, true]);
  assert.deepEqual(p.battles, { n: 0, wins: 0, losses: 0 });
  assert.equal(p.credits, undefined);
  assert.equal(p.storageUsed, undefined);
  assert.equal((await w.get('/v1/me', a)).body.user.storageUsed, 3000);
  assert.equal((await w.get('/v1/users/fan', a)).body.user.online, true);
});

test('activity: new ones marked, seen once, blocked people left out, badges counted', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const id = await w.track(a);
  w.advance(1000);
  await w.put('/v1/users/artist/follow', b);
  await w.post(`/v1/tracks/${id}/comments`, b, { body: 'yo' });
  assert.equal((await w.get('/v1/pulse', a)).body.activity, 2);
  const items = (await w.get('/v1/activity', a)).body.items;
  assert.ok(items.slice(0, 2).every((n) => n.fresh) && items[0].who.handle === 'fan');
  assert.deepEqual([items[2].kind, items[2].fresh], ['friend_joined', false]); // from before

  const detail = (await w.get('/v1/pulse?detail=1', a)).body;
  assert.equal(detail.items.length, 2);
  await w.post('/v1/activity/seen', a);
  assert.equal((await w.get('/v1/pulse', a)).body.activity, 0);
  assert.equal((await w.get('/v1/activity', a)).body.items[0].fresh, false);
  await w.put('/v1/users/fan/block', a);
  assert.equal((await w.get('/v1/activity', a)).body.items.length, 0);
});

test('feeds come in pages, crew songs count as following, and a list takes few trips', async () => {
  const w = world();
  const a = await w.user('artist');
  const mate = await w.user('mate');
  const b = await w.user('fan');
  for (let i = 0; i < 25; i++) { if (i % 9 === 0) w.advance(DAY); w.advance(1000); await w.track(a, `s${i}`); }
  const one = (await w.get('/v1/feed/new', b)).body;
  assert.equal(one.tracks.length, 20);
  const two = (await w.get(`/v1/feed/new?before=${one.next}`, b)).body;
  assert.equal(two.tracks.length, 5);
  assert.equal(two.next, null);
  assert.equal(new Set([...one.tracks, ...two.tracks].map((t) => t.id)).size, 25);
  await w.post('/v1/crews', a, { name: 'Unity', slug: 'unity' });
  await w.post('/v1/crews/join', mate, { code: (await w.get('/v1/crews/unity', a)).body.crew.inviteCode });
  assert.equal((await w.get('/v1/feed/following', mate)).body.tracks.length, 20);
  assert.equal((await w.get('/v1/feed/following', b)).body.tracks.length, 0);
  w.env.DB.trips = 0;
  await w.get('/v1/feed/new', b);
  assert.ok(w.env.DB.trips <= 5, `${w.env.DB.trips} trips for a page of twenty`);
});

test('Hot: a free push a week, then credits, and never twice at once', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const one = await w.track(a, 'one');
  const two = await w.track(a, 'two');
  for (let i = 0; i < 4; i++) await w.track(b, `other ${i}`);
  assert.equal((await w.post(`/v1/tracks/${one}/push`, a)).status, 201);
  assert.equal((await w.post(`/v1/tracks/${two}/push`, a)).body.error, 'push_used');
  assert.equal((await w.post(`/v1/tracks/${one}/push`, a, { with: 'credits' })).body.error, 'already_pushed');
  assert.equal((await w.post(`/v1/tracks/${two}/push`, a, { with: 'credits' })).body.error, 'not_enough_credits');
  w.env.DB.db.exec(`UPDATE users SET credits = 50 WHERE handle = 'artist'`);
  assert.equal((await w.post(`/v1/tracks/${two}/push`, a, { with: 'credits' })).body.credits, 30);
  const s = (await w.get('/v1/push', a)).body;
  assert.deepEqual([s.available, s.credits, s.creditPushesLeft, s.running.length], [false, 30, 4, 2]);
  // The free one sits among the fresh ones, the one for credits is marked as what it is.
  assert.deepEqual((await w.get('/v1/feed/hot', b)).body.tracks.filter((t) => t.slot !== 'organic').map((t) => [t.title, t.slot]), [['one', 'push'], ['two', 'boost']]);
});
