// The site out of a bucket: copied a part at a time, shown only when whole, and
// with the same headers as when Cloudflare holds the files itself.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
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
