// What the studio does for the rest of the site. Nothing else touches the
// studio itself; it is only fetched when someone goes there.
import { api, session, label, ApiError } from './core.js';
import { verseFor, wholeOf } from './goals.js';
import { player } from './player.js';

/** A file, saying how much of it is here. */
async function sip(path, signal, progress) {
  let r;
  try { r = await fetch(path, { signal }); } catch (e) { if (e.name === 'AbortError') throw e; throw new ApiError(0, 'offline', ''); }
  if (!r.ok) throw new ApiError(r.status, 'no_beat', "That beat isn't there any more");
  const all = +r.headers.get('content-length') || 0, parts = [];
  let n = 0;
  if (!r.body?.getReader) return r.arrayBuffer();
  for (const reader = r.body.getReader(); ;) { const { done, value } = await reader.read(); if (done) break; parts.push(value); n += value.length; if (all) progress(n / all); }
  return new Blob(parts).arrayBuffer();
}
const open = async () => (await import('./studio/studio.js')).default;
export const studio = {
  /** A beat on its way down, shown like an upload. */
  fetching: null,
  /** Fetches a beat and opens a new song in the studio on it. */
  async recordOn(beat, goal = null, ext = 'opus') {
    if (this.fetching) { session.say(`Still getting ${this.fetching.title}`); return; }
    const stop = new AbortController(), p = (this.fetching = { title: beat.title, step: 'Getting the beat', progress: 0, failed: null, stop });
    session.emit();
    // The studio's sound has to be woken by the tap itself.
    open().then((s) => s.wake());
    await session.call(async () => {
      try {
        const sound = await sip(beat.audio, stop.signal, (f) => { p.progress = f; session.emit(); });
        if (this.fetching !== p) return;
        if (beat.id) session.quietly(() => api.post(`/v1/beats/${beat.id}/take`));
        player.stop();
        // The studio reads the tempo out of the name.
        const name = (beat.title.replace(/[^A-Za-z0-9 _-]/g, '').trim() || 'Beat') + (beat.bpm ? ` ${Math.round(beat.bpm)}bpm` : '');
        await (await open()).record(beat.title, beat.id ? { id: beat.id, title: beat.title, by: beat.by } : null, { name: `${name}.${ext}`, bytes: sound }, goal);
      } catch (e) { if (e.name !== 'AbortError') throw e; } finally { if (this.fetching === p) this.fetching = null; session.emit(); }
    });
  },
  /** Opens a song for a verse: the cypher's beat, with two bars to come in on. */
  recordVerse(c) { return this.recordOn({ id: c.beat.id, title: c.title, by: c.beat.by, audio: c.beatAudio }, verseFor(c)); },
  /** Fetches the beat and every verse, and opens them as one song, in the order they have. */
  async assemble(c) {
    if (this.fetching) { session.say(`Still getting ${this.fetching.title}`); return; }
    const stop = new AbortController(), p = (this.fetching = { title: c.title, step: 'Getting the verses', progress: 0, failed: null, stop });
    session.emit();
    open().then((s) => s.wake());
    await session.call(async () => {
      try {
        const all = c.people.filter((x) => x.verse), files = [], n = all.length + 1;
        for (const path of [c.beatAudio, ...all.map((x) => x.verse)]) { files.push(await sip(path, stop.signal, (f) => { p.progress = (files.length + f) / n; session.emit(); })); if (this.fetching !== p) return; }
        player.stop();
        await (await open()).round(c.title, c.beat.id ? { id: c.beat.id, title: c.beat.title, by: c.beat.by } : null, { name: 'beat.opus', bytes: files[0] }, all.map((x, i) => ({ who: label(x.who), bytes: files[i + 1] })), wholeOf(c));
      } catch (e) { if (e.name !== 'AbortError') throw e; } finally { if (this.fetching === p) this.fetching = null; session.emit(); }
    });
  },
  /** From the tap itself, for what opens a moment later. */
  rouse: () => { player.unlock?.(); open().then((s) => s.wake()); },
  /** Opens a song made together, or looks into it while somebody else is there. [beat]: from the library, {title, audio, bpm}, or {name, blob}. */
  async together(id, title, { from = null, beat = null } = {}) {
    player.stop(); open().then((s) => s.wake());
    return session.call(async () => {
      let sound = null;
      if (beat) { const name = (beat.title.replace(/[^A-Za-z0-9 _-]/g, '').trim() || 'Beat') + (beat.bpm ? ` ${Math.round(beat.bpm)}bpm` : ''); sound = { name: `${name}.${beat.ext || 'opus'}`, bytes: beat.blob ? await (await beat.blob()).arrayBuffer() : await sip(beat.audio, undefined, () => {}) }; if (beat.id) session.quietly(() => api.post(`/v1/beats/${beat.id}/take`)); }
      await (await open()).shared(id, title, { from, beat: sound });
    });
  },
  /** One's own songs in the studio, newest first. */
  songs: async () => (await import('./studio/shelf.js')).songs(),
  cancel() { this.fetching?.stop.abort(); this.fetching = null; session.emit(); },
  settings: () => session.call(async () => (await open()).settings()),
  /** Opens a beat that is only known by name, as the one under a verse. */
  recordOnTag: (tag, goal) => session.call(async () => studio.recordOn((await api.get(`/v1/beats/${tag.id}`)).beat, goal)),
  /** A new song in the studio without a beat. */
  bare: (goal = null, steps = '') => { player.stop(); return session.call(async () => (await open()).record('Acapella', null, null, goal, steps)); },
  write: (steps = '') => session.call(async () => (await open()).write(steps)),
  /** For Barvis: a song by name, and what to do in the one that opens next. */
  openSong: (name, then) => { player.stop(); return session.call(async () => { const s = await open(); s.wake(); return s.openSong(name, then); }); },
  later: async (steps) => (await open()).later(steps),
  /** The name of the song that was worked on last, without starting the studio. */
  newest: async () => (await import('./studio/shelf.js')).newest(),
  /** Called from the tap itself, which is when a browser lets sound begin. */
  makeBeat: () => { player.stop(); return session.call(async () => { const s = await open(); s.wake(); await s.makeBeat(); }); },
  /** Every exported mix, newest first. */
  mixes: async () => (await import('./studio/shelf.js')).mixes(),
  mix: async (id) => (await import('./studio/shelf.js')).mix(id),
  reached: async (id) => (await import('./studio/shelf.js')).reached(id),
};
