import test from 'node:test';
import assert from 'node:assert/strict';
import worker from '../src/worker.js';

const origin = 'https://deivox.example';
function env(response) {
  const asked = [];
  return {
    asked,
    SOCIAL: { fetch: async request => {
      asked.push({ headers: Object.fromEntries(request.headers) });
      return response ? response() : Response.json({ ok: true });
    } },
  };
}
const ask = (path, options, config) => worker.fetch(new Request(origin + path, {
  ...options, headers: { origin, ...options.headers },
}), config);

test('forwarding preserves Cloudflare ingress instead of caller-provided X-Real-IP', async () => {
  const e = env();
  const headers = { 'cf-connecting-ip': '192.0.2.2', 'x-real-ip': '192.0.2.3' };
  await ask('/v1/login', { method: 'POST', headers }, e);
  assert.equal(e.asked[0].headers['cf-connecting-ip'], '192.0.2.2');
  assert.equal(e.asked[0].headers['x-real-ip'], '192.0.2.2');
  await ask('/v1/login', { method: 'POST', headers: { 'x-real-ip': '192.0.2.3' } }, e);
  assert.equal(e.asked[1].headers['x-real-ip'], undefined);
});

test('Google device completion keeps the session token in an HttpOnly cookie', async () => {
  const e = env(() => Response.json({ token: 'GOOGLE_SESSION', user: { handle: 'artist' } }));
  const r = await ask('/v1/google/finish', { method: 'POST' }, e);
  assert.match(r.headers.get('set-cookie'), /^__Host-deivox=GOOGLE_SESSION;.*HttpOnly/);
  assert.deepEqual(await r.json(), { user: { handle: 'artist' } });
});

test('restricted pictures and Range media use the caller session and remain uncacheable through the website', async () => {
  const e = env(() => new Response(Uint8Array.of(1, 2), { status: 206, headers: { 'cache-control': 'private, no-store' } }));
  const media = await ask('/v1/media/example/audio', { headers: { cookie: '__Host-deivox=first', range: 'bytes=0-1' } }, e);
  const picture = await ask('/v1/pictures/example', { headers: { cookie: '__Host-deivox=second' } }, e);
  await ask('/i/example', { headers: { cookie: '__Host-deivox=second', authorization: 'Bearer not-from-cookie' } }, e);
  assert.equal(media.status, 206);
  assert.equal(e.asked[0].headers.range, 'bytes=0-1');
  assert.deepEqual(e.asked.map((request) => request.headers.authorization), ['Bearer first', 'Bearer second', undefined]);
  for (const response of [media, picture]) {
    assert.equal(response.headers.get('cache-control'), 'private, no-store');
    assert.equal(response.headers.get('vary'), 'cookie');
  }
});
