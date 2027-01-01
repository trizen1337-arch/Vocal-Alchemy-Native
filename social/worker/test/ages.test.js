// Ages: what a store says, and what each group reaches (docs/age-access/HANDOFF.md).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world, keyOf } from './harness.js';
import { oggOpus } from './fakes.js';
import { bandOfRange, younger } from '../src/age.js';

const HOUR = 3600_000, ALL = { AGE_SIGNAL: 'true', YOUNG_ACCOUNTS: '13_15,16_17', YOUNG_PLACES: 'any', KIDS_SHELF: 'true' };
const BORN = { under_13: '2016-03-09', '13_15': '2012-03-09', '16_17': '2009-03-09', adult: '1990-01-01' };

async function town(vars = ALL) {
  const w = world(vars), boss = await w.user('boss');
  w.lockOwner();
  const mum = await w.user('mum'), artist = await w.user('artist');
  const fresh = () => w.env.DB.db.prepare('UPDATE sessions SET confirmed_at = ?').run(w.now());
  fresh();
  const join = async (handle, group, more = {}) => {
    const { code } = (await w.post('/v1/invites', boss, { uses: 1 })).body;
    const r = await w.post('/v1/signup', null, { handle, key: keyOf('test-pass-123'), inviteCode: code, dateOfBirth: BORN[group], ...more });
    return { status: r.status, body: r.body, handle, token: r.body.token, id: r.body.user?.id };
  };
  const looked = async (kid, by = mum) => {
    const { code } = (await w.post('/v1/me/young/code', kid)).body;
    return w.post('/v1/parent', by, { code, agreed: true, words: '1' });
  };
  /** Somebody of [group] whose parent and the owner both said yes. */
  const kid = async (handle, group, mayPost = false) => {
    const k = await join(handle, group);
    assert.equal(k.status, 201, JSON.stringify(k.body));
    fresh();
    assert.equal((await looked(k)).status, 200);
    assert.equal((await w.post('/v1/admin/young', boss, { handle, ok: true })).status, 200);
    if (mayPost) assert.equal((await w.patch(`/v1/parent/${handle}`, mum, { mayPost: true })).status, 200);
    return k;
  };
  const post = async (k, title = 'Moon Boots', more = {}) => {
    const { version } = (await w.get('/v1/community-rules')).body;
    await w.post('/v1/me/rules', k, { version, accepted: true });
    const c = await w.post('/v1/young/songs', k, { title, durationMs: 60_000, agreed: true, ...more });
    if (c.status !== 201) return c;
    const up = await w.call('PUT', c.body.audioUpload, { token: k.token, bytes: oggOpus(2500), headers: { 'content-type': 'audio/ogg' } });
    assert.equal(up.status, 200, JSON.stringify(up.body));
    return { id: c.body.id };
  };
  const said = (u, lower, source = 'google_play') => w.post('/v1/me/age-signal', u, { source, lower });
  return { w, boss, mum, artist, fresh, join, looked, kid, post, said };
}

test('a range counts as its lower end, and the younger of two counts', () => {
  assert.deepEqual([0, 12, 13, 15, 16, 17, 18, 40, -1, 2.5, null, 'x', undefined].map(bandOfRange),
    ['under_13', 'under_13', '13_15', '13_15', '16_17', '16_17', 'adult', 'adult', 'unknown', 'unknown', 'unknown', 'unknown', 'unknown']);
  assert.equal(younger('adult', '16_17'), '16_17');
  assert.equal(younger('13_15', '16_17'), '13_15');
  assert.equal(younger('unknown', '13_15'), '13_15');
  assert.equal(younger('unknown', 'adult'), 'adult');
  assert.equal(younger('unknown', 'unknown'), 'unknown');
});

test('with nothing switched on it is as it was', async () => {
  const { w, mum, join, said } = await town({});
  for (const g of ['under_13', '13_15', '16_17']) assert.equal((await join('someone', g)).body.error, 'age_required');
  assert.equal((await said(mum, 13)).status, 404);
  assert.equal((await w.post('/v1/parent', mum, { code: 'x', agreed: true, words: '1' })).status, 404);
  assert.deepEqual((await w.get('/v1/shelf')).body, { on: false, songs: [] });
  assert.deepEqual((await w.get('/v1/features')).body.ages, { ask: false, groups: [], shelf: false });
  assert.deepEqual((await w.get('/v1/me/age', mum)).body, { young: null, plain: false });
  // Even with a row that says otherwise nobody loses what they had.
  w.sql(`INSERT INTO account_age_signals (user_id, provider, band, observed_at) VALUES (?, 'os', '13_15', 1) RETURNING 1`, mum.id);
  assert.equal((await w.get('/v1/feed/new', mum)).status, 200);
});

test('under 13 has no account under any setting, and a date nobody has is no account either', async () => {
  const { w, join } = await town({ ...ALL, YOUNG_ACCOUNTS: 'under_13,13_15,16_17,adult' });
  assert.deepEqual((await w.get('/v1/features')).body.ages.groups, ['13_15', '16_17']);
  assert.equal((await join('tiny', 'under_13')).body.error, 'age_required');
  assert.equal((await join('odd', 'adult', { dateOfBirth: '2009-02-30' })).body.error, 'age_required');
  // What the store says wins over a typed date.
  assert.equal((await join('tiny', 'adult', { ageSignal: { source: 'os', lower: 0 } })).body.error, 'age_required');
  assert.equal(w.sql("SELECT COUNT(*) n FROM users WHERE handle IN ('tiny', 'odd')").n, 0);
});

test('a missing, odd or grown-up signal never keeps a grown-up out', async () => {
  const { w, mum, join, said } = await town();
  for (const ageSignal of [undefined, null, 'x', {}, { source: 'os' }, { source: 'os', lower: null }, { source: 'elsewhere', lower: 5 }, { source: 'google_play', lower: 18 }]) {
    const r = await join(`a${Math.random().toString(36).slice(2, 9)}`, 'adult', { ageSignal });
    assert.equal(r.status, 201, JSON.stringify([ageSignal, r.body]));
    assert.equal((await w.get('/v1/feed/new', r)).status, 200);
  }
  for (const lower of [undefined, null, 'x', -3, 400]) assert.equal((await said(mum, lower)).status, 400);
  assert.equal((await said(mum, 18)).body.young, null);
  assert.equal((await w.get('/v1/feed/new', mum)).status, 200);
  // Somebody from before birthdays were asked, with no signal.
  w.env.DB.db.prepare("UPDATE users SET age_band = 'unknown' WHERE id = ?").run(mum.id);
  assert.equal((await w.get('/v1/feed/new', mum)).status, 200);
});

test('a store that says under 18 closes a grown-up account, keeps it theirs, and only that phone or the owner opens it again', async () => {
  const { w, boss, mum, said } = await town({ AGE_SIGNAL: 'true' });
  const song = await w.track(mum, 'Mine');
  assert.deepEqual((await said(mum, 13)).body.young, { group: '13_15', state: 'closed', mayPost: false });
  for (const p of ['/v1/feed/new', '/v1/chats', '/v1/users/boss', '/v1/shop', `/v1/tracks/${song}`]) assert.equal((await w.get(p, mum)).body.error, 'age_closed', p);
  assert.equal((await w.get('/v1/me', mum)).body.user.young.state, 'closed');
  assert.equal((await w.get('/v1/young/mine', mum)).body.songs[0].title, 'Mine');
  assert.equal((await w.get(`/v1/young/songs/${song}/audio`, mum)).status, 200);
  // Another phone that says 18 changes nothing. The one that said it does.
  const other = { token: (await w.post('/v1/login', null, { handle: 'mum', key: keyOf('test-pass-123') })).body.token };
  assert.equal((await said(other, 18)).body.young.state, 'closed');
  assert.equal((await said(mum, 18)).body.young, null);
  assert.equal((await w.get('/v1/feed/new', mum)).status, 200);
  // The owner looks into it, and that is the end of it.
  await said(mum, 13);
  assert.equal((await w.post('/v1/admin/age-review', boss, { handle: 'mum', decision: 'adult_reviewed' })).status, 200);
  assert.equal((await said(mum, 13)).body.young, null);
  // The owner is never locked out by a phone.
  assert.equal((await said(boss, 0)).body.young, null);
  assert.equal((await w.get('/v1/admin/stats', boss)).status, 200);
});

test('nothing opens before a parent and the owner have both said yes', async () => {
  const { w, boss, mum, artist, fresh, join, looked, post } = await town();
  const k = await join('kay', '16_17');
  assert.equal(k.status, 201);
  assert.equal(k.body.user.young.state, 'parent');
  assert.equal(w.sql('SELECT age_band b FROM users WHERE id = ?', k.id).b, '16_17');
  assert.doesNotMatch(JSON.stringify(w.sql('SELECT * FROM users WHERE id = ?', k.id)), /2009-03/);
  assert.equal(w.sql('SELECT COUNT(*) n FROM notices WHERE actor_id = ?', k.id).n, 0);
  assert.equal((await w.get('/v1/young/songs', k)).body.error, 'parent_first');
  const { code, until } = (await w.post('/v1/me/young/code', k)).body;
  assert.equal(until, w.now() + HOUR);
  const claim = (u, more = {}) => w.post('/v1/parent', u, { code, agreed: true, words: '1', ...more });
  assert.equal((await claim(mum, { agreed: false })).body.error, 'agree_first');
  assert.equal((await claim(k)).body.error, 'parent_first');
  // Somebody whose own birthday was never asked, or who is on hold, can't be the grown-up.
  w.env.DB.db.prepare("UPDATE users SET age_band = 'unknown' WHERE id = ?").run(artist.id);
  assert.equal((await claim(artist)).body.error, 'grown_ups_only');
  w.advance(HOUR + 1);
  assert.equal((await claim(mum)).body.error, 'confirm_first');
  fresh();
  assert.equal((await claim(mum)).body.error, 'bad_code');
  assert.equal((await looked(k)).body.people[0].open, false);
  assert.equal((await w.get('/v1/me/age', k)).body.young.state, 'check');
  assert.equal((await w.get('/v1/young/songs', k)).body.error, 'parent_first');
  assert.equal((await w.post('/v1/admin/young', mum, { handle: 'kay', ok: true })).body.error, 'owner_only');
  assert.equal((await w.get('/v1/admin/young', boss)).body.people[0].parent, 'mum');
  assert.equal((await w.post('/v1/admin/young', boss, { handle: 'kay', ok: true })).status, 200);
  assert.equal((await w.get('/v1/young/songs', k)).status, 200);
  // The code is used up, and with it nobody else gets in.
  assert.equal((await w.post('/v1/me/young/code', k)).body.error, 'not_for_you');
  // The parent takes it back: it waits again, and what was up is down.
  await w.patch('/v1/parent/kay', mum, { mayPost: true });
  const { id } = await post(k);
  assert.equal((await w.del('/v1/parent/kay', mum)).status, 200);
  { const r = await w.get(`/v1/tracks/${id}`, artist); assert.ok([404, 410].includes(r.status), `${r.status}`); }
  assert.equal((await w.get('/v1/me/age', k)).body.young.state, 'parent');
});

test('codes can only be tried so often', async () => {
  const { w, mum } = await town();
  let last;
  for (let i = 0; i < 30 && last?.status !== 429; i++) last = await w.post('/v1/parent', mum, { code: `AAAA-BB${i}`, agreed: true, words: '1' });
  assert.equal(last.status, 429);
});

// Every address the server has, asked by somebody of each group. A new one is closed to them until it is let in here and in ages.js.
const source = readFileSync(new URL('../src/index.js', import.meta.url), 'utf8');
const addresses = [...source.matchAll(/\['(GET|HEAD|POST|PUT|PATCH|DELETE)', ['`]([^'`]+)['`]/g)].flatMap(([, m, p]) => (p.includes('${part}') ? ['beat', 'verse'].map((x) => [m, p.replace('${part}', x)]) : [[m, p]])).map(([m, p]) => `${m} ${p.replace(/:[a-z]+/g, 'x1')}`);
const ACCOUNT = `GET /v1/health|GET /v1/legal|GET /rules|GET /privacy|GET /takedown|GET /terms|GET /delete-account|GET /child-safety|GET /v1/app|GET /v1/emoji|GET /v1/features|GET /v1/community-rules|POST /v1/problems|GET /v1/looks/x1
GET /v1/me|DELETE /v1/me|GET /v1/me/age|POST /v1/me/age-signal|GET /v1/me/identity|GET /v1/me/devices|DELETE /v1/me/devices|DELETE /v1/me/devices/x1|DELETE /v1/me/rules|DELETE /v1/me/google|DELETE /v1/me/email|DELETE /v1/me/public-profile
POST /v1/login|POST /v1/signout|POST /v1/password/claim|POST /v1/me/confirm|POST /v1/me/password|POST /v1/me/recovery-code|POST /v1/me/two-step|PUT /v1/me/two-step|DELETE /v1/me/two-step
GET /v1/shelf|GET /v1/shelf/x1/audio|POST /v1/shelf/x1/report|GET /v1/young/mine|GET /v1/young/songs/x1/audio|DELETE /v1/young/songs/x1`.split(/[|\n]/);
const INSIDE = ['GET /v1/young/songs', 'PUT /v1/young/songs/x1/save', 'DELETE /v1/young/songs/x1/save', 'POST /v1/me/rules', 'POST /v1/reports'];

test('of every address there is, each group reaches its own few', async () => {
  const { w, join, kid } = await town();
  const people = { waiting: await join('waits', '16_17'), teen: await kid('teen', '13_15'), older: await kid('older', '16_17'), poster: await kid('poster', '16_17', true) };
  assert.ok(addresses.length > 330, `${addresses.length} addresses found`);
  const allowed = { waiting: [...ACCOUNT, 'POST /v1/me/young/code'], teen: [...ACCOUNT, ...INSIDE], older: [...ACCOUNT, ...INSIDE], poster: [...ACCOUNT, ...INSIDE, 'POST /v1/young/songs', 'PUT /v1/young/songs/x1/audio'] };
  for (const [who, u] of Object.entries(people)) {
    const got = [];
    for (const a of addresses) {
      // What ends the session or the account is asked by nobody here.
      if (/^(DELETE \/v1\/me$|POST \/v1\/(signout|me\/password|password\/claim|login))/.test(a)) { got.push(a); continue; }
      const [m, p] = a.split(' '), r = await w.call(m, p, { token: u.token, ...(m !== 'GET' && m !== 'HEAD' && { json: {} }) });
      if (!['not_for_you', 'ask_parent', 'parent_first'].includes(r.body?.error)) got.push(a);
    }
    assert.deepEqual(got.sort(), [...new Set(allowed[who])].sort(), who);
  }
});

test('13 to 15 hear what a person checked, 16 and 17 what is not explicit, and nobody gets more than a title', async () => {
  const { w, boss, artist, kid } = await town();
  const clean = await w.track(artist, 'Clean one', 60_000, { description: 'look at https://x.y', lyrics: 'la' }), dirty = await w.track(artist, 'Dirty one', 60_000, { explicit: true }), checked = await w.track(artist, 'Checked one', 60_000);
  assert.equal((await w.put(`/v1/shelf/${checked}`, artist, { heard: true })).body.error, 'admins_only');
  assert.equal((await w.put(`/v1/shelf/${checked}`, boss, {})).body.error, 'hear_first');
  assert.equal((await w.put(`/v1/shelf/${dirty}`, boss, { heard: true })).body.error, 'not_for_children');
  assert.equal((await w.put(`/v1/shelf/${checked}`, boss, { heard: true })).status, 201);
  const teen = await kid('teen', '13_15'), older = await kid('older', '16_17');
  const titles = async (u, q = '') => (await w.get(`/v1/young/songs${q}`, u)).body.songs.map((s) => s.title).sort();
  assert.deepEqual(await titles(teen), ['Checked one']);
  assert.deepEqual(await titles(older), ['Checked one', 'Clean one']);
  assert.deepEqual(await titles(older, '?list=picked'), ['Checked one']);
  assert.deepEqual(Object.keys((await w.get('/v1/young/songs', older)).body.songs[0]).sort(), ['artist', 'durationMs', 'id', 'look', 'peaks', 'saved', 'title']);
  const hear = async (u, id) => (await w.get(`/v1/young/songs/${id}/audio`, u)).status;
  assert.deepEqual([await hear(teen, clean), await hear(teen, dirty), await hear(teen, checked)], [404, 404, 200]);
  assert.deepEqual([await hear(older, clean), await hear(older, dirty), await hear(older, checked)], [200, 404, 200]);
  // Kept for themselves: the artist hears nothing of it.
  const before = w.sql('SELECT COUNT(*) n FROM notices').n;
  assert.equal((await w.put(`/v1/young/songs/${checked}/save`, teen)).status, 200);
  assert.equal((await w.put(`/v1/young/songs/${clean}/save`, teen)).status, 404);
  assert.deepEqual(await titles(teen, '?list=saved'), ['Checked one']);
  assert.equal(w.sql('SELECT COUNT(*) n FROM notices').n, before);
  assert.equal(w.sql('SELECT COUNT(*) n FROM plays WHERE user_id = ?', teen.id).n, 0);
  // Marked explicit later, it is gone from all of it at once.
  await w.patch(`/v1/tracks/${checked}`, artist, { explicit: true });
  assert.deepEqual(await titles(teen), []);
  assert.equal(await hear(older, checked), 404);
  assert.deepEqual((await w.get('/v1/shelf')).body.songs, []);
});

test('the shelf needs no account, keeps nothing, and shows the title as it was heard', async () => {
  const { w, boss, artist } = await town({ KIDS_SHELF: 'true' });
  const id = await w.track(artist, 'Good one', 60_000);
  assert.equal((await w.get(`/v1/shelf/${id}/audio`)).status, 404);
  await w.put(`/v1/shelf/${id}`, boss, { heard: true });
  await w.patch(`/v1/tracks/${id}`, artist, { title: 'Now a bad one' });
  const { on, songs } = (await w.get('/v1/shelf')).body;
  assert.ok(on);
  assert.deepEqual(Object.keys(songs[0]).sort(), ['artist', 'durationMs', 'id', 'look', 'peaks', 'title']);
  assert.equal(songs[0].title, 'Good one');
  const a = await w.get(`/v1/shelf/${id}/audio`);
  assert.equal(a.status, 200);
  assert.equal(a.headers.get('set-cookie'), null);
  assert.equal(w.sql('SELECT plays_n n FROM tracks WHERE id = ?', id).n, 0);
  assert.equal((await w.del(`/v1/shelf/${id}`, boss)).status, 200);
  assert.equal((await w.get(`/v1/shelf/${id}/audio`)).status, 404);
  // Gone with its artist.
  await w.put(`/v1/shelf/${id}`, boss, { heard: true });
  w.env.DB.db.prepare('UPDATE sessions SET confirmed_at = ?').run(w.now());
  await w.del('/v1/me', artist);
  assert.deepEqual((await w.get('/v1/shelf')).body.songs, []);
});

test('16 and 17 post when their parent switched it on: a song, and nobody can write to them', async () => {
  const { w, boss, mum, artist, kid, post } = await town();
  const quiet = await kid('quiet', '16_17'), kay = await kid('kay', '16_17', true), teen = await kid('teen', '13_15');
  // 13 to 15 don't post: a parent can't switch it on, and one that is in the row all the same opens nothing.
  assert.equal((await w.patch('/v1/parent/teen', mum, { mayPost: true })).body.error, 'not_for_you');
  assert.equal(w.sql('SELECT may_post m FROM young_people WHERE user_id = ?', teen.id).m, 0);
  w.sql('UPDATE young_people SET may_post = 1 WHERE user_id = ? RETURNING 1', teen.id);
  assert.equal((await w.post('/v1/young/songs', quiet, { title: 'x', durationMs: 5000, agreed: true })).body.error, 'ask_parent');
  assert.equal((await w.post('/v1/young/songs', teen, { title: 'x', durationMs: 5000, agreed: true })).body.error, 'ask_parent');
  assert.equal((await w.post('/v1/young/songs', kay, { title: 'x', durationMs: 5000, agreed: true })).body.error, 'rules_required');
  for (const title of ['call 555 123 4567', '@kay', 'kay.com']) assert.equal((await post(kay, title)).body.error, 'no_contact', title);
  const { id } = await post(kay, 'Moon Boots', { description: 'write me', lyrics: 'x', explicit: true, feats: ['artist'], contestId: 'x', cover: 'x' });
  const seen = (await w.get(`/v1/tracks/${id}`, artist)).body.track;
  assert.deepEqual([seen.title, seen.description, seen.lyrics, seen.explicit, seen.feats, seen.cover, seen.link], ['Moon Boots', '', '', false, [], null, undefined]);
  assert.ok((await w.get('/v1/feed/new', artist)).body.tracks.some((t) => t.id === id));
  // Every way there is of reaching somebody.
  const no = async (r) => assert.ok(['no_user', 'comments_closed', 'not_for_you', 'no_judge'].includes((await r).body.error), JSON.stringify((await r).body));
  await no(w.post(`/v1/tracks/${id}/comments`, artist, { body: 'hi' }));
  await no(w.post('/v1/messages/kay', artist, { body: 'hi' }));
  await no(w.get('/v1/messages/kay', artist));
  await no(w.put('/v1/users/kay/follow', artist));
  await no(w.post('/v1/gift/kay', artist, { credits: 5 }));
  await no(w.post('/v1/collabs', artist, { partner: 'kay', title: 'x' }));
  await no(w.post('/v1/battles', artist, { to: 'kay', trackId: await w.track(artist, 'v', 60_000, { battle: true }) }));
  await no(w.post('/v1/shared', artist, { title: 'x', invite: ['kay'], people: ['kay'], handles: ['kay'] }).then(async (r) => (r.status === 201 ? w.post(`/v1/shared/${r.body.song?.id ?? r.body.id}/invite`, artist, { handles: ['kay'], people: ['kay'], invite: ['kay'] }) : r)));
  await no(w.post('/v1/tracks', artist, { title: 'x', durationMs: 5000, feats: ['kay'] }));
  const { user } = (await w.get('/v1/users/kay', artist)).body;
  assert.deepEqual([user.noContact, user.links, user.avatar, user.online, user.publicProfileUrl, user.young], [true, [], null, false, null, undefined]);
  // Blind judging would bring them words from strangers.
  for (let i = 0; i < 4; i++) { const n = (await w.post('/v1/judge/next', mum)).body.assignment; if (!n) break; assert.notEqual(w.sql('SELECT track_id t FROM assignments WHERE id = ?', n.id).t, id); await w.post(`/v1/judge/${n.id}/skip`, mum); }
  assert.equal((await w.get(`/s/${id}`)).status, 404);
  assert.equal(w.sql('SELECT COUNT(*) n FROM notices WHERE user_id = ?', kay.id).n, 0);
  // The parent sees it and can take it all back, or delete the account.
  assert.equal((await w.get('/v1/parent', mum)).body.people.find((p) => p.handle === 'kay').songs, 1);
  assert.equal((await w.post('/v1/parent/kay/delete', artist)).body.error, 'no_user');
  assert.equal((await w.post('/v1/parent/kay/delete', mum)).status, 200);
  assert.equal(w.sql('SELECT deleted d FROM users WHERE id = ?', kay.id).d, 1);
  assert.equal(w.sql('SELECT COUNT(*) n FROM young_people WHERE user_id = ?', kay.id).n, 0);
  assert.equal(w.sql('SELECT status s FROM tracks WHERE id = ?', id).s, 'removed');
  // When the parent goes, whoever they looked after waits again.
  w.env.DB.db.prepare('UPDATE sessions SET confirmed_at = ?').run(w.now());
  assert.equal((await w.del('/v1/me', mum)).status, 200);
  assert.equal((await w.get('/v1/me/age', quiet)).body.young.state, 'parent');
  void boss;
});

test('a parent who is banned no longer stands for anybody', async () => {
  const { w, mum, kid } = await town(), k = await kid('kay', '16_17');
  w.env.DB.db.prepare('UPDATE users SET banned = 1 WHERE id = ?').run(mum.id);
  assert.equal((await w.get('/v1/young/songs', k)).body.error, 'parent_first');
});

test('switched off again, their accounts close and stay theirs', async () => {
  const { w, kid } = await town(), k = await kid('kay', '16_17');
  w.env.YOUNG_ACCOUNTS = '13_15';
  assert.equal((await w.get('/v1/young/songs', k)).body.error, 'age_closed');
  w.env.DB.db.prepare('UPDATE sessions SET confirmed_at = ?').run(w.now());
  assert.equal((await w.del('/v1/me', k)).status, 200);
});

test('a plain feed is in the same order for everybody until 18 is more than typed', async () => {
  const { w, boss, mum, artist, said } = await town({ AGE_SIGNAL: 'true', FEED_NEEDS_AGE: 'true' });
  const one = await w.track(artist, 'One', 60_000), two = await w.track(artist, 'Two', 60_000), three = await w.track(artist, 'Three', 60_000);
  const order = async (u) => (await w.get('/v1/feed/hot', u)).body.tracks.map((t) => t.id);
  const first = await order(boss);
  assert.equal(new Set([one, two, three, ...first]).size, 3);
  await w.post(`/v1/tracks/${first[0]}/play`, mum, { source: 'organic' });
  w.advance(1000);
  assert.deepEqual(await order(mum), first);
  assert.equal((await w.get('/v1/me', mum)).body.user.plain, true);
  assert.equal((await said(mum, 18)).body.plain, false);
  assert.notDeepEqual(await order(mum), first);
});

test('disabling youth flags preserves guardian revocation and does not reopen a youth account', async () => {
  const { w, mum, artist, kid } = await town();
  const teen = await kid('teenoff', '16_17', true);
  w.env.YOUNG_ACCOUNTS = '';
  w.env.AGE_SIGNAL = 'false';
  w.env.KIDS_SHELF = 'false';
  const guardian = await w.get('/v1/parent', mum);
  assert.equal(guardian.body.on, false);
  assert.equal(guardian.body.people[0].handle, 'teenoff');
  assert.equal(guardian.body.people[0].mayPost, false);
  assert.deepEqual((await w.get('/v1/parent', artist)).body.people, []);
  assert.equal((await w.patch('/v1/parent/teenoff', mum, { mayPost: true })).status, 403);
  assert.equal((await w.get('/v1/me/age', teen)).body.young.state, 'closed');
  assert.equal((await w.get('/v1/shared?tab=mine', teen)).status, 403);
  assert.equal((await w.del('/v1/parent/teenoff', mum)).status, 200);
  assert.deepEqual((await w.get('/v1/parent', mum)).body.people, []);
});

test('direct youth audio and saved-song access honor blocking in both directions', async () => {
  const { w, artist, kid } = await town();
  const teen = await kid('teenaudio', '16_17'), id = await w.track(artist, 'A clean song', 60_000);
  assert.equal((await w.get(`/v1/young/songs/${id}/audio`, teen)).status, 200);
  // Seed a block as a would-be blocked adult; the youth cannot access social block routes.
  w.sql('INSERT INTO blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?) RETURNING 1', artist.id, teen.id, w.now());
  assert.equal((await w.get('/v1/young/songs', teen)).body.songs.some(s => s.id === id), false);
  assert.equal((await w.get(`/v1/young/songs/${id}/audio`, teen)).status, 404);
  assert.equal((await w.put(`/v1/young/songs/${id}/save`, teen)).status, 404);
  w.sql('DELETE FROM blocks WHERE blocker_id = ? AND blocked_id = ? RETURNING 1', artist.id, teen.id);
  w.sql('INSERT INTO blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?) RETURNING 1', teen.id, artist.id, w.now());
  assert.equal((await w.get(`/v1/young/songs/${id}/audio`, teen)).status, 404);
  assert.equal((await w.put(`/v1/young/songs/${id}/save`, teen)).status, 404);
});

test('anonymous shelf report removes the shelf listing, not the underlying public track', async () => {
  const { w, boss, artist } = await town({ KIDS_SHELF: 'true' });
  const id = await w.track(artist, 'Shelf song', 60_000);
  assert.equal((await w.put(`/v1/shelf/${id}`, boss, { heard: true })).status, 201);
  const r = await w.post(`/v1/shelf/${id}/report`, null);
  assert.equal(r.status, 200);
  assert.equal(r.headers.get('set-cookie'), null);
  assert.equal((await w.get(`/v1/shelf/${id}/audio`)).status, 404);
  assert.equal(w.sql('SELECT status FROM tracks WHERE id = ?', id).status, 'live');
  assert.equal(w.sql("SELECT COUNT(*) n FROM reports WHERE target_id = ? AND reporter_id = 'shelf'", id).n, 1);
  assert.equal((await w.post(`/v1/shelf/${id}/report`, null)).status, 404);
});

test("a parent's no to posting counts at once, whatever is switched off and whatever is on hold", async () => {
  const { w, boss, mum, kid, post } = await town();
  const kay = await kid('kay', '16_17', true), stored = () => w.sql('SELECT may_post m FROM young_people WHERE user_id = ?', kay.id).m;
  const c = await post(kay);
  assert.ok(c.id);
  const again = () => w.post('/v1/young/songs', kay, { title: 'Again', durationMs: 5000, agreed: true });
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: false })).status, 200);
  assert.equal(stored(), 0);
  assert.equal((await again()).body.error, 'ask_parent');
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: true })).status, 200);
  assert.equal((await again()).status, 201);
  // The parent's own account is looked into: they can't say yes, and can say no.
  w.sql('UPDATE users SET age_hold = 1 WHERE id = ? RETURNING 1', mum.id);
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: true })).body.error, 'grown_ups_only');
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: false })).status, 200);
  assert.equal(stored(), 0);
  w.sql('UPDATE users SET age_hold = 0 WHERE id = ? RETURNING 1', mum.id);
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: true })).status, 200);
  // All switched off: the no is kept, and is still a no when it is on again.
  const was = w.env.YOUNG_ACCOUNTS;
  w.env.YOUNG_ACCOUNTS = ''; w.env.AGE_SIGNAL = 'false';
  assert.equal((await again()).body.error, 'age_closed');
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: true })).status, 403);
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: false })).status, 200);
  w.env.YOUNG_ACCOUNTS = was; w.env.AGE_SIGNAL = 'true';
  assert.equal((await again()).body.error, 'ask_parent');
  // And the owner's no takes posting with it.
  assert.equal((await w.patch('/v1/parent/kay', mum, { mayPost: true })).status, 200);
  assert.equal((await w.post('/v1/admin/young', boss, { handle: 'kay', ok: false })).status, 200);
  assert.equal(stored(), 0);
  assert.equal((await again()).body.error, 'parent_first');
});

const at = (region, country = 'US') => ({ country, regionCode: region });
const TEEN = { YOUNG_ACCOUNTS: '16_17' };

test('under 18 joins only where it is open, and a place nobody can tell is closed', async () => {
  const { w, boss } = await town(TEEN);
  const join = async (handle, born, cf) => {
    const { code } = (await w.post('/v1/invites', boss, { uses: 1 })).body;
    return w.call('POST', '/v1/signup', { cf, json: { handle, key: keyOf('test-pass-123'), inviteCode: code, dateOfBirth: born } });
  };
  const closed = ['AL', 'AR', 'CA', 'CO', 'CT', 'LA', 'MS', 'MT', 'NE', 'NY', 'TN', 'TX', 'UT', 'VT'].map((r) => at(r));
  for (const cf of [...closed, at('ON', 'CA'), at('ENG', 'GB'), { country: 'US' }, { country: 'XX' }, {}, undefined]) {
    const r = await join('teen_no', BORN['16_17'], cf);
    assert.equal(r.body.error, 'place_closed', JSON.stringify(cf));
    assert.deepEqual((await w.call('GET', '/v1/features', { cf })).body.ages.groups, [], JSON.stringify(cf));
  }
  // It is never asked of a grown-up.
  for (const [i, cf] of [...closed.slice(0, 2), undefined].entries()) assert.equal((await join(`grown_${i}`, BORN.adult, cf)).status, 201);
  assert.deepEqual((await w.call('GET', '/v1/features', { cf: at('MI') })).body.ages.groups, ['16_17']);
  const teen = await join('teen_yes', BORN['16_17'], at('MI'));
  assert.equal(teen.status, 201, JSON.stringify(teen.body));
  assert.equal(teen.body.user.young.state, 'parent');
  // Only the group that is open, wherever it is.
  assert.equal((await join('teen_15', BORN['13_15'], at('MI'))).body.error, 'age_required');
  assert.equal((await join('child', BORN.under_13, at('MI'))).body.error, 'age_required');
  // The code for a parent isn't made somewhere closed either.
  assert.equal((await w.call('POST', '/v1/me/young/code', { token: teen.body.token, json: {}, cf: at('TN') })).body.error, 'place_closed');
  assert.equal((await w.call('POST', '/v1/me/young/code', { token: teen.body.token, json: {}, cf: at('MI') })).status, 200);
});

test('the list of places can be replaced', async () => {
  const { w } = await town({ ...TEEN, YOUNG_PLACES: 'US-MI, CA' });
  const groups = async (cf) => (await w.call('GET', '/v1/features', { cf })).body.ages.groups.length;
  assert.deepEqual(await Promise.all([at('MI'), at('OH'), at('ON', 'CA'), undefined].map(groups)), [1, 0, 1, 0]);
});

test('accounts from before birthdays were asked are asked, once younger people can be here', async () => {
  for (const [vars, asks] of [[{}, undefined], [TEEN, true]]) {
    const { w, mum, boss } = await town(vars);
    assert.equal((await w.get('/v1/me', mum)).body.user.askAdult, undefined);
    w.sql(`UPDATE users SET age_band = 'unknown' RETURNING 1`);
    assert.equal((await w.get('/v1/me', mum)).body.user.askAdult, asks);
    assert.equal((await w.get('/v1/me', boss)).body.user.askAdult, undefined);
  }
});

test('the pages say who may be here, and change with the setting', async () => {
  const read = async (vars, path) => new TextDecoder().decode((await world(vars).call('GET', path)).body);
  const pages = async (vars) => Object.fromEntries(await Promise.all(['/rules', '/privacy', '/terms'].map(async (p) => [p, String(await read(vars, p))])));
  const off = await pages({}), teens = await pages(TEEN);
  assert.match(off['/rules'], /You’re 18 or older/);
  assert.match(off['/privacy'], /isn’t for anyone under 18/);
  assert.match(off['/terms'], /18 to use Deivox/);
  assert.match(teens['/rules'], /people of 16 to 17/);
  assert.doesNotMatch(teens['/rules'], /You’re 18 or older/);
  assert.match(teens['/privacy'], /people of 16 to 17 can have an account once a parent/);
  assert.doesNotMatch(teens['/privacy'], /isn’t for anyone under 18|Google Play for your age range/);
  assert.match(teens['/terms'], /need to be 18 to buy/);
  assert.match((await pages({ ...TEEN, AGE_SIGNAL: 'true' }))['/privacy'], /Google Play for your age range/);
});
