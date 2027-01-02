// Deivox for people under 18, and the page their parent's mail leads to. The server
// decides who sees what (social/worker/src/ages.js); this only shows it. Songs
// here play one at a time and stop: nothing starts by itself, and nothing is
// kept about what was heard.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, Store, useSession, useStore, useLoad, api, ago, count } from './core.js';
import { Icon, IconButton, Push, TextAction, Page, Scroll, Labeled, Empty, Ready, MenuRow, SwitchRow, Section, Panel, SheetBody, ask } from './look.js';
import { useFeatures } from './quiet.js';
import { SongChoices, nameFor } from './post.js';

/** What a parent agrees to. A change to it takes a new number here and in ages.js, and is asked again. */
export const WORDS = '2';
const GROUPS = { under_13: 'Under 13', '13_15': '13 to 15', '16_17': '16 or 17' };
const clock = (ms) => `${Math.floor(ms / 60000)}:${String(Math.floor(ms / 1000) % 60).padStart(2, '0')}`;

/** Plays one song and stops. In a Safari that doesn't know Ogg it is turned into something that does. */
class One extends Store {
  id = null; busy = false; el = null; #url = null; #turn = 0;
  async play(id, path) {
    if (this.id === id && !this.busy) return this.stop();
    this.stop();
    const turn = ++this.#turn, el = this.el ??= Object.assign(new Audio(), { onended: () => this.stop() });
    this.id = id; this.busy = true; this.emit();
    try {
      if (el.canPlayType('audio/ogg; codecs=opus')) el.src = path;
      else {
        const [{ oggToCaf }, r] = await Promise.all([import('./caf.js'), fetch(path)]);
        if (!r.ok) throw new Error('no song');
        const bytes = new Uint8Array(await r.arrayBuffer());
        if (turn !== this.#turn) return;
        el.src = this.#url = URL.createObjectURL(new Blob([oggToCaf(bytes)], { type: 'audio/x-caf' }));
      }
      await el.play();
      if (turn === this.#turn) { this.busy = false; this.emit(); }
    } catch { if (turn === this.#turn) { this.stop(); session.say("Couldn't play that song"); } }
  }
  stop = () => { this.#turn++; if (this.el) { this.el.pause(); this.el.removeAttribute('src'); } if (this.#url) URL.revokeObjectURL(this.#url); this.#url = null; this.id = null; this.busy = false; this.emit(); };
}
export const one = new One();
session.leaving.push(one.stop);

const Song = ({ s, path, children }) => { useStore(one); const on = one.id === s.id; return html`<${Panel}><div class="line"><img src=${`/v1/looks/${s.look}`} alt="" width="56" height="56" style="border-radius:12px;flex:none"/><span class="grow"><b class="title cut">${s.title}</b><span class="small cut">${s.artist}, ${clock(s.durationMs)}</span></span>${children}<${IconButton} g=${on ? 'Pause' : 'Play'} label=${on ? `Stop ${s.title}` : `Play ${s.title}`} onClick=${() => one.play(s.id, path)}/></div><//>`; };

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
  if (young.state === 'closed') return html`<${Panel}><b class="title">Deivox accounts aren't open to your age group</b><p class="small">The studio still works, and your songs in it stay on this device. Anything you posted is under Me, to keep or delete.</p><p class="small">If your age is wrong, set it right in your Google account, or write to us from Me, "Something isn't working". Please don't send papers.</p><//>`;
  if (young.state === 'asked' && !again) return html`<${Panel}><b class="title">We wrote to your parent or guardian</b><p class="small">Ask them to open the mail from Deivox and say yes. It can land in their spam folder. The link works for 7 days.</p><${Push} text="Look again" onClick=${recheck}/><${Push} text="Send it again, or to another address" look="quiet" onClick=${() => setAgain(true)}/><//>`;
  return html`<${Panel}><b class="title">Ask a parent or guardian</b><p class="small">Type in their email address. We send them a link where they say yes, and decide whether you can post songs and use the chat. We don't keep the address.</p>
    <${Labeled} label="Their email address" type="email" value=${email} onInput=${setEmail} max=${254}/><${Push} text="Send it" disabled=${!/^\S+@\S+\.\S+$/.test(email.trim())} onClick=${send}/>${again && html`<${Push} text="Back" look="quiet" onClick=${() => setAgain(false)}/>`}<//>`;
}

const LISTS = [['new', 'New'], ['picked', 'Picked'], ['saved', 'Kept']];
export function YoungSongs() {
  useSession();
  const y = session.me?.young, open = y?.state === 'open', [list, setList] = useState('new'), [more, setMore] = useState({});
  const load = useLoad(open ? `young-${list}` : null, () => api.get(`/v1/young/songs?list=${list}`)), extra = more[list];
  const next = extra ? extra.next : load.value?.next, all = [...(load.value?.songs ?? []), ...(extra?.songs ?? [])];
  const keepIt = (s) => session.call(async () => { const on = !s.saved; await api.set(`/v1/young/songs/${s.id}/save`, on); s.saved = on; session.kept.delete('young-saved'); session.emit(); });
  const further = () => session.call(async () => { const r = await api.get(`/v1/young/songs?list=${list}&before=${next}`); setMore((o) => ({ ...o, [list]: { songs: [...(o[list]?.songs ?? []), ...r.songs], next: r.next } })); });
  return html`<${Page} title="Songs"><${Scroll} className="gaps" again=${open && load.again} busy=${load.busy}>${!open ? html`<${Waiting} young=${y ?? { state: 'closed' }}/>` : html`
    <div class="pad line" role="tablist">${LISTS.map(([k, name]) => html`<${Push} small key=${k} text=${name} look=${list === k ? 'main' : 'quiet'} onClick=${() => setList(k)}/>`)}</div>
    <${Ready} load=${load}>${() => html`${all.map((s, i) => html`${list === 'new' && s.ours !== all[i - 1]?.ours && html`<${Section} key=${`h${s.id}`} text=${s.ours ? 'From people your age' : 'More clean songs'}/>`}<${Song} key=${s.id} s=${s} path=${`/v1/young/songs/${s.id}/audio`}><${IconButton} g=${s.saved ? 'HeartFilled' : 'Heart'} label=${s.saved ? `Don't keep ${s.title}` : `Keep ${s.title}`} onClick=${() => keepIt(s)}/><${IconButton} g="Flag" label=${`Report ${s.title}`} onClick=${() => reportIt(s)}/><//>`)}
      ${!all.length && html`<${Empty} g="Music" title=${list === 'saved' ? 'Nothing kept yet' : 'No songs yet'} body=${list === 'saved' ? 'Tap the heart on a song. Only you see what you keep.' : 'New songs show up here.'}/>`}${next && html`<div class="pad"><${Push} text="More" look="quiet" onClick=${further}/></div>`}`}<//>`}<//><//>`;
}
const WHY = [['sexual', 'Sexual'], ['violence', 'Violent'], ['hate', 'Hateful'], ['harassment', 'It bullies someone'], ['self_harm', 'It is about hurting yourself'], ['other', 'Something else']];
const reportIt = (s, targetType = 'track') => session.show(({ close }) => html`<${SheetBody} title="What's wrong with it?" about="A person looks at it. Nobody hears who said so."><div class="pad col">${WHY.map(([reason, text]) => html`<${Push} key=${reason} text=${text} look="quiet" onClick=${() => { close(); session.guarded(async () => { await api.post('/v1/reports', { targetType, targetId: s.id, reason }); session.say('Thank you. A person looks at it'); }); }}/>`)}</div><//>`);

export function YoungMe() {
  useSession();
  const p = session.me, load = useLoad('young-mine', () => api.get('/v1/young/mine')), songs = load.value?.songs ?? [];
  const drop = (s) => ask(`Delete “${s.title}”?`, 'It is deleted for good. The song in the studio stays.', 'Delete it', () => session.guarded(async () => { await api.delete(`/v1/young/songs/${s.id}`); load.again(); }));
  return html`<${Page} title=${`@${p.handle}`}><${Scroll} className="gaps">
    ${p.young?.mayPost && html`<div class="pad"><${Push} text="Post a song" icon="Upload" onClick=${() => session.open('/young-post')}/></div>`}
    ${songs.length > 0 && html`<${Section} text="Your songs"/>${songs.map((s) => html`<${Song} key=${s.id} s=${s} path=${`/v1/young/songs/${s.id}/audio`}><a class="iconb" href=${`/v1/young/songs/${s.id}/audio`} download=${`${s.title}.ogg`} aria-label=${`Save ${s.title} on this device`}><${Icon} g="Download"/></a><${IconButton} g="Trash" label=${`Delete ${s.title}`} onClick=${() => drop(s)}/><//>`)}`}
    ${p.young?.state === 'open' && html`<${Panel}><p class="small">Nobody can write to you privately, follow you or comment on your songs. Your parent or guardian decides whether you can post songs${p.young.mayPost ? '' : ' (off now)'} and use the chat${p.young.mayChat ? '' : ' (off now)'}. They can get a new link for that at ${location.host}/parent.</p><//>`}
    ${p.young?.mayChat && html`<${MenuRow} text="Show everyone in the chat again" g="Eye" about="Brings back people you hid" onClick=${() => session.guarded(async () => { await api.delete('/v1/young/hidden'); session.say('Everyone shows again'); })}/>`}
    <${Section} text="Your account"/><${MenuRow} text="Sign-in and safety" g="Shield" about="Password, two-step sign-in, devices" arrow href="/security"/>
    <${MenuRow} text="House rules" g="Lyrics" onClick=${() => window.open('/rules', '_blank', 'noopener')}/><${MenuRow} text="Privacy" g="Lock" onClick=${() => window.open('/privacy', '_blank', 'noopener')}/><${MenuRow} text="Something isn't working" g="Flag" arrow href="/problem"/>
    <${MenuRow} text="Sign out" g="Leave" onClick=${session.signout}/><${MenuRow} text="Delete my account" g="Trash" color="#FF8A8F" onClick=${() => ask('Delete your account?', 'Your account and every song you posted are deleted for good. Songs in the studio stay on this device.', 'Delete it all', session.deleteAccount)}/><//><//>`;
}

export function YoungPostPage() {
  useSession();
  const [m, setM] = useState(null), [f, set] = useState({ title: '', mine: false, clean: false, safe: false }), [busy, setBusy] = useState(''), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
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
  return html`<${Page} title="Chat"><${Scroll} className="gaps" again=${may && rooms.again} busy=${rooms.busy}>${!may ? html`<${Empty} g="Lock" title="The chat is off" body="Your parent or guardian can switch it on."/>` : html`<${Ready} load=${rooms}>${() => html`
    ${list.length > 1 && html`<div class="pad line" role="tablist">${list.map((r) => html`<${Push} small key=${r.id} text=${r.name} look=${room === r.id ? 'main' : 'quiet'} onClick=${() => setAt(r.id)}/>`)}</div>`}
    ${room ? html`<${Room} key=${room} id=${room}/>` : html`<${Empty} g="Chat" title="No room is open" body="Look again later."/>`}`}<//>`}<//><//>`;
}
function Room({ id }) {
  const path = `/v1/young/rooms/${id}/messages`, load = useLoad(`young-room-${id}`, () => api.get(path)), [text, setText] = useState(''), [older, setOlder] = useState(null);
  useEffect(() => { const t = setInterval(() => { if (!document.hidden) load.again(); }, 10_000); return () => clearInterval(t); }, []);
  const now = load.value?.messages ?? [], all = [...(older?.messages ?? []).filter((m) => !now.some((x) => x.id === m.id)), ...now], next = older ? older.next : load.value?.next;
  const say = () => session.call(async () => { await api.post(path, { body: text.trim() }); setText(''); load.again(); });
  const more = () => session.call(async () => { const r = await api.get(`${path}?before=${next}`); setOlder({ messages: [...r.messages, ...(older?.messages ?? [])], next: r.next }); });
  const on = (m) => session.show(({ close }) => html`<${SheetBody} title=${m.mine ? 'Your message' : m.by} about=${m.body}><div class="pad col">${m.mine
    ? html`<${Push} text="Delete it" look="danger" onClick=${() => { close(); session.guarded(async () => { await api.delete(`${path}/${m.id}`); load.again(); }); }}/>`
    : html`<${Push} text="Report it" look="quiet" onClick=${() => { close(); reportIt(m, 'room_message'); }}/><${Push} text=${`Hide everything from ${m.by}`} look="quiet" onClick=${() => { close(); session.guarded(async () => { await api.put(`${path}/${m.id}/hide`); setOlder(null); load.again(); session.say('Hidden. They no longer see what you write either'); }); }}/>`}</div><//>`);
  return html`<${Panel}><p class="small">Grown-ups write here too. Keep to music, and never say how old you are or where you live. If somebody asks, report it and tell your parent. Links, other apps and explicit words are left out, but a filter misses things.</p><//>
    <${Ready} load=${load}>${() => html`${next && html`<div class="pad"><${Push} small text="Earlier" look="quiet" onClick=${more}/></div>`}
      ${all.length ? all.map((m) => html`<button type="button" class="row menu" key=${m.id} onClick=${() => on(m)} aria-label=${`${m.by}: ${m.body}`}><span class="grow"><span class="small strong">${m.mine ? 'You' : m.by}, ${ago(m.at)}</span><span class="title med" style="overflow-wrap:anywhere;white-space:pre-wrap">${m.body}</span></span></button>`) : html`<${Empty} g="Chat" title="Quiet right now" body="Say what you're working on."/>`}`}<//>
    <form class="pad col" onSubmit=${(e) => { e.preventDefault(); if (text.trim()) say(); }}><${Labeled} label="Your message" value=${text} onInput=${setText} max=${400} capitals/><${Push} text="Send" disabled=${!text.trim()} onClick=${say}/></form>`;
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
  if (over) return html`<${Page} title="For parents"><${Scroll}><${Empty} g="Check" title=${over} body="You can close this page."/><//><//>`;
  if (!key) return html`<${Page} title="For parents"><${Scroll} className="gaps"><${NewLink}/><//><//>`;
  const switches = (v, set) => html`<${SwitchRow} bare text="May post songs" about="Only others under 18 on Deivox can hear them" on=${v.mayPost} onChange=${(x) => set({ mayPost: x })}/><${SwitchRow} bare text="May use the chat" about="Open rooms with grown-ups in them, behind a word filter" on=${v.mayChat} onChange=${(x) => set({ mayChat: x })}/>`;
  return html`<${Page} title="For parents"><${Scroll} className="gaps">${d?.over ? html`<${NewLink} over/>` : html`<${Ready} load=${load}>${() => (!d.yes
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
