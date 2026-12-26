// The site out of a bucket: copied a part at a time, shown only when whole, and
// with the same headers as when Cloudflare holds the files itself.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import worker, { copy } from '../src/hosted.js';

globalThis.FixedLengthStream ||= class extends TransformStream { constructor(n) { let had = 0; super({ transform(b, c) { had += b.length; c.enqueue(b); }, flush() { if (had !== n) throw new TypeError(`${had} of ${n}`); } }); } };
class Bucket {
  constructor() { this.m = new Map(); }
  async get(k, { onlyIf } = {}) { const b = this.m.get(k); if (!b) return null; const tag = `"${k.length}-${b.length}"`; return { httpEtag: tag, text: async () => new TextDecoder().decode(b), body: onlyIf?.get('if-none-match') === tag ? undefined : new Blob([b]).stream() }; }
  async put(k, v) { this.m.set(k, new Uint8Array(await new Response(v).arrayBuffer())); }
  async list({ prefix }) { return { truncated: false, objects: [...this.m].filter(([k]) => k.startsWith(prefix)).map(([key, b]) => ({ key, size: b.length })) }; }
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
  const one = { ...files('one'), 'studio/v/old/engine.worker.js': 'old thread', 'js/gone.js': 'gone' }, get = github({ [A]: one, [B]: files('two') });
  while (await copy(env, get) !== 'there');
  env.SITE = B; while (await copy(env, get) !== 'there');
  const fresh = (await import('../src/hosted.js?again')).default, at = (p) => fresh.fetch(new Request(`https://deivox.example${p}`), env);
  const old = await at('/studio/v/old/engine.worker.js');
  assert.equal(await old.text(), 'old thread'); assert.match(old.headers.get('cache-control'), /immutable/); assert.equal(old.headers.get('cross-origin-embedder-policy'), 'require-corp');
  assert.equal((await at('/js/gone.js')).status, 404); assert.equal((await at('/studio/v/never/engine.js')).status, 404); assert.equal(await (await at('/')).text(), '<p>two');
});
