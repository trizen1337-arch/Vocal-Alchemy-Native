// People's pages, your own first, and changing yours.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, api, q, isPhoto, label, ago, month, count, compact } from './core.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Tabs, Chips, Empty, Ready, Words, Labeled, Input, MenuRow, MoreMenu, Tile, Tiles, Face, Emblem, Name, Tag, PicturePick, act, ask, colorsOf } from './look.js';
import { SongRow, BattleRow, PersonRow, PlaylistRow, FollowButton, BATTLE, FEAT, LILAC, PINK } from './cards.js';
import { block, trackMenu, personMenu, newPlaylist, shareProfile } from './actions.js';
import { Shield } from './tools.js';
import { MixList } from './post.js';
import { TitleTags } from './title.js';
import { SoundsLike } from './listen.js';

const LINKS = { instagram: 'Instagram', youtube: 'YouTube', spotify: 'Spotify', soundcloud: 'SoundCloud', tiktok: 'TikTok', apple: 'Apple Music', site: 'Website' };
const GLASS = 'rgba(0,0,0,.45)';

export function MyPage() {
  useSession();
  const p = session.me;
  useEffect(() => { session.refreshMe(); }, []);
  if (!p) return null;
  const menu = [['Settings', () => session.open('/settings')], ['Your crews', () => session.open('/crews')], ['Collabs', () => session.open('/collabs')], ['Statistics', () => session.open('/stats')], ['What judges said', () => session.open('/feedback')]];
  if (p.canReview) menu.push(['Team reviews', () => session.open('/reviews')]);
  return html`<${PersonPage} p=${p} mine again=${session.refreshMe} actions=${html`<a class="credits" href="/career" aria-label=${count(p.credits, 'credit')}><${Icon} g="Gem" size=${16}/>${compact(p.credits)}</a>${p.team > 0 && html`<${IconButton} g="Shield" label="The team" color="var(--warn)" back=${GLASS} badge=${p.waiting || 0} onClick=${() => session.open('/team')}/>`}<${MoreMenu} items=${menu} back=${GLASS}/>`}/>`;
}
export function ProfilePage({ id }) {
  useSession();
  const mine = id.toLowerCase() === session.me?.handle?.toLowerCase();
  const load = useLoad(mine ? null : `user-${id}`, async () => (await api.get(`/v1/users/${q(id)}`)).user);
  useEffect(() => { if (session.blockTurn && !mine) load.again(); }, [session.blockTurn]);
  if (mine) return html`<${PersonPage} p=${session.me} mine back again=${session.refreshMe}/>`;
  const p = load.value;
  if (!p) return html`<${Page} title=${`@${id}`}><${Scroll}><${Ready} load=${load} big>${() => null}<//><//><//>`;
  if (p.id === 'system_barvis' && p.system) return html`<${Page} title="@BARVIS" subtitle="Official Deivox assistant">
    <${Scroll}><${Name} person=${p}/><${Words} text=${p.bio}/>
    <${Push} text="News" onClick=${() => { session.select('feed'); session.selectFeedSection(3); }}/>
    <${TextAction} text="Block" onClick=${() => ask('Block @BARVIS?', 'Hide BARVIS messages, greetings and posts.', 'Block', async () => { await block(p.handle, true); session.back(); })}/><//><//>`;
  return html`<${PersonPage} p=${p} back busy=${load.busy} again=${load.again} actions=${html`<${Shield} type="user" id=${p.id} back=${GLASS}/><${MoreMenu} items=${personMenu(p)} back=${GLASS}/>`}/>`;
}
function PersonPage({ p, mine, back, busy, again, actions }) {
  const [tab, setTab] = useState(0);
  const songs = useLoad(`songs-${p.handle}`, async () => (await api.get(`/v1/users/${q(p.handle)}/tracks`)).tracks);
  useEffect(() => { if (session.posted && mine) songs.again(); }, [session.posted]);
  const b = p.battles || {}, my = (to) => (mine ? () => session.open(to) : undefined);
  return html`<div class="page"><${Scroll} className="artistpage" again=${() => { again(); songs.again(); }} busy=${busy || songs.busy}><${Head} p=${p} mine=${mine} back=${back} actions=${actions}/>
    <${Tiles}><${Tile} value=${compact(p.tracks)} label="songs" icon="Music" color=${LILAC}/><${Tile} value=${compact(p.plays)} label="plays" icon="Play" color="var(--warn)" onClick=${my('/stats')}/><${Tile} value=${b.n > 0 ? `${b.wins}–${b.losses}` : '0'} label=${b.n > 0 ? 'won, lost' : 'battles'} icon="Battle" color=${BATTLE} onClick=${() => setTab(1)}/>
      <${Tile} value=${compact(p.judged)} label="judged" icon="Gem" color="var(--on)" onClick=${my('/judge')}/><${Tile} value=${compact(p.respect)} label="respect" icon="Heart" color=${PINK}/><${Tile} value=${compact(p.crowns)} label="crowns" icon="Crown" color="var(--warn)" onClick=${my('/career')}/>
      ${p.contestWins > 0 && html`<${Tile} value=${p.contestWins} label=${p.contestWins === 1 ? 'contest win' : 'contest wins'} icon="Trophy" color="var(--warn)"/>`}${p.featured > 0 && html`<${Tile} value=${p.featured} label="featured" icon="Award" color="var(--warn)"/>`}<${Tile} value=${month(p.since)} label="here since" icon="Calendar" color=${FEAT}/><//>
    ${p.bio && html`<${Words} text=${p.bio} className="bio"/>`}
    ${p.links?.length > 0 && html`<div class="links">${p.links.map((l) => html`<a key=${l.url} href=${l.url} target="_blank" rel="noopener noreferrer nofollow"><${Icon} g="Link" size=${14} color="var(--on)"/>${LINKS[l.kind] || l.kind}</a>`)}</div>`}
    <${Tabs} options=${mine && !session.listener ? ['Songs', 'Battles', 'Playlists', 'Not posted'] : ['Songs', 'Battles', 'Playlists']} selected=${tab} onSelect=${setTab}/>
    ${tab === 0 ? html`<${SongTab} p=${p} songs=${songs} mine=${mine}/>${p.tracks > 0 && html`<${SoundsLike} handle=${p.handle}/>`}` : tab === 1 ? html`<${UserBattles} p=${p} mine=${mine}/>` : tab === 2 ? html`<${UserPlaylists} p=${p} mine=${mine}/>` : html`<${NotPosted}/>`}<div class="tail"/><//></div>`;
}
/** The banner with who it is over it: picture, name, place, crew, and what can be done. */
function Head({ p, mine, back, actions }) {
  const [a, b] = colorsOf(p.handle);
  const on = session.following(p) === true, you = mine ? 0 : (on ? 1 : 0) - (p.youFollow ? 1 : 0);
  return html`<div class="head"><div class="banner" style=${`background:linear-gradient(135deg,#${a}8C,var(--bg),#${b}59)`}>${p.banner && html`<img src=${p.banner} alt=""/>`}</div><div class="shade"/>
    <div class="headtop">${back && html`<${IconButton} g="Back" label="Back" back=${GLASS} onClick=${session.back}/>`}${mine && html`<${IconButton} g="Chart" label="Statistics" back=${GLASS} onClick=${() => session.open('/stats')}/>`}<span class="title grow cut">@${p.handle}</span>${actions}</div>
    <div class="headmid"><span class="facewrap"><${Face} person=${mine ? { ...p, online: false } : p} size=${100} ring="var(--accent)" onClick=${mine ? () => session.open('/edit-page') : undefined}/>${p.crew && !p.title && html`<a class="crewon" href=${`/crew/${p.crew.slug}`} aria-label=${p.crew.name}><${Emblem} picture=${p.crew.picture} name=${p.crew.name} size=${34}/></a>`}</span>
      <div class="grow">${p.city && html`<p class="small bright line tight"><${Icon} g="Place" size=${13}/><span class="cut">${p.city}</span></p>`}<h1><${Name} person=${p} className="h1"/></h1>${p.staff && html`<p class="small line tight" style=${`color:${p.staff === 'admin' ? 'var(--text)' : 'var(--on)'}`}><${Icon} g="Shield" size=${13}/>${p.staff === 'admin' ? 'Admin' : 'Mod'}</p>`}<${TitleTags} list=${p.tags}/>
        ${p.crew ? html`<a class="small strong gold line tight" href=${`/crew/${p.crew.slug}`}>${p.title && html`<${Emblem} picture=${p.crew.picture} name=${p.crew.name} size=${22}/>`}<span class="cut">${p.crew.name}</span>${p.crew.hiring && html`<${Tag} text="Hiring" color="#BE93FF" icon="Group"/>`}</a>` : p.rookie ? html`<p class="small" style="color:var(--green)">New here</p>` : null}</div></div>
    <div class="headlow"><a class="stat plain" href=${`/follows/${p.handle}`}><b>${compact((p.followers || 0) + you)}</b><span class="small">followers</span></a><a class="stat plain" href=${`/follows/${p.handle}?who=following`}><b>${compact(p.following || 0)}</b><span class="small">following</span></a><span class="grow"/>
      ${(mine || (p.publicProfileUrl && !p.youBlocked)) && html`<${IconButton} g="Share" label="Share artist profile" back="var(--up)" onClick=${() => shareProfile(p)}/>`}
      ${mine ? html`<${IconButton} g="Edit" label="Edit your page" back="var(--up)" icon=${19} onClick=${() => session.open('/edit-page')}/><${IconButton} g="Bell" label="Activity" back="var(--up)" badge=${session.unreadActivity} onClick=${() => session.open('/activity')}/><${IconButton} g="Chat" label="Chats" back="var(--up)" badge=${session.unreadChats} onClick=${() => session.open('/chats')}/>`
        : html`<${IconButton} g="Battle" label="Call to battle" back="var(--up)" color="#FF8A8F" onClick=${() => session.open(`/verse?call=${p.handle}`)}/><${IconButton} g="Chat" label="Message" back="var(--up)" onClick=${() => session.open(`/chat/${p.handle}`)}/><span class="bigfollow"><${FollowButton} person=${p}/></span>`}</div>
    ${p.followsYou && !mine && html`<p class="tiny pad">Follows you</p>`}${p.youBlocked && html`<p class="small gold pad">You blocked them. Neither of you sees the other anywhere else.</p>`}</div>`;
}
function SongEnd({ t }) {
  const n = session.now(t);
  return html`<span class="small line tight"><${Icon} g=${n.youLiked ? 'LikeFilled' : 'Like'} size=${16} color=${n.youLiked ? 'var(--accent)' : 'var(--dim)'}/>${compact(n.likes || 0)}</span><${MoreMenu} items=${trackMenu(t)} g="Dots" color="var(--dim)" size=${38}/>`;
}
function SongTab({ p, songs, mine }) {
  useSession();
  const [order, setOrder] = useState(0);
  return html`<${Ready} load=${songs}>${(list) => {
    const all = list.filter((t) => !session.gone.has(t.id));
    if (!all.length) return mine && session.listener ? html`<${Empty} g="Heart" title="Songs you like are under Radio" body="Your page shows who you are and who you follow." action="Songs you like" onAction=${() => session.open('/liked')}/>` : mine ? html`<${Empty} g="Music" title="Nothing posted yet" body="Export a mix in the studio, or pick a file from any app." action="Post a song" onAction=${() => session.open('/post')}/>` : html`<${Empty} g="Music" title="Nothing posted yet" body=${`${label(p)} hasn't put anything up.`}/>`;
    const by = [(a, b) => b.liveAt - a.liveAt, (a, b) => b.plays - a.plays, (a, b) => b.likes - a.likes][order];
    const rest = all.filter((t) => t.id !== p.pinned?.id); if (order) rest.sort(by);
    return html`${p.pinned && html`<p class="tiny gold line pinline"><${Icon} g="Pin" size=${13}/>At the top</p><${SongRow} track=${p.pinned} from=${all} trail=${html`<${SongEnd} t=${p.pinned}/>`}/>`}
      ${all.length > 3 && html`<div class="gapy"><${Chips} options=${['Newest', 'Most played', 'Most liked']} selected=${order} onSelect=${setOrder}/></div>`}
      ${rest.map((t) => html`<${SongRow} key=${t.id} track=${t} from=${rest} about=${t.status && t.status !== 'live' ? (t.status === 'hidden' ? 'Hidden while someone looks at a report' : 'Not out') : `${t.battleOnly ? 'Battle verse' : isPhoto(t) ? 'Photo' : count(t.plays || 0, 'play')}\u00a0 ·\u00a0 ${ago(t.liveAt)}`} trail=${html`<${SongEnd} t=${t}/>`}/>`)}`;
  }}<//>`;
}
function UserBattles({ p, mine }) {
  const load = useLoad(`battles-of-${p.handle}`, async () => (await api.get(`/v1/users/${q(p.handle)}/battles`)).battles);
  return html`<${Ready} load=${load}>${(l) => (l.length ? l.map((b) => html`<${BattleRow} key=${b.id} battle=${b}/>`) : html`<${Empty} g="Battle" title="No battles yet" body=${mine ? 'Call someone out from their page, or open one to anyone.' : `Be the first to call ${label(p)} out.`} action=${mine ? 'Start a battle' : 'Call to battle'} onAction=${() => session.open(`/verse?call=${mine ? '' : p.handle}`)}/>`)}<//>`;
}
function UserPlaylists({ p, mine }) {
  const load = useLoad(`lists-of-${p.handle}`, async () => (await api.get(mine ? '/v1/me/playlists' : `/v1/users/${q(p.handle)}/playlists`)).playlists);
  return html`<${Ready} load=${load}>${(l) => html`${mine && html`<${MenuRow} text="New playlist" g="Plus" onClick=${() => newPlaylist()}/>`}${!l.length && !mine && html`<${Empty} g="List" title="No playlists" body=${`${label(p)} hasn't made one yet.`}/>`}${l.map((x) => html`<${PlaylistRow} key=${x.id} list=${x}/>`)}`}<//>`;
}
/** Mixes that are in this browser and nowhere else. */
const NotPosted = () => html`<${MixList}/>`;

export function FollowsPage({ id, params }) {
  const [followers, set] = useState(params.get('who') !== 'following');
  const load = useLoad(`follows-${id}-${followers}`, async () => (await api.get(`/v1/users/${q(id)}/${followers ? 'followers' : 'following'}`)).users);
  return html`<${Page} title=${`@${id}`}><${Tabs} options=${['Followers', 'Following']} selected=${followers ? 0 : 1} onSelect=${(i) => set(i === 0)}/><${Scroll}><${Ready} load=${load}>${(l) => (l.length ? l.map((p) => html`<${PersonRow} key=${p.handle} person=${p}/>`) : html`<${Empty} g="Person" title=${followers ? 'No followers yet' : 'Not following anyone'} body=${followers ? 'Judging and battling is how people find you.' : 'Find artists in Discover.'}/>`)}<//><//><//>`;
}

// Changing your page ----------------------------------------------------------

export function EditProfilePage() {
  const p = session.me;
  const [f, set] = useState({ name: p.displayName || '', bio: p.bio || '', city: p.city || '' });
  const [links, setLinks] = useState(Object.fromEntries((p.links || []).map((l) => [l.kind, l.url])));
  const [adding, setAdding] = useState(false);
  const [busy, setBusy] = useState(false);
  const on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const save = async () => {
    if (busy || !f.name.trim()) return;
    setBusy(true);
    await act(async () => {
      await api.patch('/v1/me', { displayName: f.name.trim(), bio: f.bio.trim(), city: f.city.trim(), links: Object.entries(links).filter((x) => x[1].trim()).map(([kind, url]) => ({ kind, url: url.trim() })) });
      await session.refreshMe();
      session.back(); session.say('Saved');
    });
    setBusy(false);
  };
  const savePic = (path) => async (bytes) => { const r = await api.picture(path, bytes); await session.refreshMe(r.user); session.say('Changed'); };
  const off = (what) => act(async () => { await api.delete(`/v1/me/${what}`); await session.refreshMe(); session.say("It's off"); });
  return html`<${Page} title="Your page" close actions=${html`<${TextAction} text=${busy ? 'Saving' : 'Save'} onClick=${save}/>`}><${Scroll} className="form"><div class="editpics"><${PicturePick} frame="banner" now=${p.banner} label="Banner" save=${savePic('/v1/me/banner')}/><${PicturePick} frame="face" now=${p.avatar} label="Picture" save=${savePic('/v1/me/avatar')}/></div>
    <${Labeled} label="Artist name" value=${f.name} onInput=${on('name')} max=${40} capitals/><${Labeled} label="Motto" value=${f.bio} onInput=${on('bio')} placeholder="What should people know?" max=${300} lines=${2}/><${Labeled} label="Where you're from" value=${f.city} onInput=${on('city')} placeholder="City or hood" max=${40} capitals/>
    <div class="labeled links"><span class="small strong">Links</span>${Object.entries(LINKS).filter(([k]) => links[k] != null || adding).map(([k, name]) => html`<${Input} key=${k} value=${links[k] || ''} onInput=${(v) => setLinks((o) => ({ ...o, [k]: v }))} placeholder=${`${name} address`} max=${200} lead="Link" mode="url"/>`)}${!adding && html`<div><${Push} text="Add a link" look="quiet" icon="Plus" small onClick=${() => setAdding(true)}/></div>`}</div>
    ${p.avatar && html`<${TextAction} text="Take my picture off" color="var(--dim)" onClick=${() => off('avatar')}/>`}${p.banner && html`<${TextAction} text="Take the banner off" color="var(--dim)" onClick=${() => off('banner')}/>`}<//><//>`;
}
