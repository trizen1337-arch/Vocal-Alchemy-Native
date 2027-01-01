// Collabs: songs made together. The list of them (cyphers are among them),
// starting one, and the page of one, with whose turn it is, who made what and
// the words that wait. The song itself is worked on in the studio.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useStore, useFront, useLoad, api, q, label, count, clock, ago } from './core.js';
import { player } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Tabs, Chips, Empty, Ready, Section, MoreMenu, MenuRow, SwitchRow, Labeled, Panel, Face, SheetBody, Input, act, ask } from './look.js';
import { CYPHER } from './cards.js';
import { report, shareInChat } from './actions.js';
import { Shield } from './tools.js';
import { studio } from './door.js';
import { CypherRow, NewCypherPage, PickBeat, Some, askSome, hear } from './cyphers.js';

export const TOGETHER = '#A496FF';
const WANTED = ['A verse', 'A hook', 'A beat', 'Ad-libs', 'Guitar', 'Keys', 'Drums', 'A mix', 'Mastering'], KINDS = ['Verse', 'Hook', 'Bridge', 'Ad-libs', 'Intro', 'Outro'];
const some = (needs) => needs.filter((n) => !n.by).map((n) => n.what[0].toLowerCase() + n.what.slice(1));
const sayList = (l) => (l.length > 1 ? `${l.slice(0, -1).join(', ')} and ${l[l.length - 1]}` : l[0]);

// The list ------------------------------------------------------------------------

const standing = (s) => (s.status === 'posted' ? 'It is out' : s.you === 'asked' ? `${label(s.host)} wants you on it` : s.you === 'wants' ? `Waiting for ${label(s.host)} to let you in`
  : s.inStudio && !s.inStudio.live ? 'Editing turn reserved' : s.inStudio ? (s.inStudio.you ? 'You are in the studio with it' : `${label(s.inStudio.who)} is in the studio`) : s.waiting ? `${count(s.waiting, 'part')} of the lyrics waiting to go in` : s.fresh ? 'New since you were here' : some(s.needs).length ? `Looking for ${sayList(some(s.needs))}` : s.version ? `Last worked on ${ago(s.updatedAt)}` : 'Nothing in it yet');
export function SharedRow({ song: s }) {
  return html`<a class="cyphercard" href=${`/collab/${s.id}`}><span class="title cut">${s.title}</span><span class="small">${label(s.host)}'s song together${s.bpm ? `, ${Math.round(s.bpm)} BPM` : ''}</span><div class="lineup">${s.people.map((p) => html`<span class="seat done" key=${p.who.handle}><${Face} person=${{ ...p.who, member: false }} size=${40}/></span>`)}</div><span class=${cx('small', (s.you === 'asked' || s.fresh || s.inStudio) && 'gold')}>${standing(s)}</span></a>`;
}
const TABS = [['open', 'Open to you'], ['mine', 'Yours']];
export function CollabsPage({ params }) {
  useSession();
  const [tab, setTab] = useState(+(params.get('tab') ?? 1)), kind = TABS[tab][0], start = () => session.go('/collab/new');
  const load = useLoad(`collabs-${kind}`, async () => {
    const [s, c] = await Promise.all([api.get(`/v1/shared?tab=${kind}`), api.get(`/v1/cyphers?tab=${kind}`)]);
    return [...s.songs.map((x) => ({ at: x.updatedAt, over: x.status !== 'open', song: x })), ...c.cyphers.map((x) => ({ at: x.createdAt, over: x.status !== 'open' && x.status !== 'draft', cypher: x }))].sort((a, b) => a.over - b.over || b.at - a.at);
  });
  return html`<${Page} title="Collabs"><${Tabs} options=${TABS.map((t) => t[1])} selected=${tab} onSelect=${setTab}/>
    <${Scroll} className="lowroom" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => (l.length ? l.map((x) => (x.song ? html`<${SharedRow} key=${x.song.id} song=${x.song}/>` : html`<${CypherRow} key=${x.cypher.id} cypher=${x.cypher}/>`))
      : html`<${Empty} g="Handshake" title=${tab ? 'Nothing in the works yet' : 'Nobody is looking right now'} body=${tab ? 'Start a song and ask people onto it. Everybody works on the same one, in turns.' : 'Songs that look for somebody, and cyphers with a free spot, show up here.'}/>`)}<//><//>
    <${Push} className="floating" text="Start a collab" icon="Handshake" onClick=${start}/><//>`;
}

// Starting one ----------------------------------------------------------------------

const Kind = ({ g, color, title, about, on, onClick }) => html`<button type="button" class=${cx('kindcard', on && 'on')} style=${`--c:${color}`} aria-pressed=${!!on} onClick=${onClick}><span class="cspot" style=${`color:${color};background:${color}2e`}><${Icon} g=${g} size=${22}/></span><span class="grow"><span class="title">${title}</span><span class="small">${about}</span></span></button>`;
/** Links from before there were collabs lead straight to a cypher. */
export const NewCypher = ({ params }) => html`<${NewCollabPage} params=${params} start="cypher"/>`;
export function NewCollabPage({ params, start }) {
  useSession();
  const [cypher, setCypher] = useState((start || params.get('kind')) === 'cypher');
  const source = params.get('source');
  if (source) return html`<${NewShared} params=${params} source=${source}/>`;
  const kinds = html`<div class="labeled"><span class="small strong">What are you making?</span>
    <${Kind} g="Handshake" color=${TOGETHER} title="A song together" about="Everyone adds what they want: verses, hooks, instruments, ad-libs" on=${!cypher} onClick=${() => setCypher(false)}/>
    <${Kind} g="Mic" color=${CYPHER} title="A cypher" about="Everyone gets the same number of bars on one beat" on=${cypher} onClick=${() => setCypher(true)}/></div>`;
  return cypher ? html`<${NewCypherPage} params=${params} top=${kinds}/>` : html`<${NewShared} params=${params} top=${kinds}/>`;
}
const FROM = ['A beat', 'A song of mine', 'Nothing yet'];
function NewShared({ params, top, source }) {
  const request = session.libraryInvite;
  const local = !source && request && request.key === params.get('library') && request.account === session.me?.id ? request.name : '';
  useEffect(() => { if (local) delete session.libraryInvite; }, []);
  const who = params.get('with'), of = local || params.get('title') || '', [d, set] = useState({ title: of.slice(0, 60), from: source || local ? 1 : 0, needs: [], anyone: false, invite: who ? [who.toLowerCase()] : [] }), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const given = params.get('beat'), tag = useLoad(given ? `beat-${given}` : null, () => api.get(`/v1/beats/${given}`)).value?.beat;
  const [picked, setBeat] = useState(null), beat = picked || tag, [song, setSong] = useState(local ? { name: local } : null), ok = !!d.title.trim() && (d.from === 2 || (d.from === 0 ? beat : song));
  const pickBeat = () => session.show(({ close }) => html`<${PickBeat} onPick=${(x) => { setBeat(x); close(); }}/>`);
  const pickSong = () => session.show(({ close }) => html`<${PickSong} onPick=${(x) => { setSong(x); set((o) => ({ ...o, title: o.title || x.name })); close(); }}/>`);
  const what = d.from === 0 ? beat && (beat.title || beat.song) : song?.name, toggle = (w) => on('needs')(d.needs.includes(w) ? d.needs.filter((x) => x !== w) : [...d.needs, w].slice(-6));
  const start = () => act(async () => {
    if (d.from === 1 && !(await studio.songs()).some(x => !x.shared && x.name === song?.name))
      return session.say('Select an available personal project first');
    studio.rouse();
    const s = (await api.post('/v1/shared', { ...(source && { sourceTrackId: source }), title: d.title.trim(), anyone: d.anyone, needs: d.needs, invite: d.invite })).song;
    session.swap(`/collab/${s.id}`);
    if (d.from === 0) await studio.together(s.id, s.title, { beat: beat.audio ? beat : { title: beat.song, blob: beat.blob, ext: beat.name.split('.').pop().toLowerCase() } });
    else if (d.from === 1) await studio.together(s.id, s.title, { from: song.name });
  });
  return html`<${Page} title="Start a collab" close><${Scroll} className="form loose">${d.from === 1 && !source && html`<p class="small">Approved members receive a copy with lyrics and full recordings, including trimmed audio. Your original stays private.</p>`}${source ? html`<p class="small">Link a copy to ${of}. Approved members can hear the full recordings used by the project, including trimmed audio, and read its lyrics. Only share material you have permission to share.</p>` : top}
      <${Labeled} label="Name" value=${d.title} onInput=${on('title')} placeholder="What are you calling it?" max=${60} capitals/>
      <div class="labeled"><span class="small strong">Start from</span>${!source && html`<${Chips} inset=${false} options=${FROM} selected=${d.from} onSelect=${on('from')}/>`}
        ${d.from < 2 && (what ? html`<div class="line"><${Icon} g=${d.from ? 'Mic' : 'Beat'} size=${20} color="var(--on)"/><span class="title cut grow">${what}</span><${TextAction} text="Change" onClick=${d.from ? pickSong : pickBeat}/></div>` : html`<${Push} text=${d.from ? 'Pick one of your songs' : 'Pick a beat'} look="quiet" icon=${d.from ? 'Mic' : 'Beat'} onClick=${d.from ? pickSong : pickBeat}/>`)}</div>
      <div class="labeled"><span class="small strong">Looking for</span><div class="hpills">${WANTED.map((w) => html`<button type="button" key=${w} class=${cx('chip', d.needs.includes(w) && 'on')} aria-pressed=${d.needs.includes(w)} onClick=${() => toggle(w)}>${w}</button>`)}</div></div>
      <div class="labeled"><span class="small strong">Who's on it</span><${Some} list=${d.invite} onChange=${on('invite')}/></div>
      <${SwitchRow} bare text="Anyone can ask to join" on=${d.anyone} about=${d.anyone ? 'People can request access. You choose who gets the tracks.' : 'Only people you ask can see it'} onChange=${on('anyone')}/><//>
    <div class="bottom panelled"><${Push} text="Start it" disabled=${!ok} onClick=${start}/><p class="tiny">One person at a time works on it, and the others can listen and write lyrics meanwhile. Only you can publish it.</p></div><//>`;
}
function PickSong({ onPick }) {
  const load = useLoad('own-songs', studio.songs);
  return html`<${SheetBody} title="Pick one of your songs" about="From the studio on this device. Everybody on it gets the whole song, with every track."><div class="sheetlist tall"><${Ready} load=${load}>${(l) => { const own = l.filter((x) => !x.shared); return own.length ? own.map((x) => html`<${MenuRow} key=${x.name} text=${x.name} g="Mic" about=${ago(x.modified)} onClick=${() => onPick(x)}/>`) : html`<p class="small pad gapy">There is no song in the studio on this device yet.</p>`; }}<//></div><//>`;
}

/** From a song that is out to the work on it: a project one hosts, or a new one from a copy of a song in the studio. */
export const linkProject = (t, then) => session.show(({ close }) => {
  const load = useLoad('linkable-projects', async () => (await api.get('/v1/shared?tab=mine')).songs.filter((x) => x.yours && x.status === 'open'));
  return html`<${SheetBody} title=${`Collaborate on ${t.title}`} about="Choose a project you host or start with a copy of a song on this device. Your published mix stays the same."><div class="sheetlist tall">
    <${MenuRow} text="Choose a Studio song" g="Mic" about="Start a new collaboration" onClick=${() => { close(); session.open(`/collab/new?source=${t.id}&title=${q(t.title)}`); }}/>
    <${Ready} load=${load}>${(l) => l.map((p) => html`<${MenuRow} key=${p.id} text=${p.title} g="Handshake" about=${p.anyone ? 'Anyone can ask to join' : 'By invitation only'} onClick=${() => { close(); ask(`Link ${p.title}?`, "The button follows this project's access settings. Only members can open the recordings.", 'Link project', () => act(async () => { await api.patch(`/v1/tracks/${t.id}`, { collabId: p.id }); then(); }), false); }}/>`)}<//></div><//>`;
});
export const unlinkProject = (t, then) => ask('Remove the project link?', 'This removes the button from this post. The project and its members stay. Manage join requests in the collaboration.', 'Unlink', () => act(async () => { await api.patch(`/v1/tracks/${t.id}`, { collabId: null }); then(); }));

// One of them -----------------------------------------------------------------------

export function SharedScreen({ id }) {
  useSession(); useStore(player);
  const front = useFront(), at = `/v1/shared/${id}`, load = useLoad(`shared-${id}`, async () => (await api.get(at)).song), s = load.value, menu = [];
  // Who is in there changes while one looks.
  useEffect(() => { if (!front) return undefined; const t = setInterval(() => document.visibilityState === 'visible' && api.get(at).then((r) => load.set(r.song), () => {}), 20_000); load.again(); return () => clearInterval(t); }, [front, id]);
  const change = (block, said) => act(async () => { await block(); load.again(); if (said) session.say(said); });
  const open = s?.status === 'open', isIn = s?.you === 'in', other = s?.inStudio && !s.inStudio.you ? s.inStudio.who : null;
  const invite = () => askSome((handles) => change(() => api.post(`${at}/invite`, { handles }), 'They have been asked'), 'They say yes themselves. With that they agree to be on the song when you publish it.', `shared:${id}`);
  if (s && open && s.yours) menu.push(['Ask people onto it', invite], ["What you're looking for", () => editNeeds(s, (needs) => change(() => api.patch(at, { needs })))],
    [s.anyone ? 'Only people you ask' : 'Let anyone ask to join', () => change(() => api.patch(at, { anyone: !s.anyone }), s.anyone ? 'Only people you ask can see it now' : 'It shows up for everyone now')]);
  if (isIn && s.versions?.length > 1) menu.push(['Earlier versions', () => earlier(s, (n) => change(() => api.post(`${at}/back`, { n }), 'It is how it was. The one before stays in the list'))]);
  if (s && open && s.yours) menu.push(['!Call it off', () => ask('Call it off?', "Everybody hears. The songs on people's own devices stay theirs, and the shared copy is deleted in 30 days.", 'Call it off', () => act(async () => { await api.delete(at); session.back(); session.say('Called off'); }))]);
  if (isIn && open && !s.yours) menu.push(['!Leave it', () => ask('Leave this song?', "What you recorded stays in it, and you're still named on it when it is published.", 'Leave it', () => act(async () => { await api.post(`${at}/leave`); session.back(); session.say("You're off it"); }))]);
  if (s && !s.yours) menu.push(['Report', () => report('shared', id)]);
  const mixKey = `mix:${id}`, hearing = player.current === mixKey && player.playing, write = (w) => writeWords(s, w, load.again);
  return html`<${Page} title="Collab" actions=${s && html`<${Shield} type="shared" id=${id} then=${load.again}/>${s.anyone && open && html`<${IconButton} g="Share" label="Share" onClick=${() => shareInChat(`shared:${id}`)}/>`}<${MoreMenu} items=${menu}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${() => html`
      <div class="pad cypherhead"><h1 class="h1">${s.title}</h1><p class="small">A song together${s.bpm ? `, ${Math.round(s.bpm)} BPM` : ''}, ${count(s.people.length, 'person', 'people')}. ${s.status === 'posted' ? 'It is out.' : s.status === 'ended' ? 'This one was called off.' : `Started by ${label(s.host)}.`}</p></div>
      ${s.status === 'posted' && html`<div class="pad col"><${Push} text="Hear the song" icon="Play" onClick=${() => session.open(`/track/${s.trackId}`)}/></div>`}
      ${isIn && open && html`${s.inStudio && html`<div class="row instudio"><${Face} person=${s.inStudio.who} size=${32}/><span class="small">${!s.inStudio.live ? 'Editing turn reserved' : s.inStudio.you ? 'You have it open in the studio' : `${label(s.inStudio.who)} is in the studio with it now`}</span></div>`}
        ${s.mix ? html`<button type="button" class="row press" onClick=${() => hear(mixKey, s.mix.path, { title: s.title, artist: 'So far' }, s.mix.ms)}><span class="cspot" style=${`color:${TOGETHER};background:${TOGETHER}2e`}><${Icon} g=${hearing ? 'Pause' : 'Play'} size=${22}/></span><span class="grow"><span class="title">Hear it so far</span><span class="small">${clock(s.mix.ms)}${s.mix.of < s.version ? ', from a little earlier' : ''}</span></span></button>` : !s.version && html`<${Empty} g="Handshake" title="Nothing in it yet" body="Open it in the studio and lay something down. The others get it when you leave."/>`}`}
      ${s.wants?.length > 0 && html`<${Section} text="Want to join"/>${s.wants.map((w) => html`<div class="row" key=${w.who.handle}><a class="plain" href=${`/u/${w.who.handle}`}><${Face} person=${w.who} size=${44}/></a><span class="grow"><span class="title cut">${label(w.who)}</span>${w.what && html`<span class="small cut">${w.what}</span>`}</span><span class="line"><${Push} text="No" small look="quiet" onClick=${() => change(() => api.post(`${at}/person`, { handle: w.who.handle, do: 'no' }))}/><${Push} text="Let in" small onClick=${() => change(() => api.post(`${at}/person`, { handle: w.who.handle, do: 'in' }), `${label(w.who)} is in`)}/></span></div>`)}`}
      ${s.needs.length > 0 && open && html`<${Section} text="Looking for"/>${s.needs.map((n) => { const by = n.by && s.people.find((p) => p.who.handle === n.by); return html`<div class="row" key=${n.what}>${by ? html`<${Face} person=${by.who} size=${44}/>` : html`<span class="seat free big"/>`}<span class="grow"><span class="title cut">${n.what}</span><span class="small">${by ? `${label(by.who)} is on it` : 'Still looking'}</span></span>${!n.by && s.you !== 'wants' && html`<${Push} text="I'll do it" small look="quiet" onClick=${() => (session.signedIn ? change(() => api.post(`${at}/join`, { what: n.what }), isIn || s.you === 'asked' ? "It's yours" : `${label(s.host)} has been asked`) : session.open('/account'))}/>`}</div>`; })}`}
      ${s.parts?.length > 0 && html`<${Section} text="Parts"/>${s.parts.map((p, i) => html`<div class="row" key=${i}>${p.by ? html`<${Face} person=${p.by} size=${44}/>` : html`<span class="seat free big"/>`}<span class="grow"><span class="title cut">${p.name}</span><span class="small cut">${p.by ? label(p.by) : 'Somebody'}, ${p.from >= p.to ? `bar ${p.from}` : `bars ${p.from} to ${p.to}`}</span></span></div>`)}`}
      ${isIn && (s.words?.length > 0 || s.lyrics) && html`<${Section} text="Lyrics" action=${s.lyrics && 'Read'} onAction=${() => readWords(s)}/>
        ${s.words.map((w) => html`<div class="gap" key=${w.id}><${Panel}><div class="line"><${Face} person=${w.who} size=${32}/><span class="grow"><span class="title cut">${w.heading}</span><span class="tiny cut">${other ? `Goes in when ${label(other)} saves` : 'Goes in with the next save'}</span></span>${(w.mine || s.yours) && open && html`<${MoreMenu} items=${[w.mine && ['Change it', () => write(w)], ['!Take it back', () => change(() => api.delete(`${at}/words/${w.id}`), 'Taken back')]].filter(Boolean)}/>`}</div><p class="words clip">${w.body}</p><//></div>`)}
        ${!s.words.length && s.lyrics && html`<div class="gap"><${Panel} onClick=${() => readWords(s)}><p class="words clip">${s.lyrics}</p><//></div>`}`}
      <${Section} text="Who's on it"/>${s.people.map((p) => html`<div class="row" key=${p.who.handle}><a class="plain" href=${`/u/${p.who.handle}`}><${Face} person=${p.who} size=${44}/></a><span class="grow"><span class="title cut">${label(p.who)}</span><span class="small cut">${p.who.handle === s.host.handle ? 'Started it, and publishes it' : p.what || (p.did ? 'Has a part in it' : 'Nothing in it yet')}</span></span>${s.yours && open && !session.isMe(p.who) && html`<${MoreMenu} items=${[['!Take them off', () => ask(`Take ${label(p.who)} off?`, "They can't open it any more. What they recorded stays in the song.", 'Take them off', () => change(() => api.post(`${at}/person`, { handle: p.who.handle, do: 'out' }), "They're off"))]]}/>`}</div>`)}
      ${s.asked?.map((p) => html`<div class="row" key=${p.handle}><${Face} person=${p} size=${44}/><span class="grow"><span class="title cut">${label(p)}</span><span class="small">Hasn't answered yet</span></span></div>`)}
      <div class="tail"/>`}<//><//>
    ${s && open && html`<div class="bottom panelled">${isIn ? html`<${Push} text=${other ? 'Listen in the studio' : 'Open in the studio'} icon="Mic" look=${other ? 'quiet' : undefined} onClick=${() => studio.together(id, s.title)}/><${Push} text="Write lyrics" look=${other ? undefined : 'quiet'} icon="Edit" onClick=${() => write(null)}/>${s.yours && s.version > 0 && html`<p class="tiny">When the song is ready, choose Share → Post to Deivox in Studio. Only you can publish it.</p>`}`
      : s.you === 'asked' ? html`<${Push} text="I'm in" icon="Check" onClick=${() => change(() => api.post(`${at}/join`), "You're in")}/><${Push} text="Not this time" look="quiet" onClick=${() => act(async () => { await api.post(`${at}/leave`); session.back(); session.say('All right'); })}/><p class="tiny">With that you say yes to being on the song when ${label(s.host)} publishes it.</p>`
        : s.you === 'wants' ? html`<p class="small mid">${label(s.host)} has been asked.</p><${Push} text="Never mind" look="quiet" onClick=${() => change(() => api.post(`${at}/leave`))}/>`
          : html`<${Push} text="Ask to join" icon="Handshake" onClick=${() => (session.signedIn ? change(() => api.post(`${at}/join`), `${label(s.host)} has been asked`) : session.open('/account'))}/>`}</div>`}<//>`;
}

/** Words for the song, which wait until it is saved the next time. */
const writeWords = (s, w, then) => session.show(({ close }) => {
  const [kind, setKind] = useState(() => w?.heading || 'Verse'), [text, setText] = useState(w?.body || ''), other = s.inStudio && !s.inStudio.you && s.inStudio.who, kinds = KINDS.includes(kind) ? KINDS : [kind, ...KINDS];
  return html`<${SheetBody} title="Your lyrics" about=${other && s.inStudio.live ? `${label(other)} is in the studio. They go into the song when they save or leave.` : 'They go into the song the next time somebody saves it.'}><div class="pad col"><${Chips} inset=${false} options=${kinds} selected=${kinds.indexOf(kind)} onSelect=${(i) => setKind(kinds[i])}/>
    <${Input} value=${text} onInput=${setText} placeholder="Write your part" max=${4000} lines=${9} capitals/><${Push} text=${w ? 'Change it' : 'Send my lyrics'} disabled=${!text.trim()} onClick=${() => act(async () => { await api.put(`/v1/shared/${s.id}/words`, { ...(w && { id: w.id }), heading: kind, body: text.trim() }); close(); then(); session.say('They wait for the next save'); })}/></div><//>`;
});
const readWords = (s) => session.show(() => html`<${SheetBody} title="Lyrics"><div class="sheetlist tall"><p class="words pad">${s.lyrics}</p></div><//>`);
const editNeeds = (s, then) => session.show(({ close }) => {
  const [l, set] = useState(s.needs.map((n) => n.what)), all = [...new Set([...WANTED, ...l])];
  return html`<${SheetBody} title="What you're looking for" about="Up to six things. Whoever takes one is named beside it."><div class="pad col"><div class="hpills">${all.map((w) => html`<button type="button" key=${w} class=${cx('chip', l.includes(w) && 'on')} aria-pressed=${l.includes(w)} onClick=${() => set(l.includes(w) ? l.filter((x) => x !== w) : [...l, w].slice(-6))}>${w}</button>`)}</div><${Push} text="Save" onClick=${() => { close(); then(l); }}/></div><//>`;
});
const earlier = (s, back) => session.show(({ close }) => html`<${SheetBody} title="Earlier versions" about=${s.yours ? 'Bring one back, and it becomes the newest. Nothing in between is lost.' : `${label(s.host)} can bring one of them back.`}><div class="sheetlist">${s.versions.map((v, i) => html`<${MenuRow} key=${v.n} text=${i ? `Version ${v.n}` : `Version ${v.n}, the one you have now`} g="Clock" about=${`${v.who ? label(v.who) : 'Somebody'}, ${ago(v.at)}${v.back ? ', brought back' : ''}`} onClick=${i && s.yours ? () => { close(); ask(`Bring back version ${v.n}?`, `It is how the song was ${ago(v.at)}.`, 'Bring it back', () => back(v.n), false); } : undefined}/>`)}</div><//>`);
