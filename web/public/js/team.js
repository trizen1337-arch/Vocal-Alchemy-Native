// Saying that something went wrong, what Deivox is made of, and what whoever
// runs Deivox needs: reports, contests, news, and who may help.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, usePages, api, q, ago, left, day, shortDay, hour, count, compact, copy, keep, device, sendOut, ApiError } from './core.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, More, Input, Labeled, HandleInput, askWho, Empty, Ready, Tag, Tabs, Chips, MenuRow, SwitchRow, Section, Panel, Bar, Tile, Tiles, SheetBody, PicturePick, ask, act, pickFile } from './look.js';
import { SongRow, PersonRow, BATTLE, FEAT } from './cards.js';
import { teamTools, why, thing, reasonWords, DeedLine, roleChoice, resetCode } from './tools.js';
import { dollars } from './shop.js';
import { APP, SOURCE, VERSION } from './version.js';
import { postLog } from './uploads.js';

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
/** Written down and sent, now or as soon as there is a connection. Gives back its id. */
export async function keepProblem({ kind = 'told', what, details = '' }) {
  const id = `p_${[...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, '0')).join('')}`;
  keep.set('problems', [...keep.get('problems', []), { id, kind, what: what.trim(), details, app: APP, phone: machine(), kept: Date.now() }]);
  await sendProblems();
  return id;
}
/** What the app calls it when it stopped. */
export const faultSaid = (f) => f && (f.kind === 'engine' ? 'The sound engine stopped' : 'Deivox stopped by itself');
export function ProblemPage({ params }) {
  useSession();
  const [{ fault, sound }] = useState(() => session.handed.get(params?.get('with')) || {});
  const [what, setWhat] = useState(''), [along, setAlong] = useState(true), [open, setOpen] = useState(false), [busy, setBusy] = useState(false), [arrived, setArrived] = useState(null);
  const [details] = useState(() => [fault && `${faultSaid(fault)} ${shortDay(fault.at)}, ${hour(fault.at)}\n${fault.details}`, sound, noted.join('\n'), postLog().length && `Posting\n${postLog().join('\n')}`].filter(Boolean).join('\n\n'));
  const send = async () => {
    setBusy(true);
    if (fault) keep.set('fault', null);
    const id = await keepProblem({ kind: fault ? 'crash' : 'told', what, details: along ? details : '' });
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
  ['Groove MIDI Dataset', 'Google LLC', 'How six drummers lean on the beat, in the beats Deivox makes', 'CC BY 4.0', 'https://magenta.tensorflow.org/datasets/groove', 'groove-CC-BY-4.0.txt'],
  ['Virtuosity Drums', 'Austin McMahon, Virtuosity Musical Instruments', 'The recorded drums in Dusty breaks, Studio kit, Heavy kit, Night trap, Drill, tight, Dusty room and Slow jam', 'CC0 1.0', 'https://github.com/sfzinstruments/virtuosity_drums', 'virtuosity-drums-CC0-1.0.txt'],
  ['VSCO 2 Community Edition', 'Versilian Studios', 'The recorded piano, strings, fiddle, flute, brass, trumpet and trombone', 'CC0 1.0', 'https://github.com/sgossner/VSCO-2-CE', 'vsco-2-CC0-1.0.txt'],
  ['Versilian Community Sample Library', 'Versilian Studios and contributors', 'The recorded grand piano, FM keys, harp, vibraphone, chimes, thumb piano and ocarina; claps and cymbals in the kits', 'CC0 1.0', 'https://github.com/sgossner/VCSL', 'vsco-2-CC0-1.0.txt'],
  ['jRhodes3d', 'Jeffrey Learman', 'The recorded Rhodes, made shorter', 'CC BY 4.0', 'https://github.com/sfzinstruments/jlearman.jRhodes3d', 'jrhodes3d-CC-BY-4.0.txt'],
  ['Meatbass, Weresax, Emilyguitar, Shinyguitar, Black And Blue Basses', 'Karoryfer Samples', 'The recorded basses, guitars and saxophone', 'CC0 1.0', 'https://github.com/sfzinstruments', 'karoryfer-CC0-1.0.txt'],
  ['CMU Pronouncing Dictionary', 'Carnegie Mellon University', 'How words sound, so Barvis finds the rhymes', 'BSD', 'https://github.com/cmusphinx/cmudict', 'cmudict-BSD.txt'],
  ['wordfreq', 'Robyn Speer', 'Which words are common', 'CC BY-SA 4.0', 'https://github.com/rspeer/wordfreq', 'wordfreq-CC-BY-SA-4.0.txt'],
  ['Whisper', 'OpenAI', 'Writes down the words Barvis hears, on the server', 'MIT', 'https://github.com/openai/whisper', 'whisper-MIT.txt'],
  ['DeepSeek V4.1 Flash', 'DeepSeek', 'Reads the lyrics for Barvis, on the server', 'MIT', 'https://huggingface.co/deepseek-ai/DeepSeek-V4.1-Flash', 'deepseek-MIT.txt'],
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
  const load = useLoad('team', () => api.get('/v1/admin/stats')), waits = (n) => (n > 0 ? `${n} waiting` : 'None'), rank = session.me?.team ?? 1;
  return html`<${Page} title="The team" subtitle=${rank === 3 ? 'You own this place' : rank === 2 ? "You're an admin" : "You're a mod"}><${Scroll}><${Ready} load=${load}>${(s) => { const r = s.ready || {}, used = s.bytes || 0, most = Math.max(1, s.bytesMax || 0); return html`
    <${Section} text="Look after it"/><${MenuRow} text="Reports" g="Flag" detail=${waits(s.reports)} arrow href="/reports"/><${MenuRow} text="Team reviews" g="Edit" about="Artists who paid to be heard, and the shortlist" detail=${waits(s.reviews)} arrow href="/reviews"/>${rank > 1 && html`<${MenuRow} text="Problems" g="Info" about="What people say went wrong with the app" detail=${waits(s.problems)} arrow href="/problems"/>`}<${MenuRow} text="What the team did" g="Clock" arrow href="/team-log"/>
    <${Section} text="Pick what's good"/><${MenuRow} text="Deivox Radio" g="Radio" detail=${count(s.picks ?? 0, 'pick')} arrow href="/radio-picks"/><${MenuRow} text="Featured" g="Award" arrow href="/featured"/><${MenuRow} text="How Barvis hears styles" g="Ear" about="What counts as a mistake in which style" arrow href="/styles"/><${MenuRow} text="Deivox playlists" g="List" detail=${s.shelves > 0 ? `${s.shelves}` : 'None'} arrow href="/playlists"/>
    <p class="small pad">The shield on any song, person, beat or chat has the rest.</p>
    ${rank > 1 && html`<${Section} text="Get things going"/><${MenuRow} text="New contest" g="Trophy" arrow href="/new-contest"/><${MenuRow} text="Write news" g="News" arrow href="/new-news"/>
      <${MenuRow} text="Invite people" g="Follow" about="One code for up to 25 people" onClick=${() => act(async () => { const c = (await api.post('/v1/invites', { uses: 25 })).code; sendOut(`Join me on Deivox. Invite code: ${c}`); })}/>${rank > 2 && html`<${MenuRow} text="Tell people of a new version" g="Download" about="A note over the feed, with the link" arrow href="/new-release"/>`}
      <${Section} text="Run it"/><${MenuRow} text="Who helps" g="Shield" about="Mods, admins and reviewers" arrow href="/helpers"/>
      <${MenuRow} text="Help someone back in" g="Key" about="Makes a reset code that works for a day" onClick=${() => askWho('Whose code?', resetCode, { yes: 'Make it', about: "Be sure it's really them. Whoever has this code can take the account." })}/>
      ${rank > 2 && html`<${MenuRow} text="Money" g="Wallet" about="What came in, and what's missing before anything can be sold" detail=${s.takings && dollars(s.takings.monthCents)} arrow href="/money"/>`}
      ${session.me?.owner && html`<${EnrollmentControls}/>`}<${Section} text="Right now"/><${Tiles}><${Tile} value=${compact(s.users)} label="people" icon="Person" color="var(--accent)"/><${Tile} value=${compact(s.week)} label="this week" icon="Eye" color="var(--on)"/><${Tile} value=${compact(s.members)} label="members" icon="Star" color="var(--warn)"/><${Tile} value=${compact(s.songs)} label="songs" icon="Music" color="var(--warn)"/><${Tile} value=${compact(s.beats)} label="beats" icon="Beat" color="var(--on)"/><${Tile} value=${compact(s.battles)} label="battles" icon="Battle" color=${BATTLE}/><${Tile} value=${compact(s.crews)} label="crews" icon="Group" color=${FEAT}/><//>
      <div class="gapy"><${Panel}><p class="line"><span class="title grow">Storage</span><span class="small">${(used / 1e9).toFixed(2)} of ${(most / 1e9).toFixed(0)} GB</span></p><${Bar} value=${used / most} color=${used > most * 0.85 ? 'var(--red)' : 'var(--on)'} height=${7}/><p class="small">${count(s.files, 'file')}${s.uploading > 0 ? `, ${s.uploading} going up` : ''}</p><//></div>
      <div class="gapy"><${Panel}><p class="title">${r.ready ? 'Ready to open' : 'Before anyone can join freely'}</p><${BeforeOpening} r=${r}/><p class="small">Joining: ${s.signups ? 'open to anyone' : 'by invite only'}.  Selling: ${s.payments ? 'open' : 'closed'}.</p><//></div>`}<div class="tail"/>`; }}<//><//><//>`;
}
function EnrollmentControls() {
  const load = useLoad('owner-enrollment', () => api.get('/v1/admin/enrollment'));
  return html`<${Ready} load=${load}>${(r) => html`<${EnrollmentForm} key=${JSON.stringify(r.enrollment)} initial=${r.enrollment} reload=${load.again}/>`}<//>`;
}
function EnrollmentForm({ initial, reload }) {
  const [p, set] = useState(initial);
  const update = (key, value) => set((old) => ({ ...old, [key]: value }));
  const apply = () => session.guarded(async () => {
    await api.put('/v1/admin/enrollment', p);
    reload();
    session.say('Enrollment settings saved');
  });
  return html`<${Panel}><${Section} text="Enrollment and referrals"/>
    ${[['open', 'Open enrollment'], ['generate', 'Allow referral codes'], ['rewards', 'Enable referral rewards'], ['suspended', 'Emergency suspension']].map(([k, label]) =>
      html`<${SwitchRow} key=${k} text=${label} on=${p[k]} onChange=${(on) => update(k, on)}/>`)}
    <p class="small">Suspension returns registration to invitation-only and pauses referrals. Changes take effect when saved.</p>
    ${[['credits', 'Credits per qualified referral'], ['minDays', 'Minimum account age in days'], ['minSongs', 'Minimum published songs'], ['dailyUserCap', 'Daily credits per referrer'], ['dailyTotalCap', 'Daily credits across Deivox']].map(([k, label]) =>
      html`<${Labeled} key=${k} label=${label} value=${String(p[k])} mode="numeric" onInput=${(v) => update(k, +v.replace(/[^0-9]/g, ''))}/>`)}
    <${Push} text="Save enrollment settings" onClick=${apply}/>
  <//>`;
}
const Done = ({ done, text, about, onClick }) => html`<button type="button" class="line plainb ticked" disabled=${done || !onClick} onClick=${onClick}><${Icon} g=${done ? 'Check' : 'Clock'} size=${19} color=${done ? 'var(--green)' : 'var(--warn)'}/><span><span class=${done ? 'dim' : ''}>${text}</span>${about && !done && html`<span class="tiny">${about}</span>`}</span></button>`;
const BeforeOpening = ({ r }) => html`<${Done} done=${r.contact} text="An address for takedown requests" about="An email for anyone whose work was used without asking. It is set on the server"/><${Done} done=${r.ownerPassword} text="The owner's own password" about="So losing a phone doesn't lose Deivox" onClick=${() => session.open('/password')}/><${Done} done=${r.ownerTwoStep} text="Two-step sign-in on the owner's account" onClick=${() => session.open('/two-step')}/>`;
/** For the owner alone: what came in, and what is still missing before the shop can open. */
export function MoneyPage() {
  const load = useLoad('team', () => api.get('/v1/admin/stats'));
  return html`<${Page} title="Money"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(s) => { const t = s.takings || {}, r = s.shop || {}; return html`<${Panel}><p class="h1 huge">${dollars(t.monthCents || 0)}</p><p class="dim">came in this month, before the payment company's fee</p><p class="small">${dollars(t.totalCents || 0)} in all, from ${count(t.sales || 0, 'sale')}. ${count(s.members || 0, 'member')} now.</p><//>
    <${Panel}><p class="title">${s.payments ? 'The shop is open' : r.test ? 'The shop is open to you alone, with test money' : 'Before the shop can open'}</p><${BeforeOpening} r=${r}/><${Done} done=${r.seller} text="Who sells" about="Your name or your company's, as it stands on the terms page. It is set on the server"/><${Done} done=${r.site} text="The website's address" about="Where people come back to after paying. It is set on the server"/>
      <${Done} done=${r.keys} text="The payment company's keys" about="You put them in yourself. They never go through a chat"/><${Done} done=${r.on} text="The switch" about="The last thing to turn on"/><//><p class="small pad">Everything is sold on the website and nothing in the app, so Google's rules for apps aren't touched.</p>`; }}<//><//><//>`;
}
/** Everyone who helps, and what they are. */
export function HelpersPage() {
  useSession();
  const load = useLoad('helpers', async () => (await api.get('/v1/admin/team')).people), add = () => roleChoice('', 'user', load.again), ROLE = { owner: 'Owner', admin: 'Admin', mod: 'Mod' };
  return html`<${Page} title="Who helps" actions=${html`<${IconButton} g="Plus" label="Add someone" onClick=${add}/>`}><${Scroll}><${Ready} load=${load}>${(l) => html`${l.map((h) => { const role = ROLE[h.role] || 'Reviewer'; return html`<${PersonRow} key=${h.handle} person=${h} follow=${false} about=${h.did > 0 ? `${role}, ${count(h.did, 'thing')} done in 30 days` : role} trail=${h.role !== 'owner' && !session.isMe(h) && (h.role !== 'admin' || session.me?.owner) && html`<${TextAction} text="Change" onClick=${() => roleChoice(`@${h.handle}`, h.role, load.again)}/>`}/>`; })}
    ${l.length < 2 && html`<${Empty} g="Shield" title="Just you so far" body="A mod can pick songs and keep things clean, and everything a mod does can be undone." action="Add someone" onAction=${add}/>`}`}<//><//><//>`;
}
/** Everything the team did, newest first. */
export function TeamLogPage() {
  const pages = usePages('team-log', async (next) => { const r = await api.get(`/v1/admin/log${next == null ? '' : `?before=${next}`}`); return [r.items, r.next]; });
  const sheet = (d) => ['track', 'beat', 'battle', 'playlist', 'crew', 'room', 'user', 'comment', 'room_message'].includes(d.type) && (() => teamTools(d.type, d.targetId, pages.again));
  return html`<${Page} title="What the team did"><${Scroll} again=${pages.again} busy=${pages.busy}><${Ready} load=${pages}>${(l) => (l.length ? html`${l.map((d) => html`<${DeedLine} key=${d.id} d=${d} onClick=${sheet(d) || undefined}/>`)}<${More} pages=${pages}/>` : html`<${Empty} g="Clock" title="Nothing yet" body="Everything a mod or an admin does is written down here, with who and why."/>`)}<//><//><//>`;
}
export function ReportsPage() {
  const load = useLoad('reports', async () => (await api.get('/v1/admin/reports')).items);
  const go = (x, action, done, more) => session.guarded(async () => { await api.post('/v1/admin/actions', { action, targetType: x.targetType, targetId: x.targetId, ...more }); load.again(); session.refreshMe(); session.say(done); });
  return html`<${Page} title="Reports"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => (l.length ? l.map((x) => { const hidden = x.status === 'hidden', t = thing(x.targetType); return html`<${Panel} key=${x.targetType + x.targetId}><div class="line"><${Tag} text=${x.targetType === 'user' ? 'Person' : t[0].toUpperCase() + t.slice(1)} color="var(--on)"/><span class="small grow">${count(x.reports, 'report')}: ${(x.reasons || []).map(reasonWords).join(', ')}</span>${hidden && html`<${Tag} text="Hidden" color="var(--warn)"/>`}</div>
      <p class="six">${x.preview?.trim() || 'No text'}</p>${x.note?.trim() && html`<p class="small">“${x.note}”</p>`}${x.ownerHandle && html`<a class="small accent" href=${`/u/${x.ownerHandle}`}>by @${x.ownerHandle}</a>`}
      ${x.why ? html`<p class="small gold">${x.why}</p>` : html`<div class="pair"><${Push} text=${hidden ? 'Put it back' : "It's fine"} look="quiet" onClick=${() => go(x, hidden ? 'restore' : 'dismiss', hidden ? "It's back up" : 'Closed')}/>${x.targetType !== 'user' && html`<${Push} text=${hidden ? 'Keep it hidden' : 'Hide it'} look="danger" onClick=${() => why('Why hide it?', 'Hide it', (r) => go(x, 'hide', "It's hidden", r))}/>`}</div>`}
      <div class="line">${['track', 'battle', 'playlist', 'crew', 'room', 'beat'].includes(x.targetType) && html`<${TextAction} text="Look at it" onClick=${() => session.follow_(`${x.targetType}:${x.targetId}`)}/>`}${x.targetType === 'user' && x.ownerHandle && html`<${TextAction} text="Look at them" onClick=${() => session.open(`/u/${x.ownerHandle}`)}/>`}<span class="grow"/><${TextAction} text="Team tools" onClick=${() => teamTools(x.targetType, x.targetId, load.again)}/></div><//>`; })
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
