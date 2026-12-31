// The safety desk: docs/audit/CHILD-SAFETY-DESIGN.md, section 6.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { FakeR2, jpeg, oggOpus } from './fakes.js';
import { makeKeys, readKey, unlock } from '../../../web/public/js/hold.js';
import { sweepHolds } from '../src/safety.js';
import { sweepStorage } from '../src/storage.js';

const DAY = 86400_000, keys = await makeKeys(), key = await readKey(keys.opens);
const why = { reason: 'child_safety' };

/** An owner with two-step on, an admin, a mod, somebody who posts, and somebody who has been here ten days. */
async function desk(vars = {}) {
  const w = world({ SAFETY_DESK: 'true', HOLD: new FakeR2(), HOLD_PUBLIC_KEY: keys.locks, ...vars });
  const boss = await w.user('boss'); w.lockOwner();
  const admin = await w.user('admin'), mod = await w.user('mod'), poster = await w.user('poster'), old = await w.user('oldhand');
  w.env.DB.db.exec(`UPDATE users SET role = 'admin' WHERE handle = 'admin'; UPDATE users SET role = 'mod' WHERE handle = 'mod'`);
  w.advance(10 * DAY);
  const fresh = (u) => w.env.DB.db.prepare(`UPDATE sessions SET confirmed_at = ? WHERE user_id = ?`).run(w.now(), u.id);
  fresh(boss);
  const says = (u, type, id, more) => w.post('/v1/reports', u, { targetType: type, targetId: id, ...why, ...more });
  const holds = async () => (await w.get('/v1/safety/holds', boss)).body.items;
  const locked = async (id, kind) => w.get(`/v1/safety/holds/${id}/items/${kind}`, boss);
  const opened = async (id, kind) => unlock(key, (await locked(id, kind)).body);
  const text = async (id) => JSON.parse(new TextDecoder().decode(await opened(id, 'text')));
  return { w, boss, admin, mod, poster, old, fresh, says, holds, locked, opened, text };
}
const status = (w, table, id) => w.sql(`SELECT status FROM ${table} WHERE id = ?`, id).status;

test('off, the reason isn’t there and nothing changes', async () => {
  for (const vars of [{ SAFETY_DESK: '' }, { HOLD: undefined }, { HOLD_PUBLIC_KEY: '' }]) {
    const { w, boss, poster, old, says } = await desk(vars), id = await w.track(poster);
    assert.equal((await says(old, 'track', id)).body.error, 'bad_reason');
    assert.equal(status(w, 'tracks', id), 'live');
    assert.equal((await w.get('/v1/safety/holds', boss)).status, 404);
    assert.equal((await w.get('/v1/features')).body.safety, false);
    assert.doesNotMatch(new TextDecoder().decode((await w.get('/privacy')).body), /for a year, as the law asks/);
  }
});

test('the first report hides it, for everybody, mods and admins and whoever posted it included', async () => {
  const { w, boss, admin, mod, poster, old, says, holds } = await desk(), id = await w.track(poster, 'Mine', 180_000, { lyrics: 'words' });
  assert.equal((await w.get('/v1/features')).body.safety, true);
  const r = await says(old, 'track', id, { note: 'look' });
  assert.deepEqual([r.status, r.body.hidden, status(w, 'tracks', id)], [201, true, 'hidden']);
  for (const u of [boss, admin, mod, poster, old]) {
    assert.equal((await w.get(`/v1/tracks/${id}`, u)).status, 404, u.handle);
    assert.equal((await w.get(`/v1/media/${id}/audio`, u)).status, 404, u.handle);
  }
  for (const u of [boss, admin, mod]) {
    assert.equal((await w.get(`/v1/team/track/${id}`, u)).status, 403);
    assert.equal((await w.post('/v1/admin/actions', u, { action: 'restore', targetType: 'track', targetId: id })).status, 403);
    const [first] = (await w.get('/v1/admin/reports', u)).body.items;
    assert.deepEqual([first.safety, first.preview, first.note, first.reasons, first.ownerHandle], [true, '', '', [], null]);
  }
  assert.equal((await w.patch(`/v1/tracks/${id}`, poster, { title: 'x' })).status, 404);
  assert.deepEqual((await holds()).map((h) => [h.type, h.state, h.hidden, h.copied, h.reports]), [['track', 'open', true, true, 1]]);
  // The owner hears of it, whoever posted it doesn't.
  assert.ok((await w.get('/v1/activity', boss)).body.items.some((n) => n.kind === 'reports'));
  assert.equal(w.sql(`SELECT COUNT(*) n FROM notices WHERE user_id = ?`, poster.id).n, 0);
  assert.equal((await w.get('/v1/safety/holds', admin)).status, 404);
});

test('misuse: a new account, or one that did it twice, needs two others', async () => {
  const { w, boss, poster, old, fresh, says, holds } = await desk(), young = await w.user('young');
  const a = await w.track(poster, 'A');
  assert.equal((await says(young, 'track', a)).body.hidden, false);
  assert.deepEqual((await holds()).map((h) => [h.hidden, h.copied]), [[false, true]]); // the owner has it all the same
  for (const name of ['B', 'C']) {
    w.advance(DAY); fresh(boss);
    const id = await w.track(poster, name);
    assert.equal((await says(old, 'track', id)).body.hidden, true, name);
    const h = (await holds()).find((x) => x.hidden);
    assert.equal((await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'release', misuse: true })).status, 200);
    assert.equal(status(w, 'tracks', id), 'live');
  }
  w.advance(DAY);
  const d = await w.track(poster, 'D');
  assert.equal((await says(old, 'track', d)).body.hidden, false);
  assert.equal((await says(young, 'track', d)).body.hidden, false);
  assert.equal((await says(await w.user('third'), 'track', d)).body.hidden, true);
});

test('what was looked at and put back doesn’t go again at one word', async () => {
  const { w, boss, poster, old, says, holds } = await desk(), id = await w.track(poster), other = await w.user('other');
  w.env.DB.db.exec(`UPDATE users SET created_at = 0 WHERE handle = 'other'`);
  await says(old, 'track', id);
  await w.post(`/v1/safety/holds/${(await holds())[0].id}`, boss, { do: 'release' });
  assert.equal((await says(old, 'track', id)).body.hidden, false); // the same person again: nothing comes of it
  assert.equal((await holds()).length, 0);
  assert.equal((await says(other, 'track', id)).body.hidden, false);
  assert.equal((await holds()).length, 1); // but the owner sees it again
});

test('someone who reported it for something else before is heard now', async () => {
  const { w, poster, old, says } = await desk(), id = await w.track(poster);
  await says(old, 'track', id, { reason: 'spam' });
  assert.equal((await says(old, 'track', id)).body.hidden, true);
  assert.equal(w.sql(`SELECT reason FROM reports`).reason, 'child_safety');
});

test('the copy is whole, locked, and opens with the owner’s key alone', async () => {
  const { w, boss, admin, poster, old, says, holds, locked, opened, text } = await desk(), id = await w.track(poster, 'Mine', 180_000, { lyrics: 'the words' });
  await w.call('PUT', `/v1/tracks/${id}/cover`, { token: poster.token, bytes: jpeg(900) });
  await says(old, 'track', id, { note: 'why' });
  const [h] = await holds(), full = (await w.get(`/v1/safety/holds/${h.id}`, boss)).body.hold;
  assert.deepEqual(full.items.map((i) => i.kind), ['text', 'audio', 'cover']);
  assert.deepEqual([full.handle, full.accountId], ['poster', poster.id]);
  assert.deepEqual(await opened(h.id, 'audio'), oggOpus(3000));
  const t = await text(h.id);
  assert.deepEqual([t.it.title, t.it.lyrics, t.reports[0].note], ['Mine', 'the words', 'why']);
  for (const [k, o] of w.env.HOLD.objects) assert.ok(!Buffer.from(o.bytes).includes('OggS') && !Buffer.from(o.bytes).includes('the words'), k);
  await assert.rejects(async () => unlock(await readKey((await makeKeys()).opens), (await locked(h.id, 'audio')).body));
  assert.equal((await w.get(`/v1/safety/holds/${h.id}/items/audio`, admin)).status, 404);
  assert.deepEqual((await w.get(`/v1/safety/holds/${h.id}`, boss)).body.hold.log.map((l) => l.did), ['held', 'copied', 'opened', 'looked', 'looked', 'looked', 'opened']);
  assert.throws(() => w.env.DB.db.exec(`DELETE FROM hold_log`), /the log stays/);
  assert.throws(() => w.env.DB.db.exec(`UPDATE hold_log SET did = 'x'`), /the log stays/);
});

test('looking takes two-step sign-in and the password, typed just now', async () => {
  const { w, boss, poster, old, says, holds } = await desk();
  await says(old, 'track', await w.track(poster));
  const [h] = await holds();
  w.advance(3600_000);
  assert.equal((await w.get(`/v1/safety/holds/${h.id}`, boss)).body.error, 'confirm_first');
  assert.equal((await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'release' })).body.error, 'confirm_first');
  w.env.DB.db.exec(`UPDATE users SET totp_on = 0`);
  assert.equal((await w.get('/v1/safety/holds', boss)).body.error, 'two_step_first');
});

test('deleting the account, taking it down and the sweep leave the copy whole', async () => {
  const { w, boss, poster, old, fresh, says, holds, opened } = await desk(), id = await w.track(poster);
  await says(old, 'track', id);
  fresh(poster);
  assert.equal((await w.del('/v1/me', poster)).status, 200);
  w.advance(60 * DAY); fresh(boss);
  w.env.DB.db.prepare(`UPDATE sessions SET last_seen = ?`).run(w.now());
  await sweepStorage(w.env); await sweepHolds(w.env);
  const [h] = await holds();
  assert.deepEqual(await opened(h.id, 'audio'), oggOpus(3000));
  assert.equal((await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'report', reportNo: '12345678' })).status, 200);
});

test('reported: the locked copy is the only one, the account is closed, and it ends a year later', async () => {
  const { w, boss, admin, poster, old, fresh, says, holds, opened } = await desk(), id = await w.track(poster, 'Mine', 180_000, { lyrics: 'words' });
  await says(old, 'track', id);
  const [h] = await holds(), go = (x) => w.post(`/v1/safety/holds/${h.id}`, boss, x);
  assert.equal((await go({ do: 'report' })).status, 400); // not without the number
  assert.equal((await go({ do: 'keep', until: w.now() + 900 * DAY })).status, 409);
  const done = await go({ do: 'report', reportNo: 'CT-1' });
  assert.deepEqual([done.body.hold.state, done.body.hold.keepUntil], ['reported', w.now() + 365 * DAY]);
  assert.equal((await go({ do: 'release' })).status, 409);
  assert.deepEqual([...w.env.MEDIA.objects.keys()], []);
  assert.deepEqual({ ...w.sql(`SELECT status, title, lyrics, audio_key FROM tracks WHERE id = ?`, id) }, { status: 'removed', title: 'Removed', lyrics: '', audio_key: null });
  assert.equal(w.sql(`SELECT banned FROM users WHERE id = ?`, poster.id).banned, 1);
  assert.equal((await w.get('/v1/me', poster)).status, 401);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM notices WHERE user_id = ?`, poster.id).n, 0);
  fresh(admin);
  assert.equal((await w.post('/v1/admin/actions', admin, { action: 'unban', targetType: 'user', targetId: poster.id })).body.error, 'with_owner');
  assert.equal(w.sql(`SELECT bytes FROM usage WHERE who = '*'`).bytes, 0);
  await sweepHolds(w.env);
  assert.deepEqual(await opened(h.id, 'audio'), oggOpus(3000));
  // The police ask for longer.
  assert.equal((await go({ do: 'keep', until: w.now() + 400 * DAY })).status, 200);
  w.advance(399 * DAY); await sweepHolds(w.env);
  assert.equal(w.env.HOLD.objects.size, 2);
  w.advance(2 * DAY); await sweepHolds(w.env);
  assert.equal(w.env.HOLD.objects.size, 0);
  assert.deepEqual({ ...w.sql(`SELECT state, handle, (SELECT COUNT(*) FROM hold_items) items, (SELECT did FROM hold_log ORDER BY rowid DESC LIMIT 1) did FROM holds`) }, { state: 'ended', handle: '', items: 0, did: 'ended' });
});

test('it wasn’t that: everything is back as it was and the copy is gone', async () => {
  const { w, boss, poster, old, says, holds } = await desk();
  const pic = async (kind) => (await w.call('PUT', `/v1/me/${kind}`, { token: poster.token, bytes: jpeg(700) })).status;
  assert.deepEqual([await pic('avatar'), await pic('banner')], [200, 200]);
  const before = { ...w.sql(`SELECT avatar, banner FROM users WHERE id = ?`, poster.id) };
  assert.equal((await says(old, 'user', poster.id)).body.hidden, true);
  assert.deepEqual({ ...w.sql(`SELECT avatar, banner, banned FROM users WHERE id = ?`, poster.id) }, { avatar: null, banner: null, banned: 0 });
  assert.equal((await w.get(`/i/${before.avatar}`)).status, 404);
  const [h] = await holds();
  assert.equal((await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'release' })).body.hold.state, 'released');
  assert.deepEqual({ ...w.sql(`SELECT avatar, banner FROM users WHERE id = ?`, poster.id) }, before);
  assert.equal((await w.get(`/i/${before.avatar}`)).status, 200);
  assert.equal(w.env.HOLD.objects.size, 0);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM reports WHERE status = 'open'`).n, 0);
});

test('a message: the month before it is kept, and no list goes on showing it', async () => {
  const { w, boss, poster, old, says, holds, text } = await desk();
  await w.mutual(poster, old);
  const send = async (from, to, words) => { w.advance(1000); const r = await w.post(`/v1/messages/${to.handle}`, from, { body: words }); assert.ok(r.status < 300, JSON.stringify(r.body)); };
  await send(old, poster, 'hello'); await send(poster, old, 'the bad one');
  const id = w.sql(`SELECT id FROM messages WHERE body = 'the bad one'`).id;
  assert.equal((await says(old, 'message', id)).body.hidden, true);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM dm_threads WHERE last_body = 'the bad one'`).n, 0);
  const [h] = await holds();
  assert.deepEqual((await text(h.id)).around.map((m) => m.body), ['the bad one', 'hello']);
  await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'report', reportNo: 'CT-2' });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM messages WHERE body = 'the bad one'`).n, 0);
});

test('rooms and crews wait for a person, and the owner hears', async () => {
  const { w, poster, old, says, holds } = await desk();
  const room = (await w.post('/v1/rooms', poster, { name: 'A room', kind: 'public' })).body.room.id;
  assert.equal((await says(old, 'room', room)).body.hidden, false);
  assert.equal(status(w, 'rooms', room), 'live');
  assert.equal((await holds()).length, 1);
});

test('a copy that failed is made later, and the thing is hidden all the while', async () => {
  const { w, poster, old, says, holds, opened } = await desk(), id = await w.track(poster), put = w.env.HOLD.put, said = console.error;
  w.env.HOLD.put = async () => { throw new Error('R2 is away'); };
  console.error = () => {};
  try { assert.equal((await says(old, 'track', id)).body.hidden, true); } finally { console.error = said; }
  assert.equal((await holds())[0].copied, false);
  w.env.HOLD.put = put;
  await sweepHolds(w.env);
  const [h] = await holds();
  assert.equal(h.copied, true);
  assert.deepEqual(await opened(h.id, 'audio'), oggOpus(3000));
});

test('what waits is said again every day, once', async () => {
  const { w, boss, poster, old, says } = await desk();
  await says(old, 'track', await w.track(poster));
  const at = () => w.sql(`SELECT created_at at FROM notices WHERE user_id = ? AND key = 'safety'`, boss.id).at, first = at();
  w.advance(DAY / 2); await sweepHolds(w.env); assert.equal(at(), first);
  w.advance(DAY); await sweepHolds(w.env); const second = at(); assert.equal(second, w.now());
  w.advance(DAY / 2); await sweepHolds(w.env); assert.equal(at(), second);
});
