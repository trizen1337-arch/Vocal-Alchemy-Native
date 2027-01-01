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
export const pages = () => [...PAGES, FROM_BANDLAB, ...DOORS.map((d) => `${d}*`)];
/** The page for people who come from BandLab. Hidden until the owner sets FROM_BANDLAB to "true": until then the address is like any other of the app. */
const FROM_BANDLAB = '/from-bandlab';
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
    if (url.pathname === FROM_BANDLAB && env.FROM_BANDLAB === 'true' && SAFE.has(request.method)) return fromBandlab(request.method === 'HEAD');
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

/**
 * For people whose BandLab Studio stops being free. A plain page without a script, so that
 * search and link previews can read it. The owner's promise (January 1, 2027) is that
 * recording and exporting to one's own device are always free, and nothing more: whatever
 * else is free today can change, and the page says so. No prices here until the shop takes
 * real money. What has to be true before it goes up: docs/from-bandlab.md.
 */
function fromBandlab(bare) {
  const title = 'Coming from BandLab? Make your next song on Deivox';
  const about = 'Save your BandLab songs, bring them into Deivox and keep making music. Recording and exporting to your own device will always be free.';
  const help = 'https://help.bandlab.com/hc/en-us/articles/';
  const at = 'https://deivox.win';
  return new Response(bare ? null : `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title}</title><meta name="description" content="${about}"><link rel="canonical" href="${at}${FROM_BANDLAB}"><link rel="icon" href="/icons/favicon.png"><meta name="theme-color" content="#090C15">
<meta property="og:type" content="website"><meta property="og:title" content="${title}"><meta property="og:description" content="${about}"><meta property="og:url" content="${at}${FROM_BANDLAB}"><meta property="og:image" content="${at}/icons/icon-512.png">
<style>
@font-face{font-family:Onest;src:url(/fonts/onest.woff2) format('woff2');font-weight:100 900;font-display:swap}
:root{color-scheme:dark}*{box-sizing:border-box}body{margin:0;background:#090C15;color:#E9EDF8;font:17px/1.6 Onest,system-ui,sans-serif;overflow-wrap:break-word}
main{max-width:39em;margin:0 auto;padding:28px 20px 64px}.mark{display:block;width:56px;height:56px;margin-bottom:22px}
h1{font-size:clamp(30px,8vw,42px);line-height:1.12;letter-spacing:-.02em;margin:0 0 14px;text-wrap:balance}h2{font-size:23px;line-height:1.25;margin:44px 0 10px}
p{margin:0 0 14px}.dim{color:#939DB9;font-size:15px}a{color:#A496FF}a:focus-visible{outline:3px solid #55D4E6;outline-offset:3px;border-radius:6px}
.go{display:inline-block;background:#A496FF;color:#0B1020;font-weight:650;text-decoration:none;border-radius:16px;padding:14px 26px;margin:8px 0 14px}
.promise{background:#101626;border:1px solid #222B45;border-radius:20px;padding:20px 22px;margin:0 0 20px;font-size:20px;line-height:1.45;font-weight:600}
ol,ul{margin:0 0 14px;padding-left:1.35em}li{margin:0 0 9px;padding-left:.2em}li::marker{color:#939DB9}footer{margin-top:48px;padding-top:18px;border-top:1px solid #222B45}
</style></head><body><main><img class="mark" src="/icons/mark.png" alt="Deivox" width="56" height="56">
<h1>${title}</h1>
<p>Record, edit and mix in your browser or on Android, whatever kind of music you make. Recording and exporting to your own device will always be free.</p>
<a class="go" href="/studio">Open the studio</a>
<p class="dim">Deivox is in beta, and accounts are for people 18 and up.</p>
<h2>What’s changing at BandLab</h2>
<p>BandLab says its Studio leaves the free plan for everyone starting January 22, 2027, and that it has already happened in some places. Your projects stay in your Library, and you can keep downloading mixdowns and stems. Opening a project will take a Pro or Max membership. <a href="${help}63415042774553-An-update-to-BandLab-s-Free-Plan">Read BandLab’s own notice</a>.</p>
<h2>Save your songs first</h2>
<p>Do this even if you never join Deivox.</p>
<ol>
<li>On BandLab’s website, open your <b>Library</b> and click a song.</li>
<li>Click the three dots, then <b>Download Stems</b>, and pick <b>WAV</b>.</li>
<li>Write down the song’s speed (BPM) and key.</li>
<li>Used instruments or drums? Open the project, right-click the part and export it as <b>MIDI</b>. That only works while the Studio still opens for you.</li>
<li>Play each file once, and keep a copy somewhere safe.</li>
</ol>
<p><a href="${help}115002959774-Downloading-Mixdowns-and-Tracks">BandLab’s download steps</a></p>
<h2>Bring a song over</h2>
<ol>
<li>Start a new song in the Deivox studio.</li>
<li>Tap <b>+</b> under the tracks, then <b>Import</b>.</li>
<li>Pick your stems, or one zip of them. Each one gets its own track, all lined up from the start.</li>
<li>Record, edit and mix from there.</li>
</ol>
<p>Your recordings come over. BandLab’s effect settings and edits don’t, and Deivox can’t open MIDI files yet.</p>
<h2>What’s free</h2>
<p class="promise">Recording in Deivox and exporting your songs to your own device will always be free.</p>
<p>These are free today too:</p>
<ul>
<li>Editing and mixing</li>
<li>Effects, tuning and mastering</li>
<li>The beat maker, drums and instruments</li>
<li>Working on a song with friends</li>
</ul>
<p>What’s on that list can change as Deivox grows and costs more to run.</p>
<p>There’s also Radio, with no ads and unlimited skips.</p>
<h2>What we don’t have</h2>
<ul>
<li><b>An iPhone app:</b> use Deivox in your browser.</li>
<li><b>An online library of your projects:</b> they stay on your device, and you move one by sending its project file.</li>
<li><b>BandLab’s big loop library.</b></li>
<li><b>Releasing to Spotify and other stores.</b></li>
<li><b>A huge crowd:</b> we’re small and new, so you’d be one of the first here.</li>
</ul>
<footer class="dim"><p>Deivox isn’t connected to BandLab. BandLab’s details were checked on January 1, 2027.</p></footer>
</main></body></html>`, { headers: {
    'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-cache',
    'content-security-policy': "default-src 'none'; style-src 'unsafe-inline'; font-src 'self'; img-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
    'x-content-type-options': 'nosniff', 'referrer-policy': 'no-referrer',
  } });
}
