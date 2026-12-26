// What a judge's words are worth: the rules on made-up comments, credits only
// for what helps, and a rank that artists see without a name.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world } from './harness.js';
import { readCritique } from '../src/critique.js';
import { rankOf, earOf, fairness } from '../src/ranks.js';

const lines = (f) => readFileSync(new URL(`comments/${f}.txt`, import.meta.url), 'utf8').split('\n').filter((l) => l && !l.startsWith('#')).map((l) => {
  const [want, text, m] = l.split(' | '), [bars, delivery, impression] = (m ?? '').split(' ').map(Number);
  return { want, text, marks: m ? { bars, delivery, impression } : null };
});
const group = (k) => (k === 'useful' ? 'pays' : k === 'insult' || k === 'hate' ? 'low' : 'no');

test('made-up comments: nearly all as a person sorted them, and hardly ever paid or punished for nothing', () => {
  const all = ['first', 'second', 'third', 'fourth', 'fifth'].flatMap(lines), got = all.map((c) => ({ ...c, got: group(readCritique(c.text, { marks: c.marks }).kind) }));
  const share = (want) => { const x = got.filter((c) => c.want === want); return x.filter((c) => c.got === want).length / x.length; };
  assert.ok(share('pays') > 0.88, `useful ones paid: ${share('pays')}`);
  assert.ok(share('no') > 0.97, `empty ones not paid: ${share('no')}`);
  assert.ok(got.filter((c) => c.want === 'pays' && c.got === 'low').length === 0, 'nothing useful is taken for an insult');
});

test('the same words on another song pay nothing, and neither do words that say the opposite of the marks', () => {
  const said = 'The hook is too long and the vocals are buried under the beat, turn them up';
  assert.equal(readCritique(said).kind, 'useful');
  assert.equal(readCritique('the hook is too long, and the vocals are buried under the beat!! turn them up', { before: [said] }).kind, 'pasted');
  assert.equal(readCritique('Hook is too long. The second verse is where it gets good, start with that', { before: [said] }).kind, 'useful');
  assert.equal(readCritique('Lyrics are incredible, love how the story builds, best verse all week', { marks: { bars: 1, delivery: 2, impression: 2 } }).kind, 'off');
  assert.equal(readCritique('Turn the vocals up. And kill yourself').kind, 'hate');
  assert.equal(readCritique('').kind, 'none');
});

async function rate(w, judge, marks, comment) {
  const a = (await w.post('/v1/judge/next', judge)).body.assignment;
  w.advance(a.needMs + 1000);
  await w.post(`/v1/judge/${a.id}/ping`, judge, { positionMs: a.needMs });
  return (await w.post(`/v1/judge/${a.id}/rate`, judge, { bars: marks, delivery: marks, impression: marks, comment })).body;
}

test('a credit is for words that help; the listen counts either way', async () => {
  const w = world();
  const j = await w.user('judge');
  const ids = [];
  for (let i = 0; i < 5; i++) ids.push(await w.track(await w.user(`artist${i}`), `Song ${i}`));
  const got = [];
  for (const c of ['Turn the vocals up, the snare covers them on the second verse', 'fire bro', '', 'trash, quit rapping', 'turn the vocals up the snare covers them on the second verse!']) got.push(await rate(w, j, 6, c));
  assert.deepEqual(got.map((r) => r.creditsEarned), [1, 0, 0, 0, 0]);
  assert.deepEqual(got.map((r) => r.words.kind), ['useful', 'generic', 'none', 'insult', 'pasted']);
  assert.deepEqual(got.map((r) => r.capReached), [false, false, false, false, false]);
  assert.equal((await w.get('/v1/judge/stats', j)).body.creditsToday, 1);
  for (const id of ids) assert.equal((await w.env.DB.prepare(`SELECT judged_count n FROM tracks WHERE id = ?`).bind(id).first()).n, 1);
});

test('the artist sees the rank and never the name; a rank that moves later changes nothing they saw', async () => {
  const w = world();
  const a = await w.user('artist'), j = await w.user('sharp_judge');
  await w.track(a, 'Mine');
  await w.env.DB.prepare(`UPDATE users SET judgments = 40, judge_rank = 75, calib_count = 3, calib_err_avg = 0.8 WHERE id = ?`).bind(j.id).run();
  for (let i = 0; i < 40; i++) await w.env.DB.prepare(
    `INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, calibration, week, created_at, words, points, mark) VALUES (?, ?, ?, 'x', 'y', 6, 1, 0, 'w', ?, 'useful', 0.9, 1)`,
  ).bind(`j${i}`, `a${i}`, j.id, w.now() - 1000 * (i + 1)).run();
  const r = await rate(w, j, 6, 'The bridge drags, cut it in half and come back to the hook sooner');
  assert.equal(r.rank, 'golden');
  const f = (await w.get('/v1/judge/feedback', a)).body.feedback[0];
  assert.equal(f.rank, 'golden');
  assert.equal(/sharp_judge/.test(JSON.stringify(f)) || JSON.stringify(f).includes(j.id), false);
  await w.env.DB.prepare(`UPDATE users SET judge_rank = 20 WHERE id = ?`).bind(j.id).run();
  assert.equal((await w.get('/v1/judge/feedback', a)).body.feedback[0].rank, 'golden');
  // And nobody else is told: not on the page, not in a list of people.
  for (const at of ['/v1/users/sharp_judge', '/v1/search?q=sharp', '/v1/top/judges']) assert.equal(/golden|judge_rank/.test(JSON.stringify((await w.get(at, a)).body)), false, at);
});

test('someone who waves off every tough comment counts for less', async () => {
  assert.ok(fairness(0, 10) === 1 && fairness(1, 1) > 0.7 && fairness(3, 3) < 0.5 && fairness(20, 20) === 0.2);
  const rankAfter = [];
  for (const waves of [true, false]) {
    const w = world(), artist = await w.user('artist');
    for (let i = 0; i < 6; i++) await w.track(artist, `S${i}`);
    for (let i = 0; i < 6; i++) assert.equal((await rate(w, await w.user(`judge${i}`), 3, `The mix is muddy on number ${i}, cut some bass and turn the vocals up`)).words.kind, 'useful');
    const list = (await w.get('/v1/judge/feedback', artist)).body.feedback;
    assert.equal(list.length, 6);
    for (const f of list.slice(1)) await w.post(`/v1/comments/${f.commentId}/mark`, artist, { helpful: !waves });
    // The last one of each is told it didn't help.
    await w.post(`/v1/comments/${list[0].commentId}/mark`, artist, { helpful: false });
    rankAfter.push((await w.env.DB.prepare(`SELECT mark m FROM judgments WHERE comment_id = ?`).bind(list[0].commentId).first()).m);
  }
  assert.ok(rankAfter[0] > rankAfter[1] && rankAfter[1] < -0.8, `${rankAfter}`);
});

test('ranks: 50 to start with, good words up, insults and pasting down', () => {
  const many = (points, mark, n = 40) => Array.from({ length: n }, () => ({ points, mark }));
  assert.equal(rankOf([]), 50);
  assert.equal(earOf(90, 5), 'new');
  assert.equal(earOf(rankOf(many(0.9, 1), { calib_count: 3, calib_err_avg: 1 }), 40), 'golden');
  assert.equal(earOf(rankOf(many(0, 0)), 40), 'fair');
  assert.equal(earOf(rankOf(many(-1, 0)), 40), 'shaky');
  assert.equal(earOf(rankOf(many(-0.5, 0)), 40), 'shaky');
  assert.ok(rankOf(many(0.7, 0), { calib_count: 3, calib_err_avg: 0.5 }) > rankOf(many(0.7, 0), { calib_count: 3, calib_err_avg: 4 }) + 8);
});
