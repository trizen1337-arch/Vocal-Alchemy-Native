// Judge for judge. You hear a song without knowing whose it is, give it three
// marks and a word, and your own song gets a pair of ears back.
import { html, useState, useEffect, useRef } from './vendor/preact.js';
import { session, useSession, useStore, useLoad, useEvery, api, q, isPhoto, ago, count, compact, clock, word, earName } from './core.js';
import { player } from './player.js';
import { cx, Icon, Push, TextAction, Page, Scroll, Empty, Ready, Section, Panel, MoreMenu, MenuRow, SheetBody, Cover, Waveform, PlayDisc, Input, Numbers, act } from './look.js';
import { SongRow, PersonRow } from './cards.js';
import { mark } from './feed.js';

export function JudgePage() {
  useSession();
  const [round, setRound] = useState({ at: 'start' });
  const desk = useLoad('judge-desk', () => api.get('/v1/judge/stats'));
  const next = async () => {
    setRound({ at: 'looking' });
    try { const a = (await api.post('/v1/judge/next')).assignment; setRound(a ? { at: 'hear', a } : { at: 'nothing' }); } catch (e) { session.say(session.trouble(e)); setRound({ at: 'start' }); }
  };
  useEffect(() => () => { if (player.current?.startsWith('judge:')) player.stop(); }, []);
  if (round.at === 'hear') return html`<${Hearing} key=${round.a.id} a=${round.a} onSkip=${next} onDone=${(v) => { setRound({ at: 'won', v }); desk.again(); session.refreshMe(); }}/>`;
  if (round.at === 'won') return html`<${Reveal} v=${round.v} again=${next}/>`;
  const d = desk.value;
  return html`<${Page} title="Judge" close actions=${html`<${TextAction} text="How it works" onClick=${() => howItWorks(!!d?.rank)}/>`}><${Scroll} className="center">
    ${round.at === 'nothing' ? html`<${Empty} g="Headphones" title="You've heard everything" body="Nothing new to judge right now. Look again in a while."/>` : html`<h2 class="h1 gotop">Hear one, get heard</h2><p class="dim gosub">${d?.rank ? 'Judge a song without knowing whose it is. Say something that helps, and someone judges yours.' : 'Judge a song without knowing whose it is. For every one you judge, someone judges yours.'}</p>
      <button type="button" class="go" aria-label="Go" disabled=${round.at !== 'start'} onClick=${next}><span class=${round.at === 'looking' ? 'looking' : ''}>${round.at === 'looking' ? 'Finding one' : 'Go'}</span></button>`}
    ${d && html`<div class="deskcol"><${Numbers} items=${[[String(d.credits), 'credits'], [String(d.today), 'judged today'], [compact(d.respect), 'respect']]}/>
      ${earName(d.rank) && html`<button type="button" class="deskrow tallrow" onClick=${() => howItWorks(true)}><${Icon} g="Gem" size=${22} color="var(--warn)"/><span class="grow"><span class="title gold">${earName(d.rank)}</span><span class="small">${d.rank === 'new' ? 'Your rank shows after ten ratings' : 'Your rank. Artists see it beside your words, never your name'}</span></span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>`}
      <button type="button" class="deskrow" onClick=${() => pickSong(desk.again)}>${d.judgeFor ? html`<${Cover} className="c48" path=${d.judgeFor.cover} seed=${d.judgeFor.id} peaks=${d.judgeFor.peaks}/>` : html`<span class="cover c48 walletspot"><${Icon} g="Wallet" color="var(--warn)"/></span>`}
        <span class="grow"><span class="title cut">${d.judgeFor?.title || 'Saving up credits'}</span><span class="small">${d.judgeFor ? 'Gets judged in return' : 'Pick a song to get judged in return'}</span></span><span class="title t14 accent">Change</span></button>
      ${d.unread > 0 && html`<button type="button" class="deskrow tallrow" onClick=${() => session.open('/feedback')}><${Icon} g="Comment" size=${20} color="var(--on)"/><span class="grow title t14">${count(d.unread, 'judge')} said something about your songs</span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>`}
      ${d.creditsToday >= d.dailyCap && html`<p class="small mid">You've earned today's ${d.dailyCap} credits. You can go on judging, for the love of it.</p>`}</div>`}<//><//>`;
}
/** What a judge's words brought, and what would have brought more. */
const wordsSaid = ({ kind, parts }) => ({
  useful: "That's something they can work with.", thin: `You talked about the ${parts?.[0] || 'song'}. Say what to change or keep about it, and it earns a credit.`, none: 'Write what to change or keep, and it earns a credit.',
  insult: 'That gives them nothing to work with, and it takes your rank down.', hate: 'That gives them nothing to work with, and it takes your rank down.', pasted: 'You wrote that on another song already. Say something about this one.',
  off: "Your words say one thing and your marks another, so there's no credit.", unread: 'If the artist finds it helpful, you get a credit for it.',
}[kind] || 'Name a part, like the hook or the mix, and say what to change or keep. That earns a credit.');
const howItWorks = (ranks) => session.show(({ close }) => html`<${SheetBody} title="How judging works"><div class="pad col">${[
  ['Headphones', "You hear a song with no name on it, so it's about the music and nothing else. Whose it was shows after you rate it."],
  ['Gem', 'New songs go first, whoever made them, to ten judges each. Nobody learns who judged them.'],
  ['Star', 'Bars is the writing, delivery is the voice, impression is whether it stays with you.'],
  ranks && ['Comment', 'The credit is for words that help: name a part of the song and say what to change or keep. Harsh is fine. Insults and copied words earn nothing.'],
  ranks && ['Trophy', 'What you write, how well you hear and what artists say about it make your rank. They see the rank and never your name.'],
  ['Like', ranks ? 'Artists mark what judges wrote as helpful or generic. A helpful one earns a credit too.' : 'Artists mark what judges wrote as helpful or generic. Helpful ones earn more, and their marks count for more.'],
].filter(Boolean).map(([g, text]) => html`<p class="line top dim" key=${g}><${Icon} g=${g} size=${20} color="var(--warn)"/><span>${text}</span></p>`)}<${Push} text="Got it" look="quiet" onClick=${close}/></div><//>`);
/** Which of your songs gets the ears you earn. */
const pickSong = (done) => session.show(({ close }) => {
  const songs = useLoad('mine-posted', async () => (await api.get(`/v1/users/${q(session.me.handle)}/tracks`)).tracks);
  const pick = (id) => { close(); act(async () => { await api.put('/v1/judge/for', { trackId: id }); done(); }); };
  return html`<${SheetBody} title="Who gets judged in return?"><div class="sheetlist"><${MenuRow} text="Save the credits up" g="Wallet" about="For a send to Hot, or more judges later" onClick=${() => pick(null)}/>
    <${Ready} load=${songs} rows=${3}>${(l) => l.filter((t) => session.isMe(t.artist) && !isPhoto(t) && !t.battleOnly && t.status === 'live').map((t) => html`<button type="button" class="row" key=${t.id} onClick=${() => pick(t.id)}><${Cover} className="c46" path=${t.cover} seed=${t.id} peaks=${t.peaks}/><span class="title cut">${t.title}</span></button>`)}<//></div><//>`;
});

function Hearing({ a, onSkip, onDone }) {
  useStore(player);
  const key = `judge:${a.id}`;
  const [heard, setHeard] = useState(a.heardMs || 0);
  const [m, setM] = useState({ bars: 0, delivery: 0, impression: 0 });
  const [words, setWords] = useState('');
  const [sending, setSending] = useState(false);
  const [skips, setSkips] = useState(a.skipsLeft);
  const [all, setAll] = useState(false);
  useEffect(() => { player.track = null; player.queue = []; player.play(key, a.audio, null, a.durationMs); }, []);
  // How far it was heard is the server's to say; here is only told where the song is.
  useEvery(3000, async () => { if (player.current === key) { const r = await session.quietly(() => api.post(`/v1/judge/${a.id}/ping`, { positionMs: Math.round(player.positionMs) })); if (r) setHeard(r.heardMs); } });
  const ready = heard >= a.needMs, set = m.bars > 0 && m.delivery > 0 && m.impression > 0, on = player.current === key;
  const skip = (why) => act(async () => { setSkips((await api.post(`/v1/judge/${a.id}/skip`, { why })).skipsLeft); player.stop(); onSkip(); });
  const rate = async () => { setSending(true); try { const v = await api.post(`/v1/judge/${a.id}/rate`, { ...m, comment: words.trim() }); player.stop(); onDone(v); } catch (e) { session.say(session.trouble(e)); setSending(false); } };
  return html`<${Page} title="Who is it?" subtitle="You'll see once you've rated it" close actions=${html`<${MoreMenu} items=${[[`Skip it, ${count(skips, 'skip')} left`, () => skip('skip')], ['I know this song', () => skip('heard_before')], ['The sound is broken', () => skip('bad_audio')], ["This isn't music", () => skip('not_music')], ["It's stolen", () => skip('stolen')], ["It's hateful or dangerous", () => skip('offensive')]]}/>`}>
    <${Scroll} className="center"><${Cover} big className="hearcover" seed=${a.id} peaks=${a.peaks} label=${player.playing ? 'Pause' : 'Play'} onClick=${player.toggle}><${PlayDisc} playing=${on && (player.playing || player.loading)} size=${70}/><//>
      <div class="hearwave"><${Waveform} peaks=${a.peaks} seed=${a.id} played=${on ? player.progress : 0} onSeek=${(f) => player.seek(f * player.durationMs)}/></div>
      <p class="line tiny num spread"><span>${clock(player.positionMs)}</span><span style=${ready ? 'color:var(--green)' : ''}>${ready ? 'Heard enough to rate it' : `Rate it after ${clock(a.needMs - heard)} more`}</span><span>${clock(a.durationMs)}</span></p>
      <${MarkSlider} label="Bars" value=${m.bars} onChange=${(v) => setM((o) => ({ ...o, bars: v }))}/><${MarkSlider} label="Delivery" value=${m.delivery} onChange=${(v) => setM((o) => ({ ...o, delivery: v }))}/><${MarkSlider} label="Impression" value=${m.impression} onChange=${(v) => setM((o) => ({ ...o, impression: v }))}/>
      <${Input} className="onbg" value=${words} onInput=${setWords} placeholder="What works, and what would make it better?" max=${500} lines=${2}/>
      ${a.wordsPay && html`<p class="small wordspay">Name a part and say what to change or keep. That earns the credit.</p>`}
      ${a.lyrics && html`<div class="lyricbox"><button type="button" class="line wide" aria-expanded=${all} onClick=${() => setAll(!all)}><${Icon} g="Lyrics" size=${17} color="var(--dim)"/><span class="title grow">Lyrics</span><${Icon} g=${all ? 'Up' : 'Down'} size=${18} color="var(--dim)"/></button>${all && html`<p class="lyrics">${a.lyrics}</p>`}</div>`}<//>
    <div class="bottom wide"><${Push} look="fame" className="tall" text=${sending ? 'Sending' : !ready ? 'Keep listening' : !set ? 'Set all three' : 'Rate it'} disabled=${!ready || !set || sending} onClick=${rate}/></div><//>`;
}
/** One mark, one to ten, with what it means in a word. Nothing is set until it is touched. */
export function MarkSlider({ label, value, onChange }) {
  const el = useRef(null), from = useRef(null);
  const at = (x) => { const r = el.current.getBoundingClientRect(); return Math.min(10, Math.max(1, 1 + Math.round(((x - r.left - 14) / (r.width - 28)) * 9))); };
  const keys = (e) => { const d = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1 }[e.key]; if (d) { e.preventDefault(); onChange(Math.min(10, Math.max(1, (value || 5) + d))); } };
  return html`<div class="mark"><p class="line"><span class="title grow">${label}</span><span class=${cx('title', value ? 'gold strong' : 'dim plainw')}>${value ? word(value) : 'Slide to rate'}</span>${value > 0 && html`<span class="small num">${value}</span>`}</p>
    <div class=${cx('track', value > 0 && 'set')} ref=${el} role="slider" tabindex="0" aria-label=${label} aria-valuemin="1" aria-valuemax="10" aria-valuenow=${value || undefined} aria-valuetext=${value ? word(value) : 'Not set'} onKeyDown=${keys}
      onPointerDown=${(e) => { from.current = e.clientX; el.current.setPointerCapture(e.pointerId); }} onPointerMove=${(e) => { if (from.current !== null && Math.abs(e.clientX - from.current) > 6) onChange(at(e.clientX)); }} onPointerUp=${(e) => { if (from.current !== null) onChange(at(e.clientX)); from.current = null; }} onPointerCancel=${() => { from.current = null; }}
      style=${`--v:${value ? (value - 1) / 9 : 0}`}><i/><b/></div></div>`;
}
function Reveal({ v, again }) {
  const fresh = useLoad('feedback-fresh', async () => (await api.get('/v1/judge/feedback?fresh=1')).feedback);
  const r = v.revealed, t = r.track || { id: r.trackId, title: r.title, artist: r.artist || {} }, song = v.creditsForSong, nothing = v.words && !v.creditsEarned && !song && !v.capReached;
  // Whose it was is new to the judge, so is whether they follow them.
  const who = useLoad(`user-${t.artist.handle}`, async () => (await api.get(`/v1/users/${q(t.artist.handle)}`)).user).value;
  const mine = fresh.value?.[0];
  return html`<${Page} title="Well done" close><${Scroll}><div class="earned">${nothing ? html`<p class="h1 gold">No credit this time</p>` : html`<p class="title dim">You've earned</p>`}${!nothing && html`<b>${song ? `+${song.listens} ${song.listens === 1 ? 'listen' : 'listens'}` : v.creditsEarned > 0 ? `+${v.creditsEarned} credit` : 'Respect'}</b>`}<p class="small">${song ? `for ${song.title}` : v.capReached ? "Today's credits are all in" : `You have ${v.credits} now`}</p>${v.words && html`<p class="dim wordssaid">${wordsSaid(v.words)}</p>`}</div>
      <p class="small mid">It was</p><div class="was"><${SongRow} track=${t}/><${PersonRow} person=${who || t.artist}/></div>
      ${mine && html`<${Section} text="And yours got this"/><${FeedbackCard} f=${mine} done=${fresh.again}/>`}<//>
    <div class="bottom wide"><${Push} text="Judge again" look="fame" className="tall" onClick=${again}/><${Push} text="That's it for now" look="quiet" onClick=${session.back}/></div><//>`;
}
/** What one judge thought: three words, what they wrote, and whether that was worth something. */
export function FeedbackCard({ f, done }) {
  const [m, set] = useState(f.mark || 0);
  const say = (helpful) => { set(helpful ? 1 : -1); mark(f.commentId, helpful, done); };
  return html`<${Panel}><a class="line plain" href=${`/track/${f.track.id}`}><${Cover} className="c44" path=${f.track.cover} seed=${f.track.id} peaks=${f.track.peaks}/><span class="grow"><span class="title cut">${f.track.title}</span><span class="small">${[earName(f.rank), ago(f.at)].filter(Boolean).join('  ·  ')}</span></span><b class="h1 gold">${f.score.toFixed(1)}</b></a>
    ${[['Bars', f.bars], ['Delivery', f.delivery], ['Impression', f.impression]].filter((x) => x[1] != null).map(([name, n]) => html`<p class="fact" key=${name}><span class="dim">${name}</span><span class=${cx('title', n >= 9 && 'gold')}>${word(n)}</span><span class="small">${n}</span></p>`)}
    ${f.body && html`<p>${f.body}</p>`}${f.commentId && f.body && (m === 0 ? html`<div class="pair low"><${Push} text="Generic" look="quiet" onClick=${() => say(false)}/><${Push} text="Helpful" icon="Heart" onClick=${() => say(true)}/></div>` : html`<p class="small">${m > 0 ? 'You found it helpful. The judge earned a credit for it.' : 'You found it generic.'}</p>`)}<//>`;
}
export function FeedbackScreen({ id }) {
  const load = useLoad(`feedback-${id || 'all'}`, async () => (await api.get(`/v1/judge/feedback?fresh=0${id ? `&track=${id}` : ''}`)).feedback);
  return html`<${Page} title="What judges said" subtitle=${id ? load.value?.[0]?.track?.title : null}><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => (l.length ? html`<p class="small mid">They don't see your name, and you don't see theirs.</p>${l.map((f) => html`<${FeedbackCard} key=${f.track.id + f.at + f.commentId} f=${f}/>`)}`
    : html`<${Empty} g="Gem" title="Nobody yet" body="A new song goes to ten judges first, as they come by. Judging others brings more." action="Judge now" look="fame" onAction=${() => session.open('/judge')}/>`)}<//><//><//>`;
}
