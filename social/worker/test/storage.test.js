import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus, jpeg } from './fakes.js';

const HOUR = 3600_000;
const DAY = 24 * HOUR;
const site = (w) => w.sql(`SELECT bytes b FROM usage WHERE who = '*'`)?.b ?? 0;
/** What is really in the bucket, against what the ledger and the totals say. */
function balanced(w) {
  const real = [...w.env.MEDIA.objects.values()].reduce((a, o) => a + o.bytes.length, 0);
  assert.equal(w.sql(`SELECT COALESCE(SUM(bytes), 0) b FROM files`).b, real, 'ledger against bucket');
  assert.equal(site(w), real, 'site total against bucket');
  assert.equal(w.sql(`SELECT COALESCE(SUM(bytes), 0) b FROM usage WHERE who != '*'`).b, real, 'personal totals against bucket');
  assert.equal(w.sql(`SELECT COUNT(*) n FROM files WHERE kept = 0`).n, 0, 'nothing left half done');
  return real;
}
const audio = (w, u, path, size, type = 'audio/ogg') => w.call('PUT', path, { token: u.token, bytes: oggOpus(size), headers: { 'content-type': type } });
const pic = (w, u, path, size = 1000) => w.call('PUT', path, { token: u.token, bytes: jpeg(size) });
const draft = async (w, u, more = {}) => (await w.post('/v1/tracks', u, { title: 'x', durationMs: 60_000, ...more })).body.id;

test('every kind of file is counted: song, preview, cover, faces, beat, contest beat, collab', async () => {
  const w = world();
  const boss = await w.user('boss');
  const mate = await w.user('mate');
  await w.mutual(boss, mate);
  let want = 0;
  const step = (n) => { want += n; assert.equal(balanced(w), want); };
  const id = await draft(w, boss);
  await audio(w, boss, `/v1/tracks/${id}/audio`, 5000); step(5000);
  await audio(w, boss, `/v1/tracks/${id}/preview`, 700); step(700);
  await pic(w, boss, `/v1/tracks/${id}/cover`, 900); step(900);
  await pic(w, boss, '/v1/me/avatar', 300); step(300);
  await pic(w, boss, '/v1/me/banner', 400); step(400);
  const beat = (await w.post('/v1/beats', boss, { title: 'b', durationMs: 60_000, rightsOk: true })).body.id;
  await audio(w, boss, `/v1/beats/${beat}/audio`, 6000); step(6000);
  const contest = (await w.post('/v1/admin/contests', boss, { title: 'Week 1', startsAt: w.now(), endsAt: w.now() + DAY, beatCleared: true })).body.id;
  await audio(w, boss, `/v1/admin/contests/${contest}/beat`, 2500); step(2500);
  const collab = (await w.post('/v1/collabs', boss, { partner: 'mate', title: 'c' })).body.collab.id;
  await audio(w, boss, `/v1/collabs/${collab}/files?kind=stem&name=drums.wav`, 1100); step(1100);
  // Replacing gives the old one's space back, and so does taking down.
  await audio(w, boss, `/v1/tracks/${id}/audio`, 4000); step(-1000);
  await pic(w, boss, '/v1/me/avatar', 350); step(50);
  await audio(w, boss, `/v1/admin/contests/${contest}/beat`, 2000); step(-500);
  await w.del('/v1/me/banner', boss); step(-400);
  await w.del(`/v1/tracks/${id}`, boss); step(-(4000 + 700 + 900));
  await w.del(`/v1/beats/${beat}`, boss); step(-6000);
  await w.del(`/v1/admin/contests/${contest}`, boss); step(-2000);
  assert.equal((await w.get('/v1/me', boss)).body.user.storageUsed, 350 + 1100);
});

test('uploads at the same moment can’t pass a cap between them', async () => {
  const w = world({ SITE_STORAGE_CAP_BYTES: '10000' });
  const people = [];
  for (let i = 0; i < 6; i++) people.push(await w.user(`p${i}${i}`));
  const ids = [];
  for (const p of people) ids.push(await draft(w, p));
  w.env.DB.far = true;
  const got = await Promise.all(people.map((p, i) => audio(w, p, `/v1/tracks/${ids[i]}/audio`, 3000)));
  assert.equal(got.filter((r) => r.status === 200).length, 3); // 9,000 of 10,000
  assert.ok(got.filter((r) => r.status !== 200).every((r) => r.body.error === 'site_full'));
  assert.equal(balanced(w), 9000);
});

test('one person’s own uploads at the same moment can’t pass their space', async () => {
  const w = world();
  const u = await w.user('solo');
  const ids = [await draft(w, u), await draft(w, u), await draft(w, u)];
  w.env.DB.db.exec(`INSERT INTO usage (who, bytes) VALUES ('${u.id}', ${1024 ** 3 - 7000})`);
  w.env.DB.far = true;
  const got = await Promise.all(ids.map((id) => audio(w, u, `/v1/tracks/${id}/audio`, 3000)));
  assert.deepEqual(got.map((r) => r.status).sort(), [200, 200, 413]);
  assert.equal(got.find((r) => r.status === 413).body.error, 'storage_full');
});

test('the phone hears that something won’t fit before it sends it', async () => {
  const w = world({ SITE_STORAGE_CAP_BYTES: '10000' });
  const u = await w.user('solo');
  assert.equal((await w.post('/v1/tracks', u, { title: 'x', durationMs: 60_000, bytes: 11_000 })).body.error, 'site_full');
  assert.equal((await w.post('/v1/beats', u, { title: 'x', durationMs: 60_000, bytes: 11_000, rightsOk: true })).body.error, 'site_full');
});

test('when storing fails the space is given back', async () => {
  const w = world();
  const u = await w.user('solo');
  const id = await draft(w, u);
  const put = w.env.MEDIA.put;
  w.env.MEDIA.put = async () => { throw new Error('R2 is having a day'); };
  const log = console.error;
  console.error = () => {};
  assert.equal((await audio(w, u, `/v1/tracks/${id}/audio`, 3000)).status, 500);
  console.error = log;
  w.env.MEDIA.put = put;
  assert.equal(balanced(w), 0);
  assert.equal((await audio(w, u, `/v1/tracks/${id}/audio`, 3000)).status, 200);
});

test('uploads that were cut off are swept up, and so are songs never finished', async () => {
  const w = world();
  const u = await w.user('solo');
  const kept = await w.track(u, 'finished');
  const id = await draft(w, u);
  await audio(w, u, `/v1/tracks/${id}/audio`, 5000);
  await pic(w, u, `/v1/tracks/${id}/cover`, 800);
  const beat = (await w.post('/v1/beats', u, { title: 'b', durationMs: 60_000, rightsOk: true })).body.id;
  await audio(w, u, `/v1/beats/${beat}/audio`, 6000);
  // A worker that stopped between taking the space and marking the file kept.
  w.env.DB.db.exec(`INSERT INTO files (key, user_id, kind, bytes, created_at) VALUES ('song/half', '${u.id}', 'song', 999, ${w.now()}); UPDATE usage SET bytes = bytes + 999`);
  await w.env.MEDIA.put('song/half', new Uint8Array(999));
  await w.get('/v1/pulse', u);
  assert.equal(site(w), 3000 + 5000 + 800 + 6000 + 999); // too soon to call it dead
  w.advance(2 * HOUR);
  await w.get('/v1/pulse', u);
  assert.equal(balanced(w), 3000 + 5000 + 800 + 6000);
  w.advance(DAY);
  await w.get('/v1/pulse', u);
  assert.equal(balanced(w), 3000);
  assert.equal((await w.get(`/v1/tracks/${kept}`, u)).status, 200);
  assert.equal((await w.post(`/v1/tracks/${id}/publish`, u)).status, 404);
});

test('what a moderator takes down keeps its files for a month, then leaves', async () => {
  const w = world();
  const boss = await w.user('boss');
  const u = await w.user('artist');
  const id = await w.track(u);
  const act = (action) => w.post('/v1/admin/actions', boss, { action, targetType: 'track', targetId: id });
  await act('remove');
  assert.equal((await w.get(`/v1/tracks/${id}`, boss)).body.track.status, 'removed');
  assert.equal(balanced(w), 3000); // still there, still counted
  assert.equal((await act('restore')).status, 200); // a mistake can be undone
  assert.equal((await w.get(`/v1/tracks/${id}`, u)).body.track.status, 'live');
  await act('remove');
  w.advance(31 * DAY);
  await w.get('/v1/pulse', { token: (await w.post('/v1/login', null, { handle: 'boss', key: (await import('./harness.js')).keyOf('test-pass-123') })).body.token });
  assert.equal(balanced(w), 0);
  assert.equal((await act('restore')).body.error, 'files_gone');
});

test('a finished collab’s files leave after a month', async () => {
  const w = world();
  const a = await w.user('aaa');
  const b = await w.user('bbb');
  await w.mutual(a, b);
  const id = (await w.post('/v1/collabs', a, { partner: 'bbb', title: 'c' })).body.collab.id;
  const f = await audio(w, a, `/v1/collabs/${id}/files?kind=beat&name=b.wav`, 1000);
  await audio(w, a, `/v1/collabs/${id}/files?kind=stem&name=s.wav`, 500);
  assert.equal((await w.del(`/v1/collabs/${id}/files/${f.body.id}`, b)).status, 403);
  assert.equal((await w.del(`/v1/collabs/${id}/files/${f.body.id}`, a)).status, 200);
  assert.equal(balanced(w), 500);
  await w.post(`/v1/collabs/${id}/done`, b);
  w.advance(20 * DAY);
  await w.get('/v1/pulse', a);
  assert.equal(balanced(w), 500);
  w.advance(11 * DAY);
  await w.get('/v1/pulse', a);
  assert.equal(balanced(w), 0);
});

test('files from before the ledger are counted when it starts', async () => {
  const { DatabaseSync } = await import('node:sqlite');
  const { readFileSync, readdirSync } = await import('node:fs');
  const dir = new URL('../migrations/', import.meta.url);
  const db = new DatabaseSync(':memory:');
  for (const f of readdirSync(dir).sort()) {
    if (f.startsWith('0005')) {
      db.exec(`INSERT INTO users (id, handle, role, created_at, recovery_hash) VALUES ('u1', 'old', 'admin', 5, 'x'), ('u2', 'mod', 'admin', 9, 'x');
        INSERT INTO tracks (id, user_id, title, duration_ms, status, audio_key, preview_key, bytes, created_at) VALUES ('t1', 'u1', 'a', 1000, 'live', 'tracks/t1/audio.opus', 'tracks/t1/preview.opus', 4000, 5);
        INSERT INTO collab_files (id, collab_id, user_id, kind, name, key, bytes, turn, created_at) VALUES ('f1', 'b1', 'u2', 'beat', 'b', 'collabs/b1/f1', 500, 1, 5);
        INSERT INTO sessions (token_hash, user_id, created_at, last_seen) VALUES ('0123456789abcdef0123', 'u1', 5, 5);
        INSERT INTO password_claims (user_id, expires_at) VALUES ('u1', 99);`);
    }
    db.exec(readFileSync(new URL(f, dir), 'utf8'));
  }
  assert.deepEqual(db.prepare(`SELECT who, bytes FROM usage ORDER BY who`).all().map((r) => ({ ...r })), [
    { who: '*', bytes: 4000 + 2097152 + 500 }, { who: 'u1', bytes: 4000 + 2097152 }, { who: 'u2', bytes: 500 },
  ]);
  assert.deepEqual(db.prepare(`SELECT id, owner FROM users ORDER BY id`).all().map((r) => ({ ...r })), [{ id: 'u1', owner: 1 }, { id: 'u2', owner: 0 }]);
  assert.equal(db.prepare(`SELECT COUNT(*) n FROM password_claims`).get().n, 0); // the open window is shut
  assert.equal(db.prepare(`SELECT id FROM sessions`).get().id, '0123456789abcdef');
});

test("the website's own files count towards the room there is", async () => {
  const w = world(), said = { size: '3500' }, boss = await w.user('boss');
  w.env.SITE_FILES = { get: async (k) => (said.broken ? Promise.reject(new Error('busy')) : k in said ? { text: async () => said[k] } : null) };
  w.env.SITE_STORAGE_CAP_BYTES = '10000';
  const id = await draft(w, boss);
  assert.equal((await audio(w, boss, `/v1/tracks/${id}/audio`, 7000)).status, 507);
  assert.equal((await audio(w, boss, `/v1/tracks/${id}/audio`, 6000)).status < 300, true);
  assert.equal(balanced(w), 6000);  // the ledger is about songs alone
  // What it was stays known for a while, also when it can't be read.
  said.broken = true; w.advance?.(11 * 60_000);
  assert.equal((await audio(w, boss, `/v1/tracks/${await draft(w, boss)}/audio`, 600)).status, 507);
});
