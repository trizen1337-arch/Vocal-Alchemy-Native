import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

async function hear(w, judge) {
  const a = (await w.post('/v1/judge/next', judge)).body.assignment;
  if (!a) return null;
  w.advance(a.needMs + 1000);
  await w.post(`/v1/judge/${a.id}/ping`, judge, { positionMs: a.needMs });
  return a;
}

test('bars, delivery and impression make the score, and the artist reads them without a name', async () => {
  const w = world();
  const a = await w.user('artist');
  const j = await w.user('critic99');
  const id = await w.track(a, 'Mine', 180_000, { lyrics: 'words' });
  const n = await hear(w, j);
  assert.equal(n.lyrics, 'words');
  assert.equal(JSON.stringify(n).includes(id), false);
  assert.equal((await w.post(`/v1/judge/${n.id}/rate`, j, { bars: 11, delivery: 5, impression: 5 })).status, 400);
  const r = (await w.post(`/v1/judge/${n.id}/rate`, j, { bars: 9, delivery: 8, impression: 8, comment: 'Tighten the second verse' })).body;
  assert.equal(r.revealed.artist.handle, 'artist');
  assert.equal(r.revealed.track.id, id);
  const f = (await w.get('/v1/judge/feedback', a)).body.feedback[0];
  assert.deepEqual([f.bars, f.delivery, f.impression, f.score, f.mark], [9, 8, 8, 8.3, 0]);
  assert.equal(JSON.stringify(f).includes('critic99') || JSON.stringify(f).includes(j.id), false);
  assert.equal((await w.get('/v1/judge/feedback', j)).body.feedback.length, 0);
  const c = (await w.get(`/v1/tracks/${id}/comments`, a)).body.comments[0];
  assert.deepEqual([c.judge, c.author, c.bars], [true, null, 9]);
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.judged.rating, 8.3);
  const line = (await w.get('/v1/activity', a)).body.items.find((x) => x.kind === 'judged');
  assert.equal(line.who, null);
});

test('helpful pays the judge a credit and respect, once; generic pays nothing', async () => {
  const w = world();
  const a = await w.user('artist');
  const j = await w.user('judge');
  const k = await w.user('judge2');
  await w.track(a);
  for (const who of [j, k]) {
    const n = await hear(w, who);
    await w.post(`/v1/judge/${n.id}/rate`, who, { bars: 7, delivery: 7, impression: 7, comment: who === j ? 'The hook comes in late, bring it up' : 'nice one' });
  }
  const list = (await w.get('/v1/judge/feedback?fresh=1', a)).body.feedback;
  assert.equal(list.length, 2);
  const [good, bad] = [list.find((x) => x.body.startsWith('The hook')), list.find((x) => x.body === 'nice one')];
  assert.equal((await w.post(`/v1/comments/${good.commentId}/mark`, j, { helpful: true })).status, 404);
  assert.equal((await w.post(`/v1/comments/${good.commentId}/mark`, a, { helpful: true })).body.mark, 1);
  assert.equal((await w.post(`/v1/comments/${good.commentId}/mark`, a, { helpful: false })).body.mark, 1); // said is said
  assert.equal((await w.post(`/v1/comments/${bad.commentId}/mark`, a, { helpful: false })).body.mark, -1);
  assert.deepEqual([(await w.get('/v1/judge/stats', j)).body.respect, (await w.get('/v1/judge/stats', j)).body.credits], [1, 2]);
  assert.deepEqual([(await w.get('/v1/judge/stats', k)).body.respect, (await w.get('/v1/judge/stats', k)).body.credits], [0, 0]);
  assert.equal((await w.get('/v1/judge/stats', a)).body.unread, 0);
  assert.ok((await w.get('/v1/activity', j)).body.items.some((x) => x.kind === 'helpful'));
  const top = (await w.get('/v1/top/judges', a)).body.entries;
  assert.deepEqual(top.map((e) => e.artist.handle), ['judge']); // the generic one came out at nothing
});

test('judge for judge: with a song picked, each rating buys it a listen instead', async () => {
  const w = world();
  const a = await w.user('artist');
  const j = await w.user('judge');
  await w.track(a);
  const mine = await w.track(j, 'my song');
  assert.equal((await w.put('/v1/judge/for', a, { trackId: mine })).status, 404);
  assert.equal((await w.put('/v1/judge/for', j, { trackId: mine })).body.judgeFor.id, mine);
  const n = await hear(w, j);
  const r = (await w.post(`/v1/judge/${n.id}/rate`, j, { bars: 7, delivery: 6, impression: 8, comment: 'Turn the vocals up on the second verse' })).body;
  assert.deepEqual([r.creditsForSong.title, r.creditsForSong.listens, r.credits], ['my song', 1, 0]);
  assert.equal((await w.get(`/v1/tracks/${mine}`, j)).body.track.judged.bonusLeft, 1);
  assert.equal((await w.get('/v1/judge/stats', j)).body.judgeFor.id, mine);
});

test('artists who judged today are heard first', async () => {
  const w = world();
  const lazy = await w.user('lazy');
  const keen = await w.user('keen');
  const j = await w.user('judge');
  await w.track(lazy, 'lazy song');
  w.advance(3600_000);
  await w.track(keen, 'keen song');
  const n = await hear(w, keen);
  await w.post(`/v1/judge/${n.id}/rate`, keen, { bars: 5, delivery: 5, impression: 5 });
  w.randoms(0.9, 0); // not a calibration track, then the front of the line
  const got = await hear(w, j);
  assert.equal((await w.post(`/v1/judge/${got.id}/rate`, j, { bars: 5, delivery: 5, impression: 5 })).body.revealed.title, 'keen song');
});

test('nobody judges a song they are on, and a serious complaint reaches the review queue', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  const b = await w.user('guest');
  await w.mutual(a, b);
  await w.track(a, 'ours', 180_000, { feats: ['guest'] });
  // Neither while they are asked, nor once they said yes.
  assert.equal((await w.post('/v1/judge/next', b)).body.assignment, null);
  const [ask] = (await w.get('/v1/tags', b)).body.asks;
  assert.equal((await w.post(`/v1/tracks/${ask.track.id}/feat`, b)).status, 200);
  assert.equal((await w.post('/v1/judge/next', b)).body.assignment, null);
  const n = (await w.post('/v1/judge/next', boss)).body.assignment;
  await w.post(`/v1/judge/${n.id}/skip`, boss, { why: 'stolen' });
  const q = (await w.get('/v1/admin/reports', boss)).body.items;
  assert.deepEqual([q[0].targetType, q[0].reasons[0], q[0].ownerHandle], ['track', 'copyright', 'artist']);
});
