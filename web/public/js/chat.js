// Talking: with one person, in a group, or with everyone at once.
import { html, useState, useEffect, useRef, useLayoutEffect } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, useEvery, api, q, isPhoto, label, ago, wholeDay, hour, count, copy } from './core.js';
import { player } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Tabs, Chips, Badge, Face, Emblem, Tick, Name, Tag, Cover, PlayDisc, Empty, Waiting, Ready, Words, MenuRow, Section, MoreMenu, Input, Labeled, InputBar, HandleInput, SheetBody, ask, askLine, act, changePicture, hash } from './look.js';
import { PersonRow } from './cards.js';
import { report, block } from './actions.js';
import { Shield, teamTools } from './tools.js';

const roomGlyph = (r) => (r?.kind === 'public' ? 'Globe' : null);
export function ChatsPage() {
  useSession();
  const [tab, setTab] = useState(0);
  const [asking, setAsking] = useState(false);
  const [text, setText] = useState('');
  const chats = useLoad(`chats-${asking}`, () => api.get(`/v1/chats${asking ? '?box=requests' : ''}`));
  const rooms = useLoad('rooms', async () => (await api.get('/v1/rooms?q=')).rooms);
  useEffect(() => { if (chats.value) chats.again(); if (rooms.value) rooms.again(); }, [session.unreadChats]);
  const find = text.trim().toLowerCase(), has = (s) => (s || '').toLowerCase().includes(find);
  // A public chat stands under Public, joined or not.
  const mine = (chats.value?.chats || []).filter((c) => c.room?.kind !== 'public');
  const rows = mine.filter((c) => !find || has(c.room ? c.room.name : label(c.dm)) || has(c.dm?.handle));
  const waiting = (rooms.value || []).reduce((n, r) => n + (r.muted ? 0 : r.unread || 0), 0);
  const open = rooms.value?.filter((r) => !find || has(r.name) || has(r.topic));
  return html`<${Page} title="Chats" actions=${html`<${IconButton} g="Compose" label="New chat" color="var(--warn)" onClick=${newChat}/>`}><${Tabs} options=${['Private', waiting ? `Public (${waiting})` : 'Public']} selected=${tab} onSelect=${setTab} color="var(--warn)"/>
    <${Scroll} key=${tab} again=${tab ? rooms.again : chats.again} busy=${tab ? rooms.busy : chats.busy}><div class="inset gapy"><${Input} value=${text} onInput=${setText} placeholder="Search chats" lead="Search"/></div>
    ${tab === 0 ? html`<div class="line chathead"><span class="title grow">${asking ? 'Asking to write to you' : 'Messages'}</span><${TextAction} text=${asking ? 'Back to messages' : chats.value?.requests > 0 ? `Requests (${chats.value.requests})` : 'Requests'} color="var(--warn)" onClick=${() => setAsking(!asking)}/></div>
        <${Ready} load=${chats}>${() => (rows.length ? rows.map((c) => (c.room ? html`<${RoomLine} key=${c.room.id} r=${c.room}/>` : html`<${TalkRow} key=${c.dm.handle} href=${`/chat/${c.dm.handle}`} face=${html`<${Face} person=${c.dm} size=${54}/>`} name=${label(c.dm)} tick=${c.dm.verified} at=${c.at} said=${(c.dm.last?.mine ? 'You: ' : '') + (c.dm.last?.body?.trim() || 'Sent something')} unread=${c.dm.unread} muted=${c.dm.muted}/>`))
          : asking ? html`<${Empty} g="Chat" title="No requests" body="First messages from people you don't know wait here."/>` : find ? html`<${Empty} g="Search" title="No chat like that" body="Try a name or a @handle."/>` : html`<${Empty} g="Chat" title="No chats yet" body="Write to someone from their page. The public chats are next door." action="See public chats" onAction=${() => setTab(1)}/>`)}<//>`
      : html`<${Ready} load=${rooms}>${() => (open.length ? open.map((r) => html`<${RoomLine} key=${r.id} r=${r}/>`) : html`<${Empty} g="Globe" title="No room like that" body="Open one, and anyone can walk in." action="Open a public chat" onAction=${() => session.open('/room-new?kind=public')}/>`)}<//>`}<//><//>`;
}
function RoomLine({ r }) {
  const said = r.last ? `${r.last.name?.trim() || r.last.handle || ''}: ${r.last.body?.trim() || 'sent something'}` : r.topic?.trim() || 'Nothing said yet';
  return html`<${TalkRow} href=${`/room/${r.id}`} face=${html`<${Emblem} picture=${r.picture} name=${r.name} size=${54} glyph=${roomGlyph(r)}/>`} name=${r.name} tick=${r.official} group=${r.kind !== 'public'} at=${r.lastAt} said=${r.kind === 'crew' ? `Crew chat · ${said}` : said} unread=${r.unread} muted=${r.muted} about=${r.kind === 'public' && !r.joined ? count(r.members, 'person', 'people') : null}/>`;
}
const TalkRow = ({ face, name, tick, group, at, said, unread, muted, about, href }) => html`<a class="row plain press talkrow" href=${href}>${face}<span class="grow"><span class="line tight">${group && html`<${Icon} g="Group" size=${14} color="var(--dim)"/>`}<span class=${cx('title cut', unread > 0 && 'strong')}>${name}</span>${tick && html`<${Tick} size=${15}/>`}${muted && html`<${Icon} g="BellOff" size=${13} color="var(--dim)"/>`}</span><span class=${cx('small cut', unread > 0 && 'bright')}>${said}</span></span>
  <span class="talkend"><span class="tiny">${about || (at > 0 ? ago(at) : '')}</span><${Badge} n=${unread} className=${cx('own', muted && 'quiet')}/></span></a>`;
const newChat = () => session.show(() => html`<${SheetBody} title="New chat"><${MenuRow} text="Write to someone" g="Person" about="Just the two of you" onClick=${() => session.open('/chat-new')}/><${MenuRow} text="Private group" g="Group" about="Only the people you add" onClick=${() => session.open('/room-new?kind=private')}/><${MenuRow} text="Public chat" g="Globe" about="Anyone can find it and walk in" onClick=${() => session.open('/room-new?kind=public')}/><//>`);

export function NewChatPage() {
  const [text, setText] = useState('');
  const who = text.trim().replace(/^@/, ''), some = who.length >= 2, me = session.me.handle;
  const following = useLoad(`follows-${me}-following`, async () => (await api.get(`/v1/users/${q(me)}/following`)).users);
  const found = useLoad(some ? `search-artists-${who}` : null, async () => (await api.get(`/v1/search?q=${q(who)}&in=artists`)).artists);
  const people = some ? found.value : following.value;
  return html`<${Page} title="Write to" close><div class="inset gapy"><${Input} value=${text} onInput=${setText} placeholder="A name or a @handle" lead="Search"/></div><${Scroll}>${!people ? html`<${Waiting}/>` : people.length ? people.filter((p) => !session.isMe(p)).map((p) => html`<${PersonRow} key=${p.handle} person=${p} follow=${false} onClick=${() => session.swap(`/chat/${p.handle}`)}/>`)
    : html`<${Empty} g="Person" title=${some ? 'Nobody by that name' : "Who's it for?"} body=${some ? 'Check the spelling, or try their @handle.' : 'Search for an artist to write to.'}/>`}<//><//>`;
}

// A conversation -------------------------------------------------------------

const lineOf = (m) => ({ ...m, likes: m.likes ?? (m.liked ? 1 : 0), youLiked: m.youLiked ?? (!!m.liked && !m.mine) });
/** What was said, kept up to date while it is open. */
function useSaid(path) {
  const [, turn] = useState(0);
  const at = useRef(null);
  if (at.current?.path !== path) {
    const s = {
      path, lines: null, talk: null, failed: null, text: '', replyTo: null, attach: null, sending: false, older: false, round: 0,
      set(x) { Object.assign(s, x); turn((n) => n + 1); },
      take(t) { const by = new Map((s.lines || []).map((l) => [l.id, l])); for (const m of t.messages || []) { if (m.gone) by.delete(m.id); else by.set(m.id, lineOf(m)); } s.lines = [...by.values()].sort((a, b) => a.at - b.at); s.talk = t; },
      async look() {
        const round = ++s.round;
        try {
          const t = await api.get(path + (s.lines && s.talk?.cursor > 0 ? `?since=${s.talk.cursor}` : ''));
          if (round !== s.round) return;
          if (!s.lines) s.older = !!t.more;
          s.take(t); s.failed = null; session.offline = false;
        } catch (e) { const why = session.trouble(e); if (!s.lines) s.failed = why; }
        s.set({});
      },
    };
    at.current = s;
  }
  const s = at.current;
  useEvery(3000, s.look, [path]);
  return s;
}
const canPost = (t) => t?.canPost ?? t?.canSend ?? false;
const NAMES = ['#7FC4FF', '#FF9E94', '#C1B5FF', '#F2C76B', '#6BD8A8', '#F59ACB', '#BCD96A', '#63D2DF'];
const nameColor = (h) => NAMES[((hash(h) % 8) + 8) % 8];

const TalkTop = ({ face, to, name, about, green, end }) => html`<header class="topbar talk"><${IconButton} g="Back" label="Back" onClick=${session.back}/><a class="who plain" href=${to}>${face}<span class="grow">${name}<span class="tiny" style=${green ? 'color:var(--green)' : ''}>${about}</span></span></a>${end}</header>`;
export function ChatPage({ id }) {
  useSession();
  const path = `/v1/messages/${q(id)}`, s = useSaid(path), t = s.talk, who = t?.with || { handle: id }, seen = t?.with?.seen > 0 ? ago(t.with.seen) : null;
  const answer = (yes) => act(async () => { await api.post(`${path}/answer`, { yes }); if (yes) s.look(); else session.back(); });
  return html`<div class="page chatpage"><${TalkTop} to=${`/u/${id}`} face=${html`<${Face} person=${who} size=${42}/>`} name=${html`<${Name} person=${who}/>`} green=${who.online} about=${who.online ? 'Online' : seen ? `Seen ${seen}${seen === 'now' ? '' : ' ago'}` : `@${id}`}
      end=${html`<${MoreMenu} items=${[['See their page', () => session.open(`/u/${id}`)], ['Call to battle', () => session.open(`/verse?call=${q(id)}`)], ['Work on a song together', () => session.open(`/collab/new?with=${q(id)}`)],
        [t?.muted ? 'Unmute' : 'Mute', () => act(async () => { await api.set(`${path}/mute`, !t?.muted); session.say(t?.muted ? "You'll hear about new messages" : 'Muted'); s.look(); })],
        ['!Block', () => ask(`Block @${id}?`, "You won't see or hear each other anywhere on Deivox. They aren't told.", 'Block', async () => { await block(id, true); session.back(); })]].filter((_, i) => t?.how !== 'ambassador' || (i !== 1 && i !== 2))}/>`}/>
    <${Talking} s=${s}/>
    ${!t ? null : t.request ? html`<div class="talkask"><p class="small">${t.with ? label(who) : `@${id}`} wants to write to you. They won't know you've read this until you say yes.</p><div class="pair"><${Push} text="Not now" look="quiet" onClick=${() => answer(false)}/><${Push} text="Yes, write" onClick=${() => answer(true)}/></div></div>`
      : t.how === 'ambassador' && who.id === 'system_barvis' ? html`<div class="barvis-chat-actions">
        <${Push} text="Tutorial" look="quiet" onClick=${() => import('./barvis.js').then(b => b.askBarvis(false, 'record_song'))}/>
        <${Push} text="BARVIS commands" look="quiet" onClick=${() => import('./barvis.js').then(b => b.askBarvis())}/>
        <${Push} text="Studio" look="quiet" onClick=${() => session.select('studio')}/>
        <${Push} text="Discover" look="quiet" onClick=${() => session.select('discover')}/>
      </div>` : canPost(t) ? html`${t.how === 'request' && html`<p class="tiny talknote">You can send one message. They'll see it as a request.</p>`}<${Typing} s=${s}/>` : html`<p class="small talkno">${t.how === 'waiting' ? 'Sent. You can write more once they answer.' : 'They only take messages from people they follow back.'}</p>`}</div>`;
}
export function RoomScreen({ id }) {
  useSession();
  const page = useLoad(`room-${id}`, () => api.get(`/v1/rooms/${id}`)), s = useSaid(`/v1/rooms/${id}/messages`), r = page.value?.room, first = useRef(true);
  useEvery(60_000, () => { if (first.current) first.current = false; else page.again(); });
  return html`<div class="page chatpage"><${TalkTop} to=${`/room-info/${id}`} face=${html`<${Emblem} picture=${r?.picture} name=${r?.name || ''} size=${42} glyph=${roomGlyph(r)}/>`} name=${html`<span class="line tight"><span class="title cut">${r?.name || ''}</span>${r?.official && html`<${Tick} size=${15}/>`}</span>`} about=${r && (page.value.online > 0 ? `${page.value.online} online` : count(r.members, 'person', 'people'))}
      end=${r?.joined && html`<${IconButton} g=${r.muted ? 'BellOff' : 'Bell'} label=${r.muted ? 'Unmute' : 'Mute'} color="var(--dim)" icon=${20} onClick=${() => act(async () => { await api.set(`/v1/rooms/${id}/mute`, !r.muted); page.again(); session.say(r.muted ? "You'll hear about new messages" : 'Muted'); })}/>`}/>
    <${Talking} s=${s} room=${r || {}}/>
    ${r && !r.joined && r.kind === 'public' ? html`<div class="talkjoin"><${Push} text="Join the chat" look="fame" onClick=${() => act(async () => { await api.post(`/v1/rooms/${id}/join`); page.again(); s.look(); })}/></div>` : canPost(s.talk) && html`<${Typing} s=${s}/>`}</div>`;
}
/** The lines themselves, newest at the bottom, older ones fetched on the way up. */
function Talking({ s, room }) {
  const el = useRef(null), far = useRef(0), busy = useRef(false), last = s.lines?.[s.lines.length - 1];
  // How far from the bottom it was scrolled is kept, so lines above it can grow.
  const keep = () => { const e = el.current; if (e) far.current = e.scrollHeight - e.scrollTop - e.clientHeight; };
  const older = async () => {
    if (busy.current || !s.older || !s.lines?.length) return;
    busy.current = true;
    const t = await session.quietly(() => api.get(`${s.path}?before=${s.lines[0].at}`));
    if (t) { const now = s.talk; s.older = !!t.more; s.take(t); s.talk = now; s.set({}); }
    busy.current = false;
  };
  useLayoutEffect(() => { const e = el.current; if (e) { if (far.current < 160 || last?.mine) far.current = 0; e.scrollTop = e.scrollHeight - e.clientHeight - far.current; } }, [last?.id]);
  useLayoutEffect(() => { const e = el.current; if (e) e.scrollTop = e.scrollHeight - e.clientHeight - far.current; }, [s.lines?.length]);
  useEffect(() => { const e = el.current; if (!e) return undefined; const r = new ResizeObserver(() => { e.scrollTop = e.scrollHeight - e.clientHeight - far.current; }); r.observe(e); return () => r.disconnect(); }, [!!s.lines?.length]);
  if (!s.lines) return html`<div class="scroll">${s.failed ? html`<${Empty} g="Refresh" title="Didn't load" body=${s.failed} action="Try again" look="quiet" onAction=${() => { s.set({ failed: null }); s.look(); }}/>` : html`<${Waiting}/>`}</div>`;
  if (!s.lines.length) return html`<div class="scroll centered"><${Empty} g="Chat" title="Nothing here yet" body=${room ? room.topic?.trim() || 'Say the first word.' : "Say what's up."}/></div>`;
  return html`<div class="scroll talking" ref=${el} onScroll=${(e) => { keep(); if (e.currentTarget.scrollTop < 400) older(); }}>${s.lines.map((l, i) => {
    const b = s.lines[i - 1], first = !b || b.from?.handle !== l.from?.handle || !!b.mine !== !!l.mine || l.at - b.at > 5 * 60_000;
    return html`<div key=${l.id}>${(!b || wholeDay(b.at) !== wholeDay(l.at)) && html`<p class="tiny dayline">${wholeDay(l.at)}</p>`}<${Bubble} s=${s} l=${l} first=${first} room=${room}/></div>`;
  })}</div>`;
}
const quick = '❤️ 🔥 😂 🤣 💯 🙌 👏 👍 👎 😎 🎵 🎤 🤯 👀 💪 🤝'.split(' ');
function Picker({ pick, selected = [] }) {
  const [full, expand] = useState(false);
  return html`<div class="chat-picker"><div class="emoji-grid">${quick.map(e => html`<button aria-pressed=${selected.includes(e)} onClick=${() => pick(e)}>${e}</button>`)}</div>
    ${full ? html`<${AllEmoji} pick=${pick}/>` : html`<button class="push quiet" onClick=${() => expand(true)}>All emoji</button>`}</div>`;
}
function AllEmoji({ pick }) {
  const data = useLoad('chat-emoji', () => api.get('/v1/emoji'));
  const [name, select] = useState('');
  return html`<${Ready} load=${data}>${() => {
    const groups = data.value.groups, names = Object.keys(groups);
    return html`<select aria-label="Emoji category" value=${name || names[0]} onChange=${e => select(e.target.value)}>
      ${names.map(n => html`<option>${n}</option>`)}</select>
      <div key=${name} class="emoji-grid catalog">${groups[name || names[0]].split(' ').map(e => html`<button onClick=${() => pick(e)}>${e}</button>`)}</div>`;
  }}<//>`;
}
function Bubble({ s, l, first, room }) {
  const base = room ? `${s.path}/${l.id}` : `/v1/dm/${l.id}`;
  const enabled = room ? canPost(s.talk) : !l.mine && s.talk?.how !== 'ambassador';
  const groups = [...(l.reactions || [])];
  if (l.likes) groups.unshift({ emoji: '❤️', count: l.likes, mine: l.youLiked });
  const selected = groups.filter(r => r.mine).map(r => r.emoji);
  const react = emoji => act(async () => {
    const path = emoji === '❤️' ? '/like' : '/reaction?emoji=' + q(emoji);
    await api.set(base + path, !selected.includes(emoji));
    await s.look();
  });
  const menu = () => session.show(({ close }) => html`<${SheetBody}>
    ${enabled && html`<${Picker} selected=${selected} pick=${e => { close(); react(e); }}/>`}
    ${room && canPost(s.talk) && html`<${MenuRow} text="Reply" g="Reply" onClick=${() => { close(); s.set({ replyTo: l }); }}/>`}${l.body?.trim() && html`<${MenuRow} text="Copy" g="Copy" onClick=${() => { close(); copy(l.body); }}/>`}
    ${l.from && !l.mine && html`<${MenuRow} text=${`See ${label(l.from)}'s page`} g="Person" onClick=${() => session.open(`/u/${l.from.handle}`)}/>`}${!l.mine && html`<${MenuRow} text="Report" g="Flag" onClick=${() => { close(); report(room ? 'room_message' : 'message', l.id); }}/>`}
    ${session.me?.team > 0 && !l.mine && room?.kind === 'public' && html`<${MenuRow} text="Team tools" g="Shield" tint="var(--warn)" about="Hide it, warn or mute" onClick=${() => { close(); teamTools('room_message', l.id); }}/>`}
    ${l.canRemove && html`<${MenuRow} text="Delete" g="Trash" color="#FF8A8F" onClick=${() => { close(); act(async () => { await api.delete(base); s.set({ lines: s.lines.filter((x) => x.id !== l.id) }); }); }}/>`}<//>`);
  const held = useHold(menu, () => { if (enabled) react('❤️'); });
  return html`<div class=${cx('bubble', l.mine && 'mine', first && 'first')}>${!l.mine && room && (first ? html`<${Face} person=${l.from || { handle: '?' }} size=${34} className="topface" onClick=${() => l.from && session.open(`/u/${l.from.handle}`)}/>` : html`<span class="noface"/>`)}
    <div class="bcol"><div class="bub" ...${held}>${!l.mine && room && first && l.from && html`<p class="line"><b class="small strong cut" style=${`color:${nameColor(l.from.handle)}`}>${label(l.from)}</b>${(l.role === 'owner' || l.role === 'mod') && html`<${Tag} text=${l.role === 'owner' ? 'Host' : 'Mod'} color="var(--warn)"/>`}</p>`}
        ${l.replyTo && html`<div class="quote"><b class="tiny">${l.replyTo.name?.trim() || l.replyTo.handle}</b><p class="tiny two">${l.replyTo.body?.trim() || 'Deleted'}</p></div>`}${l.attach && html`<${SentCard} a=${l.attach}/>`}${l.body?.trim() && html`<${Words} text=${l.body}/>`}
        <p class="when">${hour(l.at)}${l.mine && l.read != null && html`<${Icon} g="Check" size=${12} color=${l.read ? 'var(--on)' : 'var(--dim)'}/>`}</p></div>
      ${groups.length > 0 && html`<div class="reaction-counts">${groups.map(r => html`<button class="blikes tiny" disabled=${!enabled}
        aria-pressed=${r.mine} onClick=${() => react(r.emoji)}>${r.emoji} ${r.count}</button>`)}</div>`}</div>
    ${enabled && html`<${IconButton} g="Heart" label="React to message" size=${38} icon=${17} onClick=${menu}/>`}</div>`;
}
/** Held down, or right clicked: [long]. Pressed twice: [twice]. */
function useHold(long, twice) {
  const t = useRef(0), at = useRef(null), fired = useRef(false);
  const off = () => clearTimeout(t.current);
  return {
    tabIndex: 0,
    onPointerDown: (e) => { if (e.pointerType === 'mouse') return; fired.current = false; at.current = [e.clientX, e.clientY]; off(); t.current = setTimeout(() => { fired.current = true; navigator.vibrate?.(12); long(); }, 450); },
    onPointerMove: (e) => { if (at.current && Math.hypot(e.clientX - at.current[0], e.clientY - at.current[1]) > 9) off(); },
    onPointerUp: off, onPointerCancel: off, onDblClick: twice,
    onClickCapture: (e) => { if (fired.current) { fired.current = false; e.preventDefault(); e.stopPropagation(); } },
    onContextMenu: (e) => { e.preventDefault(); if (!fired.current) { off(); long(); } },
    onKeyDown: (e) => { if (e.key === 'Enter' && e.target === e.currentTarget) long(); },
  };
}
/** A song, beat, battle or playlist inside a message. */
function SentCard({ a }) {
  useStore(player);
  const here = player.current === (a.kind === 'beat' ? `beat:${a.id}` : a.id), go = () => session.follow_(`${a.kind}:${a.id}`);
  const what = [{ beat: 'Beat', battle: 'Battle', playlist: 'Playlist' }[a.kind], a.by && label(a.by)].filter(Boolean).join('\u00a0 ·\u00a0 ');
  return html`<div class="sent" onClick=${(e) => { if (!e.target.closest('button')) go(); }}><${Cover} className="c48" path=${a.cover} seed=${a.id} label=${a.audio ? `Play ${a.title}` : 'Open'} onClick=${() => (a.audio ? player.sent(a) : go())}>${a.audio ? html`<${PlayDisc} playing=${here && player.playing} size=${28}/>` : a.kind === 'battle' && html`<${Icon} g="Battle" color="#fff"/>`}<//><span class="grow"><span class="title cut">${a.title?.trim() || 'Battle'}</span><span class="small cut">${what}</span></span></div>`;
}
const Over = ({ g, text, onClose }) => html`<div class="over"><${Icon} g=${g} size=${16} color="var(--on)"/><span class="small grow cut">${text}</span><${IconButton} g="Close" label="Take it out" size=${40} icon=${16} color="var(--dim)" onClick=${onClose}/></div>`;
function Typing({ s }) {
  const send = async () => {
    s.set({ sending: true });
    try { await api.post(s.path, { body: s.text.trim(), attach: s.attach?.what, replyTo: s.replyTo?.id }); s.set({ text: '', attach: null, replyTo: null }); s.look(); } catch (e) { session.say(session.trouble(e)); }
    s.set({ sending: false });
  };
  return html`<div>${s.replyTo && html`<${Over} g="Reply" text=${`${s.replyTo.from ? label(s.replyTo.from) : 'You'}: ${s.replyTo.body || ''}`} onClose=${() => s.set({ replyTo: null })}/>`}${s.attach && html`<${Over} g="Music" text=${s.attach.title} onClose=${() => s.set({ attach: null })}/>`}
    <${InputBar} value=${s.text} onInput=${(text) => s.set({ text })} placeholder="Message" onSend=${send} disabled=${s.sending} ready=${!!s.text.trim() || !!s.attach} lead=${html`<button class="emoji-add" aria-label="Insert emoji" onClick=${() => session.show(({ close }) => html`<${SheetBody} title="Insert emoji"><${Picker} pick=${e => {
      close(); if (!s.sending && s.text.length + e.length <= 2000) s.set({ text: s.text + e });
    }}/><//>`)}>😀</button><${IconButton} g="Plus"  label="Add a song or a beat" color="var(--accent)" onClick=${() => attach((x) => s.set({ attach: x }))}/>`}/></div>`;
}
/** What to send along: one of your songs, or a beat you saved or made. */
const attach = (pick) => session.show(({ close }) => {
  const [tab, setTab] = useState(0);
  const songs = useLoad('mine-posted', async () => (await api.get(`/v1/users/${q(session.me.handle)}/tracks`)).tracks), beats = useLoad('beats-saved', async () => (await api.get('/v1/beats?sort=new&saved=1&page=0')).beats), lists = useLoad('my-lists', async () => (await api.get('/v1/me/playlists')).playlists);
  const rows = (load, none, of) => html`<${Ready} load=${load} rows=${3}>${(l) => { const m = l.map(of).filter(Boolean); return m.length ? m.map(([what, title, cover, seed]) => html`<button type="button" class="row" key=${what} onClick=${() => { close(); pick({ what, title }); }}><${Cover} className="c46" path=${cover} seed=${seed}/><span class="title cut">${title}</span></button>`) : html`<p class="small pad">${none}</p>`; }}<//>`;
  return html`<${SheetBody} title="Send along"><${Chips} options=${['Your songs', 'Saved beats', 'Playlists']} selected=${tab} onSelect=${setTab}/><div class="sheetlist fixed">${tab === 0 ? rows(songs, 'Nothing posted yet.', (t) => t.status === 'live' && [`track:${t.id}`, isPhoto(t) ? 'Photo' : t.title, t.cover, t.id]) : tab === 1 ? rows(beats, 'No saved beats yet.', (b) => [`beat:${b.id}`, b.title, b.cover, b.id]) : rows(lists, 'No playlists yet.', (p) => [`playlist:${p.id}`, p.title, p.cover || p.covers?.[0], p.id])}</div><//>`;
});

// Rooms ----------------------------------------------------------------------

export function RoomInfoPage({ id }) {
  useSession();
  const load = useLoad(`room-${id}`, () => api.get(`/v1/rooms/${id}`)), r = load.value?.room, path = `/v1/rooms/${id}`, menu = [];
  const patch = (b) => act(async () => { await api.patch(path, b); load.again(); });
  if (r) {
    if (r.canManage && r.kind !== 'crew') menu.push(['Rename', () => askLine('Name', 'Name it', (name) => patch({ name }), { start: r.name, max: 40 })], ["What it's about", () => askLine("What it's about", 'A line', (topic) => patch({ topic }), { start: r.topic || '', max: 200, lines: 2 })], ['Change the picture', () => changePicture('face', async (b) => { await api.picture(`${path}/picture`, b); load.again(); })]);
    if (r.joined && r.kind !== 'crew') menu.push(['!Leave', () => ask(`Leave ${r.name}?`, r.kind === 'public' ? 'You can come back any time.' : 'Someone has to add you again.', 'Leave', () => act(async () => { await api.post(`${path}/leave`); session.backBy(2); session.say('You left'); }))]);
    if (!r.canManage) menu.push(['Report', () => report('room', id)]);
  }
  return html`<${Page} title="About this chat" actions=${html`${r?.kind === 'public' && html`<${Shield} type="room" id=${id}/>`}<${MoreMenu} items=${menu}/>`}><${Scroll}><${Ready} load=${load}>${({ online, people }) => html`<div class="roomhead"><${Emblem} picture=${r.picture} name=${r.name} size=${92} glyph=${roomGlyph(r)}/><h2 class="h1 line mid">${r.name}${r.official && html`<${Tick} size=${20}/>`}</h2><p class="small">${count(r.members, 'person', 'people')}, ${online || 0} online</p>${r.topic && html`<p class="dim">${r.topic}</p>`}</div>
      ${r.canManage && r.kind === 'private' && html`<${MenuRow} text="Add someone" g="Follow" onClick=${() => session.open(`/room-add/${id}`)}/>`}<${Section} text="Who's in"/>
      ${people.map((m) => html`<${PersonRow} key=${m.handle} person=${m} follow=${false} about=${m.role === 'owner' ? 'Host' : m.role === 'mod' ? 'Keeps it clean' : null} trail=${r.canManage && !session.isMe(m) && m.role !== 'owner' && r.kind !== 'crew' && html`<${MoreMenu} g="Dots" color="var(--dim)" size=${40} items=${[[m.role === 'mod' ? 'Not a mod any more' : 'Make them a mod', () => act(async () => { await api.post(`${path}/mods`, { handle: m.handle, on: m.role !== 'mod' }); load.again(); })], ['!Take them out', () => act(async () => { await api.delete(`${path}/members/${m.handle}`); load.again(); })]]}/>`}/>`)}<div class="tail"/>`}<//><//><//>`;
}
const handleIn = (s) => s.trim().replace(/^@/, '').toLowerCase();
export function AddToRoomPage({ id }) {
  const [who, setWho] = useState('');
  return html`<${Page} title="Add someone" close><${Scroll} className="form"><${HandleInput} value=${who} onInput=${setWho}/><p class="small">You can add people you follow each other with, and people from your crews.</p><${Push} text="Add them" disabled=${who.trim().length <= 2} onClick=${() => act(async () => { await api.post(`/v1/rooms/${id}/members`, { handle: handleIn(who) }); session.back(); session.say("They're in"); })}/><//><//>`;
}
export function NewRoomPage({ params }) {
  const kind = params.get('kind') === 'public' ? 'public' : 'private', open = kind === 'public';
  const [name, setName] = useState(''), [topic, setTopic] = useState(''), [who, setWho] = useState(''), [people, setPeople] = useState([]), h = handleIn(who);
  return html`<${Page} title=${open ? 'Public chat' : 'Private group'} subtitle=${open ? 'Anyone can find it and walk in' : 'Only the people you add'} close><${Scroll} className="form"><${Labeled} label="Name" value=${name} onInput=${setName} placeholder="What's it called?" max=${40} capitals/><${Labeled} label="What it's about" value=${topic} onInput=${setTopic} max=${200} lines=${2}/>
      ${!open && html`<div class="labeled"><span class="small strong">Who's in</span>${people.map((p) => html`<${HandlePill} key=${p} text=${p} label=${`Take @${p} out`} onClose=${() => setPeople(people.filter((x) => x !== p))}/>`)}<${HandleInput} value=${who} onInput=${setWho}/>${h.length >= 3 && html`<${TextAction} text=${`Add @${h}`} onClick=${() => { setPeople([...new Set([...people, h])]); setWho(''); }}/>`}</div>`}<//>
    <div class="bottom"><${Push} text="Open it" disabled=${name.trim().length < 2} onClick=${() => act(async () => { const r = (await api.post('/v1/rooms', { kind, name: name.trim(), topic: topic.trim(), people: people.length ? people : null })).room; session.swap(`/room/${r.id}`); })}/></div><//>`;
}
export const HandlePill = ({ text, label: name, onClose }) => html`<span class="hpill"><span class="title">@${text}</span><${IconButton} g="Close" label=${name} size=${40} icon=${15} color="var(--dim)" onClick=${onClose}/></span>`;
