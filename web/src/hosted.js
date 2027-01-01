// The website with its files in a bucket, for putting it up without a computer
// that holds a Cloudflare key: GitHub builds the site into a branch of its own
// (web.yml, "site"), and this Worker copies one commit of it over, a few dozen
// files each minute. A version is only shown once all of it is there.
//   SITE   the commit to show          FILES  the bucket
//   SOCIAL the app's server
//   APPS_PAUSED_IN  places where the app files aren't handed out for now, such as US-CA
//                   (country, then Cloudflare's region code; several with a comma). Not set: everywhere.
//                   The website itself stays open there. Files on GitHub and in Google Play aren't ours to stop.
//   FROM_BANDLAB  "true" shows the page for people from BandLab (docs/from-bandlab.md). Not set: hidden.
import site, { bringPage } from './worker.js';

const FROM = 'https://raw.githubusercontent.com/trizen1337-arch/Vocal-Alchemy-Native';
const KEPT = 2;    // versions kept behind the one that is shown, for pages still open and for going back
const RESTS = 3600_000;  // nothing that came in within the hour is thrown away: it may still be coming in
const A_RUN = 40;  // files; a free Worker may ask for 50 things at a time
const TYPES = { html: 'text/html; charset=utf-8', js: 'text/javascript', css: 'text/css', json: 'application/json', webmanifest: 'application/manifest+json', png: 'image/png', svg: 'image/svg+xml', woff2: 'font/woff2', wasm: 'application/wasm', txt: 'text/plain; charset=utf-8', ttf: 'font/ttf' };

/** Whether the apps aren't handed out where this request comes from. An unknown place counts as open. */
export const appsPaused = (request, env) => !!env.APPS_PAUSED_IN && !!request.cf?.country && env.APPS_PAUSED_IN.split(',').map((x) => x.trim()).some((x) => x === request.cf.country || x === `${request.cf.country}-${request.cf.regionCode}`);
const PAUSED = { 'cache-control': 'no-store' };

let shown = null;  // { id, rules, at }
async function current(env) {
  if (shown && Date.now() - shown.at < 60_000) return shown;
  const id = (await (await env.FILES.get('current'))?.text()) || null;
  if (!id) return null;
  if (shown?.id === id) shown.at = Date.now();
  else shown = { id, before: ((await (await env.FILES.get('before'))?.text()) || '').split('\n').filter(Boolean), rules: read(await (await env.FILES.get(`${id}/_headers`)).text()), at: Date.now() };
  return shown;
}
/** What _headers says, as Cloudflare itself reads it. */
export function read(text) {
  const out = [];
  for (const l of text.split('\n')) {
    if (!l.trim() || l.startsWith('#')) continue;
    if (/^\S/.test(l)) out.push({ at: new RegExp(`^${l.trim().replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*')}$`), set: [] });
    else { const i = l.indexOf(':'); out[out.length - 1].set.push([l.slice(0, i).trim(), l.slice(i + 1).trim()]); }
  }
  return out;
}
async function file(request, env) {
  if (request.method !== 'GET' && request.method !== 'HEAD') return new Response(null, { status: 405 });
  const now = await current(env), path = decodeURIComponent(new URL(request.url).pathname);
  if ((path === '/get.json' || path === '/get-windows.json') && appsPaused(request, env)) return Response.json({ paused: true }, { headers: PAUSED });
  if (!now) return new Response('Deivox is on its way', { status: 503, headers: { 'retry-after': '60' } });
  const ask = (name) => env.FILES.get(`${now.id}/${name}`, { onlyIf: request.headers });
  let name = path === '/' ? 'index.html' : path.slice(1), got = name === '_headers' || name === 'files.json' ? null : ((name === 'get.json' || name === 'get-windows.json') && (await env.FILES.get(`app/${name}`, { onlyIf: request.headers }))) || (await ask(name));
  // A page that was open through an update still needs the studio it came with, and its sounds. (kits and starter: names from before 27 December 2026.)
  if (!got && /^\/studio\/(v|a|kits)\/[^/]+\/?.*|^\/studio\/starter\./.test(path)) for (const id of now.before) if ((got = await env.FILES.get(`${id}/${name}`, { onlyIf: request.headers }))) break;
  // Any address of the app opens the app. A missing file of the site is missing.
  if (!got) { if (/^\/(js|studio|fonts|icons|licenses|sounds)\/.*\.\w+$/.test(path)) return new Response('Not here', { status: 404 }); name = 'index.html'; got = await ask(name); }
  if (!got) return new Response('Not here', { status: 404 });
  const h = new Headers({ 'content-type': TYPES[name.split('.').pop()] || 'application/octet-stream', etag: got.httpEtag });
  for (const r of now.rules) if (r.at.test(path)) for (const [k, v] of r.set) h.set(k, v);
  if (!h.has('cache-control')) h.set('cache-control', 'no-cache');
  h.set('x-deivox-site', now.id);
  if (!got.body) return new Response(null, { status: 304, headers: h });
  return new Response(request.method === 'HEAD' ? null : got.body, { headers: h });
}

/**
 * The Android app, for people who don't know GitHub and needn't. It is asked for
 * under /v1/, which the site's service worker leaves alone, old ones included:
 * anything else a page opens it would keep as the page itself. A line that breaks
 * goes on where it stopped.
 */
async function app(request, env) {
  if (request.method !== 'GET' && request.method !== 'HEAD') return new Response(null, { status: 405 });
  if (appsPaused(request, env)) return new Response("The Deivox app can't be downloaded here for now. Deivox works in your browser", { status: 451, headers: PAUSED });
  const name = new URL(request.url).pathname.slice('/v1/app/'.length);
  const got = /^[\w.-]+\.apk$/.test(name) && (await env.FILES.get(`app/${name}`, { onlyIf: request.headers, range: request.headers }).catch(() => env.FILES.get(`app/${name}`)));
  if (!got) return new Response("This version isn't here any more. Open /get for the newest", { status: 404 });
  const h = new Headers({ 'content-type': 'application/vnd.android.package-archive', 'content-disposition': `attachment; filename="${name}"`, etag: got.httpEtag, 'accept-ranges': 'bytes', 'cache-control': 'public, max-age=300', 'x-content-type-options': 'nosniff' });
  if (!got.body) return new Response(null, { status: 304, headers: h });
  const r = got.range, from = r?.suffix ? got.size - r.suffix : r?.offset ?? 0, long = r?.length ?? got.size - from, part = request.headers.has('range') && long < got.size;
  h.set('content-length', String(long));
  if (part) h.set('content-range', `bytes ${from}-${from + long - 1}/${got.size}`);
  return new Response(request.method === 'HEAD' ? null : got.body, { status: part ? 206 : 200, headers: h });
}
/**
 * Brings over the app that get.json speaks of: the one put into the bucket as
 * app/get.json, so that a new app needs no new site, or else the site's own. Only a
 * file with the right print is kept, and the one before it goes.
 */
export async function bring(env, id, ask = fetch) {
  const a = await ((await env.FILES.get('app/get.json')) ?? (await env.FILES.get(`${id}/get.json`)))?.json();
  if (!a?.bytes || !/^[0-9a-f]{64}$/.test(a.sha256)) return '';
  const key = `app/${a.file}`, all = (await env.FILES.list({ prefix: 'app/' })).objects;
  if (!all.some((o) => o.key === key && o.size === a.bytes)) {
    const r = await must(await ask(a.from)), { readable, writable } = new FixedLengthStream(a.bytes);
    await Promise.all([r.body.pipeTo(writable), env.FILES.put(key, readable, { sha256: a.sha256 })]);
  }
  const old = all.map((o) => o.key).filter((k) => k.endsWith('.apk') && k !== key);
  if (old.length) await env.FILES.delete(old);
  return all.some((o) => o.key === key) ? '' : `${a.file} is here`;
}

/** Copies what is still missing of the commit in SITE, and shows it when that was all. */
export async function copy(env, ask = fetch) {
  const id = env.SITE;
  if (!/^[0-9a-f]{40}$/.test(id || '') || (await (await env.FILES.get('current'))?.text()) === id) return [await tidy(env), await bring(env, id, ask)].filter(Boolean).join(', ') || 'there';
  const list = await (await must(await ask(`${FROM}/${id}/files.json`))).json(), have = new Map();
  for (let cursor; ;) { const l = await env.FILES.list({ prefix: `${id}/`, cursor }); for (const o of l.objects) have.set(o.key.slice(id.length + 1), o.size); if (!l.truncated) break; cursor = l.cursor; }
  const missing = list.filter(([name, size]) => have.get(name) !== size), now = missing.slice(0, A_RUN);
  for (let i = 0; i < now.length; i += 5) await Promise.all(now.slice(i, i + 5).map(async ([name, size]) => {
    const r = await must(await ask(`${FROM}/${id}/${name.split('/').map(encodeURIComponent).join('/')}`));
    const { readable, writable } = new FixedLengthStream(size);
    await Promise.all([r.body.pipeTo(writable), env.FILES.put(`${id}/${name}`, readable)]);
  }));
  if (missing.length > now.length) return `${missing.length - now.length} to go`;
  const was = (await (await env.FILES.get('current'))?.text()) || '', older = ((await (await env.FILES.get('before'))?.text()) || '').split('\n');
  await env.FILES.put('before', [was, ...older].filter((x, i, all) => x && x !== id && all.indexOf(x) === i).slice(0, KEPT).join('\n'));
  await env.FILES.put('current', id);
  await tidy(env);
  return 'all there';
}

/**
 * Throws away the versions nobody can reach any more, and writes down in `size` what
 * the rest takes, which the app's server counts towards the storage it may use.
 * Kept are the version shown, the [KEPT] before it and the one in SITE. Only folders
 * named after a commit are ever touched.
 */
export async function tidy(env, now = Date.now()) {
  const text = async (k) => (await (await env.FILES.get(k))?.text()) || '';
  const shows = (await text('current')).trim();
  if (!/^[0-9a-f]{40}$/.test(shows)) return '';  // nothing is sure, so nothing goes
  const keep = new Set([shows, env.SITE, ...(await text('before')).split('\n').filter(Boolean).slice(0, KEPT)]), sets = new Map();
  let size = 0;
  for (let cursor; ;) {
    const l = await env.FILES.list({ cursor });
    for (const o of l.objects) {
      const id = /^([0-9a-f]{40})\//.exec(o.key)?.[1];
      if (o.key === 'size') continue;
      if (!id || keep.has(id)) { size += o.size; continue; }
      const s = sets.get(id) ?? sets.set(id, { keys: [], bytes: 0, last: 0 }).get(id);
      s.keys.push(o.key); s.bytes += o.size; s.last = Math.max(s.last, +new Date(o.uploaded));
    }
    if (!l.truncated) break;
    cursor = l.cursor;
  }
  let gone = 0;
  for (const s of sets.values()) {
    if (now - s.last < RESTS) { size += s.bytes; continue; }
    for (let i = 0; i < s.keys.length; i += 1000) await env.FILES.delete(s.keys.slice(i, i + 1000));
    gone++;
  }
  if ((await text('size')) !== String(size)) await env.FILES.put('size', String(size));
  return gone ? `${gone} old versions gone` : '';
}
const must = async (r) => { if (!r.ok) throw new Error(`${r.status} for ${r.url}`); return r; };

export default {
  fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname === '/v1/bring') return bringPage(url, env);
    if (url.pathname.startsWith('/v1/app/')) return app(request, env);
    return site.fetch(request, { SOCIAL: env.SOCIAL, FROM_BANDLAB: env.FROM_BANDLAB, ASSETS: { fetch: r => file(r, env) } }, ctx);
  },
  scheduled: (event, env, ctx) => { ctx.waitUntil(copy(env).then((said) => console.log(said))); },
};
