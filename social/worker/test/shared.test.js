// Songs made together: one in the studio at a time, words that wait, and only who started it publishes.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';
import { RULES } from '../src/rules.js';

const MIN = 60_000, DAY = 24 * 60 * MIN, S = RULES.shared;
const ok = async (r) => { const x = await r; assert.ok(x.status < 300, `${x.status} ${JSON.stringify(x.body)}`); return x.body; };
const no = async (r, code) => { const x = await r; assert.ok(x.status >= 400, `went through: ${JSON.stringify(x.body)}`); assert.equal(x.body.error, code); };
const T = { ann: 'device-ann', bob: 'device-bob', cat: 'device-cat', host: 'device-host' };
const get = async (w, u, id) => (await ok(w.get(`/v1/shared/${id}`, u))).song;
const kinds = async (w, u) => (await w.get('/v1/activity?shared=1', u)).body.items.map((i) => i.kind).filter((k) => k.startsWith('shared'));
const go = (w, u, id, more = {}) => w.post(`/v1/shared/${id}/studio`, u, { token: T[u.handle], ...more });
const file = (w, u, id, name, n = 3000) => w.call('PUT', `/v1/shared/${id}/files/${encodeURIComponent(name)}?token=${T[u.handle]}&frames=96000&channels=1&gain=2.5`, { token: u.token, bytes: oggOpus(n), headers: { 'content-type': 'audio/ogg' } });
const BAR = 48_000 * 60 * 4 / 120;
const song = (tracks, lyrics = '') => JSON.stringify({ sampleRate: 48_000, tempoBpm: 120, beatsPerBar: 4, lyrics, renders: {}, tracks: tracks.map(([uid, name, take, from, bars]) => ({ uid, name, clips: [{ take: `audio/${take}`, start: from * BAR, length: bars * BAR }], samples: [] })) });
const save = (w, u, id, base, project, more = {}) => w.post(`/v1/shared/${id}/versions`, u, { token: T[u.handle], base, project, ...more });
const start = async (w, h, more = {}) => (await ok(w.post('/v1/shared', h, { title: 'Late train', ...more }))).song.id;

test('a song made in turns, from an invitation to everybody\'s page', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob'), out = await w.user('out');
  const id = await start(w, h, { invite: ['ann', '@bob'], needs: ['A hook', 'Guitar'] });
  assert.deepEqual(await kinds(w, a), ['shared_ask']); assert.deepEqual((await w.get('/v1/activity', a)).body.items, [], 'an older app isn\'t told');
  await no(w.get(`/v1/shared/${id}`, out), 'no_song');
  assert.equal((await get(w, a, id)).you, 'asked'); await no(go(w, a, id), 'not_in');
  assert.deepEqual((await ok(w.post(`/v1/shared/${id}/join`, a, { what: 'a hook' }))).song.needs, [{ what: 'A hook', by: 'ann' }, { what: 'Guitar', by: null }]);
  await ok(w.post(`/v1/shared/${id}/join`, b)); assert.deepEqual(await kinds(w, h), ['shared_yes', 'shared_yes']);

  // The first turn: nothing there yet.
  const first = await ok(go(w, h, id)); assert.deepEqual([first.turn, first.version, first.project, first.files], [true, 0, null, []]);
  await no(save(w, h, id, 0, song([['t1', 'Beat', 'beat.wav', 0, 32]])), 'files_missing');
  await ok(file(w, h, id, 'beat.wav')); await ok(file(w, h, id, 'beat.wav')); // sent twice, kept once
  assert.equal(w.sql(`SELECT COUNT(*) n FROM shared_files`).n, 1);
  assert.equal((await ok(save(w, h, id, 0, song([['t1', 'Beat', 'beat.wav', 0, 32]])))).version, 1);

  // Somebody else comes: not locked out, but only looking.
  const look = await ok(go(w, a, id)); assert.deepEqual([look.turn, look.busy.who.handle, look.busy.you, look.version, look.files[0].name, look.files[0].gain, look.files[0].needed], [false, 'host', false, 1, 'beat.wav', 2.5, true]);
  assert.equal((await w.call('GET', look.files[0].path, { token: a.token })).status, 200); assert.equal((await w.call('GET', look.project, { token: a.token })).status, 200);
  await no(file(w, a, id, 'hook.wav'), 'not_your_turn'); await no(save(w, a, id, 1, song([])), 'not_your_turn');
  assert.equal((await get(w, b, id)).inStudio.who.handle, 'host'); await no(w.get(`/v1/shared/${id}/project`, out), 'no_song');
  assert.equal((await ok(w.post(`/v1/shared/${id}/studio/ask`, a))).free, false); assert.ok((await kinds(w, h)).includes('shared_turn'));

  // Words wait for whoever is in there.
  const wrote = (await ok(w.put(`/v1/shared/${id}/words`, a, { heading: 'Hook', body: 'Line one\nLine two' }))).song.words[0];
  assert.deepEqual([wrote.who.handle, wrote.heading, wrote.mine], ['ann', 'Hook', true]);
  await ok(w.put(`/v1/shared/${id}/words`, a, { id: wrote.id, heading: 'Hook', body: 'Line one, better\nLine two' }));
  await no(w.put(`/v1/shared/${id}/words`, b, { id: wrote.id, heading: 'Hook', body: 'Mine now' }), 'words_in');
  await no(w.put(`/v1/shared/${id}/words`, out, { heading: 'Hook', body: 'x' }), 'no_song');
  const heard = await ok(w.post(`/v1/shared/${id}/studio/beat`, h, { token: T.host })); assert.deepEqual([heard.turn, heard.words.map((x) => x.body)], [true, ['Line one, better\nLine two']]);
  // It goes in with the save, and the turn ends.
  assert.equal((await ok(save(w, h, id, 1, song([['t1', 'Beat', 'beat.wav', 0, 32]], '[Hook: ann]\nLine one, better\nLine two'), { words: [wrote.id], leave: true }))).version, 2);
  const now = await get(w, b, id); assert.deepEqual([now.inStudio, now.words, now.lyrics.split('\n')[0], now.waiting, now.fresh], [null, [], '[Hook: ann]', 0, true]);
  await no(w.put(`/v1/shared/${id}/words`, a, { id: wrote.id, heading: 'Hook', body: 'too late' }), 'words_in');
  assert.ok((await kinds(w, b)).includes('shared_saved'));

  // Ann's turn. Her track is hers, the beat stays the host's.
  assert.equal((await ok(go(w, a, id))).turn, true); await ok(file(w, a, id, 'hook.wav'));
  await ok(save(w, a, id, 2, song([['t1', 'Beat', 'beat.wav', 0, 32], ['t2', 'Hook', 'hook.wav', 8, 8]]), { leave: true }));
  const parts = (await get(w, h, id)).parts; assert.deepEqual(parts.map((p) => [p.name, p.by.handle, p.from, p.to]), [['Beat', 'host', 1, 32], ['Hook', 'ann', 9, 16]]);
  // How it sounds so far.
  const mix = (u, v) => w.call('PUT', `/v1/shared/${id}/mix?version=${v}&ms=64000`, { token: u.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } });
  await ok(mix(a, 3)); await no(mix(h, 3), 'moved_on'); assert.deepEqual([(await get(w, b, id)).mix.ms, (await w.get(`/v1/shared/${id}/mix`, b)).status, (await w.get(`/v1/shared/${id}/mix`, out)).status], [64000, 200, 404]);

  // Only the one who started it publishes, and whoever did something is on it: Bob didn't.
  await no(w.post('/v1/tracks', a, { title: 'Mine', durationMs: 64_000, sharedId: id }), 'not_yours');
  const t = await w.track(h, 'Late train', 64_000, { sharedId: id });
  assert.deepEqual((await w.get(`/v1/tracks/${t}`, out)).body.track.feats.map((p) => p.handle), ['ann']);
  assert.deepEqual(await kinds(w, a), ['shared_posted']); assert.deepEqual([(await get(w, h, id)).status, (await get(w, h, id)).trackId], ['posted', t]);
  await no(go(w, a, id), 'song_done');
  await w.advance((S.keepDays + 1) * DAY); await w.get('/v1/pulse', out);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM files WHERE kind = 'shared'`).n, 0); assert.equal((await w.get(`/v1/tracks/${t}`, out)).status, 200);
});

test('the studio: two at once, away and back, another device, an old copy', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob'), id = await start(w, h, { invite: ['ann', 'bob'] });
  for (const u of [a, b]) await ok(w.post(`/v1/shared/${id}/join`, u));
  const both = await Promise.all([go(w, a, id), go(w, b, id)]); assert.deepEqual(both.map((r) => r.body.turn).sort(), [false, true]);
  const [one, two] = both[0].body.turn ? [a, b] : [b, a], still = (u, more = {}) => ok(w.post(`/v1/shared/${id}/studio/beat`, u, { token: T[u.handle], ...more }));
  await w.advance(8 * MIN); assert.equal((await still(one)).turn, true); await w.advance(8 * MIN); assert.equal((await ok(go(w, two, id))).turn, false, 'heard of eight minutes ago');
  // Gone for a while and nobody came: simply back.
  await w.advance(S.awayMs + MIN); assert.equal((await still(one, { version: 0 })).turn, true);
  // Gone, and somebody came and saved: what they have is an old copy, and nothing is written over.
  await w.advance(S.awayMs + MIN); assert.equal((await ok(go(w, two, id))).turn, true); await ok(save(w, two, id, 0, song([], 'new'), { leave: true }));
  assert.equal((await still(one, { version: 0 })).turn, false); await no(save(w, one, id, 0, song([], 'old')), 'moved_on'); assert.equal((await get(w, h, id)).lyrics, 'new');
  // Their own other phone: said so, and taken over only when they say so.
  assert.equal((await ok(go(w, a, id))).turn, true);
  const other = await ok(w.post(`/v1/shared/${id}/studio`, a, { token: 'device-two' })); assert.deepEqual([other.turn, other.busy.you], [false, true]);
  assert.equal((await ok(w.post(`/v1/shared/${id}/studio`, a, { token: 'device-two', force: true }))).turn, true); assert.equal((await still(a)).turn, false);
  await ok(w.post(`/v1/shared/${id}/studio/leave`, a, { token: T.ann })); assert.equal((await get(w, h, id)).inStudio.who.handle, 'ann', 'the first phone can\'t end it');
  await ok(w.post(`/v1/shared/${id}/studio/leave`, a, { token: 'device-two' })); assert.equal((await get(w, h, id)).inStudio, null);
  // Just looking takes nobody's place.
  assert.equal((await ok(go(w, b, id, { look: true }))).turn, false); assert.equal((await ok(go(w, h, id))).turn, true);
});

test('open to all: asking to join, being let in, and out', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob');
  const id = await start(w, h, { anyone: true, needs: ['Guitar'] }), shut = await start(w, h, { title: 'Private' });
  assert.deepEqual((await w.get('/v1/shared?tab=open', a)).body.songs.map((s) => s.id), [id]); await no(w.get(`/v1/shared/${shut}`, a), 'no_song');
  assert.equal((await ok(w.post(`/v1/shared/${id}/join`, a, { what: 'Guitar' }))).song.you, 'wants'); await no(go(w, a, id), 'not_in');
  assert.equal((await get(w, a, id)).lyrics, undefined, 'nothing of the song before they are in');
  assert.deepEqual((await get(w, h, id)).wants.map((x) => [x.who.handle, x.what]), [['ann', 'Guitar']]); await no(w.post(`/v1/shared/${id}/person`, a, { handle: 'ann', do: 'in' }), 'not_yours');
  assert.deepEqual((await ok(w.post(`/v1/shared/${id}/person`, h, { handle: 'ann', do: 'in' }))).song.needs, [{ what: 'Guitar', by: 'ann' }]); assert.deepEqual(await kinds(w, a), ['shared_let_in']);
  assert.equal((await ok(go(w, a, id))).turn, true);
  await ok(w.put(`/v1/shared/${id}/words`, a, { heading: 'Verse', body: 'x' }));
  // Taken off in the middle of it: the studio is free, the words are gone, and there is no way back in.
  const off = (await ok(w.post(`/v1/shared/${id}/person`, h, { handle: 'ann', do: 'out' }))).song; assert.deepEqual([off.inStudio, off.words, off.needs[0].by, off.people.length], [null, [], null, 1]);
  await no(w.get(`/v1/shared/${id}`, a), 'no_song'); await no(save(w, a, id, 0, song([])), 'no_song');
  await ok(w.post(`/v1/shared/${id}/join`, b)); await ok(w.post(`/v1/shared/${id}/person`, h, { handle: 'bob', do: 'no' })); assert.equal((await get(w, b, id)).you, null);
  // Blocked, and it isn't there.
  await ok(w.put('/v1/users/bob/block', h)); await no(w.get(`/v1/shared/${id}`, b), 'no_song'); assert.equal((await w.get('/v1/shared?tab=open', b)).body.songs.length, 0);
});

test('versions: a bad turn is undone, and old recordings make room', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), id = await start(w, h, { invite: ['ann'] }); await ok(w.post(`/v1/shared/${id}/join`, a));
  await ok(go(w, h, id)); await ok(file(w, h, id, 'beat.wav')); await ok(save(w, h, id, 0, song([['t1', 'Beat', 'beat.wav', 0, 32]], 'good'), { leave: true }));
  await ok(go(w, a, id)); await ok(save(w, a, id, 1, song([], 'wiped')));
  await no(w.post(`/v1/shared/${id}/back`, h, { n: 1 }), 'in_use'); await ok(w.post(`/v1/shared/${id}/studio/leave`, a, { token: T.ann })); await no(w.post(`/v1/shared/${id}/back`, a, { n: 1 }), 'not_yours');
  const back = (await ok(w.post(`/v1/shared/${id}/back`, h, { n: 1 }))).song; assert.deepEqual([back.version, back.lyrics, back.parts[0].by.handle, back.versions.map((v) => [v.n, v.back])], [3, 'good', 'host', [[3, true], [2, false], [1, false]]]);
  await ok(go(w, h, id));
  for (let n = 3; n < 3 + S.keepVersions; n++) { await ok(file(w, h, id, `take_${n}.wav`)); await ok(save(w, h, id, n, song([['t2', 'Take', `take_${n}.wav`, 0, 4]]))); }
  const names = w.sql(`SELECT group_concat(name, ' ') n FROM (SELECT name FROM shared_files ORDER BY name)`).n; assert.ok(!names.includes('beat.wav'), names); assert.equal(names.split(' ').length, S.keepVersions);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM shared_versions`).n, S.keepVersions);
  // What the ledger counts is what is there.
  assert.equal(w.sql(`SELECT SUM(bytes) n FROM files`).n, w.sql(`SELECT bytes n FROM usage WHERE who = '*'`).n);
  await no(save(w, h, id, 3 + S.keepVersions, 'nonsense'), 'bad_project');
});

test('called off, and an account that goes', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), id = await start(w, h, { invite: ['ann'] }); await ok(w.post(`/v1/shared/${id}/join`, a));
  await ok(go(w, a, id)); await ok(file(w, a, id, 'a.wav')); await ok(save(w, a, id, 0, song([['t1', 'Hook', 'a.wav', 0, 4]]), { leave: true }));
  await no(w.post(`/v1/shared/${id}/leave`, h), 'your_song'); await no(w.del(`/v1/shared/${id}`, a), 'not_yours');
  await ok(w.del(`/v1/shared/${id}`, h)); assert.deepEqual(await kinds(w, a), ['shared_off']); await no(go(w, a, id), 'song_done');
  await w.advance((S.keepDays + 1) * DAY); await w.get('/v1/pulse', a); assert.equal(w.sql(`SELECT COUNT(*) n FROM files WHERE kind = 'shared'`).n, 0);
});

test('a posted mix can lead to a project without granting access to recordings', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob');
  const track = await w.track(h), path = '/v1/tracks/' + track;
  const link = async u => (await ok(w.get(path, u))).track.collabId;
  await no(startRequest(a), 'bad_source');
  function startRequest(user) { return w.post('/v1/shared', user, { title: 'Six bars', sourceTrackId: track, anyone: true }); }
  const id = (await ok(startRequest(h))).song.id;
  assert.equal(await link(h), id);
  assert.equal(await link(a), undefined);
  // Nothing chosen is no choice, whether it is left out or said.
  await ok(w.post('/v1/shared', b, { title: 'On its own', sourceTrackId: null }));
  await ok(go(w, h, id));
  await ok(file(w, h, id, 'voice.wav'));
  await ok(save(w, h, id, 0, song([['v', 'Lead', 'voice.wav', 0, 6]]), { leave: true }));
  assert.equal(await link(a), id);
  const profileLink = async u => (await ok(w.get('/v1/users/host/tracks', u))).tracks.find(t => t.id === track).collabId;
  assert.equal(await profileLink(a), id);
  await ok(w.post('/v1/shared/' + id + '/join', a));
  await no(go(w, a, id), 'not_in');
  await no(w.get('/v1/shared/' + id + '/project', a), 'not_in');
  await ok(w.post('/v1/shared/' + id + '/person', h, { handle: 'ann', do: 'in' }));
  assert.equal((await ok(go(w, a, id))).version, 1);
  await ok(w.patch('/v1/shared/' + id, h, { anyone: false }));
  assert.equal(await link(b), undefined);
  assert.equal(await profileLink(b), undefined);
  assert.equal(await link(a), id);
  await no(w.patch(path, a, { collabId: null }), 'not_yours');
  await no(w.patch(path, h, { collabId: await start(w, b) }), 'bad_collab');
  await ok(w.patch(path, h, { collabId: null }));
  assert.equal(await link(a), undefined);
  await ok(w.patch(path, h, { collabId: id }));
  assert.equal(await link(h), id);
  await ok(w.post('/v1/shared/' + id + '/person', h, { handle: 'ann', do: 'out' }));
  await ok(w.patch('/v1/shared/' + id, h, { anyone: true }));
  assert.equal(await link(a), undefined);
  // Open to all again: whoever he blocked sees neither the button nor the project.
  assert.equal(await link(b), id);
  await ok(w.put('/v1/users/bob/block', h));
  assert.equal((await w.get('/v1/shared/' + id, b)).status, 404);
  assert.notEqual((await w.get(path, b)).body?.track?.collabId, id);
  // Called off, the button goes by itself.
  await ok(w.del('/v1/shared/' + id, h));
  assert.equal(await link(h), undefined);
});

test('live presence expires separately from the editing lease and is member-only', async () => {
  const w = world(), h = await w.user('host'), a = await w.user('ann'), b = await w.user('bob');
  const id = await start(w, h, { invite: ['ann', 'bob'] });
  await ok(w.post(`/v1/shared/${id}/join`, a));
  await ok(go(w, h, id));
  const list = async (u) => (await ok(w.get('/v1/shared?tab=mine', u))).songs.find((s) => s.id === id);
  assert.equal((await list(a)).inStudio.live, true);
  assert.equal((await list(b)).inStudio, null, 'an invitation is not membership');
  await w.advance(61_000);
  assert.equal((await list(a)).inStudio.live, false);
  assert.equal((await list(a)).inStudio.who.handle, 'host', 'the editing lease remains intact');
  assert.equal((await ok(go(w, a, id))).turn, false);
  await ok(w.post(`/v1/shared/${id}/studio/beat`, h, { token: T.host }));
  assert.equal((await list(a)).inStudio.live, true);
  await ok(w.post(`/v1/shared/${id}/studio/leave`, h, { token: T.host }));
  assert.equal((await list(a)).inStudio, null);
});
