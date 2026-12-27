// Cyphers: one beat, a verse from everyone, one song.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';
import { RULES } from '../src/rules.js';

const HOUR = 3_600_000, DAY = 24 * HOUR;
const ok = async (r) => { const x = await r; assert.ok(x.status < 300, `${x.status} ${JSON.stringify(x.body)}`); return x.body; };
const bytes = (w, u, path, n = 3000) => w.call('PUT', path, { token: u.token, bytes: oggOpus(n), headers: { 'content-type': 'audio/ogg' } });
const VERSE = 8 * 240_000 / 90;
async function start(w, host, more = {}) {
  const c = (await ok(w.post('/v1/cyphers', host, { title: 'Friday round', beatTitle: 'Dusty', rightsOk: true, bpm: 90, introBars: 4, bars: 8, spots: 3, ...more }))).cypher;
  if (c.status === 'draft') await ok(bytes(w, host, `/v1/cyphers/${c.id}/beat`));
  return c.id;
}
const get = async (w, u, id) => (await ok(w.get(`/v1/cyphers/${id}`, u))).cypher;
const send = (w, u, id, n) => bytes(w, u, `/v1/cyphers/${id}/verse?ms=${Math.round(VERSE + 10_000)}`, n);
const kinds = async (w, u) => (await w.get('/v1/activity?cypher=1', u)).body.items.map((i) => i.kind);

test('a cypher from an open call to one song on everybody\'s page', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob'), c = await w.user('cat'), out = await w.user('out');
  const draft = (await ok(w.post('/v1/cyphers', h, { title: 'Friday round', beatTitle: 'Dusty', rightsOk: true, bpm: 90, introBars: 4, bars: 8, spots: 3, invite: ['ann'] }))).cypher;
  assert.deepEqual([draft.status, draft.verseMs, draft.free, draft.you, draft.asked.map((p) => p.handle)], ['draft', Math.round(VERSE), 2, 'in', ['ann']]);
  // Nothing to come to yet.
  assert.equal((await w.get(`/v1/cyphers/${draft.id}`, a)).status, 404); assert.deepEqual(await kinds(w, a), []);
  await ok(bytes(w, h, `/v1/cyphers/${draft.id}/beat`));
  const id = draft.id;
  assert.deepEqual(await kinds(w, a), ['cypher_ask']);
  // An app from before cyphers doesn't hear of what it can't show.
  assert.deepEqual((await w.get('/v1/activity', a)).body.items, []);
  assert.equal((await w.get('/v1/cyphers?tab=open', b)).body.cyphers.length, 1); assert.equal((await w.get('/v1/cyphers?tab=mine', a)).body.cyphers[0].you, 'asked'); assert.equal((await w.get('/v1/cyphers?tab=mine', b)).body.cyphers.length, 0);
  assert.equal((await w.get(`/v1/cyphers/${id}/beat`, b)).status, 200);

  // Three spots: the host's, and two. The last one goes once.
  assert.equal((await send(w, a, id)).body.error, 'no_spot');
  const both = await Promise.all([w.post(`/v1/cyphers/${id}/join`, a), w.post(`/v1/cyphers/${id}/join`, b), w.post(`/v1/cyphers/${id}/join`, c)]);
  assert.deepEqual(both.map((r) => r.status).sort(), [200, 200, 409]);
  const [one, two] = [a, b, c].filter((_, i) => both[i].status === 200), late = [a, b, c].find((_, i) => both[i].status === 409);
  assert.equal((await get(w, h, id)).free, 0); assert.equal((await w.get('/v1/cyphers?tab=open', late)).body.cyphers.length, 0);

  // Verses: for who is in it, and nobody else.
  await ok(send(w, one, id));
  assert.equal((await w.get(`/v1/cyphers/${id}/verses/${one.handle}`, two)).status, 200);
  assert.equal((await w.get(`/v1/cyphers/${id}/verses/${one.handle}`, out)).body.error, 'not_yours');
  assert.equal((await get(w, out, id)).people.find((p) => p.sent).verse, null);
  assert.equal((await w.post('/v1/tracks', h, { title: 'Round', durationMs: 90_000, cypherId: id })).body.error, 'no_verse');
  await ok(send(w, h, id)); await ok(send(w, two, id));
  assert.ok((await kinds(w, h)).includes('cypher_ready'));

  // Another take: the first stays until the new one is there.
  assert.equal((await w.post(`/v1/cyphers/${id}/person`, two, { handle: one.handle, do: 'again' })).status, 403);
  await ok(w.post(`/v1/cyphers/${id}/person`, h, { handle: one.handle, do: 'again', note: 'Louder on the hook' }));
  const mine = await get(w, one, id); assert.deepEqual([mine.you, mine.yourNote], ['sent', 'Louder on the hook']); assert.ok((await kinds(w, one)).includes('cypher_again'));
  assert.equal((await get(w, two, id)).people.find((p) => p.who.handle === one.handle).note, '');
  await w.advance(1000);
  await ok(send(w, one, id, 4000)); assert.equal((await get(w, one, id)).yourNote, '');
  assert.equal(w.sql(`SELECT COUNT(*) n FROM files WHERE kind = 'cypher'`).n, 4, 'a beat and three verses, the old take is gone');

  // The order is the host's.
  const turns = [two.handle, 'host', one.handle];
  assert.deepEqual((await ok(w.put(`/v1/cyphers/${id}/order`, h, { handles: turns }))).cypher.people.map((p) => p.who.handle), turns);

  // One song, on everybody's page, without anyone being asked again.
  const t = await w.track(h, 'Round', 90_000, { cypherId: id });
  assert.deepEqual((await w.get(`/v1/tracks/${t}`, out)).body.track.feats.map((p) => p.handle), [two.handle, one.handle]);
  for (const u of [one, two]) { assert.ok((await w.get(`/v1/users/${u.handle}/tracks`, out)).body.tracks.some((x) => x.id === t), u.handle); assert.deepEqual((await kinds(w, u)).filter((k) => k.startsWith('cypher')), ['cypher_posted']); }
  const done = await get(w, out, id); assert.deepEqual([done.status, done.trackId], ['posted', t]);
  assert.equal((await send(w, one, id)).body.error, 'cypher_done');
  // The verses go after two weeks, the song stays.
  await w.advance((RULES.cypher.keepDays + 1) * DAY); await w.get('/v1/activity', out);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM files WHERE kind = 'cypher'`).n, 0);
  assert.equal((await w.get(`/v1/tracks/${t}`, out)).status, 200);
});

test('a spot nobody uses is free again, and a late verse still counts while it is', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob'), id = await start(w, h, { spots: 2 });
  await ok(w.post(`/v1/cyphers/${id}/join`, a)); assert.equal((await w.post(`/v1/cyphers/${id}/join`, b)).body.error, 'cypher_full');
  await w.advance((RULES.cypher.holdHours + 1) * HOUR);
  assert.equal((await get(w, a, id)).you, null);
  await ok(send(w, a, id)); assert.equal((await get(w, a, id)).you, 'sent');
  assert.equal((await w.post(`/v1/cyphers/${id}/join`, b)).body.error, 'cypher_full');
  // Leaving takes the verse along; then there's room.
  await ok(w.post(`/v1/cyphers/${id}/leave`, a)); assert.equal(w.sql(`SELECT COUNT(*) n FROM files WHERE kind = 'cypher'`).n, 1);
  await ok(w.post(`/v1/cyphers/${id}/join`, b)); await w.advance((RULES.cypher.holdHours + 1) * HOUR); await ok(w.post(`/v1/cyphers/${id}/join`, a));
  assert.equal((await send(w, b, id)).body.error, 'cypher_full');
});

test('for who was asked only: nobody else sees it; a no, a removal and a block are final', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob'), c = await w.user('cat');
  const id = await start(w, h, { anyone: false, invite: ['ann', '@bob'] });
  assert.equal((await w.get(`/v1/cyphers/${id}`, c)).status, 404); assert.equal((await w.post(`/v1/cyphers/${id}/join`, c)).status, 404); assert.equal((await w.get('/v1/cyphers', c)).body.cyphers.length, 0);
  await ok(w.post(`/v1/cyphers/${id}/leave`, a)); assert.equal((await w.get(`/v1/cyphers/${id}`, a)).status, 404);
  await ok(w.post(`/v1/cyphers/${id}/invite`, h, { handles: ['ann'] })); assert.equal((await w.get(`/v1/cyphers/${id}`, a)).status, 404, 'a no stays a no');
  await ok(w.post(`/v1/cyphers/${id}/join`, b)); await ok(send(w, b, id)); await ok(w.post(`/v1/cyphers/${id}/person`, h, { handle: 'bob', do: 'out' }));
  assert.equal((await w.post(`/v1/cyphers/${id}/join`, b)).status, 404);
  await w.put('/v1/users/host/block', c); assert.equal((await w.post(`/v1/cyphers/${id}/invite`, h, { handles: ['cat'] })).body.error, 'no_user');
});

test('what a cypher may be, and one that is called off', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann');
  const no = async (x) => (await w.post('/v1/cyphers', h, { title: 'x', beatTitle: 'b', rightsOk: true, bpm: 90, introBars: 0, bars: 8, spots: 3, ...x })).body.error;
  assert.equal(await no({ bars: 9 }), 'bad_bars'); assert.equal(await no({ bpm: 20 }), 'bad_bpm'); assert.equal(await no({ rightsOk: false }), 'rights_required'); assert.equal(await no({ bars: 32, spots: 10 }), 'too_long'); assert.equal(await no({ beatId: 'nope' }), 'no_beat');
  const id = await start(w, h); await ok(w.post(`/v1/cyphers/${id}/join`, a)); await ok(send(w, a, id));
  assert.equal((await bytes(w, a, `/v1/cyphers/${id}/verse?ms=900000`)).status, 400); assert.equal((await w.del(`/v1/cyphers/${id}`, a)).status, 403);
  await start(w, h); await start(w, h); assert.equal(await no({}), 'cypher_limit');
  await ok(w.del(`/v1/cyphers/${id}`, h)); assert.ok((await kinds(w, a)).includes('cypher_off')); assert.equal(await no({}), undefined);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM cypher_spots WHERE verse_key IS NOT NULL`).n, 0);
  // Somebody's account goes, and their verse and their cyphers with it.
  const other = await start(w, a); await ok(w.post(`/v1/cyphers/${other}/join`, h)); await ok(w.del('/v1/me', a));
  assert.equal((await w.get(`/v1/cyphers/${other}`, h)).status, 404);
});
