// What a song is, what goes with it, stations, and how somebody listens (src/music).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { FakeD1 } from './fakes.js';
import { wrongCounts } from './counts.js';
import { LISTS, FACETS, known, upward, neighbours, familiesOf } from '../src/music/taxonomy.js';
import { SOUNDS, WRITING } from '../src/kinds.js';
import { pulse, readKey, readHits, measured } from '../src/music/measure.js';
import { merge, catchUp } from '../src/music/profile.js';
import { readRecipe, pocketOf } from '../src/music/contracts.js';
import { hateful } from '../src/critique.js';

const HOUR = 3600_000, DAY = 24 * HOUR;
const fine = (w) => assert.deepEqual(wrongCounts(w.env.DB.db), []);
const FACTS = { seconds: 180, lufs: -9.2, peakDb: -0.4, spread: 5.1, silentStart: 0.1, silentEnd: 0.4, endDb: -20, sideDb: -14, corr: 0.6, leftRight: 0.2, bands: [-8, -6, -5, -7, -9, -14, -20], gaps: [], clipped: [] };
const ABC = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
/** A drum pattern as a phone would send it. */
const hitsAt = (bpm, steps = [0, 3, 6, 8, 11, 14], bars = 40) => { let last = 0, out = ''; for (let b = 0; b < bars; b++) for (const s of steps) { const at = Math.round((b * 16 + s) * 60000 / bpm / 4 / 10), gap = at - last; last = at; out += ABC[gap >> 6] + ABC[gap & 63] + 'x'; } return out; };
const cold = (w) => w.env.DB.db.exec(`DELETE FROM cache`);

/** A small town: [n] artists, each with songs of a sound and a mood. */
async function town(kinds, more = {}) {
  const w = world(), boss = await w.user('boss'), people = [], songs = [];
  for (const [i, k] of kinds.entries()) {
    const u = await w.user(`artist${i}`); people.push(u);
    for (const [j, x] of [k].flat().entries()) { const id = await w.track(u, `${x.sound?.[0] ?? 'untagged'} ${i}.${j}`, 180_000, { writing: [], ...x, ...more }); if (x.mood) await w.put(`/v1/tracks/${id}/music`, u, { mood: x.mood, ...x.numbers }); songs.push(id); w.advance(60_000); }
  }
  await catchUp(w.env, 200);
  return { w, boss, people, songs };
}

test('the words: every neighbour and family is there, no word means two things, and nothing old is gone', () => {
  for (const [f, { terms, groups }] of Object.entries(LISTS)) {
    const seen = new Map();
    for (const t of terms.values()) {
      for (const x of [...t.up, ...t.near]) assert.ok(terms.has(x), `${f}: ${t.key} names ${x}, which isn't there`);
      for (const a of t.also) { assert.ok(!terms.has(a), `${f}: ${a} is a word and another way to say ${t.key}`); assert.ok(!seen.has(a), `${f}: ${a} means ${t.key} and ${seen.get(a)}`); seen.set(a, t.key); }
      assert.ok(t.key.length >= 2 && t.key.length <= 30, t.key);
      assert.ok(!hateful(t.key), t.key);
      assert.ok(!upward(f, t.key).slice(1).some(([k]) => k === t.key), `${t.key} is under itself`);
    }
    if (groups.length) assert.deepEqual(groups.flatMap((g) => g.terms).sort(), [...terms.keys()].sort(), f);
  }
  for (const s of SOUNDS) assert.equal(known('sound', s), s);
  for (const s of WRITING) assert.equal(known('writing', s), s);
  assert.deepEqual([known('sound', 'Hip-Hop'), known('sound', 'RnB'), known('sound', 'boombap'), known('sound', 'velvet drill'), known('mood', 'chill')], ['hip hop', 'r&b', 'boom bap', null, 'calm']);
  assert.deepEqual(upward('sound', 'uk drill').map(([k]) => k), ['uk drill', 'drill', 'hip hop']);
  assert.ok(neighbours('sound', 'grime').includes('uk drill') && neighbours('sound', 'uk drill').includes('grime'));
  assert.deepEqual(familiesOf('jazz rap').sort(), ['hip hop', 'jazz']);
  assert.ok(LISTS.sound.terms.size > 200);
});

test('measured: a pulse where there is one, nothing where there is none', () => {
  for (const [bpm, steps] of [[92, [0, 4, 7, 10, 12]], [140, undefined], [124, [0, 4, 8, 12]], [75, [0, 6, 8, 14]]]) {
    const p = pulse(readHits(hitsAt(bpm, steps)));
    assert.ok([0.5, 1, 2].some((x) => Math.abs(p.bpm * x - bpm) < 1), `${bpm}: ${p?.bpm}`);
    assert.ok(p.sure <= 0.6, 'never surer than somebody who knows');
  }
  let s = 5; const r = () => (s = (s * 16807) % 2147483647) / 2147483647, loose = []; let t = 0;
  for (let i = 0; i < 300; i++) { t += 90 + r() * 800; loose.push([Math.round(t / 10) * 10, r()]); }
  assert.equal(pulse(loose), null);
  assert.equal(pulse(readHits(hitsAt(120, [0], 5))), null);
  assert.deepEqual(measured(null, ''), {});
  assert.deepEqual([readKey('Am'), readKey('F#'), readKey('Bb major'), readKey('c# harmonic minor'), readKey('loud'), readKey('')].map((k) => k && [k.root, k.scale]), [[9, 'minor'], [6, null], [10, 'major'], [1, 'harmonic minor'], null, null]);
});

test('six sources side by side: nobody writes over anybody, a curator goes first, and unknown stays unknown', async () => {
  const w = world(), boss = await w.user('boss'), ann = await w.user('ann'), fans = [];
  for (let i = 0; i < 4; i++) fans.push(await w.user(`fan${i}`));
  const beat = (await w.post('/v1/beats', ann, { title: 'B', durationMs: 60_000, bpm: 142, key: 'F# minor', rightsOk: true })).body.id;
  w.env.DB.db.exec(`UPDATE beats SET status = 'live', live_at = 1 WHERE id = '${beat}'`);
  const id = await w.track(ann, 'One', 180_000, { sound: ['UK Drill', 'rnb'], writing: ['bars'], facts: FACTS, hits: hitsAt(142), beatId: beat }), get = async (u = ann) => (await w.get(`/v1/tracks/${id}/music`, u)).body.music;
  const word = (m, f, t) => m.words.find((x) => x.facet === f && x.term === t), num = (m, f) => m.numbers.find((x) => x.facet === f);
  let m = await get();
  assert.deepEqual(word(m, 'sound', 'uk drill').sources.map((s) => s.source), ['artist']);
  assert.ok(word(m, 'sound', 'r&b') && word(m, 'writing', 'lyrical'), 'other ways to say it become ours');
  assert.deepEqual([num(m, 'bpm').value, num(m, 'bpm').sources.map((s) => s.source), num(m, 'key').value], ['142', ['artist', 'measured'], 'F# minor']);
  assert.ok(num(m, 'lufs') && num(m, 'energy').sources[0].sure <= 0.4);
  assert.ok(m.unknown.includes('mood') && m.unknown.includes('language') && !m.unknown.includes('sound'));
  // The artist says more.
  assert.equal((await w.put(`/v1/tracks/${id}/music`, ann, { mood: ['sinister', 'cold'], energy: 4, language: ['english'], instrument: ['808s'], sound: ['jazz'] })).status, 200);
  m = await get();
  assert.ok(word(m, 'mood', 'dark') && word(m, 'instrument', '808') && !word(m, 'sound', 'jazz'), 'its sounds are its tags, changed there');
  assert.deepEqual(num(m, 'energy').sources.map((s) => s.source), ['artist', 'measured']);
  for (const [bad, why] of [[{ mood: ['purple'] }, 'bad_detail'], [{ mood: ['dark', 'sad', 'cold', 'happy'] }, 'too_many_details'], [{ energy: 9 }, 'bad_detail'], [{ bpm: 900 }, 'bad_detail'], [{ meter: '4/5' }, 'bad_detail'], [{ mood: 'dark' }, 'bad_details']]) assert.equal((await w.put(`/v1/tracks/${id}/music`, ann, bad)).body.error, why, JSON.stringify(bad));
  assert.equal((await w.put(`/v1/tracks/${id}/music`, fans[0], { mood: ['happy'] })).body.error, 'not_yours');
  assert.equal((await w.put(`/v1/tracks/${id}/music`, ann, { as: 'curator', is: { mood: ['happy'] } })).body.error, 'team_only');
  // Listeners: only who has heard it, one voice each, and only from three.
  assert.equal((await w.put(`/v1/tracks/${id}/music/says`, fans[0], { facet: 'mood', term: 'tense', yes: true })).body.error, 'not_heard');
  assert.equal((await w.put(`/v1/tracks/${id}/music/says`, ann, { facet: 'mood', term: 'tense', yes: true })).body.error, 'not_heard');
  for (const [i, f] of fans.entries()) { await w.post(`/v1/tracks/${id}/play`, f, {}); if (i < 2) for (let k = 0; k < 3; k++) await w.put(`/v1/tracks/${id}/music/says`, f, { facet: 'mood', term: 'tense', yes: true }); }
  assert.ok(!word(await get(), 'mood', 'tense'), 'two aren’t enough, however often they say it');
  await w.put(`/v1/tracks/${id}/music/says`, fans[2], { facet: 'mood', term: 'tense', yes: true });
  m = await get(fans[0]);
  assert.deepEqual([word(m, 'mood', 'tense').sources[0].source, word(m, 'mood', 'tense').sources[0].sure <= 0.7, m.youSaid, m.canSay], ['audience', true, [{ facet: 'mood', term: 'tense', yes: true }], true]);
  assert.ok(!JSON.stringify(m).includes(fans[1].id), 'never who said it');
  assert.equal((await w.put(`/v1/tracks/${id}/music/says`, fans[0], { facet: 'writing', term: 'christian', yes: true })).body.error, 'bad_word');
  // An assigned curator needs no other role, is nobody's boss, and never decides about their own work.
  const cur = await w.user('curt'); assert.equal((await w.get(`/v1/tracks/${id}/music`, cur)).body.music.decided, undefined);
  assert.equal((await w.put('/v1/admin/editorial/curt', boss, { kind: 'permission', key: 'curator', enabled: true })).status, 200);
  assert.deepEqual((await w.get(`/v1/tracks/${id}/music`, cur)).body.music.decided, {});
  assert.deepEqual((await w.put(`/v1/tracks/${id}/music`, cur, { as: 'curator', is: { mood: ['warm'] }, not: { mood: ['hype'] } })).body.music.decided, { mood: { is: ['warm'], not: ['hype'] } });
  const own = await w.track(cur, 'Mine', 180_000); assert.equal((await w.put(`/v1/tracks/${own}/music`, cur, { as: 'curator', is: { mood: ['warm'] } })).body.error, 'own_work');
  await w.put('/v1/admin/editorial/curt', boss, { kind: 'permission', key: 'curator', enabled: false });
  assert.equal((await w.put(`/v1/tracks/${id}/music`, cur, { as: 'curator', is: { mood: ['sad'] } })).body.error, 'team_only');
  // A curator says it isn't so, and that goes before all of them.
  await w.put(`/v1/tracks/${id}/music`, boss, { as: 'curator', is: { mood: ['eerie'] }, not: { mood: ['dark'] } });
  m = await get();
  assert.ok(!word(m, 'mood', 'dark') && word(m, 'mood', 'eerie'));
  assert.ok(w.sql(`SELECT 1 x FROM music_facts WHERE of_id = ? AND source = 'artist' AND term = 'dark'`, id), 'what the artist said is still there');
  // Every change can be read, by its artist and the team.
  const h = (await w.get(`/v1/tracks/${id}/music/history`, ann)).body.changes;
  assert.ok(h.some((c) => c.source === 'curator' && c.became.length === 2) && h.some((c) => c.source === 'artist' && c.facet === 'mood'));
  assert.equal((await w.get(`/v1/tracks/${id}/music/history`, fans[0])).body.error, 'not_yours');
  // Tags changed on the song reach the profile, with what they were before.
  await w.patch(`/v1/tracks/${id}`, ann, { sound: ['grime'] });
  m = await get();
  assert.ok(word(m, 'sound', 'grime') && !word(m, 'sound', 'uk drill'));
  // Words that move all day are held up.
  for (let i = 0; i < 9; i++) { w.advance(1000); await w.put(`/v1/tracks/${id}/music`, ann, { mood: [i % 2 ? 'happy' : 'sad'] }); }
  assert.equal((await w.put(`/v1/tracks/${id}/music`, ann, { mood: ['calm'] })).body.error, 'enough_changes');
  // Deleted: nothing of it stays.
  await w.del(`/v1/tracks/${id}`, ann);
  for (const t of ['music_facts', 'music_history', 'music_profiles']) assert.equal(w.sql(`SELECT COUNT(*) n FROM ${t} WHERE of_id = ?`, id).n, 0, t);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM music_says`).n, 0);
  fine(w);
});

test('merging: a word of three sources is surer than one of a single one, and numbers go by who decided', () => {
  const r = (source, facet, term, sure, value = '') => ({ source, facet, term, sure, value, version: 'x' });
  const p = merge([r('artist', 'sound', 'trap', 0.9), r('audience', 'sound', 'trap', 0.6), r('barvis', 'sound', 'jazz', 0.55), r('curator', 'sound', 'jazz', -1), r('measured', 'bpm', 'is', 0.5, '70.2'), r('artist', 'bpm', 'is', 0.85, '140')]);
  assert.ok(p.x.sound.trap > 0.94 && !p.x.sound.jazz);
  assert.deepEqual([p.n.bpm[0], p.n.bpm[2], p.n.bpm[1] > 0.9], [140, 'artist', true], 'half as fast is the same pulse');
  assert.deepEqual(merge([]), { x: {}, n: {} });
});

test('a town from before: the migration changes nothing that was there, and every song gets its profile by itself', async () => {
  const w = world(), seen = {};
  const old = new FakeD1((file, db) => {
    if (file !== '0045_music.sql') return;
    const at = Date.UTC(2026, 11, 20);
    for (let i = 0; i < 30; i++) db.exec(`INSERT INTO users (id, handle, display_name, recovery_hash, created_at) VALUES ('u_${i}', 'old${i}', 'Old ${i}', 'x', ${at})`);
    for (let i = 0; i < 120; i++) db.exec(`INSERT INTO tracks (id, user_id, title, duration_ms, created_at, live_at, status, audio_key, genre, sound_tags) VALUES ('t_${i}', 'u_${i % 30}', 'Song ${i}', 60000, ${at}, ${at + i}, 'live', 'k${i}', '${i % 2 ? 'trap' : ''}', '${i % 2 ? '' : '["velvet drill"]'}')`);
    db.exec(`INSERT INTO plays (track_id, user_id, day, week, source, created_at) VALUES ('t_1', 'u_2', '2026-12-20', '2026-W51', 'organic', ${at}); INSERT INTO likes (user_id, track_id, created_at) VALUES ('u_2', 't_1', ${at}); UPDATE tracks SET featured_at = 5 WHERE id = 't_3'`);
    for (const t of ['users', 'tracks', 'plays', 'likes']) seen[t] = JSON.stringify(db.prepare(`SELECT * FROM ${t} ORDER BY rowid`).all());
  });
  // What people came for was asked later (0046), and everybody from before is an artist. Titles came later still (0053), and nobody wears one yet.
  const then = (t) => old.db.prepare(`SELECT * FROM ${t} ORDER BY rowid`).all().map(({ here_for: asked, worn, titles_at: counted, ...r }) => { if (t === 'users') assert.deepEqual([asked, worn, counted], ['make', '', 0]); return r; });
  for (const t of Object.keys(seen)) assert.equal(JSON.stringify(then(t)), seen[t], t);
  const env = { ...w.env, DB: old };
  let n = 0; while (await catchUp(env) && n < 10) n++;
  assert.equal(n, Math.ceil(120 / 25), 'a few at a time');
  assert.equal(old.db.prepare(`SELECT COUNT(*) n FROM music_profiles`).get().n, 120);
  assert.deepEqual(JSON.parse(old.db.prepare(`SELECT data FROM music_profiles WHERE of_id = 't_1'`).get().data), { x: { sound: { trap: 0.9 } }, n: {} });
  assert.deepEqual(JSON.parse(old.db.prepare(`SELECT data FROM music_profiles WHERE of_id = 't_2'`).get().data).x.sound, { 'velvet drill': 0.9 });
  // Done again, nothing is written twice.
  assert.equal(await catchUp(env), 0);
  assert.equal(old.db.prepare(`SELECT COUNT(*) n FROM music_history`).get().n, 0);
});

const drill = { sound: ['uk drill'], mood: ['dark'], numbers: { bpm: 142, energy: 4 } }, trap = { sound: ['trap'], mood: ['dark'], numbers: { bpm: 140, energy: 4 } }, folk = { sound: ['indie folk'], mood: ['calm'], numbers: { bpm: 84, energy: 2 } }, gospel = { sound: ['gospel'], mood: ['hopeful'], numbers: { bpm: 76, energy: 3 } };

test('related songs and artists: by what they are, with a reason that is true, and no plays or money in it', async () => {
  const { w, people, songs, boss } = await town([drill, trap, folk, gospel, drill, folk, trap, { sound: [] }]);
  const r = async (id, u = boss) => (await w.get(`/v1/tracks/${id}/related`, u)).body;
  const a = await r(songs[0]);
  assert.ok(a.known && a.line.length >= 5 && !a.line.some((t) => t.id === songs[0]));
  assert.ok([songs[4], songs[1], songs[6]].includes(a.line[0].id), a.line[0].title);
  assert.match(a.why[songs[4]].text, /drill|dark|heard/i);
  assert.equal(a.artists[0].person.handle, 'artist4');
  assert.ok(!a.artists.some((x) => x.person.handle === 'artist2'));
  // Paid for, featured, charted or loved: the order doesn't move.
  const order = a.line.map((t) => t.id);
  w.env.DB.db.exec(`UPDATE tracks SET boost_plays_n = 30, plays_n = 39, likes_n = 900, rate_sw = 100, rate_w = 10 WHERE id = '${songs[2]}'; UPDATE users SET premium_until = 99999999999999, verified = 1, crowns = 9 WHERE id = '${people[2].id}'`);
  cold(w); w.advance(11 * 60_000);
  assert.deepEqual((await r(songs[0])).line.map((t) => t.id), order);
  w.env.DB.db.exec(`UPDATE tracks SET boost_plays_n = 0, plays_n = 0, likes_n = 0 WHERE id = '${songs[2]}'; UPDATE users SET crowns = 0 WHERE id = '${people[2].id}'`);
  // Nothing known: it says so, and makes nothing up.
  assert.deepEqual((({ line, known }) => ({ line, known }))(await r(songs[7])), { line: [], known: false });
  // Blocked either way, hidden, deleted, banned: gone at once, not when a list runs out.
  await w.put('/v1/users/artist4/block', people[2]);
  assert.ok(!(await r(songs[0], people[2])).line.some((t) => t.artist.handle === 'artist4'));
  await w.post('/v1/admin/actions', boss, { action: 'hide', targetType: 'track', targetId: songs[1] });
  await w.del(`/v1/tracks/${songs[6]}`, people[6]);
  const left = await r(songs[0]);
  assert.ok(!left.line.some((t) => [songs[1], songs[6]].includes(t.id)));
  assert.equal((await w.get(`/v1/tracks/${songs[1]}/related`, people[3])).status, 404);
  fine(w);
});

test('stations: by sound, mood, song, artist, for you, first listeners and by hand, each says what it is', async () => {
  const { w, people, songs, boss } = await town([[drill, drill], [trap, trap], [folk, folk], [gospel, gospel], [drill, trap], [folk, folk], [trap, drill]]), me = await w.user('ears');
  const groups = (await w.get('/v1/radio/stations', me)).body.groups, all = groups.flatMap((g) => g.stations.map((s) => s.key));
  for (const k of ['you', 'new', 'mix', 'mood:dark', 'mood:calm', 'sound:drill', 'sound:hip hop', 'sound:indie folk', 'energy:high', 'energy:calm']) assert.ok(all.includes(k), k);
  assert.ok(!all.includes('sound:jazz'), 'no station without music');
  const on = async (key, q = '', u = me) => (await w.get(`/v1/radio/station?key=${encodeURIComponent(key)}${q}`, u)).body;
  const d = await on('sound:drill');
  assert.deepEqual([d.station.name, d.station.by, d.line.length], ['Drill', 'computed', 4]);
  assert.ok(d.line.every((t) => t.sound.includes('uk drill') && t.slot === 'radio' && !t.boosted), 'what is under a word belongs to it');
  assert.equal(new Set((await on('sound:hip hop')).line.map((t) => t.id)).size, 8);
  assert.ok((await on('mood:calm')).line.every((t) => t.sound.includes('indie folk')));
  // It goes on: what was on isn't on again until there is nothing else.
  const h = await on('sound:hip hop'), first = h.line.slice(0, 4).map((t) => t.id), next = await on('sound:hip hop', `&not=${first.join(',')}`);
  assert.ok(next.line.slice(0, 4).every((t) => !first.includes(t.id)));
  assert.ok((await on('sound:drill', `&not=${d.line.map((t) => t.id).join(',')}`)).line.length >= 1, 'and never falls silent');
  // Two of one artist don't come right after each other while there are others.
  for (const key of ['you', 'sound:hip hop', 'mix']) { const by = (await on(key)).line.map((t) => t.artist.handle); assert.ok(by.every((x, i) => i === 0 || x !== by[i - 1]), `${key}: ${by}`); }
  const s = await on(`song:${songs[0]}`);
  assert.deepEqual([s.line[0].id, s.station.name], [songs[0], 'Like “uk drill 0.0”']);
  const a = await on('artist:artist2');
  assert.ok(a.line[0].artist.handle === 'artist2' && a.line.some((t) => t.artist.handle !== 'artist2') && a.line.filter((t) => t.artist.handle === 'artist2').length <= 2);
  for (const bad of ['sound:nothing', 'artist:nobody', 'song:t_nothing', 'list:l_x', 'what', 'energy:9', '']) assert.equal((await w.get(`/v1/radio/station?key=${bad}`, me)).status, 404, bad);
  // By hand: only what the team put in, and it says so.
  const pl = (await w.post('/v1/playlists', boss, { title: 'Sunday', official: true })).body.playlist.id;
  for (const id of [songs[4], songs[6], songs[7], songs[0]]) await w.put(`/v1/playlists/${pl}/tracks/${id}`, boss);
  const own = (await w.post('/v1/playlists', people[0], { title: 'Mine' })).body.playlist.id;
  const l = await on(`list:${pl}`);
  assert.deepEqual([l.station.by, l.line.map((t) => t.id).sort(), Object.values(l.why).every((x) => x.kind === 'team')], ['team', [songs[4], songs[6], songs[7], songs[0]].sort(), true]);
  assert.equal((await w.get(`/v1/radio/station?key=list:${own}`, me)).status, 404);
  assert.ok((await w.get('/v1/radio/stations', me)).body.groups.find((g) => g.id === 'team').stations.some((x) => x.key === `list:${pl}`));
  // Explicit songs stay out for who wants that, and for an account with an age hold whatever it asks.
  w.env.DB.db.exec(`UPDATE tracks SET explicit = 1 WHERE id IN ('${songs[0]}', '${songs[1]}')`); cold(w); w.advance(11 * 60_000);
  assert.ok((await on('sound:drill')).line.some((t) => t.explicit));
  await w.put('/v1/listen/settings', me, { clean: true });
  assert.ok(!(await on('sound:drill')).line.some((t) => t.explicit));
  const young = await w.user('held'); w.env.DB.db.exec(`UPDATE users SET age_hold = 1 WHERE id = '${young.id}'`);
  assert.ok(!(await on('sound:drill', '', young)).line.some((t) => t.explicit));
  assert.deepEqual((({ personal, clean, fixed }) => [personal, clean, fixed])((await w.put('/v1/listen/settings', young, { personal: true, clean: false })).body), [false, true, true]);
  // Listening to a station is a play and nobody climbs a chart by it.
  await w.post(`/v1/tracks/${songs[2]}/play`, me, { source: 'radio' });
  assert.deepEqual(w.sql(`SELECT plays_n, boost_plays_n FROM tracks WHERE id = ?`, songs[2]), Object.assign(Object.create(null), { plays_n: 1, boost_plays_n: 1 }));
  fine(w);
});

test('what somebody likes: worked out from listens, in words, off, reset, and more or less of something', async () => {
  const { w, people, songs, boss } = await town([[drill, drill], [trap, trap], [folk, folk], [gospel, gospel], [drill, trap], [folk, gospel], [drill, folk]]), me = await w.user('ears');
  const settings = async () => (await w.get('/v1/listen/settings', me)).body;
  assert.deepEqual((({ personal, taste }) => [personal, taste])(await settings()), [true, []]);
  for (const id of [songs[0], songs[1], songs[8]]) { await w.post(`/v1/tracks/${id}/play`, me, {}); await w.put(`/v1/tracks/${id}/like`, me); }
  w.advance(7 * HOUR);
  const s = await settings();
  assert.deepEqual([s.taste.some((x) => x.key === 'sound:uk drill'), s.taste.some((x) => x.key === 'mood:dark'), s.taste.some((x) => x.facet === 'writing' || x.facet === 'language')], [true, true, false]);
  const home = (await w.get('/v1/listen', me)).body;
  assert.equal(home.again.length, 3);
  assert.ok(home.you.line.slice(0, 3).some((t) => t.sound.includes('uk drill') || t.sound.includes('trap')));
  assert.ok(Object.values(home.you.why).some((x) => /like what you play|heard|change|but also/.test(x.text)));
  assert.ok(home.because.track.youLiked && home.artists.length && !home.artists.some((a) => a.person.id === me.id));
  // Less of somebody is none of theirs; less of a sound is less of it; more is more.
  await w.put('/v1/listen/settings', me, { want: `by:${people[4].id}`, says: 'less' });
  await w.put('/v1/listen/settings', me, { want: 'sound:gospel', says: 'more' });
  assert.equal((await w.put('/v1/listen/settings', me, { want: 'sound:nothing', says: 'more' })).body.error, 'bad_want');
  const st = (await w.get('/v1/radio/station?key=you', me)).body;
  assert.ok(!st.line.some((t) => t.artist.handle === 'artist4'));
  assert.deepEqual((await settings()).less.map((x) => x.person.handle), ['artist4']);
  // Off: what was worked out is gone, nothing is worked out any more, and it still plays.
  await w.put('/v1/listen/settings', me, { personal: false });
  assert.equal(w.sql(`SELECT taste FROM listening WHERE user_id = ?`, me.id).taste, '');
  w.advance(DAY); const off = (await w.get('/v1/listen', me)).body;
  assert.deepEqual([off.personal, off.because, off.artists, off.you.line.length > 5, w.sql(`SELECT taste FROM listening WHERE user_id = ?`, me.id).taste], [false, null, [], true, '']);
  assert.ok(!Object.values(off.you.why).some((x) => /you play/.test(x.text)));
  // On again and started over: nothing from before counts, though the likes are still theirs.
  await w.put('/v1/listen/settings', me, { personal: true });
  assert.ok((await settings()).taste.length);
  const again = await w.del('/v1/listen/taste', me);
  assert.deepEqual([again.body.taste, again.body.more, again.body.less], [[], [], []]);
  w.advance(DAY); assert.deepEqual((await settings()).taste, []);
  assert.equal((await w.get('/v1/listen/liked', me)).body.tracks.length, 3);
  // The list of what was played can be emptied; the artists' counts stay.
  assert.equal((await w.get('/v1/listen/history', me)).body.plays.length, 3);
  assert.equal((await w.get('/v1/listen/history', boss)).body.plays.length, 0);
  await w.del('/v1/listen/history', me);
  assert.equal((await w.get('/v1/listen/history', me)).body.plays.length, 0);
  assert.equal(w.sql(`SELECT plays_n n FROM tracks WHERE id = ?`, songs[0]).n, 1);
  // With the account goes all of it.
  await w.put(`/v1/tracks/${songs[0]}/music/says`, me, { facet: 'mood', term: 'cold', yes: true });
  await w.post('/v1/me/confirm', me, { key: keyOf('test-pass-123') });
  assert.equal((await w.del('/v1/me', me)).status, 200);
  assert.deepEqual([w.sql(`SELECT COUNT(*) n FROM listening`).n, w.sql(`SELECT COUNT(*) n FROM music_says`).n], [0, 0]);
  fine(w);
});

test('looking around: words that have songs, what is near them, and the newest', async () => {
  const { w, songs, boss } = await town([drill, drill, trap, folk, gospel]);
  const lists = (await w.get('/v1/explore', boss)).body.lists, sound = lists.find((l) => l.facet === 'sound');
  assert.deepEqual(sound.words.find((x) => x.term === 'hip hop').songs, 3);
  assert.ok(!sound.words.some((x) => x.term === 'jazz'));
  const e = (await w.get('/v1/explore?facet=sound&term=hiphop', boss)).body;
  assert.deepEqual([e.word.term, e.under.map((x) => x.term).sort(), e.tracks.length], ['hip hop', ['drill', 'trap'], 3]);
  const n = (await w.get('/v1/explore?facet=sound&term=drill&sort=new', boss)).body;
  assert.deepEqual(n.tracks.map((t) => t.id), [songs[1], songs[0]]);
  assert.equal((await w.get('/v1/explore?facet=sound&term=nope', boss)).status, 404);
  const p = (await w.get('/v1/users/artist0/music', boss)).body;
  assert.deepEqual([p.words[0].term, p.station, p.artists[0].person.handle], ['uk drill', 'artist:artist0', 'artist1']);
  const words = (await w.get('/v1/music/words')).body;
  assert.deepEqual(words.lists.map((l) => l.facet), Object.keys(FACETS));
});

test('Barvis: what he took a song for is kept once and used everywhere, a tag comes before it, and listening asks no model', async () => {
  const w = world(), boss = await w.user('boss'); let asked = 0;
  const id = await w.track(boss, 'One', 180_000, {});
  w.env.DB.db.exec(`INSERT INTO barvis_notes (id, track_id, user_id, kind, why, state, created_at, due_at) VALUES ('bv_1', '${id}', '${boss.id}', 'short', 'member', 'waiting', 0, 0)`);
  await catchUp(w.env);
  w.env.DB.db.exec(`UPDATE barvis_notes SET state = 'done', done_at = 5, result = '${JSON.stringify({ good: [], fix: [], puzzled: [], unsure: [], guess: { v: 1, sound: ['jazz'], writing: ['love', 'nonsense'] } })}' WHERE id = 'bv_1'`);
  assert.equal(w.sql(`SELECT stale FROM music_profiles WHERE of_id = ?`, id).stale, 1);
  w.env.AI = { run() { asked++; throw new Error('no'); } };
  const m = (await w.get(`/v1/tracks/${id}/music`, boss)).body.music;
  assert.deepEqual(m.words.map((x) => [x.term, x.sources[0].source, x.sources[0].version]), [['jazz', 'barvis', 'barvis1'], ['love', 'barvis', 'barvis1']]);
  await w.patch(`/v1/tracks/${id}`, boss, { sound: ['blues'] });
  assert.deepEqual((await w.get(`/v1/tracks/${id}/music`, boss)).body.music.words.filter((x) => x.facet === 'sound').map((x) => [x.term, x.sources[0].source]), [['blues', 'artist']]);
  for (const url of ['/v1/listen', '/v1/radio', '/v1/radio/stations', '/v1/radio/station?key=you', `/v1/tracks/${id}/related`, '/v1/explore', '/v1/beats/match', '/v1/users/boss/music']) assert.equal((await w.get(url, boss)).status, 200, url);
  assert.equal(asked, 0);
});

const RECIPE = 'deivox-beat 2;style=Trap;base=48213,0,45,Full,Dark,4,3,140,6,Harmonic,Drill~40,Rap,-;keep.Harmony=5,0,45,Full,Dark,4,3,140,6,Harmonic,Drill~40,Rap,-;lock=Chords';
const MADE = { v: 1, recipe: RECIPE, engine: 1, bpm: 140, key: 'F# harmonic minor', meter: '4/4', crowd: 22, sections: [{ name: 'Intro', bar: 0, bars: 4 }, { name: 'Hook', bar: 4, bars: 8 }, { name: 'Nonsense', bar: 1, bars: 1 }], sounds: ['Grand piano', 'Slide 808 dirty', 'Dark choir', 'Ufo'], prints: { Drums: '11', Bass: '12', Melody: '13', Chords: '14' }, clear: true };

test('a beat from the beat maker: what it is comes from its recipe, it is marked as made, and twins are seen', async () => {
  assert.deepEqual([readRecipe('deivox-beat 3;style=Trap'), readRecipe('hello'), readRecipe(RECIPE.replace('Trap', 'Jazz'))], [null, null, null]);
  const w = world(), boss = await w.user('boss'), ann = await w.user('ann');
  const beat = async (u, title, made) => { const id = (await w.post('/v1/beats', u, { title, durationMs: 60_000, rightsOk: true })).body.id; w.env.DB.db.exec(`UPDATE beats SET status = 'live', live_at = ${w.now()} WHERE id = '${id}'`); const r = made && await w.put(`/v1/beats/${id}/music`, u, { made }); return [id, r]; };
  const [a, r] = await beat(boss, 'One', MADE), m = r.body.music, has = (f) => m.words.filter((x) => x.facet === f).map((x) => x.term).sort();
  assert.deepEqual([has('sound'), has('mood'), has('instrument'), has('voice')], [['drill', 'trap'], ['dark'], ['808', 'choir sound', 'piano'], ['instrumental']]);
  assert.deepEqual([m.made.by, m.made.clear, m.made.twins, m.made.recipe], ['beat maker 2.1', true, 0, RECIPE]);
  assert.deepEqual([m.pocket.bpm, m.pocket.syllables, m.pocket.room, m.pocket.parts], [140, [7, 10], 0.78, [{ name: 'Intro', bar: 0, bars: 4 }, { name: 'Hook', bar: 4, bars: 8 }]]);
  assert.ok(m.words.every((x) => x.sources.every((s) => s.source === 'generated')));
  const [b, q] = await beat(ann, 'Two', { ...MADE, prints: { ...MADE.prints, Chords: '99' } });
  assert.equal(q.body.music.made.twins, 1);
  assert.equal((await w.get(`/v1/beats/${a}/music`, ann)).body.music.made.recipe, undefined, 'a recipe is its maker’s');
  for (const bad of [{ ...MADE, v: 2 }, { ...MADE, recipe: 'deivox-beat 2;style=Trap' }, { ...MADE, bpm: 0 }, 'x']) assert.equal((await w.put(`/v1/beats/${a}/music`, boss, { made: bad })).status, 400);
  assert.equal((await w.put(`/v1/beats/${a}/music`, ann, { made: MADE })).body.error, 'not_yours');
  // Beats that go with a song, a beat and what somebody makes.
  const song = await w.track(ann, 'S', 60_000, { sound: ['trap'] });
  for (const url of [`track=${song}`, `like=${a}`, '']) { const x = (await w.get(`/v1/beats/match?${url}`, ann)).body; assert.ok(x.beats.some((y) => y.id === b || y.id === a), url); }
  assert.equal((await w.get(`/v1/beats/match?like=${a}`, ann)).body.beats.some((x) => x.id === a), false);
  // The studio's hands are off it: taken away again, nothing says it was made.
  assert.equal((await w.put(`/v1/beats/${a}/music`, boss, { made: null })).body.music.made, null);
  await w.del(`/v1/beats/${b}`, ann);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM music_facts WHERE of_id = ?`, b).n, 0);
  assert.equal(pocketOf({ x: {}, n: {} }), null);
});

test('Deivox Radio: not only the chart, the new get a turn, and every song says why it is on', async () => {
  const { w, songs, boss, people } = await town([drill, trap, folk]);
  await w.put(`/v1/radio/${songs[0]}`, boss, { note: 'This one' }); cold(w);
  const r = (await w.get('/v1/radio', people[1])).body;
  assert.deepEqual(r.line.map((t) => t.id).sort(), [...songs].sort());
  assert.deepEqual([r.why[songs[0]].kind, r.why[songs[1]].kind, Object.keys(r.picks)], ['team', 'fresh', [songs[0]]]);
  await w.del(`/v1/tracks/${songs[2]}`, people[2]);
  assert.ok(!(await w.get('/v1/radio', people[1])).body.line.some((t) => t.id === songs[2]), 'gone at once');
});
