// One player for everything, so music goes on while you look around. Songs are
// Ogg Opus, as the Android app sends them up. Safari plays that from iOS 18.4;
// for an older one the same sound is put in the wrapper it does know (caf.js).
import { Store, api, session, keep, names, label } from './core.js';
import { oggToCaf } from './caf.js';

/** What makes it a listen: this much of it really heard, or half of something shorter than twice that. */
const HEARD = 5000;
const SILENCE = 'data:audio/wav;base64,UklGRiQAAABXQVZFZm10IBAAAAABAAEAQB8AAIA+AAACABAAZGF0YQAAAAA=';

export const playsOgg = (() => { try { return !keep.get('caf') && !!document.createElement('audio').canPlayType('audio/ogg; codecs=opus'); } catch { return false; } })();

/** The parts of a song that a list needs after the page was loaded again. */
const slim = ({ id, kind, title, artist, feats, guests, durationMs, audio, cover, peaks, explicit, sound, writing, youLiked, likes, canFinish, slot, beat }) => ({ id, kind, title, artist, feats, guests, durationMs, audio, cover, peaks, explicit, sound, writing, youLiked, likes, canFinish, slot, beat });
const LAST = 60;
/** Any order, every one as likely (Fisher and Yates). */
export function shuffled(list, random = Math.random) { const out = [...list]; for (let i = out.length - 1; i > 0; i--) { const j = Math.floor(random() * (i + 1)); [out[i], out[j]] = [out[j], out[i]]; } return out; }

class Player extends Store {
  el = null;
  current = null;
  about = null;
  playing = false;
  loading = false;
  positionMs = 0;
  durationMs = 0;
  heardMs = 0;
  track = null;
  queue = [];
  #turn = 0;
  #url = null;
  #last = 0;
  #counted = null;

  #element() {
    if (this.el) return this.el;
    const a = (this.el = new Audio());
    a.preload = 'auto';
    const same = (f) => () => { if (this.current && a.src !== SILENCE) { f(); this.emit(); } };
    a.addEventListener('playing', same(() => { this.playing = true; this.loading = false; this.#last = a.currentTime; this.#state(); this.#save(); this.#ahead(); }));
    a.addEventListener('pause', same(() => { this.playing = false; this.#state(); }));
    a.addEventListener('waiting', same(() => { this.loading = true; }));
    a.addEventListener('durationchange', same(() => { if (isFinite(a.duration) && a.duration > 0) this.durationMs = a.duration * 1000; }));
    a.addEventListener('timeupdate', same(() => {
      const d = a.currentTime - this.#last;
      this.#last = a.currentTime;
      if (d > 0 && d < 2) this.heardMs += d * 1000;
      this.positionMs = a.currentTime * 1000;
      this.#count();
      if (Math.abs(this.positionMs - this.#saved) > 5000) { this.#saved = this.positionMs; this.#save(); }
    }));
    a.addEventListener('ended', same(() => { this.#finished(); this.playing = false; this.heardMs = 0; this.#counted = null; this.onEnded(); }));  // played again, it counts again
    a.addEventListener('error', same(() => { if (this.loading || this.playing) this.#fail(); }));
    return a;
  }
  #fail() { this.playing = this.loading = false; session.say(navigator.onLine === false ? "Can't reach Deivox right now" : "That one didn't play. Try again"); this.emit(); }

  get progress() { return this.durationMs ? Math.min(1, this.positionMs / this.durationMs) : 0; }

  /** Plays [path] as [key]. [about] is what the lock screen says; without it nothing is shown there. */
  async play(key, path, about, lengthMs = 0) {
    const a = this.#element();
    const turn = ++this.#turn;
    a.pause();
    Object.assign(this, { current: key, about, playing: false, loading: true, positionMs: 0, durationMs: lengthMs, heardMs: 0 });
    this.#last = 0;
    this.#media();
    this.emit();
    if (this.#url) { URL.revokeObjectURL(this.#url); this.#url = null; }
    try {
      if (playsOgg || path.startsWith('blob:')) a.src = path;
      else {
        // An iPhone lets a sound start only from a tap. This tap starts a silent one; the song takes its place when it is here.
        a.src = SILENCE;
        const open = a.play().catch(() => {});
        const r = await fetch(path);
        if (!r.ok) throw new Error('no sound');
        const caf = oggToCaf(new Uint8Array(await r.arrayBuffer()));
        await open;
        if (turn !== this.#turn) return;
        this.#url = URL.createObjectURL(new Blob([caf], { type: 'audio/x-caf' }));
        a.src = this.#url;
      }
      await a.play();
    } catch (e) {
      if (turn !== this.#turn || e.name === 'AbortError') return;
      if (e.name === 'NotAllowedError') { this.loading = this.playing = false; this.emit(); } else this.#fail();
    }
  }
  toggle = () => {
    if (this.#cold) return this.#wake();
    const a = this.#element();
    if (this.playing || this.loading) { a.pause(); this.playing = this.loading = false; } else a.play().catch(() => this.#fail());
    this.emit();
  };
  seek = (ms) => { if (this.#cold) { this.positionMs = ms; return this.emit(); } const a = this.#element(); if (!this.durationMs) return; a.currentTime = Math.max(0, Math.min(ms, this.durationMs - 50)) / 1000; this.#last = a.currentTime; this.positionMs = ms; this.emit(); };
  stop = () => {
    this.#turn++;
    this.el?.pause();
    Object.assign(this, { current: null, about: null, playing: false, loading: false, positionMs: 0, durationMs: 0, track: null, queue: [], onAir: false, station: null, why: {} });
    this.#cold = false; this.#before = null; this.#jumped = [];
    keep.set('playing', null);
    if ('mediaSession' in navigator) { navigator.mediaSession.metadata = null; navigator.mediaSession.playbackState = 'none'; }
    this.emit();
  };

  // Songs --------------------------------------------------------------------

  /** Plays [t], or pauses it if it is the one playing. The rest of [from] follows. With [end] it stops when they are over, whatever is chosen. */
  song = (t, from = [t], { end = false } = {}) => {
    if (this.current === t.id) return this.toggle();
    if (!t.audio) return undefined;
    this.onAir = false; this.station = null; this.why = {}; this.#end = end || !t.artist?.id;
    const songs = from.filter((x) => x.audio);
    this.#before = null;
    this.queue = songs;
    if (this.shuffle) this.#mix(t.id);
    return this.#start(t);
  };
  #end = false;
  /** Plays [t] from so many seconds on. */
  songAt = async (t, s) => { if (this.current !== t.id) await this.song(t); else if (!this.playing) this.toggle(); if (this.current === t.id) this.seek(s * 1000); };
  /** Whether what's playing goes on by itself: Deivox Radio, or a station beside it. */
  onAir = false;
  /** The station that is on: {key, name, about, by}. Null for the one line that is the same for everybody. */
  station = null;
  /** Why a song is on, by its id, as the server says it. */
  why = {};
  /** Tunes in, or pauses. Starts with what is on now, or with [from] of the [line]. */
  tuneIn = (line, from, why = {}) => {
    const songs = line.filter((x) => x.audio), first = from || songs[0];
    if (!first) return undefined;
    if (this.onAir && !this.station && (!from || this.current === first.id)) return this.toggle();
    this.onAir = true; this.station = null; this.why = why; this.#before = null;
    this.queue = songs;
    if (this.current !== first.id) return this.#start(first);
    this.emit();
    return this.playing ? undefined : this.toggle();
  };
  /** Tunes in to a station, or pauses it. [got] is what the server gave for it, if a page has that already. */
  tuneTo = async (key, got = null, from = null) => {
    if (this.onAir && this.station?.key === key && (!from || this.current === from.id)) return this.toggle();
    const turn = ++this.#asked, r = got || (await session.call(() => api.get(`/v1/radio/station?key=${encodeURIComponent(key)}`)));
    if (!r || turn !== this.#asked) return undefined;
    const songs = r.line.filter((x) => x.audio);
    if (!songs.length) return session.say('Nothing to play on this one yet');
    Object.assign(this, { onAir: true, station: r.station, why: r.why || {}, queue: songs });
    this.#before = null; this.#heard = []; this.#jumped = [];
    const first = from || songs[0];
    if (this.current !== first.id) return this.#start(first);
    this.emit();
    return this.playing ? undefined : this.toggle();
  };
  #asked = 0;
  /** What was on lately, and what was skipped after a moment. Both stay here and go along with the next question, so that a station doesn't repeat itself. */
  #heard = [];
  #jumped = [];
  /** More of what is on, put after what is there. Asked for ahead of time, so that no gap is heard. */
  #fetching = false;
  async #ahead() {
    if (!this.onAir || this.#fetching || this.at < this.queue.length - 3) return;
    this.#fetching = true;
    const { station } = this;
    try {
      const last = [...new Set([...this.#heard, ...this.queue.map((x) => x.id)])].slice(-LAST);
      const r = await session.quietly(() => api.get(station ? `/v1/radio/station?key=${encodeURIComponent(station.key)}&not=${last.join(',')}${this.#jumped.length ? `&skip=${this.#jumped.slice(-5).join(',')}` : ''}` : '/v1/radio'));
      if (!r || !this.onAir || this.station?.key !== station?.key) return;
      const here = new Set(this.queue.map((x) => x.id)), more = r.line.filter((x) => x.audio && !here.has(x.id));
      this.why = { ...this.why, ...r.why };
      // What is long over goes, or a day of radio would all stay in here.
      this.queue = [...this.queue.slice(Math.max(0, this.at - 20)), ...more];
      this.emit();
    } finally { this.#fetching = false; }
  }
  /** The line is played: what is on by now comes after it. */
  async #stayTuned() {
    await this.#ahead();
    if (!this.onAir) return;
    const next = this.queue[this.at + 1] || this.queue.find((x) => x.id !== this.current);
    if (!next) { this.positionMs = 0; this.emit(); return; }
    this.#start(next);
  }

  // The list ------------------------------------------------------------------

  shuffle = keep.get('shuffle', false);
  /** 'off', 'all' or 'one'. */
  repeat = keep.get('repeat', 'off');
  /** When a list is over, whether songs like the last one follow. */
  goOn = keep.get('goon', true);
  setGoOn = (on) => { this.goOn = on; keep.set('goon', on); this.emit(); };
  /** The list as it was before it was mixed. */
  #before = null;
  #mix(id) {
    this.#before = [...this.queue];
    const i = this.queue.findIndex((x) => x.id === id);
    // Started from a list, all of it is mixed behind the song; in the middle of one, what is over stays over.
    this.queue = [...this.queue.filter((x) => x.id === id), ...shuffled(this.queue.filter((_, k) => k !== i))];
  }
  setShuffle = (on) => {
    if (on === this.shuffle) return;
    this.shuffle = on; keep.set('shuffle', on);
    if (this.onAir) { /* a station is mixed already */ } else if (on) this.#mix(this.current);
    else if (this.#before) {
      // As it was, with what was put in or taken out since.
      const now = new Set(this.queue.map((x) => x.id)), had = new Set(this.#before.map((x) => x.id));
      this.queue = [...this.#before.filter((x) => now.has(x.id)), ...this.queue.filter((x) => !had.has(x.id))]; this.#before = null;
    }
    this.#save(); this.emit();
  };
  setRepeat = (how = { off: 'all', all: 'one', one: 'off' }[this.repeat]) => { this.repeat = how; keep.set('repeat', how); this.emit(); };
  /** What comes next, in order. */
  get next() { const i = this.at; return i < 0 ? [] : this.queue.slice(i + 1); }
  /** Puts [t] right after what is on, or at the end. With nothing on, it plays. */
  add = (t, soon = false) => {
    if (!t.audio || this.current === t.id) return;
    if (!this.track) { this.song(t); return; }
    const rest = this.queue.filter((x) => x.id !== t.id), i = rest.findIndex((x) => x.id === this.current);
    // Somebody chose this one, whatever list it was found in.
    rest.splice(soon ? i + 1 : rest.length, 0, { ...t, slot: undefined });
    this.queue = rest; this.#save(); this.emit();
    session.say(soon ? `${t.title} plays next` : `${t.title} is in the queue`);
  };
  drop = (id) => { if (id === this.current) return; this.queue = this.queue.filter((x) => x.id !== id); this.#before = this.#before?.filter((x) => x.id !== id) ?? null; this.#save(); this.emit(); };
  /** Moves a song that is still to come by so many places. */
  move = (id, by) => {
    const i = this.queue.findIndex((x) => x.id === id), to = Math.max(this.at + 1, Math.min(this.queue.length - 1, i + by));
    if (i <= this.at || to === i) return;
    const all = [...this.queue], [t] = all.splice(i, 1); all.splice(to, 0, t); this.queue = all; this.#save(); this.emit();
  };
  clearNext = () => { this.queue = this.queue.slice(0, this.at + 1); this.#before = null; this.#save(); this.emit(); };
  /** Goes to a song of the list. */
  jump = (id) => { const t = this.queue.find((x) => x.id === id); if (t) { if (this.current === id) this.toggle(); else this.#start(t); } };

  // Kept for the next visit --------------------------------------------------------

  /** Whether what is shown was on the last time, and waits for a tap: nothing is fetched and nothing sounds before that. */
  #cold = false;
  #save() {
    if (!this.track || !this.track.artist?.id) { keep.set('playing', null); return; }
    const i = Math.max(0, this.at);
    keep.set('playing', { who: session.me?.id, id: this.current, at: Math.round(this.positionMs), onAir: this.onAir, station: this.station, end: this.#end, queue: this.queue.slice(Math.max(0, i - 5), i + 40).map(slim) });
  }
  #saved = 0;
  /** Brings back what was on, still. */
  restore = () => {
    const x = keep.get('playing');
    if (this.current || !x || !session.me || x.who !== session.me.id) return;
    const t = x.queue?.find((y) => y.id === x.id);
    if (!t) return;
    Object.assign(this, { queue: x.queue, track: t, current: t.id, about: { title: t.title, artist: names(t), cover: t.cover }, durationMs: t.durationMs, positionMs: x.at || 0, onAir: !!x.onAir, station: x.station ?? null });
    this.#end = !!x.end; this.#cold = true;
    this.emit();
  };
  async #wake() {
    const at = this.positionMs, t = this.track;
    this.#cold = false;
    await this.#start(t);
    if (this.current === t.id && at > 3000 && at < t.durationMs - 5000) this.seek(at);
  }
  #start(t) {
    // Gone within half a minute, a station takes it as "not like this, for now".
    const was = this.track;
    if (this.onAir && was && was.id !== t.id && !this.#over) { if (this.positionMs < 30_000) this.#jumped = [...this.#jumped, was.id].slice(-5); }
    this.#over = false; this.#cold = false;
    if (this.onAir) this.#heard = [...this.#heard.filter((x) => x !== t.id), t.id].slice(-LAST);
    this.track = t;
    this.#counted = null;
    return this.play(t.id, t.audio, { title: t.title, artist: names(t), cover: t.cover }, t.durationMs);
  }
  /** Whether the last one ended by itself. */
  #over = false;
  beat = (b) => { const key = `beat:${b.id || ''}`; if (this.current === key) return this.toggle(); this.track = null; this.queue = []; this.onAir = false; this.station = null; this.#cold = false; return b.audio && this.play(key, b.audio, { title: b.title, artist: label(b.by), cover: b.cover }, b.durationMs); };
  /** Something sent in a chat. */
  sent = (a) => (a.kind === 'beat' ? this.beat(a) : this.song({ id: a.id, title: a.title, artist: a.by || {}, durationMs: a.durationMs, audio: a.audio, cover: a.cover }));
  get at() { return this.queue.findIndex((t) => t.id === this.current); }
  get hasNext() { const i = this.at; return this.onAir || (i >= 0 && (i < this.queue.length - 1 || this.repeat === 'all' || (this.goOn && !this.#end))); }
  skip = (by) => {
    const i = this.at, t = i < 0 ? null : this.queue[i + by];
    if (t) { this.#start(t); this.#ahead(); return true; }
    if (this.onAir && by > 0) { this.#stayTuned(); return true; }
    if (i >= 0 && this.repeat === 'all' && this.queue.length > 1) { this.#start(this.queue[by > 0 ? 0 : this.queue.length - 1]); return true; }
    return by > 0 && i >= 0 && this.repeat !== 'all' && this.#onward();
  };
  /** The list is over: goes on with songs like the last one, when that is wanted. */
  #onward() {
    const t = this.track;
    if (!this.goOn || this.#end || !t?.artist?.id || !session.signedIn) return false;
    const turn = ++this.#asked, done = this.queue.map((x) => x.id);
    session.quietly(() => api.get(`/v1/radio/station?key=song:${t.id}&not=${done.slice(-LAST).join(',')}`)).then((r) => {
      const more = (r?.line || []).filter((x) => x.audio && !done.includes(x.id));
      if (turn !== this.#asked || this.current !== t.id) return;
      if (!more.length) { this.positionMs = 0; this.emit(); return; }
      Object.assign(this, { onAir: true, station: r.station, why: r.why || {}, queue: [...this.queue.slice(-20), ...more] });
      this.#before = null; this.#heard = done.slice(-LAST);
      this.#over = true;
      this.#start(more[0]);
    });
    return true;
  }
  onEnded() {
    this.#over = true;
    // Where feeds stay plain, the next song waits for a tap (FEED_NEEDS_AGE, ages.js on the server).
    if (session.me?.plain && this.repeat !== 'one') { this.#over = false; this.positionMs = 0; this.emit(); return; }
    if (this.repeat === 'one' && this.track) { this.el.currentTime = 0; this.#last = 0; this.positionMs = 0; this.el.play().catch(() => this.#fail()); this.emit(); return; }
    if (!this.skip(1)) { this.#over = false; if (this.repeat === 'all' && this.track) { this.el.currentTime = 0; this.#last = 0; this.el.play().catch(() => this.#fail()); } this.positionMs = 0; this.emit(); }
  }

  /** Counted once it was really heard, not for a tap past it, a pause or a slow line. */
  #count() {
    const t = this.track;
    if (!t || this.current !== t.id || this.#counted === t.id || !session.signedIn) return;
    const enough = t.durationMs > 0 && t.durationMs < 2 * HEARD ? t.durationMs / 2 : HEARD;
    if (this.heardMs < enough) return;
    this.#counted = t.id;
    listens.add(t);
  }

  /** Heard to the end, or nearly: says so, once the listen itself is there. */
  async #finished() {
    const t = this.track, heardMs = Math.round(this.heardMs);
    if (!t?.canFinish || this.current !== t.id || (t.slot && t.slot !== 'organic') || !t.durationMs || heardMs < t.durationMs * 0.9 || !session.signedIn) return;
    await session.quietly(async () => { await listens.send(); await api.post(`/v1/tracks/${t.id}/finish`, { heardMs }); });
  }

  // The lock screen ----------------------------------------------------------

  #media() {
    const m = navigator.mediaSession;
    if (!m) return;
    m.metadata = this.about ? new MediaMetadata({ title: this.about.title || 'Deivox', artist: this.about.artist || '', artwork: this.about.cover ? [{ src: this.about.cover, sizes: '1080x1080' }] : [{ src: '/icons/icon-512.png', sizes: '512x512', type: 'image/png' }] }) : null;
    const on = (what, f) => { try { m.setActionHandler(what, f); } catch { /* not known here */ } };
    on('play', () => this.toggle());
    on('pause', () => this.toggle());
    on('nexttrack', this.about ? () => this.skip(1) : null);
    on('previoustrack', this.about ? () => { if (this.positionMs > 4000) this.seek(0); else this.skip(-1); } : null);
    on('seekbackward', this.about ? (e) => this.seek(this.positionMs - (e.seekOffset || 10) * 1000) : null);
    on('seekforward', this.about ? (e) => this.seek(this.positionMs + (e.seekOffset || 10) * 1000) : null);
    on('seekto', this.about ? (e) => this.seek(e.seekTime * 1000) : null);
  }
  #state() {
    const m = navigator.mediaSession;
    if (!m) return;
    m.playbackState = this.playing ? 'playing' : 'paused';
    try { if (this.durationMs) m.setPositionState({ duration: this.durationMs / 1000, position: Math.min(this.el.currentTime, this.durationMs / 1000), playbackRate: 1 }); } catch { /* odd length */ }
  }
}
export const player = new Player();
session.leaving.push(() => player.stop());

/** Listens on their way to the server. Each stays here until the server has it, so one without a connection counts too. */
export const listens = {
  sending: false,
  add(t) { keep.set('listens', [...keep.get('listens', []), { id: t.id, source: t.slot || 'organic', at: Date.now() }].slice(-300)); this.send(); },
  async send() {
    if (this.sending || !session.signedIn) return;
    this.sending = true;
    try {
      for (let x; (x = keep.get('listens', [])[0]); ) {
        try {
          const r = await api.post(`/v1/tracks/${x.id}/play`, { source: x.source, at: Date.now() - x.at > 60_000 ? x.at : undefined });
          session.played(x.id, r.counted, r.plays);
        } catch (e) { if (e.passing || e.status === 401) break; /* else the song is gone */ }
        keep.set('listens', keep.get('listens', []).slice(1));
      }
    } finally { this.sending = false; }
  },
};
session.onPulse = () => listens.send();

/** Plays one verse of a battle; the other follows. What was heard is told to the server, which counts votes only from ears. */
let hearing = 0;
export function playVerse(b, side, line = [b]) {
  const t = b[side];
  if (!t) return;
  if (player.current === t.id) { player.toggle(); return; }
  player.queue = line.flatMap(x => [x.by,x.to]).filter((x) => x?.audio);
  player.queue.length && player.current !== t.id && player.song(t, player.queue, { end: true });
  if (!session.signedIn) return;
  const mine = ++hearing;
  let said = '', since = 0;
  const tick = async () => {
    if (mine !== hearing) return;
    const b = line.find(x=>player.current===x.by?.id || player.current===x.to?.id);
    if (!b) return;
    if (b.status !== 'voting' || b.yourSide || session.bout(b).yourVote) {
      if (line.length>1) setTimeout(tick,1000);
      return;
    }
    const at = player.current === b.by?.id ? 'by' : player.current === b.to?.id ? 'to' : null;
    if (!at) return;
    if (at !== said || (player.playing && since >= 3)) {
      said = at; since = 0;
      const r = await session.quietly(() => api.post(`/v1/battles/${b.id}/heard`, { side: at, ms: Math.round(player.positionMs) }));
      if (r) { const x = session.bout(b); session.setBout({ ...x, heard: { ...x.heard, [at]: r.heardMs }, need: { ...x.need, [at]: r.needMs } }); }
    }
    since++;
    setTimeout(tick, 1000);
  };
  tick();
}
