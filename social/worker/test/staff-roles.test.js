// "Who helps": what the owner's page for giving out roles asks the server.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

async function town() {
  const w = world(), boss = await w.user('boss');
  const [admin, mod, a, b] = [await w.user('admin'), await w.user('modone'), await w.user('artist'), await w.user('fan')];
  await w.post('/v1/admin/roles', boss, { handle: 'admin', role: 'admin' });
  await w.post('/v1/admin/roles', boss, { handle: 'modone', role: 'mod' });
  const set = (u, kind, key, enabled = true, by = boss) => w.put(`/v1/admin/editorial/${u.handle}`, by, { kind, key, enabled });
  const list = async (by = boss) => Object.fromEntries((await w.get('/v1/admin/team?roles=1', by)).body.people.map((p) => [p.handle, p]));
  return { w, boss, admin, mod, a, b, set, list };
}
const short = (p) => p && [p.role, p.can, p.titles];

test('the list has everyone with a place, a role or a title, and says which', async () => {
  const { w, boss, admin, mod, a, b, set, list } = await town();
  assert.deepEqual(Object.keys(await list()), ['boss', 'admin', 'modone']);
  await set(a, 'permission', 'judge'); await set(a, 'permission', 'curator'); await set(b, 'title', 'founding_judge');
  await set(mod, 'permission', 'curator'); await set(admin, 'permission', 'reviewer', false);
  const l = await list();
  assert.deepEqual(short(l.boss), ['owner', ['reviewer'], []]);
  assert.deepEqual(short(l.admin), ['admin', [], []]);
  assert.deepEqual([short(l.modone), l.modone.given], [['mod', ['reviewer', 'curator'], []], ['curator']]);
  assert.deepEqual(short(l.artist), ['user', ['judge', 'curator'], []]);
  assert.deepEqual(short(l.fan), ['user', [], ['founding_judge']]);
  // The page for one person says the same.
  for (const u of [admin, mod, a, b]) {
    const { did, ...rest } = l[u.handle];
    assert.deepEqual((await w.get(`/v1/admin/editorial/${u.handle}`, boss)).body.person, rest);
  }
  // Nothing left, nothing listed.
  await set(b, 'title', 'founding_judge', false);
  assert.equal((await list()).fan, undefined);
  // An app from before any of this gets the list it knows, or it would call a curator a reviewer.
  assert.deepEqual((await w.get('/v1/admin/team', boss)).body.people.map((p) => [p.handle, p.role, p.can]), [['boss', 'owner', undefined], ['admin', 'admin', undefined], ['modone', 'mod', undefined]]);
});

test('admins read the list and change nothing on it, mods don’t see it, and only the owner reads that somebody is on hold', async () => {
  const { w, boss, admin, mod, a, set, list } = await town();
  await set(a, 'permission', 'curator');
  await w.post('/v1/admin/age-review', boss, { handle: 'artist', decision: 'hold' });
  assert.deepEqual([(await list()).artist.held, (await list()).artist.can], [true, ['curator']]);
  assert.equal('held' in (await list(admin)).artist, false);
  assert.equal((await w.get('/v1/admin/team?roles=1', mod)).status, 403);
  assert.equal((await set(a, 'permission', 'judge', true, admin)).body.error, 'owner_only');
  assert.equal((await w.get('/v1/admin/editorial/artist', admin)).body.error, 'owner_only');
});

test('a role comes with a word to them and the way to it, a title without one, and taking it back takes the word back', async () => {
  const { w, a, set } = await town();
  const news = async () => (await w.get('/v1/activity', a)).body.items.filter((n) => n.kind.startsWith('role')).map((n) => [n.kind, n.body, n.who.handle]);
  await set(a, 'permission', 'curator'); w.advance(1);
  await set(a, 'permission', 'reviewer'); await set(a, 'title', 'founding_reviewer');
  assert.deepEqual(await news(), [['role', 'reviewer', 'boss'], ['role_music', 'curator', 'boss']]);
  await set(a, 'permission', 'curator'); // already theirs
  assert.equal((await news()).length, 2);
  await set(a, 'permission', 'curator', false);
  assert.deepEqual(await news(), [['role', 'reviewer', 'boss']]);
  const me = async () => { const u = (await w.get('/v1/me', a)).body.user; return [u.canReview, u.canCurate, u.team]; };
  assert.deepEqual(await me(), [true, false, undefined]);
  await set(a, 'permission', 'reviewer', false);
  assert.deepEqual(await me(), [false, false, undefined]);
});

test('a role never moves anybody’s place in the team, a place never brings curating, and a reviewer of old can be let go', async () => {
  const { w, boss, admin, mod, b, set, list } = await town();
  const song = await w.track(b);
  const feature = async (u) => (await w.post('/v1/admin/feature', u, { trackId: song })).status;
  assert.deepEqual([await feature(admin), await feature(mod)], [403, 403]);
  for (const u of [admin, mod]) assert.equal((await set(u, 'permission', 'curator')).status, 200);
  assert.deepEqual([await feature(admin), await feature(mod)], [200, 200]);
  assert.deepEqual([(await list()).admin.role, (await list()).modone.role], ['admin', 'mod']);
  await w.post('/v1/admin/roles', boss, { handle: 'modone', role: 'user' });
  assert.deepEqual(short((await list()).modone), ['user', ['curator'], []]);
  await w.post('/v1/admin/roles', boss, { handle: 'fan', role: 'reviewer' });
  assert.deepEqual(short((await list()).fan), ['reviewer', ['reviewer'], []]);
  await set(b, 'permission', 'reviewer', false);
  assert.equal((await list()).fan, undefined);
  assert.equal((await w.get('/v1/team/reviews', b)).status, 403);
});
