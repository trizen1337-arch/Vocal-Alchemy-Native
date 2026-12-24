import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { interleave } from '../src/feeds.js';
import { chartScore } from '../src/top.js';
import { DAY, HOUR } from '../src/util.js';

test('slot layout: boosts at most 1 in 5, pushes in fresh slots, never fill with boosts', () => {
  const organic = Array.from({ length: 20 }, (_, i) => `o${i}`);
  const slots = interleave(organic, ['p1', 'p2'], ['b1', 'b2', 'b3', 'b4', 'b5', 'b6'], 20);
  const boosts = slots.filter((s) => s.slot === 'boost');
  assert.equal(boosts.length, 4);
  slots.forEach((s, i) => { if (s.slot === 'boost') assert.equal((i + 1) % 5, 0); });
  assert.deepEqual(slots.filter((s) => s.slot === 'push').map((s) => s.id), ['p1', 'p2']);
  // With little organic content, boosts still can't take over.
  const thin = interleave(['o1'], [], ['b1', 'b2', 'b3'], 20);
  assert.ok(thin.filter((s) => s.slot === 'boost').length <= Math.floor(thin.length / 5));
});

test('chart score: a single 10 does not beat steady 8s', () => {
  assert.ok(chartScore(10, 1, 0) < chartScore(80, 10, 0));
});

test('free weekly push: one a week, 24 hours, shows in Hot', async () => {
  const w = world();
  const a = await w.user('artist');
  const b = await w.user('fan');
  const id = await w.track(a);
  const id2 = await w.track(a, 'second');
  assert.equal((await w.call('GET', '/v1/push', { token: a.token })).body.available, true);
  assert.equal((await w.call('POST', `/v1/tracks/${id}/push`, { token: a.token })).status, 201);
  assert.equal((await w.call('POST', `/v1/tracks/${id2}/push`, { token: a.token })).body.error, 'push_used');
  const hot = await w.call('GET', '/v1/feed/hot', { token: b.token });
  assert.ok(hot.body.tracks.some((t) => t.id === id));
  // Next Monday it's back, and the old one doesn't stack.
  w.advance(7 * DAY);
  assert.equal((await w.call('GET', '/v1/push', { token: a.token })).body.available, true);
  assert.equal((await w.call('POST', `/v1/tracks/${id2}/push`, { token: a.token })).status, 201);
});

test('following feed and new feed', async () => {
  const w = world();
  const a = await w.user('artist');
  const c = await w.user('other');
  const b = await w.user('fan');
  await w.track(a, 'followed');
  w.advance(HOUR);
  await w.track(c, 'not followed');
  await w.call('PUT', '/v1/users/artist/follow', { token: b.token });
  const f = await w.call('GET', '/v1/feed/following', { token: b.token });
  assert.deepEqual(f.body.tracks.map((t) => t.title), ['followed']);
  const n = await w.call('GET', '/v1/feed/new', { token: b.token });
  assert.deepEqual(n.body.tracks.map((t) => t.title), ['not followed', 'followed']);
});

test('boosted tracks are labeled and their plays stay out of the charts', async () => {
  const w = world();
  const a = await w.user('artist');
  const listeners = [];
  for (let i = 0; i < 3; i++) listeners.push(await w.user(`fan${i}`));
  const organicIds = [];
  for (let i = 0; i < 4; i++) organicIds.push(await w.track(await w.user(`org${i}`), `organic ${i}`));
  const id = await w.track(a, 'boosted one');
  await w.env.DB.prepare(`INSERT INTO boosts (id, user_id, track_id, purchase_id, starts_at, ends_at) VALUES ('o1', ?, ?, 'p', ?, ?)`)
    .bind(a.id, id, w.now(), w.now() + DAY).run();
  const hot = await w.call('GET', '/v1/feed/hot', { token: listeners[0].token });
  const slot = hot.body.tracks.find((t) => t.id === id);
  assert.equal(slot.slot, 'boost');
  assert.equal(slot.boosted, true);
  assert.equal(hot.body.tracks.indexOf(slot), 4);

  for (const l of listeners) await w.call('POST', `/v1/tracks/${id}/play`, { token: l.token, json: { source: 'boost' } });
  await w.call('POST', `/v1/tracks/${organicIds[0]}/play`, { token: listeners[0].token, json: { source: 'organic' } });
  const ch = await w.call('GET', '/v1/charts', { token: listeners[0].token });
  assert.deepEqual(ch.body.entries.map((e) => e.track.title), ['organic 0']);
});

test('charts count weighted judged ratings for the week', async () => {
  const w = world();
  const good = await w.user('good');
  const ok = await w.user('okay');
  const gid = await w.track(good, 'good song');
  const oid = await w.track(ok, 'ok song');
  const week = (await w.call('GET', '/v1/charts', { token: good.token })).body.week;
  const ins = (track, artist, score, i) => w.env.DB.prepare(
    `INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, week, created_at) VALUES (?, ?, 'j', ?, ?, ?, 1, ?, ?)`,
  ).bind(`j${track}${i}`, `a${track}${i}`, track, artist, score, week, w.now()).run();
  for (let i = 0; i < 6; i++) { await ins(gid, good.id, 9, i); await ins(oid, ok.id, 6, i); }
  w.advance(11 * 60_000); // the chart is worked out every ten minutes
  const ch = await w.call('GET', '/v1/charts', { token: good.token });
  assert.deepEqual(ch.body.entries.map((e) => e.track.title), ['good song', 'ok song']);
  assert.equal(ch.body.entries[0].rank, 1);
});
