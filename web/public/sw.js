// Keeps what Deivox is made of on the device, so it opens without a connection
// and the studio works there, as the app's does. Always the newest when there
// is one: what is kept is only for when the network isn't there. Nothing of
// anyone's (songs, pictures, chats, accounts) goes in here: what the team takes down has to be gone.
const KEPT = 'deivox-1';
const SHELL = ['/', '/app.css', '/js/app.js', '/js/vendor/opus-encoder.js', '/fonts/onest.woff2', '/icons/mark.png', '/icons/wordmark.svg'];
self.addEventListener('install', (e) => { self.skipWaiting(); e.waitUntil(caches.open(KEPT).then((c) => Promise.allSettled(SHELL.map((u) => c.add(u))))); });
self.addEventListener('activate', (e) => e.waitUntil(caches.keys().then((all) => Promise.all(all.filter((k) => k !== KEPT).map((k) => caches.delete(k)))).then(theirs).then(() => self.clients.claim())));
self.addEventListener('fetch', (e) => {
  const r = e.request, url = new URL(r.url);
  if (r.method !== 'GET' || url.origin !== location.origin || /^\/(v1|i|s|artist|q)\//.test(url.pathname) || url.pathname === '/from-bandlab' || url.pathname.startsWith('/dev/') || r.headers.has('range')) return;
  // Every screen is the same page; which one it shows is its own business.
  const key = r.mode === 'navigate' ? '/' : url.pathname;
  // These never change under the same name.
  const still = /^\/(fonts|js\/vendor|studio\/(v|a|fonts))\//.test(url.pathname);
  e.respondWith((async () => {
    const c = await caches.open(KEPT), had = await c.match(key);
    if (still && had) return had;
    try {
      const got = await fetch(r);
      if (got.ok && got.status === 200 && !got.redirected) { const copy = got.clone(), list = url.pathname === '/studio/assets.json' ? got.clone().json() : null; e.waitUntil(c.put(key, copy).then(() => older(c, url.pathname)).then(async () => list && unused(c, await list)).catch(() => {})); }
      return got;
    } catch (x) { if (had) return had; throw x; }
  })());
});
// Until 29 December 2026 pictures and shared songs were kept as well.
async function theirs() {
  const c = await caches.open(KEPT);
  for (const r of await c.keys()) if (/^\/(i|s|artist)\//.test(new URL(r.url).pathname)) await c.delete(r);
}
// Sounds the studio no longer has. Until 26 December 2026 they were kept by plain names, old ones under new lists.
async function unused(c, list) {
  const now = new Set(list.map(([p, , , print]) => `/studio/a/${print}/${p}`));
  for (const r of await c.keys()) {
    const at = new URL(r.url).pathname;
    if (/^\/studio\/(kits\/|starter\.)/.test(at) || (at.startsWith('/studio/a/') && !now.has(at) && !now.has(at.replace(/\.\d+$/, '')))) await c.delete(r);
  }
}
// A newer studio takes the place of the one before it.
async function older(c, path) {
  const v = /^\/studio\/v\/([^/]+)\/studio\.js$/.exec(path)?.[1];
  if (v) for (const r of await c.keys()) if (new URL(r.url).pathname.startsWith('/studio/v/') && !new URL(r.url).pathname.startsWith(`/studio/v/${v}/`)) await c.delete(r);
}
