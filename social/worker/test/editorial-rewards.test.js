import assert from 'node:assert/strict';
import test from 'node:test';
import { keyOf, world } from './harness.js';
import { wrongCounts } from './counts.js';
import { FakeD1 } from './fakes.js';
import { DAY, HOUR, dayOf } from '../src/util.js';
import { RULES } from '../src/rules.js';

const config = '/v1/admin/editorial-rewards';
const active = { enabled: true, creditsPerAward: 3, dailyUserCap: 6, dailyTotalCap: 12 };
const configure = (w, owner, kind, policy = active) => w.put(`${config}/${kind}`, owner, policy);
const grant = (w, owner, user, key, enabled = true, kind = 'permission') =>
  w.put(`/v1/admin/editorial/${user.handle}`, owner, { kind, key, enabled });
const confirm = (w, user) => w.post('/v1/me/confirm', user, { key: keyOf('test-pass-123') });
const credits = (w, u) => w.sql('SELECT credits FROM users WHERE id = ?', u.id).credits;
const awards = (w) => w.env.DB.db.prepare("SELECT user_id, reason, ref, delta, day FROM credit_ledger WHERE reason IN ('editorial_review', 'editorial_judge') ORDER BY rowid").all();
const payday = (w, u, n) => w.env.DB.db.prepare(
  "INSERT INTO credit_ledger (id,user_id,delta,reason,day,created_at,ref) VALUES (?,?,?,'fixture',?,?,?)",
).run('seed_' + u.id, u.id, n, dayOf(w.now()), w.now(), 'starting_credits');
const mature = async (w, name) => {
  const user = await w.user(name);
  w.env.DB.db.prepare('UPDATE users SET created_at = ? WHERE id = ?').run(w.now() - 10 * DAY, user.id);
  return user;
};

const WORDS = {
  writing: 'The short image of headlights moving through the fog holds the story together',
  delivery: 'You sound guarded in the hook and open up as the second verse starts',
  flow: 'The compressed triplets fall right in the pocket then lose their contrast',
  beat: 'The soft organ drone sits behind your voice until the cymbals come in',
  mix: 'The voice gets buried once the sub enters and could use a little space',
  replay: 'The answering phrase makes the hook worth hearing a second time',
};
const review = {
  kind: 'rap', marks: Object.fromEntries(Object.keys(WORDS).map((part) => [part, 3])), words: WORDS,
  moments: [{ at: 8000, text: 'First entrance after the organ break' }],
  best: 'The doubled sigh is the most expressive detail here',
  fix: 'Keep one empty beat before the last entrance for contrast',
};
const secondReview = {
  ...review,
  words: {
    writing: 'Let the opening question sit unanswered until the final verse',
    delivery: 'The dry spoken aside changes the scale of the performance',
    flow: 'Land the stressed syllables just behind the snare for tension',
    beat: 'The filtered percussion makes the kick in the bridge feel enormous',
    mix: 'Try narrowing the panned handclaps before the arrangement opens',
    replay: 'That unresolved harmony makes the exit feel deliberately abrupt',
  },
  best: 'The end reverses the promise of the introduction',
  fix: 'Give the opening question a longer pause before answering',
};
const thirdReview = {
  ...review,
  words: {
    writing: 'The everyday details make the change of narrator easy to follow',
    delivery: 'The high register works because it arrives only once',
    flow: 'The hard accents at the phrase endings need more room',
    beat: 'The bass changes direction beneath the repeated piano figure',
    mix: 'Keep the close texture of the breath against the distant strings',
    replay: 'The early piano figure takes on a different meaning afterward',
  },
  best: 'The restraint in the backing vocals suits the perspective',
  fix: 'Leave a little space around the abrupt key change',
};
const reviewUrl = (id) => `/v1/team/reviews/${id}`;
async function prepareReview(w, artist, reviewer, id) {
  const bought = await w.post(`/v1/tracks/${id}/review`, artist);
  assert.equal(bought.status, 201);
  const url = reviewUrl(bought.body.running.id);
  assert.equal((await w.post(url + '/take', reviewer)).status, 200);
  return url;
}
async function hearReview(w, reviewer, url) {
  w.advance(30_000);
  assert.ok((await w.post(url + '/ping', reviewer, { positionMs: 30_000 })).body.form);
}

const good = 'Turn the vocals up, the beat covers them';
async function listen(w, judge, trackId) {
  const next = await w.post('/v1/judge/next', judge);
  assert.equal(next.status, 200);
  const a = next.body.assignment;
  assert.ok(a);
  if (trackId) assert.equal(w.sql('SELECT track_id FROM assignments WHERE id = ?', a.id).track_id, trackId);
  w.advance(a.needMs + 1000);
  assert.equal((await w.post(`/v1/judge/${a.id}/ping`, judge, { positionMs: a.needMs + 1000 })).status, 200);
  return `/v1/judge/${a.id}/rate`;
}
const rate = (w, actor, url, comment = good) => w.post(url, actor, { score: 7, comment });

test('policy starts unset, is private, requires fresh owner approval and rejects unsafe limits', async () => {
  const w = world(), owner = await w.user('owner'), member = await w.user('member');
  const initial = { enabled: false, creditsPerAward: null, dailyUserCap: null, dailyTotalCap: null };
  assert.deepEqual((await w.get(config, owner)).body.rewards, { review: initial, judge: initial });
  assert.equal((await w.get(config, owner)).headers.get('cache-control'), 'private, no-store');
  assert.equal((await w.get(config, null)).status, 401);
  assert.equal((await w.post('/v1/admin/roles', owner, { handle: member.handle, role: 'admin' })).status, 200);
  assert.equal((await w.get(config, member)).status, 403);
  assert.equal((await configure(w, member, 'judge')).status, 403);
  for (const b of [
    { enabled: true }, { ...active, enabled: 'false' }, { ...active, creditsPerAward: '3' },
    { ...active, creditsPerAward: 200, dailyUserCap: 200, dailyTotalCap: 200 },
    { ...active, dailyUserCap: 2 }, { ...active, dailyTotalCap: 5 },
  ]) assert.equal((await configure(w, owner, 'review', b)).status, 400);
  w.advance(HOUR);
  assert.equal((await configure(w, owner, 'judge')).body.error, 'confirm_first');
  assert.equal((await confirm(w, owner)).status, 200);
  assert.deepEqual((await configure(w, owner, 'judge')).body.rewards, { review: initial, judge: active });
  assert.equal((await configure(w, owner, 'judge')).status, 200);
  assert.equal((await configure(w, owner, 'judge', { enabled: false })).status, 200);
  assert.deepEqual((await w.get(config, owner)).body.rewards.judge, { ...active, enabled: false });
  assert.equal(w.sql("SELECT COUNT(*) n FROM mod_actions WHERE action = 'editorial_reward_policy'").n, 2);
  assert.equal((await w.get('/v1/admin/log', owner)).body.items.filter((row) => row.action === 'editorial_reward_policy').length, 2);
  assert.ok(!(await w.get('/v1/admin/log', member)).body.items.some((row) => row.action === 'editorial_reward_policy'));
  assert.deepEqual(awards(w), []);
});

test('a valid paid editorial review credits its explicitly appointed reviewer once, in the completion transaction', async () => {
  const w = world(), owner = await w.user('owner'), artist = await mature(w, 'artist'), reviewer = await w.user('reviewer');
  await grant(w, owner, reviewer, 'reviewer');
  await configure(w, owner, 'review', { ...active, creditsPerAward: 5 });
  payday(w, artist, 500);
  payday(w, reviewer, 20);
  const premiumUntil = w.now() + 12 * DAY;
  w.env.DB.db.prepare('UPDATE users SET premium_until = ? WHERE id = ?').run(premiumUntil, reviewer.id);
  const track = await w.track(artist, 'Fog', 30_000);
  const url = await prepareReview(w, artist, reviewer, track);
  assert.equal((await w.post(url, reviewer, review)).body.error, 'not_heard');
  await hearReview(w, reviewer, url);
  assert.equal((await w.post(url, reviewer, { ...review, moments: [] })).body.error, 'no_moment');
  assert.deepEqual(awards(w), []);
  w.env.DB.far = true;
  const results = await Promise.all(Array.from({ length: 5 }, () => w.post(url, reviewer, review)));
  w.env.DB.far = false;
  assert.equal(results.filter((r) => r.status === 201).length, 1);
  assert.ok(results.every((r) => [201, 404, 409].includes(r.status)));
  assert.equal(results.find((r) => r.status === 201).body.editorialBonus, 5);
  assert.deepEqual(Object.values(awards(w)[0]), [reviewer.id, 'editorial_review', track, 5, dayOf(w.now())]);
  assert.equal((await w.post(url, reviewer, review)).status, 404);
  assert.equal(w.sql("SELECT COUNT(*) n FROM mod_actions WHERE action = 'review' AND target_id = ?", track).n, 1);
  assert.equal(w.sql("SELECT COUNT(*) n FROM notices WHERE kind = 'teamreview' AND track_id = ?", track).n, 1);
  assert.equal(credits(w, reviewer), 25);
  assert.equal(credits(w, artist), 500 - RULES.teamReview.credits);
  assert.equal(w.sql('SELECT premium_until FROM users WHERE id = ?', reviewer.id).premium_until, premiumUntil);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('inherited roles, review cooldown, reversals, and recorded conflicts cannot earn a bonus', async () => {
  const w = world(), owner = await w.user('owner'), artist = await mature(w, 'artist'), other = await mature(w, 'other'), reviewer = await mature(w, 'reviewer');
  await configure(w, owner, 'review', { ...active, dailyUserCap: 12, dailyTotalCap: 24 });
  await grant(w, owner, artist, 'reviewer');
  await w.post('/v1/admin/roles', owner, { handle: reviewer.handle, role: 'mod' });
  for (const u of [artist, other, reviewer]) payday(w, u, 1000);
  const one = await w.track(artist, 'One', 30_000), next = await w.track(artist, 'Next', 30_000);
  const send = async (a, e, id, content = review) => {
    const url = await prepareReview(w, a, e, id);
    await hearReview(w, e, url);
    const r = await w.post(url, e, content);
    assert.equal(r.status, 201, JSON.stringify(r.body));
    return r.body.editorialBonus;
  };
  assert.equal(await send(artist, reviewer, one), 0, 'inherited mod access alone');
  assert.equal((await grant(w, owner, reviewer, 'reviewer')).status, 200);
  assert.equal(await send(artist, reviewer, one), 3);
  w.advance(DAY);
  assert.equal(await send(artist, reviewer, one), 0, 'duplicate track');
  assert.equal(await send(artist, reviewer, next, secondReview), 0, 'repeat artist across days');
  const reverse = await w.track(reviewer, 'Reverse', 30_000);
  assert.equal(await send(reviewer, artist, reverse), 0, 'reciprocal award');
  const former = await w.track(other, 'Former collaborator', 30_000);
  w.env.DB.db.prepare('INSERT INTO editorial_collaborators VALUES (?, ?)').run(former, reviewer.id);
  assert.equal(await send(other, reviewer, former, thirdReview), 0);
  assert.equal(awards(w).length, 1);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('the bonus and base credit are single payouts for concurrent judging, with the original judging weight', async () => {
  const w = world(), owner = await w.user('owner'), artist = await mature(w, 'artist'), judge = await w.user('judge'), control = await w.user('control');
  await grant(w, owner, judge, 'judge');
  const id = await w.track(artist, 'Check the mix', 30_000);
  const ordinary = await listen(w, control, id);
  const base = await rate(w, control, ordinary);
  assert.equal(base.body.creditsEarned, 1);
  assert.equal(base.body.editorialBonus, 0);
  assert.equal((await configure(w, owner, 'judge')).status, 200);
  const url = await listen(w, judge, id);
  w.env.DB.far = true;
  const responses = await Promise.all(Array.from({ length: 5 }, () => rate(w, judge, url)));
  w.env.DB.far = false;
  assert.deepEqual(responses.map((r) => r.status).sort(), [200, 409, 409, 409, 409]);
  const paid = responses.find((r) => r.status === 200).body;
  assert.deepEqual([paid.creditsEarned, paid.editorialBonus, paid.credits], [4, 3, 4]);
  assert.equal((await rate(w, judge, url)).status, 409);
  assert.equal(awards(w).length, 1);
  const rows = w.env.DB.db.prepare('SELECT judge_id, weight FROM judgments WHERE track_id = ? ORDER BY rowid').all(id);
  assert.deepEqual(rows.map((r) => r.judge_id), [control.id, judge.id]);
  assert.equal(rows[0].weight, rows[1].weight);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('revoked judging authority at the write preserves the normal reward, and revoked review authority prevents completion', async () => {
  const w = world(), owner = await w.user('owner'), artist = await mature(w, 'artist'), reviewer = await w.user('editor');
  await configure(w, owner, 'judge');
  await configure(w, owner, 'review');
  await grant(w, owner, reviewer, 'judge');
  await grant(w, owner, reviewer, 'reviewer');
  payday(w, artist, 500);
  const id = await w.track(artist, 'Record', 30_000);
  const reviewPath = await prepareReview(w, artist, reviewer, id);
  await hearReview(w, reviewer, reviewPath);
  const batch = w.env.DB.batch.bind(w.env.DB);
  w.env.DB.batch = async (stmts) => {
    if (stmts[0].sql.includes("SET status = 'done', done_at")) {
      w.env.DB.batch = batch;
      assert.equal((await grant(w, owner, reviewer, 'reviewer', false)).status, 200);
    }
    return batch(stmts);
  };
  assert.equal((await w.post(reviewPath, reviewer, review)).status, 409);
  assert.equal((await w.post(reviewPath, reviewer, review)).status, 403);
  const url = await listen(w, reviewer, id);
  w.env.DB.batch = (stmts) => {
    if (stmts[0].sql.includes("SET status = 'rated'")) {
      w.env.DB.db.prepare("UPDATE editorial_assignments SET enabled = 0 WHERE user_id = ? AND key = 'judge'").run(reviewer.id);
    }
    return batch(stmts);
  };
  const r = await rate(w, reviewer, url);
  assert.equal(r.status, 200);
  assert.deepEqual([r.body.creditsEarned, r.body.editorialBonus], [1, 0]);
  assert.deepEqual(awards(w), []);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('per-user and global limits are atomic and use UTC days, and only useful eligible judging earns bonuses', async () => {
  const w = world(), owner = await w.user('owner'), first = await mature(w, 'first'), second = await mature(w, 'second');
  const a = await w.user('judgeone'), b = await w.user('judgetwo');
  for (const u of [a, b]) await grant(w, owner, u, 'judge');
  await configure(w, owner, 'judge', { ...active, dailyUserCap: 3, dailyTotalCap: 3 });
  const one = await w.track(first, 'First', 30_000);
  const p = await listen(w, a, one), q = await listen(w, b, one);
  w.env.DB.far = true;
  const results = await Promise.all([rate(w, a, p), rate(w, b, q)]);
  w.env.DB.far = false;
  assert.deepEqual(results.map((r) => r.body.editorialBonus).sort(), [0, 3]);
  assert.deepEqual(results.map((r) => r.body.creditsEarned).sort(), [1, 4]);
  const winner = results[0].body.editorialBonus ? a : b;
  const two = await w.track(second, 'Second', 30_000);
  assert.equal((await configure(w, owner, 'judge', { ...active, dailyUserCap: 3, dailyTotalCap: 12 })).status, 200);
  const limited = await rate(w, winner, await listen(w, winner, two), 'The hook drags, make it shorter');
  assert.deepEqual([limited.body.creditsEarned, limited.body.editorialBonus], [1, 0]);

  w.advance(DAY);
  const third = await mature(w, 'third');
  const four = await mature(w, 'fourth');
  const fresh = await w.track(third, 'New day', 30_000);
  const valid = await rate(w, winner, await listen(w, winner, fresh), 'Give the last bar a breath, you rush the end of verse two');
  assert.deepEqual([valid.body.creditsEarned, valid.body.editorialBonus], [4, 3]);
  assert.notEqual(awards(w)[0].day, awards(w)[1].day);
  const newTrack = await w.track(four, 'No critique', 30_000);
  const thin = await rate(w, winner, await listen(w, winner, newTrack), 'nice');
  assert.deepEqual([thin.body.creditsEarned, thin.body.editorialBonus], [0, 0]);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('a judging bonus stays in the wallet while the base credit buys the existing return listen', async () => {
  const w = world(), owner = await w.user('owner'), artist = await mature(w, 'artist'), judge = await w.user('judge');
  await grant(w, owner, judge, 'judge');
  await configure(w, owner, 'judge');
  const mine = await w.track(judge, 'In return', 30_000);
  const theirs = await w.track(artist, 'For judging', 30_000);
  assert.equal((await w.put('/v1/judge/for', judge, { trackId: mine })).status, 200);
  const r = await rate(w, judge, await listen(w, judge, theirs));
  assert.equal(r.status, 200);
  assert.deepEqual(r.body.creditsForSong, { trackId: mine, title: 'In return', listens: 1 });
  assert.deepEqual([r.body.creditsEarned, r.body.editorialBonus, r.body.credits], [4, 3, 3]);
  assert.equal(w.sql('SELECT bonus_listens FROM tracks WHERE id = ?', mine).bonus_listens, 1);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('paid-only judging and disabling the policy do not activate an enhancement', async () => {
  const w = world(), owner = await w.user('owner'), artist = await mature(w, 'artist'), other = await mature(w, 'other'), judge = await w.user('judge');
  await grant(w, owner, judge, 'judge');
  await configure(w, owner, 'judge');
  payday(w, artist, 20);
  const paid = await w.track(artist, 'Extra feedback', 30_000);
  assert.equal((await w.post(`/v1/tracks/${paid}/listens`, artist, { count: 1 })).status, 200);
  w.env.DB.db.prepare('UPDATE tracks SET guarantee_until = 0 WHERE id = ?').run(paid);
  const first = await rate(w, judge, await listen(w, judge, paid));
  assert.equal(first.status, 200);
  assert.deepEqual([first.body.creditsEarned, first.body.editorialBonus], [1, 0]);
  assert.equal(w.sql('SELECT feedback_only FROM judgments WHERE track_id = ?', paid).feedback_only, 1);
  const next = await w.track(other, 'Ordinary', 30_000);
  const url = await listen(w, judge, next);
  assert.equal((await configure(w, owner, 'judge', { enabled: false })).status, 200);
  const normal = await rate(w, judge, url, 'The hook drags, make it shorter');
  assert.deepEqual([normal.body.creditsEarned, normal.body.editorialBonus], [1, 0]);
  assert.deepEqual(awards(w), []);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
});

test('the migration keeps existing credit entries, balances and membership and seeds no policy', () => {
  const db = new FakeD1((file, core) => {
    if (!file.startsWith('0041_')) return;
    core.exec(`INSERT INTO users (id,handle,recovery_hash,created_at,credits,premium_until)
      VALUES ('legacy','legacy','test',1,35,86400000);
      INSERT INTO credit_ledger (id,user_id,delta,reason,day,created_at)
      VALUES ('ledger','legacy',35,'judged','2020-01-01',1);`);
  });
  const w = world({ DB: db });
  assert.deepEqual(Object.values(w.sql("SELECT credits,premium_until FROM users WHERE id = 'legacy'")), [35, DAY]);
  assert.deepEqual(Object.values(w.sql("SELECT delta,reason,ref FROM credit_ledger WHERE id = 'ledger'")), [35, 'judged', null]);
  assert.equal(w.sql('SELECT COUNT(*) n FROM editorial_reward_policy').n, 0);
  assert.deepEqual(wrongCounts(db.db), []);
});
