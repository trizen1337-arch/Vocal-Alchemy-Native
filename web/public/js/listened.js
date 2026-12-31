// Barvis listens: what he says about a song, and what a song is tagged with so
// that he knows by whose ears to go. He is a program and says so everywhere;
// only the artist and whoever is on the song get to see any of this.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, api, q, ago, clock, count, kindName } from './core.js';
import { cx, Icon, Push, TextAction, Page, Scroll, Section, Panel, Input, Labeled, SwitchRow, MenuRow, SheetBody, Ready, Empty, Chips, ask, act } from './look.js';
import { player } from './player.js';
import { askBarvis } from './barvis.js';
import { dollars, goPay } from './shop.js';

// Tags -------------------------------------------------------------------------

/** All the words there are, asked for once a visit: {facet: {name, most, groups, words}}. */
const useWords = () => useLoad('music-words', async () => Object.fromEntries((await api.get('/v1/music/words')).lists.map((l) => [l.facet, { ...l, by: new Map(l.words.map((w) => [w.key, w])) }]))).value;
const nameIn = (list, k) => list?.by.get(k)?.name || kindName(k);
/** How well a word goes with what was typed: its name first, then other ways to say it. 0 is not at all. */
const fits = (w, typed) => { const n = bare(w.key), t = bare(typed); if (!t) return 1; if (n === t) return 9; if (w.also.some((a) => bare(a) === t)) return 8; if (n.startsWith(t)) return 7; if (w.also.some((a) => bare(a).startsWith(t))) return 5; return n.includes(t) ? 4 : t.length > 2 && w.also.some((a) => bare(a).includes(t)) ? 3 : 0; };
const bare = (s) => s.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '');
/** Every word of a list, to look through or to type for. [more] are ones that other artists have brought. [own] lets somebody add theirs. */
export const pickWords = ({ list, value, most, more = [], own, goesBy = 2, onChange }) => session.show(({ close }) => {
  const [on, set] = useState(value), [text, setText] = useState(''), typed = text.trim().toLowerCase().replace(/\s+/g, ' ').slice(0, 30);
  const put = (next) => { set(next); onChange(next); };
  const flip = (k) => { if (on.includes(k)) put(on.filter((x) => x !== k)); else if (on.length < most) put([...on, k]); else session.say(`${most} is the most. Take one off first`); };
  const chip = (k, also) => html`<button type="button" key=${k} role="checkbox" aria-checked=${on.includes(k)} class=${cx('chip', on.includes(k) && 'on')} onClick=${() => flip(k)}>${nameIn(list, k)}${also && html`<span class="tiny">${also}</span>`}</button>`;
  const found = typed && [...list.words.map((w) => [w, fits(w, typed)]).filter(([, n]) => n), ...more.filter((k) => bare(k).includes(bare(typed))).map((k) => [{ key: k, also: [] }, 2])].sort((a, b) => b[1] - a[1]).slice(0, 40);
  // Found under another name, that name is shown, so that nobody wonders why.
  const why = (w) => (!bare(w.key).includes(bare(typed)) ? w.also.find((a) => bare(a).includes(bare(typed))) : null);
  const groups = list.groups.length ? list.groups : [{ name: null, words: list.words.map((w) => w.key) }];
  return html`<${SheetBody} title=${list.name} about=${own ? `Up to ${most}. Barvis goes by ${goesBy < most ? 'the first two' : 'all of them'}` : `Up to ${most}`}><div class="pad"><${Input} value=${text} onInput=${setText} placeholder="Type to find one" max=${30} lead="Search" onDone=${() => found?.length && flip(found[0][0].key)}/></div>
    <div class="lmpicked" aria-live="polite">${on.map((k) => chip(k))}${!on.length && html`<span class="small">Nothing picked yet</span>`}</div>
    <div class="sheetlist lmpick">${typed ? html`<div class="lmwords pad">${found.map(([w]) => chip(w.key, why(w)))}${own && typed.length > 1 && !found.some(([, n]) => n >= 8) && html`<button type="button" class="chip add" onClick=${() => { flip(typed); setText(''); }}>Add “${typed}”</button>`}</div>${!found.length && !own && html`<p class="small pad">Nothing like that in here.</p>`}`
      : html`${groups.map((g) => html`${g.name && html`<p class="small strong pad gapten">${g.name}</p>`}<div class="lmwords pad">${g.words.map((k) => chip(k))}</div>`)}${more.length > 0 && html`<p class="small strong pad gapten">From other artists</p><div class="lmwords pad">${more.map((k) => chip(k))}</div>`}`}</div>
    <div class="pad col"><${Push} text="Done" onClick=${close}/></div><//>`;
});
/** One list in a form: what is picked, a few to tap at once, and the way to all of them. */
function KindPick({ list, text, options, quick, value, most, own, goesBy, onChange }) {
  const flip = (k) => { if (value.includes(k)) onChange(value.filter((x) => x !== k)); else if (value.length < most) onChange([...value, k]); else session.say(`${most} is the most. Take one off first`); };
  // Next to what is picked, its neighbours: they are what somebody most often looks for after it.
  const near = value.flatMap((k) => { const w = list.by.get(k); return w ? [...list.words.filter((x) => x.up?.includes(k)).map((x) => x.key), ...(w.near || [])] : []; });
  const rest = [...new Set([...near, ...quick])].filter((k) => !value.includes(k)).slice(0, 14), more = options.filter((k) => !list.by.has(k));
  const chip = (k, on) => html`<button type="button" key=${k} role="checkbox" aria-checked=${on} class=${cx('chip', on && 'on')} onClick=${() => flip(k)}>${nameIn(list, k)}</button>`;
  return html`<div class="labeled"><span class="line"><span class="small strong bright grow">${text}</span><span class="tiny">Up to ${most}</span></span>
    <div class="chips" role="group" aria-label=${text}>${value.map((k) => chip(k, true))}<button type="button" class="chip ownkind" onClick=${() => pickWords({ list, value, most, more, own, goesBy, onChange })}><${Icon} g="Search" size=${15}/>All ${list.words.length}</button>${rest.map((k) => chip(k, false))}</div></div>`;
}
/** For a curator, on somebody's song: the words they stand behind go before everybody else's. [decided] is {facet: {is, not}}, [set] sends one list of it. */
export function CuratorPicks({ decided, set }) {
  const lists = useWords(), of = (f) => decided[f] || { is: [], not: [] }, off = Object.entries(decided).flatMap(([f, d]) => d.not.map((k) => [f, k]));
  return lists && html`<div class="gap"><p class="small strong bright">For curators</p>
    ${off.map(([f, k]) => html`<div class="line" key=${f + k}><span class="small grow">Taken off: ${nameIn(lists[f], k)}</span><button type="button" class="chip" onClick=${() => set(f, of(f).is, of(f).not.filter((x) => x !== k))}>Put it back</button></div>`)}
    ${[['sound', 'How does it sound?'], ['mood', 'How does it feel?']].map(([f, text]) => html`<${KindPick} key=${f} list=${lists[f]} text=${text} options=${[]} quick=${QUICK[f]} most=${lists[f].most} value=${of(f).is} onChange=${(l) => set(f, l, of(f).not.filter((x) => !l.includes(x)))}/>`)}</div>`;
}
/** What the first taps are for, before anybody has picked something. */
const QUICK = { sound: ['hip hop', 'trap', 'boom bap', 'drill', 'melodic', 'r&b', 'lo-fi', 'pop', 'rock', 'gospel', 'country', 'afrobeats', 'electronic', 'jazz'], writing: ['lyrical', 'storytelling', 'personal', 'love', 'conscious', 'street', 'party', 'heartbreak', 'hustle', 'christian', 'funny', 'freestyle'],
  mood: ['dark', 'calm', 'sad', 'hype', 'warm', 'happy', 'confident', 'dreamy', 'aggressive', 'hopeful'], moment: ['driving', 'workout', 'late night', 'winding down', 'party time', 'focus'], voice: ['rapped', 'sung', 'half sung', 'instrumental', 'auto-tune', 'laid-back delivery', 'fast flow', 'ad-libs'],
  instrument: ['808', 'piano', 'electric guitar', 'strings', 'synth pad', 'live drums', 'sampled record', 'bass guitar'], production: ['polished', 'raw recording', 'heavy bass', 'stripped down', 'lo-fi sound', 'live take'], rhythm: ['half time', 'swung', 'four on the floor', 'bouncy', 'triplet feel', 'slow groove'], structure: ['verse and hook', 'hook first', 'no hook', 'build and drop'], language: ['english', 'spanish', 'french', 'portuguese', 'more than one language'] };
/** What of a form is about how a song is meant, and whether Barvis listens. [v] is {sound, writing, goingFor, barvis, music}. */
export function SongKinds({ v, on, posting }) {
  const kinds = useLoad('kinds', () => api.get('/v1/kinds?v=2')).value || { sound: [], writing: [], each: 4 }, lists = useWords(), him = useLoad('barvis', () => api.get('/v1/barvis')).value, [more, setMore] = useState(false);
  const about = posting && { member: "Automatic feedback on every song. Only you and who's on it see it", first: 'Automatic feedback, free on your first song. Only you see it', today: "He's heard enough of yours for today. You can send him to it tomorrow" }[him?.next];
  const m = v.music || {}, put = (k) => (x) => on('music')({ ...m, [k]: x });
  return html`${lists && html`<${KindPick} own goesBy=${kinds.barvis} list=${lists.sound} text="How does it sound?" options=${kinds.sound} quick=${QUICK.sound} most=${kinds.each} value=${v.sound} onChange=${on('sound')}/><${KindPick} own goesBy=${kinds.barvis} list=${lists.writing} text="What kind of writing is it?" options=${kinds.writing} quick=${QUICK.writing} most=${kinds.each} value=${v.writing} onChange=${on('writing')}/>
      <${KindPick} list=${lists.mood} text="How does it feel?" options=${[]} quick=${QUICK.mood} most=${lists.mood.most} value=${m.mood || []} onChange=${put('mood')}/>
      ${more ? html`<${Energy} value=${m.energy ?? null} onChange=${put('energy')}/>${['moment', 'voice', 'instrument', 'production', 'rhythm', 'structure', 'language'].map((f) => html`<${KindPick} key=${f} list=${lists[f]} text=${lists[f].name} options=${[]} quick=${QUICK[f].filter((k) => lists[f].by.has(k))} most=${lists[f].most} value=${m[f] || []} onChange=${put(f)}/>`)}
          <div class="line lmtwo"><${Labeled} label="BPM" value=${m.bpm ?? ''} onInput=${(x) => put('bpm')(x.replace(/[^\d.]/g, ''))} placeholder="140" max=${6} mode="decimal"/><${Labeled} label="Key" value=${m.key ?? ''} onInput=${put('key')} placeholder="Am, F# major" max=${20}/></div>`
        : html`<div><${TextAction} text="Say more about it" onClick=${() => setMore(true)}/><p class="tiny">Voice, instruments, tempo and more. It helps people who like that find your song. Leave out what you don't know</p></div>`}`}
    ${him?.here && !him.off && html`<div class="labeled"><${Labeled} label="What were you going for?" value=${v.goingFor} onInput=${on('goingFor')} placeholder="Raw on purpose, one take, no hook" max=${200}/><p class="tiny">Only Barvis reads this. What you did on purpose, he won't call a mistake</p></div>
      ${posting && him.next === 'members' ? html`<p class="small">Members get Barvis's feedback on every song. <a class="accent" href="/membership">See membership</a></p>` : html`<${SwitchRow} bare text="Let Barvis listen" on=${v.barvis} about=${about || "Automatic feedback. Only you and who's on the song see it"} onChange=${on('barvis')}/>`}`}`;
}
const LEVELS = ['Very calm', 'Calm', 'Steady', 'Lively', 'Full of energy'];
const Energy = ({ value, onChange }) => html`<div class="labeled"><span class="small strong bright">How much energy does it have?</span><div class="chips" role="radiogroup" aria-label="How much energy does it have?">${LEVELS.map((name, i) => html`<button type="button" key=${name} role="radio" aria-checked=${value === i + 1} class=${cx('chip', value === i + 1 && 'on')} onClick=${() => onChange(value === i + 1 ? null : i + 1)}>${name}</button>`)}</div></div>`;
/** What is sent of it: only what was touched, so that nothing is said that nobody said. */
export const musicOf = (m) => { const out = {}; for (const [k, v] of Object.entries(m || {})) out[k] = k === 'bpm' ? (v === '' || v === null ? null : Number(v)) : v === '' ? null : v; return Object.keys(out).length ? out : undefined; };
/** What the artist has said by hand so far, for a form that changes it. */
export const saidBy = (music) => { const m = {}, own = (s) => s.sources.some((x) => x.source === 'artist' && x.version === 'hand'); for (const w of music.words) if (own(w) && !['sound', 'writing'].includes(w.facet)) (m[w.facet] ??= []).push(w.term); for (const n of music.numbers) if (own(n)) m[n.facet] = n.facet === 'energy' ? Number(n.value) : n.sources.find((x) => x.source === 'artist').value; return m; };
export const noKinds = { sound: [], writing: [], goingFor: '', barvis: true, music: {} };
export const kindsOf = (t) => ({ sound: t.sound || [], writing: t.writing || [], goingFor: t.goingFor || '', barvis: !t.barvisOff });

// On the song's page -------------------------------------------------------------

const Him = ({ size = 40 }) => html`<span class="himspot" style=${`width:${size}px;height:${size}px`}><${Icon} g="Ear" size=${Math.round(size * 0.52)}/></span>`;
const useNote = (id) => useLoad(`barvis-${id}`, async () => (await api.get(`/v1/tracks/${id}/barvis`)).barvis);
const many = (n, one, more) => (n === 1 ? `1 ${one}` : `${n} ${more}`);
const sendHim = (id, body, load, said) => act(async () => { const r = await api.post(`/v1/tracks/${id}/barvis`, body); load.set(r.barvis); if (r.credits !== undefined && session.me) session.me = { ...session.me, credits: r.credits }; session.emit(); session.say(said); });

/** For the artist and who is on the song. Apart from what people say, and never mistaken for it. */
export function ListenedCard({ t }) {
  const load = useNote(t.id), v = load.value;
  if (!v?.here || v.off) return null;
  const { state, note } = v.short, open = () => session.open(`/listened/${t.id}`);
  if (note) {
    const best = note.good.find((g) => g.quote) || note.good[0], works = note.good.length, look = note.fix.filter((f) => !f.meant).length;
    return html`<div class="gap"><${Panel} onClick=${open}><div class="line twelve"><${Him}/><div class="grow"><p class="title">Barvis listened</p><p class="small">Automatic feedback, ${ago(note.at)}</p></div><${Icon} g="Right" size=${18} color="var(--dim)"/></div>
      ${best && html`<p class="saidof">${best.quote && html`<b>“${best.quote}”</b> `}${best.text}</p>`}
      <p class="small bright">${[works && many(works, 'thing works', 'things work'), look ? many(look, 'thing worth a look', 'things worth a look') : 'no specific change suggested'].filter(Boolean).join(', ')}${state === 'later' || state === 'waiting' ? '. He listens again soon' : ''}</p><//></div>`;
  }
  const row = (title, about, more) => html`<div class="gap"><${Panel}><div class="line twelve"><${Him}/><div class="grow"><p class="title">${title}</p><p class="small">${about}</p></div></div>${more}<//></div>`;
  if (state === 'waiting') return row('Barvis is listening', "You'll get a note. It takes a few minutes.");
  if (state === 'later') return row('Barvis comes back tomorrow', "He has heard all he can today. Yours is next, and you'll get a note.");
  if (!v.ask) return null;
  if (v.ask.open) return row(state === 'failed' ? "Barvis couldn't listen" : 'Let Barvis listen', state === 'failed' ? 'Something was in the way. You can send him again.' : 'Automatic feedback on your words and your sound. Only you see it.', html`<${Push} small text=${state === 'failed' ? 'Try again' : 'Send him'} icon="Ear" onClick=${() => sendHim(t.id, { kind: 'short' }, load, "He's on his way")}/>`);
  return v.ask.why === 'members' ? html`<div class="gap"><${Panel} onClick=${() => session.open('/membership')}><div class="line twelve"><${Him}/><p class="small grow">Members get Barvis's feedback on every song</p><${Icon} g="Right" size=${18} color="var(--dim)"/></div><//></div>` : null;
}

// Everything he says ---------------------------------------------------------------

/** Where the assistant can show how it's done. */
const HOW = { buried_voice: 'mix', dip: 'mix', one_sided: 'mix', cancels: 'effects', distorted: 'master', flat_loud: 'master', quiet_parts: 'effects', dark: 'effects', bright: 'effects', big_low: 'effects', thin_low: 'effects', silent_start: 'edit_clip', silent_end: 'edit_clip', gap: 'edit_clip', cut_end: 'edit_clip' };

function When({ t, at }) {
  useStore(player);
  if (at === null || at === undefined || !t?.audio) return null;
  return html`<button type="button" class="playat" aria-label=${`Play from ${clock(at * 1000)}`} onClick=${() => player.songAt(t, Math.max(0, at - 0.6))}><${Icon} g="Play" size=${11}/>${clock(at * 1000)}</button>`;
}
/** One thing he says. [say] keeps "That's on purpose"; without it, it can only be read. */
function Point({ p, t, say, how = true }) {
  return html`<div class=${cx('point', p.meant && 'meant')}>${p.quote && html`<p class="quoted">“${p.quote}” <${When} t=${t} at=${p.at}/></p>`}<p>${p.text}${!p.quote && html` <${When} t=${t} at=${p.at}/>`}</p>
    ${say && html`<div class="line pointways">${p.meant ? html`<span class="tiny grow">You said that's on purpose</span><${TextAction} text="Undo" color="var(--dim)" onClick=${() => say(p, false)}/>` : html`<${TextAction} text="That's on purpose" onClick=${() => say(p, true)}/>${how && HOW[p.id] && html`<${TextAction} text="Show me how" color="var(--on)" onClick=${() => askBarvis(false, HOW[p.id])}/>`}`}</div>`}</div>`;
}
const Points = ({ title, list, ...rest }) => (list.length ? html`<${Section} text=${title}/><${Panel} className="points_">${list.map((p, i) => html`<${Point} key=${p.key || i} p=${p} ...${rest}/>`)}<//>` : null);

export function ListenedPage({ id }) {
  useSession();
  const load = useNote(id), song = useLoad(`track-${id}`, async () => session.fresh((await api.get(`/v1/tracks/${id}`)).track)), t = song.value;
  const put = (body) => act(async () => load.set((await api.put(`/v1/tracks/${id}/barvis`, body)).barvis));
  return html`<${Page} title="Barvis listened" subtitle=${t?.title}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(v) => {
    const n = v.short.note, say = v.mine ? (p, purpose) => put({ point: p.key, purpose }) : null;
    if (!n) return html`${v.here && !v.off && html`<div class="gapy"><${ListenedCard} t=${{ id }}/></div>`}<${Full} v=${v} t=${t} id=${id} load=${load} put=${put}/>`;
    return html`<div class="gapy"><${Panel}><div class="line twelve"><${Him} size=${46}/><div class="grow"><p class="title">Automatic feedback</p><p class="small">${ago(n.at)}${n.wentBy ? `. Went by: ${n.wentBy.split(', ').map(kindName).join(', ')}` : ''}</p></div></div>
        ${n.about && html`<p>What I read in it: ${n.about[0].toLowerCase() + n.about.slice(1)}.</p>`}${n.other && html`<p class="small">${n.other}</p>`}${(v.short.state === 'waiting' || v.short.state === 'later') && html`<p class="small gold">Something changed in the song, so he listens again soon.</p>`}<//></div>
      <${Points} title="What works" list=${n.good} t=${t}/>
      ${n.fix.length ? html`<${Points} title="Worth a look" list=${n.fix} t=${t} say=${say}/>` : html`<${Section} text="Worth a look"/><p class="small pad">No specific change stood out from the evidence available.</p>`}
      ${n.ask && html`<${Points} title="Is this on purpose?" list=${[n.ask]} t=${t} say=${say}/>`}
      ${n.puzzled.length > 0 && html`<${Points} title="What I couldn't place" list=${n.puzzled} t=${t} say=${say} how=${false}/><p class="tiny pad">If it means two things at once, I missed it.</p>`}
      ${n.unsure.length > 0 && html`<${Section} text="What I couldn't tell"/><${Panel}>${n.unsure.map((u) => html`<p class="small" key=${u}>${u}</p>`)}${v.mine && /lyrics/.test(n.unsure.join()) && html`<${TextAction} text="Add lyrics" onClick=${() => session.open(`/edit/${id}`)}/>`}<//>`}
      ${v.mine && html`<${Useful} v=${n.useful} onPick=${(x) => put({ useful: x })}/>`}
      <${Full} v=${v} t=${t} id=${id} load=${load} put=${put}/>
      <p class="tiny pad after">Barvis is a program, and he gets things wrong. What he says counts for no chart, score or rank. ${v.mine ? 'You can switch him off for this song under “Edit”, and for all of them in Settings.' : ''}</p><div class="tail"/>`;
  }}<//><//><//>`;
}
const Useful = ({ v, onPick }) => html`<div class="gap"><${Panel}><div class="line"><p class="title grow">${v === null ? 'Was this useful?' : v ? "Good, that helps" : 'Thank you. He learns from that'}</p>${[[true, 'Yes'], [false, 'No']].map(([x, name]) => html`<button type="button" key=${name} class=${cx('chip', v === x && 'on')} aria-pressed=${v === x} onClick=${() => onPick(v === x ? null : x)}>${name}</button>`)}</div><//></div>`;

// The full read ----------------------------------------------------------------------

const PART = { verse: 'Verse', hook: 'Hook', chorus: 'Chorus', refrain: 'Refrain', bridge: 'Bridge', intro: 'Intro', outro: 'Outro', prechorus: 'Before the chorus', prehook: 'Before the hook' };
function Full({ v, t, id, load, put }) {
  const o = v.offer, { state, note } = v.full, say = v.mine ? (p, purpose) => put({ point: p.key, purpose, kind: 'full' }) : null, waits = state === 'waiting' || state === 'later';
  if (!note && !waits && !o) return null;
  const pay = () => session.show(({ close }) => html`<${SheetBody} title="The full read"><div class="pad col"><p class="dim">It takes ${o.credits} credits, and you have ${o.have}. If he can't do it, you get them back.</p>
    ${o.have >= o.credits ? html`<${Push} text=${`Use ${o.credits} credits`} icon="Ear" onClick=${() => { close(); sendHim(id, { kind: 'full', with: 'credits' }, load, "He's on it"); }}/>`
      : html`<${Push} text=${`Get ${o.credits} credits for ${dollars(o.cents)}`} look="fame" onClick=${() => { close(); goPay(`credits_${o.credits}`, `${o.credits} credits for ${dollars(o.cents)}, once`, `/listened/${id}`); }}/><${Push} text="Earn them by judging" look="quiet" onClick=${() => session.go('/judge')}/>`}<${Push} text="Not now" look="quiet" onClick=${close}/></div><//>`);
  return html`<${Section} text="The full read"/>
    ${waits && html`<${Panel}><p class="title">${state === 'later' ? "He's back tomorrow for it" : "He's reading every line"}</p><p class="small">You'll get a note when it's there.</p><//>`}
    ${note ? html`${(note.path || note.next) && html`<${Panel}>${note.path && html`<p>${note.path}</p>`}${note.next && html`<p class="small"><b class="bright">For the next draft:</b> ${note.next}</p>`}<//>`}
        ${note.parts.map((p, i) => html`<div class="gap" key=${p.from}><${Panel}><p class="line"><b class="title grow">${PART[p.name] || `Part ${p.number || i + 1}`}</b><${When} t=${t} at=${p.at}/></p><p class="small cut">${p.first}</p>${p.does && html`<p>${p.does}</p>`}
          ${p.best && html`<p class="tiny strong bright">Close reading</p><${Point} p=${p.best} t=${t}/>`}${p.also && html`<${Point} p=${p.also} t=${t}/>`}${p.work && html`<p class="tiny strong bright">Work on</p><${Point} p=${p.work} t=${t} say=${say} how=${false}/>`}${p.puzzled && html`<p class="tiny strong bright">Couldn't place</p><${Point} p=${p.puzzled} t=${t} say=${say} how=${false}/>`}${p.rhymes && html`<p class="small">${p.rhymes}</p>`}<//></div>`)}
        ${note.numbers.length > 0 && html`<div class="gap"><${Panel}><p class="title">In numbers</p>${note.numbers.map((x) => html`<p class="small" key=${x}>${x}</p>`)}<//></div>`}`
      : !waits && html`<${Panel}><p>A closer read of how the song develops, with specific passages, sound measurements when available, and options to explore.</p>
        ${state === 'failed' && html`<p class="small gold">He couldn't do it last time.</p>`}
        ${!o.open ? html`<p class="small">${o.why === 'lyrics' ? 'Add lyrics, or start your song’s goal with “Instrumental” for a full review if sound measurements are available.' : 'He only reads English so far.'}</p>${o.why === 'lyrics' && html`<${Push} small look="quiet" text="Add lyrics" onClick=${() => session.open(`/edit/${id}`)}/>`}`
          : html`<${Push} text=${o.free ? 'Use included review' : `Read it for ${o.credits} credits`} icon="Ear" onClick=${() => (o.free ? sendHim(id, { kind: 'full' }, load, "He's on it") : pay())}/>${!o.free && html`<p class="tiny">Membership includes weekly full reviews.</p>`}`}<//>`}`;
}

// For the team: by whose ears he goes -----------------------------------------------------

const TAKES = [['wanted', 'Wanted'], ['fine', 'Fine'], ['depends', 'Depends'], ['wrong', 'Mistake']];
const about = (s) => [s.kind === 'sound' ? 'A sound' : `Writing${s.within ? `, in ${kindName(s.within)}` : ''}`, s.no > 0 && `${s.no} of ${s.told} artists disagree`, s.changedBy && `changed by ${s.changedBy === 'artists' ? 'the artists' : 'the team'}`].filter(Boolean).join(', ');
export function StylesPage() {
  const load = useLoad('styles', async () => (await api.get('/v1/admin/styles')).styles);
  return html`<${Page} title="How Barvis hears styles"><${Scroll} again=${load.again} busy=${load.busy}><p class="small pad gapy">What the people who love a style expect of it. He asks a model once for each, and you have the last word.</p>
    <${Ready} load=${load}>${(l) => (l.length ? l.map((s) => html`<${MenuRow} key=${s.key} text=${kindName(s.name)} g=${s.kind === 'sound' ? 'Headphones' : 'Lyrics'} about=${about(s)} arrow href=${`/style/${q(s.key)}`}/>`) : html`<${Empty} g="Ear" title="None yet" body="They come with the first songs he listens to."/>`)}<//><div class="tail"/><//><//>`;
}
export function StylePage({ id }) {
  const load = useLoad(`style-${id}`, async () => (await api.get(`/v1/admin/styles/${q(id)}`)).style), s = load.value;
  const change = (body) => act(async () => { load.set((await api.patch(`/v1/admin/styles/${q(id)}`, body)).style); session.kept.delete('styles'); });
  return html`<${Page} title=${s ? kindName(s.name) : 'A style'} subtitle=${s && (s.kind === 'sound' ? 'How it sounds' : `A kind of writing${s.within ? `, in ${kindName(s.within)}` : ''}`)}><${Scroll}><${Ready} load=${load}>${() => html`
    <div class="gapy"><${Panel}><p class="title">People come for</p><p>${s.cares.map((c) => s.allCares[c]).join(', ') || 'Not known'}</p><p class="small">${s.known === 'partly' ? 'The model only half knows this style. ' : ''}${s.changedBy === 'artists' ? 'Artists have softened it.' : s.changedBy ? `Last changed by @${s.changedBy}.` : 'As the model said it.'}</p><//></div>
    <${Section} text="What judges ask for"/><${Panel}>${s.judges.asks ? html`<p>${[['bars', 'the bars'], ['delivery', 'the delivery'], ['song', 'the song itself']].map(([k, n]) => `${count(s.judges.asks[k], 'time')} ${n}`).join(', ')}. Told to keep something ${count(s.judges.asks.keep, 'time')}.</p><p class="small">From ${count(s.judges.judges, 'judge')} and ${count(s.judges.comments, 'comment')}. Only counts, no words.</p>` : html`<p class="small">Shown from ${s.judges.needs} judges on. So far ${s.judges.judges}.</p>`}<//>
    <${Section} text="How they take it"/>${s.traits.map((x) => html`<div class="gap" key=${x.id}><${Panel}><p>${x.says[0].toUpperCase() + x.says.slice(1)}</p>
      ${s.can ? html`<${Chips} inset=${false} options=${TAKES.map((k) => k[1])} selected=${TAKES.findIndex((k) => k[0] === x.take)} onSelect=${(i) => TAKES[i][0] !== x.take && change({ takes: { [x.id]: TAKES[i][0] } })}/>` : html`<p class="title">${TAKES.find((k) => k[0] === x.take)[1]}</p>`}
      ${(x.told > 0 || x.fixed) && html`<p class="tiny">${[x.told > 0 && `Told to ${count(x.told, 'artist')}: ${x.purpose} on purpose, ${x.no} not useful`, x.fixed && 'Set by the team'].filter(Boolean).join('. ')}</p>`}<//></div>`)}<div class="tail"/>`}<//><//><//>`;
}
