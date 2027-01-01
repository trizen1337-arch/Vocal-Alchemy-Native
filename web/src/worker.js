// The website's side of the social server. The screens are static files; what
// they ask for goes through here to the same Worker the Android app uses, so
// both see the same accounts, songs, crews and chats.
//
// Why there is something in between:
// - The sign-in token stays in a cookie that no script can read. The page never
//   holds it, and a plain <audio> tag can play a protected song.
// - The browser only ever talks to its own address.
// The social server itself is not changed by any of this.

const DOORS = ['/v1/', '/i/', '/s/', '/artist/', '/q/'];
const PAGES = new Set(['/rules', '/privacy', '/takedown', '/terms', '/delete-account', '/child-safety']);
/** For the test that wrangler.jsonc knows them all. A function: Cloudflare takes nothing else from this file. */
export const pages = () => [...PAGES, ...DOORS.map((d) => `${d}*`)];
/** The three answers that carry a new token. */
const SIGN_INS = new Set(['/v1/signup', '/v1/login', '/v1/password/claim', '/v1/google/finish']);
const SAFE = new Set(['GET', 'HEAD']);
const YEAR = 365 * 24 * 3600;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === '/v1/bring') return bringPage(url, env);
    const local = url.hostname === 'localhost' || url.hostname === '127.0.0.1';
    if (url.protocol === 'http:' && !local) {
      url.protocol = 'https:';
      return Response.redirect(url.toString(), 301);
    }
    if (!DOORS.some((d) => url.pathname.startsWith(d)) && !PAGES.has(url.pathname)) return env.ASSETS.fetch(request);
    return pass(request, env, url);
  },
};

async function pass(request, env, url) {
  if (request.method === 'OPTIONS') return new Response(null, { status: 204 });
  // The cookie goes along with any request to this address, so whatever changes
  // something has to come from the page itself.
  if (!SAFE.has(request.method) && !fromHere(request, url)) return say(403, 'wrong_origin', 'Open Deivox and try again');

  const headers = new Headers(request.headers);
  // Same-zone Worker subrequests can derive CF-Connecting-IP from X-Real-IP.
  // Forward the ingress identity where Cloudflare supplied one.
  headers.delete('x-real-ip');
  const ingressAddress = request.headers.get('cf-connecting-ip');
  if (ingressAddress) headers.set('x-real-ip', ingressAddress);
  const token = readCookie(request.headers.get('cookie'), cookieName(url));
  headers.delete('cookie');
  headers.delete('authorization');
  if (token && url.pathname.startsWith('/v1/')) headers.set('authorization', `Bearer ${token}`);

  let answer;
  try {
    // Made from the request itself, so where it comes from (request.cf) goes along.
    answer = await env.SOCIAL.fetch(new Request(request, { headers, redirect: 'manual' }));
  } catch (e) {
    // Not the whole address: past the first two parts it can name a person (/v1/messages/<handle>), and a quiet page's address is its secret.
    console.error(JSON.stringify({ at: 'social', path: url.pathname.split('/').slice(0, url.pathname.startsWith('/q/') ? 2 : 3).join('/'), error: String(e) }));
    return say(502, 'unreachable', "Can't reach Deivox right now");
  }

  if (SIGN_INS.has(url.pathname) && answer.ok) {
    const { token: fresh, ...rest } = await answer.json();
    const out = new Headers({ 'content-type': 'application/json', 'cache-control': 'no-store' });
    if (fresh) out.append('set-cookie', cookie(url, fresh, YEAR));
    return new Response(JSON.stringify(rest), { status: answer.status, headers: out });
  }

  // Looked at before the body is handed on: it can be read only once.
  const gone = token && answer.status === 401 && (await codeOf(answer.clone())) === 'signed_out';
  const out = new Response(answer.body, answer);
  out.headers.delete('access-control-allow-origin');
  if (!out.headers.has('cache-control')) out.headers.set('cache-control', 'no-store');
  out.headers.append('vary', 'cookie');
  // Signed out here, or the server no longer knows the token.
  const over = url.pathname === '/v1/signout' || gone;
  if (over) out.headers.append('set-cookie', cookie(url, '', 0));
  return out;
}

const codeOf = async (r) => { try { return (await r.json()).error; } catch { return null; } };

/** Browsers say where a request comes from; one that says nothing isn't one of our pages. */
export function fromHere(request, url) {
  const origin = request.headers.get('origin');
  if (origin) return origin === url.origin;
  return request.headers.get('sec-fetch-site') === 'same-origin';
}

/** __Host- holds the cookie to this one address over https. Browsers only take that prefix there. */
const cookieName = (url) => (url.protocol === 'https:' ? '__Host-deivox' : 'deivox');
const cookie = (url, value, age) => `${cookieName(url)}=${value}; Path=/; Max-Age=${age}; HttpOnly; SameSite=Lax${url.protocol === 'https:' ? '; Secure' : ''}`;

export function readCookie(all, name) {
  for (const part of (all || '').split(';')) {
    const at = part.indexOf('=');
    if (at > 0 && part.slice(0, at).trim() === name) return part.slice(at + 1).trim() || null;
  }
  return null;
}

const say = (status, error, message) => new Response(JSON.stringify({ error, message }), { status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } });

// Hosted and direct deployments both enter here before pass() reads a cookie.
const pairs = [
  ['https://deivox.risingsunresell.workers.dev', 'https://deivox.win'],
  ['http://localhost:18781', 'http://localhost:18782'],
];
export function bringPage(url, env) {
  const pair = pairs.find(p => p.includes(url.origin));
  const headers = { 'cache-control': 'no-store' };
  if (!pair) return new Response(null, { status: 404, headers });
  const source = url.origin === pair[0];
  if (url.search === '?settings') return Response.json({ source, notice: source && env.BRING_NOTICE === 'true', destination: pair[1] }, { headers });
  return new Response(`<!doctype html><html lang="en"><meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>Bring my songs · Deivox</title>
    <style>body{font:1.1rem/1.5 system-ui;color:#fafafa;background:#16151a;max-width:32rem;margin:6vh auto;padding:1rem;overflow-wrap:anywhere}
    button{font:inherit;border:none;background:#c1f889;padding:.7rem 1rem;border-radius:1rem}a{color:#c1f889}</style>
    <body data-peer="${source ? pair[1] : pair[0]}" data-source="${source}">
    <h1>Bring my songs</h1><p>Your originals stay at the old address. Keep both windows open until copying finishes.</p>
    <ul></ul><p id="waiting"></p><p role="status"></p><button disabled>${source ? 'Copy to deivox.win' : 'Open the old address'}</button>
    ${source ? '' : '<p><a href="/studio">Back to the studio</a></p>'}
    <script type="module" src="/js/bring.js"></script></body></html>`, { headers: {
      ...headers, 'content-type': 'text/html;charset=utf-8', 'cross-origin-opener-policy': 'unsafe-none',
      'content-security-policy': "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'",
      'referrer-policy': 'no-referrer',
    } });
}
