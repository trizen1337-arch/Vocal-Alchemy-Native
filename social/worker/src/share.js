// A song's public page: only for songs whose artist turned the link on. It
// has the cover, the name and a player, and nothing that needs an account.

import { fail, json, body, now, sha256 } from './util.js';
import { requireUser } from './auth.js';
import { serveObject, countPlay } from './tracks.js';
import { trackView } from './views.js';
import { placeOf } from './stats.js';

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

async function shared(env, id) {
  const r = await env.DB.prepare(
    `SELECT t.*, u.display_name, u.handle FROM tracks t JOIN users u ON u.id = t.user_id AND u.banned = 0 WHERE t.id = ? AND t.status = 'live' AND t.shared = 1`,
  ).bind(id).first();
  return r;
}

/** PUT or DELETE /v1/tracks/:id/share: the artist opens or closes the link. */
export async function setShared(request, env, id, on) {
  const user = await requireUser(request, env);
  await body(request);
  const r = await env.DB.prepare(`UPDATE tracks SET shared = ? WHERE id = ? AND user_id = ? AND status = 'live' AND kind = 'song'`).bind(on ? 1 : 0, id, user.id).run();
  if (!r.meta.changes) fail(404, 'no_track');
  return json({ track: await trackView(env, id, user.id) });
}

// Says so once five seconds were really heard, as the app does.
const SCRIPT = `const a=document.querySelector('audio');if(a){let h=0,p=0;a.ontimeupdate=()=>{const d=a.currentTime-p;p=a.currentTime;if(d>0&&d<2)h+=d;if(h>=5){a.ontimeupdate=null;fetch(location.pathname+'/heard',{method:'POST'})}}}`;
const SCRIPT_HASH = 'sha256-me6GWyHmf8brhmJ/1Q4XVyXXOMqP2ppGBeT9oIK+geg='; // of SCRIPT, for the browser; a test keeps the two together

const page = (title, inside, status = 200) => new Response(`<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(title)}</title><style>
:root{color-scheme:dark}*{box-sizing:border-box}body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0f0e14;color:#f4f2fa;font:16px/1.45 system-ui,sans-serif}
main{width:min(92vw,420px);padding:28px 0;text-align:center}img,.no{width:100%;aspect-ratio:1;object-fit:cover;border-radius:22px;background:linear-gradient(160deg,#7d5cff,#20b8d8)}
h1{font-size:26px;line-height:1.15;margin:20px 0 2px;overflow-wrap:anywhere}p{margin:0;color:#a9a4bd;overflow-wrap:anywhere}audio{width:100%;margin:20px 0}a{display:block;padding:14px;border-radius:14px;background:#7d5cff;color:#fff;text-decoration:none;font-weight:600}
</style>${inside.head ?? ''}</head><body><main>${inside.body}</main><script>${SCRIPT}</script></body></html>`, {
  status,
  headers: {
    'content-type': 'text/html; charset=utf-8',
    'cache-control': 'public, max-age=60',
    'content-security-policy': "default-src 'none'; img-src 'self'; media-src 'self'; style-src 'unsafe-inline'; script-src '" + SCRIPT_HASH + "'; connect-src 'self'; base-uri 'none'; form-action 'none'",
    'x-content-type-options': 'nosniff',
    'referrer-policy': 'no-referrer',
  },
});

/** GET /s/:id */
export async function sharePage(env, url, id) {
  const r = await shared(env, id);
  if (!r) return page('Deivox', { body: '<h1>This song isn’t shared</h1><p>The artist closed the link or took the song down.</p>' }, 404);
  const cover = r.cover ? `${url.origin}/i/${r.cover}` : '';
  return page(`${r.title} by ${r.display_name}`, {
    head: `<meta property="og:type" content="music.song"><meta property="og:title" content="${esc(r.title)}"><meta property="og:description" content="${esc(r.display_name)} on Deivox">${cover ? `<meta property="og:image" content="${esc(cover)}">` : ''}`,
    body: `${cover ? `<img src="/i/${esc(r.cover)}" alt="">` : '<div class="no"></div>'}<h1>${esc(r.title)}${r.explicit ? ' <small>(explicit)</small>' : ''}</h1><p>${esc(r.display_name)} @${esc(r.handle)}</p>
<audio controls preload="none" src="/s/${esc(r.id)}/audio"></audio><a href="deivox://track/${esc(r.id)}">Open in Deivox</a>`,
  });
}

/** GET /s/:id/audio */
export async function shareAudio(request, env, id) {
  const r = await shared(env, id);
  if (!r?.audio_key) fail(404, 'no_track');
  return serveObject(request, env, r.audio_key, 'public, max-age=300');
}

/**
 * POST /s/:id/heard: someone listened without an account. It is a play, one a
 * day for each connection, and none for the charts: nobody can say who it was.
 * What is kept is a hash that means nothing for any other song.
 */
export async function shareHeard(request, env, id) {
  const r = await shared(env, id);
  if (!r) fail(404, 'no_track');
  const ip = request.headers.get('cf-connecting-ip');
  if (!ip) return json({ counted: false });
  // With IPv6 every device of a home has its own address, and all share the first half.
  const from = ip.includes(':') ? ip.split(':').slice(0, 4).join(':') : ip;
  const { counted } = await countPlay(env, r, `web:${(await sha256(`${env.AUTH_PEPPER || ''}|${id}|${from}`)).slice(0, 24)}`, 'link', now(env), placeOf(request));
  return json({ counted });
}
