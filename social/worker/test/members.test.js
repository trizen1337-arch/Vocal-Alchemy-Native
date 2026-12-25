import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { wrongCounts } from './counts.js';
import { oggOpus } from './fakes.js';

const HOUR = 3600_000;
const DAY = 24 * HOUR;
const rich = (w, u, n) => w.env.DB.db.exec(`UPDATE users SET credits = ${n} WHERE id = '${u.id}'; INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES ('test${u.id}${n}', '${u.id}', ${n} - (SELECT COALESCE(SUM(delta), 0) FROM credit_ledger WHERE user_id = '${u.id}'), 'test', 'd', 0)`);
const credits = (w, u) => w.sql(`SELECT credits c FROM users WHERE id = ?`, u.id).c;
const paid = (w, u, reason) => w.sql(`SELECT COALESCE(SUM(delta), 0) n FROM credit_ledger WHERE user_id = ? AND reason = ?`, u.id, reason).n;
const fine = (w) => assert.deepEqual(wrongCounts(w.env.DB.db), []);

test('three free sends to Hot a week for members, one for everyone, and older apps just see that one is left', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  const songs = [];
  for (let i = 0; i < 6; i++) songs.push(await w.track(a, `song ${i}`));
  const send = (i, more) => w.post(`/v1/tracks/${songs[i]}/push`, a, more);
  assert.deepEqual([(await w.get('/v1/push', a)).body].map((d) => [d.available, d.freeLeft, d.freeEach, d.memberEach])[0], [true, 1, 1, 3]);
  assert.equal((await send(0)).status, 201);
  assert.equal((await send(1)).body.error, 'push_used');
  assert.equal((await w.get('/v1/push', a)).body.available, false);
  // Becoming a member in the middle of the week brings the other two.
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 30 })).status, 200);
  assert.deepEqual([(await w.get('/v1/push', a)).body].map((d) => [d.available, d.freeLeft, d.freeEach])[0], [true, 2, 3]);
  assert.equal((await send(1)).status, 201);
  assert.equal((await send(1)).body.error, 'already_pushed');
  assert.equal((await send(2)).status, 201);
  assert.equal((await send(3)).body.error, 'push_used');
  const desk = (await w.get('/v1/push', a)).body;
  assert.deepEqual([desk.available, desk.freeLeft, desk.running.length], [false, 0, 3]);
  const hot = (await w.get('/v1/feed/hot', boss)).body.tracks.filter((t) => t.slot === 'push').map((t) => t.title).sort();
  assert.deepEqual(hot, ['song 0', 'song 1', 'song 2']);
  // Credits still buy more, as for everyone.
  rich(w, a, 40);
  assert.equal((await send(3, { with: 'credits' })).status, 201);
  // Six requests at once on Monday are three sends.
  w.advance(7 * DAY);
  w.env.DB.far = true;
  const r = await Promise.all(songs.map((_, i) => send(i)));
  assert.equal(r.filter((x) => x.status === 201).length, 3);
  w.env.DB.far = false;
  // Over: back to one.
  w.advance(30 * DAY);
  assert.equal((await w.get('/v1/push', a)).body.freeEach, 1);
  fine(w);
});

test('a week of membership for credits: once per press, never without the credits, not forever ahead', async () => {
  const w = world();
  await w.user('boss');
  const a = await w.user('artist');
  const m = async () => (await w.get('/v1/membership', a)).body.membership;
  assert.deepEqual([(await m())].map((x) => [x.member, x.until, x.how, x.week.credits, x.week.days, x.week.open])[0], [false, null, null, 120, 7, true]);
  assert.equal((await w.post('/v1/membership', a, { with: 'credits' })).body.error, 'not_enough_credits');
  rich(w, a, 290);
  w.env.DB.far = true;
  const r = await Promise.all(Array.from({ length: 5 }, () => w.post('/v1/membership', a, { with: 'credits' })));
  w.env.DB.far = false;
  assert.deepEqual(r.map((x) => x.status).sort(), [201, 201, 402, 402, 402]);
  assert.equal(credits(w, a), 50);
  const now = await m();
  assert.deepEqual([now.member, now.until, now.how], [true, w.now() + 14 * DAY, 'credits']);
  const me = (await w.get('/v1/me', a)).body.user;
  assert.deepEqual([me.premium, me.memberUntil, me.storageLimit], [true, w.now() + 14 * DAY, 5 * 1024 ** 3]);
  rich(w, a, 5000);
  let n = 0;
  while ((await w.post('/v1/membership', a, { with: 'credits' })).status === 201) n++;
  assert.equal(n, 7, 'up to 60 days ahead');
  assert.equal((await m()).week.open, false);
  assert.equal(credits(w, a), 5000 - 7 * 120);
  fine(w);
  w.advance(64 * DAY);
  assert.equal((await m()).member, false);
  assert.equal((await w.get('/v1/me', a)).body.user.memberUntil, null);
});

test('members: double for checking in, more uploads a day, and what is stored stays when it ends', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  const b = await w.user('other');
  await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 3 });
  assert.deepEqual((await w.get('/v1/career', a)).body.checkin.days, [2, 2, 2, 4, 4, 4, 10]);
  assert.deepEqual((await w.get('/v1/career', b)).body.checkin.days, [1, 1, 1, 2, 2, 2, 5]);
  assert.deepEqual([(await w.post('/v1/career/checkin', a)).body.paid, (await w.post('/v1/career/checkin', b)).body.paid], [2, 1]);
  for (let i = 0; i < 12; i++) await w.track(a, `s${i}`);
  const used = (await w.get('/v1/me', a)).body.user.storageUsed;
  w.env.DB.db.exec(`UPDATE usage SET bytes = ${2 * 1024 ** 3} WHERE who = '${a.id}'`);
  w.advance(4 * DAY);
  const more = (await w.post('/v1/tracks', a, { title: 'one more', durationMs: 60_000 })).body.id;
  assert.equal((await w.call('PUT', `/v1/tracks/${more}/audio`, { token: a.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } })).body.error, 'storage_full', 'no room for more');
  assert.equal((await w.get(`/v1/users/artist/tracks`, b)).body.tracks.length, 12, 'and nothing is gone');
  assert.ok(used > 0);
});

test('the owner gives and ends membership; nobody else does', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  assert.equal((await w.post('/v1/admin/membership', a, { handle: 'artist', days: 30 })).status, 403);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 9999 })).status, 400);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 30 })).status, 200);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 30 })).body.until, w.now() + 60 * DAY);
  assert.deepEqual((await w.get('/v1/activity', a)).body.items.map((n) => [n.kind, n.body]), [['member', '30']]);
  assert.equal((await w.get('/v1/membership', a)).body.membership.how, 'gift');
  assert.equal((await w.get('/v1/admin/stats', boss)).body.members, 1);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 0 })).body.until, null);
  assert.equal((await w.get('/v1/membership', a)).body.membership.member, false);
  // Needs the password again after a while, like everything that matters.
  w.advance(HOUR);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 1 })).body.error, 'confirm_first');
});

test('contests pay credits: the places what the contest says, everyone judged a little, once', async () => {
  const w = world();
  const boss = await w.user('boss');
  const artists = [];
  for (let i = 0; i < 4; i++) artists.push(await w.user(`artist${i}`));
  const make = (more) => w.post('/v1/admin/contests', boss, { title: 'Week 1', startsAt: w.now(), endsAt: w.now() + 7 * DAY, beatCleared: true, ...more });
  for (const bad of [[5, 10], [1, 1, 1, 1], ['x'], [-1], [2000], 'lots']) assert.equal((await make({ credits: bad })).body.error, 'bad_credits', JSON.stringify(bad));
  const usual = (await make()).body.id;
  assert.deepEqual((await w.get(`/v1/contests/${usual}`, boss)).body.contest.credits, [100, 60, 30]);
  const id = (await make({ credits: [250, 50] })).body.id;
  assert.equal((await w.patch(`/v1/admin/contests/${id}`, boss, { title: 'Week one' })).body.contest.credits.join(), '250,50');
  w.advance(60_000);
  const songs = [];
  for (const [i, a] of artists.entries()) { const t = await w.track(a, `entry ${i}`); songs.push(t); await w.post(`/v1/contests/${id}/enter`, a, { trackId: t }); }
  // Judged but for the last one.
  for (const i of [0, 1, 2]) for (let k = 0; k < 3; k++) {
    w.env.DB.db.prepare(`INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, week, created_at) VALUES (?, ?, 'j', ?, ?, ?, 1, 'w', ?)`).run(`j${i}${k}`, `a${i}${k}`, songs[i], artists[i].id, 9 - i, w.now());
  }
  w.advance(8 * DAY);
  w.env.DB.far = true;
  await Promise.all([w.get('/v1/pulse', artists[0]), w.get('/v1/pulse', artists[1]), w.get('/v1/pulse', artists[2])]);
  w.env.DB.far = false;
  w.advance(HOUR);
  await w.get('/v1/pulse', artists[0]);
  assert.deepEqual(artists.map((a) => paid(w, a, 'contest')), [250, 50, 0, 0]);
  assert.deepEqual(artists.map((a) => paid(w, a, 'contest_entry')), [5, 5, 5, 0]);
  assert.equal(credits(w, artists[0]), 255);
  // Settled once more, by whatever went wrong: still the same.
  w.env.DB.db.exec(`UPDATE contests SET settled_at = NULL; DELETE FROM cache`);
  w.advance(HOUR);
  await w.get('/v1/pulse', artists[0]);
  assert.equal(credits(w, artists[0]), 255);
  assert.deepEqual(w.env.DB.db.prepare(`SELECT name FROM pragma_table_info('credit_ledger') WHERE name = 'ref'`).all().length, 1);
  assert.equal(w.sql(`SELECT credits c FROM users WHERE id = ?`, artists[0].id).c, w.sql(`SELECT SUM(delta) n FROM credit_ledger WHERE user_id = ?`, artists[0].id).n);
});

test('a producer gets something for every artist on a beat, once each', async () => {
  const w = world();
  await w.user('boss');
  const prod = await w.user('producer');
  const a = await w.user('one');
  const b = await w.user('two');
  const beat = (await w.post('/v1/beats', prod, { title: 'Porch', durationMs: 60_000, rightsOk: true })).body.id;
  await w.call('PUT', `/v1/beats/${beat}/audio`, { token: prod.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } });
  await w.post(`/v1/beats/${beat}/publish`, prod);
  for (const [u, n] of [[a, 3], [b, 1], [prod, 1]]) for (let i = 0; i < n; i++) await w.track(u, `on it ${i}`, 90_000, { beatId: beat });
  assert.equal(paid(w, prod, 'beat_used'), 4);
  fine(w);
});

test('battles pay the winner, up to three a day', async () => {
  const w = world();
  await w.user('boss');
  const a = await w.user('alpha');
  const t = w.now();
  for (let i = 0; i < 5; i++) {
    const b = await w.user(`rival${i}`);
    w.env.DB.db.prepare(`INSERT INTO battles (id, by_id, to_id, by_track, to_track, status, created_at, answer_by, answered_at, voting_ends) VALUES (?, ?, ?, ?, ?, 'voting', ?, ?, ?, ?)`).run(`w_${i}`, a.id, b.id, `ta${i}`, `tb${i}`, t, t, t, t + 1000);
    for (let k = 0; k < 3; k++) w.env.DB.db.prepare(`INSERT INTO battle_votes (battle_id, user_id, side, weight, created_at) VALUES (?, ?, 'by', 1, ?)`).run(`w_${i}`, `v${k}`, t);
  }
  w.advance(HOUR);
  for (let i = 0; i < 3; i++) { await w.get('/v1/pulse', a); w.advance(10 * 60_000); }
  assert.equal(w.sql(`SELECT COUNT(*) n FROM battles WHERE status = 'done'`).n, 5);
  assert.equal(paid(w, a, 'battle'), 15);
  assert.equal(w.sql(`SELECT crowns c FROM users WHERE id = ?`, a.id).c, 15, 'crowns have no limit');
  assert.equal(credits(w, a), 15);
});

test('membership goes with the account', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 30 });
  assert.equal((await w.del('/v1/me', a)).status, 200);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM memberships`).n, 0);
  assert.equal((await w.get('/v1/admin/stats', boss)).body.members, 0);
});
