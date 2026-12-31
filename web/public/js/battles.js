// Where people go up against each other: battles, beats to do it on, the beat
// of the day, contests and the charts.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, usePages, useSettled, api, q, label, ago, left, day, shortDay, count, clock, grouped, tidy, GENRES, beatFacts, saveAs } from './core.js';
import { player, playVerse } from './player.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, More, Tabs, Chips, Empty, Ready, Words, Input, Section, MoreMenu, Cover, Waveform, PlayDisc, act, ask, askLine, changePicture } from './look.js';
import { BattleCard, BattleRow, BeatRow, SongRow, PersonRow, CrewRow, Crowns, BATTLE } from './cards.js';
import { shareInChat, report, addToPlaylist } from './actions.js';
import { Shield } from './tools.js';
import { useComments, Comments, CommentBar } from './feed.js';
import { BeatMusic } from './listen.js';
import { goalOf, goalQuery, says, enter, with_ } from './goals.js';
import { studio } from './door.js';

const BATTLE_TABS = [['live', 'Voting'], ['open', 'Wanted'], ['mine', 'Yours'], ['done', 'Finished'], ['leagues','Leagues'], ['radio','Battle Radio']];
const NONE = { live: ['Nothing to vote on right now', 'Start one and get people picking sides.'], open: ['Nobody is waiting for an answer', 'Put a verse up and let someone step to it.'], mine: ["You haven't battled yet", 'Call someone out from their page, or open one to anyone.'], done: ['No battle is over yet', "They'll be kept here with how they ended."] };
export function BattlesPage({ params }) {
  const [tab, setTab] = useState(+(params.get('tab') || 0));
  if (tab === 4 || tab === 5) return html`<${Page} title="Battles"><${Tabs} options=${BATTLE_TABS.map(t=>t[1])} selected=${tab} onSelect=${setTab} color=${BATTLE}/><${Arena} key=${tab} radio=${tab===5}/><//>`;
  return html`<${Page} title="Battles"  actions=${html`<${IconButton} g="Trophy" label="Charts" onClick=${() => session.open('/charts/battles')}/>`}><${Tabs} options=${BATTLE_TABS.map((t) => t[1])} selected=${tab} onSelect=${setTab} color=${BATTLE}/><${BattleList} key=${tab} kind=${BATTLE_TABS[tab][0]}/>
    <${Push} className="floating" text="Start a battle" icon="Battle" onClick=${() => session.go('/verse?call=')}/><//>`;
}
function BattleList({ kind }) {
  const pages = usePages(`battles-${kind}`, async (next) => { const r = await api.get(`/v1/battles?tab=${kind}${next == null ? '' : `&before=${next}`}`); return [r.battles, r.next]; });
  return html`<${Scroll} className="feed lowroom" again=${pages.again} busy=${pages.busy}><${Ready} load=${pages} big>${(l) => (l.length ? html`${l.map((b) => html`<${BattleCard} key=${b.id} battle=${b}/>`)}<${More} pages=${pages}/>` : html`<${Empty} g="Battle" title=${NONE[kind][0]} body=${NONE[kind][1]}/>`)}<//><//>`;
}
export function BattleScreen({ id }) {
  useSession();
  const load = useLoad(`battle-${id}`, async () => (await api.get(`/v1/battles/${id}`)).battle);
  const talk = useComments(`/v1/battles/${id}/comments`);
  const b = load.value, menu = [];
  if (b?.yourSide && b.status === 'voting') menu.push(['Promote both sides on Battle Radio', () => promote(id)]);
  if (session.me?.team > 0 && ['voting','done'].includes(b?.status)) menu.push(['Pick as Battle of the Week', () => ask('Feature this battle?', 'This replaces the current weekly pick.', 'Feature', () => act(async () => {
    await api.put('/v1/spotlights/' + id, {}); session.say('Featured on Battle Radio');
  }), false)]);
  if (b?.yourSide === 'by' && b.status === 'open') menu.push(['!Take it back', () => ask('Take it back?', 'The battle closes without an answer.', 'Take it back', () => act(async () => { await api.delete(`/v1/battles/${id}`); load.again(); session.say('Closed'); }))]);
  if (b && b.yourSide !== 'by') menu.push(['Report', () => report('battle', id)]);
  return html`<${Page} title="Battle" actions=${b && html`<${Shield} type="battle" id=${id} then=${load.again}/><${IconButton} g="Share" label="Share" onClick=${() => shareInChat(`battle:${id}`)}/><${MoreMenu} items=${menu}/>`}><${Scroll} again=${() => { load.again(); talk.load.again(); }} busy=${load.busy}><${Ready} load=${load} big>${() => html`<${BattleCard} battle=${b} whole/><${Step} b=${b} again=${load.again}/><${Comments} talk=${talk}/>`}<//><//>${b && html`<${CommentBar} talk=${talk} placeholder="Who's got it?"/>`}<//>`;
}
/** What the person looking can do about the battle now. */
function Step({ b, again }) {
  const called = session.isMe(b.calledOut), by = label(b.by?.artist);
  if (b.status === 'open' && (called || (!b.direct && !b.yourSide))) return html`<div class="pad col stepgap"><p class="small">${called ? `${by} is calling you out. You have ${left(b.answerBy)}.` : 'Anyone can step up. First answer is in.'}</p>
    <${Push} look="fame" icon="Mic" text=${called ? 'Answer it' : 'Step up'} onClick=${() => session.go(`/verse?answer=${b.id}&vs=${b.by?.artist?.handle || ''}`)}/>
    ${called && html`<${Push} look="quiet" text="Not this time" onClick=${() => ask('Pass on this one?', `${by} hears that you passed. It doesn't count as a loss.`, 'Pass', () => act(async () => { await api.post(`/v1/battles/${b.id}/decline`); again(); }), false)}/>`}</div>`;
  const said = b.status === 'expired' ? 'Nobody answered in time.' : b.status === 'declined' ? `${label(b.calledOut) || 'They'} passed on this one.` : b.status === 'cancelled' ? 'This one was taken back.' : null;
  if (said) return html`<p class="small pad stepgap">${said}</p>`;
  if (b.status === 'done' && b.yourSide) return html`<p class="title pad stepgap">${b.winner === 'draw' ? 'A draw. Run it back?' : b.winner === b.yourSide ? 'You took it.' : 'They took this one. Run it back?'}</p>`;
  return null;
}

// Beats -----------------------------------------------------------------------

const UseBeat = ({ b, goal }) => (goal ? html`<${Push} text="Use it" small onClick=${() => studio.recordOn(b, goal)}/>` : null);
export function BeatsPage({ params }) {
  const goal = goalOf(params);
  const [shelf, setShelf] = useState(0);
  const [genre, setGenre] = useState(0);
  const [text, setText] = useState('');
  const asked = useSettled(text.trim(), 350);
  const query = [['sort=top', 'sort=new', 'sort=new&saved=1', `sort=new&by=${q(session.me?.handle || '')}`][shelf], genre ? `genre=${GENRES[genre - 1][0]}` : '', asked ? `q=${q(asked)}` : ''].filter(Boolean).join('&');
  const pages = usePages(`beats-${query}`, async (next) => { const r = await api.get(`/v1/beats?${query}&page=${next ?? 0}`); return [r.beats, r.next]; });
  const today = useLoad('beatday', () => api.get('/v1/beatday')).value?.today;
  const open = (b) => with_(`/beat/${b.id}`, goalQuery(goal)), share = () => session.go('/post-beat');
  const none = shelf === 2 ? html`<${Empty} g="Beat" title="Nothing saved" body="Save a beat from its page and it waits for you here."/>` : html`<${Empty} g="Beat" action="Share a beat" onAction=${share} ...${shelf === 3 ? { title: 'None of yours yet', body: 'Share one, and every song made on it carries your name.' } : !genre && !asked ? { title: 'No beats yet', body: 'Share the first one. Whoever records on it credits you.' } : { title: 'Nothing like that yet', body: 'Try another kind, or share one of your own.' }}/>`;
  return html`<${Page} title=${goal ? 'Pick a beat' : 'Beats'} subtitle=${says(goal)} actions=${html`<${Push} text="Share yours" look="quiet" icon="Plus" small className="topright" onClick=${share}/>`}><${Scroll}>
    <div class="filters"><div class="inset"><${Input} value=${text} onInput=${setText} placeholder="Search by name or feel" lead="Search"/></div><${Chips} options=${['Most used', 'New', 'Saved', 'Yours']} selected=${shelf} onSelect=${setShelf}/><${Chips} options=${['Any kind', ...GENRES.map((g) => g[1])]} selected=${genre} onSelect=${setGenre}/></div>
    ${today && !shelf && !genre && !asked && html`<${Section} text="Beat of the day" icon="Calendar" action=${goal ? null : "Today's songs"} onAction=${() => session.open('/beatday')}/><${BeatRow} beat=${today.beat} href=${open(today.beat)} trail=${html`<${UseBeat} b=${today.beat} goal=${goal}/>`}/><${Section} text="All beats"/>`}
    <${Ready} load=${pages}>${(l) => (l.length ? html`${l.map((b) => html`<${BeatRow} key=${b.id} beat=${b} href=${open(b)} trail=${html`<${UseBeat} b=${b} goal=${goal}/>`}/>`)}<${More} pages=${pages}/>` : none)}<//><//><//>`;
}
/** Fetches a protected sound and saves it to the device. */
export const download = (path, name) => act(async () => { const r = await fetch(path); if (!r.ok) throw new Error("Couldn't download it"); saveAs(await r.blob(), name); session.say('Saved to Downloads'); });
export function BeatScreen({ id, params }) {
  useSession(); useStore(player);
  const goal = goalOf(params);
  const load = useLoad(`beat-${id}`, () => api.get(`/v1/beats/${id}`));
  const [saved, setSaved] = useState(null);
  const b = load.value?.beat, menu = [];
  if (b) {
    menu.push(['Send in a chat', () => shareInChat(`beat:${id}`)], ['Save it to Downloads', () => download(b.audio, `${b.title}.opus`)]);
    if (b.yours) menu.push(['!Take it down', () => ask(`Take ${b.title} down?`, 'Nobody can start a new song on it. Songs already made on it stay.', 'Take it down', () => act(async () => { await api.delete(`/v1/beats/${id}`); session.back(); session.say("It's down"); }))]);
    if (!b.yours) menu.push(['Report', () => report('beat', id)]);
  }
  const here = player.current === `beat:${id}`, on = saved ?? b?.youSaved;
  return html`<${Page} title="Beat" actions=${html`<${Shield} type="beat" id=${id} then=${load.again}/><${MoreMenu} items=${menu}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${({ songs }) => html`<div class="hero"><${Cover} big className="beatcover" path=${b.cover} seed=${b.id} peaks=${b.peaks} label=${`Play ${b.title}`} onClick=${() => player.beat(b)}><${PlayDisc} playing=${here && player.playing} size=${72}/><//>
        <div class="herowave"><${Waveform} peaks=${b.peaks} seed=${b.id} played=${here ? player.progress : 0} onSeek=${here ? (f) => player.seek(f * player.durationMs) : null}/></div><h1 class="h1">${b.title}</h1><p class="small">${beatFacts(b)}</p>${b.about && html`<${Words} text=${b.about}/>`}</div>
      <${PersonRow} person=${b.by} about=${`Made it\u00a0 ·\u00a0 ${count(b.uses, 'song')}, ${count(b.saves, 'save')}`}/>
      <div class="line pad beatacts"><${IconButton} g=${on ? 'Check' : 'AddToList'} label=${on ? 'Saved' : 'Save it'} size=${50} back="var(--up)" color=${on ? 'var(--on)' : undefined} onClick=${() => { setSaved(!on); act(async () => { await api.set(`/v1/beats/${id}/save`, !on); session.say(on ? 'Not saved any more' : 'Saved'); }); }}/><${Push} className="grow" icon="Record" text=${goal ? 'Use it' : 'Record on it'} onClick=${() => studio.recordOn(b, goal)}/></div>
      ${!goal && html`<div class="pad col"><${Push} text="Battle someone on it" look="quiet" icon="Battle" onClick=${() => session.go(`/verse?call=&beat=${b.id}`)}/><${Push} text="Start a collab on it" look="quiet" icon="Handshake" onClick=${() => session.go(`/collab/new?beat=${b.id}`)}/></div>`}
      <${BeatMusic} id=${b.id}/>
      <${Section} text="Songs on this beat"/>${songs.length ? songs.map((t) => html`<${SongRow} key=${t.id} track=${t} from=${songs} about=${`${count(t.plays || 0, 'play')}\u00a0 ·\u00a0 ${ago(t.liveAt)}`}/>`) : html`<p class="small pad">Nobody has recorded on it yet.</p>`}<div class="tail"/>`}<//><//><//>`;
}
export function BeatDayScreen() {
  useStore(player);
  const load = useLoad('beatday', () => api.get('/v1/beatday'));
  return html`<${Page} title="Beat of the day"><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${({ today: d, yesterday: y }) => {
    if (!d) return html`<${Empty} g="Calendar" title="No beat today" body="The first beats people share become the beat of the day in turn." action="Share a beat" onAction=${() => session.go('/post-beat')}/>`;
    const b = d.beat;
    return html`<div class="daybeat"><div class="line"><${Cover} className="c116" path=${b.cover} seed=${b.id} peaks=${b.peaks} label=${`Play ${b.title}`} onClick=${() => player.beat(b)}><${PlayDisc} playing=${player.current === `beat:${b.id}` && player.playing} size=${50}/><//><div class="grow"><h2 class="h1">${b.title}</h2><p class="small">${beatFacts(b)}</p><a class="small bright" href=${`/u/${b.by.handle}`}>by ${label(b.by)}</a></div></div>
        <p class="small bright line"><${Icon} g="Clock" size=${16} color="var(--warn)"/>${left(d.endsAt)} left. Top three get ${d.crowns.join(', ')} crowns.</p><${Push} text="Record on it" look="fame" icon="Record" onClick=${() => studio.recordOn(b)}/></div>
      <${Section} text="Today's songs"/>${d.songs.length ? d.songs.map((t, i) => html`<${SongRow} key=${t.id} track=${t} from=${d.songs} rank=${i + 1} about=${`${count(t.likes || 0, 'like')}\u00a0 ·\u00a0 ${count(t.plays || 0, 'play')}`}/>`) : html`<p class="small pad">Nobody yet. First one up leads.</p>`}
      ${y && html`<${Section} text=${`Yesterday, on ${y.beat.title}`}/>${y.songs.length ? y.songs.map((t, i) => html`<${SongRow} key=${t.id} track=${t} from=${y.songs} rank=${i + 1} trail=${i < d.crowns.length && html`<${Crowns} n=${d.crowns[i]}/>`}/>`) : html`<p class="small pad">Nobody recorded on it.</p>`}`}<div class="tail"/>`;
  }}<//><//><//>`;
}

// Contests --------------------------------------------------------------------

const Banner = ({ c }) => html`<div class="cbanner">${c.banner ? html`<img src=${c.banner} alt="" loading="lazy"/>` : html`<${Icon} g="Trophy" size=${54} color="var(--warn)"/>`}</div>`;
export function ContestsPage() {
  useSession();
  const [past, setPast] = useState(false);
  const load = useLoad(`contests-${past}`, async () => (await api.get(`/v1/contests${past ? '?past=1' : ''}`)).contests);
  return html`<${Page} title="Contests" actions=${session.me?.role === 'admin' && html`<${IconButton} g="Plus" label="New contest" onClick=${() => session.open('/new-contest')}/>`}><${Tabs} options=${['Open', 'Finished']} selected=${past ? 1 : 0} onSelect=${(i) => setPast(i === 1)} color="var(--warn)"/>
    <${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => (l.length ? l.map((c) => html`<a class="ccard plain" key=${c.id} href=${`/contest/${c.id}`}><${Banner} c=${c}/><div><h2>${c.title}</h2>${c.prize && html`<p class="title gold line"><${Icon} g="Trophy" size=${15}/>${c.prize}</p>`}<p class="small">${c.open ? `${left(c.endsAt)} left` : c.endsAt < Date.now() ? `Ended ${shortDay(c.endsAt)}` : `Starts ${shortDay(c.startsAt)}`}\u00a0 ·\u00a0 ${count(c.entries, 'entry', 'entries')}</p></div></a>`)
      : html`<${Empty} g="Trophy" title=${past ? 'None finished yet' : 'No contest right now'} body=${past ? 'Winners will be kept here.' : 'The beat of the day pays crowns too.'} action=${past ? null : 'Beat of the day'} onAction=${() => session.open('/beatday')}/>`)}<//><//><//>`;
}
export function ContestScreen({ id }) {
  useSession(); useStore(player);
  const load = useLoad(`contest-${id}`, () => api.get(`/v1/contests/${id}`));
  const c0 = load.value?.contest;
  const menu = c0 && session.me?.role === 'admin' ? [['Change the banner', () => changePicture('banner', async (b) => { await api.picture(`/v1/admin/contests/${id}/banner`, b); load.again(); })], ['!Delete', () => ask(`Delete ${c0.title}?`, 'Songs entered in it stay up.', 'Delete', () => act(async () => { await api.delete(`/v1/admin/contests/${id}`); session.back(); }))]] : [];
  return html`<${Page} title="Contest" actions=${html`<${MoreMenu} items=${menu}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${({ contest: c, entries, yours }) => {
    const beat = { id: '', title: c.beatTitle || 'Contest beat', by: { handle: '', displayName: c.title }, bpm: c.bpm, audio: c.beat }, goal = enter(c.id, c.title), songs = entries.map((e) => e.track).filter(Boolean), crowns = c.crowns || [];
    return html`<${Banner} c=${c}/><div class="pad col cbody"><h1 class="h1">${c.title}</h1>${c.prize && html`<p class="title gold line"><${Icon} g="Trophy" size=${18}/>${c.prize}</p>`}<p class="small">${[c.open ? `${left(c.endsAt)} left` : `Ended ${day(c.endsAt)}`, count(c.entries, 'entry', 'entries'), crowns.length ? `${crowns.join(', ')} crowns for the top ${crowns.length}` : null].filter(Boolean).join('\u00a0 ·\u00a0 ')}</p>${(c.credits || []).some((n) => n > 0) && html`<p class="small line"><${Icon} g="Gem" size=${16} color="var(--warn)"/><span>${c.credits.join(', ')} credits for the first places, ${c.entryCredits} for everyone who was judged</span></p>`}${c.rules && html`<${Words} text=${c.rules}/>`}
        <div class="deskrow"><button type="button" aria-label="Play the beat" class=${cx('beatplay', player.current === 'beat:' && 'on')} onClick=${() => player.beat(beat)}><${Icon} g=${player.current === 'beat:' && player.playing ? 'Pause' : 'Play'} size=${20}/></button><span class="grow"><span class="title cut">${beat.title}</span><span class="small">${c.bpm ? `${tidy(c.bpm)} BPM` : 'The beat for this one'}</span></span><${IconButton} g="Download" label="Save the beat" color="var(--dim)" onClick=${() => download(c.beat, `${beat.title}${c.bpm ? ` ${Math.round(c.bpm)}bpm` : ''}.opus`)}/></div>
        ${c.open && !yours ? html`<${Push} text="Record on it" look="fame" icon="Record" onClick=${() => studio.recordOn(beat, goal)}/><${Push} text="Enter a finished song" look="quiet" onClick=${() => session.go(`/post?${goalQuery(goal)}`)}/>` : yours ? html`<${Push} text="See your entry" look="quiet" onClick=${() => session.open(`/track/${yours}`)}/>` : null}</div>
      <${Section} text=${c.open ? 'So far' : 'How it ended'}/>${!songs.length && html`<p class="small pad">${c.open ? 'No entries yet.' : 'Nobody entered.'}</p>`}
      ${entries.filter((e) => e.track).map((e) => html`<${SongRow} key=${e.track.id} track=${e.track} from=${songs} rank=${e.rank} trail=${c.open ? html`<span class="small">${e.judged > 0 ? count(e.judged, 'judge') : 'Not judged yet'}</span>` : e.rank <= crowns.length ? html`<${Crowns} n=${crowns[e.rank - 1]}/>` : html`<b class="num">${(e.rating || 0).toFixed(1)}</b>`}/>`)}<div class="tail"/>`;
  }}<//><//><//>`;
}

// Charts ----------------------------------------------------------------------

const CHARTS = [['songs', 'Songs', "What judges say, and plays. Boosts don't count."], ['artists', 'Artists', 'Your three best songs, the best one counting most.'], ['rookies', 'Rookies', 'Artists in their first 30 days.'], ['beats', 'Beats', 'Songs made on a beat count most, then saves.'], ['battlers', 'Battlers', 'Three points for a win, one for standing up, and a little for every vote.'], ['battles', 'Battles', 'The most votes.'], ['crews', 'Crews', "A crew's five best artists, and three points for each battle won."], ['judges', 'Judges', 'A point for every song judged, and four more when the artist found it helpful.']];
const SPANS = [['now', 'This week'], ['last', 'Last week'], ['all', 'All time']];
export function ChartsPage({ id }) {
  const [kind, setKind] = useState(Math.max(0, CHARTS.findIndex((c) => c[0] === id)));
  const [span, setSpan] = useState(0);
  const [key, , points] = CHARTS[kind];
  const load = useLoad(`top-${key}-${span}`, () => api.get(`/v1/top/${key}?when=${SPANS[span][0]}`));
  const d = load.value;
  return html`<${Page} title="Top charts" className="chartpage"><${Tabs} options=${CHARTS.map((c) => c[1])} selected=${kind} onSelect=${setKind} color="var(--warn)" clear/><${Scroll} again=${load.again} busy=${load.busy}>
    <div class="filters"><${Chips} options=${SPANS.map((s) => s[1])} selected=${span} onSelect=${setSpan}/><p class="small inset">${span === 0 && d?.endsAt > 0 ? `${left(d.endsAt)} to go. ` : ''}${points}</p>${key === 'crews' && html`<div class="pad col"><${Push} text="Start a crew" look="fame" icon="Group" onClick=${() => session.go('/crew-new')}/></div>`}</div>
    <${Ready} load=${load}>${({ entries: l }) => { const songs = l.map((p) => p.track).filter(Boolean); return l.length ? l.map((p) => { const end = html`<${Points} p=${p}/>`; return p.track ? html`<${SongRow} key=${p.rank} track=${p.track} from=${songs} rank=${p.rank} trail=${end}/>` : p.artist ? html`<${PersonRow} key=${p.rank} person=${p.artist} rank=${p.rank} follow=${false} trail=${end}/>` : p.beat ? html`<${BeatRow} key=${p.rank} beat=${p.beat} rank=${p.rank}/>` : p.crew ? html`<${CrewRow} key=${p.rank} crew=${p.crew} rank=${p.rank} trail=${end}/>` : html`<${BattleRow} key=${p.rank} battle=${p.battle} rank=${p.rank} trail=${end}/>`; })
      : html`<${Empty} g="Chart" title="Nobody on it yet" body=${span === 1 ? 'Last week was quiet.' : 'The first one here takes the top.'}/>`; }}<//><div class="tail"/><//><//>`;
}
const Points = ({ p }) => html`<span class="points"><b>${grouped(p.points ?? 0)}</b>${p.move === 'new' ? html`<span class="tiny strong" style="color:var(--on)">new</span>` : p.move == null ? null : p.move === 0 ? html`<span class="tiny">same</span>` : html`<span class="tiny strong line tight" style=${`color:var(--${p.move > 0 ? 'green' : 'red'})`}><${Icon} g=${p.move > 0 ? 'Up' : 'Down'} size=${13}/>${Math.abs(p.move)}</span>`}</span>`;

function promote(id) {
  act(async () => {
    const path = '/v1/battles/' + id + '/promote';
    const offer = await api.get(path);
    askLine('Promote the whole battle', 'Pushes (1–100)', value => {
      const n = Number(value), cost = offer.cost * n;
      if (!Number.isInteger(n) || n < 1 || n > 100) return session.say('Choose 1 to 100 pushes');
      if (cost > offer.credits) return session.say('Not enough credits');
      const share = (100 * (offer.pushes+n) / (offer.total+n)).toFixed(1);
      ask('Spend ' + cost + ' credits?', share + '% estimated share of sponsored slots for both sides until voting closes. One draw every five minutes. Shares can change. No guaranteed plays or extra votes.', 'Promote', () => act(async () => {
        await api.post(path, {with:'credits', cost, pushes:n, request:offer.request});
        session.refreshMe();
        session.say('Battle Radio promotion active');
      }), false);
    }, {start:'1',yes:'Review',about:offer.cost + ' credits per push. Either artist can add to this battle.'});
  });
}

function PitchInbox() {
  const inbox = useLoad('pitch-inbox', () => api.get('/v1/pitches'));
  return html`<${Section} text="Playlist submissions"/><${Ready} load=${inbox}>${data=>data.tracks.map(t=>html`
    <div key=${t.id}><${SongRow} track=${t}/><button onClick=${()=>addToPlaylist(t)}>Add to playlist</button>
    <button onClick=${()=>act(async()=>{ await api.delete('/v1/pitches/'+t.id); inbox.again(); })}>Clear</button></div>`)}<//>`;
}

function Arena({ radio }) {
  const path = radio ? '/v1/battle-radio' : '/v1/leagues';
  const load = useLoad(path,()=>api.get(path));
  useEffect(()=>{ const timer=setInterval(()=>load.again(),300000); return ()=>clearInterval(timer); },[path]);
  const enter = (mode,week,rounds) => act(async()=>{
    await api.post('/v1/leagues/'+mode,{week,rounds});
    load.again();
  });
  return html`<${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load} big>${d=>radio ? html`
    <${Section} text="Battle Radio" action="Beat of the Day" onAction=${()=>session.open('/beatday')}/>
    ${d.battles.length ? html`<${Push} text="Play the lineup" onClick=${()=>playVerse(d.battles[0],'by',d.battles)}/>` : html`<p class="pad">No battles on air yet.</p>`}
    ${d.battles.map(b=>html`<div key=${b.id}>
      ${b.id===d.sponsored && html`<${Section} text="Sponsored matchup"/>`}
      ${b.id===d.spotlight && html`<${Section} text="Battle of the Week"/>`}
      <${BattleCard} battle=${b}/>
      ${b.by?.beat && html`<${TextAction} text=${'Hear the beat · '+b.by.beat.title} onClick=${()=>session.open('/beat/'+b.by.beat.id)}/>`}
    </div>`)}
    ${d.team && html`<${PitchInbox}/>`}` : html`
    <div class="pad col"><p class="title">Next draw · ${new Date(d.next).toLocaleString()}</p>
    <p class="small">Choose one week at a time. No automatic entry. 90 seconds per verse. Five days split evenly across rounds. Both sides unlock together for rebuttals.</p>
    ${d.leagues.map(l=>{
      const m=l.match;
      return html`<section class="panel pad col" key=${l.mode}>
        <h2>${l.mode==='beat'?'On Beat · same beat':'Acapella · voice only'}</h2>
        ${m ? html`<p>This week · @${m.against}</p>
          ${m.links.map(x=>html`<a href=${'/battle/'+x.id}>Listen to round ${x.round}</a>`)}
          ${m.round>m.rounds?'All rounds submitted':m.due<=Date.now()?'Round closed':m.sent?'Waiting for the other verse':html`
            <p>Due ${new Date(m.due).toLocaleString()}</p>
            <${Push} text=${'Record round '+m.round} onClick=${()=>session.open(with_('/verse',goalQuery({kind:'callout',who:m.against,matchup:m.id,round:m.round}),m.beat?'beat='+q(m.beat):''))}/>`}` : l.entered?'No eligible pairing this week. No loss.':null}
        <p class="title">Next week</p>
        ${[1,2,3].map(n=>html`<${Push} look="quiet" text=${(l.checked===n?'Entered · ':'Join · ')+count(n,'round')+' · '+l.counts[n-1]+' signed up'} onClick=${()=>ask('Enter for one week?', 'Pause before the draw to withdraw.', 'Join',()=>enter(l.mode,d.next,n),false)}/>`)}
        ${l.checked>0 && html`<${TextAction} text="Pause next week" onClick=${()=>enter(l.mode,d.next,0)}/>`}
        <p class="title">Standings · ${d.season}</p>
        <p class="small">3 points per win, 1 per draw. At least 3 votes per round. Casual battles do not count.</p>
        ${l.standings.length?l.standings.map(x=>html`<p>#${x.rank} @${x.handle} · ${x.points} pts</p>`):'No ranked results yet'}
        ${l.last.length>0 && html`<details><summary>Previous month</summary>${l.last.map(x=>html`<p>#${x.rank} @${x.handle} · ${x.points} pts</p>`)}</details>`}
      </section>`;
    })}</div>`}<//><//>`;
}
