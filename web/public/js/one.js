// The player for people under 18 and for the shelf. It plays one song and stops:
// nothing follows by itself, and nothing is kept about what was heard. In a
// Safari that doesn't know Ogg the song is turned into something that does.
import { Store, session } from './core.js';

class One extends Store {
  id = null; song = null; playing = false; loading = false; positionMs = 0; el = null; #url = null; #turn = 0;
  get progress() { return this.song?.durationMs ? Math.min(1, this.positionMs / this.song.durationMs) : 0; }
  #element() {
    if (this.el) return this.el;
    const el = this.el = new Audio(), on = (name, f) => el.addEventListener(name, () => { if (this.id) { f(); this.emit(); } });
    on('playing', () => { this.playing = true; this.loading = false; });
    on('pause', () => { this.playing = false; });
    on('timeupdate', () => { this.positionMs = el.currentTime * 1000; });
    on('ended', () => this.stop());
    return el;
  }
  /** Plays [s] from [path], or pauses it when it is the one that's on. */
  async play(s, path) {
    if (this.id === s.id) return this.toggle();
    this.stop();
    const turn = ++this.#turn, el = this.#element();
    Object.assign(this, { id: s.id, song: s, loading: true }); this.emit();
    try {
      if (el.canPlayType('audio/ogg; codecs=opus')) el.src = path;
      else {
        const [{ oggToCaf }, r] = await Promise.all([import('./caf.js'), fetch(path)]);
        if (!r.ok) throw new Error('no song');
        const bytes = new Uint8Array(await r.arrayBuffer());
        if (turn !== this.#turn) return;
        el.src = this.#url = URL.createObjectURL(new Blob([oggToCaf(bytes)], { type: 'audio/x-caf' }));
      }
      await el.play();
    } catch (e) { if (turn === this.#turn && e.name !== 'AbortError') { this.stop(); session.say("Couldn't play that song"); } }
  }
  toggle = () => {
    if (!this.id) return;
    if (this.playing || this.loading) { this.loading = this.playing = false; this.el.pause(); this.emit(); }
    else this.el.play().catch(() => { this.stop(); session.say("Couldn't play that song"); });
  };
  /** To [f] of the song, from 0 to 1. */
  seek = (f) => { if (!this.id || !this.song.durationMs) return; this.positionMs = f * this.song.durationMs; try { this.el.currentTime = this.positionMs / 1000; } catch {} this.emit(); };
  stop = () => {
    this.#turn++;
    Object.assign(this, { id: null, song: null, playing: false, loading: false, positionMs: 0 });
    if (this.el) { this.el.pause(); this.el.removeAttribute('src'); }
    if (this.#url) URL.revokeObjectURL(this.#url);
    this.#url = null; this.emit();
  };
}
export const one = new One();
session.leaving.push(one.stop);
