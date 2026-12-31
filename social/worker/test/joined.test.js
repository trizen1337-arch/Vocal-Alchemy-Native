// Where Listener Mode, the staff's roles, the safety desk and the quiet pages meet. Each has tests of its own;
// these are about what none of them could know of the others while they were built apart.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import { keyOf, world } from './harness.js';
import { FakeR2, oggOpus } from './fakes.js';
import { catchUp } from '../src/music/profile.js';
import { makeKeys } from '../../../web/public/js/hold.js';

const DAY = 86400_000, { locks } = await makeKeys();

/** Everything switched on: an owner, an admin, a mod, a parent, somebody who listens, and six artists with a song or two each. */
async function town(vars = {}) {
  const w = world({ FAMILY_PAGES: 'true', SAFETY_DESK: 'true', HOLD: new FakeR2(), HOLD_PUBLIC_KEY: locks, ...vars });
  const boss = await w.user('boss'); w.lockOwner();
  const [admin, mod, fan, mum] = [await w.user('admin'), await w.user('modone'), await w.user('fan'), await w.user('mumofkay')];
  await w.post('/v1/admin/roles', boss, { handle: 'admin', role: 'admin' });
  await w.post('/v1/admin/roles', boss, { handle: 'modone', role: 'mod' });
  const artists = [], songs = [];
  for (let i = 0; i < 6; i++) {
    const u = await w.user(`artist${i}`); artists.push(u);
    for (let j = 0; j < 2; j++) { songs.push(await w.track(u, `Trap ${i}.${j}`, 60_000, { sound: ['trap'] })); await w.put(`/v1/tracks/${songs.at(-1)}/music`, u, { mood: ['dark'] }); w.advance(60_000); }
  }
  w.advance(10 * DAY);
  await catchUp(w.env, 200);
  const fresh = () => w.env.DB.db.prepare(`UPDATE sessions SET confirmed_at = ?`).run(w.now());
  fresh();
  const music = (u, key) => w.put(`/v1/admin/editorial/${u.handle}`, boss, { kind: 'permission', key, enabled: true });
  return { w, boss, admin, mod, fan, mum, artists, songs, fresh, music };
}
/** Everywhere a listener meets songs without having asked for one of them. */
const PLACES = (song, artist) => ['/v1/radio', '/v1/radio/stations', '/v1/listen', '/v1/listen/history', '/v1/listen/liked', '/v1/listen/settings', '/v1/explore', '/v1/explore?facet=sound&term=trap', '/v1/explore?facet=sound&term=trap&sort=new',
  ...['you', 'week', 'new', 'mix', 'sound:trap', 'mood:dark', `song:${song}`, `artist:${artist}`].map((k) => `/v1/radio/station?key=${encodeURIComponent(k)}`), `/v1/tracks/${song}/related`, `/v1/users/${artist}/music`, '/v1/beats/match', '/v1/feed', '/v1/discover', '/v1/search?q=trap', '/v1/top/songs?when=now', '/v1/top/songs?when=all'];

test('a song the safety desk has is gone from every station, suggestion and list at once, and comes back when it is put back', async () => {
  const { w, boss, fan, artists, songs, fresh } = await town(), [gone, other] = [songs[0], songs[2]];
  const listen = async (id) => { const r = await w.post(`/v1/tracks/${id}/play`, fan, { ms: 60_000, positionMs: 60_000, finished: true }); assert.ok(r.status < 300, JSON.stringify(r.body)); };
  await listen(gone); await listen(other);
  assert.ok((await w.put(`/v1/tracks/${gone}/like`, fan)).status < 300);
  const where = async () => { const out = []; for (const p of PLACES(other, 'artist0')) { const r = await w.get(p, fan); assert.ok([200, 404].includes(r.status), `${p}: ${r.status}`); if (JSON.stringify(r.body).includes(gone)) out.push(p); } return out; };
  // Every list has it first, and what is kept for some minutes is kept by now.
  const before = await where();
  for (const p of ['/v1/listen/history', '/v1/listen/liked', '/v1/explore?facet=sound&term=trap&sort=new']) assert.ok(before.includes(p), `${p} never had it: ${before}`);
  assert.ok(before.some((p) => p.includes('station')), String(before));
  assert.equal((await w.post('/v1/reports', artists[5], { targetType: 'track', targetId: gone, reason: 'child_safety' })).body.hidden, true);
  assert.deepEqual(await where(), []);
  assert.equal((await w.get(`/v1/radio/station?key=song:${gone}`, fan)).status, 404);
  for (const u of [boss, fan, artists[0]]) {
    assert.equal((await w.get(`/v1/tracks/${gone}/music`, u)).status, 404);
    assert.equal((await w.get(`/v1/tracks/${gone}/music/history`, u)).status, 404);
    assert.equal((await w.put(`/v1/tracks/${gone}/music`, u, { as: 'curator', is: { mood: ['calm'] } })).status, 404);
  }
  fresh();
  const [hold] = (await w.get('/v1/safety/holds', boss)).body.items;
  assert.equal((await w.post(`/v1/safety/holds/${hold.id}`, boss, { do: 'release' })).status, 200);
  const after = await where();
  for (const p of ['/v1/listen/history', '/v1/listen/liked']) assert.ok(after.includes(p), p);
});

test('reported for good, nothing of what the song was like is left, and whoever posted it holds no role any more', async () => {
  const { w, boss, artists, songs, fresh, music } = await town(), [bad] = artists;
  await w.post('/v1/admin/roles', boss, { handle: bad.handle, role: 'mod' });
  assert.equal((await music(bad, 'curator')).status, 200);
  await w.post('/v1/reports', artists[1], { targetType: 'track', targetId: songs[0], reason: 'child_safety' });
  fresh();
  const [hold] = (await w.get('/v1/safety/holds', boss)).body.items;
  assert.equal((await w.post(`/v1/safety/holds/${hold.id}`, boss, { do: 'report', reportNo: 'CT-1234' })).status, 200);
  for (const t of ['music_facts', 'music_history', 'music_profiles']) assert.equal(w.sql(`SELECT COUNT(*) n FROM ${t} WHERE of_id = ?`, songs[0]).n, 0, t);
  assert.deepEqual({ ...w.sql(`SELECT banned, role FROM users WHERE id = ?`, bad.id) }, { banned: 1, role: 'user' });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM editorial_assignments WHERE user_id = ? AND kind = 'permission'`, bad.id).n, 0);
  // Let back in by the owner, they are a member and nothing more.
  assert.equal((await w.post('/v1/admin/actions', boss, { action: 'unban', targetType: 'user', targetId: bad.id })).status, 200);
  const back = { token: (await w.post('/v1/login', null, { handle: bad.handle, key: keyOf('test-pass-123') })).body.token }, me = (await w.get('/v1/me', back)).body.user;
  assert.deepEqual([me.role, me.canCurate], ['user', false]);
});

test('a quiet song is on no station and in no suggestion, list, taste or profile, also not for whoever posted it', async () => {
  const { w, boss, mum, fan, songs } = await town();
  assert.equal((await w.post('/v1/admin/quiet', boss, { handle: 'mumofkay', on: true })).status, 200);
  const page = (await w.post('/v1/quiet/pages', mum, { name: 'Little Comet', look: 2 })).body.page;
  const c = (await w.post(`/v1/quiet/pages/${page.id}/songs`, mum, { title: 'Moon Boots', durationMs: 60_000, agreed: true })).body;
  assert.equal((await w.call('PUT', c.audioUpload, { token: mum.token, bytes: oggOpus(2500), headers: { 'content-type': 'audio/ogg' } })).status, 200);
  const path = new URL(page.link).pathname;
  assert.equal((await w.get(`${path}/${c.id}`)).status, 200);
  assert.equal((await w.post(`${path}/${c.id}/heard`)).status, 200);
  await catchUp(w.env, 200);
  for (const u of [mum, fan, boss]) for (const p of [...PLACES(songs[0], 'mumofkay'), `/v1/users/mumofkay`]) {
    const said = JSON.stringify((await w.get(p, u)).body);
    for (const x of [c.id, page.id, 'Moon Boots', 'Little Comet', path]) assert.ok(!said.includes(x), `${p} tells ${u.handle} of ${x}`);
  }
  for (const p of [`/v1/tracks/${c.id}/music`, `/v1/tracks/${c.id}/related`, `/v1/radio/station?key=song:${c.id}`]) assert.equal((await w.get(p, mum)).status, 404, p);
  for (const p of [`/v1/radio/${c.id}`]) assert.equal((await w.put(p, boss, {})).status, 404);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM music_profiles WHERE of_id = ?`, c.id).n, 0);
});

test('nobody decides about their own song: radio, our playlists and what it sounds like, the owner and curators included', async () => {
  const { w, boss, mod, artists, songs, music } = await town(), [cur, second] = artists;
  await music(cur, 'curator');
  const bossSong = await w.track(boss, 'Mine', 60_000, { sound: ['trap'] }), modSong = await w.track(mod, 'Also mine', 60_000);
  const list = (await w.post('/v1/playlists', mod, { title: 'Fresh', trackId: songs[4], official: true })).body.playlist.id;
  for (const [u, own] of [[boss, bossSong], [mod, modSong]]) {
    for (const r of [await w.put(`/v1/radio/${own}`, u, {}), await w.put(`/v1/playlists/${list}/tracks/${own}`, u), await w.put(`/v1/tracks/${own}/music`, u, { as: 'curator', is: { mood: ['dark'] } })]) assert.deepEqual([r.status, r.body.error], [403, 'own_work'], u.handle);
    assert.equal((await w.put(`/v1/radio/${songs[2]}`, u, {})).status < 300, true);
  }
  assert.equal((await w.put(`/v1/tracks/${songs[0]}/music`, cur, { as: 'curator', is: { mood: ['calm'] } })).body.error, 'own_work');
  assert.equal((await w.put(`/v1/tracks/${songs[2]}/music`, second, { as: 'curator', is: { mood: ['calm'] } })).body.error, 'team_only');
  // The station of that playlist plays what is in it and nothing else.
  assert.deepEqual((await w.get(`/v1/radio/station?key=list:${list}`, second)).body.line.map((t) => t.id), [songs[4]]);
});

test('what a curator or the team says a song sounds like stands in the record, once and only when it changed something', async () => {
  const { w, boss, mod, artists, songs, music } = await town(), cur = artists[0], lines = async () => (await w.get('/v1/admin/log', boss)).body.items.filter((x) => x.action === 'music').map((x) => [x.by, x.type, x.targetId, x.name]);
  await music(cur, 'curator');
  assert.equal((await w.put(`/v1/tracks/${songs[2]}/music`, cur, { as: 'curator', is: { mood: ['calm'] }, not: { mood: ['dark'] } })).status, 200);
  assert.equal((await w.put(`/v1/tracks/${songs[2]}/music`, cur, { as: 'curator', is: { mood: ['calm'] }, not: { mood: ['dark'] } })).status, 200);
  assert.deepEqual(await lines(), [['artist0', 'track', songs[2], 'Trap 1.0']]);
  // An artist on their own song leaves none: that isn't the team.
  await w.put(`/v1/tracks/${songs[0]}/music`, cur, { mood: ['happy'] });
  assert.equal((await lines()).length, 1);
  // Somebody whose age is being looked at has no part in it until that is settled.
  w.env.DB.db.exec(`UPDATE users SET age_hold = 1 WHERE handle IN ('modone', 'artist0')`);
  for (const u of [mod, cur]) assert.ok((await w.put(`/v1/tracks/${songs[4]}/music`, u, { as: 'curator', is: { mood: ['calm'] } })).status === 403, u.handle);
});

test('all migrations run in order on an empty database and on one that stands where the live one does, and end the same', () => {
  const dir = new URL('../migrations/', import.meta.url), files = readdirSync(dir).filter((f) => f.endsWith('.sql')).sort(), sql = (f) => readFileSync(new URL(f, dir), 'utf8');
  assert.deepEqual(files.map((f) => Number(f.slice(0, 4))), files.map((_, i) => i + 1), 'a number is missing or there twice');
  const shape = (db) => db.prepare(`SELECT type, name, tbl_name, sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' ORDER BY type, name`).all().map((r) => ({ ...r }));
  const empty = new DatabaseSync(':memory:'); for (const f of files) empty.exec(sql(f));
  const live = new DatabaseSync(':memory:'), at = files.findIndex((f) => f.startsWith('0037')) + 1;
  for (const f of files.slice(0, at)) live.exec(sql(f));
  // People, songs, likes and listens from before, which have to be there afterwards as they were.
  const fill = (table, rows) => {
    const cols = live.prepare(`PRAGMA table_info(${table})`).all();
    for (const row of rows) {
      const all = { ...Object.fromEntries(cols.filter((c) => c.notnull && c.dflt_value === null && !(c.name in row)).map((c) => [c.name, /INT|REAL/i.test(c.type) ? 1 : `${table}-${row.id ?? row.track_id}-${c.name}`])), ...row }, keys = Object.keys(all);
      live.prepare(`INSERT INTO ${table} (${keys.join(', ')}) VALUES (${keys.map(() => '?').join(', ')})`).run(...Object.values(all));
    }
  };
  fill('users', [{ id: 'u_1', handle: 'one' }, { id: 'u_2', handle: 'two' }]);
  fill('tracks', [{ id: 't_1', user_id: 'u_1', status: 'live', title: 'Old' }, { id: 't_2', user_id: 'u_2', status: 'live', title: 'Older' }]);
  fill('likes', [{ user_id: 'u_2', track_id: 't_1' }]);
  const TABLES = ['users', 'tracks', 'likes'], keep = () => Object.fromEntries(TABLES.map((t) => [t, live.prepare(`SELECT * FROM ${t} ORDER BY rowid`).all().map((r) => ({ ...r }))])), before = keep();
  for (const f of files.slice(at)) live.exec(sql(f));
  const after = keep();
  for (const t of TABLES) before[t].forEach((r, i) => { for (const [k, v] of Object.entries(r)) assert.equal(after[t][i][k], v, `${t}.${k}`); });
  assert.deepEqual(shape(live), shape(empty));
  for (const db of [live, empty]) { assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check, 'ok'); assert.deepEqual(db.prepare('PRAGMA foreign_key_check').all(), []); }
});
