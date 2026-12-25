// Saying that something went wrong, what Deivox is made of, and what whoever
// runs Deivox needs: reports, contests, news, and who may help.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, api, q, ago, left, day, shortDay, hour, count, compact, copy, keep, device, sendOut, ApiError } from './core.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Input, Labeled, HandleInput, Empty, Ready, Tag, Tabs, Chips, MenuRow, SwitchRow, Section, Panel, Bar, Tile, Tiles, SheetBody, PicturePick, ask, askLine, act, pickFile } from './look.js';
import { SongRow, BATTLE, FEAT } from './cards.js';
import { APP, SOURCE, VERSION } from './version.js';

// Problems --------------------------------------------------------------------

/** What went wrong in here since it was opened, for a report. */
export const noted = [];
const note = (what) => { noted.push(`${hour(Date.now())} ${what}`.slice(0, 600)); if (noted.length > 12) noted.shift(); };
addEventListener('error', (e) => { if (e.message) note(`${e.message} (${(e.filename || '').split('/').pop()}:${e.lineno})`); });
addEventListener('unhandledrejection', (e) => note(String(e.reason?.stack || e.reason).split('\n').slice(0, 3).join(' ')));
const version = () => { const a = navigator.userAgent; const m = /(?:iPhone )?OS (\d+[_.]\d+)/.exec(a) || /Version\/(\d+\.\d+)/.exec(a) || /Chrome\/(\d+)/.exec(a) || /Firefox\/(\d+)/.exec(a); return m ? m[1].replace('_', '.') : ''; };
export const machine = () => `${device()} ${version()}, ${innerWidth}×${innerHeight}`.slice(0, 80);
/** Whatever still waits goes the next time there is a connection. */
export async function sendProblems() {
  for (const r of keep.get('problems', [])) {
    let gone = Date.now() - r.kept > 30 * 86400_000;
    if (!gone) try { await api.post('/v1/problems', r); gone = true; } catch (e) { if (e.status === 400) gone = true; else return; }
    if (gone) keep.set('problems', keep.get('problems', []).filter((x) => x.id !== r.id));
  }
}
/** What the app calls it when it stopped. */
export const faultSaid = (f) => f && (f.kind === 'engine' ? 'The sound engine stopped' : 'Deivox stopped by itself');
export function ProblemPage({ params }) {
  useSession();
  const [{ fault, sound }] = useState(() => session.handed.get(params?.get('with')) || {});
  const [what, setWhat] = useState(''), [along, setAlong] = useState(true), [open, setOpen] = useState(false), [busy, setBusy] = useState(false), [arrived, setArrived] = useState(null);
  const [details] = useState(() => [fault && `${faultSaid(fault)} ${shortDay(fault.at)}, ${hour(fault.at)}\n${fault.details}`, sound, noted.join('\n')].filter(Boolean).join('\n\n'));
  const send = async () => {
    setBusy(true);
    const id = `p_${[...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, '0')).join('')}`;
    keep.set('problems', [...keep.get('problems', []), { id, kind: fault ? 'crash' : 'told', what: what.trim(), details: along ? details : '', app: APP, phone: machine(), kept: Date.now() }]);
    if (fault) keep.set('fault', null);
    await sendProblems();
    setArrived(!keep.get('problems', []).some((x) => x.id === id)); setBusy(false);
  };
  return html`<${Page} title="Report a problem" close>${arrived != null ? html`<${Scroll}>${arrived ? html`<${Empty} g="Check" title="Thank you" body=${session.signedIn ? "Your report arrived. If there's something to ask, you'll get a message in your chats." : 'Your report arrived.'} action="Done" onAction=${session.back}/>` : html`<${Empty} g="Clock" title="It's kept on your phone" body="It couldn't go out right now. It does the next time you open Deivox with a connection." action="Done" onAction=${session.back}/>`}<//>`
    : html`<${Scroll} className="form">${fault && html`<p class="title">${faultSaid(fault)}, ${shortDay(fault.at)}, ${hour(fault.at)}.</p>`}<p>${fault ? 'What were you doing?' : 'What went wrong?'}</p><${Input} value=${what} onInput=${setWhat} placeholder=${fault ? 'If you remember. It helps, but you can leave it empty' : 'What you did, what you expected, and what happened'} max=${2000} lines=${6}/>${!session.signedIn && html`<p class="small">You're not signed in. If you want an answer, say how to reach you.</p>`}
        <div class="group">${details && html`<${SwitchRow} text="Send what Deivox noted" on=${along} about=${fault ? 'Where in the app it stopped' : 'How the sound was set up'} onChange=${setAlong}/>`}<${MenuRow} text=${open ? 'Hide what goes along' : 'See what goes along'} trail=${html`<${Icon} g=${open ? 'Up' : 'Down'} size=${18} color="var(--dim)"/>`} onClick=${() => setOpen(!open)}/>${open && html`<pre class="mono">${`Deivox ${APP}\n${machine()}${along && details ? `\n\n${details}` : ''}`}</pre>`}</div><p class="small">Your songs and recordings are never part of a report.</p><//>
      <div class="bottom"><${Push} text=${busy ? 'One moment' : 'Send'} disabled=${busy || !(what.trim().length >= 3 || (fault && along))} onClick=${send}/></div>`}<//>`;
}

// Credits ---------------------------------------------------------------------

const PAW = 'https://github.com/Dirt-m/paw';
const PARTS = [
  ['TAP-plugins', 'Tom Szilagyi', 'De-Esser and Tube Warmth, changed for Deivox', 'GPL 2.0 or later', 'https://github.com/LMMS/tap-plugins', 'tap-GPL-2.0.txt'],
  ['FluidSynth', 'Peter Hanappe and others', 'Plays the instruments', 'LGPL 2.1 or later', 'https://github.com/FluidSynth/fluidsynth', 'fluidsynth-LGPL-2.1.txt'],
  ['GCE-Math', "Keith O'Hara", 'Used by FluidSynth', 'Apache 2.0', 'https://github.com/kthohr/gcem', 'gcem-Apache-2.0.txt'],
  ['Signalsmith Stretch and Linear', 'Geraint Luff, Signalsmith Audio', 'Transpose and time stretch', 'MIT', 'https://github.com/Signalsmith-Audio/signalsmith-stretch', 'signalsmith-stretch-MIT.txt', 'signalsmith-linear-MIT.txt'],
  ['libebur128', 'Jan Kokemüller', 'Measures loudness for mastering', 'MIT', 'https://github.com/jiixyj/libebur128', 'libebur128.txt'],
  ['LADSPA', 'Richard W.E. Furse, Paul Barton-Davis, Stefan Westerfeld', 'How effects plug in', 'LGPL 2.1 or later', 'https://www.ladspa.org', 'fluidsynth-LGPL-2.1.txt'],
  ['Opus Recorder and libopus', 'Christopher Rudmin, Matt Diamond, Xiph.Org and others', 'Makes songs small enough to send', 'MIT and BSD', 'https://github.com/chris-rudmin/opus-recorder', 'opus-recorder.txt'],
  ['Preact', 'Jason Miller and contributors', 'Draws the screens', 'MIT', 'https://github.com/preactjs/preact', 'preact.txt'],
  ['HTM', 'Jason Miller and contributors', 'Draws the screens', 'Apache 2.0', 'https://github.com/developit/htm', 'htm.txt'],
  ['Kotlin', 'JetBrains and contributors', 'The language and its libraries', 'Apache 2.0', 'https://github.com/JetBrains/kotlin', 'gcem-Apache-2.0.txt'],
  ['Compose Multiplatform and Skiko', 'JetBrains, Google and contributors', 'Draws the studio', 'Apache 2.0', 'https://github.com/JetBrains/compose-multiplatform', 'gcem-Apache-2.0.txt'],
  ['Skia', 'Google and contributors', 'Draws the studio', 'BSD', 'https://skia.org', 'skia.txt'],
  ['VisualOn AAC encoder', 'VisualOn', 'Makes M4A files where the browser can\'t', 'Apache 2.0', 'https://github.com/mstorsjo/vo-aacenc', 'vo-aacenc-Apache-2.0.txt'],
  ['Noto', 'Google and the Noto authors', 'Emoji and other alphabets in the studio', 'SIL Open Font License 1.1', 'https://fonts.google.com/noto', 'noto-OFL-1.1.txt'],
  ['DejaVu', 'The DejaVu authors, Bitstream', 'Signs in the studio', 'Bitstream Vera license', 'https://dejavu-fonts.github.io', 'dejavu.txt'],
  ['Lucide', 'Lucide Icons and contributors', 'The icons', 'ISC', 'https://lucide.dev', 'Lucide-LICENSE.txt'],
  ['Onest', 'The Onest Project Authors', 'The lettering', 'SIL Open Font License 1.1', 'https://github.com/googlefonts/onest', 'onest-OFL-1.1.txt'],
];
const web = (url) => window.open(url, '_blank', 'noopener');
const read = (name, ...files) => session.open(`/license?name=${q(name)}&files=${q(files.join(','))}`);
export function CreditsPage() {
  return html`<${Page} title="Credits and licenses"><${Scroll} className="gaps"><${Panel}><h2 class="h2">Built on PAW</h2><p>Deivox grew out of PAW, a recorder for Android by Dirt-m and the PAW contributors. The recording engine, the timeline, the song files and many of the studio's screens began there. Deivox has been changing and adding to it since December 23, 2026.</p><${TextAction} text="PAW on GitHub" onClick=${() => web(PAW)}/><//>
    <${Panel}><h2 class="h2">Free software</h2><p>Like PAW, Deivox is under the GNU General Public License, version 3. You may use, study, share and change it under that license. It comes with no warranty, as far as the law allows.</p><div class="line"><${TextAction} text="The source of this version" onClick=${() => web(SOURCE)}/><${TextAction} text="The license" onClick=${() => read('GPL 3.0', 'deivox-GPL-3.0.txt')}/></div><//>
    <div><${Section} text="Also in here"/>${PARTS.map(([name, by, what, license, link, ...files]) => html`<div class="row" key=${name}><button type="button" class="grow plainb" onClick=${() => read(name, ...files)}><span class="title">${name}</span><span class="small">${by}</span><span class="small">${what}. ${license}</span></button><${IconButton} g="Link" label=${`${name} on the web`} color="var(--dim)" icon=${18} onClick=${() => web(link)}/></div>`)}</div>
    <p class="small pad">The drum kits, the starter instruments and the rest of the effects were made for Deivox. Version ${VERSION}.</p><//><//>`;
}
export function LicensePage({ params }) {
  const files = (params.get('files') || '').split(',').filter((f) => /^[\w.-]+\.txt$/.test(f)), [parts, set] = useState(null);
  useEffect(() => { act(async () => set((await Promise.all(files.map(async (f) => { const r = await fetch(`/licenses/${f}`); return r.ok ? r.text() : ''; }))).flatMap((t) => t.split(/\r?\n\s*\r?\n/)).filter((p) => p.trim()))); }, []);
  // The files are set for a typewriter's width; here each paragraph finds its own.
  return html`<${Page} title=${params.get('name') || 'The license'}><${Scroll} className="form">${(parts || []).map((p, i) => html`<p class="small" key=${i}>${p.split(/\r?\n/).map((l) => l.trim()).join(' ').trim()}</p>`)}<//><//>`;
}

// For the team ----------------------------------------------------------------

export function ProblemsPage() {
  useSession();
  const [tab, setTab] = useState(0), load = useLoad(`problems-${tab}`, async () => (await api.get(`/v1/admin/problems${tab ? '?done=1' : ''}`)).problems);
  return html`<${Page} title="Problems"><${Tabs} options=${['Open', 'Done']} selected=${tab} onSelect=${setTab}/><${Scroll} className="gaps"><${Ready} load=${load}>${(l) => (l.length ? l.map((p) => html`<${ProblemCard} key=${p.id} p=${p} tab=${tab} again=${load.again}/>`) : html`<${Empty} g="Check" title=${tab === 0 ? 'Nothing is waiting' : 'Nothing yet'} body=${tab === 0 ? 'When someone reports a problem, it shows up here.' : "Problems you're done with stay here for 30 days."}/>`)}<//><//><//>`;
}
function ProblemCard({ p, tab, again }) {
  const [all, setAll] = useState(false), crash = p.kind === 'crash';
  const whole = [`${p.app} on ${p.phone}, ${day(p.at)}, ${hour(p.at)}`, p.what, p.details].filter((x) => x?.trim()).join('\n\n');
  return html`<${Panel}><div class="line"><${Tag} text=${crash ? 'Stopped' : 'Told'} color=${crash ? 'var(--warn)' : 'var(--on)'}/><span class="grow">${p.by ? html`<a class="small accent" href=${`/u/${p.by}`}>@${p.by}</a>` : html`<span class="small">Not signed in</span>`}</span><span class="small">${ago(p.at)}</span></div>${p.what?.trim() && html`<p class="pre">${p.what}</p>`}<p class="small">${p.app}, ${p.phone}</p>${p.details?.trim() && html`<pre class=${cx('mono press', !all && 'four')} onClick=${() => setAll(!all)}>${p.details}</pre>`}
    <div class="line"><${TextAction} text="Copy it all" onClick=${() => { copy(whole); session.say('Copied'); }}/>${p.by && !session.isMe({ handle: p.by }) && html`<${TextAction} text="Write back" onClick=${() => session.open(`/chat/${p.by}`)}/>`}<span class="grow"/><${TextAction} text=${tab === 0 ? 'Done' : 'Open again'} color=${tab === 0 ? 'var(--green)' : 'var(--accent)'} onClick=${() => act(async () => { await api.set(`/v1/admin/problems/${p.id}/done`, tab === 0); again(); })}/></div><//>`;
}
/** Tells everyone's app that there is a newer one, and where. */
export function NewReleasePage() {
  const [f, set] = useState({ name: '', code: '', notes: '', url: '' }), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  return html`<${Page} title="Tell people of a version" close><${Scroll} className="form"><p class="small">Everyone with an older version gets a note over the feed that leads to the link.</p><div class="two21"><${Labeled} label="Version" value=${f.name} onInput=${on('name')} max=${40}/><${Labeled} label="Number" value=${f.code} onInput=${(x) => on('code')(x.replace(/\D/g, ''))} max=${9} mode="numeric"/></div><${Labeled} label="What's new" value=${f.notes} onInput=${on('notes')} placeholder="One or two lines" max=${200} lines=${3}/><${Labeled} label="Where to get it" value=${f.url} onInput=${(x) => on('url')(x.trim())} placeholder="https://" max=${300} mode="url" hint="The page or the file people download it from. Open it yourself first"/><//>
    <div class="bottom"><${Push} text="Tell everyone" disabled=${!f.name.trim() || !(+f.code > 0) || !/^https:\/\/.{4,}/.test(f.url)} onClick=${() => session.guarded(async () => { await api.post('/v1/admin/releases', { code: +f.code, name: f.name.trim(), notes: f.notes.trim(), url: f.url }); session.back(); session.say('People with an older version will see it'); })}/></div><//>`;
}
export function TeamPage() {
  useSession();
  const load = useLoad('team', () => api.get('/v1/admin/stats')), waiting = (n) => (n > 0 ? `${n} waiting` : 'None');
  return html`<${Page} title="Run Deivox"><${Scroll}><${Ready} load=${load}>${(s) => { const r = s.ready || {}, used = s.bytes || 0, most = Math.max(1, s.bytesMax || 0); return html`<div class="gapy"><${Panel}><p class="title">${r.ready ? 'Ready to open' : 'Before anyone can join freely'}</p><${Done} done=${r.contact} text="An address for takedown requests" about="An email for anyone whose work was used without asking. It is set on the server"/><${Done} done=${r.ownerPassword} text="Your own password" about="So losing this phone doesn't lose Deivox" onClick=${() => session.open('/password')}/><${Done} done=${r.ownerTwoStep} text="Two-step sign-in on your account" onClick=${() => session.open('/two-step')}/><p class="small">Joining: ${s.signups ? 'open to anyone' : 'by invite only'}.  Payments: ${s.payments ? 'on' : 'off'}.</p><//></div>
    <${Section} text="Right now"/><${Tiles}><${Tile} value=${compact(s.users)} label="people" icon="Person" color="var(--accent)"/><${Tile} value=${compact(s.week)} label="this week" icon="Eye" color="var(--on)"/><${Tile} value=${compact(s.songs)} label="songs" icon="Music" color="var(--warn)"/><${Tile} value=${compact(s.beats)} label="beats" icon="Beat" color="var(--on)"/><${Tile} value=${compact(s.battles)} label="battles" icon="Battle" color=${BATTLE}/><${Tile} value=${compact(s.crews)} label="crews" icon="Group" color=${FEAT}/><//>
    <div class="gapy"><${Panel}><p class="line"><span class="title grow">Storage</span><span class="small">${(used / 1e9).toFixed(2)} of ${(most / 1e9).toFixed(0)} GB</span></p><${Bar} value=${used / most} color=${used > most * 0.85 ? 'var(--red)' : 'var(--on)'} height=${7}/><p class="small">${count(s.files, 'file')}${s.uploading > 0 ? `, ${s.uploading} going up` : ''}</p><//></div>
    <${Section} text="Do"/><${MenuRow} text="Reports" g="Flag" detail=${waiting(s.reports)} arrow href="/reports"/><${MenuRow} text="Problems" g="Info" about="What people say went wrong with the app" detail=${waiting(s.problems)} arrow href="/problems"/><${MenuRow} text="New contest" g="Trophy" arrow href="/new-contest"/><${MenuRow} text="Write news" g="News" arrow href="/new-news"/>
    ${session.me?.owner && html`<${MenuRow} text="Tell people of a new version" g="Download" about="A note over the feed, with the link" arrow href="/new-release"/>`}<${MenuRow} text="Invite people" g="Follow" about="One code for up to 25 people" onClick=${() => act(async () => { const c = (await api.post('/v1/invites', { uses: 25 })).code; sendOut(`Join me on Deivox. Invite code: ${c}`); })}/><${MenuRow} text="Let someone help" g="Shield" about="As an admin or a reviewer" onClick=${roles}/>
    <${MenuRow} text="Help someone back in" g="Key" about="Makes a reset code that works for a day" onClick=${() => askLine('Reset code', '@handle', (who) => session.guarded(async () => { const c = await api.post('/v1/admin/password-reset', { handle: who.replace(/^@/, '').toLowerCase() }); session.show(() => html`<${SheetBody} title=${`Reset code for @${c.handle}`} about="Works once, for a day."><div class="pad col"><b class="h1">${c.code}</b><${Push} text="Copy it" look="quiet" onClick=${() => { copy(c.code); session.say('Copied'); }}/></div><//>`); }), { yes: 'Make it', max: 21, about: "Be sure it's really them. Whoever has this code can take the account." })}/><div class="tail"/>`; }}<//><//><//>`;
}
const Done = ({ done, text, about, onClick }) => html`<button type="button" class="line plainb ticked" disabled=${done || !onClick} onClick=${onClick}><${Icon} g=${done ? 'Check' : 'Clock'} size=${19} color=${done ? 'var(--green)' : 'var(--warn)'}/><span><span class=${done ? 'dim' : ''}>${text}</span>${about && !done && html`<span class="tiny">${about}</span>`}</span></button>`;
const roles = () => session.show(({ close }) => {
  const [who, setWho] = useState(''), [role, setRole] = useState(0), all = ['reviewer', 'admin', 'user'];
  return html`<${SheetBody} title="Let someone help" about="Reviewers write the reviews people order. Admins handle reports, contests and news. Only the owner makes admins."><div class="pad col"><${HandleInput} value=${who} onInput=${setWho}/><${Chips} inset=${false} options=${['Reviewer', 'Admin', 'Neither']} selected=${role} onSelect=${setRole}/><${Push} text="Save" disabled=${who.trim().length <= 2} onClick=${() => { close(); session.guarded(async () => { await api.post('/v1/admin/roles', { handle: who.trim().replace(/^@/, '').toLowerCase(), role: all[role] }); session.say('Done'); }); }}/></div><//>`;
});
const KIND = { track: 'Song', room_message: 'Message', message: 'Message', user: 'Person' };
export function ReportsPage() {
  const load = useLoad('reports', async () => (await api.get('/v1/admin/reports')).items);
  const go = (x, action, done) => session.guarded(async () => { await api.post('/v1/admin/actions', { action, targetType: x.targetType, targetId: x.targetId }); load.again(); session.say(done); });
  return html`<${Page} title="Reports"><${Scroll} className="gaps"><${Ready} load=${load}>${(l) => (l.length ? l.map((x) => { const hidden = x.status === 'hidden'; return html`<${Panel} key=${x.targetType + x.targetId}><div class="line"><${Tag} text=${KIND[x.targetType] || x.targetType[0].toUpperCase() + x.targetType.slice(1)} color="var(--on)"/><span class="small grow">${count(x.reports, 'report')}: ${(x.reasons || []).map((r) => r.replace('_', ' ')).join(', ')}</span>${hidden && html`<${Tag} text="Hidden" color="var(--warn)"/>`}</div>
      <p class="six">${x.preview?.trim() || 'No text'}</p>${x.note?.trim() && html`<p class="small">"${x.note}"</p>`}${x.ownerHandle && html`<a class="small accent" href=${`/u/${x.ownerHandle}`}>by @${x.ownerHandle}</a>`}
      <div class="pair"><${Push} text=${hidden ? 'Put it back' : "It's fine"} look="quiet" onClick=${() => go(x, hidden && x.targetType !== 'user' && x.targetType !== 'battle' ? 'restore' : 'dismiss', 'Closed')}/>${x.targetType !== 'user' && html`<${Push} text="Take it down" look="danger" onClick=${() => go(x, 'remove', "It's down")}/>`}</div>
      <div class="line">${['track', 'battle', 'playlist', 'crew', 'room', 'beat'].includes(x.targetType) && html`<${TextAction} text="Look at it" onClick=${() => session.follow_(`${x.targetType}:${x.targetId}`)}/>`}<span class="grow"/><${TextAction} text=${`Ban @${x.ownerHandle}`} color="#FF8A8F" onClick=${() => ask(`Ban @${x.ownerHandle}?`, "They're signed out everywhere and can't come back until you lift it.", 'Ban them', () => go(x, 'ban', 'Banned'))}/></div><//>`; })
    : html`<${Empty} g="Check" title="All clear" body="Nothing is waiting to be looked at."/>`)}<//><//><//>`;
}
export function NewContestPage() {
  const [f, set] = useState({ title: '', rules: '', prize: '', credits: '100, 60, 30', beatTitle: '', bpm: '', days: 1, cleared: false }), [beat, setBeat] = useState(null), [busy, setBusy] = useState(false), on = (k) => (v) => set((o) => ({ ...o, [k]: v })), lengths = [3, 7, 14, 30];
  const pick = async () => { const s = await pickFile(SOUNDS); if (!s) return; setBeat(s); set((o) => ({ ...o, beatTitle: o.beatTitle.trim() ? o.beatTitle : titleOf(s.name), bpm: o.bpm || (/(\d{2,3})[ _-]?bpm/i.exec(s.name) || [0, ''])[1] })); };
  const go = async () => {
    setBusy(true);
    await session.guarded(async () => {
      const { make } = await import('./encode.js'), at = Date.now(), made = await make(beat, false).catch(() => { throw new ApiError(-1, 'bad_audio', "Couldn't read that beat"); });
      const { id } = await api.post('/v1/admin/contests', { title: f.title.trim(), rules: f.rules.trim(), prize: f.prize.trim(), credits: f.credits.match(/\d+/g)?.map((n) => +n.slice(0, 5)), startsAt: at, endsAt: at + lengths[f.days] * 86400_000, beatTitle: f.beatTitle.trim(), bpm: +f.bpm || null, beatCleared: true });
      await api.upload(`/v1/admin/contests/${id}/beat`, made.song, 'audio/ogg');
      session.swap(`/contest/${id}`); session.say("It's open");
    });
    setBusy(false);
  };
  return html`<${Page} title="New contest" close><${Scroll} className="form"><${Labeled} label="Name" value=${f.title} onInput=${on('title')} max=${80} capitals/><${Labeled} label="Prize" value=${f.prize} onInput=${on('prize')} placeholder="Crowns for the top three come on their own" max=${200}/><${Labeled} label="Credits for the first three" value=${f.credits} onInput=${on('credits')} max=${20} hint="The most first. Everyone who was judged gets a few as well"/><${Labeled} label="Rules" value=${f.rules} onInput=${on('rules')} max=${2000} lines=${4}/>
      <div class="labeled"><span class="small strong">How long</span><${Chips} inset=${false} options=${lengths.map((n) => `${n} days`)} selected=${f.days} onSelect=${on('days')}/></div><button type="button" class="deskrow" onClick=${pick}><${Icon} g="Beat" color="var(--on)"/><span class="title grow cut">${beat?.name || 'Pick the beat'}</span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>
      <div class="two21"><${Labeled} label="Beat's name" value=${f.beatTitle} onInput=${on('beatTitle')} max=${80}/><${Labeled} label="BPM" value=${f.bpm} onInput=${(x) => on('bpm')(x.replace(/\D/g, ''))} max=${3} mode="numeric"/></div><${SwitchRow} bare text="The producer allows this" on=${f.cleared} about="Everyone who enters records on it" onChange=${on('cleared')}/><//>
    <div class="bottom"><${Push} text=${busy ? 'One moment' : 'Open it'} disabled=${busy || f.title.trim().length < 3 || !beat || !f.cleared} onClick=${go}/></div><//>`;
}
export const SOUNDS = 'audio/*,.wav,.mp3,.m4a,.flac,.ogg,.opus,.aac';
/** "My_Song (final).wav" as a title. */
export const titleOf = (file) => file.replace(/\.[^.]*$/, '').replace(/_/g, ' ').trim().slice(0, 80);
export function NewNewsPage() {
  const [f, set] = useState({ title: '', body: '', target: '', pinned: false }), [picture, setPicture] = useState(null), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  return html`<${Page} title="Write news" close><${Scroll} className="form"><${PicturePick} frame="banner" picked=${picture} onPick=${setPicture}/><${Labeled} label="Headline" value=${f.title} onInput=${on('title')} max=${80} capitals/><${Labeled} label="Text" value=${f.body} onInput=${on('body')} max=${2000} lines=${5}/><${Labeled} label="Leads to" value=${f.target} onInput=${on('target')} placeholder="contest:c_…, battle:w_…, top, clash, beatday, judge" max=${60} hint="Leave it empty if it's only to read"/><${SwitchRow} bare text="Keep it at the top of the feed" on=${f.pinned} about="Until people close it" onChange=${on('pinned')}/><//>
    <div class="bottom"><${Push} text="Put it out" disabled=${f.title.trim().length < 2} onClick=${() => act(async () => { const { id } = await api.post('/v1/admin/news', { title: f.title.trim(), body: f.body.trim(), target: f.target.trim(), pinned: f.pinned }); if (picture) await api.picture(`/v1/admin/news/${id}/picture`, picture); session.back(); session.say("It's out"); })}/></div><//>`;
}
/** Reviews that were ordered, for the people who write them. */
export function ReviewQueuePage() {
  const load = useLoad('reviews', async () => (await api.get('/v1/reviews/queue')).reviews);
  return html`<${Page} title="Reviews to write"><${Scroll} className="gaps"><${Ready} load=${load}>${(l) => (l.length ? l.map((o) => html`<${ReviewCard} key=${o.id} o=${o} again=${load.again}/>`) : html`<${Empty} g="Edit" title="Nothing to write" body="Ordered reviews show up here."/>`)}<//><//><//>`;
}
function ReviewCard({ o, again }) {
  const [text, set] = useState('');
  return html`<${Panel}><${SongRow} track=${{ id: o.trackId, title: o.title, artist: { handle: '' }, audio: o.audio }} about=${`Due in ${left(o.dueAt)}`}/><${Input} className="onraised" value=${text} onInput=${set} placeholder="At least 200 characters: what works, what doesn't, what to try" max=${5000} lines=${5}/><${Push} text="Send it" disabled=${text.trim().length < 200} onClick=${() => act(async () => { await api.post(`/v1/reviews/${o.id}`, { body: text.trim() }); again(); session.say('Sent'); })}/><//>`;
}
