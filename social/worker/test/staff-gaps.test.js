// The ten permission gaps of the staff audit (DX-OPS-001), one test each and
// numbered as there. Each fails on the server from before DX-OPS-002.
import test from 'node:test';
import assert from 'node:assert/strict';
import { keyOf, world } from './harness.js';
import { jpeg, oggOpus } from './fakes.js';
import { recordVerifiedAgeSignal } from '../src/age.js';

const HOUR = 3600_000, DAY = 24 * HOUR;

async function town() {
  const w = world(), boss = await w.user('boss');
  const [admin, mod, mod2, a, b] = [await w.user('admin'), await w.user('modone'), await w.user('modtwo'), await w.user('artist'), await w.user('fan')];
  const role = (u, value, by = boss) => w.post('/v1/admin/roles', by, { handle: u.handle, role: value });
  const music = (u, key, enabled = true) => w.put(`/v1/admin/editorial/${u.handle}`, boss, { kind: 'permission', key, enabled });
  await role(admin, 'admin');
  for (const m of [mod, mod2]) assert.equal((await role(m, 'mod')).status, 200);
  return {
    w, boss, admin, mod, mod2, a, b, role, music,
    act: (u, action, targetType, targetId, more = {}) => w.post('/v1/admin/actions', u, { action, targetType, targetId, ...more }),
    card: async (u, type, id) => (await w.get(`/v1/team/${type}/${id}`, u)).body,
    log: async (u) => (await w.get('/v1/admin/log', u)).body.items,
    news: async (u) => (await w.get('/v1/activity', u)).body.items,
  };
}
async function beat(w, u) {
  const id = (await w.post('/v1/beats', u, { title: 'Dusty', durationMs: 90_000, rightsOk: true })).body.id;
  await w.call('PUT', `/v1/beats/${id}/audio`, { token: u.token, bytes: oggOpus(4000), headers: { 'content-type': 'audio/ogg' } });
  assert.equal((await w.post(`/v1/beats/${id}/publish`, u)).status, 200);
  return id;
}

test('gap 1: a Deivox playlist belongs to the team, and whoever leaves it loses the playlist too', async () => {
  const { w, mod, mod2, admin, a, role } = await town();
  const [one, two] = [await w.track(a, 'One'), await w.track(a, 'Two')];
  const id = (await w.post('/v1/playlists', mod, { title: 'Fresh', trackId: one, official: true })).body.playlist.id;
  const own = (await w.post('/v1/playlists', mod, { title: 'For the car', trackId: one })).body.playlist.id;
  assert.equal((await w.get(`/v1/playlists/${id}`, mod)).body.playlist.yours, true);
  await role(mod, 'user');
  assert.equal((await w.get(`/v1/playlists/${id}`, mod)).body.playlist.yours, false);
  assert.deepEqual((await w.get('/v1/me/playlists', mod)).body.playlists.map((p) => p.id), [own]);
  for (const r of [
    await w.patch(`/v1/playlists/${id}`, mod, { title: 'Mine now' }), await w.patch(`/v1/playlists/${id}`, mod, { official: false }),
    await w.put(`/v1/playlists/${id}/tracks/${two}`, mod), await w.del(`/v1/playlists/${id}/tracks/${one}`, mod),
    await w.post(`/v1/playlists/${id}/order`, mod, { trackIds: [one] }), await w.del(`/v1/playlists/${id}`, mod),
    await w.call('PUT', `/v1/playlists/${id}/cover`, { token: mod.token, bytes: jpeg() }),
  ]) assert.deepEqual([r.status, r.body.error], [403, 'not_yours']);
  // Their own stays theirs, and the team goes on with the other.
  assert.equal((await w.put(`/v1/playlists/${own}/tracks/${two}`, mod)).status, 200);
  assert.equal((await w.put(`/v1/playlists/${id}/tracks/${two}`, mod2)).status, 200);
  assert.equal((await w.del(`/v1/playlists/${id}`, mod2)).status, 403);
  assert.equal((await w.del(`/v1/playlists/${id}`, admin)).status, 200);
});

test('gap 2: an admin gives nothing to themselves and takes nothing from the owner or another admin', async () => {
  const { w, boss, admin, mod2, mod, a, role } = await town();
  await role(mod2, 'admin');
  await w.post('/v1/admin/membership', boss, { handle: 'boss', days: 30 });
  await w.post('/v1/admin/verify', boss, { handle: 'boss' });
  const now = () => w.sql('SELECT verified, premium_until FROM users WHERE id = ?', boss.id), before = { ...now() };
  for (const [handle, error] of [['admin', 'yours'], ['boss', 'owner_only'], ['modtwo', 'owner_only']]) {
    for (const [path, body] of [['membership', { days: 0 }], ['membership', { days: 366 }], ['verify', { on: true }], ['verify', { on: false }]]) {
      assert.equal((await w.post(`/v1/admin/${path}`, admin, { handle, ...body })).body.error, error, `${path} ${handle}`);
    }
  }
  assert.deepEqual({ ...now() }, before);
  assert.deepEqual({ ...w.sql('SELECT verified, premium_until FROM users WHERE id = ?', admin.id) }, { verified: 0, premium_until: 0 });
  // For everyone else, and for the owner, it is as it was.
  for (const u of [mod, a]) assert.deepEqual([(await w.post('/v1/admin/membership', admin, { handle: u.handle, days: 7 })).status, (await w.post('/v1/admin/verify', admin, { handle: u.handle })).status], [200, 200]);
  assert.equal((await w.post('/v1/admin/membership', boss, { handle: 'admin', days: 7 })).status, 200);
});

test('gap 3: an admin has no way into the account of someone with a role that only the owner gives', async () => {
  const { w, boss, admin, a, b, role, music, card } = await town();
  const reset = (by, u) => w.post('/v1/admin/password-reset', by, { handle: u.handle });
  // A code from before the role doesn't outlive it.
  const early = (await reset(admin, a)).body.code;
  await music(a, 'curator');
  assert.equal((await w.post('/v1/password/claim', null, { handle: 'artist', key: keyOf('taken-over-1'), code: early })).status, 403);
  assert.equal((await reset(admin, a)).body.error, 'owner_only');
  assert.ok(!(await card(admin, 'user', a.id)).can.includes('reset'));
  assert.ok((await card(boss, 'user', a.id)).can.includes('reset'));
  assert.equal(w.sql('SELECT COUNT(*) n FROM password_claims').n, 0);
  await role(b, 'reviewer');
  assert.equal((await reset(admin, b)).body.error, 'owner_only');
  const code = (await reset(boss, a)).body.code;
  assert.equal((await w.post('/v1/password/claim', null, { handle: 'artist', key: keyOf('it-is-me-again'), code })).status, 200);
  // Without the role an admin helps them back in as before, and a mod too.
  await music(a, 'curator', false);
  assert.equal((await reset(admin, a)).status, 201);
  assert.equal((await reset(admin, { handle: 'modone' })).status, 201);
});

test('gap 4: nobody picks a work they have a part in, the owner included', async () => {
  const { w, boss, mod, mod2, a, b, card } = await town();
  const no = (r) => assert.deepEqual([r.status, r.body.error], [403, 'own_work']);
  const mine = await w.track(boss, 'Mine'), withMe = await w.track(a, 'With a mod'), theirs = await w.track(a, 'Theirs');
  w.env.DB.db.prepare('INSERT INTO track_feats (track_id, user_id, created_at) VALUES (?, ?, 1)').run(withMe, mod.id);
  // Radio.
  no(await w.put(`/v1/radio/${mine}`, boss, {}));
  no(await w.put(`/v1/radio/${withMe}`, mod, { note: 'me' }));
  assert.equal((await w.put(`/v1/radio/${withMe}`, mod2, { note: 'them' })).status, 201);
  no(await w.put(`/v1/radio/${withMe}`, mod, { note: 'my own words' }));
  assert.deepEqual([(await card(mod, 'track', withMe)).item.own, (await card(mod, 'track', withMe)).can.includes('radio'), (await card(mod2, 'track', mine)).item.own], [true, true, false]);
  assert.equal((await w.del(`/v1/radio/${withMe}`, mod)).status, 200); // taking one's own off is fine
  assert.ok(!(await card(mod, 'track', withMe)).can.includes('radio'));
  // Deivox's playlists: made with it, added to it, or turned into one.
  no(await w.post('/v1/playlists', boss, { title: 'Best of', trackId: mine, official: true }));
  assert.equal(w.sql('SELECT COUNT(*) n FROM playlists').n, 0);
  const shelf = (await w.post('/v1/playlists', mod, { title: 'Fresh', trackId: theirs, official: true })).body.playlist.id;
  no(await w.put(`/v1/playlists/${shelf}/tracks/${withMe}`, mod));
  assert.equal((await w.put(`/v1/playlists/${shelf}/tracks/${withMe}`, mod2)).status, 200);
  const own = (await w.post('/v1/playlists', boss, { title: 'My songs', trackId: mine })).body.playlist.id;
  no(await w.patch(`/v1/playlists/${own}`, boss, { official: true }));
  await w.del(`/v1/playlists/${own}/tracks/${mine}`, boss);
  assert.equal((await w.patch(`/v1/playlists/${own}`, boss, { official: true })).body.playlist.official, true);
  // Beat of the day.
  const dusty = await beat(w, mod);
  no(await w.post('/v1/admin/beatday', mod, { beatId: dusty }));
  assert.ok(!(await card(mod, 'beat', dusty)).can.includes('beatday'));
  assert.equal((await w.post('/v1/admin/beatday', boss, { beatId: dusty })).status, 200);
  // Battle of the week.
  const battle = (await w.post('/v1/battles', mod, { trackId: await w.track(mod, 'Verse', 60_000, { battle: true }) })).body.battle.id;
  await w.post(`/v1/battles/${battle}/answer`, b, { trackId: await w.track(b, 'Verse', 60_000, { battle: true }) });
  no(await w.put(`/v1/spotlights/${battle}`, mod));
  assert.equal((await w.put(`/v1/spotlights/${battle}`, mod2)).status, 200);
});

test('gap 5: mods don’t read what is between an account, the admins and the owner, or who judged a song', async () => {
  const { w, boss, admin, mod, a, b, act, card, log, music } = await town();
  await w.post('/v1/admin/credits', boss, { handle: 'fan', credits: 5, note: 'sorry about the refund' });
  await w.post('/v1/admin/password-reset', admin, { handle: 'fan' });
  await w.post('/v1/admin/membership', admin, { handle: 'fan', days: 7 });
  await music(b, 'judge');
  await act(mod, 'warn', 'user', b.id, { reason: 'spam' });
  // They judged a song, and a mod hid what they wrote.
  const song = await w.track(a);
  const { result } = await w.judgeOnce(b, 3, 'The hook at 0:40 is buried under the hats, turn them down.');
  assert.equal(result.status, 200);
  const words = w.sql('SELECT id FROM comments WHERE track_id = ? AND anonymous = 1', song).id;
  await act(mod, 'hide', 'comment', words, { reason: 'other', note: 'hook at 0:40' });
  await w.post('/v1/admin/age-review', boss, { handle: 'fan', decision: 'hold' });

  const seen = async (u) => { const c = await card(u, 'user', b.id); return [c.log.map((l) => l.action).sort(), c.person.taken]; };
  assert.deepEqual(await seen(mod), [['warn'], 0]);
  assert.deepEqual(await seen(admin), [['credits', 'editorial_permission', 'member', 'reset_password', 'warn'], 0]);
  assert.deepEqual(await seen(boss), [['age_hold', 'credits', 'editorial_permission', 'member', 'reset_password', 'warn'], 0]);
  // On the comment itself it stands, without a name.
  const c = await card(mod, 'comment', words);
  assert.deepEqual([c.log.map((l) => l.action), c.person.name, c.person.id, c.person.taken], [['hide'], 'A judge', null, 1]);
  const all = async (u) => new Set((await log(u)).map((l) => l.action));
  for (const x of ['credits', 'reset_password', 'member', 'role', 'editorial_permission', 'age_hold']) {
    assert.ok(!(await all(mod)).has(x), `mod ${x}`);
    assert.equal((await all(admin)).has(x), x !== 'age_hold', `admin ${x}`);
    assert.ok((await all(boss)).has(x), `owner ${x}`);
  }
});

test('gap 6: a mod can’t silence a role the owner gave, and a ban ends roles for good', async () => {
  const { w, boss, admin, mod, mod2, a, b, act, card, music } = await town();
  await music(a, 'curator');
  assert.equal((await act(mod, 'mute', 'user', a.id, { hours: 24, reason: 'spam' })).body.error, 'ask_admin');
  assert.deepEqual((await card(mod, 'user', a.id)).can, ['warn']);
  assert.equal((await act(mod, 'mute', 'user', b.id, { hours: 24, reason: 'spam' })).status, 200);
  assert.equal((await act(admin, 'mute', 'user', a.id, { hours: 24, reason: 'spam' })).status, 200);
  assert.equal((await act(mod, 'unmute', 'user', a.id)).body.error, 'ask_admin');
  assert.equal((await act(admin, 'unmute', 'user', a.id)).status, 200);

  await w.put(`/v1/admin/editorial/artist`, boss, { kind: 'title', key: 'founding_curator', enabled: true });
  await music(mod2, 'curator');
  for (const u of [a, mod2]) {
    assert.equal((await act(admin, 'ban', 'user', u.id)).status, 200);
    assert.equal((await act(admin, 'unban', 'user', u.id)).status, 200);
    const back = { ...u, token: (await w.post('/v1/login', null, { handle: u.handle, key: keyOf('test-pass-123') })).body.token };
    const me = (await w.get('/v1/me', back)).body.user;
    assert.deepEqual([me.role, me.team, me.canCurate, me.canReview], ['user', undefined, false, false]);
  }
  // The honor is no permission, so it stays. What they had is written down for whoever gives it back.
  assert.deepEqual((await w.get('/v1/admin/editorial/artist', boss)).body.person.titles, ['founding_curator']);
  assert.equal(w.sql(`SELECT was FROM mod_actions WHERE action = 'ban' AND person_id = ?`, mod2.id).was, 'mod,curator');
});

test('gap 7: a hidden test song can be put back, is written down, and its artist hears of it', async () => {
  const { w, boss, admin, mod, a, b, card, log, news } = await town();
  const id = await w.track(a, 'Set|aside'), at = '/v1/admin/calibration';
  const inNew = async () => (await w.get('/v1/feed/new', b)).body.tracks.some((t) => t.id === id);
  assert.equal((await w.post(at, admin, { trackId: await w.track(boss), score: 8 })).body.error, 'owner_only');
  assert.equal((await w.post(at, admin, { trackId: id, on: false })).status, 404);
  assert.equal((await w.post(at, admin, { trackId: id, score: 8 })).status, 200);
  assert.equal(await inNew(), false);
  assert.deepEqual([(await news(a))[0].kind, (await news(a))[0].body], ['team', 'test_song|track|||Set/aside|']);
  assert.ok((await card(admin, 'track', id)).can.includes('untest'));
  assert.ok(!(await card(mod, 'track', id)).can.includes('untest'));
  assert.ok(!(await log(mod)).some((l) => l.action === 'test_song')); // mods judge as well
  // A judge has it open while it goes back: nothing is held against them.
  w.randoms(0.01);
  assert.equal((await w.post('/v1/judge/next', b)).body.assignment?.id !== undefined, true);
  assert.equal((await w.post(at, admin, { trackId: id, on: false })).status, 200);
  assert.equal(await inNew(), true);
  assert.deepEqual({ ...w.sql('SELECT is_calibration, calib_score FROM tracks WHERE id = ?', id) }, { is_calibration: 0, calib_score: null });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM assignments WHERE track_id = ? AND calibration = 1 AND status = 'open'`, id).n, 0);
  assert.match((await news(a))[0].body, /^untest_song\|/);
  assert.deepEqual((await log(admin)).filter((l) => l.action.endsWith('test_song')).map((l) => [l.action, l.note]), [['untest_song', ''], ['test_song', 'rated 8']]);
});

test('gap 8: test songs, battle picks, submissions, contests, problems, versions, the shortlist and playlists leave a line', async () => {
  const { w, boss, admin, mod, a, b, log } = await town();
  const last = async () => { const l = (await log(boss))[0]; return [l.action, l.by, l.note]; };
  const battle = (await w.post('/v1/battles', a, { trackId: await w.track(a, 'Verse', 60_000, { battle: true }) })).body.battle.id;
  await w.post(`/v1/battles/${battle}/answer`, b, { trackId: await w.track(b, 'Verse', 60_000, { battle: true }) });
  w.advance(1); await w.put(`/v1/spotlights/${battle}`, mod);
  assert.deepEqual(await last(), ['battle_week', 'modone', '']);
  const song = await w.track(a, 'Pitched');
  await w.post(`/v1/pitches/${song}`, a);
  w.advance(1); await w.del(`/v1/pitches/${song}`, mod);
  assert.deepEqual(await last(), ['unpitch', 'modone', '']);
  const contest = (await w.post('/v1/admin/contests', admin, { title: 'Flip it', startsAt: w.now(), endsAt: w.now() + DAY, beatCleared: true })).body.id;
  w.advance(1); await w.patch(`/v1/admin/contests/${contest}`, admin, { prize: 'A shirt' });
  assert.deepEqual(await last(), ['edit_contest', 'admin', '']);
  w.advance(1); await w.call('PUT', `/v1/admin/contests/${contest}/beat`, { token: admin.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } });
  assert.deepEqual(await last(), ['edit_contest', 'admin', 'beat']);
  const problem = 'p_' + 'a'.repeat(20);
  assert.equal((await w.post('/v1/problems', b, { id: problem, kind: 'told', what: 'It stopped' })).status, 201);
  for (const [method, action] of [['PUT', 'problem_done'], ['DELETE', 'problem_open']]) {
    w.advance(1); await w.call(method, `/v1/admin/problems/${problem}/done`, { token: admin.token });
    assert.deepEqual(await last(), [action, 'admin', '']);
  }
  w.advance(1); await w.post('/v1/admin/releases', boss, { code: 32, name: 'Beta 6', url: 'https://example.com/get' });
  assert.deepEqual(await last(), ['release', 'boss', 'Beta 6']);
  w.advance(1); await w.del('/v1/admin/releases/32', boss);
  assert.deepEqual(await last(), ['unrelease', 'boss', 'number 32']);
  const list = (await w.post('/v1/playlists', mod, { title: 'Fresh', trackId: song, official: true })).body.playlist.id;
  w.advance(1); await w.del(`/v1/playlists/${list}/tracks/${song}`, mod);
  assert.deepEqual(await last(), ['unshelf', 'modone', 'Fresh']);
  w.env.DB.db.prepare(`INSERT INTO team_reviews (id, track_id, user_id, cost, status, shortlist, by_id, said, kind, created_at, due_at, done_at) VALUES ('tr_x', ?, ?, 0, 'done', 1, ?, '{}', 'rap', 1, 1, 1)`).run(song, a.id, mod.id);
  w.advance(1); assert.equal((await w.del('/v1/team/shortlist/tr_x', admin)).status, 200);
  assert.deepEqual(await last(), ['unshortlist', 'admin', '']);
  // Doing nothing writes nothing.
  const n = (await log(boss)).length;
  await w.del(`/v1/pitches/${song}`, mod); await w.del('/v1/admin/releases/32', boss); await w.del('/v1/team/shortlist/tr_x', admin);
  assert.equal((await log(boss)).length, n);
});

test('gap 9: an age review reaches the team, whose tools wait until it is over', async () => {
  const { w, boss, admin, mod, mod2, a, b, role, act } = await town();
  const review = (u, decision) => w.post('/v1/admin/age-review', boss, { handle: u.handle, decision });
  assert.equal((await review(boss, 'hold')).status, 404);
  for (const [u, path, rank] of [[mod, '/v1/admin/reports', 1], [admin, '/v1/admin/problems', 2]]) {
    assert.equal((await review(u, 'hold')).status, 200);
    assert.equal((await w.get(path, u)).status, 403);
    assert.equal((await w.get('/v1/me', u)).body.user.team, undefined);
    assert.equal((await act(u, 'warn', 'user', b.id, { reason: 'spam' })).status, 403);
    // Their place is kept, and still counts for the others.
    assert.equal(w.sql('SELECT role FROM users WHERE id = ?', u.id).role, rank === 2 ? 'admin' : 'mod');
    assert.equal((await act(mod2, 'warn', 'user', u.id, { reason: 'spam' })).body.error, rank === 2 ? 'owner_only' : 'ask_admin');
    assert.equal((await review(u, 'adult_reviewed')).status, 200);
    assert.equal((await w.get(path, u)).status, 200);
  }
  // What Google Play or the phone says of an age counts the same, and nobody under review is taken in.
  await recordVerifiedAgeSignal(w.env, mod.id, 'google_play', '16_17', w.now());
  assert.equal((await w.get('/v1/admin/reports', mod)).status, 403);
  await review(a, 'hold');
  assert.equal((await role(a, 'mod')).body.error, 'not_now');
  // They don't hear of reports either while they can't see them.
  const song = await w.track(b);
  await w.post('/v1/reports', admin, { targetType: 'track', targetId: song, reason: 'spam' });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM notices WHERE kind = 'reports' AND user_id = ?`, mod.id).n, 0);
});

test('gap 10: there is one line of reviews and one check of who may write them', async () => {
  const { w, admin, mod, a, b, music } = await town();
  for (const u of [admin, mod, a]) assert.equal((await w.get('/v1/reviews/queue', u)).status, 404);
  assert.equal((await w.post('/v1/reviews/v_1', admin, { body: 'x'.repeat(300) })).status, 404);
  await music(b, 'reviewer');
  for (const [u, status] of [[admin, 200], [mod, 200], [b, 200], [a, 403]]) assert.equal((await w.get('/v1/team/reviews', u)).status, status);
  await music(admin, 'reviewer', false);
  assert.equal((await w.get('/v1/team/reviews', admin)).status, 403);
});
