import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

const DAY = 24 * 3600_000;
const send = (w, u, id, kind = 'stem', name = 'a.wav', size = 1000) => w.call('PUT', `/v1/collabs/${id}/files?kind=${kind}&name=${name}`, { token: u.token, bytes: new Uint8Array(size) });

async function pair(more = {}) {
  const w = world(more);
  const a = await w.user('producer');
  const b = await w.user('rapper');
  await w.mutual(a, b);
  const id = (await w.post('/v1/collabs', a, { partner: 'rapper', title: 'Ours' })).body.collab.id;
  const mine = (await send(w, a, id, 'beat', 'beat.wav')).body.id;
  await w.post(`/v1/collabs/${id}/pass`, a);
  const theirs = (await send(w, b, id, 'take', 'verse.wav')).body.id;
  return { w, a, b, id, mine, theirs };
}

test('a block ends a song made together: nothing of the other’s can be read or changed any more', async () => {
  for (const who of ['a', 'b']) {
    const { w, a, b, id, mine, theirs } = await pair();
    const [blocker, blocked] = who === 'a' ? [a, b] : [b, a];
    await w.put(`/v1/users/${blocked.handle}/block`, blocker);
    for (const [u, own, other] of [[a, mine, theirs], [b, theirs, mine]]) {
      assert.equal((await w.get(`/v1/collabs/${id}/files/${other}`, u)).status, 404, 'the other’s file');
      assert.equal((await w.get(`/v1/collabs/${id}/files/${own}`, u)).status, 200, 'one’s own stays one’s own');
      assert.equal((await w.get(`/v1/collabs/${id}`, u)).status, 404);
      assert.equal((await w.get('/v1/collabs', u)).body.collabs.length, 0);
      assert.equal((await w.del(`/v1/collabs/${id}/files/${other}`, u)).status, 404);
      for (const x of ['pass', 'done', 'answer']) assert.equal((await w.post(`/v1/collabs/${id}/${x}`, u, { yes: true })).status, 404, x);
      assert.equal((await send(w, u, id)).status, 404);
    }
    assert.equal((await w.del(`/v1/collabs/${id}/files/${mine}`, a)).status, 200, 'and can be taken back');
    // Lifting the block doesn't bring the work back to life; what was sent can be fetched for the rest of its month.
    await w.del(`/v1/users/${blocked.handle}/block`, blocker);
    const again = (await w.get(`/v1/collabs/${id}`, a)).body.collab;
    assert.equal(again.status, 'done');
    assert.equal((await send(w, b, id)).status, 409);
    w.advance(31 * DAY);
    await w.get('/v1/pulse', a);
    assert.equal(w.sql(`SELECT COUNT(*) n FROM collab_files`).n, 0);
    assert.equal(w.env.MEDIA.objects.size, 0);
  }
});

test('someone who said no is out, and an invite can be taken back', async () => {
  const w = world();
  const a = await w.user('producer');
  const b = await w.user('rapper');
  const ask = async () => (await w.post('/v1/collabs', a, { partner: 'rapper', title: 'Cold ask' })).body.collab.id;
  const id = await ask();
  const no = await w.post(`/v1/collabs/${id}/answer`, b, { yes: false });
  assert.deepEqual([no.status, no.body.collab.status], [200, 'declined']);
  assert.equal((await w.get(`/v1/collabs/${id}`, b)).status, 404);
  assert.equal((await w.get(`/v1/collabs/${id}`, a)).body.collab.status, 'declined');
  assert.equal((await w.post(`/v1/collabs/${id}/answer`, b, { yes: true })).status, 404, 'a no can’t be turned by asking again');
  const other = await ask();
  assert.equal((await w.post(`/v1/collabs/${other}/done`, b)).status, 200);
  assert.equal((await w.get(`/v1/collabs/${other}`, b)).body.collab.status, 'asked', 'the one who was asked answers, nothing else');
  await w.post(`/v1/collabs/${other}/done`, a);
  assert.equal((await w.post(`/v1/collabs/${other}/answer`, b, { yes: true })).status, 409);
});

test('requests that cross: a turn goes over once', async () => {
  const { w, a, b, id } = await pair();
  w.env.DB.far = true;
  const r = await Promise.all(Array.from({ length: 6 }, () => w.post(`/v1/collabs/${id}/pass`, b)));
  assert.deepEqual(r.map((x) => x.status).sort(), [200, 409, 409, 409, 409, 409]);
  assert.deepEqual({ ...w.sql(`SELECT turn_no, turn_id FROM collabs WHERE id = ?`, id) }, { turn_no: 3, turn_id: a.id });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM notices WHERE user_id = ? AND kind = 'collab_turn'`, a.id).n, 1);
});

/** Holds an upload at the bucket's door until [then] has run. */
function during(w, then) {
  const put = w.env.MEDIA.put.bind(w.env.MEDIA);
  w.env.MEDIA.put = async (...x) => { w.env.MEDIA.put = put; await then(); return put(...x); };
}

test('a file that was on its way when the turn went over, or when a block came, isn’t let in and takes no space', async () => {
  for (const [what, then, status] of [
    ['passed', (w, a, b, id) => w.post(`/v1/collabs/${id}/pass`, b), 409],
    ['done', (w, a, b, id) => w.post(`/v1/collabs/${id}/done`, a), 409],
    ['blocked', (w, a) => w.put('/v1/users/rapper/block', a), 409],
    // Over and back: it is their turn again, but another one than the file was begun in.
    ['there and back', async (w, a, b, id) => { await w.post(`/v1/collabs/${id}/pass`, b); await w.post(`/v1/collabs/${id}/pass`, a); }, 409],
  ]) {
    const { w, a, b, id } = await pair();
    const before = w.sql(`SELECT bytes b FROM usage WHERE who = '*'`).b;
    during(w, () => then(w, a, b, id));
    assert.equal((await send(w, b, id, 'take', 'late.wav', 5000)).status, status, what);
    assert.equal(w.sql(`SELECT COUNT(*) n FROM collab_files WHERE name = 'late.wav'`).n, 0, what);
    assert.equal(w.sql(`SELECT bytes b FROM usage WHERE who = '*'`).b, before, what);
    assert.equal(w.env.MEDIA.objects.size, 2, what);
  }
});

test('marking a song done again doesn’t start its month over', async () => {
  const { w, a, b, id } = await pair();
  await w.post(`/v1/collabs/${id}/done`, a);
  w.advance(20 * DAY);
  await w.post(`/v1/collabs/${id}/done`, b);
  w.advance(11 * DAY);
  await w.get('/v1/pulse', a);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM collab_files`).n, 0);
});
