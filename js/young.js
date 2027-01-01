// Deivox for people under 18, and for whoever looks after them. The server
// decides who sees what (social/worker/src/ages.js); this only shows it. Songs
// here play one at a time and stop: nothing starts by itself, and nothing is
// kept about what was heard.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, Store, useSession, useStore, useLoad, api, q, count, copy } from './core.js';
import { Icon, IconButton, Push, TextAction, Page, Scroll, Labeled, Empty, Ready, MenuRow, SwitchRow, Section, Panel, SheetBody, ask } from './look.js';
import { useFeatures } from './quiet.js';
import { SongChoices, nameFor } from './post.js';

/** What a parent agrees to. A change to it takes a new number here and in ages.js, and is asked again. */
export const WORDS = '1';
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
  const [code, setCode] = useState(null);
  const make = () => session.guarded(async () => setCode(await api.post('/v1/me/young/code')));
  if (young.state === 'closed') return html`<${Panel}><b class="title">Deivox accounts aren't open to your age group</b><p class="small">The studio still works, and your songs in it stay on this device. Anything you posted is under Me, to keep or delete.</p><p class="small">If your age is wrong, set it right in your Google account, or write to us from Me, "Something isn't working". Please don't send papers.</p><//>`;
  if (young.state === 'check') return html`<${Panel}><b class="title">Almost there</b><p class="small">@${young.parent} said yes. A person at Deivox looks at it before your account opens.</p><${Push} text="Look again" look="quiet" onClick=${recheck}/><//>`;
  return html`<${Panel}><b class="title">Ask a parent or guardian</b><p class="small">They need a Deivox account of their own. Give them this code, and they type it in under Settings, Someone young you look after.</p>
    ${code ? html`<b class="codebox">${code.code}</b><p class="small">It works for an hour, and once.</p><${Push} text="Copy it" look="quiet" icon="Copy" onClick=${async () => { await copy(code.code); session.say('Copied'); }}/>` : html`<${Push} text="Make a code" onClick=${make}/>`}<${Push} text="Look again" look="quiet" onClick=${recheck}/><//>`;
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
    <${Ready} load=${load}>${() => html`${all.map((s) => html`<${Song} key=${s.id} s=${s} path=${`/v1/young/songs/${s.id}/audio`}><${IconButton} g=${s.saved ? 'HeartFilled' : 'Heart'} label=${s.saved ? `Don't keep ${s.title}` : `Keep ${s.title}`} onClick=${() => keepIt(s)}/><${IconButton} g="Flag" label=${`Report ${s.title}`} onClick=${() => reportIt(s)}/><//>`)}
      ${!all.length && html`<${Empty} g="Music" title=${list === 'saved' ? 'Nothing kept yet' : 'No songs yet'} body=${list === 'saved' ? 'Tap the heart on a song. Only you see what you keep.' : 'New songs show up here.'}/>`}${next && html`<div class="pad"><${Push} text="More" look="quiet" onClick=${further}/></div>`}`}<//>`}<//><//>`;
}
const WHY = [['sexual', 'Sexual'], ['violence', 'Violent'], ['hate', 'Hateful'], ['harassment', 'It bullies someone'], ['self_harm', 'It is about hurting yourself'], ['other', 'Something else']];
const reportIt = (s) => session.show(({ close }) => html`<${SheetBody} title="What's wrong with it?" about="A person looks at it. The artist doesn't hear who said so."><div class="pad col">${WHY.map(([reason, text]) => html`<${Push} key=${reason} text=${text} look="quiet" onClick=${() => { close(); session.guarded(async () => { await api.post('/v1/reports', { targetType: 'track', targetId: s.id, reason }); session.say('Thank you. A person looks at it'); }); }}/>`)}</div><//>`);

export function YoungMe() {
  useSession();
  const p = session.me, load = useLoad('young-mine', () => api.get('/v1/young/mine')), songs = load.value?.songs ?? [];
  const drop = (s) => ask(`Delete “${s.title}”?`, 'It is deleted for good. The song in the studio stays.', 'Delete it', () => session.guarded(async () => { await api.delete(`/v1/young/songs/${s.id}`); load.again(); }));
  return html`<${Page} title=${`@${p.handle}`}><${Scroll} className="gaps">
    ${p.young?.mayPost && html`<div class="pad"><${Push} text="Post a song" icon="Upload" onClick=${() => session.open('/young-post')}/></div>`}
    ${songs.length > 0 && html`<${Section} text="Your songs"/>${songs.map((s) => html`<${Song} key=${s.id} s=${s} path=${`/v1/young/songs/${s.id}/audio`}><a class="iconb" href=${`/v1/young/songs/${s.id}/audio`} download=${`${s.title}.ogg`} aria-label=${`Save ${s.title} on this device`}><${Icon} g="Download"/></a><${IconButton} g="Trash" label=${`Delete ${s.title}`} onClick=${() => drop(s)}/><//>`)}`}
    ${p.young?.state === 'open' && html`<${Panel}><p class="small">Nobody can write to you, follow you or comment on your songs here. @${p.young.parent} looks after this account${p.young.group === '16_17' ? ' and decides whether you can post songs' : ''}.</p><//>`}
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
      <p class="small">Everyone on Deivox can hear it, and see your handle. Comments are off.</p><${Labeled} label="Title" value=${f.title} onInput=${on('title')} max=${60} capitals/>
      <${SwitchRow} bare text="I made this song" about="Or everyone who did said yes" on=${f.mine} onChange=${on('mine')}/><${SwitchRow} bare text="No explicit words" on=${f.clean} onChange=${on('clean')}/>
      <${SwitchRow} bare text="Nothing says who or where I am" about="No full names, school, street or phone number in it" on=${f.safe} onChange=${on('safe')}/><//>
    <div class="bottom"><${Push} text=${busy || 'Post it'} disabled=${!!busy || !f.title.trim() || !(f.mine && f.clean && f.safe)} onClick=${go}/></div><//>`;
}

// For a parent ------------------------------------------------------------------------

export const COVERS = [
  'I am their parent or legal guardian, and I am 18 or over.',
  'They get a Deivox account that hears songs and uses the studio. No chats, comments, follows, links, battles or anything to buy, and nobody can write to them.',
  'Deivox keeps their handle, a scrambled password, their age group, the songs they keep and the songs they post. Their birthday is not kept, and neither is what they play.',
  'Posting songs is off until I switch it on. It is only for 16 and 17.',
  'I can take my yes back or delete the account at any time.',
];
function Claim({ done, close }) {
  const [code, setCode] = useState(''), [yes, setYes] = useState(false);
  const go = () => { close(); session.guarded(async () => { done(await api.post('/v1/parent', { code, agreed: true, words: WORDS })); session.say('Thank you. A person at Deivox looks at it before it opens'); }); };
  return html`<${SheetBody} title="Someone young you look after" about="They make a code on their own account and give it to you."><div class="pad col"><${Labeled} label="Their code" value=${code} onInput=${setCode} placeholder="XXXX-XXXX" max=${9}/>
    <ul class="small" style="margin:0;padding-left:18px;display:grid;gap:6px">${COVERS.map((t) => html`<li key=${t}>${t}</li>`)}</ul><${SwitchRow} bare text="All of this is right, and I say yes" on=${yes} onChange=${setYes}/>
    <${Push} text="Say yes for them" disabled=${!yes || code.replace(/[^a-z0-9]/gi, '').length !== 8} onClick=${go}/></div><//>`;
}
export function ParentPage() {
  useSession();
  const load = useLoad('parent', () => api.get('/v1/parent')), claim = () => session.show(({ close }) => html`<${Claim} close=${close} done=${load.set}/>`);
  const set = (p, mayPost) => session.guarded(async () => load.set(await api.patch(`/v1/parent/${q(p.handle)}`, { mayPost })));
  const back = (p) => ask(`Take back your yes for @${p.handle}?`, 'Their account waits for a parent again, and the songs they posted come down.', 'Take it back', () => session.guarded(async () => { await api.delete(`/v1/parent/${q(p.handle)}`); load.again(); session.say('Taken back'); }));
  const erase = (p) => ask(`Delete @${p.handle}?`, 'The account and everything they posted are deleted for good. Songs in their studio stay on their device.', 'Delete it all', () => session.guarded(async () => { await api.post(`/v1/parent/${q(p.handle)}/delete`); load.again(); session.say('Deleted'); }));
  return html`<${Page} title="Someone young you look after" actions=${load.value?.on && html`<${IconButton} g="Plus" label="Type in a code" onClick=${claim}/>`}><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(d) => (!d.people.length
    ? html`<${Empty} g="Lock" title=${d.on ? 'Nobody yet' : 'Not open yet'} body=${d.on ? 'Someone of 13 to 17 needs a parent’s yes. They make a code on their account, and you type it in here.' : 'Accounts for people under 18 are switched off.'} action=${d.on ? 'Type in a code' : null} onAction=${claim}/>`
    : d.people.map((p) => html`<${Panel} key=${p.handle}><b class="title">@${p.handle}</b><p class="small">${[GROUPS[p.group], p.open ? count(p.songs, 'song') : 'A person at Deivox still has to look at it'].join(', ')}</p>
      ${d.on && p.open && p.group === '16_17' && html`<${SwitchRow} bare text="May post songs" about="Everyone on Deivox can hear them. Nobody can comment or write" on=${p.mayPost} onChange=${(x) => set(p, x)}/>`}
      <div class="pair"><${Push} text="Take back my yes" look="quiet" onClick=${() => back(p)}/><${Push} text="Delete the account" look="danger" onClick=${() => erase(p)}/></div><//>`))}<//><//><//>`;
}
/** The line in Settings: only while there is something to it. */
export function ParentRow() { const on = useFeatures().ages, adult = session.signedIn && !session.me?.young, existing = useLoad(adult ? 'parent' : null, () => api.get('/v1/parent')).value?.people?.length; return adult && (on?.groups?.length > 0 || existing > 0) ? html`<${MenuRow} text="Someone young you look after" g="Group" about="Say yes for a child of 13 to 17, and decide what they may do" arrow href="/parent"/>` : null; }

// For the owner --------------------------------------------------------------------------

export function YoungPeoplePage() {
  useSession();
  const load = useLoad('young-people', () => api.get('/v1/admin/young')), set = (p, ok) => session.guarded(async () => { load.set(await api.post('/v1/admin/young', { handle: p.handle, ok })); session.say(ok ? `@${p.handle} is open` : 'Sent back'); });
  return html`<${Page} title="Young people"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(d) => (d.people.length ? html`<p class="small pad">Open one only when you are sure that this grown-up is their parent or guardian. Don't ask for papers here.</p>${d.people.map((p) => html`<${Panel} key=${p.handle}><b class="title">@${p.handle}, ${GROUPS[p.group]}</b><p class="small">@${p.parent} said yes on ${new Date(p.agreedAt).toLocaleDateString()}, and has been here since ${new Date(p.parentSince).toLocaleDateString()}.</p>
      <div class="pair">${d.on && !p.open && html`<${Push} text="I'm sure, open it" onClick=${() => ask(`Open @${p.handle}?`, `You're sure that @${p.parent} is their parent or guardian.`, 'Open it', () => set(p, true), false)}/>`}<${Push} text=${p.open ? 'Close it' : 'Send it back'} look="quiet" onClick=${() => ask(p.open ? `Close @${p.handle}?` : 'Send it back?', 'Their account waits for a parent again.', p.open ? 'Close it' : 'Send it back', () => set(p, false))}/></div><//>`)}`
    : html`<${Empty} g="Group" title="Nobody waits" body=${d.on ? 'When a parent says yes for someone of 13 to 17, it shows up here for you to check.' : 'Accounts for people under 18 are switched off.'}/>`)}<//><//><//>`;
}
const shelfIt = (t) => ask('Put it on the shelf for children?', 'Anybody hears it there without an account, children too. Only when you listened to all of it: no explicit words, nothing sexual, no drugs or weapons, nothing about where someone lives.', 'I heard it all, put it there', () => session.guarded(async () => { await api.put(`/v1/shelf/${t.id}`, { heard: true }); session.kept.delete('shelf'); session.say("It's on the shelf"); }), false);
const unshelfIt = (t) => session.guarded(async () => { await api.delete(`/v1/shelf/${t.id}`); session.kept.delete('shelf'); session.say("It's off the shelf"); });
/** Among the team's tools for a song, for the admin and the owner, while the shelf is on. */
export function ShelfRow({ t, close }) {
  const on = useFeatures().ages?.shelf && session.me?.team > 1, there = useLoad(on ? 'shelf' : null, () => api.get('/v1/shelf')).value?.songs.some((s) => s.id === t.id);
  if (!on || !t || (t.explicit && !there)) return null;
  return there ? html`<${MenuRow} text="Take it off the shelf for children" g="Close" onClick=${() => { close(); unshelfIt(t); }}/>` : html`<${MenuRow} text="Put it on the shelf for children" g="Library" about="Only after listening to all of it" onClick=${() => { close(); shelfIt(t); }}/>`;
}
