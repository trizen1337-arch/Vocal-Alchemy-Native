// Finding things: the front page of everything, search, playlists, and the
// steps of someone's career.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useLoad, useSettled, api, q, label, count, compact, left, clock, shortDay, sendOut, copy } from './core.js';
import { player } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Tabs, Empty, Ready, Words, Input, Section, Panel, Bar, MoreMenu, Shelf, Face, Name, act, ask, askLine, changePicture, MenuRow } from './look.js';
import { SongRow, SongTile, BattleRow, BeatRow, PersonRow, CrewRow, PlaylistRow, PlaylistTile, PlaylistArt, FollowButton, BATTLE, FEAT, PHOTO, SKY } from './cards.js';
import { newPlaylist, shareInChat, report } from './actions.js';
import { Shield } from './tools.js';
import { OnAir } from './radio.js';
import { ListenLead } from './listen.js';

const Lead = ({ g, text, color, detail, dot, to }) => html`<a class="row plain press lead" href=${to}><span class="leadicon" style=${`--c:${color}`}><${Icon} g=${g} size=${20}/></span><span class="grow title">${text}</span>${detail && html`<span class="detail" style=${`--c:${color}`}>${dot && html`<i class="greendot"/>`}<span class="cut">${detail}</span></span>`}<${Icon} g="Right" size=${18} color="var(--dim)"/></a>`;

/** Who the team introduces this week, what hardly anyone has heard yet, and who listeners come back to. */
function Shelves({ d }) {
  const queue = (d.spotlights || []).map((s) => s.track);
  return html`${queue.length > 0 && html`<${Section} text="Featured artists" icon="Star"/><${Shelf}>${d.spotlights.map(({ track, note, endsAt }) => html`<div class="intro" key=${track.id}>
      <div class="introrow"><div class="atile"><${Face} person=${track.artist} size=${track.artist.member ? 76 : 96} onClick=${() => session.open(`/u/${track.artist.handle}`)}/><${Name} person=${track.artist}/>${!session.isMe(track.artist) && html`<${FollowButton} person=${track.artist}/>`}</div><${SongTile} track=${track} from=${queue}/></div>
      <p class="small accent">Team pick, ${left(endsAt)} left</p><p>${note}</p></div>`)}<//>`}
    ${d.firstListen?.length > 0 && html`<${Section} text="First listens" action="Judge new music" icon="Gem" onAction=${() => session.open('/judge')}/><p class="small pad">New songs that fewer than ten people have heard.</p><${Shelf}>${d.firstListen.map((t) => html`<${SongTile} key=${t.id} track=${t} from=${d.firstListen}/>`)}<//>`}
    ${d.emerging?.length > 0 && html`<${Section} text="Emerging artists" icon="Chart"/><p class="small pad">Artists under 500 followers, picked by how often listeners finish, return and like.</p><${Shelf}>${d.emerging.map((t) => html`<${SongTile} key=${t.id} track=${t} from=${d.emerging}/>`)}<//>`}`;
}

export function DiscoverScreen() {
  useSession();
  const load = useLoad('discover', () => api.get('/v1/discover'));
  const d = load.value, n = d?.counts || {}, prize = d?.contests?.[0];
  return html`<div class="page"><a class="searchbox" href="/search"><${Icon} g="Search" size=${19} color="var(--dim)"/><span class="dim">Artists, songs and more</span></a>
    <${Scroll} again=${load.again} busy=${load.busy}><${OnAir}/>${!session.listener && html`<${ListenLead}/>`}${d && html`<${Shelves} d=${d}/>`}${!session.listener && html`<${Section} text="Get recognized"/>
      <${Lead} g="Trophy" text="Contests" color="var(--warn)" to="/contests" detail=${prize ? (d.contests.length === 1 ? prize.prize || '1 open' : `${d.contests.length} open`) : null}/>
      <${Lead} g="Calendar" text="Beat of the day" color="#FF6F61" to="/beatday" detail=${d?.beatDay?.title}/><${Lead} g="Group" text="Crew clash" color=${FEAT} to="/charts/crews" detail=${d?.clash?.leader ? `${d.clash.leader.name} leads` : null}/>
      <${Lead} g="Chart" text="Charts" color="var(--accent)" to="/charts/songs"/><${Lead} g="Rocket" text="Your career" color="var(--on)" to="/career" detail=${session.me ? count(session.me.credits, 'credit') : null}/>`}
      <${Section} text="Connect"/>${session.listener && html`<${Lead} g="Chart" text="Charts" color="var(--accent)" to="/charts/songs"/>`}<${Lead} g="Gem" text="Judge new music" color="var(--warn)" to="/judge"/><${Lead} g="Battle" text="Battles" color=${BATTLE} to="/battles" detail=${n.battles > 0 ? `${n.battles} on now` : n.calls > 0 ? `${n.calls} open` : null}/>${!session.listener && html`<${Lead} g="Handshake" text="Collabs" color="var(--accent)" to="/collabs?tab=0" detail=${n.cyphers + n.shared > 0 ? `${n.cyphers + n.shared} open` : null}/>`}
      <${Lead} g="Chat" text="Chats" color=${SKY} to="/chats" dot detail=${n.online > 1 ? `${n.online} online` : null}/><${Lead} g="Group" text="Crews" color=${FEAT} to="/crews"/>${!session.listener && html`<${Lead} g="Beat" text="Beats" color="var(--on)" to="/beats" detail=${n.beats > 0 ? compact(n.beats) : null}/>`}
      <${Ready} load=${load}>${() => html`
        ${d.top?.length > 0 && html`<${Section} text="Top this week" action="Charts" icon="Fire" tint=${PHOTO} onAction=${() => session.open('/charts/songs')}/><${Shelf}>${d.top.map((t) => html`<${SongTile} key=${t.id} track=${t} from=${d.top}/>`)}<//>`}
        ${d.battles?.length > 0 && html`<${Section} text="Pick a side" action="All" icon="Battle" tint=${BATTLE} onAction=${() => session.open('/battles')}/>${d.battles.slice(0, 3).map((b) => html`<${BattleRow} key=${b.id} battle=${b}/>`)}`}
        ${d.featured?.length > 0 && html`<${Section} text="Featured" action="All" icon="Award" onAction=${() => session.open('/featured')}/><${Shelf}>${d.featured.map((t) => html`<${SongTile} key=${t.id} track=${t} from=${d.featured}/>`)}<//>`}
        ${d.playlists?.length > 0 && html`<${Section} text="Playlists" action="All" icon="List" tint="var(--accent)" onAction=${() => session.open('/playlists')}/><${Shelf}>${d.playlists.map((p) => html`<${PlaylistTile} key=${p.id} list=${p}/>`)}<//>`}
        ${d.artistPlaylists?.length > 0 && html`<${Section} text="Artists' playlists" action="All" icon="Disc" tint="var(--on)" onAction=${() => session.open('/playlists?by=artists')}/><${Shelf}>${d.artistPlaylists.map((p) => html`<${PlaylistTile} key=${p.id} list=${p}/>`)}<//>`}
        ${d.artists?.length > 0 && html`<${Section} text="Artists to hear" icon="Star"/><${Shelf}>${d.artists.map((p) => html`<div class="atile" key=${p.handle}><${Face} person=${p} size=${p.member ? 76 : 96} onClick=${() => session.open(`/u/${p.handle}`)}/><${Name} person=${p}/>${!session.isMe(p) && html`<${FollowButton} person=${p}/>`}</div>`)}<//>`}
        ${d.tags?.length > 0 && html`<${Section} text="People are tagging" icon="Tag" tint="var(--dim)"/><${Shelf}>${d.tags.map((t) => html`<a class="tagpill" key=${t.tag} href=${`/tag/${q(t.tag)}`}>#${t.tag}  ${t.songs}</a>`)}<//>`}`}<//><//></div>`;
}

// Search ----------------------------------------------------------------------

const SEARCH = [[null, 'All'], ['artists', 'Artists'], ['songs', 'Songs'], ['battles', 'Battles'], ['beats', 'Beats'], ['crews', 'Crews'], ['playlists', 'Playlists']];
export function SearchPage({ params }) {
  const [text, setText] = useState(params.get('q') || '');
  const [tab, setTab] = useState(0);
  const asked = useSettled(text.trim());
  const only = SEARCH[tab][0];
  const load = useLoad(asked ? `search-${only}-${asked}` : null, () => api.get(`/v1/search?q=${q(asked)}${only ? `&in=${only}` : ''}`));
  const Head = (name, list, to) => tab === 0 && list?.length > 0 && html`<${Section} text=${name} action="More" onAction=${() => setTab(to)}/>`;
  return html`<div class="page"><header class="searchtop"><${IconButton} g="Back" label="Back" onClick=${session.back}/><${Input} value=${text} onInput=${setText} placeholder="Artists, songs and more" autofocus=${!text} mode="search" trail=${text && html`<${IconButton} g="Close" label="Clear" size=${40} icon=${17} color="var(--dim)" onClick=${() => setText('')}/>`}/></header>
    <${Tabs} options=${SEARCH.map((s) => s[1])} selected=${tab} onSelect=${setTab}/><${Scroll}>${!asked ? html`<${Empty} g="Search" title="Look for anyone or anything" body="A name, a @handle, a song, a #tag or a beat."/>` : html`<${Ready} load=${load}>${(f) => {
      const l = (k) => f[k] || [];
      if (!SEARCH.slice(1).some(([k]) => l(k).length)) return html`<${Empty} g="Search" title=${`Nothing for "${asked}"`} body="Try fewer letters, or another tab."/>`;
      return html`${Head('Artists', l('artists'), 1)}${l('artists').map((p) => html`<${PersonRow} key=${'a' + p.handle} person=${p}/>`)}${Head('Songs', l('songs'), 2)}${l('songs').map((t) => html`<${SongRow} key=${t.id} track=${t} from=${l('songs')}/>`)}
        ${Head('Battles', l('battles'), 3)}${l('battles').map((b) => html`<${BattleRow} key=${b.id} battle=${b}/>`)}${Head('Beats', l('beats'), 4)}${l('beats').map((b) => html`<${BeatRow} key=${b.id} beat=${b}/>`)}
        ${Head('Crews', l('crews'), 5)}${l('crews').map((c) => html`<${CrewRow} key=${'c' + c.slug} crew=${c}/>`)}${Head('Playlists', l('playlists'), 6)}${l('playlists').map((p) => html`<${PlaylistRow} key=${p.id} list=${p}/>`)}`;
    }}<//>`}<//></div>`;
}

// Playlists -------------------------------------------------------------------

export function PlaylistsPage({ params }) {
  const official = params.get('by') !== 'artists';
  const load = useLoad(`playlists-${official}`, async () => (await api.get(`/v1/playlists?official=${official ? 1 : 0}`)).playlists);
  return html`<${Page} title=${official ? 'Playlists' : "Artists' playlists"} actions=${html`<${IconButton} g="Plus" label="New playlist" onClick=${() => newPlaylist()}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => (l.length ? html`<div class="grid">${l.map((p) => html`<${PlaylistTile} key=${p.id} list=${p}/>`)}</div>` : html`<${Empty} g="List" title="None yet" body="Make one from the songs you keep coming back to." action="New playlist" onAction=${() => newPlaylist()}/>`)}<//><//><//>`;
}
export function PlaylistScreen({ id }) {
  useSession();
  const load = useLoad(`playlist-${id}`, () => api.get(`/v1/playlists/${id}`));
  const p = load.value?.playlist;
  const patch = (fields) => act(async () => { await api.patch(`/v1/playlists/${id}`, fields); load.again(); });
  // The team fills Deivox's own playlists together.
  const team = session.me?.team > 0, runs = p && (p.yours || (p.official && team));
  const menu = !p ? [] : runs ? [['Rename', () => askLine('Name', 'Name it', (x) => x && patch({ title: x }), { start: p.title })], ["What it's about", () => askLine("What it's about", 'A line or two', (x) => patch({ about: x }), { start: p.about || '', max: 300, lines: 3 })],
    ['Change the picture', () => changePicture('cover', async (b) => { await api.picture(`/v1/playlists/${id}/cover`, b); load.again(); })], [p.open === false ? 'Show it to everyone' : 'Keep it to yourself', () => patch({ open: p.open === false })],
    ...(team ? [[p.official ? 'Not a Deivox playlist any more' : 'Make it a Deivox playlist', () => patch({ official: !p.official })]] : []),
    ...(p.yours || session.me?.role === 'admin' ? [['!Delete', () => ask(`Delete ${p.title}?`, 'The songs in it stay where they are.', 'Delete', () => act(async () => { await api.delete(`/v1/playlists/${id}`); session.back(); session.say('Deleted'); }))]] : [])] : [['Report', () => report('playlist', id)]];
  return html`<${Page} title="Playlist" actions=${p && html`<${Shield} type="playlist" id=${id} then=${load.again}/><${IconButton} g="Share" label="Share" onClick=${() => shareInChat(`playlist:${id}`)}/><${MoreMenu} items=${menu}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${({ tracks }) => {
    const order = (from, to) => act(async () => { const ids = tracks.map((t) => t.id); ids.splice(to, 0, ids.splice(from, 1)[0]); await api.post(`/v1/playlists/${id}/order`, { trackIds: ids }); load.again(); });
    const heard = tracks.filter((t) => t.audio);
    return html`<div class="hero"><${PlaylistArt} list=${p} className="c188"/><h1 class="h1">${p.title}</h1><button type="button" class="small" disabled=${!p.by} onClick=${() => session.open(`/u/${p.by.handle}`)}>${[label(p.by) || 'Deivox', count(p.songs, 'song'), p.open === false ? 'Only you see it' : null].filter(Boolean).join('\u00a0 ·\u00a0 ')}</button>
        ${p.about && html`<${Words} text=${p.about} className="dim"/>`}<div class="line"><${Push} text="Play" icon="Play" disabled=${!heard.length} onClick=${() => player.song(heard[0], heard)}/><${Push} text="Shuffle" look="quiet" disabled=${heard.length < 2} onClick=${() => { const m = [...heard].map((t) => [Math.random(), t]).sort((a, b) => a[0] - b[0]).map((x) => x[1]); player.song(m[0], m); }}/></div></div>
      ${!tracks.length && html`<${Empty} g="List" title="Nothing in it yet" body=${runs ? 'Add songs with the list button on any song.' : 'Songs will show up here.'}/>`}
      ${tracks.map((t, i) => html`<${SongRow} key=${t.id} track=${t} from=${tracks} trail=${html`<span class="small num">${clock(t.durationMs)}</span>${runs && html`<${MoreMenu} g="Dots" color="var(--dim)" size=${38} items=${[...(i > 0 ? [['Move up', () => order(i, i - 1)]] : []), ...(i < tracks.length - 1 ? [['Move down', () => order(i, i + 1)]] : []), ['Take it out', () => act(async () => { await api.delete(`/v1/playlists/${id}/tracks/${t.id}`); load.again(); })]]}/>`}`}/>`)}`;
  }}<//><//><//>`;
}

// Career ----------------------------------------------------------------------

const STEPS = { picture: ['Put your face up', 'Person', '/edit-page'], follow3: ['Follow three artists', 'Follow', '/search'], judge: ['Judge your first song', 'Gem', '/judge'], song: ['Post a song', 'Music', '/post'], crew: ['Join a crew', 'Group', '/crews'], battle: ['Finish a battle', 'Battle', '/battles'], beat: ['Share a beat', 'Beat', '/post-beat'], contest: ['Enter a contest', 'Trophy', '/contests'], tenListens: ['Get heard by ten judges', 'Headphones', '/judge'], vote: ['Vote in a battle', 'Battle', '/battles'], comment: ['Say something on songs', 'Comment', '/'] };
const stepOf = (id) => STEPS[id] || [id, 'Star', '/'];
export function CareerScreen() {
  const load = useLoad('career', () => api.get('/v1/career'));
  const take = (step) => act(async () => { const r = step ? await api.post('/v1/career/claim', { step }) : await api.post('/v1/career/checkin'); session.say(`+${count(r.paid, 'credit')}`); load.again(); session.refreshMe(); });
  return html`<${Page} title="Your career"><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(c) => {
    const k = c.checkin, w = c.week, at = k.today ? (k.streak - 1) % 7 : k.streak % 7, all = w.tasks.every((t) => t.have >= t.need);
    return html`<div class="two inset">${[[c.credits, 'Credits, to be heard more', 'Gem'], [c.crowns, 'Crowns, for what you won', 'Crown']].map(([n, name, g]) => html`<div class="wealth" key=${g}><${Icon} g=${g} color="var(--warn)"/><b>${n}</b><span class="tiny">${name}</span></div>`)}</div>
      <${MenuRow} text="Membership" g="Star" about="More sends to Hot, more space" tint="var(--warn)" detail=${session.me?.memberUntil && `Until ${shortDay(session.me.memberUntil)}`} arrow href="/membership"/>
      <${Section} text="Show up every day"/><${Panel}><div class="week">${k.days.map((n, i) => html`<div key=${i} class=${cx((i < at || (i === at && k.today)) && 'done', i === at && 'at')}><span class="tiny">${i + 1}</span><b>+${n}</b></div>`)}</div>${k.today ? html`<p class="small">${count(k.streak, 'day')} in a row. Come back tomorrow.</p>` : html`<${Push} text="Check in for today" look="fame" onClick=${() => take()}/>`}<//>
      <${Section} text="This week"/><${Panel}>${w.tasks.map((s) => { const [name, g, to] = s.id === 'judge' ? ['Judge songs', 'Gem', '/judge'] : stepOf(s.id), done = s.have >= s.need; return html`<button type="button" class="task" key=${s.id} disabled=${done} onClick=${() => session.open(to)}><span class="line"><${Icon} g=${g} size=${17} color=${done ? 'var(--green)' : 'var(--dim)'}/><span class="title grow">${name}</span><span class="small num">${Math.min(s.have, s.need)} / ${s.need}</span></span><${Bar} value=${s.have / s.need} color=${done ? 'var(--green)' : 'var(--warn)'}/></button>`; })}
        ${w.claimed ? html`<p class="small">Done for this week. New ones in ${left(w.endsAt)}.</p>` : html`<${Push} look="fame" disabled=${!all} text=${all ? `Take ${w.credits} credits` : `${w.credits} credits when all are done`} onClick=${() => take('week')}/>`}<//>
      <${Section} text="Firsts"/>${c.steps.map((s) => { const [name, g, to] = stepOf(s.id), done = s.have >= s.need; return html`<div class="row press" key=${s.id} onClick=${(e) => !done && !e.target.closest('button') && session.open(to)}><span class=${cx('spot small-spot', s.claimed && 'was')}><${Icon} g=${s.claimed ? 'Check' : g} size=${19} color=${s.claimed ? 'var(--green)' : 'var(--warn)'}/></span><span class="grow"><span class=${cx('title', s.claimed && 'dim')}>${name}</span>${s.need > 1 && !done && html`<span class="small">${s.have} of ${s.need}</span>`}</span>
        ${s.claimed ? html`<span class="small">+${s.credits}</span>` : done ? html`<${Push} small look="fame" text=${`Take ${s.credits}`} onClick=${() => take(s.id)}/>` : html`<span class="title gold">+${s.credits}</span><${Icon} g="Right" size=${18} color="var(--dim)"/>`}</div>`; })}
      <${ReferralPanel} onPaid=${() => { load.again(); session.refreshMe(); }}/><${Section} text="Bring someone"/><${Panel}><p class="dim">Invite an artist. When they post their first song, you get ${c.friends.credits} credits.</p>${c.friends.posted > 0 && html`<p class="small">${count(c.friends.posted, 'friend')} so far.</p>`}<${Push} text="Make an invite" icon="Follow" onClick=${() => act(async () => { const r = await api.post('/v1/invites', {}); invite(r.code); })}/><//>`;
  }}<//><//><//>`;
}
function ReferralPanel({ onPaid }) {
  const load = useLoad('referrals', () => api.get('/v1/career/referrals'));
  const [busy, setBusy] = useState(false);
  const run = (action) => act(async () => {
    if (busy) return;
    setBusy(true);
    try { await action(); } finally { setBusy(false); await load.again(); }
  });
  const r = load.value;
  if (!r) return null;
  return html`<${Section} text="Referrals"/><${Panel}>
    <p class="small">${r.joined} joined · ${r.paid} rewarded · ${count(r.earned, 'credit')} earned</p>
    <p class="small">${r.rewards ? 'Rewards require verified accounts and qualifying published songs.' : 'Referral rewards are paused.'}</p>
    ${r.code ? html`<p>${r.code}</p><${TextAction} text="Copy referral code" onClick=${() => act(() => copy(r.code))}/><${TextAction} text="Copy referral link" onClick=${() => act(() => copy(r.link))}/><${Push} text="Share referral" onClick=${() => sendOut(`Join me on Deivox. Referral code: ${r.code}`, r.link)}/>`
      : r.canGenerate ? html`<${Push} text="Make referral code" disabled=${busy} onClick=${() => run(() => api.post('/v1/career/referrals', {}))}/>`
      : html`<p class="small">Code creation is unavailable. When enabled, it requires a linked, verified Google account.</p>`}
    ${r.claimable.map((id, i) => html`<${TextAction} key=${id} text=${`Claim referral reward ${i + 1}`} onClick=${() => run(async () => {
      await api.post(`/v1/career/referrals/${q(id)}/claim`, {}); onPaid();
    })}/>`)}
  <//>`;
}

/** An invite as a link that fills the code in by itself. */
export const invite = (code, words = 'Join me on Deivox.') => sendOut(`${words} My invite code: ${code}`, `${location.origin}/account?invite=${q(code)}`);
