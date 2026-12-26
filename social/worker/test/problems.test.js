import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { DAY } from '../src/util.js';

const id = (n) => `p_${String(n).padStart(14, '0')}`;
const tell = (w, n, { u, ip = '10.0.0.1', ...more } = {}) => w.call('POST', '/v1/problems', {
  token: u?.token, headers: { 'cf-connecting-ip': ip }, json: { id: id(n), kind: 'told', what: 'The beat went silent', app: '0.1.0-alpha.23 (23)', phone: 'samsung SM-S911U, Android 16', ...more },
});

test('a problem reaches the owner, from someone signed in and from someone who can’t sign in', async () => {
  const w = world();
  const owner = await w.user('owner');
  const a = await w.user('artist');
  assert.equal((await tell(w, 1, { u: a })).status, 201);
  assert.equal((await tell(w, 2, { kind: 'crash', what: '', details: 'java.lang.IllegalStateException\n  at x' })).status, 201);
  // The line went dead after the first time: the same report again is the same report.
  assert.equal((await tell(w, 1, { u: a })).status, 200);

  assert.equal((await w.get('/v1/admin/problems', a)).status, 403);
  const { problems } = (await w.get('/v1/admin/problems', owner)).body;
  assert.equal(problems.length, 2);
  const [crash, told] = [problems.find((p) => p.kind === 'crash'), problems.find((p) => p.kind === 'told')];
  assert.equal(told.by, 'artist');
  assert.equal(told.phone, 'samsung SM-S911U, Android 16');
  assert.equal(crash.by, null);
  assert.match(crash.details, /IllegalState/);
  assert.equal((await w.get('/v1/admin/stats', owner)).body.problems, 2);

  const line = (await w.get('/v1/activity', owner)).body.items.filter((n) => n.kind === 'problem');
  assert.equal(line.length, 1, 'one line, the newest');

  await w.put(`/v1/admin/problems/${told.id}/done`, owner);
  assert.equal((await w.get('/v1/admin/problems', owner)).body.problems.length, 1);
  assert.equal((await w.get('/v1/admin/problems?done=1', owner)).body.problems[0].id, told.id);
  await w.del(`/v1/admin/problems/${told.id}/done`, owner);
  assert.equal((await w.get('/v1/admin/problems', owner)).body.problems.length, 2);
  assert.equal((await w.put('/v1/admin/problems/p_nothing/done', owner)).status, 404);
});

test('a problem has to say something, and is cut to size', async () => {
  const w = world();
  const owner = await w.user('owner');
  assert.equal((await tell(w, 1, { what: ' ' })).status, 400);
  assert.equal((await tell(w, 1, { id: 'p_x' })).status, 400);
  assert.equal((await tell(w, 1, { id: undefined })).status, 400);
  assert.equal((await tell(w, 1, { what: 'x'.repeat(9000), details: 'y'.repeat(99_000), app: 7, phone: 'z'.repeat(500) })).status, 201);
  const [p] = (await w.get('/v1/admin/problems', owner)).body.problems;
  assert.deepEqual([p.what.length, p.details.length, p.app, p.phone.length], [2000, 12_000, '', 80]);
});

test('nobody can flood the reports', async () => {
  const w = world();
  const owner = await w.user('owner');
  const a = await w.user('artist');
  for (let i = 0; i < 10; i++) assert.equal((await tell(w, i)).status, 201);
  assert.equal((await tell(w, 10)).status, 429);
  assert.equal((await tell(w, 3)).status, 200, 'one that is in already is still fine');
  assert.equal((await tell(w, 11, { ip: '10.0.0.2' })).status, 201, 'another address');
  assert.equal((await tell(w, 12, { u: a })).status, 201, 'an account has its own ten');
  // A thousand addresses don't fill the database either.
  const last = [];
  for (let i = 0; i < 320; i++) last.push((await tell(w, 1000 + i, { ip: `10.1.${i >> 8}.${i & 255}` })).status);
  assert.equal(last.filter((s) => s === 201).length, 300 - 11);
  assert.equal((await tell(w, 13, { u: a })).status, 201, 'people with an account still get through');
  w.advance(DAY + 1);
  assert.equal((await tell(w, 14, { u: a })).status, 201);
  assert.ok((await w.get('/v1/admin/problems', owner)).body.problems.length === 50);
});

test('where a report came from is not kept, and old ones go', async () => {
  const w = world();
  const owner = await w.user('owner');
  const a = await w.user('artist');
  await tell(w, 1, { ip: '203.0.113.77' });
  await tell(w, 2, { u: a });
  await tell(w, 3, { u: a });
  const rows = w.env.DB.db.prepare('SELECT * FROM problems').all();
  assert.ok(!JSON.stringify(rows).includes('203.0.113'));
  await w.put(`/v1/admin/problems/${id(1)}/done`, owner);
  w.advance(29 * DAY); await w.get('/v1/pulse', owner);
  assert.equal(w.sql('SELECT COUNT(*) n FROM problems').n, 3);
  w.advance(2 * DAY); await w.get('/v1/pulse', owner);
  assert.equal(w.sql('SELECT COUNT(*) n FROM problems').n, 2);
  // An account that goes takes its reports with it.
  assert.equal((await w.call('DELETE', '/v1/me', { token: a.token })).status, 403);
  w.env.DB.db.exec(`UPDATE sessions SET confirmed_at = ${w.now()}`);
  assert.equal((await w.call('DELETE', '/v1/me', { token: a.token })).status, 200);
  assert.equal(w.sql('SELECT COUNT(*) n FROM problems').n, 0);
});

test('only the owner tells people of a newer version, and only with a safe link', async () => {
  const w = world();
  const owner = await w.user('owner');
  const a = await w.user('artist');
  assert.equal((await w.call('GET', '/v1/app')).body.newest, null);
  const v = { code: 23, name: '0.1.0-alpha.23', notes: 'Report a problem', url: 'https://example.com/23' };
  assert.equal((await w.post('/v1/admin/releases', a, v)).status, 403);
  await w.post('/v1/admin/roles', owner, { handle: 'artist', role: 'admin' });
  assert.equal((await w.post('/v1/admin/releases', a, v)).body.error, 'owner_only');
  for (const url of ['http://example.com/23', 'javascript:alert(1)', 'https://', '']) assert.equal((await w.post('/v1/admin/releases', owner, { ...v, url })).status, 400, url);
  assert.equal((await w.post('/v1/admin/releases', owner, v)).status, 201);
  assert.equal((await w.post('/v1/admin/releases', owner, { ...v, code: 9, name: 'older' })).status, 201);
  const { newest } = (await w.call('GET', '/v1/app')).body;
  assert.deepEqual([newest.code, newest.name, newest.url], [23, v.name, v.url]);
  await w.del('/v1/admin/releases/23', owner);
  assert.equal((await w.call('GET', '/v1/app')).body.newest.code, 9);
  w.advance(11 * 60_000);
  assert.equal((await w.post('/v1/admin/releases', owner, v)).body.error, 'confirm_first');
});

test('the public pages', async () => {
  const w = world();
  const read = async (path, vars) => { Object.assign(w.env, vars); const r = await w.call('GET', path); assert.equal(r.status, 200); assert.match(r.headers.get('content-security-policy'), /default-src 'none'/); return new TextDecoder().decode(r.body); };
  const rules = await read('/rules');
  assert.match(rules, /When three different people report/);
  assert.match(rules, /takedown@example\.com/);
  const privacy = await read('/privacy');
  assert.match(privacy, /from 5 listeners a month/);
  assert.match(privacy, /deleted 30 days after we’re done with them, and after 180 days/);
  assert.match(privacy, /after 13 months/);
  assert.match(privacy, /You can switch him off for one song/);
  for (const html of [rules, privacy, await read('/takedown')]) assert.ok(!/undefined|null|NaN|\$\{/.test(html));
  assert.doesNotMatch(await read('/rules', { TAKEDOWN_CONTACT: '' }), /mailto/);
  assert.equal((await w.call('GET', '/v1/legal')).body.privacyPage, '/privacy');
});
