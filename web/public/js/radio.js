// Deivox Radio: one line of songs for everyone, picked by the team, with the
// best of the week in between. It goes on by itself while you do other things.
import { html, useState, useEffect, useRef } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, useSettled, api, q, label, names, clock, count } from './core.js';
import { player } from './player.js';
import { Icon, IconButton, Page, Scroll, Section, Empty, Ready, Cover, MoreMenu, Input, SheetBody, TextAction, colorsOf, askLine, act } from './look.js';
import { moveWith } from './beat.js';
import { RadioShelves } from './listen.js';
import { FeedTabs } from './feed-tabs.js';
import { trackMenu } from './actions.js';
import { teamTools } from './tools.js';

/** The song that is on for you: the one in the player when you're tuned in, or what the line starts with. */
const onNow = (line) => (here() && player.track) || line[0];
/** Whether it is this line that is on, and not one of the stations beside it. */
const here = () => player.onAir && !player.station;
/** With [art] the song's cover fills the button, darkened in the middle so that play can be read on any picture. */
const TuneButton = ({ line, why, size, art }) => {
  const busy = here() && (player.playing || player.loading);
  return html`<button type="button" class=${art ? 'tune art' : 'tune'} style=${`--s:${size}px`} aria-label=${busy ? 'Pause the radio' : 'Play the radio'} onClick=${(e) => { e.preventDefault(); e.stopPropagation(); player.tuneIn(line, null, why); }}>${art && html`<${Cover} key=${art.id} path=${art.cover} seed=${art.id} peaks=${art.peaks}/><i class="shade"/>`}<${Icon} g=${busy ? 'Pause' : 'Play'} size=${Math.round(size * 0.42)} color=${art ? '#fff' : 'var(--ink)'}/></button>`;
};
/** On Discover: what is on, and a button to tune in. Not there while nothing is on. */
export function OnAir() {
  useStore(player);
  const [line, setLine] = useState([]), [why, setWhy] = useState({});
  useEffect(() => { session.quietly(() => api.get('/v1/radio')).then((r) => r && (setLine(r.line), setWhy(r.why || {}))); }, []);
  const t = onNow(line);
  return t && html`<a class="onair press" href="/radio"><${TuneButton} line=${line} why=${why} size=${56} art=${t}/><span class="grow"><span class="title gold line tight"><${Icon} g="Radio" size=${16}/>Deivox Radio</span><span class="title t16 cut">${t.title}</span><span class="small cut">${names(t)}</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></a>`;
}
// The Radio tab ----------------------------------------------------------------------------
// A dial with Deivox Radio in front and the stations behind it, what is on, and
// under it everything else there is to hear.

const LIVE = 'live';
/** What the dial has: the line that is the same for everybody, your own, the team's, and some of each kind. */
const dialOf = (d) => {
  const of = (id, n) => d?.stations.find((g) => g.id === id)?.stations.slice(0, n) || [];
  return [{ key: LIVE, name: 'Deivox Radio' }, ...of('top', 9), ...of('team', 3), ...of('mood', 6), ...of('moment', 4)];
};
/** The dial. The station you pick comes to the needle; the arrow keys turn it too. */
function Dial({ list, at, onPick }) {
  const box = useRef(null);
  const place = (behavior) => {
    const el = box.current, on = el?.querySelector('[aria-checked=true]');
    if (on && el.clientWidth) el.scrollTo({ left: on.offsetLeft + on.offsetWidth / 2 - el.clientWidth / 2, behavior });
  };
  const calm = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
  useEffect(() => place(calm() ? 'instant' : 'smooth'), [at]);
  useEffect(() => place('instant'), [list.length]);
  // Shown again, or in a window of another size, it stands right at once.
  useEffect(() => { const o = new ResizeObserver(() => place('instant')); o.observe(box.current); return () => o.disconnect(); }, []);
  const turn = (e) => {
    const by = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key], to = by && list[list.findIndex((s) => s.key === at) + by];
    if (!by) return;
    e.preventDefault(); e.stopPropagation();
    if (to) { onPick(to.key); box.current.querySelectorAll('[role=radio]')[list.indexOf(to)].focus({ preventScroll: true }); }
  };
  return html`<div class="rddial" role="radiogroup" aria-label="Stations" ref=${box} onKeyDown=${turn}><div>${list.map((s) => html`<button type="button" key=${s.key} role="radio" aria-checked=${s.key === at} tabindex=${s.key === at ? 0 : -1} onClick=${() => onPick(s.key)}>${s.name}</button>`)}</div></div>`;
}
const SHORT = 4, LONG = 24;
export function RadioPage() {
  useSession(); useStore(player);
  const onKey = player.onAir ? player.station?.key ?? LIVE : null, [at, setAt] = useState(onKey ?? LIVE), [all, setAll] = useState(false);
  // Whatever is tuned in to elsewhere, the dial stands on it.
  useEffect(() => { if (onKey) setAt(onKey); }, [onKey]);
  useEffect(() => setAll(false), [at]);
  const home = useLoad('listen', () => api.get('/v1/listen')), live = at === LIVE;
  const load = useLoad(live ? 'radio' : `station-${at}`, () => api.get(live ? '/v1/radio' : `/v1/radio/station?key=${q(at)}`)), got = load.value;
  const dial = dialOf(home.value);
  if (!dial.some((s) => s.key === at)) dial.splice(1, 0, { key: at, name: (onKey === at && player.station?.name) || got?.station?.name || 'Station' });
  const on = onKey === at, busy = on && (player.playing || player.loading);
  // While it is on, what is shown is what is really coming.
  const line = (on && player.queue.length ? player.queue.slice(Math.max(0, player.at)) : got?.line) || [], why = (on ? player.why : got?.why) || {};
  const now = (on && player.track) || line[0], next = line.filter((x) => x.id !== now?.id);
  const tune = (from) => (live ? player.tuneIn(got?.line || line, from, why) : player.tuneTo(at, got, from));
  // With the radio on, turning the dial is hearing the next station. With it off, it is only looking.
  const follow = useRef(false);
  const pick = (key) => { if (key === at) return; follow.current = player.onAir && (player.playing || player.loading); setAt(key); };
  useEffect(() => { if (!got || !follow.current) return; follow.current = false; if (!on) tune(null); }, [got, at]);
  const again = () => { load.again(); home.again(); };
  const [a, b] = colorsOf(now?.id || at);
  return html`<div class="page rdpage" style=${`--a:#${a};--b:#${b}`}><div class="rdback" aria-hidden="true">${now && html`<${Cover} key=${now.id} path=${now.cover} seed=${now.id} peaks=${now.peaks}/>`}</div>
    <header class="topbar root"><div class="grow"><h1>Radio</h1></div>${session.me?.team > 0 && html`<${IconButton} g="Shield" label="The team's picks" color="var(--warn)" onClick=${() => session.open('/radio-picks')}/>`}<${IconButton} g="Heart" label="Songs you like" onClick=${() => session.open('/liked')}/><${IconButton} g="Clock" label="What you played" onClick=${() => session.open('/history')}/><${IconButton} g="Settings" label="Your listening" onClick=${() => session.open('/listening')}/></header>
    ${!session.listener && session.tab === 'radio' && html`<${FeedTabs}/>`}
    <${Scroll} again=${again} busy=${load.busy || home.busy}><${Dial} list=${dial} at=${at} onPick=${pick}/>
      ${now ? html`<${OnNow} t=${session.now(now)} pick=${live && got?.picks?.[now.id]} why=${why[now.id]} on=${on} busy=${busy} about=${live ? 'Picked by the team, with new songs in between' : got?.station?.about} open=${!live && `/station/${q(at)}`} onPlay=${() => tune(on ? null : now)} onNext=${() => (on ? player.skip(1) : tune(line[1]))}>
        ${next.length > 0 && html`<div class="rdnext"><${Section} text="Coming up" action=${next.length > SHORT && (all ? 'Fewer' : 'All')} onAction=${() => setAll(!all)}/>${next.slice(0, all ? LONG : SHORT).map((x) => html`<${RadioRow} key=${x.id} t=${x} note=${live ? got?.picks?.[x.id]?.note : null} why=${why[x.id]} onClick=${() => (on ? player.jump(x.id) : tune(x))} trail=${html`<${MoreMenu} items=${trackMenu(x)} g="Dots" color="var(--dim)" size=${40}/>`}/>`)}</div>`}<//>`
        : got ? html`<${Empty} g="Radio" title="Nothing on yet" body=${live ? 'The team is picking the first songs.' : "There isn't enough music for this one."}/>`
        : load.failed && !load.busy ? html`<${Ready} load=${load}>${() => null}<//>` : html`<div class="rdstage rdwait" role="status" aria-label="Loading"><div class="rdart"><span class="cover"/></div></div>`}
      ${home.value ? html`<${RadioShelves} d=${home.value}/>` : got && html`<${Ready} load=${home}>${() => null}<//>`}<//></div>`;
}
/** What is on, large, with what to do about it. Beside it, or under it on a phone, what comes next. */
function OnNow({ t, pick, why, on, busy, about, open, onPlay, onNext, children }) {
  const art = useRef(null);
  useEffect(() => (busy && player.track?.id === t.id ? moveWith(art.current?.querySelector('.cover'), t) : undefined), [busy, t.id]);
  return html`<div class="rdnow"><div class="rdstage"><div class="rdart" ref=${art}><${Cover} key=${t.id} path=${t.cover} seed=${t.id} peaks=${t.peaks} big/>${busy && html`<span class="rdlive"><i/>On air</span>`}</div>
      <div class="rdsong"><a class="h1 cut" href=${`/track/${t.id}`}>${t.title}</a><a class="rdby cut" href=${`/u/${t.artist.handle}`}>${names(t)}</a>
        ${pick ? html`<p class="small gold two">${pick.note?.trim() ? `“${pick.note}”  ${pick.by ? label(pick.by) : 'The team'}` : `Picked by ${pick.by ? label(pick.by) : 'the team'}`}</p>` : why && html`<p class=${why.kind === 'team' ? 'small gold two' : 'small two'}>${why.text}</p>`}</div>
      <div class="rdknobs"><${IconButton} g=${t.youLiked ? 'LikeFilled' : 'Like'} label=${t.youLiked ? 'Take the like back' : 'Like'} color=${t.youLiked ? 'var(--accent)' : 'var(--text)'} size=${52} icon=${25} onClick=${() => session.like(t)}/><button type="button" class="tune" style="--s:80px" aria-label=${busy ? 'Pause the radio' : 'Play the radio'} onClick=${onPlay}><${Icon} g=${busy ? 'Pause' : 'Play'} size=${34} color="var(--ink)"/></button><${IconButton} g="Next" label="Next" size=${52} icon=${25} onClick=${onNext}/></div>
      <p class="tiny mid">${about ? `${about.replace(/[.]$/, '')}. ` : ''}No ads, and skip as much as you like.</p>${open && html`<${TextAction} text="More about this station" onClick=${() => session.open(open)}/>`}</div>${children}</div>`;
}
const RadioRow = ({ t, note, why, trail, onClick }) => html`<div class="row press" role="button" tabindex="0" onKeyDown=${(e) => e.key === 'Enter' && e.target === e.currentTarget && onClick()} onClick=${(e) => { if (!e.target.closest('button')) onClick(); }}><${Cover} className="c50" path=${t.cover} seed=${t.id} peaks=${t.peaks}/><span class="grow"><span class="title cut">${t.title}</span><span class="small cut">${names(t)}</span>${note?.trim() && html`<span class="tiny gold two">“${note}”</span>` || (why && html`<span class=${why.kind === 'team' ? 'tiny gold two' : 'tiny two'}>${why.text}</span>`)}</span><span class="small num">${clock(t.durationMs)}</span>${trail}</div>`;

/** For the team: every pick, and a way to add one. */
export function RadioPicksPage() {
  const load = useLoad('radio-picks', async () => (await api.get('/v1/radio/picks')).picks);
  const off = (t) => act(async () => { await api.delete(`/v1/radio/${t.id}`); load.set(load.value.filter((p) => p.track.id !== t.id)); session.say(`${t.title} is off the radio`); });
  const add = () => pickForRadio(load.again);
  return html`<${Page} title="The team's picks" subtitle="On Deivox Radio" actions=${html`<${IconButton} g="Plus" label="Add a song" onClick=${add}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => (l.length ? html`<p class="small pad gapten">${count(l.length, 'song')}, in a new order every day. New picks are on within five minutes.</p>
    ${l.map((p) => html`<${RadioRow} key=${p.track.id} t=${p.track} note=${p.note} onClick=${() => teamTools('track', p.track.id, load.again)} trail=${html`<${IconButton} g="Close" label="Take it off" color="var(--dim)" size=${40} onClick=${() => off(p.track)}/>`}/>`)}` : html`<${Empty} g="Radio" title="No picks yet" body="Add songs here, or with the shield on any song. Until then the radio plays the best of the week." action="Add a song" onAction=${add}/>`)}<//><//><//>`;
}
/** Finds a song and puts it on. */
const pickForRadio = (then) => session.show(({ close }) => {
  const [text, setText] = useState(''), asked = useSettled(text.trim());
  const load = useLoad(asked ? `radio-find-${asked}` : null, async () => (await api.get(`/v1/search?q=${q(asked)}&in=songs`)).songs);
  return html`<${SheetBody} title="Add a song" about="Search by its name or its artist."><div class="pad"><${Input} value=${text} onInput=${setText} placeholder="Song or artist" mode="search"/></div><div class="sheetlist">${asked && html`<${Ready} load=${load} rows=${2}>${(l) => (l.length ? l.map((t) => html`<${RadioRow} key=${t.id} t=${t} trail=${html`<${Icon} g="Plus" size=${22} color="var(--dim)"/>`} onClick=${() => { close(); askLine('Why this one?', 'Listeners see it while it plays', (note) => act(async () => { await api.put(`/v1/radio/${t.id}`, { note: note || undefined }); session.say(`${t.title} is on Deivox Radio`); then(); }), { yes: 'Put it on', max: 140, lines: 2, about: 'You can leave it empty.' }); }}/>`) : html`<p class="small pad">Nothing by that name.</p>`)}<//>`}</div><//>`;
});
