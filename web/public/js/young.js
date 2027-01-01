// Deivox for people under 18, and the page their parent's mail leads to. The server
// decides who sees what (social/worker/src/ages.js); this only shows it. Songs
// here play one at a time and stop: nothing starts by itself, and nothing is
// kept about what was heard.
import { html, useState, useEffect, useLayoutEffect, useRef } from './vendor/preact.js';
import { session, keep, useSession, useStore, useLoad, api, ago, clock, compact, count, hour, wholeDay } from './core.js';
import { cx, Icon, IconButton, Push, Page, Scroll, Tabs, Labeled, Empty, Ready, MenuRow, MoreMenu, SwitchRow, Section, Panel, Bar, Tile, Tiles, Cover, PlayDisc, Waveform, Face, Emblem, InputBar, SheetBody, colorsOf, nameColor, ask } from './look.js';
import { one } from './one.js';
import { useFeatures } from './quiet.js';
import { SongChoices, nameFor, mixed } from './post.js';
import { useLessonsOn } from './lessons.js';

/** What a parent agrees to. A change to it takes a new number here and in ages.js, and is asked again. */
export const WORDS = '2';
const GROUPS = { under_13: 'Under 13', '13_15': '13 to 15', '16_17': '16 or 17' };
const DOT = '\u00a0 ·\u00a0 ';

/** A song in a list, as it is everywhere on Deivox: tap the cover to play it. */
function Song({ s, path, about, children }) {
  useStore(one);
  const on = one.id === s.id && (one.playing || one.loading);
  return html`<div class="row"><${Cover} className="c54" seed=${s.id} peaks=${s.peaks} label=${`${on ? 'Pause' : 'Play'} ${s.title}`} onClick=${() => one.play(s, path)}><${PlayDisc} playing=${on} size=${28}/><//>
    <span class="grow"><span class="title cut">${s.title}</span><span class="small cut">${about ?? `${s.artist}${DOT}${clock(s.durationMs)}`}</span></span>${children}</div>`;
}
const songPath = (s) => `/v1/young/songs/${s.id}/audio`;
/** A song the size of the feed. The picture is drawn from its own sound, never the artist's own. */
function SongCard({ s, onKeep }) {
  useStore(one);
  const here = one.id === s.id, on = here && (one.playing || one.loading), play = () => one.play(s, songPath(s));
  return html`<article class="card song"><div class="band"><span class="who"><${Face} person=${{ handle: s.artist }} size=${44}/><span class="grow"><span class="title cut">${s.artist}</span><span class="tiny" style=${s.ours ? 'color:var(--green)' : ''}>${s.ours ? 'Under 18 too' : 'Clean song'}</span></span></span></div>
    <div class="songbar"><span class="title cut">${s.title}</span><span class="tiny num">${here && one.positionMs > 0 ? `${clock(one.positionMs)} / ${clock(s.durationMs)}` : clock(s.durationMs)}</span></div>
    <div class="art"><${Cover} big seed=${s.id} peaks=${s.peaks} label=${`${on ? 'Pause' : 'Play'} ${s.title}`} onClick=${play}><span class="scrim"/><${PlayDisc} playing=${on} size=${72}/><//><${Waveform} peaks=${s.peaks} seed=${s.id} played=${here ? one.progress : 0} onSeek=${here ? one.seek : null}/></div>
    <div class="foot"><div class="footbar"><button type="button" class=${cx('like', s.saved && 'on')} aria-pressed=${!!s.saved} aria-label=${s.saved ? `Don't keep ${s.title}` : `Keep ${s.title}`} onClick=${onKeep}><${Icon} g=${s.saved ? 'HeartFilled' : 'Heart'} size=${20}/></button><span class="small" style="padding-left:10px">${[s.saved ? 'Kept' : 'Keep it', s.at && ago(s.at)].filter(Boolean).join(DOT)}</span><span class="grow"/><${IconButton} g="Flag" label=${`Report ${s.title}`} color="var(--dim)" onClick=${() => reportIt(s)}/></div></div></article>`;
}
/** What's playing, over the tabs. */
export function YoungMini() {
  useStore(one);
  const s = one.song, busy = one.playing || one.loading;
  return s && html`<div class="mini raised"><${Bar} value=${one.progress} height=${2} back="var(--line)"/><div class="line"><span class="plainb line grow"><${Cover} className="c42" seed=${s.id} peaks=${s.peaks}/><span class="grow"><span class="title cut">${s.title}</span><span class="small cut">${s.artist}</span></span></span>
    <${IconButton} g=${busy ? 'Pause' : 'Play'} label=${busy ? 'Pause' : 'Play'} icon=${24} onClick=${one.toggle}/><${IconButton} g="Close" label="Stop" color="var(--dim)" icon=${20} onClick=${one.stop}/></div></div>`;
}

/** /shelf: songs without an account. */
export function ShelfPage() {
  const load = useLoad('shelf', () => api.get('/v1/shelf'));
  useEffect(() => one.stop, []);
  const report = s => ask('Report this song?', 'It will come off the shelf until someone checks it. No account or personal details are needed.', 'Report song', () => session.call(async () => { await api.post(`/v1/shelf/${s.id}/report`); if (one.id === s.id) one.stop(); load.again(); session.say('Thank you for telling us'); }), false);
  return html`<${Page} title="Songs for everyone"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(d) => (!d.on || !d.songs.length
    ? html`<${Empty} g="Music" title="No songs here yet" body="Songs show up here once a person has listened to them and found them right for children."/>`
    : html`<p class="small pad">A person listened to each of these. You don't need an account, and we keep nothing about what you play.</p>${d.songs.map((s) => html`<${Song} key=${s.id} s=${s} path=${`/v1/shelf/${s.id}/audio`}><${IconButton} g="Flag" label=${`Report ${s.title}`} onClick=${() => report(s)}/><//>`)}`)}<//><//><//>`;
}

// With an account ------------------------------------------------------------------

const recheck = () => session.refreshMe();
/** What stands between them and Deivox. */
function Waiting({ young }) {
  const [email, setEmail] = useState(''), [again, setAgain] = useState(false);
  const send = () => session.call(async () => { await api.post('/v1/me/young/parent', { email: email.trim() }); setEmail(''); setAgain(false); await recheck(); session.say('Sent'); });
  const Card = ({ g, title, children }) => html`<div class="youngask"><span class="bigspot"><${Icon} g=${g} size=${32}/></span><h2 class="h1">${title}</h2>${children}</div>`;
  if (young.state === 'closed') return Card({ g: 'Lock', title: "Deivox accounts aren't open to your age group", children: html`<p class="dim mid">The studio still works, and your songs in it stay on this device. Anything you posted is under Me, to keep or delete.</p><p class="small">If your age is wrong, set it right in your Google account, or write to us from Me, "Something isn't working". Please don't send papers.</p>` });
  if (young.state === 'asked' && !again) return Card({ g: 'Check', title: 'We wrote to your parent or guardian', children: html`<p class="dim mid">Ask them to open the mail from Deivox and say yes. It can land in their spam folder. The link works for 7 days.</p><${Push} text="Look again" onClick=${recheck}/><${Push} text="Send it again, or to another address" look="quiet" onClick=${() => setAgain(true)}/>` });
  return Card({ g: 'Group', title: 'Ask a parent or guardian', children: html`<p class="dim mid">We send them a link where they say yes, and decide whether you can post songs and use the chat. We don't keep the address.</p>
    <${Labeled} label="Their email address" type="email" value=${email} onInput=${setEmail} max=${254}/><${Push} text="Send it" disabled=${!/^\S+@\S+\.\S+$/.test(email.trim())} onClick=${send}/>${again && html`<${Push} text="Back" look="quiet" onClick=${() => setAgain(false)}/>`}<p class="small">The studio is open while you wait.</p>` });
}

const LISTS = [['new', 'New'], ['picked', 'Picked'], ['saved', 'Kept']];
export function YoungSongs() {
  useSession();
  const lessons = useLessonsOn(), y = session.me?.young, open = y?.state === 'open', [list, setList] = useState('new'), [more, setMore] = useState({});
  const load = useLoad(open ? `young-${list}` : null, () => api.get(`/v1/young/songs?list=${list}`)), extra = more[list];
  const next = extra ? extra.next : load.value?.next, all = [...(load.value?.songs ?? []), ...(extra?.songs ?? [])];
  const keepIt = (s) => session.call(async () => { const on = !s.saved; await api.set(`/v1/young/songs/${s.id}/save`, on); s.saved = on; session.kept.delete('young-saved'); session.emit(); });
  const further = () => session.call(async () => { const r = await api.get(`/v1/young/songs?list=${list}&before=${next}`); setMore((o) => ({ ...o, [list]: { songs: [...(o[list]?.songs ?? []), ...r.songs], next: r.next } })); });
  return html`<div class="feedlayout"><div class="page"><header class="home"><h1>Feed</h1>${lessons && html`<${Push} text="How it works" look="fame" icon="Help" small onClick=${() => session.open('/lessons')}/>`}<span class="grow"/><${IconButton} g="Shield" label="Stay safe" icon=${23} onClick=${staySafe}/></header>${!open ? html`<${Scroll}><${Waiting} young=${y ?? { state: 'closed' }}/><//>` : html`
    <${Tabs} options=${LISTS.map((l) => l[1])} selected=${LISTS.findIndex((l) => l[0] === list)} onSelect=${(i) => setList(LISTS[i][0])}/>
    <${Scroll} key=${list} className="feed" again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${() => html`${all.map((s) => html`<${SongCard} key=${s.id} s=${s} onKeep=${() => keepIt(s)}/>`)}
      ${!all.length && html`<${Empty} g=${list === 'saved' ? 'Heart' : 'Music'} title=${list === 'saved' ? 'Nothing kept yet' : "It's quiet in here"} body=${list === 'saved' ? 'Tap the heart on a song. Only you see what you keep.' : 'New songs show up here as soon as somebody posts one.'}/>`}${next && html`<div class="pad gapy"><${Push} text="More" look="quiet" onClick=${further}/></div>`}`}<//><//>`}</div></div>`;
}
const DANGER = 'In danger right now? Call 911, or your own emergency number outside the US.';
/** What to do, one tap away from everywhere: the lesson where there is one, or the words. */
const staySafe = () => session.show(({ close }) => html`<${SheetBody} title="Stay safe" about=${`Never say who you are or where you live. If something feels wrong, stop answering and tell a grown-up you trust. ${DANGER}`}><div class="pad col"><${SafeLesson} close=${close}/><${Push} text="Close" look="quiet" onClick=${close}/></div><//>`);
const SafeLesson = ({ close }) => useLessonsOn() && html`<${Push} text="Show me how to report" onClick=${() => { close?.(); session.open('/lessons/report'); }}/>`;
// Said in their words. What the team gets is one of its own reasons, with the words beside it.
const ASKS = ['harassment', 'It asks who I am or where I live'], WHY = [['harassment', 'It scares me, or bullies somebody'], ['sexual', 'It is sexual'], ['hate', 'It is hateful'], ['violence', 'It is violent'], ['self_harm', 'It is about hurting yourself'], ['other', 'Something else']];
/** One tap says what is wrong and sends it. Then: what to do now. [hide] makes whoever wrote it go away. */
const reportIt = (s, targetType = 'track', hide = null) => session.show(({ close }) => html`<${SheetBody} title="What's wrong with it?" about="A person looks at it. Nobody hears who said so."><div class="pad col">${[...(hide ? [ASKS] : []), ...WHY].map(([reason, text]) => html`<${Push} key=${text} text=${text} look="quiet" onClick=${() => { close(); session.guarded(async () => { await api.post('/v1/reports', { targetType, targetId: s.id, reason, note: text }); if (one.id === s.id) one.stop(); reported(reason, hide, s.by); }); }}/>`)}</div><//>`);
const reported = (reason, hide, by) => session.show(({ close }) => html`<${SheetBody} title="Thank you. We got it" about=${`${reason === 'self_harm' ? 'If you or a friend want to hurt yourselves, call or text 988 in the US. ' : ''}If it scared you, tell your parent or another grown-up you trust. You did nothing wrong. ${DANGER}`}><div class="pad col">${hide && html`<${Push} text=${`Hide everything from ${by}`} onClick=${() => { close(); hide(); }}/>`}<${Push} text="Done" look="quiet" onClick=${close}/></div><//>`);

export function YoungMe() {
  useSession();
  const p = session.me, load = useLoad('young-mine', () => api.get('/v1/young/mine')), songs = load.value?.songs ?? [];
  const drop = (s) => ask(`Delete “${s.title}”?`, 'It is deleted for good. The song in the studio stays.', 'Delete it', () => session.guarded(async () => { await api.delete(`/v1/young/songs/${s.id}`); load.again(); }));
  const lessons = useLessonsOn(), [tab, setTab] = useState(0), [a, b] = colorsOf(p.handle), y = p.young, open = y?.state === 'open';
  const save = (s) => Object.assign(document.createElement('a'), { href: songPath(s), download: `${s.title}.ogg` }).click();
  return html`<div class="page"><${Scroll} className="artistpage" again=${load.again} busy=${load.busy}>
    <div class="head"><div class="banner" style=${`background:linear-gradient(135deg,#${a}8C,var(--bg),#${b}59)`}/><div class="shade"/><div class="headtop"><span class="title grow cut">@${p.handle}</span></div>
      <div class="headmid"><span class="facewrap"><${Face} person=${{ handle: p.handle, displayName: p.displayName }} size=${100} ring="var(--accent)"/></span><div class="grow"><h1 class="h1 cut">${p.displayName || p.handle}</h1><p class="small">${open ? 'Only people under 18 hear your songs' : 'Waiting for a parent'}</p></div></div></div>
    <${Tiles}><${Tile} value=${compact(songs.length)} label="songs" icon="Music" color="#9E8CFF"/><${Tile} value=${compact(songs.reduce((n, s) => n + (s.plays || 0), 0))} label="plays" icon="Play" color="var(--warn)"/><${Tile} value=${y?.mayPost ? 'On' : 'Off'} label="posting" icon="Upload" color="var(--green)"/><${Tile} value=${y?.mayChat ? 'On' : 'Off'} label="chat" icon="Chat" color="var(--on)"/><//>
    <${Tabs} options=${['Songs', 'Account']} selected=${tab} onSelect=${setTab}/>
    ${tab === 0 ? html`${y?.mayPost && songs.length > 0 && html`<div class="pad gapy"><${Push} text="Post a song" icon="Upload" onClick=${() => session.open('/young-post')}/></div>`}<${Ready} load=${load}>${() => (songs.length ? songs.map((s) => html`<${Song} key=${s.id} s=${s} path=${songPath(s)} about=${s.paused ? 'Hidden while someone looks at a report' : `${count(s.plays || 0, 'play')}${DOT}${clock(s.durationMs)}`}><${MoreMenu} g="Dots" color="var(--dim)" size=${38} items=${[['Save it on this device', () => save(s)], ['!Delete', () => drop(s)]]}/><//>`)
      : html`<${Empty} g="Music" title="Nothing posted yet" body=${y?.mayPost ? 'Export a mix in the studio, or pick a file from any app.' : 'The studio is yours. Your parent or guardian can switch posting on.'} action=${y?.mayPost ? 'Post a song' : 'Open the studio'} onAction=${() => (y?.mayPost ? session.open('/young-post') : session.select('studio'))}/>`)}<//>`
    : html`${lessons && html`<${MenuRow} text="How Deivox works" g="Help" about="Lessons in pictures" arrow href="/lessons"/>`}<${MenuRow} text="Stay safe and report" g="Shield" about="What to do when something feels wrong" onClick=${staySafe}/>${open && html`<p class="small pad gapy">Nobody can write to you privately, follow you or comment on your songs. Your parent or guardian decides whether you can post and use the chat. They can get a new link for that at ${location.host}/parent.</p>`}
      ${y?.mayChat && html`<${MenuRow} text="Show everyone in the chat again" g="Eye" about="Brings back people you hid" onClick=${() => session.guarded(async () => { await api.delete('/v1/young/hidden'); session.say('Everyone shows again'); })}/>`}
      <${MenuRow} text="Sign-in and safety" g="Shield" about="Password, two-step sign-in, devices" arrow href="/security"/>
      <${MenuRow} text="House rules" g="Lyrics" onClick=${() => window.open('/rules', '_blank', 'noopener')}/><${MenuRow} text="Privacy" g="Lock" onClick=${() => window.open('/privacy', '_blank', 'noopener')}/><${MenuRow} text="Something isn't working" g="Flag" arrow href="/problem"/>
      <${MenuRow} text="Sign out" g="Leave" onClick=${session.signout}/><${MenuRow} text="Delete my account" g="Trash" color="#FF8A8F" onClick=${() => ask('Delete your account?', 'Your account and every song you posted are deleted for good. Songs in the studio stay on this device.', 'Delete it all', session.deleteAccount)}/>`}<div class="tail"/><//></div>`;
}

export function YoungPostPage({ params }) {
  useSession();
  const [m, setM] = useState(() => { const h = session.handed.get(params.get('with')); return h ? (h.key ? h : mixed(h)) : null; }), [f, set] = useState({ title: m ? nameFor(m.song).slice(0, 60) : '', mine: false, clean: false, safe: false }), [busy, setBusy] = useState(''), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  if (!m) return html`<${Page} title="Post a song" close><${Scroll}><div class="gapy"><${SongChoices} onPick=${(x) => { setM(x); set((o) => ({ ...o, title: nameFor(x.song).slice(0, 60) })); }}/></div><//><//>`;
  const go = async () => {
    setBusy('Getting it ready');
    try {
      const { make } = await import('./encode.js');
      const made = await make(await m.blob(), false, { progress: (x) => setBusy(`Getting it ready ${Math.floor(x * 100)}%`) }).catch((e) => { session.say(e.message); return null; });
      if (made) await session.guarded(async () => {
        setBusy('Sending it');
        const { audioUpload } = await api.post('/v1/young/songs', { title: f.title.trim(), durationMs: made.durationMs, peaks: made.peaks, beatId: m.beat?.id, agreed: true });
        await api.upload(audioUpload, made.song, 'audio/ogg', (x) => setBusy(`Sending it ${Math.floor(x * 100)}%`));
        session.kept.delete('young-mine'); session.back(); session.say("It's out");
      });
    } finally { setBusy(''); }
  };
  return html`<${Page} title="Post a song" close><${Scroll} className="form"><button type="button" class="deskrow" onClick=${() => setM(null)}><${Icon} g="Mic" color="var(--on)"/><span class="title grow cut">${m.song}</span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>
      <p class="small">Only other people under 18 on Deivox can hear it, and they see your handle. Nobody can comment. If somebody reports it, it comes down until a person has looked.</p><${Labeled} label="Title" value=${f.title} onInput=${on('title')} max=${60} capitals/>
      <${SwitchRow} bare text="I made this song" about="Or everyone who did said yes" on=${f.mine} onChange=${on('mine')}/><${SwitchRow} bare text="No explicit words" on=${f.clean} onChange=${on('clean')}/>
      <${SwitchRow} bare text="Nothing says who or where I am" about="No full names, school, street or phone number in it" on=${f.safe} onChange=${on('safe')}/><//>
    <div class="bottom"><${Push} text=${busy || 'Post it'} disabled=${!!busy || !f.title.trim() || !(f.mine && f.clean && f.safe)} onClick=${go}/></div><//>`;
}

// The chat ---------------------------------------------------------------------------

export function YoungChat() {
  useSession();
  const may = session.me?.young?.mayChat, rooms = useLoad(may ? 'young-rooms' : null, () => api.get('/v1/young/rooms')), list = rooms.value?.rooms ?? [];
  const [at, setAt] = useState(null), room = at ?? list[0]?.id;
  const here = list.find((r) => r.id === room);
  if (!may) return html`<${Page} title="Chat" root><${Scroll}><${Empty} g="Lock" title="The chat is off" body="Your parent or guardian can switch it on."/><//><//>`;
  if (!keep.get('chatSafe')) return html`<${Page} title="Chat" root><${Scroll}><${BeforeChat}/><//><//>`;
  if (!here) return html`<${Page} title="Chat" root><${Scroll} again=${rooms.again} busy=${rooms.busy}><${Ready} load=${rooms}>${() => html`<${Empty} g="Chat" title="No room is open" body="Look again later."/>`}<//><//><//>`;
  return html`<div class="page chatpage youngchat"><header class="topbar talk"><span class="who"><${Emblem} name=${here.name} size=${42} glyph="Globe"/><span class="grow"><span class="title cut">${here.name}</span><span class="tiny">Filtered chat</span></span></span></header>
    ${list.length > 1 && html`<${Tabs} options=${list.map((r) => r.name)} selected=${list.indexOf(here)} onSelect=${(i) => setAt(list[i].id)}/>`}<${Room} key=${room} id=${room}/></div>`;
}
/** Comes up once on a device, before anything of the chat is seen. */
const BeforeChat = () => html`<div class="youngask"><span class="bigspot"><${Icon} g="Shield" size=${32} color="var(--warn)"/></span><h2 class="h1">Before you chat</h2>
  ${[['Lock', 'Keep who you are to yourself', 'No full name, age, school, street or phone number.'], ['Group', 'Grown-ups write here too', 'Keep it about music. Nobody here needs your photo or a private talk.'], ['Flag', 'Tap a message to report it', 'You can hide whoever wrote it, too. Nobody hears it was you.'], ['Heart', 'Feels wrong? Tell a grown-up', `Your parent, or anybody you trust. ${DANGER}`]].map(([g, t, about]) => html`<div class="line" key=${t}><${Icon} g=${g} size=${22} color="var(--on)"/><span class="grow"><b class="title">${t}</b><span class="small">${about}</span></span></div>`)}
  <${Push} text="Got it, open the chat" onClick=${() => { keep.set('chatSafe', true); session.emit(); }}/><${LessonLink}/></div>`;
const LessonLink = () => useLessonsOn() && html`<${Push} text="Show me how to report" look="quiet" onClick=${() => session.open('/lessons/report')}/>`;
function Room({ id }) {
  const path = `/v1/young/rooms/${id}/messages`, load = useLoad(`young-room-${id}`, () => api.get(path)), [text, setText] = useState(''), [older, setOlder] = useState(null);
  useEffect(() => { const t = setInterval(() => { if (!document.hidden) load.again(); }, 10_000); return () => clearInterval(t); }, []);
  const now = load.value?.messages ?? [], all = [...(older?.messages ?? []).filter((m) => !now.some((x) => x.id === m.id)), ...now], next = older ? older.next : load.value?.next;
  const [busy, setBusy] = useState(false), say = async () => { setBusy(true); await session.call(async () => { await api.post(path, { body: text.trim() }); setText(''); load.again(); }); setBusy(false); };
  const more = () => session.call(async () => { const r = await api.get(`${path}?before=${next}`); setOlder({ messages: [...r.messages, ...(older?.messages ?? [])], next: r.next }); });
  const hide = (m) => session.guarded(async () => { await api.put(`${path}/${m.id}/hide`); setOlder(null); load.again(); session.say('Hidden. They no longer see what you write either'); });
  const on = (m) => session.show(({ close }) => html`<${SheetBody} title=${m.mine ? 'Your message' : m.by} about=${m.body}><div class="pad col">${m.mine
    ? html`<${Push} text="Delete it" look="danger" onClick=${() => { close(); session.guarded(async () => { await api.delete(`${path}/${m.id}`); load.again(); }); }}/>`
    : html`<${Push} text="Report it" look="danger" onClick=${() => { close(); reportIt(m, 'room_message', () => hide(m)); }}/><${Push} text=${`Hide everything from ${m.by}`} look="quiet" onClick=${() => { close(); hide(m); }}/>`}</div><//>`);
  // It stays at the newest line, unless somebody reads further up.
  const el = useRef(null), far = useRef(0), last = all[all.length - 1];
  const down = () => { const e = el.current; if (e) e.scrollTop = e.scrollHeight - e.clientHeight - far.current; };
  useLayoutEffect(() => { if (far.current < 160 || last?.mine) far.current = 0; down(); }, [last?.id]);
  useLayoutEffect(down, [all.length]);
  useEffect(() => { const e = el.current, r = new ResizeObserver(down); r.observe(e); return () => r.disconnect(); }, []);
  return html`<button type="button" class="strip" onClick=${staySafe}><${Icon} g="Shield" size=${20} color="var(--warn)"/><span class="grow small bright youngsafe">Grown-ups write here too. Never say your age or where you live.</span><${Icon} g="Right" size=${17} color="var(--dim)"/></button>
    <div class="scroll talking" ref=${el} onScroll=${(e) => { const x = e.currentTarget; far.current = x.scrollHeight - x.scrollTop - x.clientHeight; }}>${!load.value ? html`<${Ready} load=${load}>${() => null}<//>` : !all.length ? html`<${Empty} g="Chat" title="Nothing here yet" body="Say what you're working on."/>` : html`${next && html`<div class="pad gapy"><${Push} small text="Earlier" look="quiet" onClick=${more}/></div>`}${all.map((m, i) => {
      const b = all[i - 1], first = !b || b.by !== m.by || !!b.mine !== !!m.mine || m.at - b.at > 5 * 60_000;
      return html`<div key=${m.id}>${(!b || wholeDay(b.at) !== wholeDay(m.at)) && html`<p class="tiny dayline">${wholeDay(m.at)}</p>`}<div class=${cx('bubble', m.mine && 'mine', first && 'first')}>${!m.mine && (first ? html`<${Face} person=${{ handle: m.by }} size=${34} className="topface"/>` : html`<span class="noface"/>`)}<div class="bcol"><button type="button" class="bub" onClick=${() => on(m)}>${!m.mine && first && html`<p class="line"><b class="small strong cut" style=${`color:${nameColor(m.by)}`}>${m.by}</b></p>`}<span class="youngsaid">${m.body}</span><p class="when">${hour(m.at)}</p></button></div></div></div>`;
    })}`}</div>
    <${InputBar} value=${text} onInput=${setText} placeholder="Message" max=${400} disabled=${busy} onSend=${say}/>`;
}

// For a parent: the link in the mail -----------------------------------------------------

export const COVERS = [
  'I am their parent or legal guardian, and I am 18 or over.',
  'They get a Deivox account that hears songs and uses the studio. Nobody can write to them privately, follow them or comment on their songs, and there is nothing to buy.',
  'They hear songs by others under 18, and songs by grown-ups that are not marked explicit. Nobody at Deivox listens to those songs first.',
  'Posting songs is off until I switch it on. Only others under 18 on Deivox can hear them.',
  'The chat is off until I switch it on. It is in the open rooms of Deivox, where grown-ups write too. A word filter leaves out links, contact details and explicit words. It misses things, and it cannot tell who somebody really is.',
  'Deivox keeps their handle, a scrambled password, their age group, the songs they keep and post, and what they write in the chat. Their birthday is not kept. My email address is kept only in a scrambled form.',
  'I can change any of this, take my yes back or delete the account at any time.',
];
// Out of the address bar at once, so that it isn't passed on with it. This one tab keeps it, because a phone loads a tab again when somebody comes back to it.
const KEPT = 'dvx.parent';
let key = location.pathname.startsWith('/parent') ? /[#&]k=([\w-]+)/.exec(location.hash)?.[1] ?? null : null;
if (key) { history.replaceState(history.state, '', location.pathname); try { sessionStorage.setItem(KEPT, key); } catch {} }
else if (location.pathname.startsWith('/parent')) try { key = sessionStorage.getItem(KEPT); } catch {}
const forget = () => { key = null; try { sessionStorage.removeItem(KEPT); } catch {} };
const asParent = (path, more = {}) => api.post(path, { key, ...more });

function NewLink({ over }) {
  const [f, set] = useState({ handle: '', email: '' }), on = (k) => (v) => set((o) => ({ ...o, [k]: v })), [sent, setSent] = useState(false);
  const go = () => session.call(async () => { await api.post('/v1/parent/link', { handle: f.handle.trim(), email: f.email.trim() }); setSent(true); });
  return sent ? html`<${Panel}><b class="title">Look in your mail</b><p class="small">If that address said yes for that name, a new link is on its way. Look in the spam folder too.</p><//>`
    : html`<${Panel}><b class="title">${over ? "This link doesn't work any more" : 'Open the link from our mail'}</b><p class="small">${over ? 'It is older than 7 days, a newer mail took its place, or the account is gone. Look for a newer mail from us. If there is none, get a new link here.' : "It works for 7 days. If it's over, get a new one here."}</p><${Labeled} label="Their name on Deivox" value=${f.handle} onInput=${on('handle')} max=${31}/><${Labeled} label="Your email address" type="email" value=${f.email} onInput=${on('email')} max=${254}/><${Push} text="Send me a new link" disabled=${!f.handle.trim() || !/^\S+@\S+\.\S+$/.test(f.email.trim())} onClick=${go}/><//>`;
}
export function ParentPage() {
  const load = useLoad(key ? 'parent-link' : null, async () => { try { return await asParent('/v1/parent/look'); } catch (e) { if (e.code === 'bad_link') return { over: true }; throw e; } }), d = load.value, [yes, setYes] = useState(false), [may, setMay] = useState({ mayPost: false, mayChat: false }), [over, setOver] = useState('');
  useEffect(() => () => session.kept.delete('parent-link'), []);
  const say = (more) => session.call(async () => { const first = !d.yes; load.set(await asParent('/v1/parent/say', { agreed: true, words: WORDS, mayPost: d.mayPost, mayChat: d.mayChat, ...more })); session.say(first ? 'Thank you. The account is open' : 'Changed'); });
  const end = (what, said) => session.call(async () => { await asParent(what); forget(); session.kept.delete('parent-link'); setOver(said); });
  const wrong = () => ask("You're not their parent?", "The account stays closed, and Deivox won't write to this address again.", "I'm not their parent", () => end('/v1/parent/no', "Thank you. We won't write to you again"));
  if (over) return html`<${Page} title="For parents" className="narrow"><${Scroll}><${Empty} g="Check" title=${over} body="You can close this page."/><//><//>`;
  if (!key) return html`<${Page} title="For parents" className="narrow"><${Scroll} className="gaps"><${NewLink}/><//><//>`;
  const switches = (v, set) => html`<${SwitchRow} bare text="May post songs" about="Only others under 18 on Deivox can hear them" on=${v.mayPost} onChange=${(x) => set({ mayPost: x })}/><${SwitchRow} bare text="May use the chat" about="Open rooms with grown-ups in them, behind a word filter" on=${v.mayChat} onChange=${(x) => set({ mayChat: x })}/>`;
  return html`<${Page} title="For parents" className="narrow"><${Scroll} className="gaps">${d?.over ? html`<${NewLink} over/>` : html`<${Ready} load=${load}>${() => (!d.yes
    ? html`<${Panel}><b class="title">@${d.handle} wants to join Deivox</b><p class="small">They said they are ${GROUPS[d.group] ?? 'under 18'}. Deivox is for recording and sharing music. Nothing opens unless you say yes.</p>${d.on ? null : html`<p class="small">Accounts for this age group are closed right now.</p>`}<//>
      ${d.on && html`<${Panel}><b class="title">What your yes covers</b><ul class="small" style="margin:0;padding-left:18px;display:grid;gap:6px">${COVERS.map((t) => html`<li key=${t}>${t}</li>`)}</ul>${switches(may, (x) => setMay((o) => ({ ...o, ...x })))}<${SwitchRow} bare text="All of this is right, and I say yes" on=${yes} onChange=${setYes}/><${Push} text="Say yes" disabled=${!yes} onClick=${() => say(may)}/><//>`}
      <div class="pad"><${Push} text="I'm not their parent" look="quiet" onClick=${wrong}/></div>`
    : html`<${Panel}><b class="title">@${d.handle}, ${GROUPS[d.group] ?? 'under 18'}</b><p class="small">You said yes on ${new Date(d.agreedAt).toLocaleDateString()}.</p>${switches(d, say)}<//>
      ${d.songs.length > 0 && html`<${Panel}><b class="title">${count(d.songs.length, 'song')} posted</b><p class="small">${d.songs.join(', ')}</p><//>`}
      <div class="pad col"><${Push} text="Take back my yes" look="quiet" onClick=${() => ask('Take back your yes?', 'Their account waits for a parent again. Their songs and messages come down.', 'Take it back', () => end('/v1/parent/back', 'Taken back'))}/><${Push} text="Delete the account" look="danger" onClick=${() => ask(`Delete @${d.handle}?`, 'The account and everything they posted are deleted for good. Songs in their studio stay on their device.', 'Delete it all', () => end('/v1/parent/delete', 'Deleted'))}/><${Push} text="I'm not their parent" look="quiet" onClick=${wrong}/></div>`)}<//>`}<//><//>`;
}

// For the owner --------------------------------------------------------------------------

export function YoungPeoplePage() {
  useSession();
  const load = useLoad('young-people', () => api.get('/v1/admin/young')), back = (p) => session.guarded(async () => { load.set(await api.post('/v1/admin/young', { handle: p.handle, ok: false })); session.say('Sent back'); });
  return html`<${Page} title="Young people"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(d) => (d.people.length ? html`<p class="small pad">A yes comes from whoever reads the address they gave. Nobody has checked that it's a parent. Send somebody back if you doubt it. Don't ask for papers.</p>${d.people.map((p) => html`<${Panel} key=${p.handle}><b class="title">@${p.handle}, ${GROUPS[p.group]}</b><p class="small">${p.open ? `Said yes on ${new Date(p.agreedAt).toLocaleDateString()}. Posting is ${p.mayPost ? 'on' : 'off'}, the chat is ${p.mayChat ? 'on' : 'off'}.` : 'Waits for an answer.'}</p>
      <${Push} text="Send them back" look="quiet" onClick=${() => ask(`Send @${p.handle} back?`, 'Their account waits for a parent again. Their songs and messages come down.', 'Send back', () => back(p))}/><//>`)}`
    : html`<${Empty} g="Group" title="Nobody here" body=${d.on ? 'Accounts of people of 13 to 17 show up here.' : 'Accounts for people under 18 are switched off.'}/>`)}<//><//><//>`;
}
const shelfIt = (t) => ask('Put it on the shelf for children?', 'Anybody hears it there without an account, children too. Only when you listened to all of it: no explicit words, nothing sexual, no drugs or weapons, nothing about where someone lives.', 'I heard it all, put it there', () => session.guarded(async () => { await api.put(`/v1/shelf/${t.id}`, { heard: true }); session.kept.delete('shelf'); session.say("It's on the shelf"); }), false);
const unshelfIt = (t) => session.guarded(async () => { await api.delete(`/v1/shelf/${t.id}`); session.kept.delete('shelf'); session.say("It's off the shelf"); });
/** Among the team's tools for a song, for the admin and the owner, while the shelf is on. */
export function ShelfRow({ t, close }) {
  const on = useFeatures().ages?.shelf && session.me?.team > 1, there = useLoad(on ? 'shelf' : null, () => api.get('/v1/shelf')).value?.songs.some((s) => s.id === t.id);
  if (!on || !t || (t.explicit && !there)) return null;
  return there ? html`<${MenuRow} text="Take it off the shelf for children" g="Close" onClick=${() => { close(); unshelfIt(t); }}/>` : html`<${MenuRow} text="Put it on the shelf for children" g="Library" about="Only after listening to all of it" onClick=${() => { close(); shelfIt(t); }}/>`;
}
