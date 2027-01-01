// What stands between the page and the server: the cookie, who may ask, and
// that everything else goes through as it is.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import worker, { fromHere, readCookie, pages } from '../src/worker.js';

const AT = 'https://deivox.example';
function env(answer) {
  const asked = [];
  return { asked, ASSETS: { fetch: async (r) => new Response(`file ${new URL(r.url).pathname}`) }, SOCIAL: { fetch: async (r) => { asked.push({ url: r.url, method: r.method, headers: Object.fromEntries(r.headers), body: await r.text() }); return answer ? answer(r) : Response.json({ ok: true }); } } };
}
const ask = (path, o = {}, e = env()) => worker.fetch(new Request(AT + path, { headers: { origin: AT, 'sec-fetch-site': 'same-origin', ...o.headers }, method: o.method, body: o.body }), e);

test('screens are files, and never reach the server', async () => {
  const e = env();
  for (const p of ['/', '/track/t_1', '/js/app.js']) assert.match(await (await ask(p, {}, e)).text(), /^file/);
  assert.equal(e.asked.length, 0);
});
test('signing in puts the token in a cookie no script can read, and nowhere else', async () => {
  for (const p of ['/v1/signup', '/v1/login', '/v1/password/claim']) {
    const r = await ask(p, { method: 'POST', body: '{}' }, env(() => Response.json({ token: 'SECRET', user: { handle: 'a' }, recoveryCode: 'X' })));
    const c = r.headers.get('set-cookie'), text = await r.text();
    assert.match(c, /^__Host-deivox=SECRET;/); for (const w of ['HttpOnly', 'Secure', 'SameSite=Lax', 'Path=/']) assert.ok(c.includes(w), w);
    assert.ok(!text.includes('SECRET')); assert.deepEqual(JSON.parse(text), { user: { handle: 'a' }, recoveryCode: 'X' });
  }
});
test('a wrong password sets nothing', async () => {
  const r = await ask('/v1/login', { method: 'POST', body: '{}' }, env(() => Response.json({ error: 'wrong', message: 'No' }, { status: 401 })));
  assert.equal(r.status, 401); assert.equal((await r.json()).message, 'No'); assert.ok(!/=[^;]/.test(r.headers.get('set-cookie') || ''));
});
test('the cookie becomes the sign-in, and does not go along itself', async () => {
  const e = env();
  await ask('/v1/me', { headers: { cookie: 'x=1; __Host-deivox=TOK', authorization: 'Bearer mine' } }, e);
  assert.equal(e.asked[0].headers.authorization, 'Bearer TOK'); assert.equal(e.asked[0].headers.cookie, undefined);
  await ask('/v1/me', { headers: { authorization: 'Bearer mine' } }, e);
  assert.equal(e.asked[1].headers.authorization, undefined);
});
test('another site cannot change anything in your name', async () => {
  for (const headers of [{ origin: 'https://evil.example', 'sec-fetch-site': 'cross-site' }, { origin: 'null', 'sec-fetch-site': 'cross-site' }, { origin: `${AT}.evil.example` }]) for (const method of ['POST', 'PUT', 'PATCH', 'DELETE']) {
    const e = env(), r = await worker.fetch(new Request(`${AT}/v1/tracks/t/like`, { method, headers: { ...headers, cookie: '__Host-deivox=TOK' } }), e);
    assert.equal(r.status, 403); assert.equal(e.asked.length, 0);
  }
});
test('signed out over there is signed out here', async () => {
  const gone = await ask('/v1/me', { headers: { cookie: '__Host-deivox=TOK' } }, env(() => Response.json({ error: 'signed_out' }, { status: 401 })));
  assert.match(gone.headers.get('set-cookie'), /__Host-deivox=;.*Max-Age=0/);
  assert.equal((await gone.json()).error, 'signed_out');
  assert.match((await ask('/v1/signout', { method: 'POST' })).headers.get('set-cookie'), /Max-Age=0/);
});
test('sound goes through in pieces, as a player asks for it', async () => {
  const e = env(() => new Response('abc', { status: 206, headers: { 'content-range': 'bytes 0-2/10', 'content-type': 'audio/ogg', 'accept-ranges': 'bytes' } }));
  const r = await ask('/v1/media/x', { headers: { range: 'bytes=0-2' } }, e);
  assert.equal(r.status, 206); assert.equal(r.headers.get('content-range'), 'bytes 0-2/10'); assert.equal(e.asked[0].headers.range, 'bytes=0-2');
});
test('uploads arrive whole', async () => {
  const e = env(), body = new Uint8Array(200_000).fill(65);
  await ask('/v1/tracks/t/audio', { method: 'PUT', body, headers: { 'content-type': 'audio/ogg' } }, e);
  assert.equal(e.asked[0].body.length, body.length); assert.equal(e.asked[0].headers['content-type'], 'audio/ogg');
});
test('a server that is away says so in words', async () => {
  const r = await ask('/v1/me', {}, { ...env(), SOCIAL: { fetch: async () => { throw new Error('down'); } } });
  assert.equal(r.status, 502); assert.equal((await r.json()).error, 'unreachable');
});
test('plain http is sent to https', async () => {
  const r = await worker.fetch(new Request('http://deivox.example/x?y=1'), env());
  assert.equal(r.status, 301); assert.equal(r.headers.get('location'), 'https://deivox.example/x?y=1');
});
test('cookies are read by their whole name', () => {
  assert.equal(readCookie('a=1; not__Host-deivox=2; __Host-deivox=3', '__Host-deivox'), '3');
  assert.equal(readCookie(null, 'x') || null, null); assert.equal(typeof fromHere, 'function');
});

/** wrangler.jsonc without its comments. */
const setup = () => JSON.parse(readFileSync(new URL('../wrangler.jsonc', import.meta.url), 'utf8').replace(/^\s*\/\/.*$/gm, ''));
test('an upload by the book keeps the line per visit off: it has addresses and places in it', () => {
  const { logs, traces } = setup().observability;
  assert.deepEqual([logs.enabled, logs.invocation_logs, traces.enabled], [true, false, false]);
});
test('every page the server writes wakes the Worker, or the app would show in its place', () => {
  const first = setup().assets.run_worker_first;
  for (const p of pages()) assert.ok(first.includes(p), p);
});
test('an error line never names a person', async () => {
  const said = [], was = console.error; console.error = (x) => said.push(x);
  const r = await ask('/v1/messages/somebody', {}, env(() => { throw new Error('down'); })); console.error = was;
  assert.equal(r.status, 502); assert.equal(said.length, 1); assert.ok(!said[0].includes('somebody')); assert.match(said[0], /\/v1\/messages/);
});

test('the page for people from BandLab is hidden until it is switched on', async () => {
  for (const off of [undefined, '', 'false']) assert.equal(await (await ask('/from-bandlab', {}, { ...env(), FROM_BANDLAB: off })).text(), 'file /from-bandlab');
  const e = { ...env(), FROM_BANDLAB: 'true' }, r = await ask('/from-bandlab', {}, e), text = await r.text();
  assert.equal(r.status, 200); assert.match(r.headers.get('content-type'), /^text\/html/); assert.equal(e.asked.length, 0);
  assert.equal(await (await ask('/from-bandlab', { method: 'HEAD' }, e)).text(), '');
  assert.match(r.headers.get('content-security-policy'), /default-src 'none'/); assert.doesNotMatch(text, /<script/);
});
test('it promises what the owner promised, and nothing more', async () => {
  const text = await (await ask('/from-bandlab', {}, { ...env(), FROM_BANDLAB: 'true' })).text();
  const lasting = text.match(/[^.>"]*\b(always|forever|for good|never)\b[^.<"]*/gi).map((x) => x.trim());
  assert.ok(lasting.length); for (const x of lasting) assert.match(x, /^(Recording( in Deivox)? and exporting( your songs)? to your own device will always be free|Do this even if you never join Deivox)$/);
  assert.match(text, /can change as Deivox grows/); assert.doesNotMatch(text, /\$\d|membership is/i);
});
test('nothing of the app leads to it while it is hidden, and what opens offline stays the app', () => {
  const src = (f) => readFileSync(new URL(`../public/${f}`, import.meta.url), 'utf8');
  assert.ok(src('sw.js').includes("url.pathname === '/from-bandlab'"));
  for (const f of ['index.html', 'js/app.js', 'js/get.js', 'js/shop.js', 'js/account.js']) assert.ok(!src(f).includes('from-bandlab'), f);
});
