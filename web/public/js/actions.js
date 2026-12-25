// What can be done with a song, a person or a battle from anywhere: the menus
// and the sheets they open.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useLoad, api, q, isPhoto, peopleOn, names, label, left, weekday, count, sendOut, copy } from './core.js';
import { player } from './player.js';
import { SheetBody, MenuRow, Push, Input, Ready, Face, Emblem, Icon, HandleInput, PasswordInput, ask, askLine, act } from './look.js';
import { PersonRow, PlaylistArt } from './cards.js';

/** The ⋯ of a song. */
export function trackMenu(t) {
  if (!session.signedIn) return [['Sign in', () => session.open('/account')]];
  const me = session.me, mine = session.isMe(t.artist), photo = isPhoto(t), m = [];
  if (!photo) m.push(['Add to a playlist', () => addToPlaylist(t)]);
  m.push(['Send in a chat', () => shareInChat(`track:${t.id}`)]);
  if (mine) {
    m.push(['Edit', () => session.open(`/edit/${t.id}`)]);
    if (!photo && !t.battleOnly) {
      const top = me.pinned?.id === t.id;
      m.push(['Start a battle with it', () => battleWith(t)]);
      m.push(['Get judged on this one', () => act(async () => { await api.put('/v1/judge/for', { trackId: t.id }); session.say(`Your listens go to ${t.title} now`); })]);
      m.push([top ? 'Take off the top of my page' : 'Pin to my page', () => act(async () => { session.me = (await api.patch('/v1/me', { pinnedTrackId: top ? null : t.id })).user; session.say('Done'); })]);
      m.push(['Credits for more listens', () => moreListens(t)]);
    }
    m.push(['!Delete', () => ask(`Delete ${photo ? 'this photo' : t.title}?`, 'It goes for everyone, with its plays, likes and comments. The song in your studio stays.', 'Delete', () => act(async () => {
      await api.delete(`/v1/tracks/${t.id}`);
      if (player.current === t.id) player.stop();
      session.gone.add(t.id);
      session.say('Deleted');
      if (session.path === `/track/${t.id}`) session.back();
    }))]);
  } else {
    if ((t.feats || []).some(session.isMe)) m.push(['Take me off this song', () => ask('Take your name off?', 'The song stays up without you on it.', 'Take me off', () => act(async () => { await api.delete(`/v1/tracks/${t.id}/feat`); session.say("You're off it"); }))]);
    if (!photo) m.push([`Call ${label(t.artist)} to battle`, () => session.open(`/verse?call=${t.artist.handle}`)]);
    m.push(['Report', () => report('track', t.id)]);
    if (me.role === 'admin') m.push([t.featured ? 'Take it off Featured' : 'Feature it', () => act(async () => { await api.post('/v1/admin/feature', { trackId: t.id, on: !t.featured }); session.say(t.featured ? 'Not featured any more' : 'Featured'); })]);
  }
  return m;
}
/** Everyone on a song with several artists. */
export const peopleOf = (t) => session.show(() => html`<${SheetBody} title="On this song">${peopleOn(t).map((p) => html`<${PersonRow} key=${p.handle} person=${p} follow=${false}/>`)}<//>`);

// Sharing ---------------------------------------------------------------------

/** Sends a song into a chat, or out as a link anyone can hear. */
export function share(t0) {
  if (!session.signedIn) return session.open('/account');
  return session.show(({ close }) => {
    useSession();
    const t = session.now(t0), mine = session.isMe(t.artist), photo = isPhoto(t);
    const out = (link) => sendOut(`${t.title} by ${names(t)}`, location.origin + link);
    return html`<${SheetBody} title=${`Share ${photo ? 'this photo' : t.title}`}>
      <${MenuRow} text="Send in a chat" g="Chat" onClick=${() => { close(); shareInChat(`track:${t.id}`); }}/>
      ${!photo && (t.link || mine) && html`<${MenuRow} text="Send a link" g="Share" about=${t.link ? 'Plays for anyone who opens it, without an account' : 'Makes a page where anyone can hear it, without an account'} onClick=${() => act(async () => { const link = t.link || session.fresh((await api.put(`/v1/tracks/${t.id}/share`)).track).link; if (link) { close(); out(link); } })}/>`}
      ${t.link && html`<${MenuRow} text="Copy the link" g="Copy" onClick=${async () => { close(); await copy(location.origin + t.link); session.say('Copied'); }}/>`}
      ${t.link && mine && html`<${MenuRow} text="Take the link down" g="Close" about="The page stops working for everyone who has it" onClick=${() => act(async () => { session.fresh((await api.delete(`/v1/tracks/${t.id}/share`)).track); close(); session.say('The link is gone'); })}/>`}
      ${!t.link && !mine && !photo && html`<p class="small pad">${label(t.artist)} hasn't opened this one to people outside Deivox.</p>`}<//>`;
  });
}
/** Picks a chat for [what] ("track:t_1") and sends it there with a word if there is one. */
export function shareInChat(what) {
  if (!session.signedIn) return session.open('/account');
  return session.show(({ close }) => {
    const [note, setNote] = useState('');
    const [sent, setSent] = useState({});
    const chats = useLoad('chats-false', () => api.get('/v1/chats'));
    const send = async (key, path) => {
      setSent((s) => ({ ...s, [key]: true }));
      try { await api.post(path, { body: note.trim(), attach: what }); } catch (e) { setSent((s) => ({ ...s, [key]: false })); session.say(session.trouble(e)); }
    };
    return html`<${SheetBody} title="Send to"><div class="pad"><${Input} value=${note} onInput=${setNote} placeholder="Say something with it" max=${500} capitals/></div>
      <div class="sheetlist"><${Ready} load=${chats}>${(l) => (l.chats.length ? l.chats.map((c) => {
        const key = c.room ? `r${c.room.id}` : `d${c.dm.handle}`;
        return html`<div class="row" key=${key}>${c.room ? html`<${Emblem} picture=${c.room.picture} name=${c.room.name} size=${42}/>` : html`<${Face} person=${c.dm} size=${42}/>`}<span class="grow title cut">${c.room ? c.room.name : label(c.dm)}</span>
          <${Push} small text=${sent[key] ? 'Sent' : 'Send'} look=${sent[key] ? 'quiet' : 'main'} disabled=${sent[key]} onClick=${() => send(key, c.room ? `/v1/rooms/${c.room.id}/messages` : `/v1/messages/${q(c.dm.handle)}`)}/></div>`;
      }) : html`<p class="small pad">No chats yet. Start one from someone's page.</p>`)}<//></div>
      <div class="pad col"><${Push} text="Done" look="quiet" onClick=${close}/></div><//>`;
  });
}

// Playlists -------------------------------------------------------------------

export function addToPlaylist(t) {
  if (!session.signedIn) return session.open('/account');
  return session.show(({ close }) => {
    const mine = useLoad(`lists-with-${t.id}`, async () => (await api.get(`/v1/me/playlists?track=${t.id}`)).playlists);
    const flip = (p) => { mine.set(mine.value.map((x) => (x.id === p.id ? { ...x, has: !p.has, songs: x.songs + (p.has ? -1 : 1) } : x))); act(() => api.set(`/v1/playlists/${p.id}/tracks/${t.id}`, !p.has)); };
    return html`<${SheetBody} title="Add to a playlist"><${MenuRow} text="New playlist" g="Plus" onClick=${() => newPlaylist(t.id)}/>
      <div class="sheetlist"><${Ready} load=${mine} rows=${3}>${(l) => l.map((p) => html`<button type="button" class="row" key=${p.id} aria-pressed=${!!p.has} onClick=${() => flip(p)}><${PlaylistArt} list=${p} className="c46"/><span class="grow"><span class="title cut">${p.title}</span><span class="small">${count(p.songs, 'song')}</span></span><${Icon} g=${p.has ? 'Check' : 'Plus'} color=${p.has ? 'var(--on)' : 'var(--dim)'}/></button>`)}<//></div>
      <div class="pad col"><${Push} text="Done" look="quiet" onClick=${close}/></div><//>`;
  });
}
export const newPlaylist = (first) => askLine('New playlist', 'Name it', (name) => name && act(async () => {
  const p = (await api.post('/v1/playlists', { title: name })).playlist;
  if (first) { await api.put(`/v1/playlists/${p.id}/tracks/${first}`); session.say(`Added to ${name}`); } else session.open(`/playlist/${p.id}`);
}), { yes: 'Make it' });

// Being seen ------------------------------------------------------------------

/** A day at the front of Hot: one a week is free, more cost credits earned by judging. */
export const pushToHot = (t) => session.show(({ close }) => {
  const desk = useLoad('push', () => api.get('/v1/push'));
  const push = (paid) => { close(); act(async () => { await api.post(`/v1/tracks/${t.id}/push`, { with: paid ? 'credits' : undefined }); session.say(`${t.title} is in Hot`); session.refreshMe(); }); };
  return html`<${SheetBody} title=${`Send ${t.title} to Hot`}><${Ready} load=${desk} rows=${2}>${(d) => {
    const ends = (d.running || []).find((r) => r.trackId === t.id)?.endsAt, cost = d.creditCost ?? 20, left_ = d.creditPushesLeft ?? 0;
    return html`<div class="pad col"><p class="dim">${ends ? `It's in Hot now, for ${left(ends)} more.` : `For ${d.hours ?? 24} hours your song gets fresh places near the top of Hot. ${(d.freeEach ?? 1) > 1 ? `As a member you have ${d.freeEach} free sends a week.` : 'Everyone has one free send a week, whoever they are.'}`}</p>
      ${!ends && (d.available ? html`<${Push} text=${(d.freeEach ?? 1) > 1 ? 'Use a free send' : "Use this week's free send"} look="fame" icon="Fire" onClick=${() => push(false)}/>${(d.freeEach ?? 1) > 1 && html`<p class="small">${d.freeLeft} of ${d.freeEach} left this week.</p>`}` : html`<p class="small">${(d.freeEach ?? 1) > 1 ? `Your free sends are used. New ones come ${weekday(d.nextAt)}.` : `Your free send is used. The next one comes ${weekday(d.nextAt)}.`}</p>
        <${Push} text=${`Send for ${cost} credits`} look="fame" icon="Fire" disabled=${d.credits < cost || !left_} onClick=${() => push(true)}/>
        <p class="small">${!left_ ? 'That was the last one for this week.' : d.credits < cost ? `You have ${d.credits}. Judging other people's songs earns one each.` : `You have ${d.credits}. ${count(left_, 'send')} left this week.`}</p>
        ${d.credits < cost && html`<${Push} text="Judge now" look="quiet" icon="Gem" onClick=${() => session.open('/judge')}/>`}${(d.freeEach ?? 1) < (d.memberEach ?? 0) && html`<${Push} text=${`Members have ${d.memberEach} free sends a week`} look="quiet" icon="Star" onClick=${() => { close(); session.open('/membership'); }}/>`}`)}</div>`;
  }}<//><//>`;
});
/** Turns judging credits into listens from judges. */
const moreListens = (t) => session.show(({ close }) => {
  const have = session.me?.credits || 0;
  return html`<${SheetBody} title=${`More ears on ${t.title}`} about=${`Every credit brings one more judge to this song. You have ${count(have, 'credit')}.`}><div class="pad col">
    ${[5, 10, 20].map((n) => html`<${Push} key=${n} text=${`${n} listens for ${n} credits`} look=${n === 5 ? 'main' : 'quiet'} disabled=${have < n} onClick=${() => { close(); act(async () => { await api.post(`/v1/tracks/${t.id}/listens`, { count: n }); session.say(`${n} more judges will hear it`); session.refreshMe(); }); }}/>`)}
    ${have < 5 && html`<${Push} text="Judge songs to earn credits" look="fame" icon="Gem" onClick=${() => session.open('/judge')}/>`}</div><//>`;
});
/** For whoever runs Deivox: gives someone membership, or ends it. */
const giveMembership = (p) => session.show(({ close }) => {
  const name = p.displayName || p.handle, give = (days, done) => { close(); session.guarded(async () => { await api.post('/v1/admin/membership', { handle: p.handle, days }); session.blockTurn++; session.say(done); }); };
  return html`<${SheetBody} title=${`Membership for ${name}`} about=${p.premium ? 'They are a member now. More days are added on.' : 'They get a note about it.'}><div class="pad col">
    ${[7, 30, 90, 365].map((d) => html`<${Push} key=${d} text=${d === 365 ? 'A year' : `${d} days`} look=${d === 30 ? 'main' : 'quiet'} onClick=${() => give(d, `${name} is a member`)}/>`)}${p.premium && html`<${Push} text="End it now" look="danger" onClick=${() => give(0, "It's ended")}/>`}</div><//>`;
});
/** Starts a battle with a song that is up already. */
const battleWith = (t) => session.show(({ close }) => {
  const [who, set] = useState('');
  return html`<${SheetBody} title=${`Battle with ${t.title}`} about="Call someone out by name, or leave it empty and anyone can step up."><div class="pad col"><${HandleInput} value=${who} onInput=${set}/>
    <${Push} text=${who.trim() ? 'Call them out' : 'Open it to anyone'} icon="Battle" onClick=${() => { close(); act(async () => { const b = (await api.post('/v1/battles', { trackId: t.id, to: who.trim().replace(/^@/, '').toLowerCase() })).battle; session.open(`/battle/${b.id}`); }); }}/></div><//>`;
});

// Keeping it clean ------------------------------------------------------------

const REASONS = [['spam', 'Spam'], ['harassment', 'Harassment or bullying'], ['hate', 'Hate'], ['sexual', 'Sexual content'], ['violence', 'Violence or threats'], ['copyright', "It uses someone's work without permission"], ['self_harm', 'Someone may be in danger'], ['other', 'Something else']];
export function report(type, id) {
  if (!session.signedIn) return session.open('/account');
  return session.show(({ close }) => {
    const [why, setWhy] = useState(null);
    const [note, setNote] = useState('');
    if (!why) return html`<${SheetBody} title="What's wrong with it?"><div class="sheetlist">${REASONS.map(([k, name]) => html`<${MenuRow} key=${k} text=${name} arrow onClick=${() => setWhy(k)}/>`)}</div><//>`;
    return html`<${SheetBody} title="Anything to add?" about="A person looks at every report. They won't be told it was you."><div class="pad col"><${Input} value=${note} onInput=${setNote} placeholder="What should we know? You can leave this empty" max=${500} lines=${3}/>
      <${Push} text="Report it" onClick=${() => { close(); act(async () => { await api.post('/v1/reports', { targetType: type, targetId: id, reason: why, note: note.trim() }); session.say("Thank you. We'll look at it"); }); }}/></div><//>`;
  });
}
/** The ⋮ of someone else's page. */
export function personMenu(p) {
  if (!session.signedIn) return [['Sign in', () => session.open('/account')]];
  const m = [['Call to battle', () => session.open(`/verse?call=${p.handle}`)], ['Invite to collab', () => session.open(`/collab/new?with=${p.handle}`)], ['Message', () => session.open(`/chat/${p.handle}`)]];
  if (session.me.role === 'admin') m.push([p.verified ? 'Take the tick away' : 'Verify', () => act(async () => { await api.post('/v1/admin/verify', { handle: p.handle, on: !p.verified }); session.blockTurn++; session.say('Done'); })], ['Give membership', () => giveMembership(p)]);
  m.push(['Report', () => report('user', p.id)]);
  m.push(p.youBlocked ? ['Unblock', () => block(p.handle, false)] : ['!Block', () => askBlock(p.handle, label(p))]);
  return m;
}
export const askBlock = (handle, name, then) => ask(`Block ${name}?`, "You won't see or hear each other anywhere on Deivox. They aren't told.", 'Block', async () => { await block(handle, true); then?.(); });
export const block = (handle, on) => act(async () => { await api.set(`/v1/users/${q(handle)}/block`, on); session.blockTurn++; session.say(on ? 'Blocked' : 'Unblocked'); });

/** The password again, before something that matters. */
session.askPassword = (then) => session.show(({ close }) => {
  const [password, set] = useState('');
  const [wrong, setWrong] = useState(null);
  const [busy, setBusy] = useState(false);
  const go = async () => { setBusy(true); try { await session.confirm(password); close(); then(); } catch (e) { setWrong(session.trouble(e)); setBusy(false); } };
  return html`<${SheetBody} title="Your password" about="To make sure it's you."><div class="pad col"><${PasswordInput} label="Password" value=${password} onInput=${(x) => { set(x); setWrong(null); }} onDone=${go}/>${wrong && html`<p class="small" style="color:var(--red)">${wrong}</p>`}
    <${Push} text=${busy ? 'Checking' : 'Go on'} disabled=${!password || busy} onClick=${go}/></div><//>`;
});
