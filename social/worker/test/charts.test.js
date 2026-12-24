import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus, jpeg } from './fakes.js';

const DAY = 24 * 3600_000;

/** [n] ratings of [score] on a song, as if judged right now. */
async function rated(w, id, n, score) {
  const { user_id: artist } = w.sql(`SELECT user_id FROM tracks WHERE id = ?`, id);
  const { weekOf } = await import('../src/util.js');
  for (let i = 0; i < n; i++) {
    const key = `${id}${i}${w.now()}`;
    w.env.DB.db.prepare(`INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, week, created_at) VALUES (?, ?, 'x', ?, ?, ?, 1, ?, ?)`)
      .run(`j${key}`, `a${key}`, id, artist, score, weekOf(w.now()), w.now());
  }
  w.env.DB.db.prepare(`UPDATE tracks SET rate_sw = rate_sw + ?, rate_w = rate_w + ? WHERE id = ?`).run(n * score, n, id);
}

test('songs, artists and rookies: this week, last week with arrows, all time, and crowns on Monday', async () => {
  const w = world();
  const old = await w.user('veteran');
  w.advance(35 * DAY); // Monday again, five weeks on
  Object.assign(old, (await w.post('/v1/login', null, { handle: 'veteran', key: (await import('./harness.js')).keyOf('test-pass-123') })).body);
  w._admin.token = old.token;
  const [a, b, c] = [await w.user('aaa'), await w.user('bbb'), await w.user('ccc')];
  const [ta, tb, tc] = [await w.track(a, 'A'), await w.track(b, 'B'), await w.track(old, 'C')];
  await rated(w, ta, 5, 9); await rated(w, tb, 5, 7); await rated(w, tc, 5, 8);
  const top = async (kind, when = 'now', u = c) => (await w.get(`/v1/top/${kind}?when=${when}`, u)).body;
  const songs = await top('songs');
  assert.deepEqual(songs.entries.map((e) => [e.rank, e.track.title, e.move]), [[1, 'A', null], [2, 'C', null], [3, 'B', null]]);
  assert.deepEqual((await top('rookies')).entries.map((e) => e.artist.handle), ['aaa', 'bbb']);
  assert.deepEqual((await top('artists')).entries.map((e) => e.artist.handle), ['aaa', 'veteran', 'bbb']);
  assert.equal((await w.get(`/v1/tracks/${ta}`, c)).body.track.rank, 1);
  assert.equal((await w.get('/v1/top/hats', c)).status, 404);

  w.advance(7 * DAY);
  await rated(w, tb, 8, 10); await rated(w, ta, 3, 8);
  const now = await top('songs');
  assert.deepEqual(now.entries.map((e) => [e.track.title, e.move]), [['B', 2], ['A', -1]]);
  assert.deepEqual((await top('songs', 'last')).entries.map((e) => e.track.title), ['A', 'C', 'B']);
  assert.equal((await top('songs', 'all')).entries.length, 3);
  await w.get('/v1/pulse', a);
  assert.deepEqual([a, old, b].map((u) => w.sql(`SELECT crowns c FROM users WHERE handle = ?`, u.handle).c), [5, 3, 2]);
  w.advance(DAY);
  await w.get('/v1/pulse', a);
  assert.equal(w.sql(`SELECT crowns c FROM users WHERE handle = 'aaa'`).c, 5); // paid once
  // Someone you blocked isn't in your chart, and the places stay honest.
  await w.put('/v1/users/bbb/block', a);
  assert.deepEqual((await top('songs', 'now', a)).entries.map((e) => e.rank), [2]);
});

test('Crew Clash: the crew’s best five and its battle wins; the whole crew is crowned', async () => {
  const w = world();
  const a = await w.user('aaa');
  const a2 = await w.user('aa2');
  const b = await w.user('bbb');
  await w.post('/v1/crews', a, { name: 'Unity', slug: 'unity' });
  await w.post('/v1/crews/join', a2, { code: (await w.get('/v1/crews/unity', a)).body.crew.inviteCode });
  await w.post('/v1/crews', b, { name: 'Solo', slug: 'solo' });
  await rated(w, await w.track(a, 'x'), 5, 8);
  await rated(w, await w.track(a2, 'y'), 5, 8);
  await rated(w, await w.track(b, 'z'), 5, 9);
  w.advance(11 * 60_000); // charts are worked out every ten minutes
  const t = (await w.get('/v1/top/crews', a)).body.entries;
  assert.deepEqual(t.map((e) => e.crew.slug), ['unity', 'solo']);
  const crew = (await w.get('/v1/crews/unity', b)).body.crew;
  assert.deepEqual([crew.rank, crew.power > 0, crew.hottest.handle.startsWith('aa')], [1, true, true]);
  w.advance(7 * DAY);
  await w.get('/v1/pulse', a);
  assert.deepEqual(['aaa', 'aa2', 'bbb'].map((h) => w.sql(`SELECT COALESCE(SUM(delta), 0) c FROM crown_ledger l JOIN users u ON u.id = l.user_id WHERE u.handle = ? AND reason = 'clash'`, h).c), [5, 5, 0]);
  assert.equal((await w.get('/v1/crews/unity', a)).body.crew.clashesWon, 1);
});

test('contests: entered while posting, a banner, results that stay, crowns for three', async () => {
  const w = world();
  const boss = await w.user('boss');
  const people = [];
  for (const h of ['aaa', 'bbb', 'ccc', 'ddd']) people.push(await w.user(h));
  const { id } = (await w.post('/v1/admin/contests', boss, { title: 'Week 1', prize: 'Bragging rights', startsAt: w.now(), endsAt: w.now() + 7 * DAY, beatCleared: true, beatTitle: 'Dusty', bpm: 90 })).body;
  assert.equal((await w.get(`/v1/contests/${id}/beat`, boss)).status, 404); // no beat up yet
  await w.call('PUT', `/v1/admin/contests/${id}/beat`, { token: boss.token, bytes: oggOpus(500), headers: { 'content-type': 'audio/ogg' } });
  await w.call('PUT', `/v1/admin/contests/${id}/banner`, { token: boss.token, bytes: jpeg() });
  const songs = [];
  for (const p of people) songs.push(await w.track(p, `${p.handle} entry`, 60_000, { contestId: id }));
  const second = await w.track(people[0], 'another', 60_000, { contestId: id });
  assert.equal((await w.get(`/v1/tracks/${second}`, boss)).body.track.contestId, null); // one each
  for (let i = 0; i < 4; i++) await rated(w, songs[i], 4, 9 - i);
  const c = (await w.get(`/v1/contests/${id}`, people[1])).body;
  assert.deepEqual([c.contest.entries, c.contest.beatTitle, c.contest.bpm, !!c.contest.banner, c.yours], [4, 'Dusty', 90, true, songs[1]]);
  assert.deepEqual(c.entries.map((e) => e.track.artist.handle), ['aaa', 'bbb', 'ccc', 'ddd']);
  w.advance(8 * DAY);
  await rated(w, songs[3], 20, 10); // too late to matter
  await w.get('/v1/pulse', boss);
  assert.deepEqual(people.map((p) => w.sql(`SELECT COALESCE(SUM(delta), 0) c FROM crown_ledger l JOIN users u ON u.id = l.user_id WHERE u.handle = ? AND reason = 'contest'`, p.handle).c), [10, 6, 3, 0]);
  assert.deepEqual((await w.get(`/v1/contests/${id}`, boss)).body.entries.map((e) => e.track.artist.handle), ['aaa', 'bbb', 'ccc', 'ddd']);
  assert.equal((await w.get('/v1/users/aaa', boss)).body.user.contestWins, 1);
  assert.equal((await w.patch(`/v1/admin/contests/${id}`, boss, { title: 'changed' })).body.error, 'contest_closed');
  assert.equal((await w.get('/v1/contests?past=1', boss)).body.contests.length, 1);
});

test('career: firsts paid once, a week of tasks, a streak that breaks, and a friend who posts', async () => {
  const w = world();
  const a = await w.user('aaa');
  const step = async (id) => (await w.get('/v1/career', a)).body.steps.find((s) => s.id === id);
  assert.deepEqual([(await step('song')).have, (await step('song')).need], [0, 1]);
  assert.equal((await w.post('/v1/career/claim', a, { step: 'song' })).body.error, 'not_done');
  await w.track(a);
  assert.equal((await w.post('/v1/career/claim', a, { step: 'song' })).body.paid, 3);
  assert.equal((await w.post('/v1/career/claim', a, { step: 'song' })).body.error, 'already_claimed');
  assert.equal((await w.post('/v1/career/claim', a, { step: 'friend:me' })).body.error, 'bad_step');
  assert.equal((await w.post('/v1/career/claim', a, { step: 'week' })).body.error, 'not_done');
  // Seven days in a row, and the seventh pays most.
  const paid = [];
  for (let i = 0; i < 7; i++) { paid.push((await w.post('/v1/career/checkin', a)).body.paid); w.advance(DAY); }
  assert.deepEqual(paid, [1, 1, 1, 2, 2, 2, 5]);
  assert.equal((await w.get('/v1/career', a)).body.checkin.streak, 7);
  w.advance(DAY);
  assert.equal((await w.get('/v1/career', a)).body.checkin.streak, 0);
  assert.equal((await w.post('/v1/career/checkin', a)).body.streak, 1);
  assert.equal((await w.post('/v1/career/checkin', a)).body.error, 'already_checked_in');
  const before = (await w.get('/v1/career', a)).body.credits;
  const friend = await w.user('friend');
  assert.equal((await w.get('/v1/career', a)).body.credits, before); // joining alone pays nothing
  await w.track(friend);
  await w.track(friend, 'second');
  assert.equal((await w.get('/v1/career', a)).body.credits, before + 5);
  assert.equal((await w.get('/v1/career', a)).body.friends.posted, 1);
});
