// Getting heard by a person: the page where an artist picks how, the review
// itself, and the team's side of it, from the line of songs to the page that
// opens only when the song has been heard to its end.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useStore, useFront, useLoad, useEvery, api, ago, left, label, clock, count, grouped, keep } from './core.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Empty, Ready, Section, Panel, Bar, MoreMenu, Input, SwitchRow, Tabs, Face, Name, Cover, PlayDisc, Waveform, FameTag, ask, act } from './look.js';
import { player } from './player.js';
import { moreJudges } from './actions.js';
import { Missing } from './shop.js';

const FAIR = "You're paying to be heard and reviewed. Being featured can't be bought.";

/** A place in the song, to go there. */
const Moment = ({ t, at }) => html`<button type="button" class="playat" aria-label=${`Play from ${clock(at)}`} onClick=${() => player.songAt(t, Math.max(0, at / 1000 - 1))}><${Icon} g="Play" size=${11}/>${clock(at)}</button>`;
/** How far up of five it stands, and what that means in a sentence. */
const Steps = ({ step, of }) => html`<span class="rungs" role="img" aria-label=${`${step} of ${of}`}>${Array.from({ length: of }, (_, i) => html`<i key=${i} class=${i < step ? 'on' : ''}/>`)}</span>`;

export function ReviewCard({ r, t, say }) {
  useStore(player);
  const [open, setOpen] = useState(false), [helped, setHelped] = useState(r.helped);
  const vote = (yes) => { setHelped(yes ? 1 : -1); session.guarded(async () => { await api.put(`/v1/team/reviews/${r.id}/helped`, { yes }); session.say('Thank you'); }); };
  return html`<${Panel} className="review"><div class="line"><${Face} person=${r.by} size=${40} plain/><span class="grow"><${Name} person=${r.by}/><span class="small">from the Deivox team, ${ago(r.at)}</span></span></div>
    ${r.shortlisted && html`<div><${FameTag} text="Shortlisted for featuring" icon="Award"/></div>`}
    <div class="verdict"><p class="small">The best thing about it</p><p>${r.best}</p></div><div class="verdict fix"><p class="small">Fix this first</p><p>${r.fix}</p></div>
    ${r.moments.map((m) => html`<p class="line top" key=${m.at + m.text}><${Moment} t=${t} at=${m.at}/><span class="grow">${m.text}</span></p>`)}
    ${(open ? r.parts : []).map((p) => html`<div class="part" key=${p.id}><p class="line"><span class="title grow">${p.name}</span><${Steps} step=${p.step} of=${p.of}/></p><p class="small">${p.means}</p><p>${p.words}</p></div>`)}
    <${TextAction} text=${open ? 'Show less' : `Read all ${r.parts.length} parts`} onClick=${() => setOpen(!open)}/>
    ${say && (helped === 0 ? html`<p class="small">Did it help?</p><div class="pair low"><${Push} text="Not really" look="quiet" onClick=${() => vote(false)}/><${Push} text="It did" icon="Heart" onClick=${() => vote(true)}/></div>` : html`<p class="small">${helped > 0 ? 'You said it helped. They hear about that.' : "You said it didn't help."}</p>`)}<//>`;
}

/** Everything that gets a song heard, in one place. */
export function GetFeedbackPage({ id }) {
  useSession();
  const song = useLoad(`track-${id}`, async () => (await api.get(`/v1/tracks/${id}`)).track), t = song.value;
  const load = useLoad(`review-${id}`, () => api.get(`/v1/tracks/${id}/review`)), him = useLoad('barvis', () => api.get('/v1/barvis')).value;
  const order = (d) => ask(`Send ${t.title} to the team?`, `It takes ${d.price} of your ${count(d.credits, 'credit')}. Someone from the team hears all of it and writes to you within ${d.hours} hours, or the credits come back by themselves.`, 'Send it', () => act(async () => { await api.post(`/v1/tracks/${id}/review`); load.again(); session.refreshMe(); session.say('The team has it now'); }), false);
  const off = (d) => ask('Take it back?', `You get your ${d.price} credits back.`, 'Take it back', () => act(async () => { await api.delete(`/v1/tracks/${id}/review`); load.again(); session.refreshMe(); }));
  return html`<${Page} title="Get feedback" subtitle=${t?.title}><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(d) => html`
    <${Panel} className="offer"><div class="line top"><${Icon} g="Shield" size=${24} color="var(--warn)"/><span class="grow"><h2 class="h2">Team review</h2><p class="dim">A person from the Deivox team hears your whole song and writes to you about it.</p></span></div>
      ${d.running ? html`<div class="verdict"><p class="title">${d.running.status === 'taken' ? 'Someone is on it right now' : "It's in the line"}</p><p class="small">${left(d.running.dueAt)} at the most. If nobody gets to it, your ${d.price} credits come back by themselves.</p></div>${d.running.status === 'waiting' && html`<${TextAction} text="Take it back" color="var(--dim)" onClick=${() => off(d)}/>`}`
        : html`<ul class="gets"><li>Six parts, always the same ones: ${(d.looksAt.find((k) => k.id === d.kind) || d.looksAt[0]).parts.join(', ').toLowerCase()}</li><li>Moments in the song, marked where they are</li><li>The best thing about it, and the one thing to fix first</li><li>Signed by whoever wrote it, within ${d.hours} hours</li></ul>
          ${d.missed && html`<p class="small gold">Last time nobody got to it in time. Your ${d.missed.credits} credits are back.</p>`}
          ${d.why === 'full' ? html`<p class="small">The team has as many songs as it can hear in time. Try again tomorrow.</p>` : d.why === 'nobody' ? html`<p class="small">Nobody on the team can review this one right now.</p>` : d.credits < d.price ? html`<${Missing} cost=${d.price} have=${d.credits} where=${`/get-feedback/${id}`}/>`
            : html`<${Push} look="fame" text=${`Get a review for ${d.price} credits`} onClick=${() => order(d)}/><p class="small">You have ${grouped(d.credits)}.</p>`}`}
      <p class="small">${FAIR} It isn't a rating and counts for no chart.</p><//>
    ${d.done.map((r) => html`<${ReviewCard} key=${r.id} r=${r} t=${t} say/>`)}
    ${t && html`<${Panel}><div class="line top"><${Icon} g="Gem" size=${24} color="var(--on)"/><span class="grow"><h2 class="h2">Judges</h2><p class="dim">People like you, who hear it without your name. The first ten are free.</p></span></div><div class="pair low"><${Push} text="What they said" look="quiet" onClick=${() => session.open(`/feedback/${id}`)}/><${Push} text="Get more judges" onClick=${() => moreJudges(t)}/></div><//>`}
    ${him?.here && html`<${Panel} onClick=${() => session.open(`/listened/${id}`)}><div class="line top"><${Icon} g="Ear" size=${24} color="var(--accent)"/><span class="grow"><h2 class="h2">Barvis</h2><p class="dim">Automatic, and here in minutes.</p></span><${Icon} g="Right" size=${18} color="var(--dim)"/></div><//>`}<div class="tail"/>`}<//><//><//>`;
}

// The team's side ------------------------------------------------------------

const Waits = ({ r, trail, about }) => html`<div class="row"><${Cover} className="c54" path=${r.cover} seed=${r.trackId} peaks=${r.peaks}/><span class="grow"><span class="title cut">${r.title}</span><span class="small cut">${label(r.artist)}, ${clock(r.durationMs)}</span><span class="tiny cut">${about}</span></span>${trail}</div>`;
export function ReviewQueuePage({ params }) {
  useSession();
  const load = useLoad('team-reviews', () => api.get('/v1/team/reviews')), [tab, setTab] = useState(params?.get('tab') === 'shortlist' ? 1 : 0), front = useFront();
  // Back from writing one, or from giving it back.
  useEffect(() => { if (front && load.value) load.again(); }, [front]);
  const go = (r) => act(async () => { await api.post(`/v1/team/reviews/${r.id}/take`); session.open(`/review/${r.id}`); });
  const feature = (r) => act(async () => { await api.post('/v1/admin/feature', { trackId: r.trackId, on: true }); load.again(); session.say(`${r.title} is featured`); });
  const pass = (r) => act(async () => { await api.delete(`/v1/team/shortlist/${r.review.id}`); load.again(); });
  return html`<${Page} title="Team reviews"><${Tabs} options=${['To write', 'Shortlist']} selected=${tab} onSelect=${setTab}/><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(d) => (tab === 0 ? html`
    ${d.mine.length > 0 && html`<${Section} text="You have this one"/>${d.mine.map((r) => html`<${Waits} key=${r.id} r=${r} about=${`${left(r.dueAt)} left`} trail=${html`<${Push} small text="Go on" look="fame" onClick=${() => session.open(`/review/${r.id}`)}/>`}/>`)}`}
    ${d.waiting.length > 0 && html`<${Section} text="Waiting, the oldest first"/>${d.waiting.map((r, i) => html`<${Waits} key=${r.id} r=${r} about=${`${left(r.dueAt)} left`} trail=${html`<${Push} small text="Take it" look=${i ? 'quiet' : 'main'} disabled=${d.mine.length > 0} onClick=${() => go(r)}/>`}/>`)}<p class="small pad">These people paid to be heard. Take one when you have time for the whole song: it's yours for ${d.holdHours} hours, then it goes back into the line.</p>`}
    ${!d.mine.length && !d.waiting.length && html`<${Empty} g="Edit" title="Nothing to write" body="When an artist asks for a review, it shows up here for the whole team."/>`}`
    : d.shortlist.length ? html`<div class="shortlist">${d.shortlist.map((r) => html`<div key=${r.id}><${Waits} r=${r} about=${`Put up by ${label(r.review.by)}, ${ago(r.review.at)}`}/><div class="inset"><${ReviewCard} r=${r.review} t=${{ id: r.trackId, title: r.title, artist: r.artist, audio: r.audio, cover: r.cover, durationMs: r.durationMs }}/></div><div class="pair low pad">${session.me?.team > 1 && html`<${Push} text="Not this time" look="quiet" onClick=${() => pass(r)}/>`}${session.me?.canCurate && html`<${Push} text="Feature it" look="fame" icon="Award" onClick=${() => feature(r)}/>`}</div></div>`)}</div>`
      : html`<${Empty} g="Award" title="Nothing on the shortlist" body="Whoever writes a review can put the song up for featuring. It lands here, with the review beside it."/>`)}<//><//><//>`;
}

/** Hear it, and then write about it. What is written stays on this device until it is sent. */
export function WriteReviewPage({ id }) {
  useSession(); useStore(player);
  const load = useLoad(`write-${id}`, () => api.get(`/v1/team/reviews/${id}`)), [now, setNow] = useState(null);
  const d = now || load.value, key = `review:${id}`, on = player.current === key;
  const [f, set] = useState(() => keep.get(`review-${id}`) || { kind: null, marks: {}, words: {}, moments: [], best: '', fix: '', feature: false });
  const put = (more) => set((o) => { const n = { ...o, ...(typeof more === 'function' ? more(o) : more) }; keep.set(`review-${id}`, n); return n; });
  const [sending, setSending] = useState(false);
  useEvery(4000, async () => { if (on && player.playing && d && !d.form) { const r = await session.quietly(() => api.post(`/v1/team/reviews/${id}/ping`, { positionMs: Math.round(player.positionMs) })); if (r) setNow(r); } });
  useEffect(() => () => { if (player.current === key) player.stop(); }, []);
  if (!d) return html`<${Page} title="Review" close><${Scroll}><${Ready} load=${load}>${() => null}<//><//><//>`;
  const r = d.review, kind = f.kind || r.kind, form = d.form?.kinds.find((k) => k.id === kind), left_ = Math.max(0, r.needMs - r.heardMs);
  const toggle = () => (on ? player.toggle() : (player.track = null, player.queue = [], player.play(key, r.audio, null, r.durationMs)));
  const mark = () => put((o) => ({ moments: [...o.moments, { at: Math.round(player.positionMs), text: '' }].sort((a, b) => a.at - b.at) }));
  const giveBack = () => ask('Give it back?', 'It goes back into the line, for somebody else on the team.', 'Give it back', () => act(async () => { await api.delete(`/v1/team/reviews/${id}`); keep.set(`review-${id}`, null); session.back(); }));
  const missing = form && (form.parts.find((p) => !f.marks[p.id] || !(f.words[p.id] || '').trim())?.name || (!f.moments.some((m) => m.text.trim()) && 'A moment in the song') || (!f.best.trim() && 'The best thing') || (!f.fix.trim() && 'The one thing to fix'));
  const send = async () => {
    setSending(true);
    try {
      await api.post(`/v1/team/reviews/${id}`, { ...f, kind, moments: f.moments.filter((m) => m.text.trim()) });
      keep.set(`review-${id}`, null); player.stop(); session.back(); session.refreshMe(); session.say(`${label(r.artist)} has your review`);
    } catch (e) { session.say(session.trouble(e)); }
    setSending(false);
  };
  return html`<${Page} title=${r.title} subtitle=${`by ${label(r.artist)}, ${left(r.dueAt)} left`} close actions=${html`<${MoreMenu} items=${[['Give it back', giveBack]]}/>`}>
    <div class="pad col hearfirst"><div class="line"><${IconButton} g=${on && player.playing ? 'Pause' : 'Play'} label=${on && player.playing ? 'Pause' : 'Play'} size=${48} back="var(--up)" onClick=${toggle}/><div class="grow"><${Waveform} peaks=${r.peaks} seed=${r.trackId} played=${on ? player.progress : 0} onSeek=${form ? (x) => on && player.seek(x * player.durationMs) : undefined}/></div></div>
      <p class="line tiny num"><span>${clock(on ? player.positionMs : 0)}</span><span class="grow"/>${form ? html`<${TextAction} text=${`Mark ${clock(on ? player.positionMs : 0)}`} onClick=${mark}/>` : html`<span>${left_ > 0 ? `The page to write on opens in ${clock(left_)}` : ''}</span>`}<span>${clock(r.durationMs)}</span></p>${!form && html`<${Bar} value=${r.heardMs / Math.max(1, r.needMs)} color="var(--warn)"/>`}</div>
    <${Scroll} className="gaps">
      ${!form ? html`<${Panel}><p class="title">Hear all of it first</p><p class="dim">They paid to be heard. The clock runs while the song plays, and jumping ahead doesn't count.</p>${r.goingFor && html`<p class="small">What they were going for</p><p>${r.goingFor}</p>`}${r.lyrics && html`<p class="small">Lyrics</p><p class="lyrics">${r.lyrics}</p>`}<//>` : html`
        <div class="chips inset" role="radiogroup" aria-label="What kind of song">${d.form.kinds.map((k) => html`<button type="button" role="radio" key=${k.id} aria-checked=${k.id === kind} class=${cx('chip', k.id === kind && 'on')} onClick=${() => put({ kind: k.id })}>${k.name}</button>`)}</div>
        ${form.parts.map((p) => html`<${Panel} key=${p.id}><p class="title">${p.name}</p><p class="small">${p.ask}</p>
          <div class="choices" role="radiogroup" aria-label=${p.name}>${p.steps.map((s, i) => html`<button type="button" role="radio" key=${i} aria-checked=${f.marks[p.id] === i + 1} onClick=${() => put((o) => ({ marks: { ...o.marks, [p.id]: i + 1 } }))}><b class="stepn">${i + 1}</b><span class="grow">${s}</span>${f.marks[p.id] === i + 1 && html`<${Icon} g="Check" size=${18} color="var(--warn)"/>`}</button>`)}</div>
          <${Input} className="onraised" value=${f.words[p.id] || ''} onInput=${(v) => put((o) => ({ words: { ...o.words, [p.id]: v } }))} placeholder="About this song, in a sentence or two" max=${600} lines=${2} capitals/><//>`)}
        <${Panel}><p class="title">Moments</p><p class="small">At least one. Play the song and tap Mark up there when it comes.</p>${f.moments.map((m, i) => html`<div class="line" key=${i}><b class="num gold">${clock(m.at)}</b><div class="grow"><${Input} className="onraised" value=${m.text} onInput=${(v) => put((o) => ({ moments: o.moments.map((x, n) => (n === i ? { ...x, text: v } : x)) }))} placeholder="What happens there" max=${200} capitals/></div><${IconButton} g="Close" label="Take it out" size=${36} icon=${18} color="var(--dim)" onClick=${() => put((o) => ({ moments: o.moments.filter((x, n) => n !== i) }))}/></div>`)}<//>
        <${Panel}><p class="title">The best thing about it</p><${Input} className="onraised" value=${f.best} onInput=${(v) => put({ best: v })} placeholder="So they keep it" max=${600} lines=${2} capitals/><p class="title">The one thing to fix first</p><${Input} className="onraised" value=${f.fix} onInput=${(v) => put({ fix: v })} placeholder="Something they can do" max=${600} lines=${2} capitals/><//>
        <${SwitchRow} text="Put this up for featuring?" g="Award" on=${f.feature} about="It goes on the shortlist, with your review beside it. The artist sees that" onChange=${(x) => put({ feature: x })}/><div class="tail"/>`}<//>
    ${form && html`<div class="bottom"><${Push} look="fame" className="tall" text=${sending ? 'Sending' : missing ? `Still open: ${missing}` : `Send it to ${label(r.artist)}`} disabled=${!!missing || sending} onClick=${send}/></div>`}<//>`;
}
