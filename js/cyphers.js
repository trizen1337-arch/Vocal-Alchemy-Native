// Cyphers: one beat, a verse from everyone, one song. A kind of collab: the list
// they are in and the choice between the two are in collabs.js.
import { html, useState, useRef, useEffect } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, api, q, label, left, count, clock } from './core.js';
import { player } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Chips, Ready, Section, MoreMenu, SwitchRow, Labeled, Input, Panel, Face, HandleInput, SheetBody, Cover, PlayDisc, Name, act, ask, askLine } from './look.js';
import { PersonRow, CYPHER } from './cards.js';
import { report, shareInChat } from './actions.js';
import { Shield } from './tools.js';
import { studio } from './door.js';
import { uploads } from './uploads.js';
import { BeatChoices, useReady, SendButton } from './post.js';

const facts = (c) => `${c.bars} bars each, ${Math.round(c.bpm)} BPM`;
const by = (p) => (p ? ` by ${label(p)}` : '');
/** Everyone in their order, and a ring for each spot that is free. */
const Ring = ({ c, size = 40 }) => html`<div class="lineup">${c.people.map((p) => html`<span key=${p.who.handle} class=${cx('seat', p.sent && 'done')}><${Face} person=${{ ...p.who, member: false }} size=${size}/></span>`)}${Array.from({ length: c.free }, (_, i) => html`<span key=${`f${i}`} class="seat free" style=${`width:${size}px;height:${size}px`}/>`)}</div>`;
const standing = (c) => (c.status === 'posted' ? 'It is up' : c.you === 'asked' ? `${label(c.host)} wants you on it` : c.you === 'in' ? (c.yourDue ? `Your verse is due in ${left(c.yourDue)}` : 'Your verse is missing') : c.yours && c.people.length && c.people.every((p) => p.sent) && !c.free ? 'Every verse is in' : c.free ? count(c.free, 'free spot') : 'Full');

export function CypherRow({ cypher: c }) {
  return html`<a class="cyphercard" href=${`/cypher/${c.id}`}><span class="title cut">${c.title}</span><span class="small">${label(c.host)}'s cypher, ${facts(c)}</span><${Ring} c=${c}/><span class=${cx('small', (c.you === 'asked' || c.you === 'in') && 'gold')}>${standing(c)}</span></a>`;
}

/** Plays something of a cypher, or pauses it. */
export const hear = (key, path, about, ms) => { if (player.current === key) return player.toggle(); player.track = null; player.queue = []; player.onAir = false; return player.play(key, path, about, ms); };

export function CypherScreen({ id }) {
  useSession(); useStore(player); useStore(uploads);
  const load = useLoad(`cypher-${id}`, async () => (await api.get(`/v1/cyphers/${id}`)).cypher), c = load.value, menu = [];
  const change = (block, said) => act(async () => { await block(); load.again(); if (said) session.say(said); });
  const people = c?.people || [], sent = people.filter((p) => p.sent).length, open = c?.status === 'open';
  const move = (i, by_) => { const list = people.map((p) => p.who.handle); [list[i], list[i + by_]] = [list[i + by_], list[i]]; change(() => api.put(`/v1/cyphers/${id}/order`, { handles: list })); };
  const invite = () => askSome((handles) => change(() => api.post(`/v1/cyphers/${id}/invite`, { handles }), 'They have been asked'), undefined, `cypher:${id}`);
  if (c?.yours && open) menu.push(['Ask people onto it', invite], ['!Call it off', () => ask('Call it off?', 'Everyone in it hears, and the verses are deleted.', 'Call it off', () => act(async () => { await api.delete(`/v1/cyphers/${id}`); session.back(); session.say('Called off'); }))]);
  if (c?.you && c.you !== 'asked' && open && !c.yours) menu.push(['!Give up my spot', () => ask('Give up your spot?', c.you === 'sent' ? 'Your verse is taken out, and the spot is free for someone else.' : 'The spot is free for someone else.', 'Give it up', () => change(() => api.post(`/v1/cyphers/${id}/leave`), 'Your spot is free again'))]);
  if (c && !c.yours) menu.push(['Report', () => report('cypher', id)]);
  const beatKey = `cypherbeat:${id}`, playing = (k) => player.current === k && player.playing;
  return html`<${Page} title="Cypher" actions=${c && html`<${Shield} type="cypher" id=${id} then=${load.again}/><${IconButton} g="Share" label="Share" onClick=${() => shareInChat(`cypher:${id}`)}/><${MoreMenu} items=${menu}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${() => html`
      <div class="pad cypherhead"><h1 class="h1">${c.title}</h1><p class="small">${facts(c)}. ${c.status === 'posted' ? 'It is up as one song.' : c.status === 'ended' ? 'This one was called off.' : c.anyone ? 'Anyone can take a free spot.' : 'Only for people who were asked.'}</p></div>
      ${c.status === 'posted' && html`<div class="pad col"><${Push} text="Hear the song" icon="Play" onClick=${() => session.open(`/track/${c.trackId}`)}/></div>`}
      ${c.yourNote && html`<div class="gap"><${Panel}><p class="title">${label(c.host)} would like another take</p><p>${c.yourNote}</p><p class="small">The one you sent stays in until the new one is there.</p><//></div>`}
      ${c.status !== 'ended' && html`<button type="button" class="row press cypherbeat" onClick=${() => hear(beatKey, c.beatAudio, { title: c.beat.title, artist: c.beat.by ? label(c.beat.by) : '' })}><span class="cspot" style=${`color:${CYPHER};background:${CYPHER}2e`}><${Icon} g=${playing(beatKey) ? 'Pause' : 'Play'} size=${22}/></span><span class="grow"><span class="title cut">${c.beat.title}${by(c.beat.by)}</span><span class="small">${c.introBars ? `Everyone comes in after ${c.introBars} bars, on the same ${c.bars}` : `Everyone records on the first ${c.bars} bars`}</span></span></button>`}
      <${Section} text="Lineup"/>
      ${people.map((p, i) => { const key = `verse:${id}:${p.who.handle}`; return html`<div class="row seatrow" key=${p.who.handle}><span class="turn">${i + 1}</span><a class="plain" href=${`/u/${p.who.handle}`}><${Face} person=${p.who} size=${44}/></a>
        <span class="grow"><span class="title cut">${label(p.who)}</span><span class="small cut">${p.note ? `Asked for another take: ${p.note}` : p.sent ? 'Verse is in' : p.dueAt ? `${left(p.dueAt)} left to send it` : 'Verse still to come'}</span></span>
        ${p.verse && html`<${IconButton} g=${playing(key) ? 'Pause' : 'Play'} label=${`Play ${label(p.who)}'s verse`} color="var(--accent)" onClick=${() => hear(key, p.verse, { title: `${label(p.who)}'s verse`, artist: c.title }, p.ms)}/>`}
        ${c.yours && open && html`<${IconButton} g="Up" label=${`Move ${label(p.who)} up`} color=${i === 0 ? 'var(--line)' : undefined} onClick=${() => i > 0 && move(i, -1)}/>`}
        ${c.yours && open && !session.isMe(p.who) && html`<${MoreMenu} items=${[p.sent && ['Ask for another take', () => askLine('What would make it better?', 'More energy on the last four bars', (note) => change(() => api.post(`/v1/cyphers/${id}/person`, { handle: p.who.handle, do: 'again', note }), `${label(p.who)} has been asked`), { yes: 'Ask', max: 200, lines: 2 })], ['!Take them out', () => ask(`Take ${label(p.who)} out?`, "Their verse is deleted, and they can't take a spot in this one again.", 'Take them out', () => change(() => api.post(`/v1/cyphers/${id}/person`, { handle: p.who.handle, do: 'out' }), "They're out"))]].filter(Boolean)}/>`}</div>`; })}
      ${open && Array.from({ length: c.free }, (_, i) => html`<div class="row seatrow" key=${`f${i}`}><span class="turn">${people.length + i + 1}</span><span class="seat free big"/><span class="grow dim">Free spot</span></div>`)}
      ${c.asked.length > 0 && open && html`<${Section} text="Haven't answered yet"/>${c.asked.map((p) => html`<${PersonRow} key=${p.handle} person=${p} follow=${false}/>`)}`}
      <div class="tail"/>`}<//><//>
    ${c && open && html`<${Bottom} c=${c} sent=${sent} change=${change} invite=${invite}/>`}<//>`;
}
/** The one thing to do next, for whoever is looking. */
function Bottom({ c, sent, change, invite }) {
  const at = `/v1/cyphers/${c.id}`, take = () => change(async () => { await api.post(`${at}/join`); }, 'The spot is yours. You have two days to send your verse');
  const record = (text, look) => html`<${Push} text=${text} icon="Record" look=${look} onClick=${() => studio.recordVerse(c)}/>`;
  const together = c.yours && sent >= 2;
  return html`<div class="bottom panelled">
    ${together && html`<${Push} text="Put it together" icon="Handshake" onClick=${() => (c.people.some((p) => !p.sent) ? ask('Put it together now?', `${count(sent, 'verse')} are in. Whoever hasn't sent one isn't on it.`, 'Put it together', () => studio.assemble(c), false) : studio.assemble(c))}/><p class="tiny">Opens in the studio with every verse in its place. Mix it, export it and post it.</p>`}
    ${c.you === 'in' ? record('Record my verse', together ? 'quiet' : undefined) : c.you === 'sent' ? record('Record it again', 'quiet') : c.free > 0 ? html`<${Push} text=${c.you === 'asked' ? "I'm in" : 'Take a spot'} icon="Check" onClick=${() => (session.signedIn ? take() : session.open('/account'))}/>` : html`<p class="small mid">Every spot is taken.</p>`}
    ${c.you === 'asked' && html`<${Push} text="Not this time" look="quiet" onClick=${() => change(() => api.post(`${at}/leave`), 'All right')}/>`}
    ${c.yours && !together && c.free > 0 && html`<${Push} text="Ask people onto it" look="quiet" icon="Follow" onClick=${invite}/>`}
    ${!c.you && c.free > 0 && html`<p class="tiny">With your spot you say yes to being on the song.</p>`}</div>`;
}

/** Several people, looked for while you type. */
export const askSome = (onYes, about = 'They say yes themselves, by taking a spot.', on = '') => session.show(({ close }) => {
  const [list, set] = useState([]);
  return html`<${SheetBody} title="Who should be on it?" about=${about}><div class="pad col"><${Some} list=${list} onChange=${set} on=${on}/><${Push} text="Ask them" disabled=${!list.length} onClick=${() => { close(); onYes(list); }}/></div><//>`;
});
/** People Barvis thinks could fit, each with a song to hear and why. Adding them is a tap, and asking them is another: he writes to nobody. */
function Fits({ on, list, add }) {
  useStore(player);
  const people = (useLoad(`fits-${on}`, async () => (await api.get(`/v1/fits${on && `?on=${on}`}`)).people).value || []).filter((f) => !list.includes(f.person.handle));
  if (!people.length) return null;
  return html`<div class="fits"><p class="line six small"><${Icon} g="Ear" size=${16} color="var(--accent)"/><span class="strong">Barvis thinks they could fit</span></p>
    ${people.map(({ person: p, track: t, why }) => { const here = player.current === t.id; return html`<div class="fit" key=${p.handle}>
      <button type="button" class="plainb" aria-label=${`Hear ${t.title} by ${p.displayName || p.handle}`} onClick=${() => player.song(t)}><${Cover} className="c54" path=${t.cover} seed=${t.id} peaks=${t.peaks}><${PlayDisc} playing=${here && player.playing} size=${32}/><//></button>
      <span class="grow"><${Name} person=${p}/><span class="small cut">${t.title}</span>${why.map((x) => html`<span class="tiny" key=${x}>${x}</span>`)}</span>
      <${Push} text="Add" look="quiet" small onClick=${() => add(p.handle)}/></div>`; })}</div>`;
}
export function Some({ list, onChange, on = '' }) {
  const [who, setWho] = useState(''), h = who.trim().replace(/^@/, '').toLowerCase();
  const add = (x) => { if (x && !list.includes(x) && list.length < 20) onChange([...list, x]); setWho(''); };
  return html`<div class="col">${list.length > 0 && html`<div class="hpills">${list.map((x) => html`<span class="hpill" key=${x}><span class="title">@${x}</span><${IconButton} g="Close" label=${`Take @${x} off`} size=${40} icon=${15} color="var(--dim)" onClick=${() => onChange(list.filter((y) => y !== x))}/></span>`)}</div>`}
    <${HandleInput} value=${who} onInput=${(v) => (/^@[a-z0-9_]+$/.test(v) && v.length > who.length + 1 ? add(v.slice(1)) : setWho(v))}/>${h.length >= 3 && html`<${Push} text=${`Add @${h}`} look="quiet" small onClick=${() => add(h)}/>`}${!h && html`<${Fits} on=${on} list=${list} add=${add}/>`}</div>`;
}

// Starting one ------------------------------------------------------------------

const BARS = [4, 8, 12, 16, 24, 32], SPOTS = [2, 3, 4, 5, 6, 8, 10], AFTER = [0, 4, 8, 16];
export function NewCypherPage({ params, top }) {
  useSession(); useStore(player);
  const given = params.get('beat'), tag = useLoad(given ? `beat-${given}` : null, () => api.get(`/v1/beats/${given}`)).value?.beat;
  const [d, set] = useState({ title: '', bpm: '', bars: 1, spots: 2, after: 1, anyone: true, mine: false, invite: params.get('with') ? [params.get('with').toLowerCase()] : [] }), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const [picked, setPicked] = useState(null), beat = picked?.audio ? picked : picked ? null : tag, file = picked && !picked.audio ? picked : null, ready = useReady(file, false), url = useRef(null);
  useEffect(() => () => { if (url.current) URL.revokeObjectURL(url.current); if (player.current?.startsWith('try:')) player.stop(); }, []);
  useEffect(() => { if (beat?.bpm) on('bpm')(String(beat.bpm)); }, [beat?.id]);
  const pick = () => session.show(({ close }) => html`<${PickBeat} onPick=${(x) => { if (url.current) { URL.revokeObjectURL(url.current); url.current = null; } if (!x.audio) { const t = /(\d{2,3}(?:\.\d+)?)[ _-]?bpm/i.exec(x.name); on('bpm')(t ? t[1] : ''); } setPicked(x); close(); }}/>`);
  const bpm = +d.bpm, bars = BARS[d.bars], spots = SPOTS[d.spots], after = AFTER[d.after], good = bpm >= 40 && bpm <= 240, long = good ? (bars * spots * 240) / bpm : 0;
  const name = beat ? beat.title : file?.song, key = `try:${beat?.id || file?.key}`;
  const listen = async () => { if (player.current === key) return player.toggle(); if (file) url.current ||= URL.createObjectURL(await file.blob()); player.track = null; player.queue = []; await player.play(key, beat ? beat.audio : url.current, null, beat?.durationMs || 0); if (after && good) setTimeout(() => player.current === key && player.seek((after * 240_000) / bpm), 400); return undefined; };
  const body = { title: d.title.trim(), bpm, introBars: after, bars, spots, anyone: d.anyone, invite: d.invite };
  const ok = !!body.title && !!name && good && long <= 780 && (beat || (d.mine && !ready.bad));
  return html`<${Page} title="Start a collab" close><${Scroll} className="form loose">${top}
      <${Labeled} label="Name" value=${d.title} onInput=${on('title')} placeholder="Friday round" max=${60} capitals/>
      <div class="labeled"><span class="small strong">Beat</span>${name ? html`<div class="line"><${IconButton} g=${player.current === key && player.playing ? 'Pause' : 'Play'} label="Hear where the verses start" back="var(--up)" onClick=${listen}/><span class="grow"><span class="title cut">${name}</span><span class="small cut">${beat ? `By ${label(beat.by)}` : ready.text}</span></span><${TextAction} text="Change" onClick=${pick}/></div>` : html`<${Push} text="Pick a beat" look="quiet" icon="Beat" onClick=${pick}/>`}</div>
      ${name && html`<${Labeled} label="Tempo" value=${d.bpm} onInput=${(x) => on('bpm')(x.replace(/[^\d.]/g, ''))} placeholder="BPM" max=${6} mode="decimal" hint="Everybody's bars are counted by this, so it has to be the beat's own"/>`}
      <div class="labeled"><span class="small strong">Verses start</span><${Chips} inset=${false} options=${AFTER.map((n) => (n ? `After ${n} bars` : 'Right away'))} selected=${d.after} onSelect=${on('after')}/></div>
      <div class="labeled"><span class="small strong">Bars each</span><${Chips} inset=${false} options=${BARS.map(String)} selected=${d.bars} onSelect=${on('bars')}/></div>
      <div class="labeled"><span class="small strong">Spots, with yours</span><${Chips} inset=${false} options=${SPOTS.map(String)} selected=${d.spots} onSelect=${on('spots')}/>${good && html`<p class=${cx('small', long > 780 && 'warned')}>${long > 780 ? 'That would be longer than a song can be. Fewer spots or fewer bars.' : `About ${clock(Math.round(long * 1000))} with every spot taken`}</p>`}</div>
      <${SwitchRow} bare text="Anyone can take a spot" on=${d.anyone} about=${d.anyone ? 'It shows up for everyone until it is full' : 'Only people you ask can see it'} onChange=${on('anyone')}/>
      <div class="labeled"><span class="small strong">Ask people onto it</span><${Some} list=${d.invite} onChange=${on('invite')}/></div>
      ${file && html`<${SwitchRow} bare text="This beat is mine to share" on=${d.mine} about="You made it, or you have the rights to it" onChange=${on('mine')}/>`}<//>
    <div class="bottom panelled">${file ? html`<${SendButton} text="Start it" ok=${ok} post=${() => uploads.startCypher({ ...body, beatTitle: name }, file)}/>` : html`<${Push} text="Start it" disabled=${!ok} onClick=${() => act(async () => { const r = await api.post('/v1/cyphers', { ...body, beatId: beat.id }); player.stop(); session.swap(`/cypher/${r.cypher.id}`); })}/>`}
      <p class="tiny">Everyone records over the same bars, so you can put the verses in any order. You get a spot yourself.</p></div><//>`;
}
/** A beat out of the library, or a file. */
export function PickBeat({ onPick }) {
  const [tab, setTab] = useState(0), [text, setText] = useState(''), [asked, setAsked] = useState('');
  useEffect(() => { const h = setTimeout(() => setAsked(text.trim()), 300); return () => clearTimeout(h); }, [text]);
  const query = [['sort=top', 'sort=new&saved=1', `sort=new&by=${q(session.me?.handle || '')}`][tab], asked && `q=${q(asked)}`].filter(Boolean).join('&');
  const load = useLoad(tab === 3 ? null : `pickbeat-${query}`, async () => (await api.get(`/v1/beats?${query}`)).beats);
  return html`<${SheetBody} title="Pick a beat"><${Chips} options=${['Popular', 'Saved', 'Yours', 'A file']} selected=${tab} onSelect=${setTab}/><div class="sheetlist tall">
    ${tab === 3 ? html`<${BeatChoices} onPick=${onPick}/>` : html`<div class="pad gapy"><${Input} value=${text} onInput=${setText} placeholder="Search beats" lead="Search" max=${40}/></div><${Ready} load=${load}>${(l) => (l.length ? l.map((b) => html`<button type="button" class="row press" key=${b.id} onClick=${() => onPick(b)}><${Cover} className="c48" path=${b.cover} seed=${b.id} peaks=${b.peaks}/><span class="grow"><span class="title cut">${b.title}</span><span class="small cut">${label(b.by)}${b.bpm ? `, ${Math.round(b.bpm)} BPM` : ''}</span></span></button>`) : html`<p class="small pad gapy">Nothing here yet.</p>`)}<//>`}</div><//>`;
}
