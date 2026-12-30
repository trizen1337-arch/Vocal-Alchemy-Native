import test from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { oggOpus } from './fakes.js';
import { createHash } from 'node:crypto';
import { wrongCounts } from './counts.js';
import { REACTIONS } from '../src/rules.js';

/** The same "random" every time, so a failure can be looked at again. */
function dice(seed) {
  let a = seed;
  const next = () => { a = (a + 0x6d2b79f5) | 0; let t = Math.imul(a ^ (a >>> 15), 1 | a); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
  return { of: (list) => list[Math.floor(next() * list.length)], n: (max) => Math.floor(next() * max), next };
}

async function beat(w, u, title) {
  const c = await w.post('/v1/beats', u, { title, durationMs: 60_000, rightsOk: true });
  if (c.status !== 201) return null;
  await w.call('PUT', `/v1/beats/${c.body.id}/audio`, { token: u.token, bytes: oggOpus(900), headers: { 'content-type': 'audio/ogg' } });
  await w.post(`/v1/beats/${c.body.id}/publish`, u);
  return c.body.id;
}

/** A few weeks of a busy town: everyone does everything, in any order, often what makes no sense. */
async function live(seed, steps, everyStep) {
  const w = world();
  const d = dice(seed);
  const boss = await w.user('boss');
  const people = [];
  let n = 0;
  const join = async () => people.push(await w.user(`person${n++}`));
  for (let i = 0; i < 8; i++) await join();
  const all = () => [boss, ...people];
  const ids = (sql) => w.env.DB.db.prepare(sql).all().map((r) => r.id);
  const some = (sql) => d.of(ids(sql));
  const songs = () => some(`SELECT id FROM tracks WHERE status = 'live'`);
  const did = {};
  const acts = {
    song: async (u) => w.track(u, `Song ${n++}`, 60_000 + d.n(90_000), { beatId: d.next() < 0.5 ? some(`SELECT id FROM beats`) : undefined, battle: d.next() < 0.2 || undefined }).catch(() => ({ status: 429 })),
    beat: (u) => beat(w, u, `Beat ${n++}`),
    play: (u) => w.post(`/v1/tracks/${songs()}/play`, u, { source: d.of(['organic', 'push', 'boost', 'crew', 'nonsense']) }),
    like: (u) => w.put(`/v1/tracks/${songs()}/like`, u),
    unlike: (u) => w.del(`/v1/tracks/${songs()}/like`, u),
    react: (u) => w.put(`/v1/tracks/${songs()}/react/${d.of(REACTIONS)}`, u),
    unreact: (u) => w.del(`/v1/tracks/${songs()}/react/${d.of(REACTIONS)}`, u),
    say: (u) => w.post(`/v1/tracks/${songs()}/comments`, u, { body: 'Hard', parentId: d.next() < 0.4 ? some(`SELECT id FROM comments WHERE status = 'live'`) : undefined }),
    unsay: (u) => w.del(`/v1/comments/${some(`SELECT id FROM comments`)}`, u),
    likeWords: (u) => w.put(`/v1/comments/${some(`SELECT id FROM comments`)}/like`, u),
    unlikeWords: (u) => w.del(`/v1/comments/${some(`SELECT id FROM comments`)}/like`, u),
    befriend: async (u) => { const o = d.of(all()); await w.put(`/v1/users/${u.handle}/follow`, o); return w.put(`/v1/users/${o.handle}/follow`, u); },
    follow: (u) => w.put(`/v1/users/${d.of(all()).handle}/follow`, u),
    unfollow: (u) => w.del(`/v1/users/${d.of(all()).handle}/follow`, u),
    block: (u) => w.put(`/v1/users/${d.of(all()).handle}/block`, u),
    unblock: (u) => w.del(`/v1/users/${d.of(all()).handle}/block`, u),
    takeDown: (u) => w.del(`/v1/tracks/${some(`SELECT id FROM tracks WHERE user_id = '${u.id}' AND status = 'live'`)}`, u),
    saveBeat: (u) => w.put(`/v1/beats/${some(`SELECT id FROM beats`)}/save`, u),
    unsaveBeat: (u) => w.del(`/v1/beats/${some(`SELECT id FROM beats`)}/save`, u),
    takeBeat: (u) => w.post(`/v1/beats/${some(`SELECT id FROM beats`)}/take`, u),
    dropBeat: (u) => w.del(`/v1/beats/${some(`SELECT id FROM beats WHERE user_id = '${u.id}'`)}`, u),
    playlist: (u) => w.post('/v1/playlists', u, { title: `List ${n++}`, trackIds: [songs()] }),
    put: (u) => w.put(`/v1/playlists/${some(`SELECT id FROM playlists WHERE user_id = '${u.id}'`)}/tracks/${songs()}`, u),
    unput: (u) => w.del(`/v1/playlists/${some(`SELECT id FROM playlists WHERE user_id = '${u.id}'`)}/tracks/${songs()}`, u),
    crew: (u) => w.post('/v1/crews', u, { name: `Crew ${n}`, slug: `crew-${n++}`, joining: 'open' }),
    joinCrew: (u) => w.post('/v1/crews/join', u, { code: w.sql(`SELECT invite_code c FROM crews ORDER BY random() LIMIT 1`)?.c }),
    crewRoom: (u) => w.get(`/v1/crews/${w.sql(`SELECT slug s FROM crews c JOIN crew_members m ON m.crew_id = c.id AND m.user_id = ? LIMIT 1`, u.id)?.s}/room`, u),
    leaveCrew: (u) => w.post(`/v1/crews/${w.sql(`SELECT slug s FROM crews c JOIN crew_members m ON m.crew_id = c.id AND m.user_id = ? LIMIT 1`, u.id)?.s}/leave`, u),
    room: (u) => w.post('/v1/rooms', u, { name: `Room ${n++}`, kind: d.of(['public', 'private']) }),
    joinRoom: (u) => w.post(`/v1/rooms/${some(`SELECT id FROM rooms`)}/join`, u),
    addToRoom: (u) => w.post(`/v1/rooms/${some(`SELECT id FROM rooms WHERE owner_id = '${u.id}' AND kind = 'private' AND status = 'live'`)}/members`, u, { handle: some(`SELECT x.handle id FROM users x JOIN follows a ON a.follower_id = x.id AND a.followee_id = '${u.id}' JOIN follows b ON b.followee_id = x.id AND b.follower_id = '${u.id}'`) }),
    leaveRoom: (u) => w.post(`/v1/rooms/${some(`SELECT room_id id FROM room_members WHERE user_id = '${u.id}'`)}/leave`, u),
    talk: (u) => w.post(`/v1/rooms/${some(`SELECT room_id id FROM room_members WHERE user_id = '${u.id}'`)}/messages`, u, { body: 'Yo' }),
    likeTalk: (u) => { const m = w.sql(`SELECT id, room_id r FROM room_messages ORDER BY random() LIMIT 1`); return w.put(`/v1/rooms/${m?.r}/messages/${m?.id}/like`, u); },
    unlikeTalk: (u) => { const m = w.sql(`SELECT id, room_id r FROM room_messages ORDER BY random() LIMIT 1`); return w.del(`/v1/rooms/${m?.r}/messages/${m?.id}/like`, u); },
    callOut: (u) => w.post('/v1/battles', u, { trackId: some(`SELECT id FROM tracks WHERE user_id = '${u.id}' AND status = 'live'`), to: d.next() < 0.5 ? d.of(all()).handle : undefined }),
    answer: (u) => w.post(`/v1/battles/${some(`SELECT id FROM battles WHERE status = 'open'`)}/answer`, u, { trackId: some(`SELECT id FROM tracks WHERE user_id = '${u.id}' AND status = 'live'`) }),
    vote: async (u) => {
      const b = w.sql(`SELECT b.id, x.duration_ms a, y.duration_ms b FROM battles b JOIN tracks x ON x.id = b.by_track JOIN tracks y ON y.id = b.to_track WHERE b.status = 'voting' ORDER BY random() LIMIT 1`);
      if (!b) return { status: 404 };
      for (const [side, ms] of [['by', b.a], ['to', b.b]]) { await w.post(`/v1/battles/${b.id}/heard`, u, { side, ms: 0 }); w.advance(ms); await w.post(`/v1/battles/${b.id}/heard`, u, { side, ms }); }
      return w.post(`/v1/battles/${b.id}/vote`, u, { side: d.of(['by', 'to']) });
    },
    argue: (u) => w.post(`/v1/battles/${some(`SELECT id FROM battles`)}/comments`, u, { body: 'He won that' }),
    judge: async (u) => (await w.judgeOnce(u, 1 + d.n(10), d.next() < 0.5 ? 'Tighten the hook a little' : undefined))?.result ?? { status: 404 },
    buyListens: (u) => w.post(`/v1/tracks/${some(`SELECT id FROM tracks WHERE user_id = '${u.id}' AND status = 'live'`)}/listens`, u, { count: 1 }),
    push: (u) => w.post(`/v1/tracks/${some(`SELECT id FROM tracks WHERE user_id = '${u.id}' AND status = 'live'`)}/push`, u),
    checkIn: (u) => w.post('/v1/career/checkin', u),
    feat: (u) => w.patch(`/v1/tracks/${some(`SELECT id FROM tracks WHERE user_id = '${u.id}' AND status = 'live'`)}`, u, { feats: [d.of(all()).handle] }),
    moderate: () => { const [type, table] = d.of([['track', 'tracks'], ['comment', 'comments'], ['beat', 'beats'], ['playlist', 'playlists'], ['room', 'rooms'], ['battle', 'battles']]); return w.post('/v1/admin/actions', boss, { targetType: type, targetId: some(`SELECT id FROM ${table}`), action: d.of(['remove', 'restore', 'hide']) }); },
    ban: async () => {
      if (d.next() > 0.3) return { status: 0 };
      const u = d.of(people);
      await w.post('/v1/me/confirm', boss, { key: keyOf('test-pass-123') });
      const r = await w.post('/v1/admin/actions', boss, { targetType: 'user', targetId: u.id, action: 'ban' });
      await w.post('/v1/admin/actions', boss, { targetType: 'user', targetId: u.id, action: 'unban' });
      const back = await w.post('/v1/login', null, { handle: u.handle, key: keyOf('test-pass-123') });
      if (back.status === 200) u.token = back.body.token;
      return r;
    },
    quiet: () => w.get('/v1/feed/hot', boss),
    goAway: async () => { if (d.next() > 0.25 || people.length < 5) return { status: 0 }; const u = d.of(people); await w.post('/v1/me/confirm', u, { key: keyOf('test-pass-123') }); const r = await w.del('/v1/me', u); if (r.status === 200) { people.splice(people.indexOf(u), 1); await join(); } return r; },
  };
  const names = Object.keys(acts);
  for (let i = 0; i < steps; i++) {
    const name = d.of(names);
    const r = await acts[name](d.of(all()));
    if ((r?.status >= 200 && r.status < 300) || typeof r === 'string') did[name] = (did[name] || 0) + 1;
    assert.ok(!(r?.status >= 500), `${name} broke: ${JSON.stringify(r?.body)}`);
    w.advance(d.n(40 * 60_000));
    everyStep?.(w, name, i);
  }
  return { w, did, names };
}

test('after weeks of everything, every number is what a recount says', async () => {
  const seen = {};
  const wrong = new Map();
  const known = new Set();
  for (const seed of (process.env.SEEDS || '1,2,3').split(',').map(Number)) {
    known.clear();
    const { did, names } = await live(seed, Number(process.env.STEPS) || 1200, (w, name) => {
      for (const x of wrongCounts(w.env.DB.db)) { const what = `${x.split(' says')[0]}`; if (!known.has(what)) { known.add(what); const k = `${x.split(':')[0]} after ${name}`; wrong.set(k, (wrong.get(k) || 0) + 1); } }
    });
    for (const k of names) seen[k] = (seen[k] || 0) + (did[k] || 0);
  }
  assert.deepEqual(Object.entries(seen).filter(([, n]) => !n).map(([k]) => k), [], 'everything was really done at least once');
  assert.deepEqual([...wrong].map(([k, n]) => `${k} (${n}x)`).sort(), []);
});

test('a hundred people at once, and not one is lost', async () => {
  const w = world();
  const a = await w.user('artist');
  const fans = [];
  for (let i = 0; i < 100; i++) fans.push(await w.user(`fan${i}`, { ip: `192.0.2.${i + 1}` }));
  const id = await w.track(a);
  w.env.DB.far = true; // now the requests really cross each other
  await Promise.all(fans.flatMap((f, i) => [
    w.post(`/v1/tracks/${id}/play`, f), w.post(`/v1/tracks/${id}/play`, f), w.put(`/v1/tracks/${id}/like`, f), w.put(`/v1/tracks/${id}/react/fire`, f),
    i % 2 ? w.del(`/v1/tracks/${id}/like`, f) : w.post(`/v1/tracks/${id}/comments`, f, { body: 'Yes' }), w.put('/v1/users/artist/follow', f),
  ]));
  w.env.DB.far = false;
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
  const t = (await w.get(`/v1/tracks/${id}`, a)).body.track;
  assert.equal(t.plays, 100, 'twice on one day is once');
  assert.equal(t.reactions.fire, 100);
  assert.equal(t.comments, 50);
  assert.equal(w.sql(`SELECT followers_n n FROM users WHERE id = ?`, a.id).n, 100);
  // The hundred was passed in the middle of the crowd, and is still told.
  assert.equal(w.sql(`SELECT body FROM notices WHERE user_id = ? AND kind = 'milestone'`, a.id)?.body, '100');
});

test('every listen counts, for the day it was heard, and for charts only the first of a listener’s day', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('bfan');
  const id = await w.track(a);
  const play = (u, more = {}) => w.post(`/v1/tracks/${id}/play`, u, more).then((r) => r.body);
  const charting = () => w.sql(`SELECT plays_n - boost_plays_n n FROM tracks WHERE id = ?`, id).n;
  assert.deepEqual(await play(b), { counted: true, plays: 1 });
  assert.deepEqual(await play(b), { counted: false, plays: 1 });
  w.advance(2 * 86400_000);
  // Told today of a listen yesterday, without a connection then.
  assert.deepEqual(await play(b, { at: w.now() - 86400_000 }), { counted: true, plays: 2 });
  assert.deepEqual(await play(b, { at: w.now() - 86400_000 }), { counted: false, plays: 2 });
  assert.deepEqual(await play(b), { counted: true, plays: 3 });
  // A clock that is off, or a phone that makes things up, gets today.
  for (const at of [w.now() + 86400_000, w.now() - 30 * 86400_000, 'x', -1]) assert.deepEqual(await play(b, { at }), { counted: false, plays: 3 });
  const s = (await w.get(`/v1/tracks/${id}/stats`, a)).body;
  assert.deepEqual(s.days.slice(-3).map((x) => x.plays), [1, 1, 1]);
  assert.equal(s.listeners, 1);
  assert.equal(s.track.plays, 3);
  // Again: not the same moment told twice, but every listen after it. The artist's own as well.
  w.advance(4_000);
  assert.deepEqual(await play(b), { counted: false, plays: 3 });
  w.advance(20_000);
  assert.deepEqual(await play(b), { counted: true, plays: 4 });
  assert.deepEqual(await play(b), { counted: false, plays: 4 });
  w.advance(20_000);
  assert.deepEqual(await play(b, { source: 'boost' }), { counted: true, plays: 5 });
  assert.deepEqual(await play(a), { counted: true, plays: 6 });
  w.advance(20_000);
  assert.deepEqual(await play(a), { counted: true, plays: 7 });
  assert.equal(charting(), 3);
  const now = (await w.get(`/v1/tracks/${id}/stats`, a)).body;
  assert.deepEqual([now.listeners, now.days.at(-1).plays, now.sources], [1, 5, { organic: 3, again: 2, own: 2 }]);
  const mine = (await w.get('/v1/me/stats?tz=0', a)).body;
  assert.deepEqual([mine.plays, mine.week.plays, mine.months[0].plays + (mine.months[1]?.plays ?? 0), mine.top[0].plays > 0], [7, 7, 7, true]);
  // Ten listens of one's own do nothing for the step that wants listeners.
  assert.equal((await w.get('/v1/career', a)).body.steps.find((x) => x.id === 'tenListens').have, 3);
  for (let i = 0; i < 230; i++) { w.advance(6_000); await play(a); }
  assert.ok(w.sql(`SELECT MAX(n) n FROM replays`).n <= 200);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('a listen on the shared page is a play of its own kind', async () => {
  const w = world({ AUTH_PEPPER: 'x'.repeat(64) });
  const a = await w.user('artist');
  const id = await w.track(a);
  const heard = (ip) => w.call('POST', `/s/${id}/heard`, { headers: ip ? { 'cf-connecting-ip': ip } : {} });
  assert.equal((await heard('1.2.3.4')).status, 404, 'not while the link is closed');
  await w.put(`/v1/tracks/${id}/share`, a, {});
  assert.deepEqual((await heard('1.2.3.4')).body, { counted: true });
  assert.deepEqual((await heard('1.2.3.4')).body, { counted: false }, 'once a day');
  assert.deepEqual((await heard('2001:db8:1:2:aaaa::1')).body, { counted: true });
  assert.deepEqual((await heard('2001:db8:1:2:bbbb::7')).body, { counted: false }, 'the same home');
  assert.deepEqual((await heard(null)).body, { counted: false });
  const s = (await w.get(`/v1/tracks/${id}/stats`, a)).body;
  assert.equal(s.track.plays, 2);
  assert.deepEqual(s.sources, { link: 2 });
  assert.equal(JSON.stringify(w.env.DB.db.prepare('SELECT * FROM plays').all()).includes('1.2.3.4'), false, 'no address is kept');
  assert.equal(w.sql(`SELECT plays_n - boost_plays_n n FROM tracks WHERE id = ?`, id).n, 0, 'nothing for the charts');
  assert.deepEqual((await w.get('/v1/top/songs?when=now', a)).body.places ?? [], []);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
  // The browser runs the page's one script, and only that.
  const page = await w.call('GET', `/s/${id}`);
  const html = new TextDecoder().decode(page.body);
  const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
  const hash = createHash('sha256').update(script).digest('base64');
  assert.ok(page.headers.get('content-security-policy').includes(`script-src 'self' 'sha256-${hash}'`), `put sha256-${hash} into share.js`);
  assert.ok(script.includes('/heard'));
});

test('an upload that breaks off, or is no song, leaves nothing behind', async () => {
  const w = world();
  const a = await w.user('artist');
  const c = (await w.post('/v1/tracks', a, { title: 'Song', durationMs: 60_000 })).body;
  const send = (bytes, size) => w.call('PUT', `/v1/tracks/${c.id}/audio`, { token: a.token, bytes, headers: { 'content-type': 'audio/ogg', ...(size && { 'content-length': String(size) }) } });
  const bad = await send(new Uint8Array(500));
  assert.deepEqual([bad.status, bad.body.error], [415, 'not_opus']);
  w.env.MEDIA.short = 200; // the line went dead after so many bytes
  const cut = await send(oggOpus(3000));
  assert.deepEqual([cut.status, cut.body.error], [400, 'cut_off']);
  w.env.MEDIA.short = 0;
  assert.equal(w.env.MEDIA.objects.size, 0);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM files`).n, 0);
  assert.equal((await w.post(`/v1/tracks/${c.id}/publish`, a)).body.error, 'no_audio');
  assert.equal((await send(oggOpus(3000))).status, 200);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});
