// The website on this machine, for trying it and for its tests: the real
// worker.js and files, over the social server's own demo town. Never the live
// server. /dev/as/<name> signs in as someone from the town.
//   node web/test/serve.js [port] [--first-day]
import http from 'node:http';
import { readFile } from 'node:fs/promises';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import worker from '../src/worker.js';

const here = path.dirname(fileURLToPath(import.meta.url)), files = path.join(here, '../public');
const TYPES = { html: 'text/html; charset=utf-8', js: 'text/javascript', css: 'text/css', json: 'application/json', webmanifest: 'application/manifest+json', png: 'image/png', svg: 'image/svg+xml', woff2: 'font/woff2', wasm: 'application/wasm', txt: 'text/plain; charset=utf-8' };

/** What _headers says, as Cloudflare reads it. */
async function rules() {
  const out = [];
  for (const l of (await readFile(path.join(files, '_headers'), 'utf8')).split('\n')) {
    if (!l.trim() || l.startsWith('#')) continue;
    if (/^\S/.test(l)) out.push({ at: new RegExp(`^${l.trim().replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*')}$`), set: [] });
    else { const i = l.indexOf(':'); out[out.length - 1].set.push([l.slice(0, i).trim(), l.slice(i + 1).trim()]); }
  }
  return out;
}
async function asset(request) {
  const p = decodeURIComponent(new URL(request.url).pathname);
  let file = path.join(files, p === '/' ? 'index.html' : p), body;
  if (!file.startsWith(files)) return new Response('no', { status: 400 });
  try { body = await readFile(file); } catch { file = path.join(files, 'index.html'); body = await readFile(file); }
  const h = new Headers({ 'content-type': TYPES[file.split('.').pop()] || 'application/octet-stream' });
  for (const r of await rules()) if (r.at.test(p)) for (const [k, v] of r.set) h.set(k, v);
  return new Response(body, { headers: h });
}
/** The demo town in a process of its own, as the app's own tests use it. */
export async function start({ port = 0, args = [], vars = {}, preview = null } = {}) {
  const town = spawn(process.execPath, ['--no-warnings', path.join(here, '../../social/worker/demo/serve.js'), '0', ...args], { stdio: ['ignore', 'pipe', 'inherit'] });
  const info = await new Promise((ok, no) => { let s = ''; town.stdout.on('data', (d) => { s += d; const i = s.indexOf('\n'); if (i > 0) ok(JSON.parse(s.slice(0, i))); }); town.on('exit', (c) => no(new Error(`the town left: ${c}`))); });
  const env = {
    ...vars,
    ASSETS: { fetch: asset },
    SOCIAL: { fetch: (r) => { const u = new URL(r.url); return fetch(new Request(`http://127.0.0.1:${info.port}${u.pathname}${u.search}`, r), preview ? { redirect: 'manual' } : undefined); } },
  };
  const server = http.createServer(async (req, res) => {
    try {
      const origin = `http://localhost:${server.address().port}`;
      const url = origin + req.url, as = /^\/dev\/as\/(\w+)/.exec(req.url);
      if (preview) {
        // Dashboard is a deliberately separate loopback origin. Reject DNS
        // rebinding, foreign browser sites and absolute-form request targets.
        if (req.headers.host !== new URL(origin).host || !req.url.startsWith('/') || req.url.startsWith('//') ||
            ['cross-site','same-site'].includes(req.headers['sec-fetch-site'])) {
          res.writeHead(403); res.end('Local preview only'); return;
        }
        if (await preview.handle(req, res, new URL(url), info)) return;
        if (as) { res.writeHead(404); res.end(); return; }
      }
      if (as) { const t = info.tokens[as[1]]; res.writeHead(302, { location: new URL(url).searchParams.get('to') || '/', 'set-cookie': t ? `deivox=${t}; Path=/; HttpOnly; SameSite=Lax` : 'deivox=; Path=/; Max-Age=0' }); res.end(); return; }
      const chunks = []; for await (const c of req) chunks.push(c);
      let r = await worker.fetch(new Request(url, { method: req.method, headers: req.headers, body: ['GET', 'HEAD'].includes(req.method) ? undefined : Buffer.concat(chunks) }), env);
      if (preview) r = await preview.response(r, new URL(url));
      const h = {}; r.headers.forEach((v, k) => { if (k !== 'set-cookie') h[k] = v; }); const c = r.headers.getSetCookie(); if (c.length) h['set-cookie'] = c;
      // fetch has opened it already.
      delete h['content-encoding']; if (r.headers.get('content-encoding')) delete h['content-length'];
      res.writeHead(r.status, h);
      if (r.body) for await (const b of r.body) res.write(b);
      res.end();
    } catch (e) { console.error(req.url, e); if (!res.headersSent) res.writeHead(500); res.end(); }
  });
  try { await new Promise((ok, no) => { server.once('error', no); server.listen(port, '127.0.0.1', ok); }); }
  catch (e) { town.kill(); throw e; }
  return { ...info, town: info.port, port: server.address().port, url: `http://localhost:${server.address().port}`, stop() { server.close(); server.closeAllConnections(); town.removeAllListeners('exit'); town.kill(); } };
}
if (process.argv[1] === fileURLToPath(import.meta.url)) { const a = process.argv.slice(2), s = await start({ port: Number(a.find((x) => /^\d+$/.test(x))) || 8788, args: a.filter((x) => x.startsWith('--')) }); console.log(`${s.url}  sign in: ${Object.keys(s.tokens).map((k) => `${s.url}/dev/as/${k}`).slice(0, 3).join('  ')}`); process.on('SIGINT', () => { s.stop(); process.exit(); }); }
