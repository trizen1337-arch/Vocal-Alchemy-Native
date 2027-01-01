import * as ambassador from './ambassador.js';
import { artistPath, publicArtist, publicOrigin, publicSong, songPath } from './publicLinks.js';
// A song's public page: only for songs whose artist turned the link on. It
// has the cover, the name and a player, and nothing that needs an account.

import { fail, json, body, now, sha256 } from './util.js';
import { requireUser } from './auth.js';
import { serveObject, countPlay } from './tracks.js';
import { keyOf } from './media.js';
import { requireCommunityRules } from './communityRules.js';
import { trackView } from './views.js';
import { placeOf } from './stats.js';

export const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

async function shared(env, id) {
  const r = await env.DB.prepare(
    `SELECT t.*, u.display_name, u.handle, u.avatar, u.public_profile FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${publicArtist} AND ${publicSong}`,
  ).bind(id, now(env)).first();
  return r;
}

/** PUT or DELETE /v1/tracks/:id/share: the artist opens or closes the link. */
export async function setShared(request, env, id, on) {
  const user = await requireUser(request, env);
  await body(request);
  const visible = on ? "AND status = 'live' AND battle_only = 0 AND is_calibration = 0 AND audio_key IS NOT NULL" : '';
  const write = (mark = '') => env.DB.prepare(`UPDATE tracks SET shared = ? ${mark}
    WHERE id = ? AND user_id = ? AND kind = 'song' ${visible}`).bind(on ? 1 : 0, id, user.id).run();
  // Resolve races in publication order even when delivery finishes out of order.
  // A missing migration or failed marker must never block the artist's share.
  const r = on && ambassador.enabled(env, 'FIRST_COMMENT')
    ? await write(`, ambassador_first = CASE WHEN shared=0 AND NOT EXISTS
        (SELECT 1 FROM tracks previous WHERE previous.user_id=tracks.user_id AND previous.ambassador_first=1)
        THEN 1 ELSE ambassador_first END`).catch(() => write())
    : await write();
  if (!r.meta.changes) fail(404, 'no_track');
  if (on) await ambassador.deliver(env, user.id, id);
  return json({ track: await trackView(env, id, user.id) });
}

// The player of a song's page. Without it the browser's own stays. It says so once five seconds were really heard, as the app does.
// Songs are Ogg Opus. Safari before 18.4 knows Opus only in Apple's box, so there the website's own caf.js puts it in one.
const SCRIPT = `
const $=(s)=>document.querySelector(s),a=$('audio');
for(const i of document.querySelectorAll('img')){const no=()=>i.remove();if(i.complete&&!i.naturalWidth)no();else i.addEventListener('error',no)}
if(a){
const p=$('.player'),b=$('.play'),r=$('.seek'),now=$('.now'),end=$('.end'),say=$('.say'),lit=$('.lit'),long=+p.dataset.ms/1000;
const clock=(s)=>Math.floor(s/60)+':'+String(Math.floor(s%60)).padStart(2,'0'),all=()=>isFinite(a.duration)&&a.duration>0?a.duration:long;
let dragged=false,h=0,at=0,told=false,ready=!!a.canPlayType('audio/ogg; codecs=opus'),busy=false;
const draw=()=>{const t=dragged?+r.value/1000*all():a.currentTime,f=all()?Math.min(1,t/all()):0;now.textContent=clock(t);end.textContent=clock(all());lit.style.clipPath='inset(0 '+(100-f*100)+'% 0 0)';if(!dragged)r.value=f*1000;r.setAttribute('aria-valuetext',clock(t)+' of '+clock(all()))};
const look=()=>{const on=!a.paused&&!a.ended;b.classList.toggle('on',on);b.classList.toggle('wait',busy);b.setAttribute('aria-label',on?'Pause':'Play')};
const bad=()=>{busy=false;look();say.textContent="This song can't be played here right now. Try again, or open it in Deivox."};
const boxed=async()=>{const [{oggToCaf},got]=await Promise.all([import('/js/caf.js'),fetch(a.getAttribute('src'))]);if(!got.ok)throw 0;a.src=URL.createObjectURL(new Blob([oggToCaf(new Uint8Array(await got.arrayBuffer()))],{type:'audio/x-caf'}));ready=true};
b.onclick=async()=>{if(!a.paused)return a.pause();if(busy)return;say.textContent='';busy=true;look();try{if(!ready){await boxed();try{await a.play()}catch(e){if(e.name!=='NotAllowedError')throw e;say.textContent='Ready. Tap play once more.'}}else await a.play();busy=false;look()}catch(e){bad()}};
r.oninput=()=>{dragged=true;draw()};r.onchange=()=>{if(a.readyState>0)a.currentTime=+r.value/1000*all();dragged=false;draw()};
a.ontimeupdate=()=>{const d=a.currentTime-at;at=a.currentTime;if(d>0&&d<2)h+=d;if(h>=5&&!told){told=true;fetch(location.pathname+'/heard',{method:'POST'})}draw()};
a.onplay=a.onpause=a.onended=a.onplaying=look;a.onwaiting=()=>b.classList.add('wait');a.ondurationchange=draw;
a.controls=false;a.hidden=true;p.hidden=false;draw();
}`;
const SCRIPT_HASH = 'sha256-OLjc7LbmJTTOq1XD0qT96aJh4PDfaAXk/MMJMQV0pDo='; // of SCRIPT, for the browser; a test keeps the two together

const WORDMARK = '<svg viewBox="0 0 440 72" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="9" stroke-linecap="square" stroke-miterlimit="4" d="M9,9 H31 C52,9 63,20 63,36 C63,52 52,63 31,63 H9 Z M139,9 H94 V63 H139 M94,36 H130 M177,9 V63 M212,9 L237,63 L262,9 M301,9 H321 C336,9 344,20 344,36 C344,52 336,63 321,63 H301 C286,63 278,52 278,36 C278,20 286,9 301,9 Z M378,9 L430,63 M430,9 L378,63"/></svg>';
const NOTE = '<svg class="note" viewBox="0 0 24 24" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" d="M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0Zm11-2a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z"/></svg>';

export const page = (title, inside, status = 200) => new Response(`<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"><meta name="theme-color" content="#090c15">
<title>${esc(title)}</title><style>
@font-face{font-family:Onest;src:url(/fonts/onest.woff2) format('woff2');font-weight:100 900;font-display:swap}
:root{color-scheme:dark}*{box-sizing:border-box}[hidden]{display:none!important}
body{margin:0;min-height:100vh;min-height:100dvh;display:flex;flex-direction:column;align-items:center;background:#090c15 radial-gradient(90% 420px at 50% 0,#263052 0,#090c1500 100%) no-repeat;color:#e9edf8;font:16px/1.45 Onest,system-ui,sans-serif}
header{width:min(100% - 40px,420px);padding:calc(20px + env(safe-area-inset-top)) 0 18px}header a{display:inline-block;color:#e9edf8;padding:6px 0}header svg{display:block;height:15px;width:auto}
main{width:min(100% - 40px,420px);padding-bottom:calc(32px + env(safe-area-inset-bottom))}a{color:inherit;text-decoration:none}
.art{position:relative;display:grid;place-items:center;width:100%;aspect-ratio:1;border-radius:20px;overflow:hidden;background:linear-gradient(160deg,#4a3f8f,#1d5f7a);color:#ffffff59;box-shadow:0 18px 50px #0008}
.art img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}.note{width:30%}.art.round{width:132px;border-radius:50%;margin:8px auto 0}.art.small{width:52px;flex:none;border-radius:10px;box-shadow:none}
h1{font-size:25px;line-height:1.2;font-weight:700;margin:20px 0 6px;overflow-wrap:anywhere}h2{font-size:17px;margin:28px 0 6px}p{margin:0;color:#939db9;overflow-wrap:anywhere}
.by{display:inline-flex;align-items:center;gap:9px;max-width:100%;min-height:36px;font-weight:600}.by .art{width:28px;margin:0;border-radius:50%;box-shadow:none}.by small{font:inherit;font-weight:400;color:#939db9}
.e{display:inline-block;vertical-align:middle;font-size:11px;font-weight:700;line-height:18px;padding:0 6px;border-radius:5px;background:#263052;color:#939db9}
.player{display:grid;grid-template-columns:60px 1fr;gap:4px 14px;align-items:center;margin-top:16px;padding:14px;border-radius:18px;background:#101626}audio{width:100%;margin-top:18px}
.play{grid-row:span 2;width:60px;height:60px;border:0;border-radius:50%;background:#a496ff;color:#0b1020;display:grid;place-items:center;cursor:pointer}.play svg{width:26px;height:26px}.play .b,.play.on .a{display:none}.play.on .b{display:block}.play.wait{animation:w 1s ease-in-out infinite alternate}@keyframes w{to{opacity:.45}}
.wave{position:relative;height:40px}.wave svg{position:absolute;inset:0;width:100%;height:100%;fill:#38446b}.wave .lit{fill:#a496ff}.seek{position:absolute;inset:0;width:100%;height:100%;margin:0;opacity:0;cursor:pointer}
.wave:focus-within,.play:focus-visible,a:focus-visible{outline:2px solid #55d4e6;outline-offset:3px;border-radius:8px}.play:focus-visible{border-radius:50%}
.times{display:flex;justify-content:space-between;color:#939db9;font-size:13px;font-variant-numeric:tabular-nums}.say{color:#edbb5f;font-size:14px;margin-top:10px}.say:empty{display:none}
.go{display:block;text-align:center;font-weight:700;padding:15px;border-radius:14px;margin-top:12px;background:#263052;color:#e9edf8}.go.first{margin-top:16px;background:#a496ff;color:#0b1020}
.row{display:flex;align-items:center;gap:12px;padding:8px 0;min-height:68px}.row b{flex:1;min-width:0;overflow-wrap:anywhere;font-weight:600}.row span{color:#939db9;font-size:14px;font-variant-numeric:tabular-nums}.mid{text-align:center}
@media (prefers-reduced-motion:reduce){.play.wait{animation:none;opacity:.6}}
</style>${inside.head ?? ''}</head><body><header><a href="${esc(inside.home)}" aria-label="Deivox">${WORDMARK}</a></header><main>${inside.body}</main><script>${SCRIPT}</script></body></html>`, {
  status,
  headers: {
    'content-type': 'text/html; charset=utf-8',
    'cache-control': 'no-store',
    'content-security-policy': "default-src 'none'; img-src 'self'; media-src 'self' blob:; font-src 'self'; style-src 'unsafe-inline'; script-src 'self' '" + SCRIPT_HASH + "'; connect-src 'self'; base-uri 'none'; form-action " + (inside.quiet ? "'self'" : "'none'"),
    'x-content-type-options': 'nosniff',
    'referrer-policy': inside.quiet ? 'same-origin' : 'no-referrer',
    ...(inside.quiet && { 'x-robots-tag': 'noindex, nofollow' }),
  },
});

const clock = (ms) => `${Math.floor(ms / 60000)}:${String(Math.floor(ms / 1000) % 60).padStart(2, '0')}`;
/** The shape of the song, as the app draws it: one letter a bar, 0 to z. Without one, a quiet line that still shows where it is. */
function wave(peaks) {
  const all = /^[0-9a-z]{8,}$/.test(peaks || '') ? [...peaks].map((c) => parseInt(c, 36) / 35) : Array(48).fill(0.12), n = 56;
  const bars = Array.from({ length: n }, (_, i) => Math.max(...all.slice(Math.floor(i * all.length / n), Math.max(Math.floor(i * all.length / n) + 1, Math.floor((i + 1) * all.length / n)))));
  const drawn = bars.map((v, i) => { const h = Math.max(3, Math.round(v * 40)); return `<rect x="${i * 5}" y="${(40 - h) / 2}" width="3" height="${h}" rx="1.5"/>`; }).join('');
  return ['', ' class="lit"'].map((c) => `<svg${c} viewBox="0 0 ${n * 5 - 2} 40" preserveAspectRatio="none" aria-hidden="true">${drawn}</svg>`).join('');
}
/** The player, which SCRIPT brings to life. */
export const playerOf = (src, ms, peaks) => `<audio controls preload="none" src="${src}"></audio>
      <div class="player" data-ms="${Number(ms) || 0}" hidden>
        <button type="button" class="play" aria-label="Play"><svg class="a" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M7 4.5v15a1 1 0 0 0 1.5.86l12-7.5a1 1 0 0 0 0-1.72l-12-7.5A1 1 0 0 0 7 4.5Z"/></svg><svg class="b" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="5" y="4" width="5" height="16" rx="1.5"/><rect x="14" y="4" width="5" height="16" rx="1.5"/></svg></button>
        <div class="wave">${wave(peaks)}<input class="seek" type="range" min="0" max="1000" value="0" aria-label="Where in the song"></div>
        <div class="times"><span class="now">0:00</span><span class="end">${clock(Number(ms) || 0)}</span></div>
      </div><p class="say" role="status"></p>`;
/** One song in a list of them. */
export const songRow = (href, art, title, ms) => `<a class="row" href="${esc(href)}">${art}<b>${esc(title)}</b><span>${clock(Number(ms) || 0)}</span></a>`;
/** A picture over a note, so that one that doesn't come leaves something whole behind. The name beside it says what it is. */
const artwork = (path, look = '') => `<div class="art${look}">${NOTE}${path ? `<img src="${esc(path)}" alt="">` : ''}</div>`;
function preview({ canonical, title, description, image, type }) {
  return `<link rel="canonical" href="${esc(canonical)}"><meta property="og:url" content="${esc(canonical)}">
    <meta property="og:site_name" content="Deivox"><meta property="og:type" content="${type}"><meta property="og:title" content="${esc(title)}">
    <meta property="og:description" content="${esc(description)}"><meta name="twitter:card" content="${image ? 'summary_large_image' : 'summary'}">
    ${image ? `<meta property="og:image" content="${esc(image)}">` : ''}`;
}

const missing = (env, title, about) => page('Deivox', { home: publicOrigin(env), body: `<div class="mid">${artwork('', ' round')}<h1>${title}</h1><p>${about}</p></div>${more(publicOrigin(env))}` }, 404);
const missingSong = (env) => missing(env, 'This song isn’t shared', 'The link no longer has a public song.');
const missingArtist = (env) => missing(env, 'This artist profile isn’t public', 'Whoever it belongs to has closed the page, or never opened it.');
/** What a person without Deivox can do next. */
const more = (origin, to, text) => `${to ? `<a class="go first" href="${esc(origin + to)}">${text}</a>` : ''}<a class="go" href="${esc(origin + '/get')}">Get Deivox</a>`;

export async function sharePage(env, _url, id) {
  const r = await shared(env, id);
  if (!r) return missingSong(env);
  const origin = publicOrigin(env), path = songPath(r.id), cover = r.cover ? path + '/art' : '';
  const artist = `${artwork(r.public_profile && r.avatar ? artistPath(r.handle) + '/art' : '')}<span>${esc(r.display_name)} <small>@${esc(r.handle)}</small></span>`;
  const appHandoff = env.PUBLIC_ANDROID_APP_HANDOFF === true || env.PUBLIC_ANDROID_APP_HANDOFF === 'true';
  return page(`${r.title} by ${r.display_name}`, {
    head: preview({ canonical: origin + path, title: r.title, description: r.display_name + ' on Deivox',
      image: cover ? origin + cover : '', type: 'music.song' }),
    home: origin,
    body: `${artwork(cover)}<h1>${esc(r.title)}${r.explicit ? ' <span class="e" title="Explicit" aria-label="Explicit">E</span>' : ''}</h1>
      ${r.public_profile ? `<a class="by" href="${esc(origin + artistPath(r.handle))}">${artist}</a>` : `<div class="by">${artist}</div>`}
      ${playerOf(path + '/audio', r.duration_ms, r.peaks)}
      ${more(origin, '/track/' + encodeURIComponent(r.id), 'Continue on Deivox')}
      ${appHandoff ? `<a class="go" href="deivox://track/${encodeURIComponent(r.id)}">Open in Deivox for Android</a>` : ''}`,
  });
}

async function artist(env, handle) {
  return env.DB.prepare(`SELECT id, handle, display_name, avatar FROM users u
    WHERE u.handle = ? AND u.public_profile = 1 AND ${publicArtist}`).bind(handle, now(env)).first();
}

export async function artistPage(env, handle) {
  if (ambassador.enabled(env) && ambassador.named(handle) && await env.DB.prepare(
    "SELECT 1 FROM ambassador_identity WHERE id='system_barvis' AND NOT EXISTS(SELECT 1 FROM users WHERE handle='BARVIS')").first()) {
    return page('Official BARVIS on Deivox', { home: publicOrigin(env), head: '',
      body: '<h1>@BARVIS</h1><p>Verified Deivox system account</p><p>Studio help, tutorials and official announcements. BARVIS never asks for passwords or payments.</p>' });
  }
  const r = await artist(env, handle);
  if (!r) return missingArtist(env);
  const origin = publicOrigin(env), path = artistPath(r.handle), cover = r.avatar ? path + '/art' : '';
  const { results } = await env.DB.prepare(`SELECT t.id, t.title, t.cover, t.explicit, t.duration_ms FROM tracks t JOIN users u ON u.id = t.user_id
    WHERE u.id = ? AND u.public_profile = 1 AND ${publicArtist} AND ${publicSong}
    ORDER BY t.live_at DESC LIMIT 100`).bind(r.id, now(env)).all();
  return page(`${r.display_name} on Deivox`, {
    head: preview({ canonical: origin + path, title: r.display_name, description: '@' + r.handle + ' on Deivox',
      image: cover ? origin + cover : '', type: 'profile' }),
    home: origin,
    body: `<div class="mid">${artwork(cover, ' round')}<h1>${esc(r.display_name)}</h1><p>@${esc(r.handle)}</p></div>
      <h2>Public songs</h2>${results.map(song => `<a class="row" href="${esc(origin + songPath(song.id))}">${artwork(song.cover ? songPath(song.id) + '/art' : '', ' small')}<b>${esc(song.title)}${song.explicit ? ' <i class="e" aria-label="Explicit">E</i>' : ''}</b><span>${clock(song.duration_ms || 0)}</span></a>`).join('') || '<p>No public songs yet.</p>'}
      ${more(origin, '/u/' + encodeURIComponent(r.handle), 'Continue on Deivox')}`,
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
  const key = profile ? r?.avatar : r?.cover;  // the picture's id, as /i/ knows it
  if (!key) fail(404, 'no_image');
  const asset = await serveObject(request, env, keyOf(key), 'no-store');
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
