// Songs, battles, pictures, beats, people and crews, as they appear in the feed
// and in lists. The feed's cards run edge to edge.
import { html, useState, useEffect, useRef } from './vendor/preact.js';
import { moveWith } from './beat.js';
import { session, useSession, useStore, api, isPhoto, peopleOn, names, label, genreName, kindName, beatFacts, ago, left, count, compact, grouped, clock } from './core.js';
import { player, playVerse } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Face, Faces, Emblem, Name, Tag, FameTag, Cover, colorsOf, PlayDisc, Words, MoreMenu, Bar } from './look.js';
import { PlayRing, Scrubber, Answer, useReactions } from './pulse.js';
import { trackMenu, share, shareInChat, addToPlaylist, pushToHot, peopleOf } from './actions.js';

export const FEAT = '#3FC48F', BATTLE = '#F0474E', PHOTO = '#FF9A4D', SKY = '#45A6F5', PINK = '#EE6BB0', LILAC = '#9E8CFF', CYPHER = '#FF8A5B';
export const REACTIONS = [['fire', '🔥 Fire'], ['dope', '💎 Dope'], ['bars', '🎤 Bars'], ['goat', '🐐 GOAT'], ['smooth', '🧈 Smooth'], ['cold', '🧊 Cold']];
const emoji = (k) => (REACTIONS.find((r) => r[0] === k)?.[1] || '👏').split(' ')[0];
const PLAY_MARKS = [1e6, 5e5, 25e4, 1e5, 5e4, 25e3, 1e4, 5e3, 2500, 1000, 500, 100];

/** The strip over a card that says what kind it is by its colour. */
const Band = ({ color, name, children }) => html`<div class=${cx('band', name && 'named')} style=${color ? `background:linear-gradient(${color}57,transparent)` : undefined}>${name && html`<b class="kind">${name}</b>`}${children}</div>`;

/** A song or a photo, the size of the feed. [whole] is its own page, where nothing is cut short. */
export function SongCard({ track, from, whole }) {
  useSession();
  const t = session.now(track);
  const photo = isPhoto(t), many = (t.feats || []).length + (t.guests || []).length > 0;
  const who = () => (many ? peopleOf(t) : session.open(`/u/${t.artist.handle}`));
  const openIt = () => !whole && session.open(`/track/${t.id}`);
  return html`<article class="card song">
    <span class="tone" aria-hidden="true">${t.cover ? html`<img src=${t.cover} alt="" loading="lazy" decoding="async"/>` : html`<i style=${`background:linear-gradient(135deg,${colorsOf(t.id).map((c) => `#${c}`).join(',')})`}/>`}</span>
    <${Band} color=${photo ? PHOTO : many ? FEAT : null} name=${photo ? 'Photo' : many ? 'Collab' : null}>
      <button type="button" class="who" onClick=${who}>${many ? html`<${Faces} people=${peopleOn(t)} size=${42}/>` : html`<${Face} person=${t.artist} size=${44}/>`}
        <span class="grow">${many ? html`<span class="title cut">${[...peopleOn(t).map(label), ...(t.guests || [])].join(' · ')}</span>` : html`<${Name} person=${t.artist}/><span class="tiny" style=${t.artist.rookie ? 'color:var(--green)' : ''}>${t.artist.rookie ? 'New here' : `@${t.artist.handle}`}</span>`}</span></button>
      ${t.slot === 'boost' ? html`<${Tag} text="Boosted" color="var(--warn)" icon="Rocket"/>` : t.slot === 'push' ? html`<${Tag} text="Pushed" color=${PHOTO} icon="Fire"/>` : t.slot === 'crew' ? html`<${Tag} text="Crew push" color="var(--accent)" icon="Group"/>` : null}
    <//>
    ${photo ? html`<button type="button" class="photo" onClick=${openIt} aria-label="Open the photo"><img src=${t.cover} alt=${t.description || 'Photo'} loading="lazy"/></button>` : html`<${SongArt} t=${t} from=${from || [t]}/>`}
    <${SongFoot} t=${t} whole=${whole}/></article>`;
}
export const Explicit = () => html`<abbr class="explicit" title="Explicit">E</abbr>`;
function SongArt({ t, from }) {
  useStore(player);
  const here = player.current === t.id, on = here && player.playing, art = useRef(null);
  // The picture moves with the beat while it plays.
  useEffect(() => (on ? moveWith(art.current?.querySelector('.cover'), t) : undefined), [on, t.id, t.cover]);
  const mark = PLAY_MARKS.find((n) => (t.plays || 0) >= n);
  return html`<div class="art" ref=${art}><${Cover} big path=${t.cover} seed=${t.id} peaks=${t.peaks} label=${on ? `Pause ${t.title}` : `Play ${t.title}`} onClick=${() => player.song(t, from)}>
      ${t.audio && html`<${PlayRing} peaks=${t.peaks} played=${here ? player.progress : 0} playing=${on} busy=${here && player.loading}/>`}<//>
      ${t.rank != null && html`<a class="rankpill" href="/charts/songs"><${Icon} g="Chart" size=${12} color="var(--warn)"/>#${t.rank}</a>`}
      <span class="corner">${t.featured && html`<${FameTag} text="Featured" icon="Award"/>`}${mark && html`<b class="plays">${grouped(mark)} plays</b>`}</span></div>
    <div class="songbar"><h2 class="cut">${t.title}</h2>${t.explicit && html`<${Explicit}/>`}<span class="tiny num">${here && player.positionMs > 0 ? `${clock(player.positionMs)} / ${clock(t.durationMs)}` : clock(t.durationMs)}</span></div>
    <${Scrubber} played=${here ? player.progress : 0} lengthMs=${t.durationMs} onSeek=${here ? (f) => player.seek(f * player.durationMs) : null}/>`;
}
function SongFoot({ t, whole }) {
  const mine = session.isMe(t.artist), yours = t.yourReactions || [];
  const r = useReactions({ yours, all: REACTIONS, signedIn: session.signedIn, give: (k) => session.react(t, k) });
  const like = () => { if (session.signedIn && !t.youLiked) r.throwIt('like'); session.like(t); };
  const thrown = Object.entries(t.reactions || {}).filter((x) => x[1] > 0).sort((a, b) => b[1] - a[1]).slice(0, 3);
  const facts = [t.liveAt ? ago(t.liveAt) : null, isPhoto(t) ? null : count(t.plays || 0, 'play'), [...(t.sound || []), ...(t.writing || [])].map(kindName).join(', ') || (t.genre ? genreName(t.genre) : null), t.battleOnly ? 'Battle verse' : null].filter(Boolean).join('\u00a0 ·\u00a0 ');
  return html`<div class="foot">
    <div class="likes"><span class="reactor"><button type="button" class=${cx('like', t.youLiked && 'on', r.thrown.kind === 'like' && `sprung s${r.thrown.turn % 2}`)} aria-pressed=${!!t.youLiked} aria-label=${t.youLiked ? 'Liked' : 'Like'} ...${mine ? {} : r.hold} onClick=${like}><${Icon} g=${t.youLiked ? 'LikeFilled' : 'Like'} size=${20}/></button>${r.thrown.kind === 'like' && html`<${Answer} ...${r.thrown}/>`}${r.picker('like')}</span>
      <button type="button" class="title likers" aria-label=${count(t.likes || 0, 'like')} onClick=${() => session.open(`/likes/${t.id}`)}>${compact(t.likes || 0)}</button>
      ${thrown.map(([k, n]) => html`<span class=${cx('small bright', yours.includes(k) && 'mine')} key=${k}>${emoji(k)} ${n}</span>`)}${!mine && r.button}<span class="grow"/>${!whole && t.collabId && html`<${TextAction} text="Collaborate" onClick=${() => session.open(`/collab/${t.collabId}`)}/>`}<${MoreMenu} items=${trackMenu(t)} g="Dots" color="var(--dim)"/></div>
    <div class="about"><p class="small">${facts}</p>${t.description && html`<${Words} text=${t.description} lines=${whole ? 0 : 2}/>`}
      ${(t.beat || t.beatCredit) && html`<button type="button" class="beatpill" disabled=${!t.beat} onClick=${() => t.beat && session.open(`/beat/${t.beat.id}`)}><${Icon} g="Beat" size=${15} color="var(--on)"/><span class="cut">${t.beat ? t.beat.title + (t.beat.by ? ` by ${label(t.beat.by)}` : '') : `Beat: ${t.beatCredit}`}</span></button>`}</div>
    <div class="footbar"><${FootAction} g="Comment" text=${t.comments > 0 ? compact(t.comments) : 'Comment'} onClick=${() => !whole && session.open(`/track/${t.id}`)}/><${FootAction} g="Share" text="Share" onClick=${() => share(t)}/><span class="grow"/>
      ${!mine && session.signedIn && !isPhoto(t) && !t.battleOnly && html`<${IconButton} g="Rocket" label="Send it to Hot" onClick=${() => pushToHot(t)}/>`}${!isPhoto(t) && html`<${IconButton} g="AddToList" label="Add to a playlist" onClick=${() => addToPlaylist(t)}/>`}</div>
    ${mine && !isPhoto(t) && !t.battleOnly && html`<div class="yours"><${IconButton} g="Chart" label="Numbers" size=${46} back="var(--up)" color="var(--warn)" onClick=${() => session.open(`/numbers/${t.id}`)}/><${Push} text="Get feedback" look="quiet" className="grow h46" onClick=${() => session.open(`/get-feedback/${t.id}`)}/><${Push} text="Send to Hot" look="fame" icon="Fire" className="grow h46" onClick=${() => pushToHot(t)}/></div>`}</div>`;
}
const FootAction = ({ g, text, onClick }) => html`<button type="button" class="fa" onClick=${onClick}><${Icon} g=${g} size=${20}/>${text}</button>`;
export const Rank = ({ n }) => html`<b class=${cx('rank', n <= 3 && 'top')}>${n}</b>`;

/** The verse of a blind call nobody has answered: whoever sent it hears it, and nobody else. */
const shut = (t) => t.sealed && !t.audio;
const SEALED = "Nobody hears this one until it's answered";
const LockDisc = ({ size }) => html`<span class="disc" style=${`width:${size}px;height:${size}px;background:rgba(0,0,0,.55)`}><${Icon} g="Lock" size=${Math.round(size * 0.46)} color="#fff"/></span>`;
/** A song in a list: tap the cover to play it, the rest to open it. */
export function SongRow({ track, from, rank, about, trail }) {
  useSession(); useStore(player);
  const t = session.now(track), here = player.current === t.id;
  return html`<div class="row press" onClick=${(e) => { if (shut(t)) { e.preventDefault(); session.say(SEALED); } else if (!e.target.closest('button,a')) session.open(`/track/${t.id}`); }}>${rank != null && html`<${Rank} n=${rank}/>`}
    <${Cover} className="c54" path=${t.cover} seed=${t.id} peaks=${t.peaks} label=${`Play ${t.title}`} onClick=${() => (t.audio ? player.song(t, from || [t]) : !shut(t) && session.open(`/track/${t.id}`))}>${shut(t) ? html`<${LockDisc} size=${28}/>` : t.audio && html`<${PlayDisc} playing=${here && player.playing} size=${28}/>`}<//>
    <a class="grow plain" href=${`/track/${t.id}`}><span class="line"><span class="title cut" style=${here ? 'color:var(--accent)' : ''}>${isPhoto(t) ? t.description || 'Photo' : t.title}</span>${t.explicit && html`<${Explicit}/>`}</span><span class="small cut">${names(t)}</span>${about && html`<span class="tiny cut">${about}</span>`}</a>${t.collabId && html`<${IconButton} g="Handshake" label="Collaborate" color="var(--accent)" onClick=${() => session.open(`/collab/${t.collabId}`)}/>`}${trail}</div>`;
}
/** A song as a tile in a sideways row. */
export function SongTile({ track, from }) {
  useStore(player);
  const here = player.current === track.id;
  return html`<div class="stile"><${Cover} path=${track.cover} seed=${track.id} peaks=${track.peaks} label=${`Play ${track.title}`} onClick=${() => player.song(track, from)}><${PlayDisc} playing=${here && player.playing} size=${40} className="low"/><//>
    <a class="plain" href=${`/track/${track.id}`}><span class="title cut" style=${here ? 'color:var(--accent)' : ''}>${track.title}</span><span class="small cut">${names(track)}</span></a></div>`;
}

// Battles ---------------------------------------------------------------------

/** Two verses against each other: both covers side by side, each half plays its own. */
export function BattleCard({ battle, whole }) {
  useSession(); useStore(player);
  const b = session.bout(battle);
  const openIt = () => !whole && session.open(`/battle/${b.id}`);
  const l = b.by?.artist, r = b.to?.artist || b.calledOut;
  const Side = (p, won, right) => (p ? html`<a class=${cx('side', right && 'right')} href=${`/u/${p.handle}`}><${Face} person=${p} size=${42} plain=${!!b.winner} ring=${won ? 'var(--warn)' : null}/><${Name} person=${p}/></a>` : html`<span class=${cx('side', right && 'right')}>${right && html`<span class="title dim">You?</span>`}</span>`);
  return html`<article class="card battle">
    <${Band} color=${BATTLE} name=${b.status === 'done' ? 'Battle over' : b.status === 'open' ? (b.direct ? 'Call-out' : 'Open battle') : 'Battle'}>${Side(l, b.winner === 'by')}${Side(r, b.winner === 'to', true)}<//>
    <div class="versus"><${Verse} b=${b} side="by" whole=${whole}/><${Verse} b=${b} side="to" whole=${whole}/><span class="vs"><${Icon} g="Battle" size=${22}/></span></div>
    ${b.title && html`<h2 class="btitle" onClick=${openIt}>${b.title}</h2>`}
    <${VoteBar} b=${b}/>
    <div class="footbar">${b.status === 'open' && !whole ? html`<${FootAction} g="Battle" text="Check it out" onClick=${openIt}/>` : html`<${FootAction} g="Comment" text=${b.comments > 0 ? compact(b.comments) : 'Comment'} onClick=${openIt}/>`}<${FootAction} g="Share" text="Share" onClick=${() => shareInChat(`battle:${b.id}`)}/><span class="grow"/>
      <span class="small end">${b.status === 'voting' ? `${count(b.votes, 'vote')}\u00a0 ·\u00a0 ${left(b.votingEnds)} left` : b.status === 'open' ? `${left(b.answerBy)} to answer` : b.status === 'done' ? count(b.votes, 'vote') : ''}</span></div></article>`;
}
/** Whether whoever is looking may put a verse against it: the one called out, or anyone when it's open. */
export const canAnswer = (b) => b.status === 'open' && (session.isMe(b.calledOut) || (!b.direct && !b.yourSide));
export const answerIt = (b) => session.go(`/verse?answer=${b.id}&vs=${b.by?.artist?.handle || ''}`);
function Verse({ b, side, whole }) {
  const t = b[side];
  if (!t) return html`<div class="verse none"><${Icon} g="Mic" size=${30} color="var(--dim)"/><span class="small">${b.direct ? `Waiting for ${label(b.calledOut) || 'an answer'}` : 'Waiting for someone to step up'}</span>${!whole && canAnswer(b) && html`<${Push} small look="fame" text=${b.direct ? 'Answer it' : 'Respond'} onClick=${() => answerIt(b)}/>`}</div>`;
  const here = player.current === t.id, heard = b.heard?.[side] || 0, need = b.need?.[side] || 0;
  return html`<${Cover} className="verse" path=${t.cover} seed=${t.id} peaks=${t.peaks} label=${shut(t) ? `${t.title}, blind` : `Play ${t.title}`} onClick=${() => (!shut(t) ? playVerse(b, side) : whole ? session.say(SEALED) : session.open(`/battle/${b.id}`))}><span class="scrim deep"/>${shut(t) ? html`<${LockDisc} size=${56}/>` : html`<${PlayDisc} playing=${here && (player.playing || player.loading)} size=${56}/>`}
    <span class="vfoot"><span class="title cut">${t.title}</span>${shut(t) ? html`<span class="tiny">${b.status === 'open' ? 'Opens when answered' : 'Never opened'}</span>` : here ? html`<${Bar} value=${player.progress} height=${3} back="rgba(255,255,255,.3)"/>` : b.status === 'voting' && need > 0 && heard >= need && !b.yourSide && !b.yourVote ? html`<span class="tiny" style="color:var(--green)"><${Icon} g="Check" size=${13}/> Heard</span>` : html`<span class="tiny">${clock(t.durationMs)}</span>`}</span><//>`;
}
/** Voting: a thumb for either side once both were heard, and the split after that. */
function VoteBar({ b }) {
  if (b.status === 'open') return html`<p class="small votehint">${b.blind ? (b.yourSide === 'by' ? "Blind: nobody hears yours until it's answered." : session.isMe(b.calledOut) ? 'Your move. You hear theirs once yours is in.' : "Blind: both verses open once it's answered.") : b.yourSide === 'by' ? 'They hear yours, then answer on the same beat.' : session.isMe(b.calledOut) ? 'Your move: a verse on the same beat.' : b.direct ? `${label(b.calledOut) || 'They'} can answer with a verse on the same beat.` : 'Anyone can answer with a verse on the same beat.'}</p>`;
  const live = b.status === 'voting', n = b.need || {}, h = b.heard || {};
  const ready = n.by > 0 && n.to > 0 && h.by >= n.by && h.to >= n.to;
  const can = live && !b.yourSide && !b.yourVote;
  const vote = (side) => { if (!can) return; if (!session.signedIn) session.open('/account'); else if (!ready) session.say('Hear both verses first'); else session.call(async () => session.setBout((await api.post(`/v1/battles/${b.id}/vote`, { side })).battle)); };
  const Thumb = (side, color) => { const on = b.yourVote === side || b.winner === side; return html`<button type="button" class=${cx('thumb', on && 'on', can && ready && 'ready')} style=${`--c:${color}`} aria-label=${`Vote for ${label(b[side]?.artist)}`} onClick=${() => vote(side)}><${Icon} g=${on ? 'LikeFilled' : 'Like'} size=${23}/></button>`; };
  const share = b.byShare == null ? null : Math.round(b.byShare * 100);
  return html`<div class="votebar">${Thumb('by', 'var(--accent)')}<div class="grow">${share != null
    ? html`<div class="split"><b style="color:var(--accent)">${share}%</b>${b.winner === 'draw' && html`<span class="title">Draw</span>`}<b style="color:var(--warn)">${100 - share}%</b></div><${Bar} value=${share / 100} back="var(--warn)" height=${7}/>`
    : html`<p class=${ready && can ? 'title' : 'small'}>${b.yourSide ? 'The score shows when voting ends' : ready ? 'Who took it?' : live ? 'Hear both verses, then vote' : ''}</p>`}</div>${Thumb('to', 'var(--warn)')}</div>`;
}
/** A battle as one line. */
export function BattleRow({ battle: b, rank, trail }) {
  const both = [b.by?.artist, b.to?.artist || b.calledOut].filter(Boolean);
  return html`<a class="row plain press" href=${`/battle/${b.id}`}>${rank != null && html`<${Rank} n=${rank}/>`}<${Faces} people=${both} size=${42}/><span class="grow"><span class="title cut">${both.map(label).join(' vs ')}</span>
    <span class="small cut">${b.status === 'voting' ? `${count(b.votes, 'vote')}\u00a0 ·\u00a0 ${left(b.votingEnds)} left` : b.status === 'open' ? 'Waiting for an answer' : b.status === 'done' ? (b.winner === 'draw' ? 'Draw' : `${label((b.winner === 'by' ? b.by : b.to)?.artist) || 'Someone'} took it`) : 'Closed'}</span></span>${trail}</a>`;
}

// Smaller pieces of lists -----------------------------------------------------

/** A beat: its picture, tempo and kind, and a button that plays it. */
export function BeatRow({ beat: b, rank, href, trail }) {
  useStore(player);
  const here = player.current === `beat:${b.id}`;
  return html`<div class="beatrow"><a class="plain grow" href=${href || `/beat/${b.id}`}>${rank != null && html`<${Rank} n=${rank}/>`}<${Cover} className="c60" path=${b.cover} seed=${b.id} peaks=${b.peaks}/>
    <span class="grow"><span class="title cut" style=${here ? 'color:var(--accent)' : ''}>${b.title}</span><span class="small cut">${beatFacts(b) || clock(b.durationMs)}</span>${here ? html`<${Bar} value=${player.progress} height=${3}/>` : html`<span class="tiny cut">${[label(b.by), b.uses > 0 ? count(b.uses, 'song') : null].filter(Boolean).join('\u00a0 ·\u00a0 ')}</span>`}</span></a>${trail}
    <button type="button" class=${cx('beatplay', here && 'on')} aria-label=${here && player.playing ? `Pause ${b.title}` : `Play ${b.title}`} onClick=${() => player.beat(b)}><${Icon} g=${here && (player.playing || player.loading) ? 'Pause' : 'Play'} size=${20}/></button></div>`;
}
export function FollowButton({ person }) {
  useSession();
  const on = session.following(person) === true;
  return on ? html`<button type="button" class="push quiet small faded" onClick=${(e) => { e.preventDefault(); e.stopPropagation(); session.follow(person, false); }}><${Icon} g="Check" size=${14}/><span>Following</span></button>`
    : html`<${Push} text="Follow" small onClick=${(e) => { e.preventDefault(); e.stopPropagation(); session.follow(person, true); }}/>`;
}
/** Someone in a list, with a Follow button where it makes sense. */
export function PersonRow({ person, about, rank, follow = true, onClick, trail, wrap }) {
  useSession();
  return html`<div class="row press" onClick=${(e) => { if (!e.target.closest('button,a')) (onClick || (() => session.open(`/u/${person.handle}`)))(); }}>${rank != null && html`<${Rank} n=${rank}/>`}<${Face} person=${person} size=${48}/>
    <a class="grow plain" href=${`/u/${person.handle}`} onClick=${onClick && ((e) => { e.preventDefault(); e.stopPropagation(); onClick(); })}><${Name} person=${person}/><span class=${cx('small', !wrap && 'cut')}>${about || `@${person.handle}`}</span></a>${trail}
    ${follow && session.signedIn && !session.isMe(person) && session.following(person) !== undefined && html`<${FollowButton} person=${person}/>`}</div>`;
}
export const CrewRow = ({ crew: c, rank, trail }) => html`<a class="row plain press" href=${`/crew/${c.slug}`}>${rank != null && html`<${Rank} n=${rank}/>`}<${Emblem} picture=${c.picture} name=${c.name} hiring=${c.hiring}/><span class="grow"><span class="title cut">${c.name}</span><span class="small" style=${c.hiring ? 'color:#BE93FF' : ''}>${count(c.members, 'member')}${c.hiring ? '\u00a0 ·\u00a0 Hiring' : ''}</span></span>${trail}</a>`;
/** A playlist's square: its own picture, or its first four covers. */
export const PlaylistArt = ({ list: p, className }) => (p.cover || (p.covers || []).length < 4 ? html`<${Cover} className=${className} path=${p.cover || p.covers?.[0]} seed=${p.id}/>` : html`<span class=${cx('cover four', className)}>${p.covers.slice(0, 4).map((c, i) => html`<img key=${i} src=${c} alt="" loading="lazy"/>`)}</span>`);
export const PlaylistTile = ({ list: p }) => html`<a class="stile plain" href=${`/playlist/${p.id}`}><${PlaylistArt} list=${p}/><span class="title cut">${p.title}</span><span class="small cut">${label(p.by) || 'Deivox'}</span></a>`;
export const PlaylistRow = ({ list: p }) => html`<a class="row plain press" href=${`/playlist/${p.id}`}><${PlaylistArt} list=${p} className="c54"/><span class="grow"><span class="title cut">${p.title}</span><span class="small cut">${[label(p.by) || 'Deivox', count(p.songs, 'song'), p.open === false ? 'Only you' : null].filter(Boolean).join('\u00a0 ·\u00a0 ')}</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></a>`;
export const Crowns = ({ n }) => html`<span class="crowns"><${Icon} g="Crown" size=${16}/>${n}</span>`;
