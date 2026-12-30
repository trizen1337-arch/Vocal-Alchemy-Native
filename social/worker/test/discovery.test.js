import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DatabaseSync } from 'node:sqlite';
import { readdirSync, readFileSync } from 'node:fs';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';
import { DAY, HOUR, weekOf } from '../src/util.js';
import { ranking } from '../src/top.js';
import { settleContests } from '../src/contests.js';

async function discover(w, viewer) {
  const r = await w.get('/v1/discover', viewer);
  assert.equal(r.status, 200);
  return r.body;
}

test('the team introduces artists for a week, with a note, one song at a time', async () => {
  const w = world();
  const owner = await w.user('owner');
  const artist = await w.user('artist');
  const other = await w.user('other');
  const fan = await w.user('listener');
  const one = await w.track(artist, 'First');
  const two = await w.track(artist, 'Second');
  const more = await w.track(other);
  const mine = await w.track(owner);
  const pick = (trackId, on = true, by = owner, note = 'Listen for the harmonies') =>
    w.post('/v1/admin/spotlight', by, { trackId, note, on });
  assert.equal((await pick(one, true, fan)).status, 403);
  assert.equal((await pick(mine)).status, 403);
  assert.equal((await pick(one, true, owner, '  ')).status, 400);
  assert.equal((await pick(one)).status, 200);
  const item = (await w.get(`/v1/team/track/${one}`, owner)).body.item;
  assert.equal(item.canSpotlight, true);
  assert.deepEqual(item.spotlight, { note: 'Listen for the harmonies', endsAt: w.now() + 7 * DAY });
  assert.equal((await pick(two)).status, 200);
  await pick(one, false);
  const show = async () => (await discover(w, fan)).spotlights.map((x) => x.track.id);
  assert.deepEqual(await show(), [two]);
  assert.deepEqual((await discover(w, artist)).spotlights, []);
  await pick(more);
  const before = await show();
  assert.equal(before.length, 2);
  w.advance(HOUR);
  assert.deepEqual(await show(), before.reverse());
  await w.put('/v1/users/listener/block', artist);
  assert.deepEqual(await show(), [more]);
  await pick(more, false);
  assert.deepEqual(await show(), []);
  await pick(more);
  w.advance(7 * DAY);
  assert.deepEqual(await show(), []);
  w.env.DB.db.prepare('INSERT INTO track_feats VALUES (?, ?, ?)').run(more, owner.id, w.now());
  assert.equal((await pick(more)).status, 403);
});

test('first listens shares space between artists and rechecks safety on cache hits', async () => {
  const w = world();
  const fan = await w.user('listener');
  const a = await w.user('first');
  const b = await w.user('second');
  await w.track(fan);
  await w.track(a);
  await w.track(a);
  const only = await w.track(b);
  const list = async () => (await discover(w, fan)).firstListen.map((x) => x.id);
  assert.equal((await list()).length, 2);
  assert.ok((await list()).includes(only));
  await w.put('/v1/users/first/block', fan);
  assert.deepEqual(await list(), [only]);
  await w.post(`/v1/tracks/${only}/play`, fan);
  assert.deepEqual(await list(), []);
  w.advance(31 * DAY);
  assert.deepEqual((await discover(w, b)).firstListen, []);
});

test('finishes and return listeners lift new voices without counting paid reach, repeat taps or self plays', async () => {
  const w = world();
  const viewer = await w.user('viewer');
  const a = await w.user('rising');
  const id = await w.track(a, 'Listen', 60_000);
  const ads = await w.track(await w.user('other'), 'Boost', 60_000);
  const slow = await w.track(await w.user('slow'), 'Return', 60_000);
  const fans = await Promise.all(['earone', 'eartwo', 'earthree'].map((name) => w.user(name)));
  const play = (track, user, source = 'organic') => w.post(`/v1/tracks/${track}/play`, user, { source });
  const finish = async (track, user, heardMs = 60_000) => (await w.post(`/v1/tracks/${track}/finish`, user, { heardMs })).body.counted;
  await play(id, a);
  assert.equal(await finish(id, a), false);
  for (const f of fans) {
    await play(id, f);
    await play(ads, f, 'boost');
    await play(slow, f);
    await play(slow, f);
  }
  assert.equal(await finish(id, fans[0]), false);
  w.advance(60_000);
  assert.equal(await finish(id, fans[0], 51_000), false);
  for (const f of fans) {
    assert.equal(await finish(ads, f), false);
    assert.equal(await finish(id, f), true);
    assert.equal(await finish(id, f), false);
  }
  const emerging = async () => (await discover(w, viewer)).emerging.map((x) => x.id);
  assert.deepEqual(await emerging(), [id]);
  w.advance(DAY);
  await play(slow, fans[0]);
  assert.deepEqual(await emerging(), [id, slow]);
  w.env.DB.db.prepare('UPDATE users SET followers_n = 500 WHERE id = ?').run(a.id);
  w.advance(DAY);
  assert.deepEqual(await emerging(), [slow]);
});

test('extra credit feedback cannot create a chart position, contest placement or participant prize', async () => {
  const w = world();
  const boss = await w.user('boss');
  const a = await w.user('artist');
  const judge = await w.user('judge');
  const c = (await w.post('/v1/admin/contests', boss, { title: 'Debuts', startsAt: w.now(), endsAt: w.now() + 7 * DAY, beatCleared: true })).body;
  await w.call('PUT', c.beatUpload, { token: boss.token, bytes: oggOpus(500), headers: { 'content-type': 'audio/ogg' } });
  const id = await w.track(a, 'First', 60_000);
  assert.equal((await w.post(`/v1/contests/${c.id}/enter`, a, { trackId: id })).status, 201);
  w.env.DB.db.exec('UPDATE tracks SET guarantee_until = 0, bonus_listens = 1');
  const r = (await w.judgeOnce(judge, 10)).result;
  assert.equal(r.status, 200);
  assert.deepEqual(Object.values(w.sql('SELECT feedback_only, weight FROM judgments')), [1, 0]);
  assert.deepEqual(Object.values(w.sql('SELECT bonus_listens, judged_count, feedback_n, rate_w FROM tracks')), [0, 1, 1, 0]);
  for (const week of [weekOf(w.now()), null]) {
    assert.deepEqual(await ranking(w.env, 'songs', week), []);
    assert.deepEqual(await ranking(w.env, 'judges', week), []);
  }
  assert.equal((await w.get(`/v1/contests/${c.id}`, a)).body.entries[0].judged, 0);
  w.advance(8 * DAY);
  await settleContests(w.env);
  assert.equal(w.sql('SELECT COUNT(*) n FROM contest_results').n, 0);
  assert.equal(w.sql('SELECT crowns FROM users WHERE id = ?', a.id).crowns, 0);
});

test('radio and all promoted placements count as plays but cannot place a song on either chart', async () => {
  const w = world();
  const a = await w.user('artist');
  const id = await w.track(a);
  for (const source of ['crew', 'push', 'boost', 'radio', 'spotlight']) {
    const fan = await w.user('fan' + source);
    await w.post(`/v1/tracks/${id}/play`, fan, { source });
  }
  assert.deepEqual(Object.values(w.sql('SELECT plays_n, boost_plays_n FROM tracks')), [5, 5]);
  for (const week of [weekOf(w.now()), null]) assert.deepEqual(await ranking(w.env, 'songs', week), []);
});

test('upgrading a populated database preserves old reviews and separates identified placement plays', () => {
  const db = new DatabaseSync(':memory:');
  try {
    const dir = new URL('../migrations/', import.meta.url);
    const apply = (file) => db.exec(readFileSync(new URL(file, dir), 'utf8'));
    for (const f of readdirSync(dir).filter((f) => f.endsWith('.sql') && f < '0015').sort()) apply(f);
    db.exec(`
      INSERT INTO users (id,handle,created_at,recovery_hash) VALUES ('artist','artist',0,'unused');
      INSERT INTO tracks (id,user_id,title,duration_ms,created_at,status,judged_count,rate_sw,rate_w)
        VALUES ('song','artist','Test',60000,10,'live',1,9,1);
      INSERT INTO assignments (id,session_id,judge_id,track_id,artist_id,created_at)
        VALUES ('a','s','j','song','artist',42);
      INSERT INTO judgments (id,assignment_id,judge_id,track_id,artist_id,score,weight,week,created_at)
        VALUES ('review','a','j','song','artist',9,1,'week',55);
    `);
    for (const source of ['push', 'crew', 'radio', 'boost', 'organic']) {
      db.prepare("INSERT INTO plays (track_id,user_id,day,week,source,created_at) VALUES ('song',?,'day','week',?,30)").run(source, source);
    }
    apply('0019_discovery.sql');
    const row = (sql) => Object.values(db.prepare(sql).get());
    assert.deepEqual(row('SELECT plays_n,boost_plays_n,feedback_n,rate_sw,rate_w FROM tracks'), [5, 4, 0, 9, 1]);
    assert.deepEqual(row('SELECT purpose FROM assignments'), ['organic']);
    assert.deepEqual(row('SELECT feedback_only FROM judgments'), [0]);
    db.exec("DELETE FROM plays WHERE source IN ('push','crew')");
    assert.deepEqual(row('SELECT plays_n,boost_plays_n FROM tracks'), [3, 2]);
  } finally {
    db.close();
  }
});
