// Mixes the studio exported, for posting. Each keeps what its song was made
// for: the beat it is on and the battle or contest it goes to.
import * as db from '../db.js';

const view = (m) => ({ id: m.id, song: m.song, ext: m.ext, name: `${m.song}.${m.ext}`, modified: m.modified, size: m.bytes.byteLength, goal: m.goal || null, beat: m.beat || null, lyrics: m.lyrics || '', blob: async () => new Blob([m.bytes], { type: m.type || 'audio/wav' }) });
/** Every exported mix, newest first. */
export const mixes = async () => (await db.all('mixes')).sort((a, b) => b.modified - a.modified).map(view);
export const mix = async (id) => { const m = await db.get('mixes', id); return m ? view(m) : null; };
export async function keep({ song, ext = 'wav', bytes, goal, beat, lyrics, type }) {
  const id = `m${Date.now().toString(36)}${Math.floor(Math.random() * 1296).toString(36)}`;
  await db.put('mixes', id, { id, song, ext, bytes, goal, beat, lyrics, type, modified: Date.now() });
  db.stay();
  return id;
}
/** It got where it was meant to go, so it isn't offered for that again. */
export async function reached(id) { const m = await db.get('mixes', id); if (m) { m.goal = null; await db.put('mixes', id, m); } }
