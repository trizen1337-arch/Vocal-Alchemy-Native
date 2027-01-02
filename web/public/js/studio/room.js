import { setupMidi } from './midi.js';
import { libraryFeed } from './library.js';
import { installInserts } from './inserts.js';
// The studio on the page: it is the app's own (web/studio), drawn on one canvas
// that lives as long as the page does. The tab and the open song only say where
// it stands.
import { session, keep } from '../core.js';
import { lessonsOn, knowLessons } from '../lessons.js';
import { faultSaid } from '../team.js';
import { player } from '../player.js';
import { goalOf, goalQuery, says, enter, answer, callOut, isCypher } from '../goals.js';
import { mixAt } from './shelf.js';
import { ears } from '../ears.js';
import { api, inPieces, ApiError } from '../core.js';
import { decode, encode, feeder } from '../encode.js';

const SONG = '/studio/song', SETTINGS = '/studio/settings';
let el = null, starting = null, touched = performance.now(), awake = null, wantAwake = false, leaving = false;
export const room = { ready: false, failed: null, step: 0, controls: null, host: null, shown: 'songs' };
const turn = () => session.emit();
/** The song's screen has been told to go back, and hasn't yet. */
export const goingBack = () => leaving;

/** The note a song keeps of what it is for, word for word as the app writes it. */
export function toNote(beat, goal) {
  const o = {};
  if (beat) o.beat = { id: beat.id, title: beat.title, by: beat.by?.handle || '', name: beat.by?.displayName || '' };
  if (goal?.kind === 'callout') Object.assign(o, { goal: 'callout', who: goal.who || '' });
  if (goal?.kind === 'answer') Object.assign(o, { goal: 'answer', battle: goal.battle, who: goal.who });
  if (goal?.kind === 'contest') Object.assign(o, { goal: 'contest', contest: goal.contest, goalTitle: goal.title });
  if (isCypher(goal)) Object.assign(o, { goal: goal.kind, cypher: goal.cypher.id, goalTitle: goal.cypher.title, bpm: goal.cypher.bpm, intro: goal.cypher.introBars, bars: goal.cypher.bars });
  return Object.keys(o).length ? JSON.stringify(o) : null;
}
export function fromNote(text) {
  let o;
  try { o = JSON.parse(text); } catch { return { beat: null, goal: null }; }
  const b = o?.beat;
  return {
    beat: b ? { id: b.id, title: b.title, by: b.by ? { handle: b.by, displayName: b.name } : null } : null,
    goal: o?.goal === 'callout' ? callOut(o.who) : o?.goal === 'answer' ? answer(o.battle, o.who) : o?.goal === 'contest' ? enter(o.contest, o.goalTitle || o.title) : o?.goal === 'verse' || o?.goal === 'cypher' ? { kind: o.goal, cypher: { id: o.cypher, title: o.goalTitle, bpm: o.bpm, introBars: o.intro, bars: o.bars } } : null,
  };
}

/** A song made for a cypher can be exported in other ways too. Only the voice by itself is the verse. */
export const goalFor = (goal, file) => (goal?.kind === 'verse' && !/ verse( \(\d+\))?\.wav$|\(\d+\) verse\.wav$/i.test(file || '') ? null : goal);

/** What the studio asks of the page around it. */
/** The song's own screen has gone back. What is opened before that would go back with it. */
const gone = async () => { for (let i = 0; i < 100 && [SONG, SETTINGS].includes(session.stack[session.stack.length - 1]?.path); i++) await new Promise((r) => setTimeout(r, 50)); };
export const page = {
  toast: (t) => session.say(t),
  signedIn: () => session.signedIn,
  online: () => navigator.onLine !== false,
  // This watch exists only while the Kotlin project-list composable exists.
  libraryAllowed: () => !session.me?.young,
  watchLibrary(callback) {
    const context = () => ({
      account: session.me?.young ? '' : session.me?.id || session.me?.handle || '',
      online: navigator.onLine !== false,
      allowed: !session.me?.young,
      visible: !!box && session.tab === 'studio' && !session.stack.length && room.shown === 'songs' &&
        document.visibilityState === 'visible',
    });
    const request = async signal => {
      const r = await fetch('/v1/shared?tab=mine', { credentials: 'same-origin', cache: 'no-store', signal, headers: { accept: 'application/json' } });
      if (!r.ok) throw new Error('Shared projects unavailable');
      return (await r.json()).songs;
    };
    const feed = libraryFeed(context, request, data => callback(JSON.stringify({ ...data, allowed: !session.me?.young })));
    const refresh = feed.refresh;
    const off = session.on(refresh);
    libraryRefresh = refresh;
    for (const event of ['online', 'offline']) addEventListener(event, refresh);
    document.addEventListener('visibilitychange', refresh);
    refresh();
    return () => {
      off(); feed.dispose();
      if (libraryRefresh === refresh) libraryRefresh = null;
      for (const event of ['online', 'offline']) removeEventListener(event, refresh);
      document.removeEventListener('visibilitychange', refresh);
    };
  },
  /** From the empty studio: the beats, to pick one and record on it. */
  findBeat: () => { if (!session.me?.young) session.go('/beats'); },
  libraryInvite: name => {
    if (!session.signedIn || session.me?.young || !navigator.onLine) return session.say('Sign in and connect to invite collaborators');
    const key = crypto.randomUUID();
    session.libraryInvite = { key, name, account: session.me.id };
    session.go('/collab/new?library=' + key);
  },
  libraryStart: () => { if (!session.me?.young) session.go('/collab/new'); },
  libraryDetails: id => { if (!session.me?.young) session.go('/collab/' + encodeURIComponent(id)); },
  stopPlaying: () => player.stop(),
  touched: () => touched,
  says: (note, file) => (note ? says(goalFor(fromNote(note).goal, file)) : null),
  /** The cypher a note is about: for a verse ('verse'), or for all of them ('cypher'). */
  cypher: (note, kind) => { const g = note ? fromNote(note).goal : null; return g?.kind === kind ? g.cypher : null; },
  shows(what) {
    room.shown = what;
    const top = session.stack[session.stack.length - 1]?.path, want = what === 'song' ? SONG : what === 'settings' ? SETTINGS : null;
    if (want) { if (top !== want) { if (top === SONG || top === SETTINGS) session.swap(want); else session.open(want); } } else if (top === SONG || top === SETTINGS) { leaving = true; session.back(); }
    turn();
  },
  keepAwake(on) {
    wantAwake = on;
    if (on && !awake && document.visibilityState === 'visible') { awake = navigator.wakeLock?.request('screen').then((l) => { l.addEventListener('release', () => { awake = null; }); if (!wantAwake) l.release(); return l; }).catch(() => { awake = null; }); }
    if (!on && awake) awake.then((l) => l?.release());
  },
  pick(types, many, then, folder) {
    const i = document.createElement('input');
    i.type = 'file'; i.multiple = many; i.hidden = true;
    document.body.append(i);
    i.addEventListener('change', async () => {
      const files = [...i.files]; i.remove();
      const names = [], kinds = [], s = room.host.store;
      for (const [n, f] of files.entries()) {
        const dir = `${folder}/${n}`, path = `${dir}/${f.name.replace(/[/\\]/g, '_')}`;
        s.mkdir('/cache/picked'); s.mkdir(folder); s.mkdir(dir);
        let ok = s.empty(path);
        // A few megabytes at a time, so that a long song doesn't stand in memory twice.
        try { for (let at = 0; ok && at < f.size; at += 4 << 20) { const b = new Uint8Array(await f.slice(at, at + (4 << 20)).arrayBuffer()); ok = s.write(path, at, b, 0, b.length) === b.length; } } catch (e) { console.warn(e); ok = false; }
        if (!ok) { s.remove(path); session.say('There isn\'t enough memory for that file. Close other tabs and try again'); continue; }
        names.push(path); kinds.push(f.type);
      }
      if (names.length) then(names, kinds);
    });
    i.addEventListener('cancel', () => i.remove());
    i.click();
  },
  /** A whole folder: [then] gets what is in it, each file read only when it is asked for. */
  pickFolder(then) {
    const i = document.createElement('input');
    if (!('webkitdirectory' in i)) { session.say('This phone has no folder picker'); return; }
    i.type = 'file'; i.webkitdirectory = true; i.multiple = true; i.hidden = true;
    document.body.append(i);
    i.addEventListener('change', () => {
      const files = [...i.files].map((f) => ({ path: f.webkitRelativePath || `songs/${f.name}`, size: f.size, time: f.lastModified, read: () => f.arrayBuffer().then((b) => new Int8Array(b)) }));
      i.remove();
      if (files.length) then(files);
    });
    i.addEventListener('cancel', () => i.remove());
    i.click();
  },
  /** One file of any kind, read piece by piece when it is asked for. */
  pickFile(then) {
    const i = document.createElement('input');
    i.type = 'file'; i.hidden = true;
    document.body.append(i);
    i.addEventListener('change', () => {
      const f = i.files[0]; i.remove();
      if (f) then({ name: f.name, size: f.size, read: (at, n) => f.slice(at, at + n).arrayBuffer().then((b) => new Int8Array(b)) });
    });
    i.addEventListener('cancel', () => i.remove());
    i.click();
  },
  /** A file made piece by piece, in blobs that a browser may keep on disk. */
  newFile() {
    const blobs = []; let some = [], held = 0;
    const tuck = () => { if (held) blobs.push(new Blob(some)); some = []; held = 0; };
    return {
      add(b, from, n) { some.push(new Uint8Array(b.buffer, b.byteOffset + from, n).slice()); held += n; if (held > 8e6) tuck(); },
      done(name) { tuck(); return new File(blobs, name, { type: 'application/octet-stream' }); },
    };
  },
  saveFile(file) { const a = document.createElement('a'); a.href = URL.createObjectURL(file); a.download = file.name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 60_000); },
  async sendFile(file) {
    try { if (navigator.canShare?.({ files: [file] })) { await navigator.share({ files: [file] }); return; } } catch (e) { if (e.name === 'AbortError') return; }
    page.saveFile(file); // a browser that shares no files of this kind: it is in the downloads, to send from there
  },
  async share(path) {
    const name = path.split('/').pop(), type = { m4a: 'audio/mp4', zip: 'application/zip' }[name.split('.').pop()] || 'audio/wav';
    let data;
    try { data = await room.host.store.bytes(path); }
    catch { session.say("The export couldn't be read. Your editable project is still in Studio."); return; }
    if (/\.wav$/i.test(name) && window.deivoxVst3 && data.byteLength <= 128 * 1024 * 1024) {
      try {
        if (await window.deivoxVst3.exportWav(new Uint8Array(data))) return;
      } catch { session.say('VST3 unavailable. Saving the original WAV instead'); }
    }
    const file = new File([data], name, { type });
    try { if (navigator.canShare?.({ files: [file] })) { await navigator.share({ files: [file] }); return; } } catch (e) { if (e.name === 'AbortError') return; }
    const a = document.createElement('a'); a.href = URL.createObjectURL(file); a.download = name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
  },
  async post(path) { await room.host.store.saveAll(); const m = await mixAt(path); await gone(); if (m) session.open(`/${session.me?.young ? 'young-post' : 'post'}?with=${session.hand(m)}`); },
  /** The form for a beat that was made here, filled in with what is known. */
  async shareBeat(path, title, bpm, key, genre, note) { if (session.me?.young) return session.say('Sharing beats is for 18 and up. You can post a song made with it'); await room.host.store.saveAll(); const s = await mixAt(path); await gone(); if (s) session.open(`/post-beat?with=${session.hand({ s: note ? { ...s, note } : s, d: { title: title.slice(0, 80), about: '', bpm: bpm ? String(bpm) : '', key, genre, mine: false, cover: null } })}`); },
  // A song made together: the way to the server. Every answer is text, {ok} or {no}.
  call: (method, path, body) => sayingWhy(async () => ({ ok: await ({ GET: () => api.get(path), POST: () => api.post(path, body ? JSON.parse(body) : {}), PUT: () => api.put(path, body ? JSON.parse(body) : undefined), DELETE: () => api.delete(path) })[method]() })),
  text: (path) => sayingWhy(async () => { const r = await reach(path); return { ok: { text: await r.text() } }; }),
  fetchTo: (path, to, progress) => sayingWhy(async () => {
    const r = await reach(path), all = +r.headers.get('content-length') || 0, parts = []; let n = 0;
    if (r.body?.getReader) for (const reader = r.body.getReader(); ;) { const { done, value } = await reader.read(); if (done) break; parts.push(value); n += value.length; if (all) progress(n / all); } else parts.push(new Uint8Array(await r.arrayBuffer()));
    const s = room.host.store, b = new Uint8Array(await new Blob(parts).arrayBuffer());
    s.mkdir(to.replace(/\/[^/]+$/, ''));
    if (!s.empty(to) || s.write(to, 0, b, 0, b.length) !== b.length) throw new ApiError(-1, 'full', 'Storage is full or failing');
    return { ok: {} };
  }),
  sendWav: (path, wav, progress) => sayingWhy(async () => {
    const pcm = await decode(new Blob([await room.host.store.bytes(wav)], { type: 'audio/wav' }));
    const opus = await encode(feeder(pcm.left, pcm.right, 0, pcm.frames), pcm.frames, 160_000, { progress: (p) => progress(p * 0.4) });
    for (let tries = 0; ;) try { return { ok: await inPieces(path, opus, 'audio/ogg', (p) => progress(0.4 + p * 0.6), undefined, (step) => step()) }; } catch (e) { if (!e.passing || ++tries > 4) throw e; await new Promise((ok) => { setTimeout(ok, 1000 * 2 ** tries); }); }
  }),
  problem: (sound) => session.open(`/problem?with=${session.hand({ sound })}`),
  fault: () => faultSaid(keep.get('fault', null)),
  tellFault: () => session.open(`/problem?with=${session.hand({ fault: keep.get('fault', null) })}`),
  seenFault: () => keep.set('fault', null),
  credits: () => session.open('/credits'),
  lessonsOn: () => lessonsOn(), lessons: () => session.open('/lessons'), lesson: (id) => session.open(`/lessons/${encodeURIComponent(id)}`),
  // Barvis inside a song: what he can't do there, and what he needs of the page.
  barvis: (steps) => { gone().then(() => import('../barvis.js')).then((b) => b.goOn(steps)); },
  names: () => session.barvisNames || [],
  missed: (what, details) => { import('../barvis.js').then((b) => b.missed({ what, details })); },
  get ears() { return ears; },
};

async function reach(path) {
  let r; try { r = await fetch(path, { credentials: 'same-origin' }); } catch { throw new ApiError(0, 'offline', ''); }
  if (!r.ok) { const a = await r.json().catch(() => ({})); throw new ApiError(r.status, a.error || `http_${r.status}`, a.message || "It isn't there any more"); }
  return r;
}
/** The studio's side has no use for a page's errors, so they come as an answer. */
async function sayingWhy(work) {
  try { return JSON.stringify(await work()); } catch (e) {
    if (!(e instanceof ApiError)) console.warn(e);
    return JSON.stringify({ no: { code: e.code || 'odd', message: e.message || "That didn't work", offline: !!e.passing || !(e instanceof ApiError), missing: e.missing || [] } });
  }
}

// The studio went wrong in a way nobody caught, which on a phone ends the app.
// Here the page starts over: what was made is saved, and it asks as the app does.
let ended = false;
async function stopped(kind, why) {
  if (ended || !room.ready) return;
  ended = true;
  const soon = performance.now() < 20_000;
  let how = ''; try { how = `\n${room.host.how()}`; } catch { /* then without */ }
  keep.set('fault', { at: Date.now(), kind, details: `${why}${how}`.replace(/\/(?:Documents|data|picked|cache)\/[^:\n]*/g, '(a file)').slice(0, 10_000) });
  try { room.controls.leave(); } catch { /* it is past that */ }
  await Promise.race([room.host.store.saveAll().catch(() => {}), new Promise((r) => { setTimeout(r, 4000); })]);
  if (soon) { room.ready = false; room.failed = 'The studio stopped. Close Deivox and open it again'; el.remove(); turn(); } else location.replace('/studio');
}
const ours = (at) => /\/studio\/v\//.test(at || '');
/** What went wrong, also when it did in a thread of the engine: then the error is that thread's own event. */
const reason = (e) => { const t = e.error; return t instanceof Event ? (t.message ? `${t.message} (${(t.filename || '').split('/').pop()}:${t.lineno})` : 'A thread of the engine could not be loaded') : t?.stack || e.message; };
addEventListener('error', (e) => { if (ours(e.filename) || ours(e.error?.stack)) stopped(ours(e.filename) && /engine/.test(e.filename) ? 'engine' : 'app', reason(e)); });
addEventListener('unhandledrejection', (e) => { if (ours(e.reason?.stack)) stopped('app', e.reason.stack); });
function listen() { const was = console.error; console.error = (...a) => { was.apply(console, a); if (typeof a[0] === 'string' && /^[\w.]*(Error|Exception)\b/.test(a[0])) stopped('app', a[0]); }; }
const script = (src) => new Promise((ok, no) => { const s = document.createElement('script'); s.src = src; s.onload = ok; s.onerror = () => no(new Error('The studio could not be fetched. Check your connection')); document.head.append(s); });
/** One studio at a time. A tab that went down a moment ago can still hold the place, so it is asked for again before anybody is told of another tab. */
async function alone() {
  for (const t = Date.now(); ;) {
    if (await new Promise((ok, no) => { navigator.locks.request('deivox-studio', { ifAvailable: true }, (l) => { ok(!!l); return l ? new Promise(() => {}) : undefined; }).catch(no); })) return;
    if (Date.now() - t > 4000) throw new Error('The studio is open in another tab');
    await new Promise((r) => setTimeout(r, 250));
  }
}
/** Starts it, once. */
export function start() {
  return (starting ||= (async () => {
    try {
      if (!globalThis.crossOriginIsolated || typeof SharedArrayBuffer === 'undefined' || !globalThis.AudioWorkletNode) throw new Error('The studio needs a newer browser. On an iPhone, update iOS in Settings');
      if (!document.createElement('canvas').getContext('webgl2')) throw new Error("This browser can't draw the studio. Try another one");
      if (navigator.locks) await alone();
      knowLessons().catch(() => {});
      const { id } = await (await fetch('/studio/build.json')).json(), base = `/studio/v/${id}/`;
      const [{ start: engine }] = await Promise.all([import(`${base}engine-host.js`), import(`${base}studio.js`), script(`${base}skiko.js`).then(() => globalThis.wasmSetup)]);
      room.host = await engine(base);
      setupMidi(page, message => session.say(message), navigator.requestMIDIAccess?.bind(navigator));
      installInserts(page, room.host, window.deivoxVst3, message => session.say(message));
      room.host.store.onfull = () => session.say('Storage on this device is full. What you record now can be lost when you close the page');
      room.host.onshort = () => session.say('Memory is running low. Your song is saved. Close other tabs, or delete takes you don\'t use');
      el = document.createElement('div');
      el.id = 'studio';
      // The drawn studio handles secondary clicks itself. Do not open the
      // browser menu over the canvas; ordinary page elements keep their menus.
      el.addEventListener('contextmenu', (e) => {
        if (e.composedPath().some((node) => node instanceof HTMLCanvasElement)) e.preventDefault();
      });
      document.body.append(el);
      place();
      room.host.onStopped = (why) => stopped('engine', why);
      listen();
      room.controls = await globalThis.deivoxStudio(room.host, page, el, base);
      room.ready = true;
    } catch (e) { console.error(e); room.failed = e.message || 'The studio could not start'; starting = null; throw e; } finally { turn(); }
  })());
}
export function again() { room.failed = null; turn(); return start().catch(() => {}); }

// Where it stands: over the box the tab or the open song leaves for it.
let box = null, size = '', libraryRefresh = null;
const seen = new ResizeObserver(() => place());
function place() {
  if (!el) return;
  const r = box?.getBoundingClientRect(), on = !!r && r.width > 0 && r.height > 0;
  el.classList.toggle('on', on);
  if (!on) return;
  Object.assign(el.style, { left: `${r.left}px`, top: `${r.top}px`, width: `${r.width}px`, height: `${r.height}px` });
  // The studio's canvas looks for a new size only when the window says so.
  const now = `${Math.round(r.width)} ${Math.round(r.height)}`;
  if (now !== size) { size = now; dispatchEvent(new Event('resize')); }
}
export function stand(b) { if (box) seen.unobserve(box); box = b; if (b) seen.observe(b); place(); libraryRefresh?.(); }
addEventListener('resize', place);
addEventListener('pointerdown', () => { touched = performance.now(); }, { capture: true, passive: true });
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && wantAwake) page.keepAwake(true); });
addEventListener('beforeunload', (e) => { if (room.controls?.state() === 'recording') { e.preventDefault(); e.returnValue = ''; } });

/** The open song's screen went away. By the browser's own back, the studio goes one step back too, which may be only a panel. */
export function wentAway() {
  if (leaving) { leaving = false; return; }
  if (!room.controls || room.shown === 'songs' || session.stack.some((s) => s.path === SONG || s.path === SETTINGS)) return;
  // To another tab or a link: a song isn't kept open behind it.
  if (!session.stack.length && session.tab !== 'studio' && !room.under) { leaving = true; room.controls.leave(); leaving = false; return; }
  room.controls.back();
  setTimeout(() => { if (room.shown !== 'songs' && ![SONG, SETTINGS].includes(session.stack[session.stack.length - 1]?.path)) session.open(room.shown === 'song' ? SONG : SETTINGS); }, 60);
}

// The bridge waits for this tab to close and release its studio lock.
if (globalThis.BroadcastChannel) {
  const copies = new BroadcastChannel('deivox-bring');
  copies.onmessage = async ({ data }) => {
    if (data !== 'save' || !room.host || room.controls?.state() === 'recording') return;
    await room.host.store.saveAll();
    session.say(room.host.store.full ? 'Free some space to save your songs.' : 'Studio saved. Close this tab to copy your songs.');
  };
}
