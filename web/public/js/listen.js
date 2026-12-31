// Listening: everything for somebody who came to hear music. A front page that
// starts with their own station, a player that fills the screen with its queue,
// what they liked and played, ways to look around by sound and feel, and what
// Deivox goes by when it suggests something. The songs, playlists and pages are
// the same ones as everywhere; from each it is one tap to its artist, and from
// a beat to the studio.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, usePages, api, q, names, label, clock, ago, count, kindName, sendOut } from './core.js';
import { player } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, More, Section, Shelf, Chips, Empty, Ready, Cover, Face, Name, MoreMenu, MenuRow, SwitchRow, Panel, SheetBody, colorsOf, ask, act } from './look.js';
import { SongRow, SongTile, PersonRow, BeatRow, FollowButton } from './cards.js';
import { trackMenu, share, addToPlaylist } from './actions.js';
import { CuratorPicks } from './listened.js';

// What they are made of -------------------------------------------------------------

const keyOf = (facet, term) => `${facet}:${term}`;
const stationPath = (key) => `/station/${q(key)}`;
/** A round button that tunes in to a station, or pauses it. */
export function StationButton({ of, got, size = 56, from }) {
  useStore(player);
  const on = player.onAir && player.station?.key === of, busy = on && (player.playing || player.loading);
  return html`<button type="button" class="tune" style=${`--s:${size}px`} aria-label=${busy ? 'Pause the station' : 'Play the station'} onClick=${(e) => { e.preventDefault(); e.stopPropagation(); player.tuneTo(of, got, from); }}><${Icon} g=${busy ? 'Pause' : 'Play'} size=${Math.round(size * 0.42)} color="var(--ink)"/></button>`;
}
/** A station as a tile. Its colours come from its name, so each keeps its own. */
function StationTile({ s, by }) {
  useStore(player);
  const [a, b] = colorsOf(s.key), on = player.onAir && player.station?.key === s.key;
  return html`<a class=${cx('lmtile', on && 'on')} href=${stationPath(s.key)} style=${`--a:#${a};--b:#${b}`}>${s.cover && html`<img src=${s.cover} alt="" loading="lazy"/>`}<span class="title two">${s.name}</span><span class="tiny two">${s.about || (by === 'team' ? 'Picked by the team' : count(s.songs, 'song'))}</span>
    <button type="button" class="lmplay" aria-label=${on && player.playing ? `Pause ${s.name}` : `Play ${s.name}`} onClick=${(e) => { e.preventDefault(); e.stopPropagation(); player.tuneTo(s.key); }}><${Icon} g=${on && (player.playing || player.loading) ? 'Pause' : 'Play'} size=${18}/></button></a>`;
}
/** Songs in a sideways row, each with why it is there. */
const Row = ({ line, why = {} }) => html`<${Shelf}>${line.map((t) => html`<div class="lmsong" key=${t.id}><${SongTile} track=${t} from=${line}/>${why[t.id] && html`<span class="tiny two why">${why[t.id].text}</span>`}</div>`)}<//>`;

// The front page ---------------------------------------------------------------------

export function ListenPage() {
  useSession();
  const load = useLoad('listen', () => api.get('/v1/listen'));
  return html`<${Page} title="Listen" actions=${html`<${IconButton} g="Heart" label="Songs you like" onClick=${() => session.open('/liked')}/><${IconButton} g="Clock" label="What you played" onClick=${() => session.open('/history')}/><${IconButton} g="Settings" label="Your listening" onClick=${() => session.open('/listening')}/>`}>
    <${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${(d) => {
      const [top, ...groups] = d.stations, artists = d.artists;
      return html`${top && html`<div class="lmgrid">${top.stations.map((s) => html`<${StationTile} key=${s.key} s=${s}/>`)}<${RadioTile}/></div>`}
        ${d.you.line.length > 0 ? html`<${Section} text=${d.personal ? 'For you' : 'A bit of everything'} action="Play all" onAction=${() => player.song(d.you.line[0], d.you.line)}/><${Row} ...${d.you}/>` : html`<${Empty} g="Headphones" title="Nothing to hear yet" body="As soon as somebody posts a song, it can be heard here."/>`}
        ${d.newest?.length > 0 && html`<${Section} text="New from artists you follow or like"/><${Row} line=${d.newest}/>`}
        ${d.again.length > 0 && html`<${Section} text="Played lately" action="All" onAction=${() => session.open('/history')}/><${Row} line=${d.again}/>`}
        ${d.because && html`<${Section} text=${`Because you like ${d.because.track.title}`} action="Station" onAction=${() => session.open(stationPath(`song:${d.because.track.id}`))}/><${Row} ...${d.because}/>`}
        ${d.fresh.length > 0 && html`<${Section} text="Waiting for their first listeners"/><${Row} line=${d.fresh}/>`}
        ${artists.length > 0 && html`<${Section} text="Artists that fit"/><${Artists} list=${artists}/>`}
        ${groups.map((g) => html`<${Section} key=${g.id} text=${g.name} action=${['mood', 'sound', 'voice', 'moment'].includes(g.id) ? 'Look around' : null} onAction=${() => session.open(`/explore?in=${g.id}`)}/><${Shelf}>${g.stations.slice(0, 16).map((s) => html`<${StationTile} key=${s.key} s=${s} by=${g.by}/>`)}<//>`)}
        <${Section} text="Yours"/><${MenuRow} g="Heart" text="Songs you like" arrow href="/liked"/><${MenuRow} g="List" text="Playlists" arrow href="/playlists"/><${MenuRow} g="Clock" text="What you played" arrow href="/history"/>
        <${Section} text="Make something"/><${MenuRow} g="Beat" text="Beats that go with your songs" arrow href="/beats-like"/><${MenuRow} g="Mic" text="Open the studio" arrow href="/studio"/><div class="tail"/>`;
    }}<//><//><//>`;
}
function RadioTile() {
  useStore(player);
  const on = player.onAir && !player.station, busy = on && (player.playing || player.loading);
  const tune = (e) => { e.preventDefault(); e.stopPropagation(); if (on) player.toggle(); else act(async () => { const r = await api.get('/v1/radio'); if (!r.line.length) session.say('Nothing on yet'); else player.tuneIn(r.line, null, r.why); }); };
  return html`<a class=${cx('lmtile radio', on && 'on')} href="/radio"><span class="title two">Deivox Radio</span><span class="tiny two">The same line for everyone, live</span><button type="button" class="lmplay" aria-label=${busy ? 'Pause the radio' : 'Play the radio'} onClick=${tune}><${Icon} g=${busy ? 'Pause' : 'Play'} size=${18}/></button></a>`;
}
const Artists = ({ list }) => html`<${Shelf}>${list.map(({ person: p, why }) => html`<div class="atile" key=${p.id}><${Face} person=${p} size=${p.member ? 76 : 96} onClick=${() => session.open(`/u/${p.handle}`)}/><${Name} person=${p}/>${why.length > 0 && html`<span class="tiny two mid">${why.map(kindName).join(', ')}</span>`}${!session.isMe(p) && html`<${FollowButton} person=${p}/>`}</div>`)}<//>`;
/** On Discover, over everything else: the way in. */
export const ListenLead = () => html`<a class="lmlead press" href="/listen"><span class="lmspot"><${Icon} g="Headphones" size=${26}/></span><span class="grow"><span class="title t16">Listen</span><span class="small two">Your station, moods, sounds and new artists</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></a>`;

// A station ----------------------------------------------------------------------------

export function StationPage({ id }) {
  useSession(); useStore(player);
  const load = useLoad(`station-${id}`, () => api.get(`/v1/radio/station?key=${q(id)}`)), on = player.onAir && player.station?.key === id, facet = id.slice(0, id.indexOf(':'));
  return html`<${Page} title="Station" actions=${html`<${IconButton} g="Share" label="Share" onClick=${() => act(() => share_(load.value?.station.name, stationPath(id)))}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${(r) => {
    // While it is on, what is shown is what is really coming.
    const line = on ? player.queue.slice(Math.max(0, player.at)) : r.line, why = on ? player.why : r.why, now = on && player.track ? player.track : line[0], [a, b] = colorsOf(id);
    if (!now) return html`<${Empty} g="Radio" title="Nothing on yet" body="There isn't enough music for this one."/>`;
    return html`<div class="station lmhead" style=${`--a:#${a};--b:#${b}`}><h2 class="h1 mid">${r.station.name}</h2><p class="small mid">${r.station.about}</p>
        <div class="knobs"><${StationButton} of=${id} got=${r} size=${72}/>${on && html`<${IconButton} g="Next" label="Next" size=${50} onClick=${() => player.skip(1)}/>`}</div></div>
      <p class="tiny mid wide">${r.station.by === 'team' ? 'Put together by people on the Deivox team.' : 'Put together by what the songs are like. Plays, likes and boosts don’t count.'} Free, no ads, and you can skip as much as you like.</p>
      ${['sound', 'mood', 'moment', 'voice'].includes(facet) && html`<div class="lmways"><${Wants} of=${id}/><${TextAction} text="All its songs" onClick=${() => session.open(`/explore/${q(id)}`)}/></div>`}
      <${Section} text=${on ? 'Coming up' : 'It starts with'}/>${line.filter((t) => !on || t.id !== now.id).slice(0, 24).map((t) => html`<${LineRow} key=${t.id} t=${t} why=${why[t.id]} onClick=${() => (on ? player.jump(t.id) : player.tuneTo(id, r, t))}/>`)}<div class="tail"/>`;
  }}<//><//><//>`;
}
const share_ = (name, path) => sendOut(`${name} on Deivox`, location.origin + path);
/** A song in a line that plays by itself: tapped, it plays. Why it is there stands under it. */
function LineRow({ t, why, onClick, trail }) {
  useStore(player);
  const here = player.current === t.id;
  return html`<div class="row press" role="button" tabindex="0" aria-label=${`Play ${t.title}`} onKeyDown=${(e) => { if ((e.key === 'Enter' || e.key === ' ') && e.target === e.currentTarget) { e.preventDefault(); onClick(); } }} onClick=${(e) => { if (!e.target.closest('button,a')) onClick(); }}><${Cover} className="c50" path=${t.cover} seed=${t.id} peaks=${t.peaks}/>
    <span class="grow"><span class="title cut" style=${here ? 'color:var(--accent)' : ''}>${t.title}</span><a class="small cut" href=${`/u/${t.artist.handle}`}>${names(t)}</a>${why && html`<span class=${cx('tiny cut', why.kind === 'team' && 'gold')}>${why.text}</span>`}</span><span class="small num">${clock(t.durationMs)}</span>${trail || html`<${MoreMenu} items=${trackMenu(t)} g="Dots" color="var(--dim)" size=${40}/>`}</div>`;
}

// The player, with everything it can do ------------------------------------------------------

export function PlayingPage() {
  useSession(); useStore(player);
  const t = player.track, a = player.about, [show, setShow] = useState(0);
  if (!a) return html`<${Page} title="Now playing" close><${Scroll}><${Empty} g="Headphones" title="Nothing is playing" body="Pick a station or a song, and it plays on while you look around." action="Listen" onAction=${() => session.swap('/listen')}/><//><//>`;
  const now = t?.artist?.id ? session.now(t) : null, busy = player.playing || player.loading, why = t && player.why[t.id], next = player.next, mine = now && session.isMe(now.artist);
  const from = player.onAir ? player.station?.name || 'Deivox Radio' : null;
  return html`<${Page} title="Now playing" subtitle=${from} close actions=${now && html`<${IconButton} g="Share" label="Share" onClick=${() => share(now)}/><${MoreMenu} items=${trackMenu(now)} g="Dots"/>`}><${Scroll}><div class="lmplayer">
    <div class="lmnow"><${Cover} big className="lmcover" path=${a.cover} seed=${(player.current || '').split(':').pop()} peaks=${t?.peaks}/>
      <div class="lmwho"><span class="grow">${now ? html`<a class="h1 two" href=${`/track/${now.id}`}>${a.title}</a><a class="dim cut" href=${`/u/${now.artist.handle}`}>${a.artist}</a>` : html`<span class="h1 two">${a.title}</span><span class="dim cut">${a.artist}</span>`}${why && html`<span class=${cx('small two', why.kind === 'team' && 'gold')}>${why.text}</span>`}</span>
        ${now && !mine && html`<${IconButton} g=${now.youLiked ? 'LikeFilled' : 'Like'} label=${now.youLiked ? 'Take the like back' : 'Like'} color=${now.youLiked ? 'var(--accent)' : 'var(--text)'} size=${48} onClick=${() => session.like(now)}/>`}${now && html`<${IconButton} g="AddToList" label="Add to a playlist" size=${48} onClick=${() => addToPlaylist(now)}/>`}</div>
      <${Seek}/>
      <div class="lmknobs"><${IconButton} g="Shuffle" label=${player.shuffle ? 'Shuffle is on' : 'Shuffle'} color=${player.shuffle ? 'var(--accent)' : 'var(--dim)'} disabled=${player.onAir || !t} onClick=${() => player.setShuffle(!player.shuffle)}/>
        <${IconButton} g="Previous" label="Previous" size=${54} disabled=${!t} onClick=${() => { if (player.positionMs > 4000 || !player.skip(-1)) player.seek(0); }}/>
        <button type="button" class="lmbig" aria-label=${busy ? 'Pause' : 'Play'} onClick=${player.toggle}><${Icon} g=${busy ? 'Pause' : 'Play'} size=${32}/></button>
        <${IconButton} g="Next" label="Next" size=${54} disabled=${!player.hasNext} onClick=${() => player.skip(1)}/>
        <${IconButton} g=${player.repeat === 'one' ? 'RepeatOne' : 'Repeat'} label=${{ off: 'Repeat', all: 'Repeating the list', one: 'Repeating this song' }[player.repeat]} color=${player.repeat === 'off' ? 'var(--dim)' : 'var(--accent)'} disabled=${!t} onClick=${() => player.setRepeat()}/></div>
      ${now && html`<div class="lmways"><a class="chip" href=${stationPath(`song:${now.id}`)}><${Icon} g="Radio" size=${15}/>Station from this</a><a class="chip" href=${`/track/${now.id}`}><${Icon} g="Comment" size=${15}/>Song and comments</a>${now.beat && html`<a class="chip" href=${`/beat/${now.beat.id}`}><${Icon} g="Mic" size=${15}/>Rap on this beat</a>`}</div>`}</div>
    ${t && html`<div class="lmqueue"><${Chips} options=${['Up next', 'Goes with it']} selected=${show} onSelect=${setShow}/>
      ${show === 0 ? html`${next.length > 0 ? next.map((x, i) => html`<${LineRow} key=${x.id} t=${x} why=${player.why[x.id]} onClick=${() => player.jump(x.id)} trail=${html`<${MoreMenu} items=${[...(i > 0 ? [['Play it next', () => player.move(x.id, -999)], ['Move up', () => player.move(x.id, -1)]] : []), ...(i < next.length - 1 ? [['Move down', () => player.move(x.id, 1)]] : []), ['Take it out', () => player.drop(x.id)], ['Open the song', () => session.open(`/track/${x.id}`)]]} g="Dots" color="var(--dim)" size=${40}/>`}/>`) : html`<p class="small pad gapten">${player.goOn && now ? 'After this one, songs like it.' : 'This is the last one.'}</p>`}
        ${next.length > 1 && html`<div class="pad"><${TextAction} text="Clear what's next" color="var(--dim)" onClick=${player.clearNext}/></div>`}
        <${SwitchRow} text="Keep playing" about="When a list is over, songs like the last one follow" on=${player.goOn} onChange=${player.setGoOn}/>` : now ? html`<${Related} id=${now.id}/>` : null}</div>`}</div><//><//>`;
}
/** Where in the song: a slider, so that it works with keys and with a screen reader too. */
function Seek() {
  useStore(player);
  const [at, set] = useState(null), ms = at ?? player.positionMs, all = player.durationMs || 1;
  const go = (v) => { set(null); player.seek(v); };
  return html`<div class="lmseek"><input type="range" min="0" max=${Math.round(all)} step="1000" value=${Math.min(ms, all)} aria-label="Where in the song" aria-valuetext=${`${clock(ms)} of ${clock(all)}`} style=${`--at:${Math.min(100, (ms / all) * 100)}%`} onInput=${(e) => set(Number(e.target.value))} onChange=${(e) => go(Number(e.target.value))}/><span class="tiny num">${clock(ms)}</span><span class="tiny num">${clock(all)}</span></div>`;
}
/** Keys while listening: space, the arrows with shift, and on the player's own page a letter each. Nowhere else, so that nothing typed is taken for one. */
export function listenKeys(e) {
  if (!player.about || e.defaultPrevented || e.ctrlKey || e.metaKey || e.altKey || session.sheet) return;
  const here = session.path.split(/[/?]/)[1];
  if (!['listen', 'playing', 'station', 'radio', 'explore', 'liked', 'history', 'playlist'].includes(here)) return;
  const at = e.target;
  if (at.closest?.('input,textarea,select,[contenteditable],[role=menu]') && !(at.type === 'range' && e.key === ' ')) return;
  if (e.key === ' ' && at.closest?.('button,a,[role=button],[role=switch],[role=radio]')) return;
  const own = here === 'playing', does = { ' ': player.toggle, ...(e.shiftKey && { ArrowRight: () => player.skip(1), ArrowLeft: () => player.skip(-1) }),
    ...(own && !e.shiftKey && { ArrowRight: () => player.seek(player.positionMs + 10_000), ArrowLeft: () => player.seek(player.positionMs - 10_000), s: () => !player.onAir && player.setShuffle(!player.shuffle), r: () => player.setRepeat(), l: () => player.track?.artist?.id && !session.isMe(player.track.artist) && session.like(player.track) }) }[e.key];
  if (!does || (at.type === 'range' && e.key.startsWith('Arrow'))) return;
  e.preventDefault(); does();
}

// What goes with a song -----------------------------------------------------------------------

export function Related({ id }) {
  const load = useLoad(`related-${id}`, () => api.get(`/v1/tracks/${id}/related`));
  return html`<${Ready} load=${load} rows=${3}>${(r) => (r.line.length ? html`${r.line.map((t) => html`<${SongRow} key=${t.id} track=${t} from=${r.line} about=${r.why[t.id]?.text}/>`)}${r.artists.length > 0 && html`<${Section} text="Artists that fit"/><${Artists} list=${r.artists}/>`}` : html`<p class="small pad gapten">${r.known ? 'Nothing here is like it yet.' : 'Not enough is known about this song. Its artist can say how it sounds and feels under “Edit”.'}</p>`)}<//>`;
}
/** On a song's page: what it is like and who says so, and what goes with it. */
export function MusicCard({ t }) {
  const load = useLoad(`music-${t.id}`, async () => (await api.get(`/v1/tracks/${t.id}/music`)).music), m = load.value, [all, setAll] = useState(false);
  if (!m) return null;
  const say = (w, yes) => act(async () => load.set((await api.put(`/v1/tracks/${t.id}/music/says`, { facet: w.facet, term: w.term, yes })).music));
  const set = (facet, is, not) => act(async () => load.set((await api.put(`/v1/tracks/${t.id}/music`, { as: 'curator', is: { [facet]: is }, not: { [facet]: not } })).music)), of = (f) => m.decided?.[f] || { is: [], not: [] };
  const words = m.words.filter((w) => w.facet !== 'structure'), votes = ['sound', 'mood', 'voice', 'instrument', 'rhythm', 'production', 'moment'];
  return html`<div class="gap"><${Panel}><button type="button" class="line wide" aria-expanded=${all} onClick=${() => setAll(!all)}><${Icon} g="Music" size=${18} color="var(--dim)"/><span class="title grow">What it's like</span><${Icon} g=${all ? 'Up' : 'Down'} size=${18} color="var(--dim)"/></button>
      ${m.notes.length > 0 ? html`<p class="small bright">${m.notes.join('. ')}.</p>` : html`<p class="small">${m.yours ? 'Say how it sounds and feels, and people who like that will find it.' : 'Nobody has said yet how it sounds.'}</p>`}
      ${!all && words.length > 0 && html`<div class="lmwords">${words.slice(0, 8).map((w) => html`<a class="chip" key=${keyOf(w.facet, w.term)} href=${`/explore/${q(keyOf(w.facet, w.term))}`}>${w.name}</a>`)}</div>`}
      ${all && html`<div class="lmsaid">${words.map((w) => { const you = m.youSaid.find((x) => x.facet === w.facet && x.term === w.term); return html`<div class="line" key=${keyOf(w.facet, w.term)}><a class="grow plain" href=${`/explore/${q(keyOf(w.facet, w.term))}`}><span class="title t14">${w.name}</span><span class="tiny">${w.sources.map((s) => SAID[s.source]).join(', ')}</span></a>
          ${m.canSay && votes.includes(w.facet) && [[true, 'Fits'], [false, "Doesn't"]].map(([yes, name]) => html`<button type="button" key=${name} class=${cx('chip', you?.yes === yes && 'on')} aria-pressed=${you?.yes === yes} onClick=${() => say(w, you?.yes === yes ? null : yes)}>${name}</button>`)}
          ${m.decided && html`<button type="button" class="chip" onClick=${() => set(w.facet, of(w.facet).is.filter((x) => x !== w.term), [...of(w.facet).not, w.term])}>Take it off</button>`}</div>`; })}
        ${m.numbers.filter((n) => NUMBER[n.facet]).map((n) => html`<div class="line" key=${n.facet}><span class="grow"><span class="title t14">${NUMBER[n.facet](n.value)}</span><span class="tiny">${n.sources.map((s) => SAID[s.source]).join(', ')}</span></span></div>`)}${m.decided && html`<${CuratorPicks} decided=${m.decided} set=${set}/>`}</div>`}
      <div class="lmways"><a class="chip" href=${stationPath(`song:${t.id}`)}><${Icon} g="Radio" size=${15}/>Station from this</a>${m.yours && html`<a class="chip" href=${`/edit/${t.id}`}><${Icon} g="Edit" size=${15}/>Say more about it</a>`}</div><//></div>
    <${GoesWith} id=${t.id}/>`;
}
/** The same in one row, where the page has more to show. */
function GoesWith({ id }) {
  const load = useLoad(`related-${id}`, () => api.get(`/v1/tracks/${id}/related`)), r = load.value;
  return r?.line.length ? html`<${Section} text="Goes with it"/><${Row} ...${r}/>` : null;
}
const SAID = { artist: 'Said by the artist', barvis: "Barvis's guess", curator: 'Set by the team', audience: 'Listeners agree', measured: 'Measured', generated: 'From its recipe' };
const ENERGY = ['', 'Very calm', 'Calm', 'Steady', 'Lively', 'Full of energy'];
const NUMBER = { bpm: (v) => `${Math.round(v)} BPM`, key: (v) => v, meter: (v) => `Counted in ${v}`, energy: (v) => ENERGY[v] };

// Looking around ---------------------------------------------------------------------------------

export function ExplorePage({ params }) {
  const load = useLoad('explore', () => api.get('/v1/explore')), [on, setOn] = useState(params.get('in') || 'sound'), [text, setText] = useState('');
  return html`<${Page} title="Look around"><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${({ lists }) => {
    if (!lists.length) return html`<${Empty} g="Search" title="Nothing to look through yet" body="Once songs say how they sound and feel, they are sorted here."/>`;
    const i = Math.max(0, lists.findIndex((l) => l.facet === on)), l = lists[i], typed = text.trim().toLowerCase(), all = l.words.filter((w) => !typed || w.name.toLowerCase().includes(typed)), groups = [...new Set(all.map((w) => w.group))];
    return html`<${Chips} options=${lists.map((x) => SHORT[x.facet])} selected=${i} onSelect=${(n) => setOn(lists[n].facet)}/>
      ${l.words.length > 14 && html`<div class="pad"><label class="input"><${Icon} g="Search" size=${18} color="var(--dim)"/><input type="text" value=${text} placeholder="Find one" aria-label="Find one" onInput=${(e) => setText(e.target.value)}/></label></div>`}
      ${groups.map((g) => html`${groups.length > 1 && html`<${Section} text=${g ? kindName(g) : 'More'}/>`}<div class="lmwords pad">${all.filter((w) => w.group === g).map((w) => html`<a class="chip" key=${w.term} href=${`/explore/${q(keyOf(l.facet, w.term))}`}>${w.name}<span class="tiny">${w.songs}</span></a>`)}</div>`)}<div class="tail"/>`;
  }}<//><//><//>`;
}
const SHORT = { sound: 'Sound', writing: 'Writing', mood: 'Feel', moment: 'Moment', voice: 'Voice', instrument: 'Instruments', production: 'Production', rhythm: 'Rhythm', structure: 'Build', language: 'Language' };
export function WordPage({ id }) {
  const i = id.indexOf(':'), facet = id.slice(0, i), term = id.slice(i + 1), [by, setBy] = useState(0), at = `/v1/explore?facet=${q(facet)}&term=${q(term)}`;
  const load = useLoad(`word-${id}`, () => api.get(at)), fresh = usePages(by ? `word-new-${id}` : null, async (from) => { const r = await api.get(`${at}&sort=new${from ? `&before=${from}` : ''}`); return [r.tracks, r.next]; });
  const Words = ({ name, list }) => list.length > 0 && html`<div class="line pad lmnear"><span class="small">${name}</span><div class="chips">${list.map((w) => html`<a class="chip" key=${w.term} href=${`/explore/${q(keyOf(w.facet, w.term))}`}>${w.name}</a>`)}</div></div>`;
  return html`<${Page} title=${load.value?.word.name || 'Look around'} subtitle=${load.value && count(load.value.word.songs, 'song')}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(r) => html`
    <div class="lmways">${r.station && html`<${Push} text="Play the station" icon="Radio" small onClick=${() => player.tuneTo(r.station)}/>`}<${Wants} of=${keyOf(r.word.facet, r.word.term)}/></div>
    <${Words} name="Part of" list=${r.group}/><${Words} name="In it" list=${r.under}/><${Words} name="Next to it" list=${r.near}/>
    <${Chips} options=${['A mix', 'Newest']} selected=${by} onSelect=${setBy}/>
    ${by === 0 ? (r.tracks.length ? r.tracks.map((t) => html`<${SongRow} key=${t.id} track=${t} from=${r.tracks}/>`) : html`<${Empty} g="Music" title="No songs yet" body="Nobody has posted one like this so far."/>`) : html`<${Ready} load=${fresh}>${(l) => html`${l.map((t) => html`<${SongRow} key=${t.id} track=${t} from=${l} about=${ago(t.liveAt)}/>`)}<${More} pages=${fresh}/>`}<//>`}<div class="tail"/>`}<//><//><//>`;
}

// What is theirs ----------------------------------------------------------------------------------

export function LikedPage() {
  const list = usePages('liked', async (from) => { const r = await api.get(`/v1/listen/liked${from ? `?before=${from}` : ''}`); return [r.tracks, r.next]; });
  return html`<${Page} title="Songs you like" actions=${list.items?.length > 0 && html`<${IconButton} g="Shuffle" label="Play them mixed" onClick=${() => { player.setShuffle(true); player.song(list.items[Math.floor(Math.random() * list.items.length)], list.items); }}/>`}><${Scroll} again=${list.again} busy=${list.busy}><${Ready} load=${list}>${(l) => (l.length ? html`${l.map((t) => html`<${SongRow} key=${t.id} track=${t} from=${l}/>`)}<${More} pages=${list}/><div class="tail"/>` : html`<${Empty} g="Heart" title="No likes yet" body="Like a song and you find it again here."/>`)}<//><//><//>`;
}
export function HistoryPage() {
  const list = usePages('history', async (from) => { const r = await api.get(`/v1/listen/history${from ? `?before=${from}` : ''}`); return [r.plays, r.next]; });
  const clear = () => ask('Clear what you played?', "The list starts over. Artists keep their play counts, which never say who it was.", 'Clear it', () => act(async () => { await api.delete('/v1/listen/history'); session.kept.delete('listen'); list.again(); }));
  return html`<${Page} title="What you played" subtitle="Only you can see this" actions=${list.items?.length > 0 && html`<${IconButton} g="Trash" label="Clear the list" onClick=${clear}/>`}><${Scroll} again=${list.again} busy=${list.busy}><${Ready} load=${list}>${(l) => (l.length ? html`${l.map((p) => html`<${SongRow} key=${p.track.id} track=${p.track} from=${l.map((x) => x.track)} about=${ago(p.at)}/>`)}<${More} pages=${list}/><div class="tail"/>` : html`<${Empty} g="Clock" title="Nothing here yet" body="Songs you hear show up here."/>`)}<//><//><//>`;
}

/** More or less of something, as three buttons in one. */
export function Wants({ of, name }) {
  const load = useLoad('listening', () => api.get('/v1/listen/settings')), v = load.value;
  if (!v || v.fixed) return null;
  const now = v.more.some((x) => x.key === of) ? 'more' : v.less.some((x) => x.key === of) ? 'less' : null;
  const set = (says) => act(async () => { load.set(await api.put('/v1/listen/settings', { want: of, says: now === says ? null : says })); session.kept.delete('listen'); });
  return html`<span class="lmwants">${[['more', 'More of this'], ['less', 'Less of this']].map(([k, text]) => html`<button type="button" key=${k} class=${cx('chip', now === k && 'on')} aria-pressed=${now === k} aria-label=${name ? `${text}: ${name}` : undefined} onClick=${() => set(k)}>${text}</button>`)}</span>`;
}
export function ListeningPage() {
  const load = useLoad('listening', () => api.get('/v1/listen/settings'));
  const put = (body) => act(async () => { load.set(await api.put('/v1/listen/settings', body)); session.kept.delete('listen'); });
  const over = () => ask('Start over?', 'What was worked out and what you asked for is deleted, and nothing you heard until now counts any more. Your likes and playlists stay.', 'Start over', () => act(async () => { load.set(await api.delete('/v1/listen/taste')); session.kept.delete('listen'); session.say('Started over'); }));
  return html`<${Page} title="Your listening"><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(v) => html`
    ${v.fixed ? html`<p class="small pad gapten">On this account suggestions don't go by what you play, and songs marked explicit are left out.</p>` : html`
      <${SwitchRow} g="Star" text="Suggest by what I play" about="Off, you get a bit of everything, and what was worked out is deleted" on=${v.personal} onChange=${(on) => put({ personal: on })}/>
      <${SwitchRow} g="Block" text="Leave out explicit songs" about="On stations and in suggestions" on=${v.clean} onChange=${(on) => put({ clean: on })}/>
      <${SwitchRow} g="Bell" text="Tell me about my new week" about="One note on Mondays, when “Your week” has new songs" on=${v.tell} onChange=${(on) => put({ tell: on })}/>
      ${v.personal && html`<${Section} text="What it goes by"/>${v.taste.length ? html`<p class="small pad">This is all that is kept about it. Nothing about what songs say, and nobody else can see it.</p><div class="lmwords pad">${v.taste.map((x) => html`<span class="chip" key=${x.key}>${kindName(x.name)}</span>`)}</div>` : html`<p class="small pad">Nothing yet. Play and like a few songs.</p>`}`}
      ${[['more', 'More of', v.more], ['less', 'Less of', v.less]].map(([k, name, list]) => list.length > 0 && html`<${Section} key=${k} text=${name}/>${list.map((x) => html`<div class="row" key=${x.key}><span class="grow title">${kindName(x.name)}</span><${TextAction} text="Undo" color="var(--dim)" onClick=${() => put({ want: x.key, says: null })}/></div>`)}`)}
      <div class="gap"/><${MenuRow} g="Refresh" text="Start over" about="Forget what I play and what I asked for" onClick=${over}/><${MenuRow} g="Clock" text="What you played" arrow href="/history"/>`}
    <p class="tiny pad gapten">Stations and suggestions go by how songs sound and feel. How often a song was played, its likes and what was paid for it don't move it up. Some seats are kept for songs hardly anybody has heard.</p><div class="tail"/>`}<//><//><//>`;
}

// Beats, and an artist ---------------------------------------------------------------------------

export function BeatsLikePage({ params }) {
  const of = params.get('of'), load = useLoad(`beats-like-${of}`, () => api.get(`/v1/beats/match${of ? `?${of[0] === 'e' ? 'like' : 'track'}=${q(of)}` : ''}`));
  return html`<${Page} title="Beats that go with it" subtitle=${of ? null : 'With the songs you make'}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(r) => (r.beats.length ? html`${r.beats.map((b) => html`<div key=${b.id}><${BeatRow} beat=${b}/>${r.why[b.id] && html`<p class="tiny pad">${r.why[b.id].text}</p>`}</div>`)}<div class="tail"/>` : html`<${Empty} g="Beat" title="No beats yet" body="Nobody has shared one that fits so far." action="All beats" onAction=${() => session.open('/beats')}/>`)}<//><//><//>`;
}
/** On a beat's page: what it is like, whether the beat maker made it, and how a voice fits on it. */
export function BeatMusic({ id }) {
  const load = useLoad(`music-${id}`, async () => (await api.get(`/v1/beats/${id}/music`)).music), m = load.value;
  if (!m) return null;
  const words = m.words.filter((w) => w.facet !== 'structure').slice(0, 10), pocket = m.pocket;
  return html`<div class="gap"><${Panel}><p class="title">What it's like</p>${m.made && html`<p class="small line tight"><${Icon} g="Beat" size=${16} color="var(--on)"/>Made with the beat maker</p>`}
      ${m.notes.length > 0 ? html`<p class="small bright">${m.notes.join('. ')}.</p>` : html`<p class="small">Nobody has said yet how it sounds.</p>`}
      ${pocket && html`<p class="small">A bar holds about ${pocket.syllables[0]} to ${pocket.syllables[1]} syllables at an easy pace.</p>`}
      ${words.length > 0 && html`<div class="lmwords">${words.map((w) => html`<a class="chip" key=${keyOf(w.facet, w.term)} href=${`/explore/${q(keyOf(w.facet, w.term))}`}>${w.name}</a>`)}</div>`}
      <div class="lmways"><a class="chip" href=${`/beats-like?of=${id}`}><${Icon} g="Beat" size=${15}/>Beats like this one</a></div><//></div>`;
}
/** On an artist's page: what their songs have in common, their station and who sounds related. */
export function SoundsLike({ handle }) {
  const load = useLoad(`sounds-${handle}`, () => api.get(`/v1/users/${q(handle)}/music`)), v = load.value;
  if (!v?.words.length) return null;
  return html`<${Section} text="Sounds like"/><div class="lmwords pad">${v.words.map((w) => html`<a class="chip" key=${w.term} href=${`/explore/${q(keyOf(w.facet, w.term))}`}>${w.name}</a>`)}${v.station && html`<a class="chip on" href=${stationPath(v.station)}><${Icon} g="Radio" size=${15}/>Their station</a>`}</div>
    ${v.artists.length > 0 && html`<${Section} text="Artists that fit"/><${Artists} list=${v.artists}/>`}`;
}
