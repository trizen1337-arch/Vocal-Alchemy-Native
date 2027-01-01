// The feed, a song's own page with its comments, and its numbers.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, usePages, useStore, api, q, isPhoto, label, ago, shortDay, count, compact, grouped, word, earName, GENRES } from './core.js';
import { cx, Icon, IconButton, Push, TextAction, MenuRow, Page, Scroll, More, Chips, Empty, Waiting, Ready, Words, Section, Panel, Bar, MoreMenu, Face, Name, InputBar, Input, Labeled, SwitchRow, PicturePick, act, Numbers } from './look.js';
import { OnAir } from './radio.js';
import { FeedTabs } from './feed-tabs.js';
import { SongRow, SongCard, BattleCard, PersonRow } from './cards.js';
import { share, report } from './actions.js';
import { Shield, teamTools, editorialPicks } from './tools.js';
import { InstallHint } from './install.js';
import { NewsList } from './news.js';
import { WhoElse, AskedOn, tagged, onSong } from './tagging.js';
import { linkProject, unlinkProject } from './collabs.js';
import { ListenedCard, SongKinds, kindsOf, musicOf, saidBy } from './listened.js';
import { MusicCard, GoesWith } from './listen.js';

/** Battles between the songs: by time where the feed goes by time, else one after every few songs. */
function mix(f, kind) {
  const songs = f.tracks.map((t) => ({ key: t.id, at: t.liveAt, track: t })), bouts = (f.battles || []).map((b) => ({ key: b.id, at: b.at ?? b.createdAt, battle: b }));
  if (kind !== 'hot') return [...songs, ...bouts].sort((a, b) => b.at - a.at);
  const out = [];
  songs.forEach((s, i) => { out.push(s); if (i % 5 === 1 && bouts.length) out.push(bouts.shift()); });
  return [...out, ...bouts];
}
function FeedList({ pages, children, head }) {
  useSession();
  const items = pages.items?.filter((x) => !session.gone.has(x.key));
  const songs = items?.filter((x) => x.track).map((x) => x.track);
  return html`<${Scroll} again=${pages.again} busy=${pages.busy} className="feed">${head}
    ${!items ? html`<${Ready} load=${pages} big>${() => null}<//>` : !items.length ? children : items.map((x) => (x.track ? html`<${SongCard} key=${x.key} track=${x.track} from=${songs}/>` : html`<${BattleCard} key=${x.key} battle=${x.battle}/>`))}
    ${items?.length > 0 && html`<${More} pages=${pages}/>`}<//>`;
}
// Hot goes on by the order its first page had, whatever was heard in between.
const feedPage = (kind) => async (next) => { const r = await api.get(`/v1/feed/${kind}?photos=1&battles=1${next == null ? '' : kind === 'hot' ? `&from=${next}` : `&before=${next}`}`); return [mix(r, kind), r.next != null && r.asof ? `${r.next}&asof=${r.asof}` : r.next]; };
const listPage = (path) => async (next) => { const r = await api.get(path + (next == null ? '' : `?before=${next}`)); return [r.tracks.map((t) => ({ key: t.id, at: t.liveAt, track: t })), r.next]; };

const KINDS = ['hot', 'new', 'following'];
function ListeningRail() {
  const load = useLoad('discover', () => api.get('/v1/discover'));
  const d = load.value;
  const section = (title, tracks) => {
    const songs = tracks?.slice(0, 3);
    return songs?.length ? html`<section><h2>${title}</h2>${songs.map(t => html`<${SongRow} key=${t.id} track=${t} from=${songs}/>`)}</section>` : null;
  };
  return html`<aside class="listening">
    <a class="searchbox" href="/search"><${Icon} g="Search" size=${19}/><span class="dim">Artists, songs and more</span></a>
    <${OnAir}/>
    ${section('First listens', d?.firstListen)}
    ${section('Emerging artists', d?.emerging)}
    ${section('Featured artists', d?.spotlights?.map(s => s.track))}
  </aside>`;
}
export function FeedScreen() {
  useSession();
  const tab = session.feedSection;
  const [query] = useState(() => matchMedia('(min-width: 1120px) and (min-height: 500px)'));
  const [wide, setWide] = useState(query.matches);
  useEffect(() => {
    const resize = () => setWide(query.matches);
    query.addEventListener('change', resize);
    return () => query.removeEventListener('change', resize);
  }, [query]);
  return html`<div class="feedlayout"><div class="page"><header class="home"><h1>Feed</h1><${Push} text="Judge now" look="fame" icon="Gem" small className="judgepill" onClick=${() => session.open('/judge')}/><span class="grow"/>
      <${IconButton} g="Bell" label="Activity" icon=${24} badge=${session.unreadActivity} onClick=${() => session.open('/activity')}/><${IconButton} g="Chat" label="Chats" icon=${23} badge=${session.unreadChats} onClick=${() => session.open('/chats')}/></header>
    <${FeedTabs}/>
    <${InstallHint}/>
    ${session.me?.hasPassword === false && html`<button type="button" class="strip" onClick=${() => session.open('/password')}><${Icon} g="Key" size=${20} color="var(--warn)"/><span class="grow title">Set a password so you can't get locked out</span><${Icon} g="Right" size=${17} color="var(--dim)"/></button>`}
    ${tab !== 3 && html`<${Pinned} read=${() => session.selectFeedSection(3)}/>`}
    ${tab === 3 ? html`<${NewsList}/>` : html`<${KindFeed} key=${KINDS[tab]} kind=${KINDS[tab]}/>`}</div>${wide && html`<${ListeningRail}/>`}</div>`;
}
function KindFeed({ kind }) {
  const pages = usePages(`feed-${kind}`, feedPage(kind));
  // A song that just went up belongs at the top of Recent.
  useEffect(() => { if (session.posted && kind === 'new') pages.again(); }, [session.posted]);
  return html`<${FeedList} pages=${pages}>${kind === 'following' ? html`<${Empty} g="Follow" title="Nobody here yet" body="Follow a few artists and what they post shows up here." action="Find artists" onAction=${() => session.select('discover')}/>`
    : session.listener ? html`<${Empty} g="Music" title="It's quiet in here" body="New songs show up here as soon as somebody posts one." action="Listen" onAction=${() => session.select('radio')}/>`
    : html`<${Empty} g="Music" title="It's quiet in here" body="Be the first. Post a song, and it's up for judging right away." action="Post a song" onAction=${() => session.open('/post')}/>`}<//>`;
}
/** The one news item kept at the top, until it is closed. */
function Pinned({ read }) {
  useSession();
  const n = useLoad('pinned', async () => (await api.get('/v1/news?pinned=1')).news).value?.[0];
  if (!n || session.flag(`news.${n.id}`)) return null;
  return html`<div class="strip gold"><button type="button" class="grow title cut" onClick=${() => (n.target ? session.follow_(n.target) : read())}>${n.title}</button><${IconButton} g="Close" label="Close" size=${42} icon=${17} onClick=${() => session.flag(`news.${n.id}`, true)}/></div>`;
}
export function TagScreen({ id }) {
  const pages = usePages(`tag-${id}`, listPage(`/v1/feed/tag/${q(id)}`));
  return html`<${Page} title=${`#${id}`}><${FeedList} pages=${pages}><${Empty} g="Tag" title=${`Nothing with #${id} yet`} body="Write it in a song's description and it shows up here."/><//><//>`;
}
export function FeaturedPage() {
  const pages = usePages('featured', listPage('/v1/feed/featured'));
  return html`<${Page} title="Featured" subtitle="Picked by the team"><${FeedList} pages=${pages}><${Empty} g="Award" title="Nothing featured yet" body="The team picks songs worth everyone's time. They'll be here."/><//><//>`;
}

// A song's page ---------------------------------------------------------------

export function TrackPage({ id }) {
  useSession();
  const load = useLoad(`track-${id}`, async () => session.fresh((await api.get(`/v1/tracks/${id}`)).track));
  const talk = useComments(`/v1/tracks/${id}/comments`);
  const t = load.value;
  if (!t) return html`<${Page} title="Song"><${Scroll}><${Ready} load=${load} big>${() => null}<//><//><//>`;
  const mine = session.isMe(t.artist), j = t.judged;
  return html`<${Page} title=${isPhoto(t) ? 'Photo' : 'Song'} actions=${html`<${Shield} type="track" id=${id} then=${load.again}/><${IconButton} g="Share" label="Share" onClick=${() => share(t)}/>`}>
    <${Scroll} again=${() => { load.again(); talk.load.again(); }} busy=${load.busy}>
      ${t.status !== 'live' && html`<p class="notice">${t.status === 'hidden' ? 'Hidden until the team has decided about it' : "This one isn't out yet"}</p>`}
      ${t.asksYou && html`<div class="gap"><${AskedOn} t=${t} then=${load.again}/></div>`}
      <${SongCard} track=${t} whole/>
      ${session.me?.canCurate && t.status === 'live' && !isPhoto(t) && !t.battleOnly && html`<div class="gap"><${MenuRow} g="Award" text="Editorial selections" arrow onClick=${() => editorialPicks(id, load.again)}/></div>`}
      ${t.collabId && html`<${LeadCard} g="Handshake" text=${mine ? 'Manage collaboration' : 'Collaborate on this song'} to=${`/collab/${t.collabId}`}/>`}
      ${mine && t.canLinkProject && (t.collabId ? html`<div class="gap"><${TextAction} text="Unlink project" onClick=${() => unlinkProject(t, load.again)}/></div>` : html`<${LeadCard} g="Mic" text="Link a Studio project" onClick=${() => linkProject(t, load.again)}/>`)}
      ${t.battleId && html`<${LeadCard} g="Battle" text="Hear the battle it's from" to=${`/battle/${t.battleId}`}/>`}${t.contestId && html`<${LeadCard} g="Trophy" text="See the contest it's in" to=${`/contest/${t.contestId}`}/>`}
      ${mine && j && !isPhoto(t) && !t.battleOnly && html`<div class="gap"><${Panel} onClick=${() => session.open(`/feedback/${t.id}`)}><div class="line"><${Icon} g="Gem" color="var(--on)"/><div class="grow"><p class="title">${j.count === 0 ? 'Judges are on their way' : `${count(j.count, 'judge')} heard it`}</p>
        <p class="small">${j.count - (j.feedbackOnly || 0) < j.guaranteed ? `New songs get priority for their first ${j.guaranteed} free reviews while judges are available.` : j.bonusLeft > 0 ? `${j.bonusLeft} more on the way` : 'Only you see this. Judges stay hidden.'}</p></div>${j.rating != null && html`<b class="h1 gold">${j.rating.toFixed(1)}</b>`}</div>
        ${j.feedbackOnly > 0 && html`<p class="small">${count(j.feedbackOnly, 'extra review')} for you alone, not in your score</p>`}${j.count - (j.feedbackOnly || 0) < j.guaranteed && html`<${Bar} value=${(j.count - (j.feedbackOnly || 0)) / j.guaranteed} color="var(--on)"/>`}<//></div>`}
      ${(mine || (t.feats || []).some((p) => session.isMe(p))) && !isPhoto(t) && !t.battleOnly && t.status === 'live' && html`<${ListenedCard} t=${t}/>`}
      ${t.lyrics && html`<${LyricsCard} text=${t.lyrics}/>`}
      ${!isPhoto(t) && !t.battleOnly && t.status === 'live' && html`<${MusicCard} t=${t}/>`}
      <${Comments} talk=${talk} artist=${t.artist} pinned=${t.pinnedComment}/>${!isPhoto(t) && !t.battleOnly && t.status === 'live' && html`<${GoesWith} id=${t.id}/>`}<//>
    <${CommentBar} talk=${talk} placeholder=${mine ? 'Say something to your listeners' : `Write to ${label(t.artist)}`} sent=${() => session.commented(t, 1)}/><//>`;
}
const LeadCard = ({ g, text, to, onClick = () => session.open(to) }) => html`<div class="gap"><${Panel} onClick=${onClick}><div class="line"><${Icon} g=${g} size=${20} color="var(--warn)"/><span class="title grow">${text}</span><${Icon} g="Right" size=${18} color="var(--dim)"/></div><//></div>`;
export function LyricsCard({ text }) {
  const [all, set] = useState(false);
  return html`<div class="gap"><${Panel}><button type="button" class="line wide" aria-expanded=${all} onClick=${() => set(!all)}><${Icon} g="Lyrics" size=${18} color="var(--dim)"/><span class="title grow">Lyrics</span><${Icon} g=${all ? 'Up' : 'Down'} size=${18} color="var(--dim)"/></button><p class=${cx('lyrics', !all && 'short')}>${text}</p><//></div>`;
}

// Comments --------------------------------------------------------------------

/** Comments under a song or a battle, and what is being written. */
export function useComments(path) {
  const load = useLoad(path, async () => (await api.get(path)).comments);
  const [text, setText] = useState('');
  const [replyTo, setReplyTo] = useState(null);
  const [sending, setSending] = useState(false);
  return { path, load, text, setText, replyTo, setReplyTo, sending, setSending };
}
export function Comments({ talk, artist, pinned }) {
  const all = talk.load.value;
  const roots = (all || []).filter((c) => !c.parentId || !all.some((p) => p.id === c.parentId)).sort((a, b) => (b.id === pinned) - (a.id === pinned) || b.at - a.at);
  return html`<${Section} text=${all?.length ? `Comments\u00a0 ${all.length}` : 'Comments'}/><${Ready} load=${talk.load}>${() => (all.length ? roots.map((r) => html`<div key=${r.id}><${CommentRow} c=${r} talk=${talk} artist=${artist} pinned=${r.id === pinned}/>
    ${all.filter((x) => x.parentId === r.id).sort((a, b) => a.at - b.at).map((x) => html`<div class="under" key=${x.id}><${CommentRow} c=${x} talk=${talk} artist=${artist}/></div>`)}</div>`) : html`<p class="small pad gapten">Nobody has said anything yet.</p>`)}<//><div class="tail"/>`;
}
export const mark = (comment, helpful, then) => act(async () => { await api.post(`/v1/comments/${comment}/mark`, { helpful }); then?.(); });
function CommentRow({ c, talk, artist, pinned }) {
  const [liked, setLiked] = useState(c.youLiked);
  useEffect(() => setLiked(c.youLiked), [c.youLiked]);
  const likes = (c.likes || 0) + (liked ? 1 : 0) - (c.youLiked ? 1 : 0), yours = session.isMe(artist), me = session.signedIn;
  const again = talk.load.again;
  const menu = [];
  if (c.author?.id === 'system_barvis') return html`<div class="comment">
    <div class="grow"><${Name} person=${c.author}/><${Words} text=${c.body}/></div>
    ${yours && html`<${TextAction} text="Remove" onClick=${() => act(async () => { await api.delete(`/v1/comments/${c.id}`); again(); })}/>`}</div>`;
  if (yours && !c.parentId) menu.push([pinned ? 'Unpin' : 'Pin to the top', () => act(async () => { await api.set(`/v1/comments/${c.id}/pin`, !pinned); again(); session.say(pinned ? 'Unpinned' : 'Pinned'); })]);
  if (!session.isMe(c.author)) menu.push(['Report', () => report('comment', c.id)]);
  if (yours || session.isMe(c.author)) menu.push(['!Delete', () => act(async () => { await api.delete(`/v1/comments/${c.id}`); again(); })]);
  if (session.me?.team > 0 && !session.isMe(c.author)) menu.push(['Team tools', () => teamTools('comment', c.id, again)]);
  return html`<div class="comment">${c.author ? html`<${Face} person=${c.author} size=${38} onClick=${() => session.open(`/u/${c.author.handle}`)}/>` : html`<span class="judgeface"><${Icon} g="Gem" size=${19}/></span>`}
    <div class="grow"><p class="line">${c.author ? (artist && c.author.handle === artist.handle ? html`<b class="artist cut">${label(c.author)}</b>` : html`<${Name} person=${c.author} className="small strong bright"/>`) : html`<b class="small strong gold">${earName(c.rank) || 'A judge'}</b>`}<span class="tiny">${ago(c.at)}</span>${pinned && html`<${Icon} g="Pin" size=${13} color="var(--dim)"/>`}</p>
      ${c.bars != null && c.delivery != null && c.impression != null && html`<p class="tiny gold">Bars ${word(c.bars)}\u00a0 ·\u00a0 Delivery ${word(c.delivery)}\u00a0 ·\u00a0 Impression ${word(c.impression)}</p>`}
      ${c.body && html`<${Words} text=${c.body}/>`}
      ${me && html`<div class="line acts"><button type="button" class="small strong" onClick=${() => talk.setReplyTo(c)}>Reply</button>${c.artistLiked && artist && html`<span class="line tight"><${Face} person=${artist} size=${18}/><${Icon} g="HeartFilled" size=${11} color="var(--red)"/></span>`}
        ${yours && c.judge && !c.mark && html`<${TextAction} text="Helpful" color="var(--on)" onClick=${() => mark(c.id, true, again)}/><${TextAction} text="Generic" color="var(--dim)" onClick=${() => mark(c.id, false, again)}/>`}${yours && c.judge && !!c.mark && html`<span class="tiny">${c.mark > 0 ? 'You found it helpful' : 'You found it generic'}</span>`}</div>`}</div>
    <div class="cside"><button type="button" class="heart" aria-pressed=${!!liked} aria-label=${liked ? 'Liked' : 'Like'} disabled=${!me} onClick=${() => { setLiked(!liked); act(() => api.set(`/v1/comments/${c.id}/like`, !liked)); }}><${Icon} g=${liked ? 'HeartFilled' : 'Heart'} size=${18} color=${liked ? 'var(--red)' : 'var(--dim)'}/>${likes > 0 && html`<span class="tiny">${compact(likes)}</span>`}</button>
      ${me && html`<${MoreMenu} items=${menu} g="Dots" color="var(--dim)" size=${34}/>`}</div></div>`;
}
export function CommentBar({ talk: t, placeholder, sent }) {
  if (!session.signedIn) return html`<div class="joinbar"><${Push} text="Sign in to say something" onClick=${() => session.open('/account')}/></div>`;
  const send = async () => {
    t.setSending(true);
    try { await api.post(t.path, { body: t.text.trim(), parentId: t.replyTo?.parentId || t.replyTo?.id }); t.setText(''); t.setReplyTo(null); sent?.(); t.load.again(); } catch (e) { session.say(session.trouble(e)); }
    t.setSending(false);
  };
  return html`<div>${t.replyTo && html`<div class="over"><${Icon} g="Reply" size=${16} color="var(--dim)"/><span class="small grow cut">Replying to ${t.replyTo.author ? label(t.replyTo.author) : 'a judge'}</span><${IconButton} g="Close" label="Not a reply" size=${40} icon=${16} color="var(--dim)" onClick=${() => t.setReplyTo(null)}/></div>`}
    <${InputBar} value=${t.text} onInput=${t.setText} placeholder=${placeholder} onSend=${send} disabled=${t.sending} max=${1000}/></div>`;
}
export function LikersPage({ id }) {
  const people = useLoad(`likers-${id}`, async () => (await api.get(`/v1/tracks/${id}/likes`)).users);
  return html`<${Page} title="Likes"><${Scroll}><${Ready} load=${people}>${(l) => (l.length ? l.map((p) => html`<${PersonRow} key=${p.handle} person=${p}/>`) : html`<${Empty} g="Like" title="No likes yet" body="They'll show up here."/>`)}<//><//><//>`;
}

// A song's numbers ------------------------------------------------------------

const SOURCES = { organic: 'Feed, charts and pages', link: 'Shared links', push: 'While it was in Hot', crew: 'Crew push', boost: 'Boosts', radio: 'Deivox Radio', spotlight: 'Discover spotlight', again: 'Played again', own: 'You' };
export function NumbersPage({ id }) {
  const load = useLoad(`stats-${id}`, () => api.get(`/v1/tracks/${id}/stats`));
  return html`<${Page} title="Numbers" subtitle=${load.value?.track?.title}><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(s) => {
    const t = s.track, j = s.judged || {}, from = Object.entries(s.sources || {}).filter((x) => x[1] > 0 && SOURCES[x[0]]).sort((a, b) => b[1] - a[1]), most = Math.max(1, ...from.map((x) => x[1]));
    return html`<div class="inset"><${Numbers} items=${[[t.plays || 0, 'plays'], [s.listeners || 0, 'listeners'], [t.likes || 0, 'likes'], [t.comments || 0, 'comments']]}/></div>
      <${Panel}><${PlaysByDay} days=${s.days || []}/><p class="small">Every listen of five seconds counts, yours too. Charts count each listener once a day, and never your own.</p><//>
      ${s.nextMilestone && html`<${Panel}><p class="title">${compact(s.nextMilestone - t.plays)} more to reach ${grouped(s.nextMilestone)} plays</p><${Bar} value=${t.plays / s.nextMilestone} color="var(--warn)" height=${7}/><//>`}
      ${from.length > 0 && html`<${Panel}><p class="title">Where people heard it</p>${from.map(([k, n]) => html`<${Measure} key=${k} name=${SOURCES[k]} said=${compact(n)} value=${n / most}/>`)}<//>`}
      ${j.count > 0 && html`<${Panel} onClick=${() => session.open(`/feedback/${id}`)}><p class="title">What ${count(j.count, 'judge')} thought</p>${[['Bars', j.bars], ['Delivery', j.delivery], ['Impression', j.impression]].filter((x) => x[1] != null).map(([n, v]) => html`<${Measure} key=${n} name=${n} said=${`${word(Math.round(v))}\u00a0 ${v.toFixed(1)}`} value=${v / 10} color="var(--warn)"/>`)}<p class="title t14 accent">Read what they said</p><//>`}`;
  }}<//><//><//>`;
}
export const Measure = ({ name, said, value, color }) => html`<div class="measure"><p class="line small bright"><span class="grow cut">${name}</span><span class="num">${said}</span></p><${Bar} value=${value} color=${color} height=${7}/></div>`;
/** Plays a day. A tap on a day says its number; without one it is the best day's. */
export function PlaysByDay({ days, title = 'Plays by day', none = 'Nothing in the last two weeks.' }) {
  const [picked, pick] = useState(null);
  const best = days.reduce((a, b) => (!a || b.plays > a.plays ? b : a), null);
  if (!best?.plays) return html`<p class="title">${title}</p><p class="small">${none}</p>`;
  const name = (d) => shortDay(new Date(d + 'T12:00:00')), shown = days[picked] || best;
  return html`<p class="line"><span class="title grow">${title}</span><span class="small bright">${picked == null ? 'Best: ' : ''}${name(shown.day)}, ${count(shown.plays, 'play')}</span></p>
    <div class="days" role="img" aria-label=${`Plays by day. Best day ${name(best.day)} with ${best.plays}`}>${days.map((d, i) => html`<button type="button" key=${d.day} tabindex="-1" class=${picked != null && picked !== i ? 'off' : ''} onClick=${() => pick(picked === i ? null : i)}><i style=${`height:${d.plays ? Math.max(3, (d.plays / best.plays) * 100) : 0}%`}/></button>`)}</div>
    <p class="line tiny"><span class="grow">${name(days[0].day)}</span><span>${name(days[days.length - 1].day)}</span></p>`;
}
export function EditTrackPage({ id }) {
  const load = useLoad(`edit-${id}`, async () => { const { track: t } = await api.get(`/v1/tracks/${id}`); return [t, isPhoto(t) ? {} : saidBy((await api.get(`/v1/tracks/${id}/music`)).music)]; });
  return html`<${Page} title="Edit" close><${Scroll} className="form"><${Ready} load=${load}>${([t, said]) => html`<${EditForm} key=${t.id} t=${t} said=${said}/>`}<//><//><//>`;
}
function EditForm({ t, said }) {
  const [f, set] = useState({ title: t.title || '', description: t.description || '', lyrics: t.lyrics || '', explicit: !!t.explicit, ...(isPhoto(t) ? {} : { ...kindsOf(t), music: said }) }), [who, setWho] = useState(() => onSong(t));
  const [cover, setCover] = useState(null);
  const [busy, setBusy] = useState(false);
  const on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const photo = isPhoto(t);
  const save = async () => {
    setBusy(true);
    await act(async () => {
      const fields = photo ? { description: f.description.trim() } : { ...f, title: f.title.trim(), description: f.description.trim(), goingFor: f.goingFor.trim(), music: f.music === said ? undefined : musicOf(f.music) };
      session.fresh((await api.patch(`/v1/tracks/${t.id}`, { ...fields, ...tagged(who) })).track);
      if (cover) await api.picture(`/v1/tracks/${t.id}/cover`, cover);
      session.kept.delete(`track-${t.id}`); session.kept.delete(`barvis-${t.id}`); session.kept.delete(`edit-${t.id}`); session.kept.delete(`music-${t.id}`); session.kept.delete(`related-${t.id}`);
      session.back(); session.say('Saved');
    });
    setBusy(false);
  };
  return html`${!photo && html`<${PicturePick} frame="cover" picked=${cover} now=${t.cover} seed=${t.id} label="Change the cover" onPick=${setCover} className="mid"/><${Labeled} label="Name" value=${f.title} onInput=${on('title')} max=${80} capitals/>`}
    <${Labeled} label="About it" value=${f.description} onInput=${on('description')} placeholder="#tags and @names work here" max=${1000} lines=${3}/>
    ${!photo && html`<${Labeled} label="Lyrics" value=${f.lyrics} onInput=${on('lyrics')} max=${6000} lines=${5}/><${SongKinds} v=${f} on=${on}/><${SwitchRow} bare text="Rough words in it" on=${f.explicit} about="Marks it with an E" onChange=${on('explicit')}/>`}
    <${WhoElse} value=${who} onChange=${setWho}/>
    <${Push} text=${busy ? 'Saving' : 'Save'} disabled=${busy || (!photo && !f.title.trim())} onClick=${save}/>`;
}
export const GenrePick = ({ value, onPick }) => html`<div class="labeled"><span class="small strong">Genre</span><${Chips} inset=${false} options=${GENRES.map((g) => g[1])} selected=${GENRES.findIndex((g) => g[0] === value)} onSelect=${(i) => onPick(GENRES[i][0] === value ? '' : GENRES[i][0])}/></div>`;
