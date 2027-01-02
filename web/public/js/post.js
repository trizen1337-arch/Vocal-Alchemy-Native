// Putting things up: a song, a verse for a battle or a contest, a photo, a beat.
import { html, useState, useEffect, useRef } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, api, q, isPhoto, label, ago } from './core.js';
import { player } from './player.js';
import { cx, Icon, Push, TextAction, Page, Scroll, Input, Labeled, HandleInput, Empty, Waiting, SwitchRow, Section, Cover, PicturePick, SheetBody, act, pickFile, pickPicture, shrink, sizeOf, useUrl } from './look.js';
import { SongRow, PHOTO } from './cards.js';
import { GenrePick } from './feed.js';
import { WhoElse, tagged } from './tagging.js';
import { SongKinds, noKinds, musicOf } from './listened.js';
import { goalOf, goalQuery, says, isBattle, with_ } from './goals.js';
import { encoderHere } from './encode.js';
import { uploads } from './uploads.js';
import { studio } from './door.js';
import { useFeatures } from './quiet.js';
import { SOUNDS, titleOf } from './team.js';

export function MixRow({ x, onClick }) {
  return html`<button type="button" class="row" onClick=${onClick}><${Cover} className="c50" seed=${x.song}/><span class="grow"><span class="title cut">${x.song}</span><span class=${cx('small cut', x.goal && 'gold')}>${[ago(x.modified), x.goal ? says(x.goal) : x.beat ? `On ${x.beat.title}` : null].filter(Boolean).join('\u00a0 ·\u00a0 ')}</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>`;
}
/** The mixes on this device, for the page of songs that aren't posted. */
export function MixList() {
  const l = useLoad('mixes', studio.mixes).value;
  if (!l) return html`<${Waiting} rows=${3}/>`;
  return l.length ? html`<p class="small pad gapy">Mixes from your studio. Only you have these.</p>${l.slice(0, 40).map((x) => html`<${MixRow} key=${x.id} x=${x} onClick=${() => session.open(`/post?with=${session.hand(x)}`)}/>`)}`
    : html`<${Empty} g="Mic" title="No mixes yet" body="Export a song in the studio and it waits here until you post it." action="Open the studio" onAction=${() => session.select('studio')}/>`;
}
/** A way to go on, as a card. */
export const Choice = ({ g, title, about, color, onClick }) => html`<button type="button" class="choice" onClick=${onClick}><span class="cspot" style=${`color:${color};background:color-mix(in srgb,${color} 18%,transparent)`}><${Icon} g=${g} size=${23}/></span><span class="grow"><span class="title">${title}</span><span class="small">${about}</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>`;
/** A sound off this device, as the forms want it. */
async function pickSound() {
  const f = await pickFile(SOUNDS);
  if (!f) return null;
  if (f.size > 400 * 1048576) { session.say('That file is over 400 MB'); return null; }
  const key = `f${f.name}${f.size}${f.lastModified}`;
  return { key, name: f.name, song: titleOf(f.name), size: f.size, modified: Date.now(), blob: async () => f };
}
export const mixed = (x) => ({ key: `x${x.id}`, mix: x.id, name: x.name, song: x.song, size: x.size, modified: x.modified, lyrics: x.lyrics, beat: x.beat, goal: x.goal, blob: x.blob });
const FILE_ABOUT = 'MP3, WAV, M4A, FLAC or OGG, from any app';
/** Where the song comes from: the studio's mixes, or any file on the phone. */
export function SongChoices({ onPick }) {
  const mixes = useLoad('mixes', studio.mixes).value;
  return html`<${Choice} g="Upload" title="A file on this phone" about=${FILE_ABOUT} color="var(--accent)" onClick=${async () => { const s = await pickSound(); if (s) onPick(s); }}/><${Section} text="From the studio"/>
    ${!mixes ? html`<${Waiting} rows=${3}/>` : mixes.length ? mixes.slice(0, 40).map((x) => html`<${MixRow} key=${x.id} x=${x} onClick=${() => onPick(mixed(x))}/>`) : html`<p class="small pad gapy">Open a song in the studio and export it. The mix shows up here.</p>`}`;
}
/** Has the song on the form made ready while the rest is filled in, and says how far that is. */
export function useReady(s, preview) {
  useStore(uploads);
  useEffect(() => { encoderHere().catch(() => {}); }, []);
  useEffect(() => { if (!s) return undefined; uploads.prepare(s.key, s.blob, preview); return () => uploads.leave(s.key); }, [s?.key]);
  const now = s && uploads.shrink?.key === s.key ? uploads.shrink : null, mb = (n) => `${(n / 1e6).toFixed(1)} MB`;
  return { bad: !!now?.trouble, text: !s ? '' : now?.trouble || (now?.size != null ? `Ready, ${mb(now.size)} to send` : now ? (now.progress ? `Getting it ready ${Math.floor(now.progress * 100)}%` : now.says) : mb(s.size)) };
}
/** The button that sends a form. It knows whether that is under way. */
export function SendButton({ text, ok, icon, post }) {
  useStore(uploads);
  const [mine, setMine] = useState(null), up = uploads.all.includes(mine) ? mine : null;
  // The server won't have it as it is: this open form is where to change it.
  useEffect(() => { if (up?.refused) { session.say(up.failed); uploads.forget(up); } }, [up?.refused]);
  return html`<${Push} text=${!up ? text : up.failed ? 'Try again' : 'On its way'} icon=${icon} disabled=${!ok || (up && !up.failed)} onClick=${() => { if (player.current?.startsWith('file:')) player.stop(); if (up) uploads.drop(up); setMine(post()); }}/>`;
}
/** What a studio song would be called out here: without the date the studio puts behind it, and nothing where nobody named it. */
export const nameFor = (song) => { const s = song.replace(/ \d{1,2} \p{L}+\.?, \d{2}\.\d{2}( \d+)?$/u, ''); return s === 'Vocal Session' || s === 'Idea' ? '' : s; };
const blank = { title: '', about: '', lyrics: '', ...noKinds, explicit: false, visible: false, credit: '', on: { people: [], guests: [] }, cover: null };
/** Another song under the same post. Only what came with the last one goes with it; what was typed or picked here stays. */
const use = (d, m, was) => ({ ...d, title: !d.title.trim() || (was && d.title === nameFor(was.song)) ? nameFor(m.song) : d.title, lyrics: !d.lyrics.trim() || (was && d.lyrics === (was.lyrics || '')) ? m.lyrics || '' : d.lyrics });
export function PostPage({ params }) {
  useSession();
  const [start] = useState(() => { const h = session.handed.get(params.get('with')); return h?.draft ? h : h ? { m: h.key ? h : mixed(h) } : {}; });
  const [m, setM] = useState(start.m || null), [d, set] = useState(() => start.draft || (start.m ? use(['cypher', 'shared'].includes(start.m.goal?.kind) ? { ...blank, title: (start.m.goal.cypher || start.m.goal.shared).title } : blank, start.m) : blank)), given = goalOf(params), goal = given || m?.goal || null;
  const pick = (x) => { set((o) => use(o, x, m)); setM(x); };
  if (!m) return html`<${Page} title="Post a song" subtitle=${says(given)} close><${Scroll}><div class="gapy"><${SongChoices} onPick=${pick}/></div><//><//>`;
  const change = () => session.show(({ close }) => html`<${SheetBody} title="Pick another song"><div class="sheetlist"><${SongChoices} onPick=${(x) => {
    // The last one may still be playing for a listen.
    if (player.current?.startsWith('file:')) player.stop();
    // A file for a battle is taken to be on the battle's beat, as the first one was.
    pick(isBattle(given) ? { ...x, beat: x.beat || start.m?.beat } : x); close();
  }}/></div><//>`);
  if (goal?.kind === 'verse') return html`<${SendVerse} m=${m} goal=${goal}/>`;
  return html`<${PostForm} d=${d} set=${set} m=${m} goal=${goal} change=${change}/>`;
}
/** A verse for a cypher needs no name and no picture: it's heard, and sent. */
function SendVerse({ m, goal }) {
  useStore(player);
  const ready = useReady(m, false), key = `file:${m.key}`, url = useRef(null), hearing = player.current === key && player.playing;
  useEffect(() => () => { if (url.current) URL.revokeObjectURL(url.current); url.current = null; if (player.current === key) player.stop(); }, [key]);
  const listen = async () => { if (player.current === key) return player.toggle(); player.unlock?.(); url.current ||= URL.createObjectURL(await m.blob()); player.track = null; player.queue = []; return player.play(key, url.current); };
  return html`<${Page} title="Your verse" subtitle=${says(goal)} close><${Scroll} className="form loose"><p>This is your voice by itself. The beat and everybody else come in when it's put together, so it sounds bare here.</p><${Push} text=${hearing ? 'Pause' : 'Listen'} look="quiet" icon=${hearing ? 'Pause' : 'Play'} onClick=${listen}/><p class="small" style=${ready.bad ? 'color:var(--warn)' : ''}>${ready.text}</p><//>
    <div class="bottom panelled"><${SendButton} text="Send my verse" icon="Mic" ok=${!ready.bad} post=${() => uploads.sendVerse(m, goal)}/><p class="tiny">You can send another take until it's put together.</p></div><//>`;
}
function PostForm({ d, set, m, goal, change }) {
  useStore(player);
  const fight = isBattle(goal), key = `file:${m.key}`, hearing = player.current === key && player.playing, ready = useReady(m, true), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const url = useRef(null);
  useEffect(() => () => { if (url.current) URL.revokeObjectURL(url.current); url.current = null; if (player.current === key) player.stop(); }, [key]);
  const listen = async () => { if (player.current === key) return player.toggle(); player.unlock?.(); url.current ||= URL.createObjectURL(await m.blob()); player.track = null; player.queue = []; return player.play(key, url.current); };
  const kind = goal?.kind, canBeBlind = useFeatures().blindBattles && kind === 'callout' && !goal.matchup, blind = canBeBlind && !d.visible;
  return html`<${Page} title=${fight ? 'Your verse' : 'Post a song'} subtitle=${says(goal)} close><${Scroll} className="form loose"><div class="line"><${PicturePick} frame="cover" picked=${d.cover} onPick=${on('cover')} className="p138"/><div class="grow"><p class="title two">${m.name}</p><p class="small" style=${ready.bad ? 'color:var(--warn)' : ''}>${ready.text}</p><div class="line"><${Push} text=${hearing ? 'Pause' : 'Listen'} look="quiet" small icon=${hearing ? 'Pause' : 'Play'} onClick=${listen}/><${TextAction} text="Change" onClick=${change}/></div></div></div>
      <${Labeled} label="Name" value=${d.title} onInput=${on('title')} placeholder="What's it called?" max=${80} capitals/><${Labeled} label="About it" value=${d.about} onInput=${on('about')} placeholder="What it's about. #tags and @names work here" max=${1000} lines=${3}/><${Labeled} label="Lyrics" value=${d.lyrics} onInput=${on('lyrics')} placeholder="Judges read along, and Barvis's feedback gets much better with them" max=${6000} lines=${4}/>
      ${!fight && html`<${SongKinds} v=${d} on=${on} posting/>${kind === 'cypher' || kind === 'shared' ? html`<p class="small">${kind === 'cypher' ? 'Everyone with a verse in the cypher' : 'Everybody who worked on it'} is on it, and it's on their page too.</p>` : html`<${WhoElse} value=${d.on} onChange=${on('on')}/>`}`}
      ${m.beat ? html`<span class="beatpill"><${Icon} g="Beat" size=${16} color="var(--on)"/><span class="small bright">${m.beat.title}${m.beat.by ? ` by ${label(m.beat.by)}` : ''}</span></span>` : html`<${Labeled} label="Beat by" value=${d.credit} onInput=${on('credit')} placeholder="Name whoever made it" max=${80}/>`}<${SwitchRow} bare text="Rough words in it" on=${d.explicit} about="Marks it with an E" onChange=${on('explicit')}/>${canBeBlind && html`<${SwitchRow} bare g=${d.visible ? null : 'Lock'} text="Let people hear it first" on=${d.visible} about=${d.visible ? 'People can play your verse right away' : "Off: nobody hears your verse until it's answered, then both open together"} onChange=${on('visible')}/>`}<//>
    <div class="bottom panelled"><${SendButton} icon=${fight ? 'Battle' : 'Upload'} ok=${!!d.title.trim() && !ready.bad} text=${goal?.matchup ? `Submit round ${goal.round}` : kind === 'callout' ? (goal.who ? `Call out @${goal.who}` : 'Open the battle') : kind === 'answer' ? 'Send your answer' : kind === 'contest' ? 'Enter it' : kind === 'cypher' ? 'Post the cypher' : kind === 'shared' ? 'Publish it' : 'Post it'}
        post=${() => uploads.post({ source: m, title: d.title.trim(), about: d.about.trim(), lyrics: d.lyrics.trim(), sound: d.sound, writing: d.writing, goingFor: d.goingFor.trim(), music: musicOf(d.music), barvis: d.barvis, explicit: d.explicit, ...tagged(d.on), beat: m.beat, beatCredit: m.beat ? '' : d.credit.trim(), cover: d.cover, goal: kind === 'callout' ? { ...goal, visible: d.visible } : goal })}/>
      <p class="tiny">${goal?.matchup ? '90 seconds maximum. Both verses unlock together. Submissions are final.' : blind ? (goal.who ? 'They have three days to answer on the same beat. They hear yours once theirs is in.' : 'Whoever answers first is in. They hear yours once theirs is in.') : kind === 'callout' ? (goal.who ? 'They get your verse and have three days to answer on the same beat.' : 'Whoever answers first is in. Voting opens after that.') : kind === 'answer' ? "Voting opens the moment it's up." : 'It goes to Recent right away, and to ten judges as they come by.'}</p></div><//>`;
}
/** Puts something that was turned down back on its form, as it was written. */
export function reopen(p) {
  if (p.kind === 'verse' || p.kind === 'cypher') { uploads.forget(p); return p.kind === 'verse' ? session.open(`/cypher/${p.goal.cypher.id}`) : session.open('/new-cypher'); }
  const b = p.body, source = p.source && { key: `r${p.key}`, name: p.source.name, song: p.source.song || p.title, mix: p.source.mix, size: 0, modified: Date.now(), blob: p.source.blob, beat: p.beat, goal: p.goal, lyrics: b.lyrics, note: p.note };
  uploads.forget(p);
  if (p.kind === 'photo') return session.open(`/photo?with=${session.hand({ about: b.description || '', picture: p.cover })}`);
  if (p.kind === 'beat') return session.open(`/post-beat?with=${session.hand({ s: source, d: { title: b.title, about: b.about || '', bpm: b.bpm ? String(b.bpm) : '', key: b.key || '', genre: b.genre || '', mine: true, cover: p.cover } })}`);
  return session.open(with_('/post', `with=${session.hand({ m: source, draft: { ...blank, title: b.title, about: b.description || '', lyrics: b.lyrics || '', sound: b.sound || [], writing: b.writing || [], goingFor: b.goingFor || '', music: b.music || {}, barvis: b.barvis !== false, explicit: !!b.explicit, visible: !!p.goal?.visible, credit: b.beatCredit || '', on: { people: (b.feats || []).map((handle) => ({ handle })), guests: b.guests || [] }, cover: p.cover } })}`, goalQuery(p.goal)));
}

/** A verse to get: record it on a beat or bare, or send something that is done. */
export function GetVersePage({ params }) {
  useSession();
  const goal = goalOf(params) || { kind: 'callout', who: null }, [who, setWho] = useState(''), open = goal.kind === 'callout' && !goal.who;
  // Calling out anyone: a name can still be given here.
  const aim = open ? { kind: 'callout', who: who.trim().replace(/^@/, '').toLowerCase() || null } : goal, given = params.get('beat');
  const tag = useLoad(given ? `beat-${given}` : null, () => api.get(`/v1/beats/${given}`)).value?.beat, fight = useLoad(goal.kind === 'answer' ? `battle-${goal.battle}` : null, async () => (await api.get(`/v1/battles/${goal.battle}`)).battle).value;
  const on = tag || fight?.by?.beat, mixes = useLoad('mixes', studio.mixes).value || [], mine = useLoad('mine-posted', async () => (await api.get(`/v1/users/${q(session.me.handle)}/tracks`)).tracks).value || [];
  const songs = mine.filter((t) => session.isMe(t.artist) && !isPhoto(t) && !t.battleOnly && t.status === 'live').slice(0, 12), post = (m) => session.open(with_('/post', `with=${session.hand({ m, draft: use(blank, m) })}`, goalQuery(aim)));
  const send = (t) => act(async () => { let id = goal.battle; if (aim.kind === 'callout') id = (await api.post('/v1/battles', { trackId: t.id, to: aim.who || undefined })).battle.id; else await api.post(`/v1/battles/${id}/answer`, { trackId: t.id }); session.swap(`/battle/${id}`); });
  return html`<${Page} title=${goal.kind === 'answer' ? `Answer @${goal.who}` : goal.kind === 'contest' ? goal.title : goal.who ? `Battle @${goal.who}` : 'Start a battle'} close><${Scroll}><div class="gapy">
    ${open && html`<div class="pad col whom"><p class="title">Who are you calling out?</p><${HandleInput} value=${who} onInput=${setWho} placeholder="@handle, or leave it empty for anyone"/></div>`}${fight?.by && html`<${SongRow} track=${fight.by} about=${fight.by.sealed && !fight.by.audio ? "The verse you're answering. Blind until you do" : "The verse you're answering"}/>`}
    ${on && html`<${Choice} g="Record" title=${`Record on ${on.title}`} about=${goal.kind === 'answer' ? 'The same beat they used, opened in the studio' : 'Opens in the studio with the beat in place'} color="var(--red)" onClick=${() => studio.recordOnTag(on, aim)}/>`}${!goal.matchup && (goal.kind !== 'answer' || !on) && html`<${Choice} g="Beat" title="Pick a beat" about="From the library, your saved ones, or upload your own" color="var(--on)" onClick=${() => session.open(with_('/beats', goalQuery(aim)))}/>`}
    ${(!goal.matchup || !given) && html`<${Choice} g="Mic" title="Acapella" about="No beat, just you" color="var(--warn)" onClick=${() => studio.bare(aim)}/>`}<${Section} text="Or send what you have"/><${Choice} g="Upload" title="A file on this phone" about="From any app" color="var(--accent)" onClick=${async () => { const s = await pickSound(); if (s) post({ ...s, beat: on ? { id: on.id, title: on.title, by: on.by } : null }); }}/>
    ${mixes.slice(0, 12).map((x) => html`<${MixRow} key=${x.id} x=${x} onClick=${() => post(goal.matchup ? { ...mixed(x), beat: on || null } : mixed(x))}/>`)}${!goal.matchup && songs.length > 0 && goal.kind !== 'contest' && html`<${Section} text="Songs you've posted"/>${goal.kind === 'callout' && html`<p class="small pad gapy">People can already hear these, so they can't be blind.</p>`}${songs.map((t) => html`<${SongRow} key=${t.id} track=${t} trail=${html`<${Push} text="Use it" small onClick=${() => send(t)}/>`}/>`)}`}</div><//><//>`;
}

// Photos ---------------------------------------------------------------------

export function PostPhotoPage({ params }) {
  const [start] = useState(() => session.handed.get(params.get('with')) || {}), [picture, setPicture] = useState(start.picture || null), [about, setAbout] = useState(start.about || ''), url = useUrl(picture);
  const pick = () => act(async () => {
    const b = await pickPicture();
    if (!b) return;
    const [w, h] = sizeOf(b), k = Math.min(1, 1080 / Math.min(w, h)), c = document.createElement('canvas');
    c.width = Math.floor(w * k); c.height = Math.floor(h * k);
    const g = c.getContext('2d'); g.imageSmoothingQuality = 'high'; g.drawImage(b, 0, 0, c.width, c.height);
    setPicture(await shrink(c));
  });
  return html`<${Page} title="Post a photo" close><${Scroll} className="form">${!url ? html`<button type="button" class="photopick" onClick=${pick}><span class="cspot" style=${`color:${PHOTO};background:${PHOTO}2e`}><${Icon} g="Image" size=${28}/></span><span class="title">Pick a photo</span><span class="small">A flyer, the booth, the crew</span></button>` : html`<button type="button" class="photopicked" aria-label="Change it" onClick=${pick}><img src=${url} alt=""/></button>`}
      <${Labeled} label="Say something" value=${about} onInput=${setAbout} placeholder="#tags and @names work here" max=${1000} lines=${3}/><//><div class="bottom"><${SendButton} text="Post it" ok=${!!picture} post=${() => uploads.postPhoto(about.trim(), picture)}/></div><//>`;
}

// Beats ----------------------------------------------------------------------

const tempoIn = (name) => (/(\d{2,3})[ _-]?bpm/i.exec(name) || [0, ''])[1];
export function PostBeatPage({ params }) {
  const [start] = useState(() => session.handed.get(params.get('with')) || {}), [s, setS] = useState(start.s ? (start.s.key ? start.s : { ...mixed(start.s), note: start.s.note }) : null), [d, set] = useState(start.d || { title: '', about: '', bpm: '', key: '', genre: '', mine: false, cover: null }), on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  const ready = useReady(s, false);
  const pick = (x) => { set((o) => ({ ...o, title: !o.title.trim() || (s && o.title === titleOf(s.name)) ? titleOf(x.name) : o.title, bpm: !o.bpm || (s && o.bpm === tempoIn(s.name)) ? tempoIn(x.name) : o.bpm })); setS(x); };
  if (!s) return html`<${Page} title="Share a beat" close><${Scroll}><div class="gapy"><p class="small pad gapy">Anyone can record on it, and every song made with it carries your name.</p><${BeatChoices} onPick=${pick}/></div><//><//>`;
  return html`<${Page} title="Share a beat" close><${Scroll} className="form loose"><div class="line"><${PicturePick} frame="cover" picked=${d.cover} onPick=${on('cover')} className="p120"/><div class="grow"><p class="title two">${s.name}</p><p class="small" style=${ready.bad ? 'color:var(--warn)' : ''}>${ready.text}</p><${TextAction} text="Change" onClick=${() => session.show(({ close }) => html`<${SheetBody} title="Pick another beat"><div class="sheetlist"><${BeatChoices} onPick=${(x) => { pick(x); close(); }}/></div><//>`)}/></div></div>
      <${Labeled} label="Name" value=${d.title} onInput=${on('title')} max=${80} capitals/><div class="two11"><${Labeled} label="Tempo" value=${d.bpm} onInput=${(x) => on('bpm')(x.replace(/[^\d.]/g, ''))} placeholder="BPM" max=${6} mode="decimal"/><${Labeled} label="Key" value=${d.key} onInput=${on('key')} placeholder="Am, F#" max=${12}/></div><${GenrePick} value=${d.genre} onPick=${on('genre')}/><${Labeled} label="About it" value=${d.about} onInput=${on('about')} placeholder="How it feels, what it's for" max=${300} lines=${2}/><${SwitchRow} bare text="I made it, or I may share it" on=${d.mine} about="Others will record on it. Only share beats that are yours to give" onChange=${on('mine')}/><//>
    <div class="bottom"><${SendButton} text="Share it" ok=${!!d.title.trim() && d.mine && !ready.bad} post=${() => uploads.postBeat({ source: s, title: d.title.trim(), about: d.about.trim(), genre: d.genre, bpm: +d.bpm || null, key: d.key.trim(), cover: d.cover, note: s.note })}/></div><//>`;
}
export function BeatChoices({ onPick }) {
  const mixes = useLoad('mixes', studio.mixes).value || [];
  return html`<${Choice} g="Upload" title="A file on this phone" about="MP3, WAV, M4A, FLAC or OGG" color="var(--accent)" onClick=${async () => { const s = await pickSound(); if (s) onPick(s); }}/>${mixes.length > 0 && html`<${Section} text="Made in the studio"/>${mixes.slice(0, 30).map((x) => html`<${MixRow} key=${x.id} x=${x} onClick=${() => onPick(mixed(x))}/>`)}`}`;
}
