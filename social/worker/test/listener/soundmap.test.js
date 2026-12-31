// The sound map from the device to Barvis: a wrong one is worse than none, a
// song goes up either way, and the owner can see how often it fails and why.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from '../harness.js';
import { cleanMap, outcomeOf, wrongWith } from '../../src/listener/map.js';

/** Facts as a device sends them, map included, for a song that goes [loud(s)] dB. */
function heard(seconds = 60, loud = (s) => (s < 20 ? -20 : -10), more = {}) {
  const rows = Array.from({ length: seconds }, (_, s) => [2 * loud(s) + 74, 2 * loud(s) + 90, 2 * loud(s) + 80, 2 * loud(s) + 60, -18]);
  const curve = Array.from({ length: seconds - 2 }, (_, s) => Math.round(10 * Math.log10((10 ** (loud(s) / 10) + 10 ** (loud(s + 1) / 10) + 10 ** (loud(s + 2) / 10)) / 3)));
  // Low against top is 15 dB in the rows, and so it is in the bands.
  return { v: 1, seconds, lufs: -11, peakDb: -1, spread: 9, curve, silentStart: 0, silentEnd: 0, gaps: [], endDb: -20, floorDb: -30, hiss: 0, bands: [-4.5, -4.5, -8, -9, -14, -19.5, -19.5], sideDb: -9, corr: 0.8, leftRight: 0, clipped: [], map: { v: 1, rows }, ...more };
}
const wrong = (f, durationMs) => wrongWith(f.map, { seconds: f.seconds, durationMs, curve: f.curve, bands: f.bands });
const change = (f, rows) => ({ ...f, map: { v: 1, rows: rows(f.map.rows) } });

test('a map that doesn’t go with the song is caught', () => {
  const f = heard();
  assert.equal(wrong(f, 60_400), null);
  assert.equal(wrong(f, 90_000), 'length', 'another song’s, or half of this one');
  assert.equal(wrong(change(f, (r) => r.slice(0, 40)), 60_000), 'length');
  for (const [name, rows] of Object.entries({
    'the wrong way round': (r) => [...r].reverse(), 'stuck after a while': (r) => r.map((x, i) => (i > 10 ? r[10] : x)), 'gone quiet half way': (r) => r.map((x, i) => (i > 35 ? [-240, -240, -240, -240, 0] : x)),
    'low and top swapped': (r) => r.map(([a, b, c, d, e]) => [a, d, c, b, e]),
  })) assert.equal(wrong(change(f, rows), 60_000), 'implausible', name);
  for (const rows of [(r) => r.map((x) => [...x, 0]), (r) => r.map((x) => x.map(String)), (r) => r.map((x, i) => (i ? x : [null, 0, 0, 0, 0])), () => Array(100_000).fill([0, 0, 0, 0, 0]), () => 'x']) assert.equal(wrong(change(f, rows), 60_000), 'shape');
  // Long silence and a quiet way in are no reason to doubt it.
  assert.equal(wrong(heard(80, (s) => (s < 40 ? -45 : s > 60 && s < 66 ? -80 : -12)), 80_000), null);
  assert.equal(cleanMap(change(f, (r) => [...r].reverse()).map, 60, { curve: f.curve }), null);
});

test('worked, failed or missing', () => {
  const f = heard(), app = { app: '0.1.0-beta.6', on: 'android' }, from = { app: '0.1.0-beta.6', platform: 'android' }, { map, ...rest } = f;
  assert.deepEqual(outcomeOf(f, { why: '', ...app }, 60_000), { state: 'worked', why: '', ...from });
  assert.deepEqual(outcomeOf(f, { why: '', ...app }, 200_000), { state: 'failed', why: 'length', ...from });
  assert.deepEqual(outcomeOf(rest, { why: 'memory', ...app }, 60_000), { state: 'failed', why: 'memory', ...from });
  assert.deepEqual(outcomeOf(null, { why: 'load', ...app }, 60_000), { state: 'failed', why: 'load', ...from });
  assert.deepEqual(outcomeOf(null, { why: 'silent', ...app }, 60_000), { state: 'missing', why: 'silent', ...from });
  // From before there were maps: not a failure.
  for (const x of [undefined, null, 'x', 7]) assert.deepEqual(outcomeOf(rest, x, 60_000), { state: 'missing', why: 'older app', app: '', platform: '' });
  // Nothing a device makes up is written down.
  assert.deepEqual(outcomeOf(null, { why: 'my song Moving', app: '<b>me@x.com</b>', on: 'toaster' }, 60_000), { state: 'failed', why: 'code', app: '', platform: '' });
});

test('every post goes up, and the owner sees the count', async () => {
  const w = world(); w.env.BARVIS_LEADS = 'true';
  const boss = await w.user('boss'), ann = await w.user('ann');
  w.env.DB.db.prepare(`UPDATE users SET owner = 1, role = 'admin' WHERE id = ?`).run(boss.id);
  const app = { app: '0.1.0', on: 'android', tries: 1 }, { map, ...rest } = heard();
  const post = async (o) => { const r = await w.post('/v1/tracks', ann, { title: 'One', durationMs: 60_000, ...o }); assert.equal(r.status, 201, JSON.stringify(r.body)); return JSON.parse(w.sql('SELECT facts FROM tracks WHERE id = ?', r.body.id).facts || 'null'); };
  assert.ok((await post({ facts: heard(), mapped: { why: '', ...app } })).map);
  assert.equal((await post({ facts: change(heard(), (r) => [...r].reverse()), mapped: { why: '', ...app } })).map, undefined);
  assert.equal((await post({ facts: rest, mapped: { why: 'code', ...app, tries: 2 } })).lufs, -11, 'the rest is kept');
  assert.equal(await post({ mapped: { why: 'load', app: '', on: 'web' } }), null);
  await post({ facts: rest }); await post({ mapped: { why: 'short', ...app } });
  const m = (await w.get('/v1/admin/stats', boss)).body.maps;
  assert.deepEqual([m.worked, m.failed, m.missing], [1, 3, 2]);
  assert.deepEqual(m.why.map((x) => `${x.state}: ${x.text} (${x.from}) ${x.n}`).sort(), ['failed: didn\'t fit what else was measured (Android 0.1.0) 1', "failed: the measuring broke off (Android 0.1.0) 1", "failed: the measuring part didn't load (website) 1", 'missing: an app from before there were maps () 1', 'missing: under five seconds (Android 0.1.0) 1'].sort());
  // Nothing of the song or the artist is in the count, and nobody but the owner gets it.
  assert.deepEqual(w.env.DB.db.prepare(`SELECT name FROM pragma_table_info('sound_maps')`).all().map((x) => x.name), ['day', 'state', 'why', 'app', 'platform', 'n']);
  w.env.DB.db.prepare(`UPDATE users SET role = 'admin' WHERE id = ?`).run(ann.id);
  assert.equal((await w.get('/v1/admin/stats', ann)).body.maps, undefined);
  // The count can't stop a post either.
  w.env.DB.db.exec('DROP TABLE sound_maps'); const was = console.error; console.error = () => {}; await post({ facts: heard(), mapped: { why: '', ...app } }); console.error = was;
});

test('each way it can fail is written down as what it was, from the phone and from the website', async () => {
  const w = world(); w.env.BARVIS_LEADS = 'true';
  const ann = await w.user('ann'), was = console.warn; console.warn = () => {};
  const f = heard(), { map, ...rest } = f, wrongs = { shape: change(f, (r) => r.map((x) => x.slice(1))), length: change(f, (r) => r.slice(0, 40)), implausible: change(f, (r) => [...r].reverse()) };
  const ways = [...['time', 'memory', 'damaged', 'code', 'load'].map((why) => [why, why, 'failed', null]), ...Object.entries(wrongs).map(([why, facts]) => [why, '', 'failed', facts]), ['short', 'short', 'missing', null], ['silent', 'silent', 'missing', null], ['', '', 'worked', f]];
  for (const on of ['android', 'web']) for (const [why, said, state, facts] of ways) {
    w.env.DB.db.exec('DELETE FROM sound_maps');
    const r = await w.post('/v1/tracks', ann, { title: 'One', durationMs: 60_000, facts, mapped: { why: said, app: '0.1.0', on, tries: 1 } });
    assert.equal(r.status, 201, `${on} ${why}`);
    const { day, ...row } = w.env.DB.db.prepare('SELECT * FROM sound_maps').get();
    assert.deepEqual({ ...row }, { state, why, app: '0.1.0', platform: on, n: 1 });
    w.env.DB.db.prepare('UPDATE tracks SET created_at = 0 WHERE id = ?').run(r.body.id);
  }
  console.warn = was;
});

test('off, nothing is counted and nothing is kept', async () => {
  const w = world(), ann = await w.user('ann'), r = await w.post('/v1/tracks', ann, { title: 'One', durationMs: 60_000, facts: heard(), mapped: { why: '', app: '1', on: 'web' } });
  assert.equal(r.status, 201); assert.equal(w.sql('SELECT COUNT(*) n FROM sound_maps').n, 0);
  assert.equal(JSON.parse(w.sql('SELECT facts FROM tracks WHERE id = ?', r.body.id).facts).map, undefined);
});
