import { artistPath, publicArtist, publicOrigin, publicSong, songPath } from './publicLinks.js';
// A song's public page: only for songs whose artist turned the link on. It
// has the cover, the name and a player, and nothing that needs an account.

import { fail, json, body, now, sha256 } from './util.js';
import { requireUser } from './auth.js';
import { serveObject, countPlay } from './tracks.js';
import { requireCommunityRules } from './communityRules.js';
import { trackView } from './views.js';
import { placeOf } from './stats.js';

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

async function shared(env, id) {
  const r = await env.DB.prepare(
    `SELECT t.*, u.display_name, u.handle, u.public_profile FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${publicArtist} AND ${publicSong}`,
  ).bind(id, now(env)).first();
  return r;
}

/** PUT or DELETE /v1/tracks/:id/share: the artist opens or closes the link. */
export async function setShared(request, env, id, on) {
  const user = await requireUser(request, env);
  await body(request);
  const visible = on ? "AND status = 'live' AND battle_only = 0 AND is_calibration = 0 AND audio_key IS NOT NULL" : '';
  const r = await env.DB.prepare(`UPDATE tracks SET shared = ? WHERE id = ? AND user_id = ? AND kind = 'song' ${visible}`).bind(on ? 1 : 0, id, user.id).run();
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
    'cache-control': 'no-store',
    'content-security-policy': "default-src 'none'; img-src 'self'; media-src 'self'; style-src 'unsafe-inline'; script-src '" + SCRIPT_HASH + "'; connect-src 'self'; base-uri 'none'; form-action 'none'",
    'x-content-type-options': 'nosniff',
    'referrer-policy': 'no-referrer',
  },
});

const artwork = (path, alt = '') => path ? `<img src="${esc(path)}" alt="${esc(alt)}">` : '<div class="no" aria-hidden="true"></div>';
function preview({ canonical, title, description, image, type }) {
  return `<link rel="canonical" href="${esc(canonical)}"><meta property="og:url" content="${esc(canonical)}">
    <meta property="og:type" content="${type}"><meta property="og:title" content="${esc(title)}">
    <meta property="og:description" content="${esc(description)}"><meta name="twitter:card" content="${image ? 'summary_large_image' : 'summary'}">
    ${image ? `<meta property="og:image" content="${esc(image)}">` : ''}`;
}

const missingSong = () => page('Deivox', { body: '<h1>This song isn’t shared</h1><p>The link no longer has a public song.</p>' }, 404);
const missingArtist = () => page('Deivox', { body: '<h1>This artist profile isn’t public</h1>' }, 404);

export async function sharePage(env, _url, id) {
  const r = await shared(env, id);
  if (!r) return missingSong();
  const origin = publicOrigin(env), path = songPath(r.id), cover = r.cover ? path + '/art' : '';
  const artist = esc(r.display_name) + ' @' + esc(r.handle);
  const appHandoff = env.PUBLIC_ANDROID_APP_HANDOFF === true || env.PUBLIC_ANDROID_APP_HANDOFF === 'true';
  return page(`${r.title} by ${r.display_name}`, {
    head: preview({ canonical: origin + path, title: r.title, description: r.display_name + ' on Deivox',
      image: cover ? origin + cover : '', type: 'music.song' }),
    body: `${artwork(cover)}<h1>${esc(r.title)}${r.explicit ? ' <small>(explicit)</small>' : ''}</h1>
      <p>${r.public_profile ? `<a href="${esc(origin + artistPath(r.handle))}">${artist}</a>` : artist}</p>
      <audio controls preload="none" src="${path}/audio"></audio>
      <a href="${esc(origin + '/track/' + encodeURIComponent(r.id))}">Continue on Deivox</a>
      ${appHandoff ? `<a href="deivox://track/${encodeURIComponent(r.id)}">Open in Deivox for Android</a>` : ''}`,
  });
}

async function artist(env, handle) {
  return env.DB.prepare(`SELECT id, handle, display_name, avatar FROM users u
    WHERE u.handle = ? AND u.public_profile = 1 AND ${publicArtist}`).bind(handle, now(env)).first();
}

export async function artistPage(env, handle) {
  const r = await artist(env, handle);
  if (!r) return missingArtist();
  const origin = publicOrigin(env), path = artistPath(r.handle), cover = r.avatar ? path + '/art' : '';
  const { results } = await env.DB.prepare(`SELECT t.id, t.title FROM tracks t JOIN users u ON u.id = t.user_id
    WHERE u.id = ? AND u.public_profile = 1 AND ${publicArtist} AND ${publicSong}
    ORDER BY t.live_at DESC LIMIT 100`).bind(r.id, now(env)).all();
  return page(`${r.display_name} on Deivox`, {
    head: preview({ canonical: origin + path, title: r.display_name, description: '@' + r.handle + ' on Deivox',
      image: cover ? origin + cover : '', type: 'profile' }),
    body: `${artwork(cover)}<h1>${esc(r.display_name)}</h1><p>@${esc(r.handle)}</p>
      <h2>Public songs</h2>${results.map(song => `<a href="${esc(origin + songPath(song.id))}">${esc(song.title)}</a>`).join('') || '<p>No public songs yet.</p>'}
      <a href="${esc(origin + '/u/' + encodeURIComponent(r.handle))}">Continue on Deivox</a>`,
  });
}

export async function publishArtist(request, env, on) {
  const user = await requireUser(request, env);
  if (on) await requireCommunityRules(request, env, 'editPublicProfile');
  const r = await env.DB.prepare(`UPDATE users AS u SET public_profile = ? WHERE id = ? ${on ? 'AND ' + publicArtist : ''}`)
    .bind(on ? 1 : 0, user.id, ...(on ? [now(env)] : [])).run();
  if (!r.meta.changes) fail(403, 'artist_link_unavailable');
  return json({ url: on ? publicOrigin(env) + artistPath(user.handle) : null });
}

function headIfNeeded(request, response) {
  if (request.method !== 'HEAD') return response;
  response.body?.cancel().catch(() => {});
  return new Response(null, { status: response.status, headers: response.headers });
}

export async function publicArtwork(request, env, id, profile = false) {
  const r = profile ? await artist(env, id) : await shared(env, id);
  const key = profile ? r?.avatar : r?.cover;
  if (!key) fail(404, 'no_image');
  const asset = await serveObject(request, env, key, 'no-store');
  if (!/^image\/(jpeg|png|webp)$/.test(asset.headers.get('content-type') || '')) {
    await asset.body?.cancel();
    fail(404, 'no_image');
  }
  asset.headers.set('x-content-type-options', 'nosniff');
  return headIfNeeded(request, asset);
}

/** GET /s/:id/audio */
export async function shareAudio(request, env, id) {
  const r = await shared(env, id);
  if (!r?.audio_key) fail(404, 'no_track');
  return headIfNeeded(request, await serveObject(request, env, r.audio_key, 'no-store'));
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
