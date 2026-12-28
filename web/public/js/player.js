// One player for everything, so music goes on while you look around. Songs are
// Ogg Opus, as the Android app sends them up. Safari plays that from iOS 18.4;
// for an older one the same sound is put in the wrapper it does know (caf.js).
import { Store, api, session, keep, names, label } from './core.js';
import { oggToCaf } from './caf.js';

/** What makes it a listen: this much of it really heard, or half of something shorter than twice that. */
const HEARD = 5000;
const SILENCE = 'data:audio/wav;base64,UklGRiQAAABXQVZFZm10IBAAAAABAAEAQB8AAIA+AAACABAAZGF0YQAAAAA=';

export const playsOgg = (() => { try { return !keep.get('caf') && !!document.createElement('audio').canPlayType('audio/ogg; codecs=opus'); } catch { return false; } })();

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
    a.addEventListener('playing', same(() => { this.playing = true; this.loading = false; this.#last = a.currentTime; this.#state(); }));
    a.addEventListener('pause', same(() => { this.playing = false; this.#state(); }));
    a.addEventListener('waiting', same(() => { this.loading = true; }));
    a.addEventListener('durationchange', same(() => { if (isFinite(a.duration) && a.duration > 0) this.durationMs = a.duration * 1000; }));
    a.addEventListener('timeupdate', same(() => {
      const d = a.currentTime - this.#last;
      this.#last = a.currentTime;
      if (d > 0 && d < 2) this.heardMs += d * 1000;
      this.positionMs = a.currentTime * 1000;
      this.#count();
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
    const a = this.#element();
    if (this.playing || this.loading) { a.pause(); this.playing = this.loading = false; } else a.play().catch(() => this.#fail());
    this.emit();
  };
  seek = (ms) => { const a = this.#element(); if (!this.durationMs) return; a.currentTime = Math.max(0, Math.min(ms, this.durationMs - 50)) / 1000; this.#last = a.currentTime; this.positionMs = ms; this.emit(); };
  stop = () => {
    this.#turn++;
    this.el?.pause();
    Object.assign(this, { current: null, about: null, playing: false, loading: false, positionMs: 0, durationMs: 0, track: null, queue: [], onAir: false });
    if ('mediaSession' in navigator) { navigator.mediaSession.metadata = null; navigator.mediaSession.playbackState = 'none'; }
    this.emit();
  };

  // Songs --------------------------------------------------------------------

  /** Plays [t], or pauses it if it is the one playing. The rest of [from] follows. */
  song = (t, from = [t]) => {
    if (this.current === t.id) return this.toggle();
    if (!t.audio) return undefined;
    this.onAir = false;
    this.queue = from.filter((x) => x.audio);
    return this.#start(t);
  };
  /** Plays [t] from so many seconds on. */
  songAt = async (t, s) => { if (this.current !== t.id) await this.song(t); else if (!this.playing) this.toggle(); if (this.current === t.id) this.seek(s * 1000); };
  /** Whether what's playing is Deivox Radio, which goes on by itself. */
  onAir = false;
  /** Tunes in, or pauses. Starts with what is on now, or with [from] of the [line]. */
  tuneIn = (line, from) => {
    const songs = line.filter((x) => x.audio), first = from || songs[0];
    if (!first) return undefined;
    if (this.onAir && (!from || this.current === first.id)) return this.toggle();
    this.onAir = true;
    this.queue = songs;
    if (this.current !== first.id) return this.#start(first);
    this.emit();
    return this.playing ? undefined : this.toggle();
  };
  /** The line is played: what is on by now comes after it. */
  async #stayTuned() {
    const r = await session.quietly(() => api.get('/v1/radio')), more = (r?.line || []).filter((x) => x.audio && x.id !== this.current);
    if (!this.onAir) return;
    if (!more.length) { this.positionMs = 0; this.emit(); return; }
    this.queue = more;
    this.#start(more[0]);
  }
  #start(t) {
    this.track = t;
    this.#counted = null;
    return this.play(t.id, t.audio, { title: t.title, artist: names(t), cover: t.cover }, t.durationMs);
  }
  beat = (b) => { const key = `beat:${b.id || ''}`; if (this.current === key) return this.toggle(); this.track = null; this.queue = []; this.onAir = false; return b.audio && this.play(key, b.audio, { title: b.title, artist: label(b.by), cover: b.cover }, b.durationMs); };
  /** Something sent in a chat. */
  sent = (a) => (a.kind === 'beat' ? this.beat(a) : this.song({ id: a.id, title: a.title, artist: a.by || {}, durationMs: a.durationMs, audio: a.audio, cover: a.cover }));
  get at() { return this.queue.findIndex((t) => t.id === this.current); }
  get hasNext() { const i = this.at; return this.onAir || (i >= 0 && i < this.queue.length - 1); }
  skip = (by) => { const i = this.at, t = i < 0 ? null : this.queue[i + by]; if (t) this.#start(t); else if (this.onAir && by > 0) { this.#stayTuned(); return true; } return !!t; };
  onEnded() { if (!this.skip(1)) { this.positionMs = 0; this.emit(); } }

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
  player.queue.length && player.current !== t.id && player.song(t, player.queue);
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
