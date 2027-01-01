// What can be done with a song, a person or a battle from anywhere: the menus
// and the sheets they open.
import { useFeatures, knowFeatures } from './quiet.js';
import { html, useState } from './vendor/preact.js';
import { session, useSession, useLoad, api, q, isPhoto, peopleOn, names, label, left, weekday, count, sendOut, copy } from './core.js';
import { player } from './player.js';
import { canShareSongLink, hasSongLink, resolveSongLink } from './song-links.js';
import { SheetBody, MenuRow, SwitchRow, Bar, Push, Input, Ready, Face, Emblem, Icon, Tag, HandleInput, PasswordInput, ask, askLine, act } from './look.js';
import { PersonRow, PlaylistArt } from './cards.js';
import { teamTools } from './tools.js';
import { AskedOn } from './tagging.js';
import { Missing, dollars, goPay } from './shop.js';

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
      m.push(['Pitch to Deivox playlists', () => ask('Submit for playlist review?', 'This replaces your pending pitch. The team chooses songs for official playlists. Submission is free.', 'Submit', () => act(async () => {
        await api.post('/v1/pitches/' + t.id, {}); session.say('Sent for playlist review');
      }), false)]);
      m.push(['Start a battle with it', () => battleWith(t)]);
      m.push(['Get judged on this one', () => act(async () => { await api.put('/v1/judge/for', { trackId: t.id }); session.say(`Your listens go to ${t.title} now`); })]);
      m.push([top ? 'Take off the top of my page' : 'Pin to my page', () => act(async () => { session.me = (await api.patch('/v1/me', { pinnedTrackId: top ? null : t.id })).user; session.say('Done'); })]);
      m.push(['Get feedback', () => session.open(`/get-feedback/${t.id}`)]);
      m.push(['Get more judges', () => moreJudges(t)]);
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
    if (!photo && !t.battleOnly) m.push(['Send it to Hot', () => pushToHot(t)]);
    if (!photo) m.push([`Call ${label(t.artist)} to battle`, () => session.open(`/verse?call=${t.artist.handle}`)]);
    m.push(['Report', () => report('track', t.id)]);
  }
  if (me.team > 0) m.push(['Team tools', () => teamTools('track', t.id)]);
  return !photo && t.audio && !t.battleOnly ? [...toHear(t), ...m] : m;
}
/** What anybody can do with a song they hear. */
const toHear = (t) => [
  ...(player.track && player.current !== t.id ? [['Play it next', () => player.add(t, true)], ['Add to the queue', () => player.add(t)]] : []),
  ['Station from this song', () => session.open(`/station/song:${t.id}`)],
];
/** Everyone on a song with several artists. */
// Asked, and looking for themselves here: this is where they say yes.
export const peopleOf = (t) => session.show(({ close }) => html`<${SheetBody} title="On this song">${session.now(t).asksYou && html`<div class="gap"><${AskedOn} t=${t} then=${close}/></div>`}${peopleOn(t).map((p) => html`<${PersonRow} key=${p.handle} person=${p} follow=${false}/>`)}${(t.guests || []).map((g) => html`<div class="row" key=${g}><span class="cspot guestspot"><${Icon} g="Person" size=${20}/></span><span class="grow"><span class="title">${g}</span><span class="small">Not on Deivox</span></span></div>`)}<//>`);

// Sharing ---------------------------------------------------------------------

/** Sends a song into a chat, or out as a link anyone can hear. */
export function share(t0) {
  if (!session.signedIn) return session.open('/account');
  return session.show(({ close }) => {
    useSession();
    const t = session.now(t0), mine = session.isMe(t.artist), photo = isPhoto(t);
    const linked = hasSongLink(t), canShare = canShareSongLink(t, mine);
    const about = linked ? 'Plays for anyone who opens it, without an account' : 'Makes a page where anyone can hear it, without an account';
    const withSongLink = (use) => act(async () => {
      // Recheck the current track in case the link was removed while the sheet was open.
      const current = session.now(t);
      const url = await resolveSongLink(current, session.isMe(current.artist), location.origin, async () => {
        const { track } = (await api.put(`/v1/tracks/${current.id}/share`)) ?? {};
        return track?.id === current.id ? session.fresh(track) : null;
      });
      if (!url) { session.say("The song link isn't available. Try again."); return; }
      close();
      await use(url);
    });
    return html`<${SheetBody} title=${`Share ${photo ? 'this photo' : t.title}`}>
      <${MenuRow} text="Send in a chat" g="Chat" onClick=${() => { close(); shareInChat(`track:${t.id}`); }}/>
      ${canShare && html`<${MenuRow} text="Send a link" g="Share" about=${about} onClick=${() => withSongLink(url => sendOut(`${t.title} by ${names(t)}`, url))}/>`}
      ${canShare && html`<${MenuRow} text="Copy the link" g="Copy" about=${linked ? null : about} onClick=${() => withSongLink(async url => { await copy(url); session.say('Copied'); })}/>`}
      ${!photo && linked && mine && html`<${MenuRow} text="Take the link down" g="Close" about="The page stops working for everyone who has it" onClick=${() => act(async () => { session.fresh((await api.delete(`/v1/tracks/${t.id}/share`)).track); close(); session.say('The link is gone'); })}/>`}
      ${!linked && !mine && !photo && html`<p class="small pad">${label(t.artist)} hasn't opened this one to people outside Deivox.</p>`}<//>`;
  });
}
export function shareProfile(profile) {
  const mine = session.isMe(profile);
  session.show(({ close }) => html`<${SheetBody} title="Share artist profile">
    ${profile.publicProfileUrl ? html`
      <${MenuRow} text="Send a link" g="Share" onClick=${() => { close(); sendOut(label(profile), profile.publicProfileUrl); }}/>
      <${MenuRow} text="Copy the link" g="Copy" onClick=${async () => { close(); await copy(profile.publicProfileUrl); session.say('Copied'); }}/>
      ${mine && html`<${MenuRow} text="Take the link down" g="Close" onClick=${() => act(async () => {
        await api.delete('/v1/me/public-profile'); close(); await session.refreshMe();
      })}/>`}` : mine && html`
      <p class="small pad">A public artist page shows your display name, artwork and the songs you’ve shared publicly.</p>
      <${MenuRow} text="Make a public profile link" g="Share" onClick=${() => act(async () => {
        const { url } = await api.put('/v1/me/public-profile');
        close(); await session.refreshMe(); shareProfile({ ...profile, publicProfileUrl: url });
      })}/>`}
  <//>`);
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
    // Deivox's own come first for the team: that's where everyone finds a song.
    const team = session.me?.team > 0;
    const mine = useLoad(`lists-with-${t.id}`, async () => { const r = await api.get(`/v1/me/playlists?track=${t.id}`); return team ? [...r.playlists.filter((p) => p.official), ...(r.official || []), ...r.playlists.filter((p) => !p.official)] : r.playlists; });
    const flip = (p) => { mine.set(mine.value.map((x) => (x.id === p.id ? { ...x, has: !p.has, songs: x.songs + (p.has ? -1 : 1) } : x))); act(() => api.set(`/v1/playlists/${p.id}/tracks/${t.id}`, !p.has)); };
    return html`<${SheetBody} title="Add to a playlist"><${MenuRow} text="New playlist" g="Plus" onClick=${() => newPlaylist(t.id)}/>${team && html`<${MenuRow} text="New Deivox playlist" g="Shield" tint="var(--warn)" about="Everyone sees it, and the team fills it together" onClick=${() => newPlaylist(t.id, true)}/>`}
      <div class="sheetlist"><${Ready} load=${mine} rows=${3}>${(l) => l.map((p) => html`<button type="button" class="row" key=${p.id} aria-pressed=${!!p.has} onClick=${() => flip(p)}><${PlaylistArt} list=${p} className="c46"/><span class="grow"><span class="title cut">${p.title}</span><span class="small">${count(p.songs, 'song')}</span></span>${p.official && html`<${Tag} text="Deivox" color="var(--warn)" icon="Shield"/>`}<${Icon} g=${p.has ? 'Check' : 'Plus'} color=${p.has ? 'var(--on)' : 'var(--dim)'}/></button>`)}<//></div>
      <div class="pad col"><${Push} text="Done" look="quiet" onClick=${close}/></div><//>`;
  });
}
export const newPlaylist = (first, official) => askLine(official ? 'New Deivox playlist' : 'New playlist', 'Name it', (name) => name && act(async () => {
  const p = (await api.post('/v1/playlists', { title: name, official: !!official })).playlist;
  if (first) { await api.put(`/v1/playlists/${p.id}/tracks/${first}`); session.say(`Added to ${name}`); } else session.open(`/playlist/${p.id}`);
}), { yes: 'Make it' });

// Being seen ------------------------------------------------------------------

/** A day at the front of Hot, for your song or somebody else's: with a free send, and when those are used, for credits. */
export const pushToHot = (t) => session.show(({ close }) => {
  const mine = session.isMe(t.artist), who = label(t.artist), desk = useLoad(`push-${t.id}`, () => api.get(`/v1/push?track=${t.id}`));
  const push = (paid) => { close(); act(async () => { await api.post(`/v1/tracks/${t.id}/push`, { with: paid ? 'credits' : undefined }); session.say(`${t.title} is in Hot`); session.refreshMe(); }); };
  return html`<${SheetBody} title=${`Send ${t.title} to Hot`}><${Ready} load=${desk} rows=${2}>${(d) => {
    const s = d.song || {}, ends = s.endsAt ?? (d.running || []).find((r) => r.trackId === t.id)?.endsAt, cost = d.creditCost ?? 20, left_ = d.creditPushesLeft ?? 0, each = d.freeEach ?? 1, free = d.available && s.freeOk !== false;
    if (ends) return html`<div class="pad col"><p class="dim">It's in Hot now, for ${left(ends)} more.</p></div>`;
    if (s.allowed === false) return html`<div class="pad col"><p class="dim">${who} would rather send their songs themselves.</p></div>`;
    return html`<div class="pad col"><p class="dim">For ${d.hours ?? 24} hours ${mine ? 'your song' : 'it'} gets fresh places near the top of Hot. ${each > 1 ? `As a member you have ${each} free sends a week.` : 'Everyone has one free send a week, whoever they are.'}</p>
      ${!mine && html`<p class="small">It counts as your send, and ${who} hears that it was you.</p>`}
      ${free ? html`<${Push} text=${each > 1 ? 'Use a free send' : "Use this week's free send"} look="fame" icon="Fire" onClick=${() => push(false)}/>${each > 1 && html`<p class="small">${d.freeLeft} of ${each} left this week.</p>`}`
        : html`<p class="title">${d.available ? `${who} had enough free sends from others this week` : each > 1 ? 'Your free sends are used' : 'Your free send is used'}</p><p class="small">${each > 1 && !d.available ? 'New ones come' : 'A new one comes'} ${weekday(d.nextAt)}. You can send it now for ${cost} credits.</p>
        ${!left_ ? html`<p class="small">That was the last one for credits this week.</p>` : s.room === false ? html`<p class="small">Hot has too few songs right now for a boost to show. Your credits stay with you.</p>` : d.credits < cost ? html`<${Missing} cost=${cost} have=${d.credits} where=${`/track/${t.id}`}/>`
          : html`<${Push} text=${`Send it for ${cost} credits`} look="fame" icon="Rocket" onClick=${() => push(true)}/><p class="small">You have ${d.credits}. ${count(left_, 'send')} for credits left this week.</p>`}
        <p class="small">A boost gets one place in five and is marked as one. Its plays count for ${mine ? 'you' : 'them'}, but for no chart.</p>
        ${each < (d.memberEach ?? 0) && html`<${Push} text=${`Members have ${d.memberEach} free sends a week`} look="quiet" icon="Star" onClick=${() => { close(); session.open('/membership'); }}/>`}`}</div>`;
  }}<//><//>`;
});
/** Membership for somebody else: for credits, or by card. It never renews. */
export const giftTo = (p) => session.show(({ close }) => {
  const desk = useLoad(`gift-${p.handle}`, () => api.get(`/v1/gift/${q(p.handle)}`)), [quiet, setQuiet] = useState(false), name = label(p);
  const give = (s) => ask(`Give ${name} ${s.days === 7 ? 'a week' : 'a month'}?`, `It takes ${s.credits} of your ${count(desk.value.credits, 'credit')}.`, 'Give it', () => act(async () => { await api.post(`/v1/gift/${q(p.handle)}`, { days: s.days, quiet }); session.refreshMe(); session.say(`${name} is a member now`); }), false);
  return html`<${SheetBody} title=${`Give ${name} membership`} about="It adds to the time they have, and never renews by itself."><${Ready} load=${desk} rows=${2}>${(d) => { const least = Math.min(...d.sizes.map((s) => s.credits)); return d.enough ? html`<div class="pad col"><p class="dim">${name} is a member for a good while already.</p></div>` : html`<div class="pad col">
    ${d.card && html`<${Push} look="fame" icon="Star" text=${`A month for ${dollars(d.card.cents)}`} onClick=${() => goPay('gift', `A month for ${name}, ${dollars(d.card.cents)} once`, `/u/${p.handle}`, { to: p.handle, quiet })}/>`}
    ${d.sizes.map((s) => html`<${Push} key=${s.days} look=${d.card ? 'quiet' : 'fame'} icon="Gem" text=${`${s.days === 7 ? 'A week' : 'A month'} for ${s.credits} credits`} disabled=${d.credits < s.credits} onClick=${() => give(s)}/>`)}
    <p class="small">You have ${count(d.credits, 'credit')}.${d.credits < least ? ' Judging songs earns one each.' : ''}</p>
    <${SwitchRow} bare text="Leave my name out" on=${quiet} about="They hear that somebody gave it to them, and not who" onChange=${setQuiet}/></div>`; }}<//><//>`;
});
/** More ears from judges: a session with a promise, or extra listens as they come. */
export const moreJudges = (t) => session.show(() => {
  const desk = useLoad(`session-${t.id}`, () => api.get(`/v1/tracks/${t.id}/session`));
  const spend = (cost, what, about, go) => ask(what, `${about} It takes ${cost} of your ${count(desk.value.credits, 'credit')}.`, 'Yes, get them', () => act(async () => { await go(); session.refreshMe(); }), false);
  return html`<${SheetBody} title=${`More judges for ${t.title}`}><${Ready} load=${desk} rows=${3}>${(d) => { const on = d.running, last = d.last, none = d.sizes.every((s) => !s.open); return html`<div class="pad col sheetlist tall">
    ${on ? html`<p class="title">Your judge session is on</p><${Bar} value=${on.heard / Math.max(1, on.judges)} color="var(--warn)" height=${7}/><p class="small">${on.heard} of ${on.judges} judges heard it, ${left(on.endsAt)} to go. If some are missing at the end, you get their credits back.</p>` : html`<p class="title">Judge session</p>
      <p class="dim">Free first listens go first. Your session runs for ${d.hours} hours. For every judge that's missing you get the credits back.</p>
      ${d.sizes.map((s) => html`<${Push} key=${s.judges} look="fame" icon="Gem" text=${`${s.judges} judges for ${s.credits} credits`} disabled=${!s.open || d.credits < s.credits} onClick=${() => spend(s.credits, `Get ${s.judges} judges?`, `They hear it within ${d.hours} hours, or you get credits back.`, async () => { await api.post(`/v1/tracks/${t.id}/session`, { judges: s.judges }); session.say('Your judge session is on'); })}/>`)}
      ${none ? html`<p class="small">There aren't enough judges around for a session yet. It opens when ${d.sizes[0]?.judges} of them can hear you.</p>` : d.sizes.some((s) => !s.open) && html`<p class="small">${d.judgesAround} judges can hear you right now, so the bigger ones have to wait.</p>`}
      ${last && html`<p class="small">${last.back > 0 ? `Last time ${last.heard} of ${last.judges} judges heard it, and ${last.back} credits came back.` : `Last time all ${last.judges} judges heard it.`}</p>`}`}
    <p class="small">${d.feedbackOnly ? 'Sessions and extra listens give you feedback. These scores stay out of charts and contests.' : "Judges aren't told that you paid."}</p><p class="title apart">Extra listens</p><p class="dim">One credit brings one more judge, whenever one comes by.</p>
    <div class="three">${[5, 10, 20].map((n) => html`<${Push} key=${n} text=${`${n}`} look="quiet" disabled=${d.credits < n} onClick=${() => spend(n, `Get ${n} more listens?`, 'They come one by one, without a set time.', async () => { await api.post(`/v1/tracks/${t.id}/listens`, { count: n }); session.say(`${n} more judges will hear it`); })}/>`)}</div><p class="small">You have ${count(d.credits, 'credit')}. <a class="accent" href="/shop">Get more</a></p>
    ${d.credits < 5 && html`<${Push} text="Judge songs to earn credits" look="quiet" icon="Gem" onClick=${() => session.open('/judge')}/>`}</div>`; }}<//><//>`;
});
/** Starts a battle with a song that is up already. */
const battleWith = (t) => session.show(({ close }) => {
  const [who, set] = useState('');
  return html`<${SheetBody} title=${`Battle with ${t.title}`} about="Call someone out by name, or leave it empty and anyone can step up."><div class="pad col"><${HandleInput} value=${who} onInput=${set}/>
    <${Push} text=${who.trim() ? 'Call them out' : 'Open it to anyone'} icon="Battle" onClick=${() => { close(); act(async () => { const b = (await api.post('/v1/battles', { trackId: t.id, to: who.trim().replace(/^@/, '').toLowerCase() })).battle; session.open(`/battle/${b.id}`); }); }}/></div><//>`;
});

// Keeping it clean ------------------------------------------------------------

export const REASONS = [['spam', 'Spam'], ['harassment', 'Harassment or bullying'], ['hate', 'Hate'], ['sexual', 'Sexual content'], ['violence', 'Violence or threats'], ['copyright', "It uses someone's work without permission"], ['self_harm', 'Someone may be in danger'], ['other', 'Something else']];
/** Offered while the safety desk is on, and first. */
const SAFETY = ['child_safety', 'Sexual, and about someone under 18'];
export async function report(type, id) {
  if (!session.signedIn) return session.open('/account');
  await knowFeatures();
  return session.show(({ close }) => {
    const [why, setWhy] = useState(null);
    const [note, setNote] = useState(''), on = useFeatures().safety;
    if (!why) return html`<${SheetBody} title="What's wrong with it?"><div class="sheetlist">${[...(on ? [SAFETY] : []), ...REASONS].map(([k, name]) => html`<${MenuRow} key=${k} text=${name} arrow onClick=${() => setWhy(k)}/>`)}</div><//>`;
    return html`<${SheetBody} title="Anything to add?" about="A person looks at every report. They won't be told it was you."><div class="pad col"><${Input} value=${note} onInput=${setNote} placeholder="What should we know? You can leave this empty" max=${500} lines=${3}/>
      <${Push} text="Report it" onClick=${() => { close(); act(async () => { await api.post('/v1/reports', { targetType: type, targetId: id, reason: why, note: note.trim() }); session.say("Thank you. We'll look at it"); }); }}/></div><//>`;
  });
}
/** The ⋮ of someone else's page. */
export function personMenu(p) {
  if (!session.signedIn) return [['Sign in', () => session.open('/account')]];
  const m = [['Call to battle', () => session.open(`/verse?call=${p.handle}`)], ['Invite to collab', () => session.open(`/collab/new?with=${p.handle}`)], ['Message', () => session.open(`/chat/${p.handle}`)], ['Give membership', () => giftTo(p)]];
  m.push(['Report', () => report('user', p.id)]);
  m.push(p.youBlocked ? ['Unblock', () => block(p.handle, false)] : ['!Block', () => askBlock(p.handle, label(p))]);
  if (session.me.team > 0) m.push(['Team tools', () => teamTools('user', p.id)]);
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
