// What the studio does for the rest of the site. Nothing else touches the
// studio itself; it is only fetched when someone goes there.
import { api, session, ApiError } from './core.js';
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
  cancel() { this.fetching?.stop.abort(); this.fetching = null; session.emit(); },
  settings: () => session.call(async () => (await open()).settings()),
  /** Opens a beat that is only known by name, as the one under a verse. */
  recordOnTag: (tag, goal) => session.call(async () => studio.recordOn((await api.get(`/v1/beats/${tag.id}`)).beat, goal)),
  /** A new song in the studio without a beat. */
  bare: (goal = null) => { player.stop(); return session.call(async () => (await open()).record('Acapella', null, null, goal)); },
  write: () => session.call(async () => (await open()).write()),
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
