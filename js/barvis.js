// Barvis around the studio: the card, and the door to every place outside a
// song. What he hears and what he says is the app's own code (web/studio/ear);
// where a step leads stands here once more, as in the app's BarvisSocial.kt.
// He opens, and the tap is theirs: he never posts, sends, follows, blocks,
// deletes or spends.
import { html, useState, useEffect, useRef } from './vendor/preact.js';
import { session, useSession, useLoad, api, q, label } from './core.js';
import { player } from './player.js';
import { SheetBody, Push, IconButton, Input, cx } from './look.js';
import { studio } from './door.js';
import { ears, askDevice, locales } from './ears.js';
import { keepProblem } from './team.js';
import { lessonsOn, knowLessons } from './lessons.js';

let him = null;
/** He is fetched when he is first asked, so whoever never does pays nothing. */
export const load = () => (him ||= (async () => {
  const { id } = await (await fetch('/studio/build.json')).json(), at = `/studio/v/${id}/`;
  const [, table] = await Promise.all([
    import(`${at}barvis.js`),
    fetch(`${at}ear.bin`).then((r) => (r.ok ? r.arrayBuffer() : null)).catch(() => null),
    knowLessons().catch(() => null),
  ]);
  return globalThis.deivoxBarvis(table && new Int8Array(table), lessonsOn());
})().catch((e) => { him = null; throw e; }));

// The doors ---------------------------------------------------------------------

/** The one artist who is called that; the search with the name in it when there are several, or none. */
async function find(name, then) {
  const b = await load(), said = b.plain(name), found = (await api.get(`/v1/search?q=${q(name)}&in=artists`)).artists;
  const same = found.filter((p) => b.plain(p.handle) === said || b.plain(label(p)) === said), one = same.length === 1 ? same[0] : found.length === 1 && said.length >= 4 ? found[0] : null;
  if (one) then(one); else session.open(`/search?q=${encodeURIComponent(name)}`);
}
const yes = (say = null) => ({ say }), not = (why) => ({ not: why });
const go = (path, say) => { session.open(path); return yes(say); }, tab = (t, say) => { session.select(t); return yes(say); };
const to = (slot, none, path, say) => { const who = slot.trim().replace(/^@/, ''); if (!who) session.open(none); else session.call(() => find(who, (p) => session.open(path(p.handle)))); return yes(say); };
/** What is to be done in the song that opens next; whoever opens it takes it along. */
const inSong = (open) => { session.hideSheet(); Promise.resolve().then(open).catch(() => session.say("Couldn’t open Studio. Check your song before trying again.")); return yes(); };

/** What each act does, by its id in the app's Acts.kt. Acts that belong into a song have none here. */
export const DOORS = {
  feed: () => tab('feed'), studio: () => tab('studio'), discover: () => tab('discover'), me: () => tab('me'),
  search: (s) => go(s.trim() ? `/search?q=${encodeURIComponent(s.trim())}` : '/search'),
  person: (s) => to(s, '/search', (h) => `/u/${h}`),
  followers: () => (session.me ? go(`/follows/${session.me.handle}`) : tab('me', 'Your followers are on your page')),
  my_stats: () => go('/stats'), charts: () => go('/charts/songs'), crew_clash: () => go('/charts/crews'), battles: () => go('/battles'), contests: () => go('/contests'), beats: () => go('/beats'), beat_day: () => go('/beatday'), crews: () => go('/crews'),
  chats: () => go('/chats'), chat: (s) => to(s, '/chats', (h) => `/chat/${h}`), activity: () => go('/activity'), judge: () => go('/judge'), feedback: () => go('/feedback'), listened: () => { session.hideSheet(); said(); return yes(); }, career: () => go('/career'), radio: (s = '') => go(s.trim() ? `/station/${encodeURIComponent(`say:${s.trim()}`)}` : '/radio'),
  music_play: () => { if (!player.about) return go('/radio'); if (!player.playing) player.toggle(); return yes(); },
  music_pause: () => { if (player.playing) player.toggle(); return yes(); }, music_next: () => { player.skip(1); return yes(); },
  featured: () => go('/featured'), playlists: () => go('/playlists?by=artists'), collabs: () => go('/collabs'), edit_profile: () => go('/edit-page'), settings: () => go('/settings'),
  studio_settings: () => { session.hideSheet(); studio.settings(); return yes(); },
  membership: () => go('/membership'), security: () => go('/security'), blocked: () => go('/blocked'), report_problem: () => go('/problem'), credits_page: () => go('/credits'),
  new_song: (_, steps) => inSong(() => studio.bare(null, steps())), write: (_, steps) => inSong(() => studio.write(steps())), make_beat: () => { session.hideSheet(); studio.makeBeat(); return yes(); },
  open_song: (s, steps) => inSong(async () => {
    const name = s.trim();
    if (!(await studio.openSong(name, steps()))) {
      session.select('studio');
      session.say("Couldn't open a unique local song. Select it in Studio.");
    }
  }),
  what_now: () => tab('studio'),
  post_song: () => go('/post'), post_photo: () => go('/photo'), share_beat: () => go('/post-beat'), start_battle: (s) => to(s, '/verse?call=', (h) => `/verse?call=${h}`),
  new_collab: (s) => to(s, '/collab/new', (h) => `/collab/new?with=${h}`), new_crew: () => go('/crew-new'), new_room: () => go('/room-new?kind=private'),
  // Theirs to tap.
  send_to_hot: () => tab('me', 'Open the song and tap “Send to Hot”'), delete_post: () => tab('me', 'Open the song, tap ⋮ and then “Delete”'), delete_song: () => tab('studio', 'Tap ⋮ on the song and then “Delete…”'),
  delete_account: () => go('/settings', "“Delete my account” is at the very bottom. It can't be undone"), sign_out: () => go('/settings', '“Sign out” is near the bottom'),
  send_message: (s) => to(s, '/chat-new', (h) => `/chat/${h}`, "Write it here. I don't send anything myself"), follow: (s) => to(s, '/search', (h) => `/u/${h}`, 'Tap “Follow” on their page'),
  block: (s) => to(s, '/search', (h) => `/u/${h}`, 'Tap ⋮ on their page, then “Block” or “Report”'),
};
/** What he said about the last song he listened to, or how he gets to hear one. */
const said = () => session.call(async () => {
  const him = await api.get('/v1/barvis').catch((e) => { if (e.status === 404) return { here: false }; throw e; });
  if (!him.here) session.open('/feedback');
  else if (him.off) { session.open('/settings'); session.say('You switched my listening off. “Barvis listens to my songs” turns it back on'); }
  else if (him.latest) session.open(`/listened/${him.latest.trackId}`);
  else if (him.next === 'members') { session.open('/membership'); session.say('I listen to every song a member posts'); }
  else { session.open('/post'); session.say("I haven't heard a song of yours yet. Post one and I listen"); }
});
/** What works without an account, as in the app. */
const FREE = new Set(['studio', 'new_song', 'write', 'make_beat', 'open_song', 'studio_settings', 'report_problem', 'credits_page', 'delete_song', 'what_now', 'music_pause', 'music_next']);

/** Does the steps and says what became of them. */
export async function run(steps) {
  const b = await load();
  let waiting = ''; // Scoped to this dispatch, even when Studio starts asynchronously.
  return b.run(steps, (s) => {
    if (s.inSong) return null;
    if (!session.signedIn && !FREE.has(s.id)) { session.open('/account'); return not('That needs an account. You can join or sign in here'); }
    return DOORS[s.id](s.slot, () => waiting);
  }, (rest) => { waiting = b.pack(rest); });
}
/** From inside a song: it has been left, and this comes now. */
export async function goOn(packed) { const b = await load(), d = await run(b.unpack(packed)); if (d.not || d.say) session.say(d.not || d.say); }
/** A line he got wrong, on its way to whoever runs Deivox. They said yes to it. */
export const missed = (m) => keepProblem(m);

/** Opens a lesson or the guided first recording. Never advertises a switched-off lesson. */
async function openTutorial(id, kind = 'tutorial') {
  if (kind === 'guide' || id === 'first_recording') {
    const { default: studio } = await import('./studio/studio.js');
    try { return await studio.openGuide(id); } catch { session.say("Studio couldn't open. Check your connection and try again."); return false; }
  }
  if (!lessonsOn()) { session.say("That tutorial isn't switched on in this build."); return false; }
  const lesson = /^lesson_(.+)$/.exec(id)?.[1];
  if (!lesson) return false;
  session.open(`/lessons/${encodeURIComponent(lesson)}`);
  return true;
}

// The card -------------------------------------------------------------------------

let last = null;
export function BarvisCard({ close, listening = false, how = null }) {
  useSession();
  const [b, setB] = useState(null), [words, setWords] = useState(''), [reply, setReply] = useState(null), [trouble, setTrouble] = useState(null), [lit, setLit] = useState(false), [miss, setMiss] = useState(null), [thanks, setThanks] = useState(false);
  const [heard, setHeard] = useState([]), [language, setLanguage] = useState(ears.language);
  const box = useRef(null);
  const names = useLoad('barvis-names', async () => {
    if (!session.signedIn || !session.me) return [];
    const [f, c] = await Promise.all([api.get(`/v1/users/${q(session.me.handle)}/following`), api.get('/v1/chats').catch(() => ({ chats: [] }))]);
    return (session.barvisNames = [...new Set([...f.users, ...c.chats.map((x) => x.dm).filter(Boolean)].flatMap((p) => [p.handle, p.displayName]).filter(Boolean))]);
  }).value || [];
  const newest = useLoad('barvis-newest', () => studio.newest().catch(() => null)).value ?? null;
  useEffect(() => { askDevice(); load().then(setB, () => setTrouble("He can't be fetched right now. Check your connection")); return () => ears.stop(); }, []);
  useEffect(() => { if (b) { if (how) setReply(b.explain(how)); else if (listening && ears.here) listen(); else box.current?.querySelector('input')?.focus(); } }, [b]);
  const done = (d) => { if (d.not) { setTrouble(d.not); setReply(null); } else { close(); if (d.say) session.say(d.say); } };
  const act = async (steps) => done(await run(steps));
  const tutorial = async (id, kind) => {
    if (await openTutorial(id, kind)) close();
    else setTrouble(kind === 'guide' ? "That guide isn't available here." : "That tutorial isn't available here.");
  };
  const choose = (c) => {
    if (c.tutorial) tutorial(c.tutorial, 'tutorial');
    else if (c.guide) tutorial(c.guide, 'guide');
    else if (c.how) setReply(b.explain(c.how));
    else act(c.steps);
  };
  const ask = (line, speech = false) => {
    if (!line.trim() || !b) return;
    setTrouble(null); setMiss(null); setThanks(false);
    if (!speech) setHeard([]);
    if (speech && !b.spoken) {
      setTrouble('Refresh to load speech commands, or type instead.');
      return;
    }
    const r = speech ? b.spoken(line, names, newest) : b.reply(line, 'app', names, newest, false);
    last = { line: line.trim(), took: r.took };
    if (r.tutorial) tutorial(r.tutorial, 'tutorial');
    else if (r.guide) tutorial(r.guide, 'guide');
    else if (r.go.length) act(r.go); else setReply(r);
  };
  const listen = () => {
    player.stop(); setHeard([]); setWords(''); setReply(null); setTrouble(null); setMiss(null); setLit(true);
    ears.listen(s => setWords(s.slice(0, 300)), s => {
      setLit(false);
      setWords(s.slice(0, 300));
      setHeard([s, ...ears.alternatives].filter(x => x.length <= 300));
      if (s.length > 300) setTrouble('Too long. Try a shorter command.');
      else ask(s, true);
    }, why => { setLit(false); setTrouble(why); });
  };
  const sayMiss = () => { missed(b.miss(miss.line, 'app', miss.took)); setMiss(null); setThanks(true); last = null; };
  const examples = b && !lit && (reply?.examples || (!reply && !trouble));
  return html`<${SheetBody} title="Barvis"><div class="barvis" ref=${box}>
    <${Input} value=${words} onInput=${value => {
      if (lit) { ears.stop(); setLit(false); }
      setHeard([]); setWords(value); setReply(null); setTrouble(null);
    }} max=${300} placeholder=${lit ? 'Listening…' : b?.asks || 'Where to, or what do you need?'} onDone=${() => !lit && ask(words, heard.length > 0)}
      trail=${html`${words && !lit && html`<${IconButton} g="Close" label="Clear the words" size=${40} icon=${16} color="var(--dim)" onClick=${() => { setHeard([]); setWords(''); setReply(null); setTrouble(null); setMiss(null); box.current?.querySelector('input')?.focus(); }}/>`}${ears.here && html`<${IconButton} g=${lit ? 'Pause' : 'Record'} label=${lit ? 'Done speaking' : 'Speak'} size=${42} icon=${21} color=${lit ? 'var(--on)' : 'var(--accent)'} onClick=${() => (lit ? ears.enough() : listen())}/>`}`}/>
    ${lit && ears.note && html`<p class="small">${ears.note}</p>`}
    ${trouble && html`<p class="barvissaid">${trouble}</p>`}
    ${reply && html`${reply.title && html`<p class="title">${reply.title}</p>`}<p class="barvissaid">${reply.text}</p>
      <div class="barvisways">${reply.buttons.map((c) => html`<${Push} key=${c.label} text=${c.label} look=${c.main ? 'main' : 'quiet'} onClick=${() => choose(c)}/>`)}</div>`}
    ${!lit && words.trim() && !reply && html`<${Push} text="Ask Barvis" onClick=${() => ask(words, heard.length > 0)}/>`}
    ${!lit && ears.here && html`<div class="barvistry">
      <label class="small">Speech <select class="chip" aria-label="English speech region" value=${language}
        onChange=${e => { ears.language = e.target.value; setLanguage(ears.language); }}>
        ${locales.map(tag => html`<option value=${tag}>${tag}</option>`)}
      </select></label>
      ${(heard.length > 0 || trouble) && html`<button class="chip" onClick=${listen}>Try again</button>`}
    </div>`}
    ${!lit && heard.length > 1 && html`<div class="barvisways">
      <p class="small">Did you say one of these?</p>
      ${heard.filter(x => x !== words).map(x => html`<${Push} text=${x} look="quiet" onClick=${() => { setWords(x); ask(x, true); }}/>`)}
    </div>`}
    ${examples && html`<div class="barvistry">${b.examples.map((e) => html`<button type="button" class="chip" key=${e} onClick=${() => { setWords(e); ask(e); }}>${e}</button>`)}</div>`}
    ${thanks ? html`<p class="small">Thank you. He learns from it</p>` : miss ? html`<p>Send “${miss.line}” to the people who make Deivox, so he learns it? Only this line and what he made of it go out.</p><div class="pair low"><${Push} text="Send it" onClick=${sayMiss}/><${Push} text="No" look="quiet" onClick=${() => { setMiss(null); last = null; }}/></div>`
      : last && !lit && html`<button type="button" class="barvismiss small" onClick=${() => setMiss(last)}>${!reply && !trouble ? `“${last.line.slice(0, 40)}” wasn't what I meant` : "That's not what I meant"}</button>`}
  </div><//>`;
}
/** Up from the bottom. [listening] starts with the microphone lit, [how] with what he knows about that. */
export const askBarvis = (listening = false, how = null) => session.show(({ close }) => html`<${BarvisCard} close=${close} listening=${listening} how=${how}/>`);
