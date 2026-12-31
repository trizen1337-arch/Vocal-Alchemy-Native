// Reasons to come back (docs/listener-radio/RESEARCH.md): a week of one's own that is new every Monday, something
// known after each surprise, new songs by artists one likes, and one note a week for who asks for it.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world } from './harness.js';
import { dress, choose, reason } from '../src/music/dmie.js';
import { catchUp } from '../src/music/profile.js';
import { pool, forgetPool } from '../src/music/listening.js';
import { syncopation, grooveOf, readMade } from '../src/music/contracts.js';
import { housekeeping } from '../src/settle.js';
import { weekStart } from '../src/util.js';

const DAY = 24 * 3600_000, SOUNDS = ['trap', 'boom bap', 'drill', 'r&b', 'lo-fi', 'rock'], MOODS = ['dark', 'calm', 'hype'];
const dice = (seed) => { let s = seed; return () => (s = (s * 16807) % 2147483647) / 2147483647; };
async function town(n = 40) {
  const w = world(), boss = await w.user('boss'), songs = [], people = [];
  for (let i = 0; i < n; i++) { if (i % 10 === 9) w.advance(20 * 60_000); const u = await w.user(`artist${i}`), id = await w.track(u, `Song ${i}`, 180_000, { sound: [SOUNDS[i % 6]], writing: [] }); await w.put(`/v1/tracks/${id}/music`, u, { mood: [MOODS[i % 3]], energy: 1 + (i % 5) }); songs.push(id); people.push(u); }
  await catchUp(w.env, 200);
  // The next Monday, a little after midnight.
  w.advance(weekStart(w.now()) + 7 * DAY + 3600_000 - w.now());
  return { w, boss, songs, people };
}
const cold = (w) => w.env.DB.db.exec(`DELETE FROM cache`);

test('your week: the same songs until Monday, others after it, without what is gone, and it goes on when it is over', async () => {
  const { w, songs, people } = await town(), ann = await w.user('ann'), week = async (not = []) => (await w.get(`/v1/radio/station?key=week&not=${not.join(',')}`, ann)).body, ids = (r) => r.line.map((t) => t.id);
  for (const i of [0, 6, 12]) { await w.post(`/v1/tracks/${songs[i]}/play`, ann, {}); await w.put(`/v1/tracks/${songs[i]}/like`, ann); }
  const first = await week();
  assert.equal(first.station.name, 'Your week'); assert.equal(first.line.length, 24); assert.equal(new Set(ids(first)).size, 24); assert.ok(first.line.every((t) => t.slot === 'radio'));
  w.advance(2 * DAY); cold(w); await w.track(people[3], 'Brand new', 180_000, { sound: ['trap'], writing: [] });
  assert.deepEqual(ids(await week()), ids(first), 'Wednesday, and still the same');
  // One is taken down, one artist blocks them: both are gone at once, and the rest stays.
  const [a, b] = ids(first), of = (id) => people[songs.indexOf(id)];
  await w.del(`/v1/tracks/${a}`, of(a)); await w.put('/v1/users/ann/block', of(b));
  assert.deepEqual(ids(await week()), ids(first).slice(2));
  const rest = ids(await week(ids(first))); assert.ok(rest.length > 0 && rest.every((id) => !ids(first).includes(id) || id === undefined), 'over: their station goes on');
  w.advance(5 * DAY); cold(w);
  const next = ids(await week()); assert.notDeepEqual(next, ids(first)); assert.equal(next.length, 24);
  // Off or started over, nothing of it is kept.
  assert.ok(w.sql(`SELECT mix FROM listening WHERE user_id = ?`, ann.id).mix); await w.del('/v1/listen/taste', ann); assert.equal(w.sql(`SELECT mix FROM listening WHERE user_id = ?`, ann.id).mix, '');
  await week(); await w.put('/v1/listen/settings', ann, { personal: false }); assert.equal(w.sql(`SELECT mix FROM listening WHERE user_id = ?`, ann.id).mix, '');
  assert.ok((await week()).line.length > 0, 'without suggestions from listening there is still a week');
});

test('one note a week, only for who asked, and the week it was switched on has none', async () => {
  const { w } = await town(12), ann = await w.user('ann'), bob = await w.user('bob');
  const notes = async (u) => (await w.get('/v1/activity', u)).body.items.filter((n) => n.kind === 'mix').length, clean = async () => { cold(w); await housekeeping(w.env); };
  assert.equal((await w.get('/v1/listen/settings', ann)).body.tell, false, 'off until somebody wants it');
  assert.equal((await w.put('/v1/listen/settings', ann, { tell: 'yes' })).status, 400);
  await w.put('/v1/listen/settings', ann, { tell: true }); await clean(); assert.equal(await notes(ann), 0);
  w.advance(7 * DAY); await clean(); await clean(); assert.equal(await notes(ann), 1); assert.equal(await notes(bob), 0);
  const at = w.sql(`SELECT created_at FROM notices WHERE user_id = ? AND kind = 'mix'`, ann.id).created_at; w.advance(3 * DAY); await clean(); assert.equal(w.sql(`SELECT created_at FROM notices WHERE user_id = ? AND kind = 'mix'`, ann.id).created_at, at, 'not again that week');
  await w.put('/v1/listen/settings', ann, { tell: false }); w.advance(7 * DAY); await clean(); assert.equal(w.sql(`SELECT created_at FROM notices WHERE user_id = ? AND kind = 'mix'`, ann.id).created_at, at);
});

test('new from artists they follow or like: only what they have not heard, one of each, and likes only while that is on', async () => {
  const { w, songs, people } = await town(12), ann = await w.user('ann'), names = async () => { cold(w); return (await w.get('/v1/listen', ann)).body.newest.map((t) => t.title); };
  await w.put('/v1/users/artist1/follow', ann); await w.put(`/v1/tracks/${songs[2]}/like`, ann);
  w.advance(30 * DAY); assert.deepEqual(await names(), [], 'nothing new, nothing shown');
  const [one] = [await w.track(people[1], 'Fresh one', 180_000), await w.track(people[2], 'Fresh two', 180_000), await w.track(people[3], 'A stranger', 180_000)];
  assert.deepEqual((await names()).sort(), ['Fresh one', 'Fresh two']);
  await w.put('/v1/listen/settings', ann, { personal: false }); assert.deepEqual(await names(), ['Fresh one'], 'following is a choice of its own, a like is not one here');
  await w.post(`/v1/tracks/${one}/play`, ann, {}); assert.deepEqual(await names(), []);
});

test('after a surprise something known, worn out songs have a rest, and the energy moves in steps', () => {
  const r = dice(5), rows = Array.from({ length: 300 }, (_, i) => ({ id: `t${i}`, by: `a${i % 120}`, quiet: i % 9 === 0, explicit: false, p: { x: { sound: { [SOUNDS[i % 6]]: 0.9 }, mood: { [MOODS[i % 3]]: 0.9 } }, n: { energy: [1 + (i * 7) % 5, 0.9, 'artist'] } } }));
  const pool = dress(rows), had = new Map([['t0', 'liked'], ['t6', 'played'], ['t12', 'liked'], ['t18', 'liked'], ['t24', 'played']]), target = { x: { sound: { trap: 1 }, mood: { dark: 1 } }, n: {} };
  let after = 0, seen = 0, leaps = 0, steps = 0, loose = 0;
  for (let k = 0; k < 60; k++) {
    const got = choose(pool, { target, known: had, seats: 'MMFMBAFMWA', n: 20, random: r }), plain = Array.from({ length: 20 }, () => rows[Math.floor(r() * 300)].p.n.energy[0]);
    for (const [i, g] of got.entries()) if ((g.seat === 'B' || g.seat === 'W') && got[i + 1]) { seen++; if (got[i + 1].seat === 'A') after++; }
    for (const g of got) if (g.seat === 'A') assert.match(reason(g, pool, { profile: target, words: 'x' }).text, had.get(g.id) === 'liked' ? /You like this one/ : /played this before/);
    const e = got.map((g) => g.song.p.n.energy[0]); for (let i = 1; i < e.length; i++) { steps++; if (Math.abs(e[i] - e[i - 1]) >= 3) leaps++; if (Math.abs(plain[i] - plain[i - 1]) >= 3) loose++; }
  }
  assert.ok(after / seen > 0.6, `something known after ${after} of ${seen}`); // with five known songs they run out now and then
  console.log(`# leaps in energy: ${Math.round((leaps / steps) * 100)}% of steps, ${Math.round((loose / steps) * 100)}% where dice alone decide`);
  assert.ok(leaps * 3 < loose, `${leaps} leaps against ${loose}`);
});

test('syncopation: none on the beat, more the more it is held over a stronger one', () => {
  assert.equal(syncopation('x...x...x...x...'), 0); assert.equal(syncopation('x.x.x.x.x.x.x.x.'), 0);
  assert.equal(syncopation('x.....x.x.......') > 0, false, 'straight into the third beat is no surprise');
  const some = syncopation('x..x..x...x.....'), more = syncopation('.x.x..x..x.x..x.'); assert.ok(some > 0 && more > some, `${some} ${more}`);
  assert.equal(syncopation('....x.......x...', 'x.......x.......'), 0, 'a backbeat over a kick that keeps time');
  assert.equal(syncopation('x..'), null); assert.equal(syncopation('x...o...x...x...'), null);
  assert.equal(grooveOf({}), null); assert.equal(grooveOf({ kick: ['x...x...x...x...'], snare: ['....x.......x...'] }), 0);
  assert.ok(grooveOf({ kick: ['x..x..x...x.....', 'x...x...x...x...'], snare: ['....x.......x...'] }) > 0);
});

test('songs from before are looked through once, then only what is new or changed; and the songs held for choosing fit in one row', async () => {
  const { w, songs, people } = await town(12), gone = (id) => w.env.DB.db.prepare(`DELETE FROM music_profiles WHERE of_id = ?`).run(id), has = (id) => !!w.sql(`SELECT 1 FROM music_profiles WHERE of_id = ?`, id);
  assert.equal(await catchUp(w.env), 0); w.advance(5 * DAY); assert.equal(await catchUp(w.env), 0);
  gone(songs[0]); assert.equal(await catchUp(w.env), 0, 'an old one is not looked for all day long');
  const fresh = await w.track(people[1], 'New', 180_000, { sound: ['trap'], writing: [] }); gone(fresh); assert.equal(await catchUp(w.env), 1); assert.ok(has(fresh));
  w.env.DB.db.prepare(`UPDATE music_profiles SET stale = 1 WHERE of_id = ?`).run(songs[3]); assert.equal(await catchUp(w.env), 1, 'a changed one at once, however old');
  w.advance(DAY + 1); assert.equal(await catchUp(w.env), 1); assert.ok(has(songs[0]), 'and the old one within a day');
  // Profiles far larger than any real one: fewer are held, and nothing breaks.
  w.env.DB.db.prepare(`UPDATE music_profiles SET data = ?`).run(JSON.stringify({ x: { sound: { trap: 0.9 }, ['x'.repeat(200_000)]: {} }, n: {} })); await forgetPool(w.env).run(); w.advance(DAY);
  const held = (await pool(w.env)).songs.length; assert.ok(held >= 5 && held < 10, `${held}`); assert.ok(w.sql(`SELECT MAX(LENGTH(value)) n FROM cache`).n < 1_900_000);
});

test('across the map never names a song of somebody who is blocked', async () => {
  const { w, people } = await town(12), ann = await w.user('ann'); for (const p of people.slice(1)) await w.put(`/v1/users/ann/block`, p);
  for (let i = 0; i < 12; i++) { const r = (await w.get('/v1/radio/station?key=mix', ann)).body; assert.ok(r.line.every((t) => t.artist.handle === 'artist0')); assert.ok(!/Song ([1-9])/.test(JSON.stringify(r.why)), JSON.stringify(r.why)); }
});

test('a station as somebody says it to Barvis', async () => {
  const { w } = await town(12), ann = await w.user('ann'), name = async (say) => (await w.get(`/v1/radio/station?key=${encodeURIComponent(`say:${say}`)}`, ann)).body.station.name;
  assert.equal(await name('dark'), 'Dark'); assert.equal(await name('some rnb please'), 'R&B'); assert.equal(await name('boom bap'), 'Boom bap'); assert.equal(await name('real quick'), 'Your station'); assert.equal(await name(''), 'Your station');
});

test('notes of the real beat maker, as the app writes them (BeatNoteTest.kt): every one is read, and says its style', () => {
  const lines = readFileSync(new URL('./made-notes.txt', import.meta.url), 'utf8').trim().split('\n').map((l) => JSON.parse(l)); assert.equal(lines.length, 16);
  for (const n of lines) { const { facts: f } = readMade(n), of = /style=(\w+)/.exec(n.recipe)[1];
    assert.ok(f.sound.length === 1 && f.instrument?.length && f.key && f.form && f.print.length >= 2 && f.groove >= 0, of); }
  assert.equal(new Set(lines.map((n) => readMade(n).facts.sound[0].term)).size, 8);
  console.log(`# groove ${lines.map((n) => `${/style=(\w+)/.exec(n.recipe)[1]} ${readMade(n).facts.groove}`).join(', ')}`);
  console.log(`# sounds nobody has a word for: ${[...new Set(lines.flatMap((n) => n.sounds.filter((x) => !readMade({ ...n, sounds: [x] }).facts.instrument)))].join(', ') || 'none'}`);
});
