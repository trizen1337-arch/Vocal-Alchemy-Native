// Mixes the studio exported, for posting. They lie in the songs' own folders,
// as they do on a phone, and are read here without starting the studio.
import { room, fromNote, goalFor } from './room.js';
import { sharedGoal } from '../goals.js';

const ROOT = '/Documents/VocalAlchemyAlpha/', CHUNK = 262144;
let db = null;
const open = () => (db ||= new Promise((ok, no) => {
  const r = indexedDB.open('deivox-studio', 1);
  r.onupgradeneeded = () => { r.result.createObjectStore('names', { keyPath: 'id' }); r.result.createObjectStore('bytes'); };
  r.onsuccess = () => { r.result.onversionchange = () => { r.result.close(); db = null; }; ok(r.result); };
  r.onerror = () => { db = null; no(r.error); };
}));
const ask = async (table, what, mode = 'readonly') => { const d = await open(); return new Promise((ok, no) => { const r = what(d.transaction(table, mode).objectStore(table)); r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error); }); };
const bytes = (n) => ask('bytes', (t) => t.getAll(IDBKeyRange.bound([n.id, 0], [n.id, 1e9]))).then((all) => new Blob(all.length * CHUNK >= n.size ? all : [...all, new Uint8Array(n.size - all.length * CHUNK)]).slice(0, n.size));
const text = async (n) => (n ? (await bytes(n)).text() : '');

const names = async () => { await room.host?.store.saveAll(); return new Map((await ask('names', (t) => t.getAll())).map((n) => [n.path, n])); };
async function view(all, n) {
  const [, dir, file] = /^(.*)\/mixdowns\/([^/]+)$/.exec(n.path), ext = file.split('.').pop().toLowerCase();
  let song = {};
  try { song = JSON.parse(await text(all.get(`${dir}/project.json`))); } catch { /* it has no words, then */ }
  const { beat, goal } = fromNote(await text(all.get(`${dir}/deivox.json`))), link = await together(all, dir);
  if (link) return { ...of(), goal: sharedGoal(link), locked: !link.yours };
  return of();
  function of() { return { id: n.path, song: dir.split('/').pop(), ext, name: file, modified: n.time, size: n.size, goal: goalFor(goal, file), beat, lyrics: song.lyrics || '', blob: async () => (await bytes(n)).slice(0, n.size, ext === 'm4a' ? 'audio/mp4' : 'audio/wav') }; }
}
/** Which song made together a folder is a copy of. */
const together = async (all, dir) => { try { return JSON.parse(await text(all.get(`${dir}/together.json`))); } catch { return null; } };
/** The songs on this device, newest first, for beginning one together with. */
export async function songs() {
  const all = await names(), out = [];
  for (const n of all.values()) if (!n.dir && n.path.startsWith(ROOT) && /^[^/]+\/project\.json$/.test(n.path.slice(ROOT.length))) { const dir = n.path.slice(0, -13), name = dir.slice(ROOT.length); if (!name.startsWith('.')) out.push({ name, modified: n.time, shared: !!(await together(all, dir)) }); }
  return out.sort((a, b) => b.modified - a.modified);
}
/** Every exported mix, newest first. */
export async function mixes() {
  const all = await names();
  const files = [...all.values()].filter((n) => !n.dir && n.path.startsWith(ROOT) && /^[^/]+\/mixdowns\/[^/]+\.(wav|m4a)$/i.test(n.path.slice(ROOT.length)));
  return (await Promise.all(files.map((n) => view(all, n)))).filter((m) => !m.locked).sort((a, b) => b.modified - a.modified);
}
/** The song that was saved last, by name; null when there is none. */
export async function newest() {
  const songs = [...(await names()).values()].filter((n) => !n.dir && n.path.startsWith(ROOT) && /^[^/]+\/project\.json$/.test(n.path.slice(ROOT.length)));
  return songs.sort((a, b) => b.time - a.time)[0]?.path.slice(ROOT.length).split('/')[0] ?? null;
}
export async function mixAt(path) { const all = await names(), n = all.get(path); return n ? view(all, n) : null; }
export const mix = mixAt;
/** It got where it was meant to go, so the song is a song like any other. */
export async function reached(path) {
  const { start, toNote } = await import('./room.js');
  await start();
  // Out now: from here on it is a song like any other, and nobody waits for a turn in it.
  const link = path.replace(/\/mixdowns\/[^/]+$/, '/together.json');
  if (await room.host.store.need(link)) { room.host.store.remove(link); await room.host.store.saveAll(); return; }
  const note = path.replace(/\/mixdowns\/[^/]+$/, '/deivox.json'), s = room.host.store;
  if (!(await s.need(note))) return;
  const { beat, goal } = fromNote(new TextDecoder().decode(await s.bytes(note)));
  if (!goal || goal.kind === 'verse') return; // another take of a verse is for the same cypher
  const left = toNote(beat, null);
  if (!left) s.remove(note); else { const b = new TextEncoder().encode(left); s.empty(note); s.write(note, 0, b, 0, b.length); }
  await s.saveAll();
}
