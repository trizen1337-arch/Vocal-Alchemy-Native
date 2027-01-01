// The site out of a bucket: copied a part at a time, shown only when whole, and
// with the same headers as when Cloudflare holds the files itself.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import worker, { copy, tidy } from '../src/hosted.js';

globalThis.FixedLengthStream ||= class extends TransformStream { constructor(n) { let had = 0; super({ transform(b, c) { had += b.length; c.enqueue(b); }, flush() { if (had !== n) throw new TypeError(`${had} of ${n}`); } }); } };
class Bucket {
  constructor() { this.m = new Map(); }
  async get(k, { onlyIf } = {}) { const b = this.m.get(k); if (!b) return null; const tag = `"${k.length}-${b.length}"`; return { httpEtag: tag, text: async () => new TextDecoder().decode(b), body: onlyIf?.get('if-none-match') === tag ? undefined : new Blob([b]).stream() }; }
  async put(k, v) { this.m.set(k, new Uint8Array(await new Response(v).arrayBuffer())); (this.when ??= new Map()).set(k, this.clock ?? Date.now()); }
  async list({ prefix = '', cursor = 0 } = {}) { const all = [...this.m].filter(([k]) => k.startsWith(prefix)).map(([key, b]) => ({ key, size: b.length, uploaded: new Date(this.when.get(key)) })).sort((a, b) => (a.key < b.key ? -1 : 1)), end = cursor + 100; return { truncated: end < all.length, cursor: end, objects: all.slice(cursor, end) }; }
  async delete(keys) { for (const k of keys) this.m.delete(k); }
}
const A = 'a'.repeat(40), B = 'b'.repeat(40);
const files = (word) => ({ 'index.html': `<p>${word}`, '_headers': readFileSync(new URL('../public/_headers', import.meta.url), 'utf8'), 'js/app.js': `say('${word}')`, 'studio/build.json': '{}', 'studio/v/1/engine.wasm': '\0asm', ...Object.fromEntries(Array.from({ length: 60 }, (_, i) => [`studio/kits/a kit/${i}.wav`, `${word}${i}`])) });
const github = (sites, fail = new Set()) => async (url) => {
  const [, id, path] = /Native\/(\w+)\/(.*)$/.exec(url), f = sites[id], name = decodeURIComponent(path);
  if (fail.delete(name)) return new Response('busy', { status: 429 });
  return name === 'files.json' ? Response.json(Object.entries(f).map(([k, v]) => [k, Buffer.byteLength(v)])) : name in f ? new Response(f[name]) : new Response('no', { status: 404 });
};
test('a version is copied in parts and shown when all of it is there', async () => {
  const env = { FILES: new Bucket(), SITE: A, SOCIAL: { fetch: async () => Response.json({ from: 'social' }) } }, at = (p, h = {}) => worker.fetch(new Request(`https://deivox.example${p}`, { headers: h }), env);
  assert.equal((await at('/')).status, 503);
  const sites = { [A]: files('one'), [B]: files('two') }, get = github(sites, new Set(['js/app.js']));
  await assert.rejects(copy(env, get), /429/);
  assert.match(await copy(env, get), /to go|all there/);
  while (await copy(env, get) !== 'there');
  const home = await at('/track/abc');
  assert.equal(home.headers.get('x-deivox-site'), A);
  assert.equal(await home.text(), '<p>one'); assert.match(home.headers.get('content-security-policy'), /default-src 'self'/); assert.equal(home.headers.get('cross-origin-embedder-policy'), 'require-corp');
  const wasm = await at('/studio/v/1/engine.wasm');
  assert.equal(wasm.headers.get('content-type'), 'application/wasm'); assert.match(wasm.headers.get('cache-control'), /immutable/);
  assert.equal((await at('/studio/v/2/engine.wasm')).status, 404); assert.equal(await (await at('/studio/kits/a%20kit/3.wav')).text(), 'one3');
  assert.equal((await at('/js/app.js', { 'if-none-match': (await at('/js/app.js')).headers.get('etag') })).status, 304);
  assert.deepEqual(await (await at('/v1/me')).json(), { from: 'social' });
  assert.equal(await (await at('/_headers')).text(), '<p>one');
  // The next one: the old stays up until the new is whole.
  env.SITE = B; await copy(env, get);
  assert.equal(await env.FILES.get('current').then((x) => x.text()), A);
  await copy(env, get); assert.equal(await env.FILES.get('current').then((x) => x.text()), B);
  assert.equal(await env.FILES.get('before').then((x) => x.text()), A);
  assert.equal(await env.FILES.get('current').then((x) => x.text()), B);
});

test('a page that was open through an update still gets the studio it came with, and nothing else of it', async () => {
  const env = { FILES: new Bucket(), SITE: A, SOCIAL: {} };
  const one = { ...files('one'), 'studio/v/old/engine.worker.js': 'old thread', 'studio/a/0a/kits/x/1.wav': 'old drum', 'studio/kits/index.json': '[]', 'js/gone.js': 'gone' }, get = github({ [A]: one, [B]: files('two') });
  while (await copy(env, get) !== 'there');
  env.SITE = B; while (await copy(env, get) !== 'there');
  const fresh = (await import('../src/hosted.js?again')).default, at = (p) => fresh.fetch(new Request(`https://deivox.example${p}`), env);
  const old = await at('/studio/v/old/engine.worker.js');
  assert.equal(await old.text(), 'old thread'); assert.match(old.headers.get('cache-control'), /immutable/); assert.equal(old.headers.get('cross-origin-embedder-policy'), 'require-corp');
  assert.equal(await (await at('/studio/a/0a/kits/x/1.wav')).text(), 'old drum'); assert.equal(await (await at('/studio/kits/index.json')).text(), '[]');
  assert.equal((await at('/js/gone.js')).status, 404); assert.equal((await at('/studio/v/never/engine.js')).status, 404); assert.equal(await (await at('/')).text(), '<p>two');
});

test('the version shown and the two before it stay, older ones go, and what is left is counted', async () => {
  const ids = ['1', '2', '3', '4', '5'].map((x) => x.repeat(40)), sites = Object.fromEntries(ids.map((id) => [id, files(id[0])])), get = github(sites);
  const env = { FILES: new Bucket(), SOCIAL: {} }, has = () => [...new Set([...env.FILES.m.keys()].map((k) => k.split('/')[0]))].sort();
  env.FILES.clock = Date.now() - 86400_000;
  for (const id of ids) { env.SITE = id; while (!/there/.test(await copy(env, get))); }
  assert.deepEqual(has(), [...ids.slice(2), 'before', 'current', 'size'].sort());
  assert.equal((await env.FILES.get('before').then((x) => x.text())), `${ids[3]}\n${ids[2]}`);
  const kept = [...env.FILES.m].filter(([k]) => k !== 'size').reduce((n, [, b]) => n + b.length, 0);
  assert.equal(Number(await env.FILES.get('size').then((x) => x.text())), kept);
  // Going back to one that is still there costs nothing.
  env.SITE = ids[3]; assert.match(await copy(env, get), /there/); assert.equal(await env.FILES.get('current').then((x) => x.text()), ids[3]);
});

test('nothing goes that is coming in, is not a version, or when it is not sure what is shown', async () => {
  const env = { FILES: new Bucket(), SITE: A }, old = 'd'.repeat(40), half = 'e'.repeat(40), F = env.FILES, t = Date.now();
  F.clock = t - 86400_000; for (const k of [`${A}/index.html`, `${old}/index.html`, `${old}/js/app.js`, 'notes/keep.txt', 'abc123/x']) await F.put(k, 'x');
  F.clock = t - 60_000; await F.put(`${half}/index.html`, 'x');
  assert.equal(await tidy(env, t), ''); assert.equal(F.m.size, 6);
  await F.put('current', A); assert.match(await tidy(env, t), /1 old/);
  assert.deepEqual([...F.m.keys()].sort(), [`${A}/index.html`, 'abc123/x', 'current', `${half}/index.html`, 'notes/keep.txt', 'size'].sort());
});

test('the app comes from us: brought over once, checked, handed out whole or from where a line broke', async () => {
  const apk = 'PK' + 'deivox '.repeat(500), print = createHash('sha256').update(apk).digest('hex'); let asked = 0;
  class Real extends Bucket {
    async get(k, { onlyIf, range } = {}) {
      const b = this.m.get(k); if (!b) return null;
      const x = await super.get(k, { onlyIf }), r = /^bytes=(\d+)-(\d*)$/.exec(range?.get('range') || ''), at = r ? { offset: +r[1], length: (r[2] ? +r[2] + 1 : b.length) - r[1] } : undefined, cut = at ? b.slice(at.offset, at.offset + at.length) : b;
      return { ...x, size: b.length, range: at, json: async () => JSON.parse(new TextDecoder().decode(b)), body: x.body && new Response(cut).body };
    }
    async put(k, v, o) { const b = new Uint8Array(await new Response(v).arrayBuffer()); if (o?.sha256 && createHash('sha256').update(b).digest('hex') !== o.sha256) throw new Error('wrong print'); await super.put(k, b); }
  }
  const about = (o) => JSON.stringify({ name: 'Beta 1', file: 'Deivox-beta-1.apk', from: 'https://files.example/a.apk', bytes: apk.length, sha256: print, ...o });
  const sites = { [A]: { ...files('one'), 'get.json': about({ sha256: 'f'.repeat(64) }) }, [B]: { ...files('two'), 'get.json': about() } }, hub = github(sites), get = async (u) => (u.startsWith('https://files.') ? (asked++, new Response(apk)) : hub(u));
  const env = { FILES: new Real(), SITE: A, SOCIAL: {} }, at = (h = {}, name = 'Deivox-beta-1.apk') => worker.fetch(new Request(`https://deivox.example/v1/app/${name}`, { headers: h }), env);
  await env.FILES.put('app/Deivox-old.apk', 'old');
  await assert.rejects((async () => { for (let i = 0; i < 9; i++) await copy(env, get); })(), /wrong print/);
  assert.equal((await at()).status, 404); assert.ok(env.FILES.m.has('app/Deivox-old.apk'));
  env.SITE = B; asked = 0; for (let i = 0; i < 9; i++) await copy(env, get);
  assert.equal(asked, 1); assert.ok(!env.FILES.m.has('app/Deivox-old.apk'));
  const all = await at(); assert.equal(all.status, 200); assert.equal(await all.text(), apk); assert.equal(all.headers.get('content-length'), String(apk.length)); assert.match(all.headers.get('content-disposition'), /Deivox-beta-1\.apk/);
  const rest = await at({ range: 'bytes=1000-' }); assert.equal(rest.status, 206); assert.equal(rest.headers.get('content-range'), `bytes 1000-${apk.length - 1}/${apk.length}`); assert.equal(await rest.text(), apk.slice(1000));
  // A newer app without a newer site.
  const two = apk + 'two', next = { ...JSON.parse(about()), name: 'Beta 2', file: 'Deivox-beta-2.apk', from: 'https://files.example/b.apk', bytes: two.length, sha256: createHash('sha256').update(two).digest('hex') };
  await env.FILES.put('app/get.json', JSON.stringify(next)); await copy(env, async (u) => (u.endsWith('b.apk') ? new Response(two) : get(u)));
  assert.equal((await at()).status, 404); assert.equal(await (await at({}, 'Deivox-beta-2.apk')).text(), two);
  assert.equal((await (await worker.fetch(new Request('https://deivox.example/get.json'), env)).json()).name, 'Beta 2'); assert.ok(env.FILES.m.has('app/get.json'));
  await env.FILES.put('app/get-windows.json', JSON.stringify({ name: 'Beta 2' }));
  assert.equal((await (await worker.fetch(new Request('https://deivox.example/get-windows.json'), env)).json()).name, 'Beta 2');
  assert.equal((await at({}, '..%2Fcurrent')).status, 404); assert.equal((await at({}, 'other.apk')).status, 404);
});

test('where the apps are paused nobody gets one, and the website goes on', async () => {
  const env = { FILES: new Bucket(), SITE: A, SOCIAL: { fetch: async () => Response.json({ from: 'social' }) } }, get = github({ [A]: { ...files('one'), 'get.json': '{"name":"Beta 1"}', 'get-windows.json': '{"name":"Beta 1"}' } });
  while (!/there/.test(await copy(env, get)));
  await env.FILES.put('app/Deivox-beta-1.apk', 'PK');
  const from = (path, cf) => worker.fetch(Object.assign(new Request(`https://deivox.example${path}`), { cf }), env);
  const CA = { country: 'US', regionCode: 'CA' }, others = [{ country: 'US', regionCode: 'MI' }, { country: 'CA', regionCode: 'ON' }, { country: 'US' }, undefined];
  // Off, as it comes: the same for everybody.
  for (const cf of [CA, ...others]) { assert.equal((await (await from('/get.json', cf)).json()).name, 'Beta 1'); assert.notEqual((await from('/v1/app/Deivox-beta-1.apk', cf)).status, 451); }
  env.APPS_PAUSED_IN = 'US-CA';
  for (const p of ['/get.json', '/get-windows.json']) { const r = await from(p, CA); assert.deepEqual(await r.json(), { paused: true }); assert.equal(r.headers.get('cache-control'), 'no-store'); }
  assert.equal((await from('/v1/app/Deivox-beta-1.apk', CA)).status, 451);
  assert.equal(await (await from('/get', CA)).text(), '<p>one'); assert.deepEqual(await (await from('/v1/me', CA)).json(), { from: 'social' });
  for (const cf of others) { assert.equal((await (await from('/get.json', cf)).json()).name, 'Beta 1'); assert.notEqual((await from('/v1/app/Deivox-beta-1.apk', cf)).status, 451); }
});

test('only the paired bridge pages relax isolation and the notice defaults off', async () => {
  const old = 'https://deivox.risingsunresell.workers.dev', fresh = 'https://deivox.win';
  const get = (origin, suffix = '', BRING_NOTICE) => worker.fetch(new Request(origin + '/v1/bring' + suffix), { BRING_NOTICE });
  for (const origin of [old, fresh]) {
    const r = await get(origin);
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('cache-control'), 'no-store');
    assert.equal(r.headers.get('cross-origin-opener-policy'), 'unsafe-none');
    assert.equal(r.headers.has('cross-origin-embedder-policy'), false);
    assert.ok((await r.text()).includes('data-peer="' + (origin === old ? fresh : old) + '"'));
    assert.equal((await (await get(origin, '?settings')).json()).notice, false);
    assert.equal((await (await get(origin, '?settings', 'true')).json()).notice, origin === old);
  }
  assert.equal((await get('https://deivox.win.example')).status, 404);
});

test('the page for people from BandLab opens here only when it is switched on', async () => {
  const get = (FROM_BANDLAB) => worker.fetch(new Request('https://deivox.win/from-bandlab'), { FROM_BANDLAB, FILES: { get: async () => null } });
  for (const off of [undefined, 'false']) assert.doesNotMatch(await (await get(off)).text(), /BandLab/);
  const on = await get('true'); assert.equal(on.status, 200); assert.match(await on.text(), /Coming from BandLab/);
});
