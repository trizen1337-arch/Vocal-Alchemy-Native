// Songs that come in pieces, and what counts towards a day.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';

const HOUR = 3600_000;
const draft = async (w, u, more = {}) => (await w.post('/v1/tracks', u, { title: 'x', durationMs: 60_000, ...more })).body.id;
const piece = (w, u, at, size, bytes, path) => w.call('PUT', `${path}/piece?at=${at}&size=${size}`, { token: u.token, bytes, headers: { 'content-type': 'application/octet-stream' } });
const used = (w) => w.sql(`SELECT bytes b FROM usage WHERE who = '*'`)?.b ?? 0;
const real = (w) => [...w.env.MEDIA.objects.values()].reduce((a, o) => a + o.bytes.length, 0);

test('a song in pieces is the song it was, a lost answer costs nothing, and no space is left behind', async () => {
  const w = world(), a = await w.user('ann'), all = oggOpus(9000), id = await draft(w, a), at = `/v1/tracks/${id}/audio`;
  const so = async () => (await w.get(`${at}/piece?size=9000`, a)).body.got;
  assert.equal(await so(), 0);
  assert.deepEqual((await piece(w, a, 0, 9000, all.slice(0, 4000), at)).body, { got: 4000 });
  assert.equal(await so(), 4000);
  // Sent once more, because the answer was lost; and one from too far on.
  assert.deepEqual((await piece(w, a, 0, 9000, all.slice(0, 4000), at)).body, { got: 4000 });
  assert.deepEqual((await piece(w, a, 6000, 9000, all.slice(6000), at)).body, { got: 4000 });
  assert.equal(used(w), 4000);
  await piece(w, a, 4000, 9000, all.slice(4000, 7000), at);
  const end = (await piece(w, a, 7000, 9000, all.slice(7000), at)).body;
  assert.deepEqual(end, { got: 9000, done: true, bytes: 9000 });
  const key = w.sql(`SELECT audio_key k FROM tracks WHERE id = '${id}'`).k;
  assert.deepEqual(Buffer.from(w.env.MEDIA.objects.get(key).bytes), Buffer.from(all));
  assert.equal(used(w), 9000); assert.equal(real(w), 9000);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM pieces`).n, 0);
  assert.equal((await w.post(`/v1/tracks/${id}/publish`, a)).status, 200);
  assert.equal((await piece(w, a, 0, 9000, all, at)).status, 409);
});

test('what is no song, too big, for another file or of somebody else', async () => {
  const w = world(), a = await w.user('ann'), b = await w.user('ben'), all = oggOpus(9000), id = await draft(w, a), at = `/v1/tracks/${id}/audio`;
  assert.equal((await piece(w, a, 0, 9000, new Uint8Array(4000), at)).status, 415);
  assert.equal(used(w), 0);
  assert.equal((await piece(w, a, 0, 26 * 1024 ** 2, all, at)).status, 413);
  assert.equal((await piece(w, b, 0, 9000, all.slice(0, 4000), at)).status, 403);
  assert.equal((await piece(w, a, 'x', 9000, all, at)).status, 400);
  await piece(w, a, 0, 9000, all.slice(0, 4000), at);
  // Converted anew: another size, so from the beginning.
  assert.equal((await w.get(`${at}/piece?size=8000`, a)).body.got, 0);
  assert.deepEqual((await piece(w, a, 0, 8000, oggOpus(8000).slice(0, 3000), at)).body, { got: 3000 });
  assert.equal(used(w), 3000);
  // Taken back: nothing of it stays.
  await w.call('DELETE', `/v1/tracks/${id}`, { token: a.token });
  assert.equal(used(w), 0); assert.equal(real(w), 0);
});

test('a beat comes in pieces too, and pieces nobody came back for go after a day', async () => {
  const w = world(), a = await w.user('ann'), all = oggOpus(5000);
  const id = (await w.post('/v1/beats', a, { title: 'b', durationMs: 60_000, rightsOk: true })).body.id, at = `/v1/beats/${id}/audio`;
  await piece(w, a, 0, 5000, all.slice(0, 2000), at);
  assert.equal((await piece(w, a, 2000, 5000, all.slice(2000), at)).body.done, true);
  assert.equal((await w.post(`/v1/beats/${id}/publish`, a)).status, 200);
  const other = await draft(w, a);
  await piece(w, a, 0, 5000, all.slice(0, 2000), `/v1/tracks/${other}/audio`);
  assert.equal(used(w), 7000);
  const { sweepPieces } = await import('../src/pieces.js');
  await sweepPieces(w.env); assert.equal(used(w), 7000);
  w.advance(25 * HOUR); await sweepPieces(w.env);
  assert.equal(used(w), 5000); assert.equal(w.sql(`SELECT COUNT(*) n FROM pieces`).n, 0);
});

test('tries that came to nothing are free: only songs that went up count towards a day', async () => {
  const w = world(), a = await w.user('ann');
  for (let i = 0; i < 40; i++) await w.call('DELETE', `/v1/tracks/${await draft(w, a)}`, { token: a.token });
  const up = async () => { const id = await draft(w, a); if (!id) return 429; await w.call('PUT', `/v1/tracks/${id}/audio`, { token: a.token, bytes: oggOpus(100), headers: { 'content-type': 'audio/ogg' } }); return [id, (await w.post(`/v1/tracks/${id}/publish`, a)).status]; };
  let last;
  for (let i = 0; i < 15; i++) { last = await up(); assert.equal(last[1], 200); }
  // Taking one down doesn't make room for another.
  await w.call('DELETE', `/v1/tracks/${last[0]}`, { token: a.token });
  const no = await w.post('/v1/tracks', a, { title: 'x', durationMs: 60_000 });
  assert.deepEqual([no.status, no.body.error, no.body.message], [429, 'upload_limit', 'Up to 15 songs a day']);
  w.advance(25 * HOUR);
  assert.equal((await up())[1], 200);
});
