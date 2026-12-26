// Keeps what Deivox is made of on the device, so it opens without a connection
// and the studio works there, as the app's does. Always the newest when there
// is one: what is kept is only for when the network isn't there. Nothing of
// anyone's (songs, chats, accounts) goes in here.
const KEPT = 'deivox-1';
const SHELL = ['/', '/app.css', '/js/app.js', '/fonts/onest.woff2', '/icons/mark.png', '/icons/wordmark.svg'];
self.addEventListener('install', (e) => { self.skipWaiting(); e.waitUntil(caches.open(KEPT).then((c) => Promise.allSettled(SHELL.map((u) => c.add(u))))); });
self.addEventListener('activate', (e) => e.waitUntil(caches.keys().then((all) => Promise.all(all.filter((k) => k !== KEPT).map((k) => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', (e) => {
  const r = e.request, url = new URL(r.url);
  if (r.method !== 'GET' || url.origin !== location.origin || url.pathname.startsWith('/v1/') || url.pathname.startsWith('/dev/') || r.headers.has('range')) return;
  // Every screen is the same page; which one it shows is its own business.
  const key = r.mode === 'navigate' ? '/' : url.pathname;
  const still = /^\/(fonts|studio\/(v|kits|fonts))\/|^\/studio\/starter\./.test(url.pathname);
  e.respondWith((async () => {
    const c = await caches.open(KEPT), had = await c.match(key);
    if (still && had) return had;
    try {
      const got = await fetch(r);
      if (got.ok && got.status === 200 && !got.redirected) e.waitUntil(c.put(key, got.clone()).then(() => older(c, url.pathname)).catch(() => {}));
      return got;
    } catch (x) { if (had) return had; throw x; }
  })());
});
// A newer studio takes the place of the one before it.
async function older(c, path) {
  const v = /^\/studio\/v\/([^/]+)\/studio\.js$/.exec(path)?.[1];
  if (v) for (const r of await c.keys()) if (new URL(r.url).pathname.startsWith('/studio/v/') && !new URL(r.url).pathname.startsWith(`/studio/v/${v}/`)) await c.delete(r);
}
