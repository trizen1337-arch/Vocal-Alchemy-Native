import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { needMs, calibratedWeight } from '../src/judge.js';
import { DAY, HOUR } from '../src/util.js';

/** Accounts old and experienced enough that their ratings count in full. */
async function seasoned(w, handle) {
  const u = await w.user(handle);
  await w.env.DB.prepare(`UPDATE users SET created_at = ?, judgments = 50 WHERE id = ?`).bind(w.now() - 30 * DAY, u.id).run();
  return u;
}

test('listen rule: 60% or 90 seconds, whichever comes first', () => {
  assert.equal(needMs(60_000), 36_000);
  assert.equal(needMs(240_000), 90_000);
});

test('judging is double-blind until the rating is locked in', async () => {
  const w = world();
  const artist = await w.user('artist');
  const judge = await seasoned(w, 'judge');
  const id = await w.track(artist, 'Secret Title', 120_000);
  const n = await w.call('POST', '/v1/judge/next', { token: judge.token });
  const a = n.body.assignment;
  const flat = JSON.stringify(n.body);
  assert.ok(!flat.includes('Secret Title'));
  assert.ok(!flat.includes('artist'));
  assert.ok(!flat.includes(id));
  assert.equal(a.needMs, 72_000);
  // The judge streams through the assignment, not the track.
  assert.equal((await w.call('GET', a.audio, { token: judge.token })).status, 200);
  assert.equal((await w.call('GET', a.audio, { token: artist.token })).status, 404);

  // Too early: the clock hasn't moved, so a claimed position can't count.
  await w.call('POST', `/v1/judge/${a.id}/ping`, { token: judge.token, json: { positionMs: 100_000 } });
  const early = await w.call('POST', `/v1/judge/${a.id}/rate`, { token: judge.token, json: { score: 8 } });
  assert.equal(early.body.error, 'keep_listening');

  w.advance(75_000);
  const p = await w.call('POST', `/v1/judge/${a.id}/ping`, { token: judge.token, json: { positionMs: 74_000 } });
  assert.equal(p.body.ready, true);
  const r = await w.call('POST', `/v1/judge/${a.id}/rate`, { token: judge.token, json: { score: 8, comment: 'Hook is strong, verse two drags a bit' } });
  assert.equal(r.status, 200);
  assert.equal(r.body.revealed.title, 'Secret Title');
  assert.equal(r.body.revealed.artist.handle, 'artist');
  assert.equal(r.body.creditsEarned, 1);

  // The artist sees the comment and the rating, never who wrote it.
  const comments = await w.call('GET', `/v1/tracks/${id}/comments`, { token: artist.token });
  assert.equal(comments.body.comments.length, 1);
  assert.equal(comments.body.comments[0].author, null);
  assert.equal(comments.body.comments[0].judge, true);
  assert.ok(!JSON.stringify(comments.body).includes(judge.id));
  // Other listeners don't see judge comments at all.
  const fan = await w.user('fan');
  assert.equal((await w.call('GET', `/v1/tracks/${id}/comments`, { token: fan.token })).body.comments.length, 0);
  const t = await w.call('GET', `/v1/tracks/${id}`, { token: artist.token });
  assert.equal(t.body.track.judged.count, 1);
  assert.equal(t.body.track.judged.rating, 8);
});

test('asking again returns the same open assignment', async () => {
  const w = world();
  const a1 = await w.user('art1');
  const a2 = await w.user('art2');
  const judge = await seasoned(w, 'judge');
  await w.track(a1);
  await w.track(a2);
  const first = await w.call('POST', '/v1/judge/next', { token: judge.token });
  const second = await w.call('POST', '/v1/judge/next', { token: judge.token });
  assert.equal(first.body.assignment.id, second.body.assignment.id);
});

test('never your own track, never the same artist twice in 30 days', async () => {
  const w = world();
  const artist = await w.user('artist');
  const judge = await seasoned(w, 'judge');
  await w.track(judge);
  await w.track(artist, 'one');
  await w.track(artist, 'two');
  const first = await w.judgeOnce(judge);
  assert.equal(first.result.body.revealed.artist.handle, 'artist');
  assert.equal(await w.judgeOnce(judge), null);
  w.advance(31 * DAY);
  // Bring both back into the two-week window; only the unheard one can come up.
  await w.env.DB.prepare(`UPDATE tracks SET live_at = ? WHERE user_id = ?`).bind(w.now(), artist.id).run();
  const later = await w.judgeOnce(judge);
  assert.notEqual(later.result.body.revealed.title, first.result.body.revealed.title);
  assert.equal(later.result.body.revealed.artist.handle, 'artist');
});

test('new tracks get their guaranteed listens first', async () => {
  const w = world();
  const old = await w.user('old');
  const fresh = await w.user('fresh');
  const oldId = await w.track(old, 'old song');
  await w.env.DB.prepare(`UPDATE tracks SET judged_count = 10 WHERE id = ?`).bind(oldId).run();
  w.advance(HOUR);
  await w.track(fresh, 'new song');
  const judge = await seasoned(w, 'judge');
  const r = await w.judgeOnce(judge);
  assert.equal(r.result.body.revealed.title, 'new song');
});

test('three skips a session, and skips earn nothing', async () => {
  const w = world();
  const judge = await seasoned(w, 'judge');
  for (let i = 0; i < 5; i++) await w.track(await w.user(`artist${i}`));
  for (let i = 0; i < 3; i++) {
    const n = await w.call('POST', '/v1/judge/next', { token: judge.token });
    const s = await w.call('POST', `/v1/judge/${n.body.assignment.id}/skip`, { token: judge.token });
    assert.equal(s.body.skipsLeft, 2 - i);
  }
  const n = await w.call('POST', '/v1/judge/next', { token: judge.token });
  assert.equal((await w.call('POST', `/v1/judge/${n.body.assignment.id}/skip`, { token: judge.token })).status, 429);
  assert.equal((await w.call('GET', '/v1/judge/stats', { token: judge.token })).body.creditsToday, 0);
});

test('credits stop at 30 a day', async () => {
  const w = world();
  const judge = await seasoned(w, 'judge');
  await w.env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES ('x', ?, 29, 'judged', ?, ?)`)
    .bind(judge.id, new Date(w.now()).toISOString().slice(0, 10), w.now()).run();
  await w.track(await w.user('art1'));
  await w.track(await w.user('art2'));
  const r1 = await w.judgeOnce(judge, 7, 'Turn the vocals up, the beat covers them');
  assert.equal(r1.result.body.creditsEarned, 1);
  const r2 = await w.judgeOnce(judge, 6, 'The hook drags, make it shorter');
  assert.equal(r2.result.body.creditsEarned, 0);
  assert.equal(r2.result.body.capReached, true);
});

test('new accounts count for a quarter', async () => {
  const w = world();
  const artist = await w.user('artist');
  const id = await w.track(artist);
  const newbie = await w.user('newbie');
  await w.judgeOnce(newbie, 10);
  const j = await w.env.DB.prepare(`SELECT weight FROM judgments WHERE track_id = ?`).bind(id).first();
  assert.equal(j.weight, 0.25);
});

test('two accounts rating each other high get the pair discount', async () => {
  const w = world();
  const a = await seasoned(w, 'alpha');
  const b = await seasoned(w, 'bravo');
  // Two high ratings each way already on record.
  for (let i = 0; i < 2; i++) {
    for (const [j, art] of [[a, b], [b, a]]) {
      await w.env.DB.prepare(
        `INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, week, created_at) VALUES (?, ?, ?, 't', ?, 9, 1, 'w', ?)`,
      ).bind(`j${i}${j.handle}`, `a${i}${j.handle}`, j.id, art.id, w.now() - DAY).run();
    }
  }
  const id = await w.track(b);
  await w.judgeOnce(a, 9);
  const j = await w.env.DB.prepare(`SELECT weight FROM judgments WHERE track_id = ?`).bind(id).first();
  assert.equal(j.weight, 0.25);
});

test('calibration tracks move a judge\'s weight and stay out of the feeds', async () => {
  const w = world();
  const admin = await w.user('owner');
  const ref = await w.user('reference');
  const calId = await w.track(ref, 'known');
  assert.equal((await w.call('POST', '/v1/admin/calibration', { token: admin.token, json: { trackId: calId, score: 8 } })).status, 200);
  assert.equal((await w.call('GET', '/v1/feed/new', { token: admin.token })).body.tracks.length, 0);
  const judge = await seasoned(w, 'judge');
  w.randoms(0.01); // the calibration slot comes up
  const r = await w.judgeOnce(judge, 1); // far from the known 8
  assert.equal(r.result.status, 200);
  const u = await w.env.DB.prepare(`SELECT judge_weight, calib_count FROM users WHERE id = ?`).bind(judge.id).first();
  assert.equal(u.calib_count, 1);
  assert.equal(u.judge_weight, calibratedWeight(7));
  assert.ok(u.judge_weight < 0.3);
  // Calibration ratings never count toward the track.
  const t = await w.env.DB.prepare(`SELECT judged_count FROM tracks WHERE id = ?`).bind(calId).first();
  assert.equal(t.judged_count, 0);
});

test('a judge comment removed after a report lowers that judge\'s weight', async () => {
  const w = world();
  const admin = await w.user('owner');
  const artist = await w.user('artist');
  const id = await w.track(artist);
  const judge = await seasoned(w, 'judge');
  await w.judgeOnce(judge, 2, 'this is trash and so are you');
  const c = await w.env.DB.prepare(`SELECT id FROM comments WHERE track_id = ?`).bind(id).first();
  await w.call('POST', '/v1/reports', { token: artist.token, json: { targetType: 'comment', targetId: c.id, reason: 'harassment' } });
  await w.call('POST', '/v1/admin/actions', { token: admin.token, json: { action: 'remove', targetType: 'comment', targetId: c.id } });
  const u = await w.env.DB.prepare(`SELECT penalty FROM users WHERE id = ?`).bind(judge.id).first();
  assert.equal(u.penalty, 0.8);
});

test('credits buy extra judged listens', async () => {
  const w = world();
  const artist = await seasoned(w, 'artist');
  const id = await w.track(artist);
  await w.env.DB.prepare(`UPDATE users SET credits = 3 WHERE id = ?`).bind(artist.id).run();
  assert.equal((await w.call('POST', `/v1/tracks/${id}/listens`, { token: artist.token, json: { count: 5 } })).status, 402);
  const r = await w.call('POST', `/v1/tracks/${id}/listens`, { token: artist.token, json: { count: 3 } });
  assert.equal(r.body.credits, 0);
  assert.equal(r.body.bonusListens, 3);
  // Past its guarantee, a bonus listen is used up by each judging.
  await w.env.DB.prepare(`UPDATE tracks SET judged_count = 10, live_at = 0 WHERE id = ?`).bind(id).run();
  await w.judgeOnce(await seasoned(w, 'judge'));
  assert.equal((await w.env.DB.prepare(`SELECT bonus_listens FROM tracks WHERE id = ?`).bind(id).first()).bonus_listens, 2);
});
