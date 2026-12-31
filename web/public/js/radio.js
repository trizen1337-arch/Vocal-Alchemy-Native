// Deivox Radio: one line of songs for everyone, picked by the team, with the
// best of the week in between. It goes on by itself while you do other things.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, useSettled, api, q, label, names, clock, count } from './core.js';
import { player } from './player.js';
import { Icon, IconButton, Page, Scroll, Section, Empty, Ready, Cover, MoreMenu, Input, MenuRow, SheetBody, askLine, act } from './look.js';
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
export function RadioPage() {
  useSession(); useStore(player);
  const load = useLoad('radio', () => api.get('/v1/radio'));
  return html`<${Page} title="Deivox Radio" actions=${session.me?.team > 0 && html`<${IconButton} g="Shield" label="The team's picks" color="var(--warn)" onClick=${() => session.open('/radio-picks')}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${({ line, picks, why = {} }) => {
    const now = onNow(line);
    if (!now) return html`<${Empty} g="Radio" title="Nothing on yet" body="The team is picking the first songs."/>`;
    const p = picks[now.id], t = session.now(now), next = line.slice(line.findIndex((x) => x.id === now.id) + 1);
    return html`<div class="station"><${Cover} className="c196" path=${now.cover} seed=${now.id} peaks=${now.peaks}/><a class="h1 mid" href=${`/track/${now.id}`}>${now.title}</a><a class="dim mid" href=${`/u/${now.artist.handle}`}>${names(now)}</a>
        ${p && html`<p class="small gold mid">${p.note?.trim() ? `“${p.note}”  ${p.by ? label(p.by) : 'The team'}` : `Picked by ${p.by ? label(p.by) : 'the team'}`}</p>`}
        <div class="knobs"><${IconButton} g=${t.youLiked ? 'LikeFilled' : 'Like'} label=${t.youLiked ? 'Take the like back' : 'Like'} color=${t.youLiked ? 'var(--accent)' : 'var(--text)'} size=${50} onClick=${() => session.like(now)}/><${TuneButton} line=${line} why=${why} size=${72}/><${IconButton} g="Next" label="Next" size=${50} onClick=${() => (here() ? player.skip(1) : player.tuneIn(line, line[1], why))}/></div></div>
      <p class="small mid wide">Picked by the team, with the best of the week and new songs nobody has heard yet in between. It's the same line for everyone. No ads, and skip as much as you like.</p>
      <${MenuRow} g="Headphones" text="Stations" about="By sound, feel, artist, or made for you" arrow href="/listen"/>
      ${next.length > 0 && html`<${Section} text="Coming up"/>${next.map((x) => html`<${RadioRow} key=${x.id} t=${x} note=${picks[x.id]?.note} why=${why[x.id]} onClick=${() => player.tuneIn(line, x, why)} trail=${html`<${MoreMenu} items=${trackMenu(x)} g="Dots" color="var(--dim)" size=${40}/>`}/>`)}`}<div class="tail"/>`;
  }}<//><//><//>`;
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
