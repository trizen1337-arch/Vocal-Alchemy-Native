// What happened while you were away, what waits for your answer, and songs
// passed back and forth.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, usePages, api, q, label, ago, left, longDay, count, grouped } from './core.js';
import { player } from './player.js';
import { cx, Icon, IconButton, Push, Page, Scroll, More, Tabs, Chips, Face, Cover, PlayDisc, Empty, Ready, Waiting, Panel, Bar, MenuRow, MoreMenu, Labeled, HandleInput, SheetBody, ask, act, pickFile } from './look.js';
import { SongRow, REACTIONS, BATTLE, FEAT, PINK, SKY, CYPHER } from './cards.js';
import { Measure, PlaysByDay } from './feed.js';
import { MixRow } from './post.js';
import { AskedOn } from './tagging.js';
import { studio } from './door.js';
import { download } from './battles.js';
import { teamWords } from './tools.js';
import { SharedRow } from './collabs.js';
import { CypherRow } from './cyphers.js';

const emoji = (k) => (REACTIONS.find((r) => r[0] === k) || ['', k])[1].split(' ')[0];
/** A notice in words: *stars* mark what stands out. */
export function noticeLine(n) {
  const name = n.who ? label(n.who) : 'Someone', more = n.more || 0, body = n.body || '', plain = body.replace(/\*/g, '');
  const by = `*${name}*${more === 1 ? ' and one other' : more > 1 ? ` and ${more} others` : ''}`, song = `*${n.title?.trim() ? n.title : n.trackId ? 'your photo' : 'your song'}*`, said = body.trim() ? `: ${plain}` : '';
  const place = (s) => ({ 1: 'first', 2: 'second', 3: 'third' }[+s] || `${s}th`), [first, ...rest] = body.split('|'), n1 = /^\d+$/.test(body) ? grouped(+body) : body;
  const words = {
    like: `${by} liked ${song}`, react: `${by} threw ${emoji(body)} at ${song}`, comment: `${by} on ${n.trackId ? song : 'your battle'}${said}`, reply: `${by} answered you${said}`, comment_like: `${by} liked what you said on ${song}`,
    mention: `${by} mentioned you${said}`, feat: `${by} put you on ${song}`, feat_ask: `${by} says you're on ${song}. Say yes, and it's on your page`, feat_yes: `${by} is on ${song} now`, follow: `${by} follows you now`, judged: more > 0 ? `${more + 1} judges heard ${song}${said}` : `A judge heard ${song}${said}`,
    helpful: `${by} found your words on ${song} helpful. That's a credit for you`, milestone: `${song} passed *${n1} plays*`, featured: `${song} is *featured* now`, verified: "You're *verified*. The tick is on your name",
    signed_in: `Someone signed in on *${body}*. If that wasn't you, change your password`, friend_joined: `${by} joined with your invite`, friend_posted: `${by} posted a first song. You get ${body} credits for bringing them`,
    title: `You have a new title: *${plain}*`,
    mix: '*Your week* has new songs. They stay until Monday',
    beat_used: `${by} made ${song} on your beat *${body}*`, beat_saved: `${by} saved your beat *${body}*`, beatday_won: `${song} came *${place(body)}* on the beat of the day`, chart_won: `${song} finished the week in *${place(body)} place*`,
    clash_won: `*${body.trim() || 'Your crew'}* won the crew clash`, contest_won: `You came *${place(first)}* in *${rest.join('|')}*`, called_out: `${by} calls you out${body.trim() ? `: *${plain}*` : ''}`,
    battle_on: `${by} answered. Voting is open`, battle_declined: `${by} passed on your battle`, battle_expired: `${by} didn't answer in time`, battle_won: `You *won* against ${by}, ${body}%`, battle_lost: `${by} took this one, you got ${body}%`, battle_draw: `You and ${by} came out even`,
    collab_new: `${by} started *${body}* with you`, collab_ask: `${by} wants to make *${body}* with you`, collab_yes: `${by} is in on *${body}*`, collab_turn: `${by} passed *${body}* back. It's your turn`, collab_done: `${by} marked *${body}* as done`,
    cypher_ask: `${by} wants you on the cypher *${plain}*`, cypher_in: `${by} took a spot in *${plain}*`, cypher_verse: `${by} sent a verse for *${plain}*`, cypher_ready: `Every verse for *${plain}* is in. Put it together`, cypher_again: `${by} would like another take for *${plain}*`,
    cypher_posted: `The cypher *${plain}* is up, with you on it`, cypher_off: `${by} called off the cypher *${plain}*`,
    shared_ask: `${by} wants you on the song *${plain}*`, shared_yes: `${by} is in on *${plain}*`, shared_want: `${by} would like to join *${plain}*`, shared_let_in: `${by} let you in on *${plain}*`, shared_turn: `${by} would like a turn on *${plain}*. Save and leave the studio when you're done`, shared_saved: `${by} worked on *${plain}*. The studio may be free`,
    shared_words: `${by} wrote lyrics for *${plain}*. They go in with the next save`, shared_posted: `*${plain}* is out, with you on it`, shared_off: `${by} called off *${plain}*`,
    crew_ask: `${by} wants to join your crew${said}`, crew_in: `You're in *${body}*`, crew_joined: `${by} joined *${body}*`, crew_owner: `*${body}* is yours to run now`, crew_push: `${by} put ${song} in Hot with the crew's push`, review: `${by} wrote a review of ${song}`, problem: `${by} reported a problem${said}`, member: `You're a member for *${body} days*. ${by} gave it to you`,
    bought: body.trim() ? `Thank you. *${body} credits* are yours` : "Thank you. You're a *member* now", gift: `${by} gave you *${first} credits*${rest.join('|').trim() ? `: ${rest.join('|').replace(/\*/g, '')}` : ''}`,
    gifted: `${by} gave you *${body === '30' ? 'a month' : body === '7' ? 'a week' : `${body} days`}* of membership`, gifted_quiet: `Somebody gave you *${body === '30' ? 'a month' : body === '7' ? 'a week' : `${body} days`}* of membership`, gift_sent: `Thank you. ${by} is a *member* now, and hears about it`, sentup: `${by} sent ${song} to *Hot*`,
    teamreview: `${by} from the team reviewed ${song}${body === 'shortlist' ? ', and put it on the *shortlist for featuring*' : ''}`, teamreview_late: `${rest[0] === 'gone' ? `${song} came down before the team got to it` : `The team didn't get to ${song} in time`}. You got *${first} credits* back`, teamreview_new: 'An artist asked for a *team review*', teamreview_helped: `${by} says your review of ${song} helped`,
    card: "Your card didn't go through for your *membership*. Change it to stay a member", fraud: `${by} may have paid with a *stolen card*. Refund it in Stripe before the bank takes it back`,
    session: rest[1] === '0' ? `All *${rest[0]} judges* heard ${song}` : `*${first} of ${rest[0]}* judges heard ${song}. You got *${rest[1]} credits* back`, barvis: body === 'full' ? `Barvis read *${n.title}* line by line` : `Barvis listened to ${song}`, barvis_back: `Barvis couldn't read ${song}. ${+body ? `You got *${body} credits* back` : 'Your free one is still there'}`, radio: `${song} is on *Deivox Radio*${said}`, shelf: `${song} is on the Deivox playlist *${plain}*`,
    role: { mod: `${by} made you a *mod*. The shield on your page has your tools`, admin: `${by} made you an *admin*. The shield on your page has your tools` }[body] || `${by} made you a *reviewer*. Team reviews are in the menu on your page`, role_music: body === 'curator' ? `${by} made you a *Music Curator*. You can feature a song from its page` : `${by} made you an *Official Judge*`, reports: 'Something was *reported*. Take a look', team: teamWords(body),
  };
  return words[n.kind] || `${by} did something new`;
}
/** Where a notice leads, in the words session.follow_ knows. */
export function noticeTarget(n) {
  const k = n.kind;
  if (k === 'called_out' || k.startsWith('battle_')) return `battle:${n.ref}`;
  if (k.startsWith('collab_')) return `collab:${n.ref}`;
  if (k.startsWith('shared_')) return k === 'shared_posted' ? `track:${n.trackId}` : n.ref ? `collab:${n.ref}` : '';
  if (k.startsWith('cypher_')) return k === 'cypher_posted' ? `track:${n.trackId}` : n.ref ? `cypher:${n.ref}` : '';
  if (['crew_ask', 'crew_in', 'crew_joined', 'crew_owner', 'clash_won'].includes(k)) return `crew:${n.ref}`;
  if (k === 'mix') return 'station:week';
  if (k === 'title') return 'titles';
  if (k === 'sentup') return `track:${n.trackId}`;
  if (k === 'gifted' || k === 'gift_sent') return `user:${n.who?.handle}`;
  if (k.startsWith('teamreview')) return k === 'teamreview_new' || k === 'teamreview_helped' ? 'teamreviews' : `getfeedback:${n.trackId}`;
  if (['follow', 'friend_joined', 'friend_posted'].includes(k)) return `user:${n.who?.handle}`;
  return { beat_saved: `beat:${n.ref}`, contest_won: `contest:${n.ref}`, judged: `feedback:${n.trackId}`, review: `feedback:${n.trackId}`, signed_in: 'devices', problem: 'problems', member: 'membership', verified: 'me', bought: 'membership', card: 'shop', fraud: `user:${n.who?.handle}`, gift: 'career', gifted_quiet: 'membership', shelf: `playlist:${n.ref}`, reports: 'reports', role: n.body === 'reviewer' ? 'teamreviews' : 'team', role_music: n.body === 'curator' ? 'top' : 'judge', session: `feedback:${n.trackId}`, barvis: `listened:${n.trackId}`, barvis_back: `listened:${n.trackId}`, team: n.trackId ? `track:${n.trackId}` : 'rules' }[k] || (n.trackId ? `track:${n.trackId}` : n.ref ? `battle:${n.ref}` : '');
}
const HIRING = '#9B4DFF', FIRE = '#FF9A4D';
function glyphOf(k) {
  if (k.startsWith('battle') || k === 'called_out') return ['Battle', BATTLE];
  if (k.startsWith('collab') || k.startsWith('shared') || k.startsWith('feat')) return k === 'featured' ? ['Trophy', '#E9BB68'] : ['Handshake', FEAT];
  if (k.startsWith('crew')) return ['Group', HIRING];
  if (k.startsWith('cypher')) return ['Mic', CYPHER];
  if (k.startsWith('beat') && k !== 'beatday_won') return ['Beat', '#55D4E6'];
  if (k.endsWith('_won') || k === 'milestone' || k === 'featured') return ['Trophy', '#E9BB68'];
  if (['judged', 'helpful', 'review'].includes(k)) return ['Gem', '#E9BB68'];
  if (k === 'like' || k === 'comment_like') return ['LikeFilled', '#A694FA'];
  if (k === 'react') return ['Fire', FIRE];
  if (['comment', 'reply', 'mention'].includes(k)) return ['Comment', SKY];
  if (k === 'sentup') return ['Rocket', FIRE];
  if (k.startsWith('teamreview')) return ['Shield', '#E9BB68'];
  if (k.startsWith('gift')) return ['Star', '#E9BB68'];
  if (k === 'title') return ['Award', '#E9BB68'];
  if (k === 'mix') return ['Headphones', '#A694FA'];
  if (k === 'follow' || k.startsWith('friend')) return ['Follow', '#A694FA'];
  return { signed_in: ['Phone', '#55D4E6'], verified: ['Verified', '#55D4E6'], problem: ['Info', '#E9BB68'], radio: ['Radio', '#E9BB68'], shelf: ['List', '#E9BB68'], session: ['Gem', '#E9BB68'], barvis: ['Ear', '#A694FA'], barvis_back: ['Ear', '#A694FA'], gift: ['Star', '#E9BB68'], bought: ['Star', '#E9BB68'], card: ['Wallet', '#F0616D'], fraud: ['Info', '#F0616D'], member: ['Star', '#E9BB68'], team: ['Shield', '#E9BB68'], role: ['Shield', '#E9BB68'], role_music: ['Award', '#E9BB68'], reports: ['Flag', '#F0616D'] }[k] || ['Bell', '#9AA3BF'];
}
const partOf = (at) => { const d = Date.now() - at; return d < 86400_000 ? 'Today' : d < 7 * 86400_000 ? 'This week' : 'Earlier'; };
export function ActivityPage() {
  useSession(); useStore(player);
  const [tab, setTab] = useState(0);
  const pages = usePages('activity', async (next) => { const r = await api.get(`/v1/activity?barvis=1&cypher=1&shared=1&feedback=1&titles=1${next == null ? '' : `&before=${next}`}`); return [r.items, r.next]; });
  const asked = useLoad('invites', async () => { const [b, c, o, y] = await Promise.all([api.get('/v1/battles?tab=mine'), api.get('/v1/collabs'), api.get('/v1/shared?tab=mine'), api.get('/v1/cyphers?tab=mine')]), tags = (await api.get('/v1/tags').catch(() => ({ asks: [] }))).asks.map((x) => x.track); return { tags, battles: b.battles.filter((x) => x.status === 'open' && x.yourSide !== 'by'), collabs: c.collabs.filter((x) => x.asked || x.yourTurn), shared: o.songs.filter((x) => x.you === 'asked'), cyphers: y.cyphers.filter((x) => x.you === 'asked') }; });
  // Looking at it is reading it.
  useEffect(() => { if (pages.items) { session.quietly(() => api.post('/v1/activity/seen')); session.unreadActivity = 0; session.emit(); } }, [pages.items?.[0]?.id, !!pages.items]);
  const w = asked.value, invites = w ? w.battles.length + w.collabs.length + w.tags.length + w.shared.length + w.cyphers.length : 0;
  let part = null;
  return html`<${Page} title="Activity"><${Tabs} options=${['You', invites ? `Invites (${invites})` : 'Invites']} selected=${tab} onSelect=${setTab} color="var(--warn)"/>
    ${tab === 0 ? html`<${Scroll} key="you" again=${pages.again} busy=${pages.busy}><${Ready} load=${pages}>${(l) => (l.length ? html`${l.map((n) => { const p = partOf(n.at), head = p !== part; part = p; return html`<div key=${n.id}>${head && html`<p class="small strong parthead">${p}</p>`}<${NoticeRow} n=${n}/></div>`; })}<${More} pages=${pages}/>` : html`<${Empty} g="Bell" title="Nothing yet" body="Likes, judges, call-outs and answers show up here."/>`)}<//><//>`
      : html`<${Scroll} key="asks" className="gaps" again=${asked.again} busy=${asked.busy}><${Ready} load=${asked}>${() => (invites ? html`${w.tags.map((t) => html`<${AskedOn} key=${t.id} t=${t} song then=${asked.again}/>`)}${w.battles.map((b) => html`<${Panel} key=${b.id} onClick=${() => session.open(`/battle/${b.id}`)}><div class="line twelve">${b.by?.artist && html`<${Face} person=${b.by.artist} size=${46}/>`}<span class="grow"><span class="title">${label(b.by?.artist)} calls you out</span><span class="small gold">${left(b.answerBy)} to answer</span></span>${b.by?.audio && html`<button type="button" class="plainb" aria-label="Play" onClick=${() => player.song(b.by)}><${PlayDisc} playing=${player.current === b.by.id && player.playing} size=${44} className="upback"/></button>`}</div><${Push} text="Answer it" look="fame" icon="Mic" onClick=${() => session.open(`/verse?answer=${b.id}&vs=${b.by?.artist?.handle || ''}`)}/><//>`)}
          ${w.shared.map((x) => html`<${SharedRow} key=${x.id} song=${x}/>`)}${w.cyphers.map((x) => html`<${CypherRow} key=${x.id} cypher=${x}/>`)}${w.collabs.map((c) => html`<${CollabCard} key=${c.id} c=${c} again=${asked.again}/>`)}` : html`<${Empty} g="Handshake" title="Nobody's waiting on you" body="Call-outs, invites to work together and songs you're on land here."/>`)}<//><//>`}<//>`;
}
function NoticeRow({ n }) {
  const [g, color] = glyphOf(n.kind), go = () => session.follow_(noticeTarget(n));
  return html`<div class=${cx('row press notice', n.fresh && 'fresh')} role="button" tabindex="0" onKeyDown=${(e) => e.key === 'Enter' && e.target === e.currentTarget && go()} onClick=${(e) => { if (!e.target.closest('button')) go(); }}><span class="nface">${n.who ? html`<${Face} person=${n.who} size=${46} onClick=${() => session.open(`/u/${n.who.handle}`)}/><i style=${`background:color-mix(in srgb,${color} 30%,var(--raised))`}><${Icon} g=${g} size=${10} color="#fff"/></i>` : html`<span class="nspot" style=${`background:${color}2e`}><${Icon} g=${g} size=${21} color=${color}/></span>`}</span>
    <span class="grow"><span class="nline">${noticeLine(n).split('*').map((x, i) => (i % 2 ? html`<b key=${i}>${x}</b>` : x))}</span><span class="tiny">${ago(n.at)}</span></span>${n.trackId && html`<${Cover} className="c50" path=${n.cover} seed=${n.trackId}/>`}</div>`;
}

// Working on a song together -------------------------------------------------

const otherOf = (c) => (session.isMe(c.owner) ? c.partner : c.owner);
function CollabCard({ c, again }) {
  const other = otherOf(c);
  const answer = (yes) => act(async () => { await api.post(`/v1/collabs/${c.id}/answer`, { yes }); again(); if (yes) session.open(`/collab/${c.id}`); });
  return html`<${Panel} onClick=${() => session.open(`/collab/${c.id}`)}><div class="line twelve">${other && html`<${Face} person=${other} size=${46}/>`}<span class="grow"><span class="title cut">${c.title}</span><span class=${cx('small cut', (c.asked || c.yourTurn) && 'gold')}>with ${label(other) || 'someone'}\u00a0 ·\u00a0 ${c.asked ? 'wants you in' : c.status === 'asked' ? 'waiting for a yes' : c.status === 'done' ? 'done' : c.status === 'declined' ? 'they passed' : c.yourTurn ? 'your turn' : 'their turn'}</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></div>
    ${c.asked && html`<div class="pair low"><${Push} text="Not now" look="quiet" onClick=${() => answer(false)}/><${Push} text="I'm in" onClick=${() => answer(true)}/></div>`}<//>`;
}
const KINDS = { beat: 'Beat', stem: 'Stem', take: 'Take' }, TYPES = { wav: 'audio/wav', mp3: 'audio/mpeg', m4a: 'audio/mp4', flac: 'audio/flac' };
const extOf = (name) => (/\.([^.]+)$/.exec(name) || [0, ''])[1].toLowerCase();
export function CollabScreen({ id }) {
  useSession(); useStore(player);
  const path = `/v1/collabs/${id}`, load = useLoad(`collab-${id}`, async () => (await api.get(path)).collab), c = load.value;
  const send = (blob, name, kind) => act(async () => { session.say(`Sending ${name.slice(0, 30)}`); await api.upload(`${path}/files?kind=${kind}&name=${q(name)}`, blob, TYPES[extOf(name)] || 'audio/ogg'); load.again(); session.say("It's in"); });
  const answer = (yes) => act(async () => { await api.post(`${path}/answer`, { yes }); load.again(); });
  const done = [["It's done", () => ask(`Is ${c.title} done?`, "The files stay for 30 more days, then they're deleted. Save what you need.", "It's done", () => act(async () => { await api.post(`${path}/done`); load.again(); }), false)]];
  const [say, color] = !c ? [] : c.asked ? ['They want you in on this', 'warn'] : c.status === 'asked' ? ['Waiting for a yes', 'dim'] : c.status === 'done' ? ['Done', 'green'] : c.status === 'declined' ? ['They passed on this one', 'dim'] : c.yourTurn ? ['Your turn', 'warn'] : ["Their turn. You'll hear when it's back", 'dim'];
  return html`<${Page} title=${c?.title || 'Song together'} subtitle=${c && `with ${label(otherOf(c))}`} actions=${c?.status === 'open' && html`<${MoreMenu} items=${done}/>`}><${Scroll}><${Ready} load=${load}>${() => html`<p class="title pad gapy" style=${`color:var(--${color})`}>${say}</p>
      ${!c.files?.length && html`<${Empty} g="Music" title="Nothing in it yet" body=${c.yourTurn ? 'Put a beat, a stem or a take in and pass it on.' : 'The first file will be here soon.'}/>`}
      ${[...(c.files || [])].reverse().map((f) => { const beat = { id: f.id, title: f.name, by: f.from || {}, audio: f.download }; return html`<div class="cfile" key=${f.id}><button type="button" class="plainb" aria-label=${`Play ${f.name}`} onClick=${() => player.beat(beat)}><${PlayDisc} playing=${player.current === `beat:${f.id}` && player.playing} size=${42} className="upback"/></button><span class="grow"><span class="title cut">${f.name}</span><span class="tiny cut">${KINDS[f.kind] || 'Take'}\u00a0 ·\u00a0 ${label(f.from)}\u00a0 ·\u00a0 ${(f.bytes / 1e6).toFixed(1)} MB\u00a0 ·\u00a0 ${ago(f.at)}</span></span>
        <${MoreMenu} g="Dots" color="var(--dim)" size=${42} items=${[['Open in the studio', () => studio.recordOn({ ...beat, id: '' }, null, extOf(f.name) || 'wav')], ['Save to Downloads', () => download(f.download, f.name)], ...(f.mine && c.status === 'open' ? [['!Take it out', () => act(async () => { await api.delete(`${path}/files/${f.id}`); load.again(); })]] : [])]}/></div>`; })}`}<//><//>
    ${c?.asked && html`<div class="bottom pair"><${Push} text="Not now" look="quiet" onClick=${() => answer(false)}/><${Push} text="I'm in" onClick=${() => answer(true)}/></div>`}
    ${c?.yourTurn && html`<div class="bottom panelled"><${Push} text="Put something in" look="quiet" icon="Plus" onClick=${() => putIn(send)}/><${Push} text="Pass it over" disabled=${!c.files?.length} onClick=${() => act(async () => { await api.post(`${path}/pass`); load.again(); session.say('Passed on'); })}/></div>`}<//>`;
}
const putIn = (send) => session.show(({ close }) => {
  const [kind, setKind] = useState(2), kinds = ['beat', 'stem', 'take'], mixes = useLoad('mixes', studio.mixes);
  return html`<${SheetBody} title="Put something in"><${Chips} options=${['A beat', 'A stem', 'A take']} selected=${kind} onSelect=${setKind}/><${MenuRow} text="A file on this phone" g="Upload" onClick=${async () => { const f = await pickFile('audio/*,.wav,.mp3,.m4a,.flac,.ogg,.opus'); if (f) { close(); send(f, f.name, kinds[kind]); } }}/><div class="sheetlist">${(mixes.value || []).slice(0, 20).map((x) => html`<${MixRow} key=${x.id} x=${x} onClick=${async () => { close(); send(await x.blob(), `${x.song}.${x.ext}`, kinds[kind]); }}/>`)}</div><//>`;
});

// Statistics ------------------------------------------------------------------

const monthName = (m) => { const [y, n] = m.split('-').map(Number); const s = new Date(y, n - 1, 1).toLocaleDateString(undefined, { month: 'long' }); return y === new Date().getFullYear() ? s : `${s} ${y}`; };
const land = (c) => { try { return new Intl.DisplayNames(undefined, { type: 'region' }).of(c) || c; } catch { return c; } };
const Head = ({ g, text, color }) => html`<p class="line title"><${Icon} g=${g} size=${17} color=${color}/><span class="cut">${text}</span></p>`;
const Number_ = ({ g, what, n, color, about }) => html`<div class="numcard"><p class="line small bright"><${Icon} g=${g} size=${15} color=${color}/><span class="cut">${what}</span></p><b>${n}</b><p class="small cut">${about}</p></div>`;
/** Everything about your own songs in one page: the total, the last week, and what each month brought. */
export function MyStatsPage() {
  const [month, setMonth] = useState(null), [last, setLast] = useState(null);
  const load = useLoad(`my-stats-${month || 'now'}`, () => api.get(`/v1/me/stats${month ? `?month=${month}` : ''}`));
  // While another month comes in, the page stays as it is.
  useEffect(() => { if (load.value) setLast(load.value); }, [load.value]);
  const s = load.value || last;
  if (!s) return html`<${Page} title="Statistics"><${Scroll}><${Ready} load=${load}>${() => null}<//><//><//>`;
  const months = s.months || [], at = Math.max(0, months.findIndex((m) => m.month === (month || months[0]?.month))), m = months[at], before = months[at + 1], w = s.week || {};
  const was = (k) => (before ? `${grouped(before[k] || 0)} in ${monthName(before.month).split(' ')[0]}` : 'Your first month'), name = m && monthName(m.month), places = s.places || [], songs = (s.top || []).map((x) => x.track);
  const by = {}; for (const p of places) by[p.country] = (by[p.country] || 0) + p.n;
  const home = Object.keys(by).sort((a, b) => by[b] - by[a])[0], most = Math.max(1, ...places.map((p) => p.n));
  return html`<${Page} title="Statistics"><${Scroll} className="gaps" again=${load.again} busy=${load.busy && !!load.value}>
    <${Panel}><${Head} g="Play" text="Total plays" color="var(--warn)"/><b class="huge">${grouped(s.plays || 0)}</b>${s.nextMilestone && html`<${Bar} value=${s.plays / s.nextMilestone} color="var(--warn)" height=${9}/><p class="line small"><span class="grow">${grouped(s.nextMilestone - s.plays)} to go</span><b class="gold strong">${grouped(s.nextMilestone)}</b></p>`}<//>
    <div class="numpair"><${Number_} g="Heart" what="Respect" n=${grouped(s.respect || 0)} color=${PINK} about="For your judging"/><${Number_} g="Calendar" what="Here since" n=${new Date(s.since).getFullYear()} color=${FEAT} about=${longDay(s.since)}/></div>
    <${Panel}><div class="line"><span class="grow"><${Head} g="Play" text="Last 7 days" color="var(--on)"/></span><span class="small">${grouped(w.before || 0)} the week before</span></div><b class="big">${grouped(w.plays || 0)}</b><${PlaysByDay} days=${s.days || []} title="Last 30 days" none="Nothing in the last 30 days."/><//>
    ${m && html`<h2 class="pad monthly">Month by month</h2>${months.length > 1 && html`<${Chips} options=${months.map((x) => monthName(x.month))} selected=${at} onSelect=${(i) => setMonth(months[i].month)}/>`}
      ${[['Play', 'Plays', 'plays', 'var(--warn)'], ['Headphones', 'Listeners', 'listeners', 'var(--on)'], ['Like', 'Likes', 'likes', 'var(--accent)'], ['Comment', 'Comments', 'comments', PINK], ['Follow', 'New followers', 'followers', 'var(--green)'], ['Eye', 'Visited your page', 'visitors', FEAT]].reduce((r, x, i) => (i % 2 ? r[r.length - 1].push(x) : r.push([x]), r), []).map((two, i) => html`<div class="numpair" key=${i}>${two.map(([g, what, k, color]) => html`<${Number_} key=${k} g=${g} what=${what} n=${grouped(m[k] || 0)} color=${color} about=${was(k)}/>`)}</div>`)}
      ${s.month === m.month ? html`<${Panel}><${Head} g="Place" text="Where your listeners are" color="var(--on)"/>${places.length ? places.map((p) => html`<${Measure} key=${p.country + p.region} name=${!p.region ? land(p.country) : p.country === home ? p.region : `${p.region}, ${land(p.country)}`} said=${count(p.n, 'play')} value=${p.n / most}/>`) : html`<p class="small">${s.places == null ? `Shows up in a month with at least ${s.placesFrom || 5} listeners. With fewer it would say who they are.` : `Nobody's place is known for ${name}.`}</p>`}<//>
        <div class="pad monthly"><${Head} g="Fire" text=${`Hottest songs in ${name}`} color="var(--red)"/></div>${songs.length ? html`<div>${s.top.map((x, i) => html`<${SongRow} key=${x.track.id} track=${x.track} from=${songs} rank=${i + 1} about=${`${count(x.plays, 'play')} in ${name}`} trail=${html`<${IconButton} g="Chart" label=${`Numbers of ${x.track.title}`} color="var(--warn)" icon=${19} onClick=${() => session.open(`/numbers/${x.track.id}`)}/>`}/>`)}</div>` : html`<p class="small pad">${!s.songs ? 'Post a song, and this is where you see how it does.' : `Nothing was played in ${name}.`}</p>`}` : html`<${Waiting} rows=${3}/>`}`}
    <p class="small pad">A play is five seconds of a song, and every one counts, yours too. Charts count each listener once a day, and never your own.</p><//><//>`;
}
