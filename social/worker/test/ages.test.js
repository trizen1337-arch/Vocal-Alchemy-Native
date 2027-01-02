// Ages: what a store says, and what each group reaches (docs/age-access/HANDOFF.md).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world, keyOf } from './harness.js';
import { oggOpus } from './fakes.js';
import { bandOfRange, younger } from '../src/age.js';

const DAY = 86_400_000, outbox = [], MAIL = { MAIL: { send: async (m) => { outbox.push(m); } }, MAIL_FROM: 'hello@deivox.test', SITE_URL: 'https://deivox.test' };
const ALL = { ...MAIL, AGE_SIGNAL: 'true', YOUNG_ACCOUNTS: '13_15,16_17', YOUNG_PLACES: 'any', KIDS_SHELF: 'true' };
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
  const link = () => outbox.at(-1).text.match(/#k=(\S+)/)[1];
  /** They give [address], and whoever reads that mail says yes. */
  const ask = async (k, email = `${k.handle}.mum@home.test`) => {
    const r = await w.post('/v1/me/young/parent', k, { email });
    assert.equal(r.status, 200, JSON.stringify(r.body));
    return link();
  };
  const say = (key, more = {}) => w.post('/v1/parent/say', null, { key, agreed: true, words: '2', mayPost: false, mayChat: false, ...more });
  /** Somebody of [group] whose parent said yes. */
  const kid = async (handle, group, mayPost = false, mayChat = false) => {
    const k = await join(handle, group);
    assert.equal(k.status, 201, JSON.stringify(k.body));
    k.key = await ask(k);
    const r = await say(k.key, { mayPost, mayChat });
    assert.equal(r.status, 200, JSON.stringify(r.body));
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
  return { w, boss, mum, artist, fresh, join, ask, say, kid, post, said };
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
  assert.equal((await w.post('/v1/parent/say', null, { key: 'x', agreed: true, words: '2', mayPost: true, mayChat: true })).status, 404);
  // The setting alone opens nothing while no mail can go to a parent.
  { const t = await town({ ...ALL, MAIL: undefined }); assert.deepEqual((await t.w.get('/v1/features')).body.ages.groups, []); assert.equal((await t.join('teen', '16_17')).body.error, 'age_required'); }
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
  assert.deepEqual((await said(mum, 13)).body.young, { group: '13_15', state: 'closed', mayPost: false, mayChat: false });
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

test('nothing opens before somebody at the parent\'s address said yes, and the address is not kept', async () => {
  const { w, boss, artist, join, ask, say, post } = await town();
  const k = await join('kay', '13_15');
  assert.equal(k.status, 201);
  assert.equal(k.body.user.young.state, 'parent');
  assert.equal(w.sql('SELECT age_band b FROM users WHERE id = ?', k.id).b, '13_15');
  assert.doesNotMatch(JSON.stringify(w.sql('SELECT * FROM users WHERE id = ?', k.id)), /2012-03/);
  assert.equal((await w.get('/v1/young/songs', k)).body.error, 'parent_first');
  assert.equal((await w.post('/v1/me/young/code', k)).body.error, 'update_first');
  for (const email of ['x', '', null, 'a b@c.de', 'a@b']) assert.equal((await w.post('/v1/me/young/parent', k, { email })).body.error, 'bad_email');
  const first = await ask(k, 'Mum@Home.test'), key = await ask(k, 'mum@home.test');
  assert.deepEqual([outbox.at(-1).to, outbox.at(-1).from], ['mum@home.test', { email: 'hello@deivox.test', name: 'Deivox' }]);
  assert.match(outbox.at(-1).text, /@kay/);
  assert.equal((await w.get('/v1/me/age', k)).body.young.state, 'asked');
  assert.equal((await w.get('/v1/young/songs', k)).body.error, 'parent_first');
  const row = JSON.stringify(w.sql('SELECT * FROM young_people WHERE user_id = ?', k.id));
  assert.ok(!/mum|home\.test/i.test(row) && !row.includes(key), row);
  // The newer link took the older one's place, and looking isn't saying yes.
  assert.equal((await w.post('/v1/parent/look', null, { key: first })).body.error, 'bad_link');
  const seen = (await w.post('/v1/parent/look', null, { key })).body;
  assert.deepEqual([seen.handle, seen.group, seen.on, seen.yes, seen.mayPost, seen.mayChat, seen.songs], ['kay', '13_15', true, false, false, false, []]);
  for (const more of [{ agreed: false }, { words: '1' }]) assert.equal((await say(key, more)).body.error, 'agree_first');
  assert.equal((await say(key, { mayChat: 'yes' })).body.error, 'bad_field');
  assert.equal((await say(key)).body.yes, true);
  assert.equal((await w.get('/v1/young/songs', k)).status, 200);
  // A parent on the phone where the young one is signed in: the link decides.
  assert.equal((await w.post('/v1/parent/say', k, { key, mayPost: true, mayChat: false })).body.mayPost, true);
  assert.equal((await w.post('/v1/me/young/parent', k, { email: 'other@home.test' })).body.error, 'not_for_you');
  // The parent takes it back: it waits again, and what was up is down.
  const { id } = await post(k);
  assert.equal((await w.post('/v1/parent/back', null, { key })).status, 200);
  assert.equal(w.sql('SELECT status s FROM tracks WHERE id = ?', id).s, 'removed');
  assert.equal((await w.get('/v1/me/age', k)).body.young.state, 'parent');
  assert.equal((await w.post('/v1/parent/look', null, { key })).body.error, 'bad_link');
  void boss; void artist;
});

test('a link works for 7 days, and what nobody answered is gone after that', async () => {
  const { w, join, ask, say } = await town(), k = await join('kay', '16_17'), key = await ask(k);
  w.advance(7 * DAY + 1);
  assert.equal((await say(key)).body.error, 'bad_link');
  const { scheduled } = await import('../src/index.js');
  await scheduled({ scheduledTime: Math.floor(w.now() / 600_000) * 600_000 }, w.env);
  assert.deepEqual({ ...w.sql('SELECT parent_hash h, code_hash c FROM young_people WHERE user_id = ?', k.id) }, { h: null, c: null });
});

test('a new link goes only to the address that said yes, and the answer never says which that is', async () => {
  const { w, kid } = await town(), k = await kid('kay', '16_17'), before = outbox.length;
  for (const b of [{ handle: 'kay', email: 'somebody@else.test' }, { handle: 'nobody', email: 'kay.mum@home.test' }]) assert.deepEqual((await w.post('/v1/parent/link', null, b)).body, { ok: true });
  assert.equal(outbox.length, before);
  assert.deepEqual((await w.post('/v1/parent/link', null, { handle: '@kay', email: 'KAY.mum@home.test' })).body, { ok: true });
  assert.equal(outbox.length, before + 1);
  const key = outbox.at(-1).text.match(/#k=(\S+)/)[1];
  assert.equal((await w.post('/v1/parent/look', null, { key })).body.yes, true);
  assert.equal((await w.post('/v1/parent/look', null, { key: k.key })).body.error, 'bad_link');
  // So many a day, and no more; the answer stays the same.
  for (let i = 0; i < 6; i++) assert.deepEqual((await w.post('/v1/parent/link', null, { handle: 'kay', email: 'kay.mum@home.test' })).body, { ok: true });
  assert.ok(outbox.length <= before + 3);
});

test('mail can not be used to bother somebody', async () => {
  const { w, join, ask } = await town(), k = await join('kay', '16_17');
  const key = await ask(k, 'stranger@home.test');
  assert.equal((await w.post('/v1/parent/no', null, { key })).status, 200);
  assert.equal((await w.get('/v1/me/age', k)).body.young.state, 'parent');
  assert.equal((await w.post('/v1/me/young/parent', k, { email: 'stranger@home.test' })).body.error, 'not_there');
  let last;
  for (let i = 0; i < 4; i++) last = await w.post('/v1/me/young/parent', k, { email: `p${i}@home.test` });
  assert.equal(last.status, 429);
  // One address, whoever gives it.
  let n = 0;
  for (let i = 0; i < 7; i++) n += (await w.post('/v1/me/young/parent', await join(`kid${i}`, '16_17'), { email: 'same@home.test' })).status === 200;
  assert.equal(n, 5);
});

test('a mail that fails is told, and not logged with the address', async () => {
  const { w, join } = await town({ ...ALL, MAIL: { send: async (m) => { throw new Error(`no such box ${m.to}`); } } }), k = await join('kay', '16_17');
  const lines = [], was = console.error;
  console.error = (...a) => lines.push(a.join(' '));
  try { assert.equal((await w.post('/v1/me/young/parent', k, { email: 'mum@home.test' })).body.error, 'mail_failed'); } finally { console.error = was; }
  assert.ok(lines.length && !lines.some((l) => /home\.test/.test(l)), lines.join());
});

// Every address the server has, asked by somebody of each group. A new one is closed to them until it is let in here and in ages.js.
const source = readFileSync(new URL('../src/index.js', import.meta.url), 'utf8');
const addresses = [...source.matchAll(/\['(GET|HEAD|POST|PUT|PATCH|DELETE)', ['`]([^'`]+)['`]/g)].flatMap(([, m, p]) => (p.includes('${part}') ? ['beat', 'verse'].map((x) => [m, p.replace('${part}', x)]) : [[m, p]])).map(([m, p]) => `${m} ${p.replace(/:[a-z]+/g, 'x1')}`);
const ACCOUNT = `GET /v1/health|GET /v1/legal|GET /rules|GET /privacy|GET /takedown|GET /terms|GET /delete-account|GET /child-safety|GET /v1/app|GET /v1/emoji|GET /v1/features|GET /v1/community-rules|POST /v1/problems|GET /v1/looks/x1
GET /v1/me|DELETE /v1/me|GET /v1/me/age|POST /v1/me/age-signal|GET /v1/me/identity|GET /v1/me/devices|DELETE /v1/me/devices|DELETE /v1/me/devices/x1|DELETE /v1/me/rules|DELETE /v1/me/google|DELETE /v1/me/email|DELETE /v1/me/public-profile
POST /v1/login|POST /v1/signout|POST /v1/password/claim|POST /v1/me/confirm|POST /v1/me/password|POST /v1/me/recovery-code|POST /v1/me/two-step|PUT /v1/me/two-step|DELETE /v1/me/two-step
POST /v1/parent/look|POST /v1/parent/say|POST /v1/parent/back|POST /v1/parent/no|POST /v1/parent/delete|POST /v1/parent/link
GET /v1/shelf|GET /v1/shelf/x1/audio|POST /v1/shelf/x1/report|GET /v1/young/mine|GET /v1/young/songs/x1/audio|DELETE /v1/young/songs/x1`.split(/[|\n]/);
const INSIDE = ['GET /v1/young/songs', 'PUT /v1/young/songs/x1/save', 'DELETE /v1/young/songs/x1/save', 'POST /v1/me/rules', 'POST /v1/reports'];
const CHAT = ['GET /v1/young/rooms', 'GET /v1/young/rooms/x1/messages', 'POST /v1/young/rooms/x1/messages', 'DELETE /v1/young/rooms/x1/messages/x1', 'PUT /v1/young/rooms/x1/messages/x1/hide', 'DELETE /v1/young/hidden'];

test('of every address there is, each group reaches its own few', async () => {
  const { w, join, kid } = await town();
  const people = { waiting: await join('waits', '16_17'), teen: await kid('teen', '13_15'), older: await kid('older', '16_17'), poster: await kid('poster', '13_15', true), talker: await kid('talker', '13_15', false, true) };
  assert.ok(addresses.length > 330, `${addresses.length} addresses found`);
  const allowed = { waiting: [...ACCOUNT, 'POST /v1/me/young/code', 'POST /v1/me/young/parent'], teen: [...ACCOUNT, ...INSIDE], older: [...ACCOUNT, ...INSIDE], poster: [...ACCOUNT, ...INSIDE, 'POST /v1/young/songs', 'PUT /v1/young/songs/x1/audio'], talker: [...ACCOUNT, ...INSIDE, ...CHAT] };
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

test('they hear each other first, then what is not explicit, and nobody gets more than a title', async () => {
  const { w, artist, kid, post } = await town();
  const clean = await w.track(artist, 'Clean one', 60_000, { description: 'look at https://x.y', lyrics: 'la' }), dirty = await w.track(artist, 'Dirty one', 60_000, { explicit: true });
  w.advance(1000);
  const named = await w.track(artist, 'Fuck that one', 60_000);
  const kay = await kid('kay', '13_15', true), sam = await kid('sam', '16_17', true);
  const a = await post(kay, 'Kay one');
  w.advance(1000);
  const b = await post(sam, 'Sam one');
  w.advance(1000);
  const newest = await w.track(artist, 'Newest', 60_000);
  const list = async (u, q = '') => (await w.get(`/v1/young/songs${q}`, u)).body.songs;
  for (const u of [kay, sam]) assert.deepEqual((await list(u)).map((s) => [s.title, s.ours]), [['Sam one', true], ['Kay one', true], ['Newest', false], ['Clean one', false]]);
  assert.deepEqual(Object.keys((await list(sam))[0]).sort(), ['artist', 'at', 'durationMs', 'id', 'look', 'ours', 'peaks', 'saved', 'title']);
  const hear = async (u, id) => (await w.get(`/v1/young/songs/${id}/audio`, u)).status;
  assert.deepEqual([await hear(kay, clean), await hear(kay, dirty), await hear(kay, b.id), await hear(sam, a.id)], [200, 404, 200, 200]);
  // Going on from a place reaches every song once, across the two halves.
  const place = (await w.get('/v1/young/songs', kay)).body;
  assert.equal(place.next, null);
  const from = w.sql('SELECT live_at a FROM tracks WHERE id = ?', a.id).a + 1e13;
  assert.deepEqual((await list(kay, `?before=${from}`)).map((s) => s.title), ['Newest', 'Clean one']);
  // Kept for themselves: the artist hears nothing of it.
  const before = w.sql('SELECT COUNT(*) n FROM notices').n;
  assert.equal((await w.put(`/v1/young/songs/${clean}/save`, kay)).status, 200);
  assert.equal((await w.put(`/v1/young/songs/${dirty}/save`, kay)).status, 404);
  assert.deepEqual((await list(kay, '?list=saved')).map((s) => s.title), ['Clean one']);
  assert.equal(w.sql('SELECT COUNT(*) n FROM notices').n, before);
  assert.equal(w.sql('SELECT COUNT(*) n FROM plays WHERE user_id = ?', kay.id).n, 0);
  // Marked explicit later, it is gone from all of it at once.
  await w.patch(`/v1/tracks/${clean}`, artist, { explicit: true });
  assert.equal(await hear(sam, clean), 404);
  void named; void newest;
});

test('what they post is in no list, chart, feed, count or battle of the others', async () => {
  const { w, boss, artist, kid, post } = await town(), kay = await kid('kay', '13_15', true), sam = await kid('sam', '16_17');
  const { id } = await post(kay, 'Moon Boots');
  const titles = async (u) => (await w.get('/v1/young/songs', u)).body.songs.map((s) => s.title);
  assert.equal((await w.get(`/v1/young/songs/${id}/audio`, boss)).status, 200);
  assert.equal((await w.get(`/v1/young/songs/${id}/audio`, artist)).status, 404);
  assert.deepEqual(await titles(sam), ['Moon Boots']);
  // Every list there is, asked by a grown-up and by the owner.
  for (const u of [artist, boss]) for (const a of addresses.filter((x) => x.startsWith('GET ') && !/admin|young|x1/.test(x))) {
    const r = await w.get(a.slice(4), u);
    assert.ok(!JSON.stringify(r.body ?? '').includes(id), a);
  }
  for (const p of ['/v1/feed/new', '/v1/feed/hot', '/v1/feed/following', '/v1/radio', '/v1/top', '/v1/discover', '/v1/users/kay', '/v1/users/kay/tracks', '/v1/search?q=moon', '/v1/find?q=moon', '/s/' + id]) assert.ok(!JSON.stringify((await w.get(p, artist)).body ?? '').includes('Moon Boots'), p);
  assert.ok([403, 404, 410].includes((await w.get(`/v1/tracks/${id}`, artist)).status));
  for (const [m, p, json] of [['POST', `/v1/tracks/${id}/play`, { source: 'organic' }], ['PUT', `/v1/tracks/${id}/like`, {}], ['POST', `/v1/tracks/${id}/comments`, { body: 'hi' }]]) assert.ok((await w.call(m, p, { token: artist.token, json })).status >= 400, p);
  assert.deepEqual({ ...w.sql('SELECT plays_n p, likes_n l, status s FROM tracks WHERE id = ?', id) }, { p: 0, l: 0, s: 'young' });
  // One report takes it down until somebody looked, and back up it is still only among them.
  assert.equal((await w.post('/v1/reports', sam, { targetType: 'track', targetId: id, reason: 'other' })).body.hidden, true);
  assert.deepEqual(await titles(sam), []);
  const act = (action, targetId = id) => w.post('/v1/admin/actions', boss, { action, targetType: 'track', targetId });
  assert.equal((await act('restore')).status, 200);
  assert.equal(w.sql('SELECT status s FROM tracks WHERE id = ?', id).s, 'young');
  // A person looked: one report isn't enough any more.
  const lee = await kid('lee', '13_15');
  const report = async (u, targetId) => (await w.post('/v1/reports', u, { targetType: 'track', targetId, reason: 'other' })).body.hidden;
  assert.equal(await report(lee, id), false);
  // And one person can't take down song after song.
  const more = [];
  for (let i = 0; i < 4; i++) more.push((await post(kay, `Song ${'abcd'[i]}`)).id);
  assert.deepEqual([await report(lee, more[0]), await report(lee, more[1]), await report(lee, more[2])], [true, true, false]);
  w.advance(DAY + 1);
  await act('restore', more[0]); await act('dismiss', id);
  assert.equal(await report(lee, more[3]), false);
});

test('they post when their parent switched it on: a song, and nobody can write to them', async () => {
  const { w, boss, mum, artist, kid, post } = await town();
  const quiet = await kid('quiet', '16_17'), kay = await kid('kay', '13_15', true);
  assert.equal((await w.post('/v1/young/songs', quiet, { title: 'x', durationMs: 5000, agreed: true })).body.error, 'ask_parent');
  assert.equal((await w.post('/v1/young/songs', kay, { title: 'x', durationMs: 5000, agreed: true })).body.error, 'rules_required');
  for (const title of ['call 555 123 4567', '@kay', 'kay.com']) assert.equal((await post(kay, title)).body.error, 'no_contact', title);
  for (const title of ['Im 14', 'Fuck it', 'add me on snap']) assert.equal((await post(kay, title)).body.error, 'not_fit', title);
  const { id } = await post(kay, 'Moon Boots', { description: 'write me', lyrics: 'x', explicit: true, feats: ['artist'], contestId: 'x', cover: 'x' });
  const row = w.sql('SELECT description d, lyrics l, explicit e, cover c, contest_id x, status s, kind k FROM tracks WHERE id = ?', id);
  assert.deepEqual({ ...row }, { d: '', l: '', e: 0, c: null, x: null, s: 'young', k: 'young' });
  // Every way there is of reaching somebody.
  const no = async (r) => assert.ok(['no_user', 'no_track', 'comments_closed', 'not_for_you', 'no_judge'].includes((await r).body.error), JSON.stringify((await r).body));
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
  assert.deepEqual((await w.post('/v1/parent/look', null, { key: kay.key })).body.songs, ['Moon Boots']);
  assert.equal((await w.post('/v1/parent/delete', null, { key: quiet.key + 'x' })).body.error, 'bad_link');
  assert.equal((await w.post('/v1/parent/delete', null, { key: kay.key })).status, 200);
  assert.equal(w.sql('SELECT deleted d FROM users WHERE id = ?', kay.id).d, 1);
  assert.equal(w.sql('SELECT COUNT(*) n FROM young_people WHERE user_id = ?', kay.id).n, 0);
  assert.equal(w.sql('SELECT status s FROM tracks WHERE id = ?', id).s, 'removed');
  void boss;
});

test('the open rooms: only the team\'s own, only clean lines both ways, and no way out of them', async () => {
  const { w, boss, mum, artist, kid } = await town(), kay = await kid('kay', '13_15', false, true), sam = await kid('sam', '16_17');
  const room = async (name, official) => { const r = await w.post('/v1/rooms', artist, { name, kind: 'public' }); assert.ok(r.body.id ?? r.body.room?.id, JSON.stringify(r.body)); const id = r.body.id ?? r.body.room.id; if (official) w.sql('UPDATE rooms SET official = 1 WHERE id = ? RETURNING 1', id); return id; };
  const main = await room('Main room', true), other = await room('Side room', false);
  assert.equal((await w.get('/v1/young/rooms', sam)).body.error, 'ask_parent');
  assert.deepEqual((await w.get('/v1/young/rooms', kay)).body.rooms.map((r) => r.id).filter((id) => [main, other].includes(id)), [main]);
  assert.equal((await w.get(`/v1/young/rooms/${other}/messages`, kay)).body.error, 'no_room');
  const write = async (u, body, more = {}) => (await w.post(`/v1/rooms/${main}/messages`, u, { body, ...more })).body.id;
  await w.post(`/v1/rooms/${main}/join`, mum);
  for (const t of ['Anyone got a beat?', 'fuck this mix', 'hit me up on discord', 'how old are you', '@artist try 90 bpm', '@kay_on_ig']) await write(t.startsWith('@artist') ? mum : artist, t);
  await write(mum, 'hello there');
  const read = async (u = kay) => (await w.get(`/v1/young/rooms/${main}/messages`, u)).body;
  assert.deepEqual((await read()).messages.map((m) => m.body), ['Anyone got a beat?', 'artist try 90 bpm', 'hello there']);
  assert.deepEqual(Object.keys((await read()).messages[0]).sort(), ['at', 'body', 'by', 'id', 'mine']);
  const say = (body) => w.post(`/v1/young/rooms/${main}/messages`, kay, { body });
  assert.equal((await say('I got one')).body.error, 'rules_required');
  const { version } = (await w.get('/v1/community-rules')).body;
  await w.post('/v1/me/rules', kay, { version, accepted: true });
  for (const t of ['my snap is kay', 'im 14', 'kay.com', 'shit', 'call 555 123 4567']) assert.equal((await say(t)).body.error, 'not_fit', t);
  assert.equal((await say('I got one')).status, 201);
  // A number a few digits at a time.
  assert.equal((await say('555')).status, 201);
  assert.equal((await say('123 4567')).body.error, 'not_fit');
  // Grown-ups see the line as any other, and nothing in it says how old somebody is.
  const seen = (await w.get(`/v1/rooms/${main}/messages`, artist)).body.messages.find((m) => m.body === 'I got one');
  assert.equal(seen.from.handle, 'kay');
  assert.ok(!/young|13_15|minor/i.test(JSON.stringify(seen)));
  // Their own line they can take back, somebody else's they can't, and whoever they hide is gone for them, both ways.
  const mine = (await read()).messages.find((m) => m.mine), theirs = (await read()).messages.find((m) => m.by === 'artist');
  assert.equal((await w.del(`/v1/young/rooms/${main}/messages/${theirs.id}`, kay)).body.error, 'not_yours');
  assert.equal((await w.post('/v1/reports', kay, { targetType: 'room_message', targetId: theirs.id, reason: 'harassment' })).status, 201);
  assert.equal((await w.put(`/v1/young/rooms/${main}/messages/${theirs.id}/hide`, kay)).status, 200);
  assert.ok((await read()).messages.every((m) => m.by !== 'artist'));
  assert.ok((await w.get(`/v1/rooms/${main}/messages`, artist)).body.messages.every((m) => m.from.handle !== 'kay'));
  assert.equal((await w.del('/v1/young/hidden', kay)).status, 200);
  assert.ok((await read()).messages.some((m) => m.by === 'artist'));
  assert.equal((await w.del(`/v1/young/rooms/${main}/messages/${mine.id}`, kay)).status, 200);
  // They are in no list of who is here, so nobody can call them.
  assert.equal(w.sql('SELECT COUNT(*) n FROM room_members WHERE user_id = ?', kay.id).n, 0);
  // The parent's no counts at once, and taking the yes back takes the lines down.
  assert.equal((await w.post('/v1/parent/say', null, { key: kay.key, mayPost: false, mayChat: false })).body.mayChat, false);
  assert.equal((await say('still here')).body.error, 'ask_parent');
  await w.post('/v1/parent/back', null, { key: kay.key });
  assert.equal(w.sql(`SELECT COUNT(*) n FROM room_messages WHERE user_id = ? AND status = 'live'`, kay.id).n, 0);
  void boss;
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

test('switched off, a parent can still say no, take it back and delete, and not say yes', async () => {
  const { w, kid } = await town(), teen = await kid('teenoff', '16_17', true);
  w.env.YOUNG_ACCOUNTS = ''; w.env.AGE_SIGNAL = 'false'; w.env.KIDS_SHELF = 'false';
  const say = (more) => w.post('/v1/parent/say', null, { key: teen.key, mayPost: true, mayChat: false, ...more });
  assert.deepEqual([(await w.post('/v1/parent/look', null, { key: teen.key })).body].map((b) => [b.on, b.handle]), [[false, 'teenoff']]);
  assert.equal((await say({ mayChat: true })).body.error, 'not_open');
  assert.equal((await say({ mayPost: false })).body.mayPost, false);
  assert.equal((await say({ mayPost: true })).body.error, 'not_open');
  assert.equal((await w.get('/v1/me/age', teen)).body.young.state, 'closed');
  assert.equal((await w.get('/v1/shared?tab=mine', teen)).status, 403);
  assert.equal((await w.post('/v1/parent/back', null, { key: teen.key })).status, 200);
});

test('the owner can send somebody back, and only a parent can say yes', async () => {
  const { w, boss, mum, fresh, kid } = await town(), k = await kid('kay', '13_15', true, true);
  fresh();
  assert.equal((await w.get('/v1/admin/young', mum)).body.error, 'owner_only');
  assert.deepEqual((await w.get('/v1/admin/young', boss)).body.people.map((p) => [p.handle, p.group, p.open, p.mayPost, p.mayChat]), [['kay', '13_15', true, true, true]]);
  assert.equal((await w.post('/v1/admin/young', boss, { handle: 'kay', ok: true })).status, 400);
  assert.equal((await w.post('/v1/admin/young', boss, { handle: 'kay', ok: false })).status, 200);
  assert.equal((await w.get('/v1/me/age', k)).body.young.state, 'parent');
  // Apps from before the mail look for people who hang on an account.
  assert.deepEqual((await w.get('/v1/parent', mum)).body, { on: false, people: [] });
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

const at = (region, country = 'US') => ({ country, regionCode: region });
const TEEN = { ...MAIL, YOUNG_ACCOUNTS: '16_17' };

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
  // No parent is written to from somewhere closed either.
  assert.equal((await w.call('POST', '/v1/me/young/parent', { token: teen.body.token, json: { email: 'a@b.test' }, cf: at('TN') })).body.error, 'place_closed');
  // 13 to 15 is closed in four more, and those four stay open to 16 and 17.
  w.env.YOUNG_ACCOUNTS = '13_15,16_17';
  for (const r of ['FL', 'GA', 'OH', 'VA']) {
    assert.deepEqual((await w.call('GET', '/v1/features', { cf: at(r) })).body.ages.groups, ['16_17'], r);
    assert.equal((await join('teen_15', BORN['13_15'], at(r))).body.error, 'place_closed', r);
  }
  assert.deepEqual((await w.call('GET', '/v1/features', { cf: at('MI') })).body.ages.groups, ['13_15', '16_17']);
  assert.equal((await w.call('POST', '/v1/me/young/parent', { token: teen.body.token, json: { email: 'a@b.test' }, cf: at('MI') })).status, 200);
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
  assert.doesNotMatch(off['/privacy'], /sends our mail/);
  assert.match(off['/terms'], /18 to use Deivox/);
  assert.match(teens['/rules'], /people of 16 to 17/);
  assert.doesNotMatch(teens['/rules'], /You’re 18 or older/);
  assert.match(teens['/privacy'], /people of 16 to 17 can have an account once a parent/);
  assert.match(teens['/privacy'], /Cloudflare, which stores the data, sends our mail and keeps a record of it/);
  assert.doesNotMatch(teens['/privacy'], /isn’t for anyone under 18|Google Play for your age range/);
  assert.match(teens['/terms'], /need to be 18 to buy/);
  assert.match((await pages({ ...TEEN, AGE_SIGNAL: 'true' }))['/privacy'], /Google Play for your age range/);
});


test('parent requests and adult join codes share one rolling daily sending budget', async () => {
  const { w, join, ask } = await town({ ...ALL, MAILS_A_DAY: '2', OPEN_SIGNUPS: 'true' });
  const child = await join('capkid', '16_17'), other = await join('capother', '16_17');
  assert.equal(child.status, 201); assert.equal(other.status, 201);
  const before = outbox.length;
  await ask(child);
  assert.equal((await w.post('/v1/email/start', null, { email: 'adult@home.test', dateOfBirth: BORN.adult })).status, 200);
  assert.equal((await w.post('/v1/me/young/parent', other, { email: 'other@home.test' })).status, 429);
  assert.equal((await w.post('/v1/email/start', null, { email: 'second@home.test', dateOfBirth: BORN.adult })).body.error, 'mail_full');
  assert.equal(outbox.length, before + 2);
  w.advance(DAY + 1);
  assert.equal((await w.post('/v1/me/young/parent', other, { email: 'other@home.test' })).status, 200);
});
