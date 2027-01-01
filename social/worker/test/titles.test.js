import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { world } from './harness.js';
import { countTitles } from '../src/titling.js';
import { TITLES } from '../src/titles.js';

const on = { TITLES: '1' }, DAY = 86400_000, mine = '/v1/me/titles';
const ids = async (w, u) => (await w.get(mine, u)).body.have.map((t) => t.id).sort();
/** Somebody hears a song to its end. */
const hears = (w, track, u) => w.env.DB.db.prepare(`INSERT INTO plays (track_id, user_id, day, week, source, created_at, received_at, finished) VALUES (?, ?, '2026-12-21', '2026-W52', 'organic', ?, ?, 1)`).run(track, u.id, w.now(), w.now());
const marks = (w, track, artist, judge, { bars = 8, delivery = 8, score = 8, words = null, at = w.now() } = {}) => {
  w.env.DB.db.prepare(`INSERT INTO judgments (id, assignment_id, judge_id, track_id, artist_id, score, weight, week, created_at, bars, delivery, impression, words) VALUES (?, ?, ?, ?, ?, ?, 1, '2026-W52', ?, ?, ?, ?, ?)`)
    .run(`j${track}${judge.id}`, `a${track}${judge.id}`, judge.id, track, artist.id, score, at, bars, delivery, score, words);
  w.env.DB.db.prepare(`UPDATE tracks SET judged_count = judged_count + 1, rate_sw = rate_sw + ?, rate_w = rate_w + 1 WHERE id = ?`).run(score, track);
};
const fight = (w, id, by, to, winner, { direct = 0, at = w.now(), over = at + DAY } = {}) => w.env.DB.db.prepare(`INSERT INTO battles (id, by_id, by_track, to_id, to_track, direct, status, created_at, answer_by, settled_at, winner_id) VALUES (?, ?, ?, ?, ?, ?, 'done', ?, ?, ?, ?)`).run(id, by.id, `${id}x`, to.id, `${id}y`, direct, at, at, over, winner?.id ?? null);

test('switched off there is nothing: no titles, no mark of who helps, nothing counted', async () => {
  const w = world(), owner = await w.user('owner');
  assert.equal((await w.get(mine, owner)).status, 404);
  assert.deepEqual((await w.get(`${mine}/new`, owner)).body, { titles: [] });
  await countTitles(w.env);
  assert.equal(w.sql('SELECT COUNT(*) n FROM user_titles').n, 0);
  const me = (await w.get('/v1/users/owner', owner)).body.user;
  assert.ok(!('staff' in me) && !('title' in me) && !('titlesOn' in me));
  w.env.DB.db.exec(`UPDATE users SET worn = 'buzzing'`);
  const t = await w.track(owner); assert.ok(!('title' in (await w.get(`/v1/tracks/${t}`, owner)).body.track.artist));
});

test('everybody here during the beta is a Founder, once, and hears of it once', async () => {
  const w = world(on), owner = await w.user('owner'), a = await w.user('ann');
  assert.deepEqual(await ids(w, a), ['founder']); assert.deepEqual(await ids(w, a), ['founder']);
  assert.equal((await w.get('/v1/pulse', a)).body.titles, 1);
  assert.deepEqual((await w.get(`${mine}/new`, a)).body.titles.map((t) => t.name), ['Founder']);
  await w.post(`${mine}/seen`, a);
  assert.deepEqual((await w.get(`${mine}/new`, a)).body.titles, []); assert.ok(!('titles' in (await w.get('/v1/pulse', a)).body));
  // An app from before titles would call the line "someone".
  const lines = async (q) => (await w.get(`/v1/activity${q}`, a)).body;
  const kinds = (b) => (b.items || b.activity || b.notices || []).map((x) => x.kind);
  assert.ok(kinds(await lines('?titles=1')).includes('title')); assert.ok(!kinds(await lines('')).includes('title'));
  w.env.TITLES_FOUNDER_UNTIL = new Date(w.now()).toISOString(); w.advance(DAY);
  const late = await w.user('late'); assert.deepEqual(await ids(w, late), []); assert.deepEqual(await ids(w, a), ['founder']);
  assert.ok(!(await w.get(mine, late)).body.left.some((t) => t.id === 'founder'));
  assert.ok(owner);
});

test('songs heard to the end, with how far it is', async () => {
  const w = world(on), owner = await w.user('owner'), a = await w.user('ann'), t = await w.track(a), others = [];
  for (let i = 0; i < 10; i++) others.push(await w.user(`fan${i}`));
  hears(w, t, a); hears(w, t, others[0]); hears(w, t, others[1]);
  const left = (await w.get(mine, a)).body.left, of = (id) => { const x = left.find((y) => y.id === id); return [x.has, x.needs]; };
  assert.deepEqual(of('fresh_press'), [2, 3]); assert.deepEqual(of('buzzing'), [2, 10]); assert.deepEqual(of('ten_flows'), [1, 10]);
  for (const o of others.slice(2)) hears(w, t, o);
  assert.deepEqual(await ids(w, a), ['buzzing', 'founder', 'fresh_press']);
  // Kept, whatever becomes of the song.
  w.env.DB.db.prepare(`UPDATE tracks SET status = 'removed' WHERE id = ?`).run(t); assert.deepEqual(await ids(w, a), ['buzzing', 'founder', 'fresh_press']); assert.ok(owner);
});

test('battles: the first, the first win, and one that was lost, asked for again and won', async () => {
  const w = world(on), a = await w.user('owner'), b = await w.user('bob');
  fight(w, 'w1', a, b, b); assert.deepEqual(await ids(w, a), ['founder', 'stepped_up']); assert.deepEqual(await ids(w, b), ['first_w', 'founder', 'stepped_up']);
  // Won by chance later is no rematch; called out again is.
  fight(w, 'w2', b, a, a, { direct: 1, at: w.now() + 2 * DAY }); assert.ok(!(await ids(w, a)).includes('run_it_back'));
  fight(w, 'w3', a, b, a, { direct: 1, at: w.now() + 4 * DAY }); assert.ok((await ids(w, a)).includes('run_it_back'));
  const hidden = (await w.get(mine, a)).body; assert.deepEqual(hidden.hidden, { found: 1, all: 3 });
  assert.equal(hidden.have.find((t) => t.id === 'run_it_back').what, 'One of the hidden ones');
  const told = JSON.stringify((await w.get(mine, b)).body); for (const t of TITLES.filter((x) => x.family === 'hidden')) assert.ok(!told.includes(t.name) && !told.includes(t.what) && !told.includes(t.id), t.id);
});

test('what comes from judging comes with the daily pass, and says nothing of how far or by whom', async () => {
  const w = world(on), a = await w.user('owner'), judges = [await w.user('jud'), await w.user('jon'), await w.user('joy')], songs = [];
  for (let i = 0; i < 3; i++) songs.push(await w.track(a, `S${i}`, 180_000, { sound: ['gospel'], writing: [] }));
  for (const s of songs) for (const j of judges.slice(0, 2)) marks(w, s, a, j);
  await countTitles(w.env); assert.ok(!(await ids(w, a)).includes('pen_game'), 'two judges are too few to tell');
  for (const s of songs) marks(w, s, a, judges[2], { words: 'useful' });
  let me = (await w.get(mine, a)).body; assert.ok(!me.have.some((t) => t.id === 'pen_game'), 'not the minute the third one is in');
  for (const id of ['pen_game', 'goosebumps', 'no_skips', 'all_ears', 'trained_ears', 'feedback_royalty']) { const t = me.left.find((x) => x.id === id); assert.ok(t && !('has' in t) && !('needs' in t), id); }
  w.advance(21 * 3600_000); await countTitles(w.env);
  me = (await w.get(mine, a)).body; assert.ok(me.have.some((t) => t.id === 'pen_game') && me.have.some((t) => t.id === 'goosebumps'));
  const all = JSON.stringify([me, (await w.get('/v1/activity?titles=1', a)).body.items.filter((x) => x.kind === 'title')]); for (const j of judges) assert.ok(!all.includes(j.id) && !all.includes(`"${j.handle}"`));
});

test('a row of good songs breaks on a weak one and not on one nobody has judged', async () => {
  const w = world(on), a = await w.user('owner'), js = [await w.user('jud'), await w.user('jon'), await w.user('joy')];
  for (const score of [8, 7, null, 7, 9, 7]) { const s = await w.track(a); w.advance(1000); if (score) for (const j of js) marks(w, s, a, j, { score, bars: 1, delivery: 1 }); }
  w.advance(21 * 3600_000); await countTitles(w.env); assert.ok((await ids(w, a)).includes('no_skips'));
  const b = await w.user('bob'); for (const score of [8, 7, 7, 6, 9, 7]) { const s = await w.track(b); w.advance(1000); for (const j of js) marks(w, s, b, j, { score, bars: 1, delivery: 1 }); }
  w.advance(21 * 3600_000); await countTitles(w.env); assert.ok(!(await ids(w, b)).includes('no_skips'));
});

test('here every week for four weeks, by anything they do', async () => {
  const w = world(on), a = await w.user('owner');
  const day = w.env.DB.db.prepare(`INSERT INTO checkins (user_id, day, streak) VALUES (?, ?, 1)`);
  for (const d of ['2026-11-25', '2026-12-02', '2026-12-16']) day.run(a.id, d);
  const of = async () => { const t = (await w.get(mine, a)).body.left.find((x) => x.id === 'clockwork'); return t && [t.has, t.needs]; };
  assert.deepEqual(await of(), [2, 4]); day.run(a.id, '2026-12-09'); assert.equal(await of(), undefined);
});

test('worn where a person is shown, up to three, and only what is theirs', async () => {
  const w = world(on), owner = await w.user('owner'), a = await w.user('ann'), t = await w.track(a); await w.get(mine, a);
  assert.equal((await w.put(mine, a, { worn: ['buzzing'] })).status, 403); assert.equal((await w.put(mine, a, { worn: ['founder', 'founder'] })).status, 400); assert.equal((await w.put(mine, a, { worn: 'founder' })).status, 400);
  const artist = async () => (await w.get(`/v1/tracks/${t}`, owner)).body.track.artist;
  assert.ok(!('title' in await artist()), 'nothing is put on for them');
  assert.equal((await w.put(mine, a, { worn: ['founder'] })).status, 200);
  const { title } = await artist(); assert.equal(title.name, 'Founder'); assert.ok(title.icon && title.color && title.kind === 'founder' && !('what' in title));
  const p = (await w.get('/v1/users/ann', owner)).body.user; assert.equal(p.title.id, 'founder'); assert.equal(p.tags.length, 1);
  await w.put(mine, a, { worn: [] }); assert.ok(!('title' in await artist()));
});

test('who runs it stands apart from what is won, for everybody to see', async () => {
  const w = world(on), owner = await w.user('owner'), m = await w.user('moe'), a = await w.user('ann'), t = await w.track(m);
  w.env.DB.db.prepare(`UPDATE users SET role = 'mod' WHERE id = ?`).run(m.id); await w.get(mine, m); await w.put(mine, m, { worn: ['founder'] });
  const by = (await w.get(`/v1/tracks/${t}`, a)).body.track.artist; assert.equal(by.staff, 'mod'); assert.equal(by.title.id, 'founder');
  assert.equal((await w.get('/v1/users/owner', a)).body.user.staff, 'admin'); assert.ok(!('staff' in (await w.get('/v1/users/ann', owner)).body.user));
  for (const u of [owner, m, a]) assert.ok(!(await ids(w, u)).some((x) => ['admin', 'mod'].includes(x)));
});

test('the awards are given by an admin and nobody else, and a mistake goes, also from the picture', async () => {
  const w = world(on), owner = await w.user('owner'), m = await w.user('moe'), a = await w.user('ann'), admin = '/v1/admin/titles';
  w.env.DB.db.prepare(`UPDATE users SET role = 'mod' WHERE id = ?`).run(m.id);
  const song = { handle: 'ann', title: 'song_year', year: 2026 };
  for (const u of [m, a]) { assert.equal((await w.get(admin, u)).status, 403); assert.equal((await w.post(admin, u, song)).status, 403); }
  const can = (await w.get(admin, owner)).body; assert.ok(can.titles.some((t) => t.id === 'song_year' && t.needs === 'year')); assert.ok(!can.titles.some((t) => ['buzzing', 'admin', 'mod', 'encore'].includes(t.id)));
  assert.equal((await w.post(admin, owner, { handle: 'ann', title: 'buzzing' })).status, 400); assert.equal((await w.post(admin, owner, { handle: 'ann', title: 'song_year' })).status, 400);
  assert.equal((await w.post(admin, owner, song)).body.given, true); assert.equal((await w.post(admin, owner, song)).body.given, false);
  await w.put(mine, a, { worn: ['song_year:2026'] }); assert.equal((await w.get('/v1/users/ann', owner)).body.user.title.year, 2026);
  for (const week of ['2026-W50', '2026-W51']) await w.post(admin, owner, { handle: 'ann', title: 'rap_week', week });
  const me = (await w.get(mine, a)).body; assert.equal(me.have.find((t) => t.id === 'rap_week').times, 2); assert.ok(me.have.some((t) => t.id === 'encore'));
  assert.equal((await w.call('DELETE', admin, { token: owner.token, json: song })).body.taken, true);
  assert.ok(!('title' in (await w.get('/v1/users/ann', owner)).body.user)); assert.ok(!(await ids(w, a)).includes('song_year'));
  assert.equal(w.sql(`SELECT COUNT(*) n FROM mod_actions WHERE action IN ('title_given', 'title_taken')`).n, 4);
});

test('the daily pass takes a few at a time and comes round to everybody', async () => {
  const w = world(on); await w.user('owner'); for (let i = 0; i < 14; i++) await w.user(`user${i}`);
  w.advance(1000); await countTitles(w.env); const n = () => w.sql(`SELECT COUNT(*) n FROM user_titles`).n;
  assert.equal(n(), 12); await countTitles(w.env); assert.equal(n(), 15); await countTitles(w.env); assert.equal(n(), 15);
});

test('gone with the account', async () => {
  const w = world(on); await w.user('owner'); const a = await w.user('ann'); await w.get(mine, a); await w.put(mine, a, { worn: ['founder'] });
  const src = await readFile(new URL('../src/profile.js', import.meta.url), 'utf8'); assert.match(src, /DELETE FROM user_titles WHERE user_id = \?/); assert.match(src, /worn = ''/);
});
