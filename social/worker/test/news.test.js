import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { world } from './harness.js';
import { receive } from '../src/releaseNews.js';

const path = '/v1/admin/news';
const notice = { code: 31, name: 'Beta 5', url: 'https://example.com/deivox.apk' };
const fields = { title: 'Beta 5 is available', formattedBody: '**Better** input\n\n- *Optional* update', link: 'https://example.com/read' };

test('owner creates, edits, pins, archives, restores and deletes News without changing legacy response fields', async () => {
  const w = world(), owner = await w.user('owner'), reader = await w.user('reader');
  const legacy = (await w.post(path, owner, { title: 'Beta 3', body: 'Legacy *text*', target: 'top', pinned: true })).body.id;
  w.advance(1000);
  const created = await w.post(path, owner, fields);
  assert.equal(created.status, 201);
  const url = `${path}/${created.body.id}`;
  const publicFeed = () => w.get('/v1/news', reader).then((r) => r.body.news);
  const pins = () => w.get('/v1/news?pinned=1', reader).then((r) => r.body.news.map((n) => n.id));
  const [current, older] = await publicFeed();
  assert.equal(current.formattedBody, fields.formattedBody);
  assert.equal(current.body, 'Better input\n\n- Optional update');
  assert.equal(current.link, fields.link);
  assert.equal(older.body, 'Legacy *text*');
  assert.equal(older.target, 'top');
  assert.deepEqual(await pins(), [legacy]);
  assert.equal((await w.call('PATCH', url, { token: owner.token, json: { title: 'Edited', pinned: true, link: '' } })).status, 200);
  assert.deepEqual(await pins(), [created.body.id]);
  assert.equal((await publicFeed())[0].title, 'Edited');
  assert.equal((await publicFeed())[0].link, undefined);
  const edit = (json) => w.call('PATCH', url, { token: owner.token, json });
  await edit({ pinned: false });
  assert.deepEqual(await pins(), []);
  await edit({ pinned: true });
  await edit({ status: 'archived' });
  assert.deepEqual(await pins(), []);
  assert.deepEqual((await publicFeed()).map((x) => x.id), [legacy]);
  assert.equal((await w.get(path + '?archived=1', owner)).body.news[0].title, 'Edited');
  assert.equal((await edit({ pinned: true })).status, 400);
  await edit({ status: 'live' });
  assert.equal((await publicFeed())[0].pinned, false);
  await w.del(url, owner);
  assert.deepEqual((await publicFeed()).map((x) => x.id), [legacy]);
  assert.equal((await edit({ title: 'Deleted' })).status, 404);
});

test('all News management rejects non-owners, including delegated administrators', async () => {
  const w = world(), owner = await w.user('owner'), admin = await w.user('helper'), listener = await w.user('listener');
  await w.post('/v1/admin/roles', owner, { handle: 'helper', role: 'admin' });
  const id = (await w.post(path, owner, fields)).body.id;
  for (const person of [admin, listener]) {
    for (const [method, endpoint] of [
      ['GET', path], ['POST', path], ['PATCH', `${path}/${id}`], ['DELETE', `${path}/${id}`], ['PUT', `${path}/${id}/picture`],
    ]) {
      const result = await w.call(method, endpoint, { token: person.token, json: ['POST', 'PATCH'].includes(method) ? fields : undefined });
      assert.equal(result.status, 403, `${method} as ${person.handle}`);
    }
  }
  assert.equal((await w.get('/v1/news', listener)).status, 200);
  assert.equal((await w.get(path)).status, 401);
});

test('archived pictures are available only in owner preview until restored', async () => {
  const w = world(), owner = await w.user('owner'), reader = await w.user('reader');
  const id = (await w.post(path, owner, fields)).body.id;
  const url = `${path}/${id}`;
  const uploaded = await w.call('PUT', url + '/picture', { token: owner.token, bytes: Uint8Array.of(255, 216, 255, 0) });
  assert.equal(uploaded.status, 200);
  const publicPicture = uploaded.body.news.picture;
  assert.equal((await w.get(publicPicture, reader)).status, 200);
  await w.call('PATCH', url, { token: owner.token, json: { status: 'archived' } });
  assert.equal((await w.get(publicPicture, reader)).status, 404);
  assert.equal((await w.get(url + '/picture', reader)).status, 403);
  const archived = (await w.get(path + '?archived=1', owner)).body.news[0];
  assert.equal((await w.get(archived.picture, owner)).status, 200);
  await w.call('PATCH', url, { token: owner.token, json: { status: 'live' } });
  assert.equal((await w.get(publicPicture, reader)).status, 200);
  await w.del(url, owner);
  assert.equal((await w.get(publicPicture, reader)).status, 404);
});

test('owner News paginates same-timestamp legacy posts and rejects unsafe links', async () => {
  const w = world(), owner = await w.user('owner');
  for (const link of ['javascript:alert(1)', 'http://example.com', 'https://user@example.com', 'https://a.test\\b']) {
    assert.equal((await w.post(path, owner, { ...fields, link })).status, 400);
  }
  const ids = [];
  for (let i = 0; i < 22; i++) ids.push((await w.post(path, owner, { title: 'Same timestamp' })).body.id);
  const first = (await w.get(path, owner)).body;
  const second = (await w.get(path + '?before=' + first.next, owner)).body;
  assert.deepEqual(new Set([...first.news, ...second.news].map((n) => n.id)), new Set(ids));
});

test('manual release association deduplicates and preserves the existing version notice', async () => {
  const w = world(), owner = await w.user('owner');
  assert.equal((await w.post(path, owner, { ...fields, releaseCode: notice.code })).body.error, 'no_release');
  assert.equal((await w.post('/v1/admin/releases', owner, notice)).status, 201);
  const first = await w.post(path, owner, { ...fields, releaseCode: notice.code });
  assert.equal(first.status, 201);
  await w.del(`${path}/${first.body.id}`, owner);
  assert.equal((await w.post(path, owner, { ...fields, releaseCode: notice.code })).status, 409);
  assert.equal((await w.get('/v1/app')).body.newest.url, notice.url);
  assert.equal(w.sql("SELECT COUNT(*) AS n FROM mod_actions WHERE action = 'news'").n, 1);
});

const secret = 'local-release-fixture-secret';
const repo = 'trizen1337-arch/Vocal-Alchemy-Native';
const tag = 'deivox-v0.1.0-beta.5';
const commit = 'a'.repeat(40);
const apk = { name: 'Deivox-0.1.0-beta.5.apk', bytes: 190, sha256: 'b'.repeat(64) };
const asset = (name, size) => ({ name, size, state: 'uploaded', browser_download_url: `https://github.com/${repo}/releases/download/${tag}/${name}` });
const published = {
  action: 'published', repository: { full_name: repo },
  release: { tag_name: tag, published_at: '2026-12-30T09:34:53Z', draft: false, target_commitish: commit, assets: [asset(apk.name, apk.bytes), asset('Deivox-release.json', 200)] },
};
const manifest = { tag, commit, apk, androidCode: 31, name: 'Beta 5' };
const webhookPath = '/v1/webhooks/github-release';
function signed(event, key = secret) {
  const body = JSON.stringify(event);
  return { body, headers: { 'x-github-event': 'release', 'x-hub-signature-256': 'sha256=' + createHmac('sha256', key).update(body).digest('hex') } };
}
const webhook = (event, env, ask) => receive(new Request('https://example.test' + webhookPath, { method: 'POST', ...signed(event) }), env, ask);
const readAsset = (url) => url.endsWith('.json') ? Response.json(manifest) : new Response(Uint8Array.of(80, 75, 3, 4), {
  status: 206, headers: { 'content-range': 'bytes 0-3/190' },
});

test('authenticated published release writes News and version once, including concurrent delivery and replay after withdrawal', async () => {
  const w = world({ NEWS_RELEASE_WEBHOOK_SECRET: secret }), owner = await w.user('owner');
  const [one, two] = await Promise.all([webhook(published, w.env, readAsset), webhook(published, w.env, readAsset)]);
  assert.deepEqual([one.status, two.status].sort(), [200, 201]);
  const { newest } = (await w.get('/v1/app')).body;
  assert.equal(newest.code, 31);
  assert.equal(newest.url, published.release.assets[0].browser_download_url);
  const { news } = (await w.get(path, owner)).body;
  assert.deepEqual(news.map((n) => [n.releaseCode, n.pinned]), [[31, false]]);
  await w.del(`${path}/${news[0].id}`, owner);
  await w.del('/v1/admin/releases/31', owner);
  assert.deepEqual(await (await webhook(published, w.env, readAsset)).json(), { duplicate: true });
  assert.equal((await w.get('/v1/app')).body.newest, null);
  assert.equal((await w.get('/v1/news', owner)).body.news.length, 0);
});

test('release automation preserves an existing manual update and does not accept drafts, wrong repositories or bad assets', async () => {
  const w = world({ NEWS_RELEASE_WEBHOOK_SECRET: secret }), owner = await w.user('owner');
  const never = () => assert.fail('unexpected download');
  const bad = signed(published, 'wrong-secret');
  assert.equal((await w.call('POST', webhookPath, { bytes: new TextEncoder().encode(bad.body), headers: bad.headers })).status, 401);
  for (const event of [
    { ...published, action: 'created' },
    { ...published, repository: { full_name: 'other/repo' } },
    { ...published, release: { ...published.release, draft: true } },
    { ...published, release: { ...published.release, assets: [published.release.assets[0]] } },
  ]) assert.deepEqual(await (await webhook(event, w.env, never)).json(), { ignored: true });
  await assert.rejects(webhook(published, w.env, (url) => url.endsWith('.json') ? Response.json(manifest) : new Response(null, { status: 404 })), { status: 502 });
  assert.equal((await w.get('/v1/app')).body.newest, null);
  assert.equal((await w.get('/v1/news', owner)).body.news.length, 0);
  await w.post('/v1/admin/releases', owner, notice);
  assert.equal((await webhook(published, w.env, readAsset)).status, 201);
  assert.equal((await w.get('/v1/app')).body.newest.url, notice.url);
});
