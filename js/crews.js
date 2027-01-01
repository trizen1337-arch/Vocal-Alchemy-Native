// Crews: a page of their own, who is in, what they made, and running one.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useLoad, useSettled, api, q, isPhoto, label, ago, month, count, compact, sendOut } from './core.js';
import { cx, Icon, IconButton, Push, Page, Scroll, Tabs, Chips, Empty, Ready, Words, Input, Labeled, SwitchRow, Section, MoreMenu, Tile, Tiles, Face, Emblem, Name, Tag, act, ask, askLine, changePicture, colorsOf } from './look.js';
import { SongCard, SongRow, BeatRow, PersonRow, CrewRow, BATTLE, FEAT, PHOTO, LILAC } from './cards.js';
import { report } from './actions.js';
import { Shield } from './tools.js';

const GLASS = 'rgba(0,0,0,.45)';
export function CrewsPage() {
  useSession();
  const [text, setText] = useState('');
  const asked = useSettled(text.trim());
  const mine = useLoad('my-crews', async () => (await api.get('/v1/crews')).crews);
  const all = useLoad(`crews-${asked}`, async () => (await api.get(`/v1/crew-list?q=${q(asked)}`)).crews);
  return html`<${Page} title="Crews" actions=${html`<${IconButton} g="Chart" label="Crew clash" onClick=${() => session.open('/charts/crews')}/>`}><${Scroll} again=${() => { mine.again(); all.again(); }} busy=${all.busy}>
    <div class="pair pad"><${Push} text="Start a crew" icon="Plus" onClick=${() => session.open('/crew-new')}/><${Push} text="I have a code" look="quiet" icon="Key" onClick=${() => askLine('Join with a code', "The crew's code", (code) => act(async () => { const c = (await api.post('/v1/crews/join', { code })).crew; session.open(`/crew/${c.slug}`); session.say("You're in"); }), { yes: 'Join', max: 16 })}/></div>
    ${mine.value?.length > 0 && !asked && html`<${Section} text="Yours"/>${mine.value.map((c) => html`<${CrewRow} key=${c.slug} crew=${c} trail=${c.role !== 'member' && html`<${Tag} text=${c.role === 'owner' ? 'Yours' : 'You run it'} color="var(--warn)"/>`}/>`)}`}
    <${Section} text="Find one"/><div class="inset"><${Input} value=${text} onInput=${setText} placeholder="Search crews" lead="Search"/></div>
    <${Ready} load=${all}>${(l) => (l.length ? l.map((c) => html`<${CrewRow} key=${c.slug} crew=${c}/>`) : html`<${Empty} g="Group" title=${asked ? 'No crew like that' : 'No crews yet'} body="Start one. It gets a page and a chat of its own."/>`)}<//><//><//>`;
}
export function CrewPage({ id }) {
  useSession();
  const load = useLoad(`crew-${id}`, () => api.get(`/v1/crews/${q(id)}`));
  const [tab, setTab] = useState(0);
  if (!load.value) return html`<${Page} title="Crew"><${Scroll}><${Ready} load=${load} big>${() => null}<//><//><//>`;
  const { crew: c, tracks = [], beats = [] } = load.value, path = `/v1/crews/${q(id)}`, runs = c.yourRole === 'owner' || c.yourRole === 'mod', again = load.again;
  const menu = [];
  if (runs) {
    menu.push(['Edit', () => session.open(`/crew-edit/${id}`)], ['Change the picture', () => changePicture('face', async (b) => { await api.picture(`${path}/picture`, b); again(); })], ['Change the banner', () => changePicture('banner', async (b) => { await api.picture(`${path}/banner`, b); again(); })]);
    if (c.inviteCode) menu.push(['Invite with a code', () => sendOut(`Join ${c.name} on Deivox. The code is ${c.inviteCode}`)]);
    menu.push(["Invite people who aren't on Deivox", () => act(async () => { const r = await api.post(`${path}/invites`, {}); sendOut(`Join Deivox and you're in ${c.name} right away. Invite code: ${r.code}`); })]);
  }
  if (c.youAreMember && c.yourRole !== 'owner') menu.push(['!Leave', () => ask(`Leave ${c.name}?`, 'You can ask to come back later.', 'Leave', () => act(async () => { await api.post(`${path}/leave`); again(); session.say('You left'); }))]);
  if (c.yourRole === 'owner') menu.push(['!Close the crew', () => ask(`Close ${c.name}?`, "Its page and its chat are gone for everyone. This can't be undone.", 'Close it', () => act(async () => { await api.delete(path); session.back(); session.say('Closed'); }))]);
  if (!c.youAreMember && session.signedIn) menu.push(['Report', () => report('crew', c.id)]);
  const [x, y] = colorsOf(c.name), n = c.members.length;
  const join = (note) => act(async () => { load.set(await api.post(`${path}/request`, { note })); session.say(c.joining === 'open' ? "You're in" : "They'll get back to you"); });
  return html`<div class="page"><${Scroll} again=${again} busy=${load.busy}>
    <div class="head crewhead"><div class="banner" style=${`background:linear-gradient(135deg,#${x}99,var(--bg),#${y}66)`}>${c.banner && html`<img src=${c.banner} alt=""/>`}</div><div class="shade"/><div class="headtop"><${IconButton} g="Back" label="Back" back=${GLASS} onClick=${session.back}/><span class="grow"/><${Shield} type="crew" id=${c.id} back=${GLASS}/><${IconButton} g="Chart" label="Crew clash" back=${GLASS} onClick=${() => session.open('/charts/crews')}/><${MoreMenu} items=${menu} back=${GLASS}/></div>
      <div class="headmid"><${Emblem} picture=${c.picture} name=${c.name} size=${98} hiring=${c.hiring}/><div class="grow"><h1 class="h1">${c.name}</h1><div class="crewstats">${[[c.power, 'power'], [n, n === 1 ? 'member' : 'members'], [c.plays, 'plays']].map(([v, name]) => html`<span key=${name}><b>${compact(v)}</b><span class="small">${name}</span></span>`)}</div></div></div></div>
    <${Tiles}><${Tile} value=${c.rank ? `#${c.rank}` : 'None'} label="this week" icon="Chart" color="var(--warn)" onClick=${() => session.open('/charts/crews')}/>${c.hottest && html`<${Tile} value=${label(c.hottest)} label="hottest now" onClick=${() => session.open(`/u/${c.hottest.handle}`)} top=${html`<${Face} person=${c.hottest} size=${26}/>`}/>`}${c.star && html`<${Tile} value=${label(c.star)} label="crew's star" onClick=${() => session.open(`/u/${c.star.handle}`)} top=${html`<${Face} person=${c.star} size=${26}/>`}/>`}
      <${Tile} value=${compact(c.songs)} label="songs" icon="Music" color=${LILAC}/><${Tile} value=${c.battlesWon} label="battles won" icon="Battle" color=${BATTLE}/>${c.clashesWon > 0 && html`<${Tile} value=${c.clashesWon} label="clashes won" icon="Crown" color="var(--warn)"/>`}<${Tile} value=${month(c.since)} label="started" icon="Check" color=${FEAT}/><//>
    <div class="pad col crewdo">${c.youAreMember ? html`<${Push} text="Crew chat" look="fame" icon="Chat" onClick=${() => act(async () => session.open(`/room/${(await api.get(`${path}/room`)).room.id}`))}/>`
      : c.youAsked ? html`<${Push} text="You asked to join" look="quiet" onClick=${() => ask('Take it back?', "They won't see your request any more.", 'Take it back', () => act(async () => { await api.delete(`${path}/request`); again(); }), false)}/>`
      : c.joining === 'open' ? html`<${Push} text="Join" look="fame" icon="Group" onClick=${() => join()}/>` : c.joining === 'ask' ? html`<${Push} text="Ask to join" look="fame" icon="Group" onClick=${() => askLine(`Ask to join ${c.name}`, 'Say who you are and what you bring', join, { yes: 'Send it', max: 200, lines: 3 })}/>` : html`<p class="small mid">This crew lets people in with its code only.</p>`}${c.about && html`<${Words} text=${c.about} className="dim mid"/>`}</div>
    ${runs && c.requests > 0 && html`<${Requests} path=${path} slug=${id} again=${again}/>`}
    <${Tabs} options=${[`Members ${n}/${c.membersMax || 50}`, 'Feed', 'Beats']} selected=${tab} onSelect=${setTab}/>
    ${tab === 0 ? c.members.map((m) => html`<${MemberRow} key=${m.handle} c=${c} m=${m} path=${path} again=${again}/>`)
      : tab === 1 ? html`${c.youAreMember && c.pushAvailable && html`<p class="small pad gapy">The crew can put one song in Hot this week. Press the flame on yours.</p>`}${tracks.length ? tracks.map((t) => (isPhoto(t) ? html`<div class="lowgap" key=${t.id}><${SongCard} track=${t}/></div>` : html`<${SongRow} key=${t.id} track=${t} from=${tracks} about=${`${count(t.plays || 0, 'play')}\u00a0 ·\u00a0 ${ago(t.liveAt)}`} trail=${c.pushAvailable && session.isMe(t.artist) && html`<${IconButton} g="Fire" label="Crew push" color="var(--warn)" onClick=${() => ask(`Use the crew's push on ${t.title}?`, 'It spends a day near the top of Hot. The crew has one a week.', 'Push it', () => act(async () => { await api.post(`${path}/push`, { trackId: t.id }); session.say(`${t.title} is in Hot`); again(); }), false)}/>`}/>`)) : html`<${Empty} g="Music" title="Nothing posted yet" body="Songs by anyone in the crew show up here."/>`}`
      : beats.length ? beats.map((b) => html`<${BeatRow} key=${b.id} beat=${b}/>`) : html`<${Empty} g="Beat" title="No beats yet" body="Beats shared by the crew show up here."/>`}<div class="tail"/><//></div>`;
}
function MemberRow({ c, m, path, again }) {
  useSession();
  const me = session.isMe(m), name = label(m), on = session.following(m), menu = [];
  const set = (body) => act(async () => { await api.post(`${path}/members/${m.handle}`, body); again(); });
  if (c.yourRole === 'owner' || c.yourRole === 'mod') {
    menu.push(['Name tag', () => askLine(`${name}'s name tag`, 'Beat Doctor, Main Man', (title) => set({ title: title || null }), { start: m.title || '', max: 24 })]);
    if (c.yourRole === 'owner' && !me) menu.push([m.role === 'mod' ? 'Only a member again' : 'Let them run it with you', () => set({ role: m.role === 'mod' ? 'member' : 'mod' })], ['Hand the crew over', () => ask(`Hand ${c.name} to ${name}?`, 'They own it from then on. You stay in and help run it.', 'Hand it over', () => set({ role: 'owner' }))]);
    if (!me && m.role !== 'owner' && (c.yourRole === 'owner' || m.role === 'member')) menu.push(['!Take them out', () => ask(`Take ${name} out?`, 'They can ask to come back.', 'Take them out', () => act(async () => { await api.delete(`${path}/members/${m.handle}`); again(); }))]);
  }
  return html`<div class="row member"><${Face} person=${m} size=${48}/><a class="grow plain" href=${`/u/${m.handle}`}><span class="line"><${Name} person=${m}/>${m.title && html`<span class="small strong gold cut">${m.title}</span>`}</span>
      <span class="tiny line facts"><span class="line tight"><${Icon} g=${m.role === 'owner' ? 'Crown' : m.role === 'mod' ? 'Star' : 'Person'} size=${12}/>${m.role === 'owner' ? 'Started it' : m.role === 'mod' ? 'Runs it' : 'Member'}</span><span class="line tight"><${Icon} g="Play" size=${10}/>${compact(m.plays)}</span>${m.city && html`<span class="line tight cut"><${Icon} g="Place" size=${12}/>${m.city}</span>`}</span></a>
    ${!me && session.signedIn && on !== undefined && html`<${IconButton} g=${on ? 'Following' : 'Follow'} label=${on ? 'Following' : 'Follow'} color=${on ? 'var(--on)' : 'var(--dim)'} onClick=${() => session.follow(m, !on)}/>`}<${MoreMenu} items=${menu} g="Dots" color="var(--dim)" size=${40}/></div>`;
}
/** People who asked to join, for whoever runs the crew. */
function Requests({ path, slug, again }) {
  const load = useLoad(`requests-${slug}`, async () => (await api.get(`${path}/requests`)).requests);
  const answer = (r, yes) => act(async () => { await api.post(`${path}/requests/${r.who.handle}`, { yes }); load.again(); again(); });
  return html`<${Section} text="Want to join"/>${(load.value || []).map((r) => html`<${PersonRow} key=${r.who.handle} person=${r.who} follow=${false} wrap about=${r.note || null} trail=${html`<${Push} text="Let in" small onClick=${() => answer(r, true)}/><${IconButton} g="Close" label="No" color="var(--dim)" size=${40} icon=${17} onClick=${() => answer(r, false)}/>`}/>`)}`;
}
const JOINING = [['ask', 'People ask first'], ['open', 'Anyone can join'], ['code', 'Only with the code']];
export const NewCrewPage = () => html`<${CrewForm}/>`;
export function EditCrewPage({ id }) {
  const load = useLoad(`crew-${id}`, () => api.get(`/v1/crews/${q(id)}`));
  return load.value ? html`<${CrewForm} c=${load.value.crew}/>` : html`<${Page} title="Edit crew" close><${Scroll}><${Ready} load=${load}>${() => null}<//><//><//>`;
}
function CrewForm({ c }) {
  const [f, set] = useState({ name: c?.name || '', slug: '', about: c?.about || '', joining: Math.max(0, JOINING.findIndex((j) => j[0] === c?.joining)), hiring: c ? !!c.hiring : true });
  const [busy, setBusy] = useState(false);
  const on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const address = f.slug || f.name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 24);
  const save = async () => {
    setBusy(true);
    await act(async () => {
      const said = { name: f.name.trim(), about: f.about.trim(), joining: JOINING[f.joining][0], hiring: f.hiring };
      if (!c) { const made = (await api.post('/v1/crews', { ...said, slug: address })).crew; session.swap(`/crew/${made.slug}`); session.refreshMe(); } else { await api.patch(`/v1/crews/${c.slug}`, said); session.back(); session.say('Saved'); }
    });
    setBusy(false);
  };
  return html`<${Page} title=${c ? 'Edit crew' : 'Start a crew'} close><${Scroll} className="form"><${Labeled} label="Name" value=${f.name} onInput=${on('name')} placeholder="What are you called?" max=${40} capitals/>
      ${!c && html`<${Labeled} label="Address" value=${f.slug} onInput=${(x) => on('slug')(x.toLowerCase().replace(/[^a-z0-9-]/g, ''))} placeholder=${address || 'crew-name'} max=${24} hint="Small letters, digits and dashes. It can't be changed later"/>`}
      <${Labeled} label="Motto" value=${f.about} onInput=${on('about')} placeholder="What you stand for" max=${300} lines=${2}/><div class="labeled"><span class="small strong">Who gets in</span><${Chips} inset=${false} options=${JOINING.map((j) => j[1])} selected=${f.joining} onSelect=${on('joining')}/></div>
      <${SwitchRow} bare text="Looking for people" on=${f.hiring} about="Puts Hiring on the crew's picture" onChange=${on('hiring')}/>
      ${c?.inviteCode && html`<div class="line"><div class="grow"><p class="small">Code</p><b class="h2 spaced">${c.inviteCode}</b></div><${Push} text="New code" look="quiet" small onClick=${() => act(async () => { await api.patch(`/v1/crews/${c.slug}`, { newCode: true }); session.back(); session.say('The old code stopped working'); })}/></div>`}<//>
    <div class="bottom"><${Push} text=${busy ? 'One moment' : c ? 'Save' : 'Start it'} disabled=${busy || f.name.trim().length < 2 || (!c && address.length < 3)} onClick=${save}/></div><//>`;
}
