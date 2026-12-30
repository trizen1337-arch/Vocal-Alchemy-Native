import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { wrongCounts } from './counts.js';

const HOUR = 3600_000;
const DAY = 24 * HOUR;
const fine = (w) => assert.deepEqual(wrongCounts(w.env.DB.db), []);
const rich = (w, u, n) => w.env.DB.db.exec(`UPDATE users SET credits = ${n} WHERE id = '${u.id}'; INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES ('t${u.id}${n}${w.now()}', '${u.id}', ${n} - (SELECT COALESCE(SUM(delta), 0) FROM credit_ledger WHERE user_id = '${u.id}'), 'test', 'd', 0)`);
const credits = (w, u) => w.sql(`SELECT credits c FROM users WHERE id = ?`, u.id).c;

test('Deivox Radio: what the team picked, the same for everyone, and it moves with the clock', async () => {
  const w = world();
  const boss = await w.user('boss');
  const [a, b, mod] = [await w.user('artist'), await w.user('fan'), await w.user('modone')];
  await w.post('/v1/admin/roles', boss, { handle: 'modone', role: 'mod' });
  const radio = async (u) => (await w.get('/v1/radio', u)).body;
  assert.deepEqual([(await radio(b)).line, (await radio(b)).team, (await radio(mod)).team], [[], false, true]);
  const songs = [];
  for (let i = 0; i < 6; i++) songs.push(await w.track(a, `s${i}`, 60_000));
  assert.equal((await w.put(`/v1/radio/${songs[0]}`, b, {})).body.error, 'team_only');
  assert.equal((await w.get('/v1/radio/picks', b)).body.error, 'team_only');
  assert.equal((await w.put(`/v1/radio/${songs[0]}`, mod, { note: 'That second verse' })).status, 201);
  assert.equal((await w.put(`/v1/radio/${songs[0]}`, mod, { note: 'That whole second verse' })).status, 200);
  for (let i = 1; i < 4; i++) await w.put(`/v1/radio/${songs[i]}`, boss, {});
  assert.equal((await w.post('/v1/admin/feature', boss, { trackId: songs[4] })).status, 200);
  assert.equal((await w.put('/v1/radio/t_nothing', mod, {})).status, 404);
  const one = await radio(b);
  assert.deepEqual(one.line.map((t) => t.title).sort(), ['s0', 's1', 's2', 's3']);
  assert.ok(one.line.every((t) => t.slot === 'radio' && !t.boosted));
  assert.deepEqual([one.picks[songs[0]].note, one.picks[songs[0]].by.handle, one.picks[songs[4]]], ['That whole second verse', 'modone', undefined]);
  assert.deepEqual((await radio(a)).line.map((t) => t.id), one.line.map((t) => t.id));
  w.advance(60_000);
  assert.deepEqual((await radio(b)).line.map((t) => t.id), [...one.line.slice(1), one.line[0]].map((t) => t.id));
  const news = (await w.get('/v1/activity', a)).body.items;
  assert.equal(news.filter((n) => n.kind === 'radio').length, 4);
  // Plays from it are plays, but nobody climbs a chart by being picked.
  const plays = await w.post(`/v1/tracks/${songs[0]}/play`, b, { source: 'radio' });
  assert.equal(plays.status, 200);
  assert.deepEqual((({ plays_n, boost_plays_n }) => [plays_n, boost_plays_n])(w.sql(`SELECT * FROM tracks WHERE id = ?`, songs[0])), [1, 1]);
  assert.equal((await w.get('/v1/top/songs', b)).body.items?.length ?? 0, 0);
  // Taken off, hidden, deleted or blocked: gone from it.
  assert.equal((await w.del(`/v1/radio/${songs[1]}`, mod)).status, 200);
  await w.post('/v1/admin/actions', boss, { action: 'hide', targetType: 'track', targetId: songs[2] });
  await w.del(`/v1/tracks/${songs[3]}`, a);
  w.advance(10 * 60_000);
  assert.deepEqual((await radio(b)).line.map((t) => t.title).sort(), ['s0']);
  assert.deepEqual((await w.get('/v1/radio/picks', mod)).body.picks.map((p) => p.track.title), ['s0']);
  await w.put('/v1/users/artist/block', b);
  assert.deepEqual((await radio(b)).line, []);
  assert.deepEqual((await w.get('/v1/admin/log', mod)).body.items.map((x) => x.action).filter((x) => /radio/.test(x)), ['unradio', 'radio', 'radio', 'radio', 'radio']);
  fine(w);
});

/** A town where [n] people have judged something lately. */
async function judges(n) {
  const w = world();
  await w.user('boss');
  const old = await w.user('older');
  await w.track(old, 'Warm up', 60_000);
  const list = [];
  for (let i = 0; i < n; i++) { const j = await w.user(`judge${i}`); list.push(j); assert.ok(await w.judgeOnce(j, 6)); }
  const a = await w.user('artist');
  const id = await w.track(a, 'Hear me', 60_000);
  return { w, list, a, id };
}

test('a judge session: only as big as there are judges, and paid once however often it is pressed', async () => {
  const { w, a, id, list } = await judges(11);
  const s = (await w.get(`/v1/tracks/${id}/session`, a)).body;
  assert.deepEqual([s.hours, s.judgesAround, s.running, s.sizes], [72, 11, null, [{ judges: 10, credits: 100, open: true }, { judges: 25, credits: 225, open: false }, { judges: 50, credits: 400, open: false }]]);
  assert.equal((await w.post(`/v1/tracks/${id}/session`, a, { judges: 10 })).body.error, 'not_enough_credits');
  rich(w, a, 250);
  assert.equal((await w.post(`/v1/tracks/${id}/session`, a, { judges: 25 })).body.error, 'few_judges');
  assert.equal((await w.post(`/v1/tracks/${id}/session`, a, { judges: 11 })).status, 400);
  assert.equal((await w.post(`/v1/tracks/${id}/session`, list[0], { judges: 10 })).status, 404);
  w.env.DB.far = true;
  const r = await Promise.all([1, 2, 3, 4].map(() => w.post(`/v1/tracks/${id}/session`, a, { judges: 10 })));
  w.env.DB.far = false;
  assert.deepEqual(r.map((x) => x.body.error ?? 'ok').sort(), ['ok', 'session_on', 'session_on', 'session_on']);
  assert.equal(credits(w, a), 150);
  assert.deepEqual((await w.get(`/v1/tracks/${id}/session`, a)).body.running, { judges: 10, heard: 0, endsAt: w.now() + 72 * HOUR, status: 'open', back: 0 });
  fine(w);
});

test('a judge session keeps its word: full, or credits back for every judge that is missing', async () => {
  const { w, a, id, list } = await judges(11);
  rich(w, a, 100);
  await w.post(`/v1/tracks/${id}/session`, a, { judges: 10 });
  // Its judges come on top of nothing else: extra listens stay for later.
  w.env.DB.db.exec(`UPDATE tracks SET bonus_listens = 5, guarantee_until = 0 WHERE id = '${id}'`);
  const heard = async (j) => { const r = await w.judgeOnce(j, 9, 'fire'); return r?.result.body.revealed.trackId === id; };
  let n = 0;
  for (const j of list.slice(0, 7)) n += await heard(j);
  assert.equal(n, 7);
  assert.equal(w.sql(`SELECT bonus_listens b FROM tracks WHERE id = ?`, id).b, 5);
  // The judges aren't told that it was paid for.
  const next = (await w.post('/v1/judge/next', list[8])).body.assignment;
  assert.ok(!/session|hearing|paid/i.test(JSON.stringify(next)));
  w.advance(73 * HOUR);
  await w.get('/v1/pulse', a);
  assert.equal(credits(w, a), 30);
  const s = (await w.get(`/v1/tracks/${id}/session`, a)).body;
  assert.deepEqual([s.running, s.last.status, s.last.heard, s.last.back], [null, 'short', 7, 30]);
  assert.deepEqual((await w.get('/v1/activity', a)).body.items.filter((x) => x.kind === 'session').map((x) => x.body), ['7|10|30']);
  w.advance(4 * 60_000);
  await w.get('/v1/pulse', a);
  assert.equal(credits(w, a), 30, 'once');
  fine(w);
});

test('a full session ends by itself, a deleted song gives the rest back, and free first listens still get their turn', async () => {
  const { w, a, id, list } = await judges(11);
  rich(w, a, 100);
  w.env.DB.db.exec(`UPDATE tracks SET guarantee_until = 0`);
  await w.post(`/v1/tracks/${id}/session`, a, { judges: 10 });
  const b = await w.user('newbie');
  const fresh = await w.track(b, 'First one', 60_000);
  // No paid session can jump the line ahead of a new artist.
  assert.equal((await w.judgeOnce(list[0], 5)).result.body.revealed.trackId, fresh);
  w.env.DB.db.exec(`UPDATE tracks SET guarantee_until = 0 WHERE id = '${fresh}'`);
  for (const j of list.slice(1)) assert.equal((await w.judgeOnce(j, 8)).result.body.revealed.trackId, id);
  assert.deepEqual(Object.values(w.sql('SELECT judged_count, feedback_n, rate_w FROM tracks WHERE id = ?', id)), [10, 10, 0]);
  assert.equal(w.sql(`SELECT got g FROM hearings`).g, 10);
  w.advance(4 * 60_000);
  await w.get('/v1/pulse', a);
  assert.deepEqual([w.sql(`SELECT status s FROM hearings`).s, credits(w, a)], ['full', 0]);
  const two = await w.track(a, 'Second', 60_000);
  rich(w, a, 100);
  w.advance(31 * DAY);
  for (const j of list) await w.judgeOnce(j, 5);
  const three = await w.track(a, 'Third', 60_000);
  const r = await w.post(`/v1/tracks/${three}/session`, a, { judges: 10 });
  assert.equal(r.body.error, 'few_judges', 'they all had this artist just now');
  w.advance(31 * DAY);
  w.env.DB.db.exec(`UPDATE judgments SET created_at = ${w.now()}`);
  assert.equal((await w.post(`/v1/tracks/${three}/session`, a, { judges: 10 })).status, 201);
  await w.del(`/v1/tracks/${three}`, a);
  w.advance(4 * 60_000);
  await w.get('/v1/pulse', a);
  assert.equal(credits(w, a) >= 100, true);
  assert.ok(two);
});

test('a day in Hot for credits is a boost: marked, one in five, no chart, and not sold when it wouldn’t show', async () => {
  const w = world();
  await w.user('boss');
  const a = await w.user('artist');
  const b = await w.user('fan');
  const id = await w.track(a, 'Mine');
  rich(w, a, 40);
  for (let i = 0; i < 3; i++) await w.track(b, `o${i}`);
  assert.equal((await w.post(`/v1/tracks/${id}/push`, a, { with: 'credits' })).body.error, 'hot_small');
  assert.equal(credits(w, a), 40);
  await w.track(b, 'o3');
  w.advance(5 * 60_000);
  assert.equal((await w.post(`/v1/tracks/${id}/push`, a, { with: 'credits' })).status, 201);
  const hot = (await w.get('/v1/feed/hot', b)).body.tracks;
  assert.deepEqual([hot.length, hot[4].id, hot[4].slot, hot[4].boosted], [5, id, 'boost', true]);
  // Were the others gone, it would keep its own place.
  for (const t of hot.slice(0, 2)) await w.del(`/v1/tracks/${t.id}`, b);
  w.advance(5 * 60_000);
  assert.deepEqual((await w.get('/v1/feed/hot', b)).body.tracks.map((t) => t.id).includes(id), true);
  fine(w);
});
