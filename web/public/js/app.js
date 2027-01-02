// The frame around everything, laid out like the app's: the feed, the studio,
// a big +, discover and your own page along the bottom, and whatever plays
// over it. The social tabs need an account and a connection; the studio needs
// neither.
import { html, render, useState, useEffect, useRef, useLayoutEffect } from './vendor/preact.js';
import { act } from './look.js';
import { session, useSession, useStore, Front, TABS, copy, api } from './core.js';
import { player, listens } from './player.js';
import { uploads } from './uploads.js';
import { moveWith } from './beat.js';
import { PlayBetaPage } from './play-beta.js';
import { GetPage } from './get.js';
import { NewsPage, NewNewsPage } from './news.js';
import { cx, Icon, IconButton, Push, TextAction, Face, Cover, Bar, MenuRow, Page, Scroll, Empty } from './look.js';
import { FeedScreen, TagScreen, FeaturedPage, TrackPage, LikersPage, NumbersPage, EditTrackPage } from './feed.js';
import { DiscoverScreen, SearchPage, PlaylistsPage, PlaylistScreen, CareerScreen } from './discover.js';
import { MyPage, ProfilePage, FollowsPage, EditProfilePage } from './profile.js';
import { CrewsPage, CrewPage, NewCrewPage, EditCrewPage } from './crews.js';
import { ContestsPage, ContestScreen, BeatDayScreen, ChartsPage, BattlesPage, BattleScreen, BeatsPage, BeatScreen } from './battles.js';
import { PostPage, PostPhotoPage, PostBeatPage, GetVersePage, reopen } from './post.js';
import { CypherScreen } from './cyphers.js';
import { CollabsPage, NewCollabPage, NewCypher, SharedScreen } from './collabs.js';
import { JudgePage, FeedbackScreen } from './judge.js';
import { ActivityPage, CollabScreen, MyStatsPage } from './activity.js';
import { ChatsPage, ChatPage, RoomScreen, RoomInfoPage, NewRoomPage, AddToRoomPage, NewChatPage } from './chat.js';
import { AccountScreen, SettingsPage, SecurityPage, TwoStepPage, NewPasswordPage, BlockedPage, MembershipPage } from './account.js';
import { RadioPage, RadioPicksPage } from './radio.js';
import { ShopPage } from './shop.js';
import { HelpersPage, HelperPage } from './roles.js';
import { TeamPage, TeamLogPage, MoneyPage, ReportsPage, ProblemsPage, ProblemPage, CreditsPage, LicensePage, NewReleasePage, NewContestPage, sendProblems } from './team.js';
import { StudioTab, StudioRoom } from './studio/tab.js';
import { studio } from './door.js';
import { LessonsPage, LessonPage } from './lessons.js';
import { askBarvis } from './barvis.js';
import { GetFeedbackPage, ReviewQueuePage, WriteReviewPage } from './reviews.js';
import { ListenedPage, StylesPage, StylePage } from './listened.js';
import { StationPage, PlayingPage, ExplorePage, WordPage, LikedPage, HistoryPage, ListeningPage, BeatsLikePage, listenKeys } from './listen.js';
import { ears } from './ears.js';
import { TitlePaints } from './title.js';
import { TitlesPage, congratulate } from './titles.js';
import { QuietPagesPage, QuietPagePage, QuietSongPage, QuietPeoplePage } from './quiet.js';
import { SafetyDeskPage, SafetyCasePage } from './desk.js';
import { ShelfPage, ParentPage, YoungPeoplePage, YoungChat, YoungSongs, YoungMe, YoungPostPage, YoungMini } from './young.js';
import { one } from './one.js';

// Safari on a phone zooms in on small type when it is written in, and stays
// there. It doesn't when told how far; pinching still works in it.
if (/iP(hone|ad|od)/.test(navigator.userAgent) || (/Mac/.test(navigator.userAgent) && navigator.maxTouchPoints > 1)) document.querySelector('meta[name=viewport]').content = 'width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover';

/** Two people passing files on is how it was before, and how the app does it up to alpha 26. */
const AnyCollab = (p) => (p.id.startsWith('o_') ? html`<${SharedScreen} ...${p}/>` : html`<${CollabScreen} ...${p}/>`);
const ROUTES = [
  ['/studio/song', StudioRoom, true], ['/studio/settings', StudioRoom, true],
  ['/track/:id', TrackPage], ['/numbers/:id', NumbersPage], ['/edit/:id', EditTrackPage], ['/likes/:id', LikersPage], ['/u/:id', ProfilePage], ['/follows/:id', FollowsPage], ['/edit-page', EditProfilePage],
  ['/crew/:id', CrewPage], ['/crews', CrewsPage], ['/crew-new', NewCrewPage], ['/crew-edit/:id', EditCrewPage], ['/contests', ContestsPage], ['/contest/:id', ContestScreen], ['/beatday', BeatDayScreen], ['/charts/:id', ChartsPage], ['/battles', BattlesPage], ['/battle/:id', BattleScreen],
  ['/cyphers', CollabsPage], ['/cypher/:id', CypherScreen], ['/new-cypher', NewCypher], ['/verse', GetVersePage], ['/beats', BeatsPage], ['/beat/:id', BeatScreen], ['/post-beat', PostBeatPage], ['/post', PostPage], ['/photo', PostPhotoPage], ['/judge', JudgePage], ['/feedback', FeedbackScreen], ['/feedback/:id', FeedbackScreen], ['/activity', ActivityPage], ['/career', CareerScreen],
  ['/search', SearchPage], ['/tag/:id', TagScreen], ['/featured', FeaturedPage], ['/playlist/:id', PlaylistScreen], ['/playlists', PlaylistsPage], ['/chats', ChatsPage], ['/chat-new', NewChatPage], ['/chat/:id', ChatPage], ['/room-new', NewRoomPage], ['/room-info/:id', RoomInfoPage], ['/room-add/:id', AddToRoomPage], ['/room/:id', RoomScreen],
  ['/collabs', CollabsPage], ['/collab/new', NewCollabPage], ['/collab/:id', AnyCollab], ['/account', AccountScreen, true], ['/settings', SettingsPage], ['/titles', TitlesPage], ['/lessons', LessonsPage, true], ['/lessons/:id', LessonPage, true], ['/beta', PlayBetaPage], ['/security', SecurityPage], ['/two-step', TwoStepPage], ['/password', NewPasswordPage], ['/blocked', BlockedPage], ['/membership', MembershipPage], ['/store', MembershipPage], ['/shop', ShopPage], ['/station/:id', StationPage], ['/playing', PlayingPage], ['/explore', ExplorePage], ['/explore/:id', WordPage], ['/liked', LikedPage], ['/history', HistoryPage], ['/listening', ListeningPage], ['/beats-like', BeatsLikePage], ['/radio-picks', RadioPicksPage], ['/stats', MyStatsPage],
  ['/listened/:id', ListenedPage], ['/styles', StylesPage], ['/style/:id', StylePage], ['/quiet', QuietPagesPage], ['/quiet/:id', QuietPagePage], ['/quiet-song/:id', QuietSongPage], ['/quiet-people', QuietPeoplePage], ['/safety', SafetyDeskPage], ['/safety/:id', SafetyCasePage], ['/shelf', ShelfPage, true], ['/parent', ParentPage, true], ['/young-people', YoungPeoplePage], ['/young-post', YoungPostPage], ['/team', TeamPage], ['/team-log', TeamLogPage], ['/helpers', HelpersPage], ['/helper/:id', HelperPage], ['/money', MoneyPage], ['/reports', ReportsPage], ['/problems', ProblemsPage], ['/reviews', ReviewQueuePage], ['/review/:id', WriteReviewPage], ['/get-feedback/:id', GetFeedbackPage], ['/new-contest', NewContestPage], ['/news', NewsPage], ['/new-news', NewNewsPage], ['/new-release', NewReleasePage], ['/problem', ProblemPage, true], ['/credits', CreditsPage, true], ['/get', GetPage, true], ['/license', LicensePage, true],
].map(([path, Screen, open]) => ({ Screen, open, at: new RegExp(`^${path.replace(/:id/, '([^/]+)')}/?$`) }));
export function routeOf(path) {
  const u = new URL(path, location.origin);
  for (const r of ROUTES) { const m = r.at.exec(u.pathname); if (m) { let id = m[1]; try { id = id && decodeURIComponent(id); } catch { /* as it is */ } return { Screen: r.Screen, open: r.open, id, params: u.searchParams, name: u.pathname.split('/')[1] }; } }
  return null;
}
const Lost = () => html`<${Page} title="Deivox"><${Scroll}><${Empty} g="Search" title="Nothing here" body="That link doesn't lead anywhere any more." action="Go to the feed" onAction=${() => session.select('feed')}/><//><//>`;

/** What somebody under 18 can open. The server lets them no further either (ages.js there). */
const YOUNG = new Set(['studio', 'security', 'two-step', 'password', 'problem', 'credits', 'get', 'license', 'account', 'shelf', 'parent', 'young-post', 'lessons']);
const NotYet = () => html`<${Page} title="Deivox"><${Scroll}><${Empty} g="Lock" title="Not open to your age group" body="This part of Deivox is for people of 18 and over." action="Go to the songs" onAction=${() => session.select('feed')}/><//><//>`;

/** One screen of the stack. The ones underneath stay as they were left, out of sight. */
function Layer({ path, front }) {
  const [r] = useState(() => routeOf(path));
  const what = !r ? html`<${Lost}/>` : session.me?.young && !YOUNG.has(r.name) ? html`<${NotYet}/>` : !r.open && !session.signedIn ? html`<${AccountScreen}/>` : html`<${r.Screen} id=${r.id} params=${r.params}/>`;
  return html`<${Front.Provider} value=${front}><section class="layer" hidden=${!front}>${what}</section><//>`;
}
const TABS_ = [['feed', 'Feed', 'Home', FeedScreen], ['studio', 'Studio', 'Mic', StudioTab], ['radio', 'Radio', 'Radio', RadioPage], ['discover', 'Discover', 'Search', DiscoverScreen], ['me', 'Me', 'Person', MyPage]];
const YOUNG_TABS = [['feed', 'Feed', 'Home', YoungSongs], ['studio', 'Studio', 'Mic', StudioTab], ['chat', 'Chat', 'Chat', YoungChat], ['me', 'Me', 'Person', YoungMe]];
/** The chat shows once their parent switched it on. */
const youngTabs = () => YOUNG_TABS.filter((t) => t[0] !== 'chat' || session.me.young.mayChat);
const tabs = () => (session.me?.young ? youngTabs() : TABS_);
/** Which of them the bar shows, the first two before the +. Radio is for everybody. */
const barTabs = () => (session.me?.young ? youngTabs() : (session.listener ? ['radio', 'feed', 'discover', 'me'] : ['feed', 'studio', 'discover', 'me']).map((k) => TABS_.find((t) => t[0] === k)));
function App() {
  useSession(); useStore(player); useStore(uploads);
  const top = session.stack[session.stack.length - 1], bar = !top, r = top && routeOf(top.path), been = useRef(new Set());
  if (bar) been.current.add(session.tab);
  const young = !!session.me?.young;
  // A grown-ups' page left open before it was known has nothing to show them.
  useEffect(() => { if (young) { player.stop(); if (!youngTabs().some((t) => t[0] === session.tab)) session.select('feed'); } }, [young]);
  // Direct adult-only URLs never open for a youth account; return to the allowed Songs tab.
  useEffect(() => { if (young && top && (!r || !YOUNG.has(r.name))) session.select('feed'); }, [young, top?.key]);
  // Whoever records hears only what they record.
  useEffect(() => { if (r?.name === 'studio') one.stop(); }, [r?.name]);
  const mini = !young && !!player.about && !['judge', 'playing'].includes(r?.name) && !(r?.name === 'track' && r.id === player.current) && r?.name !== 'studio';
  const known = session.me !== null;
  // Keep focused tasks (recording, judging, editing and checkout) in their own view.
  const browse = session.signedIn && !young && ['u', 'track', 'follows', 'activity', 'chats', 'chat', 'room', 'search', 'tag', 'station', 'explore', 'liked', 'history', 'listening', 'beats-like', 'charts', 'playlists', 'playlist', 'featured', 'battles', 'battle', 'crews', 'crew', 'collabs', 'beats', 'contests', 'cyphers'].includes(r?.name);
  return html`<${TitlePaints}/><div class="frame"><main class=${cx('stage', (bar ? session.tab : r?.name) === 'studio' && 'wide')}>
      ${tabs().map(([key, , , Tab]) => been.current.has(key) && html`<${Front.Provider} key=${key} value=${bar && session.tab === key}><section class="layer" hidden=${!(bar && session.tab === key)}>${key === 'studio' ? html`<${Tab}/>` : !known ? html`<div class="page splash"/>` : session.signedIn ? html`<${Tab} root/>` : html`<${AccountScreen}/>`}</section><//>`)}
      ${known && session.stack.map((s, i) => html`<${Layer} key=${s.key} path=${s.path} front=${i === session.stack.length - 1}/>`)}</main>
    ${uploads.all.slice(0, 3).map((p) => html`<${GoingUp} key=${p.key} p=${p}/>`)}${studio.fetching && html`<${GoingUp} p=${studio.fetching} down/>`}${mini && html`<${MiniPlayer}/>`}${young && r?.name !== 'studio' && html`<${YoungMini}/>`}${(bar || browse) && html`<${BottomBar} nested=${browse}/>`}<div class=${cx('under', bar ? 'panelled' : (mini || uploads.all.length > 0) && 'raised')}/></div>
    ${session.message && html`<button type="button" class="toast" role="status" onClick=${() => { session.message = null; session.emit(); }}>${session.message}</button>`}<${Sheet}/>${session.recovery && html`<${RecoveryCard} code=${session.recovery}/>`}${session.signedIn && !young && !session.grown && html`<${AgeCard}/>`}${session.signedIn && session.grown && session.rulesNeeded && html`<${RulesCard}/>`}`;
}
/** The sheet over whatever is open, up from the bottom edge. */
function Sheet() {
  const now = session.sheet, [last, setLast] = useState(now), box = useRef(null), from = useRef(null);
  useLayoutEffect(() => { if (now) { setLast(now); return undefined; } const t = setTimeout(() => setLast(null), 240); return () => clearTimeout(t); }, [now]);
  useEffect(() => { if (!now) return undefined; const was = document.activeElement; const esc = (e) => { if (e.key === 'Escape') session.hideSheet(); }; document.addEventListener('keydown', esc); if (!box.current?.contains(document.activeElement)) box.current?.focus({ preventScroll: true }); return () => { document.removeEventListener('keydown', esc); was?.focus?.({ preventScroll: true }); }; }, [now?.key]);
  const s = now || last;
  if (!s) return null;
  const Body = s.body;
  const grab = { onPointerDown: (e) => { from.current = e.clientY; e.currentTarget.setPointerCapture(e.pointerId); }, onPointerMove: (e) => { if (from.current !== null) box.current.style.transform = `translateY(${Math.max(0, e.clientY - from.current)}px)`; }, onPointerUp: (e) => { const d = e.clientY - from.current; from.current = null; box.current.style.transform = ''; if (d > 70 || Math.abs(d) < 4) session.hideSheet(); }, onPointerCancel: () => { from.current = null; box.current.style.transform = ''; } };
  return html`<div class=${cx('over-all', now && 'on')}><button type="button" class="veil" aria-label="Close" tabindex="-1" onClick=${session.hideSheet}/><div class="sheet" role="dialog" aria-modal="true" tabindex="-1" ref=${box}><div class="grab" ...${grab}><i/></div><${Body} key=${s.key} close=${session.hideSheet}/></div></div>`;
}
/** What's playing, over the tabs, so a song keeps going while you look around. */
function MiniPlayer() {
  const a = player.about, t = player.track, busy = player.playing || player.loading, box = useRef(null);
  useEffect(() => (player.playing && t ? moveWith(box.current?.querySelector('.cover'), t) : undefined), [player.playing, t?.id]);
  return html`<div class="mini raised" ref=${box}><${Bar} value=${player.progress} height=${2} back="var(--line)"/><div class="line"><button type="button" class="plainb line grow" disabled=${!t} aria-label=${`Now playing: ${a.title}. Open the player`} onClick=${() => session.open(t.artist?.id ? '/playing' : `/track/${t.id}`)}><${Cover} className="c42" path=${a.cover} seed=${(player.current || '').split(':').pop()} peaks=${t?.peaks}/><span class="grow"><span class="title cut">${a.title}</span><span class="small cut">${a.artist}</span></span></button>
    ${player.onAir && html`<a class="ontag" href=${player.station ? `/station/${encodeURIComponent(player.station.key)}` : '/radio'}><${Icon} g="Radio" size=${12}/>${player.station ? 'Station' : 'Radio'}</a>`}${busy && player.hasNext && html`<${IconButton} g="Next" label="Next" icon=${20} onClick=${() => player.skip(1)}/>`}<${IconButton} g=${busy ? 'Pause' : 'Play'} label=${busy ? 'Pause' : 'Play'} icon=${24} onClick=${player.toggle}/>${!busy && html`<${IconButton} g="Close" label="Stop" color="var(--dim)" icon=${20} onClick=${player.stop}/>`}</div></div>`;
}
/** An upload on its way, or one that didn't get there, whatever screen is open. */
function GoingUp({ p, down }) {
  const moving = down || p === uploads.current;
  return html`<div class="going raised"><div class="line"><${Icon} g=${down ? 'Download' : 'Upload'} size=${18} color=${p.failed ? 'var(--warn)' : 'var(--on)'}/>${p.failed ? html`<span class="grow gapy"><span class="title t14 cut">${p.title} didn't go up</span><span class="small two">${p.failed}</span></span>${p.refused ? html`<${TextAction} text="Change it" onClick=${() => reopen(p)}/>` : html`<${TextAction} text="Try again" onClick=${() => uploads.again(p)}/>`}` : html`<span class="title t14 cut grow">${p.title}</span><span class="small num">${moving ? (p.progress || p.step === 'Sending' ? `${p.step}  ${Math.floor(p.progress * 100)}%` : p.step) : 'Next in line'}</span>`}
    <${IconButton} g="Close" label=${down ? 'Cancel the download' : 'Cancel the upload'} color="var(--dim)" icon=${18} onClick=${() => (down ? studio.cancel() : uploads.drop(p))}/></div>${moving && html`<${Bar} value=${p.progress} color="var(--on)" height=${3} back="var(--line)"/>`}</div>`;
}
const shortcuts = [
  ['/activity', 'Activity', 'Bell'], ['/chats', 'Chats', 'Chat'], ['/battles', 'Battles', 'Battle'],
  ['/charts/songs', 'Charts', 'Chart'], ['/playlists', 'Playlists', 'List'], ['/crews', 'Crews', 'Group'],
];
function BottomBar({ nested }) {
  const young = !!session.me?.young;
  const item = ([key, name, g]) => { const on = !nested && (session.tab === key || (!session.listener && key === 'feed' && session.tab === 'radio')), me = session.me; return html`<button type="button" class=${cx('baritem', on && 'on')} key=${key} aria-label=${name} aria-current=${on ? 'page' : undefined} onClick=${() => session.select(key)}><span class="bi">${key === 'me' && me ? html`<span class="meface"><${Face} person=${{ ...me, online: false }} size=${24}/></span>` : html`<${Icon} g=${g} size=${24}/>`}</span><span class="tiny">${name}</span></button>`; };
  return html`<nav class=${cx("bottombar panelled", nested && "nested")}><div><span class="barhalf">${barTabs().slice(0, 2).map(item)}</span><span class="plusroom"/><span class="barhalf">${barTabs().slice(2).map(item)}</span></div><button type="button" class="plus" aria-label=${session.listener ? 'More to do' : 'Make something'} ...${young ? {} : held(() => askBarvis(true))} onClick=${() => session.show(young ? YoungPlus : session.listener ? ListenerMenu : PlusMenu)}><${Icon} g="Plus" size=${28}/></button>
    ${session.signedIn && !young && html`<div class="shortcuts">${shortcuts.map(([path, name, icon]) => {
      const active = session.path.split('?')[0] === path;
      const unread = path === '/activity' ? session.unreadActivity : path === '/chats' ? session.unreadChats : 0;
      return html`<a key=${path} class=${cx('baritem', active && 'on')} href=${path} aria-current=${active ? 'page' : undefined}><${Icon} g=${icon} size=${21}/><span class="tiny">${name}</span>${unread > 0 && html`<b>${unread}</b>`}</a>`;
    })}</div>`}</nav>`;
}
/** Held down for half a second, a button does [what] instead of what it does when tapped. */
function held(what) {
  let t = null, did = false;
  const off = () => { clearTimeout(t); t = null; };
  return {
    onPointerDown: () => { did = false; off(); t = setTimeout(() => { did = true; what(); }, 500); }, onPointerUp: off, onPointerLeave: off, onPointerCancel: off, onContextMenu: (e) => e.preventDefault(),
    onClickCapture: (e) => { if (did) { did = false; e.stopPropagation(); e.preventDefault(); e.stopImmediatePropagation(); } },
  };
}
const big = (title, about, g, color, on) => html`<button type="button" class="bigtile" onClick=${on}><span class="cspot" style=${`color:${color};background:color-mix(in srgb,${color} 20%,transparent)`}><${Icon} g=${g} size=${21}/></span><span class="title cut">${title}</span><span class="tiny two">${about}</span></button>`;
const BarvisRow = () => html`<div class="barvisrow"><${MenuRow} text="Ask Barvis" g="Ask" about="Say what you want, he opens it" onClick=${() => askBarvis()}/>${ears.here && html`<${IconButton} g="Record" label="Speak to Barvis" size=${48} icon=${21} color="var(--accent)" onClick=${() => askBarvis(true)}/>`}</div>`;
/** Behind the big + for whoever only listens. Making music is one tap away, and Settings takes it back. */
function ListenerMenu({ close }) {
  const make = () => { close(); act(async () => { session.me = (await api.patch('/v1/me', { hereFor: 'both' })).user; session.emit(); session.select('studio'); session.say('The studio is here now. Settings turns it off again'); }); };
  return html`<div class="sheetlist plusmenu"><div class="bigtiles">${big('Station', 'Songs that fit you', 'Headphones', 'var(--accent)', () => session.go('/station/you'))}${big('Judge', 'Hear new songs first', 'Gem', 'var(--warn)', () => session.go('/judge'))}${big('Battles', 'Pick a side', 'Battle', 'var(--red)', () => session.go('/battles'))}</div>
    <${MenuRow} text="Post a photo" g="Image" onClick=${() => session.go('/photo')}/><${MenuRow} text="Playlists" g="List" onClick=${() => session.go('/playlists')}/><${MenuRow} text="Make music too" g="Mic" about="Adds the studio, beats and collabs" onClick=${make}/><${BarvisRow}/></div>`;
}
/** Everything that can be made, behind the big +. */
function PlusMenu({ close }) {
  return html`<div class="sheetlist plusmenu"><div class="bigtiles">${big('Record', 'A new song in the studio', 'Record', 'var(--red)', () => { close(); studio.bare(null); })}${big('Find a beat', 'And record on it', 'Beat', 'var(--on)', () => session.go('/beats'))}${big('Write', 'Lyrics first', 'Lyrics', 'var(--warn)', () => { close(); studio.write(); })}</div>
    <${MenuRow} text="Make a beat" g="Music" about="Pick a style, hear a whole beat, change any of it" onClick=${() => { close(); studio.makeBeat(); }}/><${MenuRow} text="Post a song" g="Upload" about="A mix from the studio, or a file" onClick=${() => session.go('/post')}/><${MenuRow} text="Start a battle" g="Battle" about="Call someone out, or let anyone step up" onClick=${() => session.go('/verse?call=')}/><${MenuRow} text="Post a photo" g="Image" onClick=${() => session.go('/photo')}/><${MenuRow} text="Share a beat" g="Disc" about="Others record on it, and you're credited" onClick=${() => session.go('/post-beat')}/><${MenuRow} text="Start a collab" g="Handshake" about="A song or a cypher, made with other people" onClick=${() => session.go('/collab/new')}/><${BarvisRow}/></div>`;
}
/** The same for somebody under 18: the studio, and posting when a parent switched it on. */
function YoungPlus({ close }) {
  return html`<div class="sheetlist plusmenu"><div class="bigtiles">${big('Record', 'A new song in the studio', 'Record', 'var(--red)', () => { close(); studio.bare(null); })}${big('Make a beat', 'Pick a style, hear it', 'Beat', 'var(--on)', () => { close(); studio.makeBeat(); })}${big('Write', 'Lyrics first', 'Lyrics', 'var(--warn)', () => { close(); studio.write(); })}</div>
    ${session.me.young.mayPost && html`<${MenuRow} text="Post a song" g="Upload" about="A mix from the studio, or a file" onClick=${() => session.go('/young-post')}/>`}</div>`;
}
/** Asked once of whoever joined when it was still 13. */
const AgeCard = () => html`<div class="recovery" role="dialog" aria-modal="true" aria-label="Are you 18 or older?"><div><h1 class="h1">Are you 18 or older?</h1><p class="dim mid">You need to be at least 18 to use Deivox. Your answer stays on this device.</p><${Push} text="I'm 18 or older" onClick=${session.sayGrown}/><${Push} text="Sign out" look="quiet" onClick=${session.signout}/></div></div>`;
function RulesCard() {
  const dialog = useRef(null);
  const [policy, setPolicy] = useState(null), [error, setError] = useState(''), [busy, setBusy] = useState(false);
  const load = async () => {
    setBusy(true); setError(''); setPolicy(null);
    try { setPolicy(await api.get('/v1/community-rules')); }
    catch (e) { setError(e.message); }
    finally { setBusy(false); }
  };
  useEffect(() => { dialog.current.showModal(); load(); }, []);
  const accept = async () => {
    setBusy(true); setError('');
    try {
      await api.post('/v1/me/rules', { version: policy.version, accepted: true });
      if (session.me) session.me = { ...session.me, rulesAccepted: true };
      session.dismissRules();
      session.say('House rules accepted. You can post now.');
    } catch (e) {
      if (e.code === 'rules_changed') await load();
      else setError(e.message);
    } finally { setBusy(false); }
  };
  return html`<dialog ref=${dialog} class="rules-dialog" aria-labelledby="rules-title"
    onCancel=${e => { e.preventDefault(); if (!busy) session.dismissRules(); }}>
    <h2 id="rules-title" class="h2">House rules</h2>
    <p>Read and accept the house rules before posting or sharing content.</p>
    <p><a href="/rules" target="_blank" rel="noopener">Read the house rules${policy ? ' (version ' + policy.version + ')' : ''}</a></p>
    ${error && html`<p role="alert">${error}</p>`}
    ${policy ? html`<${Push} text="Accept house rules" disabled=${busy} onClick=${accept}/>`
      : html`<${Push} text=${busy ? 'Loading…' : 'Try again'} disabled=${busy} onClick=${load}/>`}
    <${Push} text="Not now" look="quiet" disabled=${busy} onClick=${session.dismissRules}/>
  </dialog>`;
}
/** The code that brings an account back, shown once until it is written down. */
const RecoveryCard = ({ code }) => html`<div class="recovery"><div><span class="bigspot raised"><${Icon} g="Key" color="var(--warn)" size=${32}/></span><h1 class="h1">Write this down</h1><p class="dim mid">If you ever lose your password or your phone, this code and your handle get you back in. Nobody can send it to you again, us included.</p><b class="codebox">${code}</b><${Push} text="Copy it" look="quiet" icon="Copy" onClick=${() => { copy(code); session.say('Copied'); }}/>${session.emailOff && html`<${EmailBack} ...${session.emailOff}/>`}<${Push} text="I have it somewhere safe" onClick=${() => session.keepRecovery(null)}/></div></div>`;
/** Getting back in turned signing in by email off. It is on again only when whoever it is says that the address is theirs. */
function EmailBack({ email, password }) {
  const [on, setOn] = useState(false), [busy, setBusy] = useState(false), [wrong, setWrong] = useState('');
  const go = async () => { setBusy(true); setWrong(''); try { await session.enableEmailSignIn(email, password); setOn(true); } catch (e) { setWrong(e.message); } finally { setBusy(false); } };
  if (on) return html`<p class="small mid" role="status">You can sign in with ${email} and your new password.</p>`;
  return html`<p class="small mid">Signing in with ${email} is off now, in case somebody else had it. If the address is yours, turn it back on, here or later under Sign-in and safety.</p>
    ${wrong && html`<p class="wrong" role="alert">${wrong}</p>`}<${Push} text=${busy ? 'One moment' : 'Turn email sign-in back on'} look="quiet" disabled=${busy} onClick=${go}/>`;
}

// Links inside open here, not as a new page.
document.addEventListener('click', (e) => {
  const a = e.target.closest?.('a[href]');
  if (!a || e.defaultPrevented || e.button || e.metaKey || e.ctrlKey || e.shiftKey || a.target || a.hasAttribute('download') || a.origin !== location.origin) return;
  const path = a.pathname + a.search;
  if (!routeOf(path) && !TABS[a.pathname]) return;
  e.preventDefault();
  session.open(path);
});

session.start();
session.onPulse = () => { listens.send(); sendProblems(); };
session.onTitles = congratulate;
session.onBack = () => uploads.resume();
document.addEventListener('keydown', listenKeys);
render(html`<${App}/>`, document.getElementById('app'));
(async () => {
  await session.refreshMe();
  if (session.signedIn && !session.me.young) {
    if (session.listener && location.pathname === '/' && !session.stack.length && !session.again) session.firstTab('radio');
    player.restore(); uploads.restore(); session.pulse();
  } else if (!session.signedIn && location.pathname === '/' && !session.stack.length && !session.again) session.firstTab('studio');  // not when they've tapped Feed by then
})();
setInterval(() => { if (document.visibilityState === 'visible') session.pulse(); }, 30_000);
if ('serviceWorker' in navigator && location.hostname !== 'localhost') navigator.serviceWorker.register('/sw.js').catch(() => {});
