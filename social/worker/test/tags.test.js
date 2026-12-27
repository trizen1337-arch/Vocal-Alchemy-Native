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
  // Judged first: a yes takes that back and puts them on it.
  const j = await w.user('jay');
  await w.judgeOnce(j);
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['jay'] });
  assert.deepEqual(handles((await w.post(`/v1/tracks/${id}/feat`, j)).body.track.feats), ['jay']);
  assert.deepEqual((await w.get(`/v1/tracks/${id}`, a)).body.track.judged.count, 0);
  // Gone with the song, and with the account.
  await w.del(`/v1/tracks/${id}`, a);
  assert.deepEqual((await w.get('/v1/tags', j)).body.asks, []);
});

test('who judged a song and says yes to being on it: their marks and words come off, what they earned stays, and the artist is told nothing', async () => {
  const w = world(), WORDS = 'The hook is strong but the second verse drags, cut it by four bars and bring the vocal up';
  const a = await w.user('artist'), j = await w.user('jay'), k = await w.user('kay'), never = await w.user('nina');
  const id = await w.track(a, 'Ours'), other = await w.track(a, 'Another');
  // Both on the one song; [score] of the first will go.
  const judge = async (u, score, words) => { await w.env.DB.db.exec(`UPDATE tracks SET status = 'draft' WHERE id = '${other}'`); const r = await w.judgeOnce(u, score, words); await w.env.DB.db.exec(`UPDATE tracks SET status = 'live' WHERE id = '${other}'`); return r.result.body; };
  const kay = await judge(k, 9, 'Drums hit hard and the flow on verse one is clean, but the mix buries the ad-libs, lift them');
  const jay = await judge(j, 3, WORDS);
  assert.equal(jay.creditsEarned, 1);
  const words = (await w.get(`/v1/tracks/${id}/comments`, a)).body.comments.find((c) => c.body === WORDS);
  await w.post(`/v1/comments/${words.id}/mark`, a, { helpful: true });
  const artist = async () => ({
    judged: (await w.get(`/v1/tracks/${id}`, a)).body.track.judged, feedback: (await w.get('/v1/judge/feedback', a)).body.feedback.map((f) => f.score), comments: (await w.get(`/v1/tracks/${id}/comments`, a)).body.comments.length,
    marks: (await w.get(`/v1/tracks/${id}/stats`, a)).body.judged.count,
  });
  const theirs = async () => { const s = (await w.get('/v1/judge/stats', j)).body, c = (await w.get('/v1/career', j)).body; return { credits: s.credits, judgments: s.judgments, today: s.today, respect: s.respect, rank: s.rank, exact: w.sql('SELECT judge_rank r FROM users WHERE id = ?', j.id).r, week: JSON.stringify(c).match(/"id":"judge"[^}]*/g) }; };
  const had = await artist(), earned = await theirs();
  assert.ok(earned.week?.length && earned.today === 1 && earned.respect === 1 && earned.credits >= 1, JSON.stringify(earned));
  assert.deepEqual([had.judged.count, had.feedback, had.comments, had.marks], [2, [3, 9], 2, 2]);

  // One who judged and one who never did are asked, and both say yes.
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['jay', 'nina'] });
  assert.doesNotMatch(JSON.stringify((await w.get(`/v1/tracks/${id}`, a)).body.track.asked), /judged/i);
  await w.advance(60_000);
  const said = [await w.post(`/v1/tracks/${id}/feat`, j), await w.post(`/v1/tracks/${id}/feat`, never)];
  assert.deepEqual(said.map((r) => r.status), [200, 200]);
  assert.deepEqual(handles((await w.get(`/v1/tracks/${id}`, a)).body.track.feats).sort(), ['jay', 'nina']);

  // Off the song, and counted anew from who is left.
  const has = await artist();
  assert.deepEqual([has.judged.count, has.judged.rating, has.feedback, has.comments, has.marks], [1, 9, [9], 1, 1]);
  assert.deepEqual(w.sql('SELECT rate_sw sw, rate_w w FROM tracks WHERE id = ?', id), w.sql('SELECT SUM(score * weight) sw, SUM(weight) w FROM judgments WHERE track_id = ?', id));
  assert.equal(w.sql('SELECT COUNT(*) n FROM judgments WHERE judge_id = ? AND (track_id = ? OR artist_id = ?)', j.id, id, a.id).n, 0);
  assert.equal(w.sql('SELECT COUNT(*) n FROM comments WHERE body = ?', WORDS).n, 0);
  // What they earned is theirs.
  assert.deepEqual(await theirs(), earned);

  // The artist reads the same about both, and nothing of what was said, wherever they look.
  const items = (await w.get('/v1/activity', a)).body.items, yes = items.filter((i) => i.kind === 'feat_yes');
  const shape = (i) => ({ ...i, id: 0, at: 0, who: 0 });
  assert.equal(yes.length, 2); assert.deepEqual(shape(yes[0]), shape(yes[1]));
  assert.deepEqual(items.map((i) => i.kind).filter((x) => x !== 'friend_joined').sort(), ['feat_yes', 'feat_yes', 'judged']);
  const line = items.find((i) => i.kind === 'judged'); assert.match(line.body, /^Drums hit hard/); assert.equal(line.more, 0); assert.ok(line.at < yes[1].at, 'nor does it light up again');
  for (const path of ['/v1/activity', '/v1/judge/feedback', `/v1/tracks/${id}`, `/v1/tracks/${id}/comments`, `/v1/tracks/${id}/stats`, '/v1/pulse?detail=1']) assert.ok(!JSON.stringify((await w.get(path, a)).body).includes('second verse drags'), path);

  // Leaving it again is no way to be served it, and paid for it, a second time.
  await w.del(`/v1/tracks/${id}/feat`, j);
  w.env.DB.db.exec(`UPDATE tracks SET status = 'draft' WHERE id = '${other}'`);
  await w.advance(40 * 86_400_000);
  assert.equal((await w.post('/v1/judge/next', j)).body.assignment, null);
  // The last one gone: no score, and no line about it either.
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['nina', 'kay'] }); await w.post(`/v1/tracks/${id}/feat`, k);
  assert.deepEqual([(await artist()).judged.count, (await artist()).judged.rating], [0, null]);
  assert.ok(!(await w.get('/v1/activity', a)).body.items.some((i) => i.kind === 'judged'));
  assert.ok(kay.credits > 0);
});

test('who is asked onto a song hears it wherever the song is shown, and nobody else does', async () => {
  const w = world(), a = await w.user('artist'), b = await w.user('bee'), c = await w.user('cee');
  const id = await w.track(a, 'Ours', 60_000, { feats: ['bee', 'cee'] });
  const inFeed = async (u) => (await w.get('/v1/feed/new', u)).body.tracks.find((t) => t.id === id);
  assert.equal((await inFeed(b)).asksYou, true); assert.equal((await inFeed(b)).asked, undefined);
  const own = await inFeed(a); assert.equal(own.asksYou, undefined); assert.equal(own.asked, undefined);
  await w.post(`/v1/tracks/${id}/feat`, c);
  assert.equal((await inFeed(c)).asksYou, undefined); assert.equal((await inFeed(b)).asksYou, true);
});

test('a judge of a paid session who says yes to being on the song is missing from the session again, so another is found', async () => {
  const w = world(), a = await w.user('artist'), j = await w.user('jay'), k = await w.user('kay'), id = await w.track(a, 'Ours');
  w.env.DB.db.exec(`UPDATE tracks SET guarantee_until = 0 WHERE id = '${id}'`);
  w.env.DB.db.exec(`INSERT INTO hearings (id, user_id, track_id, wants, each, status, created_at, due_at) VALUES ('hg_1', '${a.id}', '${id}', 10, 10, 'open', ${w.now()}, ${w.now() + 72 * 3_600_000})`);
  await w.judgeOnce(j, 3); await w.judgeOnce(k, 9);
  const seen = async () => { const d = (await w.get(`/v1/tracks/${id}`, a)).body.track.judged; return [d.count, d.feedbackOnly, d.rating, (await w.get(`/v1/tracks/${id}/session`, a)).body.running.heard]; };
  assert.deepEqual(await seen(), [2, 2, null, 2]);
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['jay'] }); assert.equal((await w.post(`/v1/tracks/${id}/feat`, j)).status, 200);
  assert.deepEqual(await seen(), [1, 1, null, 1]);
});

test('who has the song open to judge it and says yes can\'t rate it any more', async () => {
  const w = world(), a = await w.user('artist'), j = await w.user('jay'), id = await w.track(a, 'Ours');
  const open = (await w.post('/v1/judge/next', j)).body.assignment;
  await w.patch(`/v1/tracks/${id}`, a, { feats: ['jay'] }); assert.equal((await w.post(`/v1/tracks/${id}/feat`, j)).status, 200);
  w.advance(open.needMs + 1000);
  assert.equal((await w.post(`/v1/judge/${open.id}/rate`, j, { score: 10 })).body.error, 'assignment_closed');
  assert.equal((await w.post('/v1/judge/next', j)).body.assignment, null);
  assert.equal((await w.get(`/v1/tracks/${id}`, a)).body.track.judged.count, 0);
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
  const best = (await hot())[0].id;
  await w.post('/v1/admin/feature', boss, { trackId: best });
  assert.equal((await hot()).findIndex((t) => t.id === best), 0);
  await w.post('/v1/admin/feature', boss, { trackId: old, on: false });
  assert.ok(!(await hot()).some((t) => t.id === old));
});
