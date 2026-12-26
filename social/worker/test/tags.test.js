// Who is on a song: asked, a yes, a no, names of people who aren't here, and
// what somebody changes long after it went up.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { RULES } from '../src/rules.js';
import { featuredTurn } from '../src/feeds.js';

const handles = (l) => l.map((p) => p.handle);
const lines = async (w, u) => (await w.get('/v1/activity', u)).body.items.filter((i) => i.kind.startsWith('feat')).map((i) => i.kind);

test('anyone can be asked onto a song, and only their yes puts it on their page', async () => {
  const w = world();
  const a = await w.user('artist'), b = await w.user('bee'), c = await w.user('cee');
  const id = await w.track(a, 'Ours', 60_000, { feats: ['@Bee', 'cee', 'artist'], guests: ['Big  Uncle', '@not_here', 'big uncle'] });
  const mine = (await w.get(`/v1/tracks/${id}`, a)).body.track;
  assert.deepEqual([handles(mine.asked), mine.feats, mine.guests], [['bee', 'cee'], [], ['Big Uncle', 'not_here']]);
  // Who isn't in on it sees no names that nobody said yes for.
  const d = await w.user('dee'), seen = (await w.get(`/v1/tracks/${id}`, d)).body.track;
  assert.deepEqual([seen.asked, seen.asksYou, seen.feats, seen.guests], [undefined, undefined, [], ['Big Uncle', 'not_here']]);
  assert.deepEqual((await w.get('/v1/tags', b)).body.asks.map((x) => x.track.id), [id]);
  assert.equal((await w.post(`/v1/tracks/${id}/feat`, d)).body.error, 'no_ask');

  assert.deepEqual(handles((await w.post(`/v1/tracks/${id}/feat`, b)).body.track.feats), ['bee']);
  assert.equal((await w.get('/v1/users/bee/tracks', d)).body.tracks.length, 1);
  assert.deepEqual([await lines(w, a), await lines(w, b), (await w.get('/v1/tags', b)).body.asks], [['feat_yes'], ['feat'], []]);
  // A no: gone from the list, not told, and not asked again for a while.
  await w.del(`/v1/tracks/${id}/feat`, c);
  assert.deepEqual([(await w.get('/v1/tags', c)).body.asks, await lines(w, c), await lines(w, a)], [[], [], ['feat_yes']]);
  assert.equal((await w.patch(`/v1/tracks/${id}`, a, { feats: ['bee', 'cee'] })).body.error, 'said_no');
  w.advance(RULES.tagAgainDays * 24 * 3_600_000 + 1);
  assert.deepEqual(handles((await w.patch(`/v1/tracks/${id}`, a, { feats: ['bee', 'cee'] })).body.track.asked), ['cee']);
});

test('a song that is up can be changed: somebody joins later and takes the place of their name', async () => {
  const w = world();
  const a = await w.user('artist'), b = await w.user('bee');
  const id = await w.track(a, 'Old one', 60_000, { feats: ['bee'], guests: ['Kay', 'Zed'] });
  await w.post(`/v1/tracks/${id}/feat`, b);
  const kay = await w.user('kay');
  const t = (await w.patch(`/v1/tracks/${id}`, a, { feats: ['bee', 'kay'], guests: ['Zed'] })).body.track;
  assert.deepEqual([handles(t.feats), handles(t.asked), t.guests], [['bee'], ['kay'], ['Zed']]);
  assert.deepEqual(await lines(w, kay), ['feat_ask']);
  assert.deepEqual(handles((await w.post(`/v1/tracks/${id}/feat`, kay)).body.track.feats), ['bee', 'kay']);
  // Taken off by the one whose song it is, asked or on it; other edits leave everyone where they are.
  assert.deepEqual(handles((await w.patch(`/v1/tracks/${id}`, a, { title: 'New name' })).body.track.feats), ['bee', 'kay']);
  const zed = await w.user('zed');
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['kay', 'zed'], guests: [] });
  const after = (await w.patch(`/v1/tracks/${id}`, a, { feats: ['kay'] })).body.track;
  assert.deepEqual([handles(after.feats), after.asked, after.guests], [['kay'], [], []]);
  assert.deepEqual([(await w.get('/v1/tags', zed)).body.asks, await lines(w, zed)], [[], []]);
  assert.equal((await w.get('/v1/users/bee/tracks', a)).body.tracks.length, 0);
});

test('limits: ten on a song, so many asked at once, and never across a block', async () => {
  const w = world();
  const a = await w.user('artist'), b = await w.user('bee');
  const long = Array.from({ length: 10 }, (_, i) => `Name ${i}`);
  assert.equal((await w.post('/v1/tracks', a, { title: 'x', durationMs: 60_000, guests: long })).body.error, 'too_many_feats');
  assert.equal((await w.post('/v1/tracks', a, { title: 'x', durationMs: 60_000, feats: ['bee'], guests: long.slice(1) })).body.error, 'too_many_feats');
  assert.equal((await w.post('/v1/tracks', a, { title: 'x', durationMs: 60_000, guests: ['  '] })).status, 400);
  const id = await w.track(a, 'x', 60_000, { feats: ['bee'] });
  await w.put('/v1/users/artist/block', b);
  assert.deepEqual((await w.get('/v1/tags', b)).body.asks, []);
  assert.equal((await w.patch(`/v1/tracks/${id}`, a, { feats: ['bee'] })).body.error, 'no_user');
  assert.equal((await w.post(`/v1/tracks/${id}/feat`, b)).status, 404);
  // Judged first: then they can't be on it.
  const j = await w.user('jay');
  await w.judgeOnce(j);
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['jay'] });
  assert.equal((await w.post(`/v1/tracks/${id}/feat`, j)).body.error, 'you_judged');
  // Gone with the song, and with the account.
  await w.del(`/v1/tracks/${id}`, a);
  assert.deepEqual((await w.get('/v1/tags', j)).body.asks, []);
});

test('a featured song goes into Hot at once, and comes back after longer and longer breaks', async () => {
  const H = 3_600_000, g = RULES.featuredHot;
  // Day by day, by the rule itself: 36 hours, then 72, 108, 180, 288 …
  const starts = [];
  for (let h = 0, last = null; h < 24 * 60; h++) { const s = featuredTurn(0, h * H); if (s !== null && s !== last) { starts.push(s / H); last = s; } }
  assert.deepEqual(starts, [0, 36, 108, 216, 396, 684, 1152]);
  assert.deepEqual([featuredTurn(5, 4), featuredTurn(0, g.hours * H - 1), featuredTurn(0, g.hours * H)], [null, 0, null]);

  const w = world();
  const boss = await w.user('boss'), a = await w.user('artist');
  const old = await w.track(a, 'Old gem');
  w.advance(20 * 24 * H); // too old for Hot by itself
  for (let i = 0; i < 6; i++) await w.track(a, `new ${i}`);
  const hot = async () => (await w.get('/v1/feed/hot', a)).body.tracks;
  assert.ok(!(await hot()).some((t) => t.id === old));
  await w.post('/v1/admin/feature', boss, { trackId: old });
  // Right away, on the fourth place, with the word Featured and not "Pushed".
  const now = await hot();
  assert.deepEqual([now[3].id, now[3].slot, now[3].featured, now.length], [old, 'organic', true, 7]);
  w.advance(25 * H);
  assert.ok(!(await hot()).some((t) => t.id === old));
  w.advance(12 * H);
  assert.equal((await hot())[3].id, old);
  // One that stands high by itself isn't moved down for being picked.
  const best = now[0].id;
  await w.post('/v1/admin/feature', boss, { trackId: best });
  assert.equal((await hot()).findIndex((t) => t.id === best), 0);
  await w.post('/v1/admin/feature', boss, { trackId: old, on: false });
  assert.ok(!(await hot()).some((t) => t.id === old));
});
