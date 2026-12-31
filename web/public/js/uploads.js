// Everything on its way up, one after the other. Each post is written down on
// this device before anything is sent and crossed off as it goes, so it
// outlives a lost connection and the page itself, and nothing is sent twice.
import { api, inPieces, session, keep, hour, ApiError, Store } from './core.js';
import * as db from './db.js';
import { make, NoLine } from './encode.js';
import { studio } from './door.js';

const PATIENCE = 5 * 60_000, FIRST_WAIT = 1000;
const wait = (ms) => new Promise((ok) => setTimeout(ok, ms));
const clean = (o) => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined && v !== null && v !== '' && !(Array.isArray(v) && !v.length)));

/** What the last posts went through, kept for a report: when, which step, how big. No titles and no words. */
export const postLog = () => keep.get('postlog', []);
const jot = (what) => keep.set('postlog', [...postLog().slice(-39), `${hour(Date.now())}:${String(new Date().getSeconds()).padStart(2, '0')} ${what}`]);
const mb = (n) => `${(n / 1e6).toFixed(1)} MB`;

/** A song being made small enough to send. It starts when the song is picked. */
class Shrink {
  progress = 0; size = null; trouble = null; done = false; stage = 'read'; weak = false;
  #stop = new AbortController();
  constructor(key, blob, preview) {
    this.key = key; this.preview = preview;
    this.made = (async () => {
      try {
        const file = await blob();
        jot(`picked, ${mb(file.size)} ${file.type || ''}`);
        const m = await make(file, preview, {
          signal: this.#stop.signal, progress: (p) => { this.progress = p; uploads.emit(); },
          stage: (s) => { this.stage = s; jot(s); uploads.emit(); }, weak: (is) => { if (is !== this.weak) { this.weak = is; if (is) jot('weak line'); uploads.emit(); } },
        });
        this.size = m.song.size + (m.preview?.size || 0);
        jot(`ready, ${mb(this.size)}, ${Math.round(m.durationMs / 1000)} s${m.mapped?.why ? `, no sound map: ${m.mapped.why}` : ''}`);
        return m;
      } catch (e) {
        if (e.name === 'AbortError') { jot('left'); throw e; }
        console.error(e); jot(`stopped at ${this.stage}: ${e.message}`);
        if (e instanceof NoLine) { this.trouble = 'The connection is too weak right now'; throw new ApiError(0, 'offline', ''); }
        this.trouble = /^Couldn't/.test(e.message) ? e.message : "Couldn't read that song. Try a WAV or MP3";
        throw new ApiError(-1, 'bad_audio', this.trouble);
      } finally { this.done = true; uploads.emit(); }
    })();
    this.made.catch(() => {});
  }
  /** What it is doing, in words. */
  get says() { return this.done ? 'Getting it ready' : this.stage === 'read' ? 'Opening the song' : this.stage === 'encoder' && this.weak ? 'Weak connection, still trying' : 'Getting it ready'; }
  fits(key, preview) { return this.key === key && this.preview === preview && !this.trouble && !this.#stop.signal.aborted; }
  stop() { this.#stop.abort(); }
}

class Uploads extends Store {
  all = [];
  shrink = null;
  #going = false;
  #lock = null;
  /** The one that is being sent, or is next. */
  get current() { return this.all.find((p) => !p.failed); }

  prepare(key, blob, preview) { if (this.shrink?.fits(key, preview)) return; this.shrink?.stop(); this.shrink = new Shrink(key, blob, preview); this.emit(); }
  /** The form is closed: a song that isn't done yet needn't be. */
  leave(key) { if (this.shrink && this.shrink.key === key && !this.shrink.done) { this.shrink.stop(); this.shrink = null; this.emit(); } }

  // Posting -------------------------------------------------------------------
  post(s) {
    const g = s.goal;
    return this.#add('song', s.title, clean({ title: s.title, description: s.about, lyrics: s.lyrics, sound: s.sound, writing: s.writing, goingFor: s.goingFor, music: s.music, beatId: s.beat?.id, beatCredit: s.beatCredit, feats: s.feats, guests: s.guests, cypherId: g?.kind === 'cypher' ? g.cypher.id : undefined, sharedId: g?.kind === 'shared' ? g.shared.id : undefined, contestId: g?.kind === 'contest' ? g.contest : null, battle: g?.kind === 'callout' || g?.kind === 'answer' ? true : null }), { explicit: !!s.explicit, ...(s.barvis === false && { barvis: false }) }, s);
  }
  postBeat(b) { return this.#add('beat', b.title, clean({ title: b.title, about: b.about, genre: b.genre, bpm: b.bpm, key: b.key }), { rightsOk: true }, b); }
  postPhoto(about, picture) { return this.#add('photo', 'Photo', clean({ kind: 'photo', bytes: picture.size, description: about }), {}, { cover: picture }); }
  /** The voice for a cypher. It goes to the cypher itself and is no post. */
  sendVerse(source, goal) { return this.#add('verse', goal.cypher.title, {}, {}, { source, goal }); }
  /** A cypher on a beat of one's own, which goes up right after. */
  startCypher(body, source) { return this.#add('cypher', body.title, body, { rightsOk: true }, { source }); }
  #add(kind, title, body, more, { source, cover, goal, beat, note }) {
    const p = { kind, title, body: { ...body, ...more }, progress: 0, step: 'Getting it ready', failed: null, refused: false, sent: [], id: null, live: false, at: Date.now(), key: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`, goal: goal || null, beat: beat || null, note: note || null, source, cover, parts: null };
    this.all = [...this.all, p];
    p.kept = this.#write(p);
    this.#go();
    return p;
  }
  /** Down on this device: the words, and the files as they are. */
  async #write(p) {
    try {
      const bytes = async (b) => (b ? await b.arrayBuffer() : null);
      if (p.source && !p.sourceBytes) p.sourceBytes = p.parts ? null : await bytes(await p.source.blob());
      if (p.cover && !p.coverBytes) p.coverBytes = await bytes(p.cover);
      const { kind, title, body, sent, id, live, at, key, goal, beat, note, why } = p;
      if (!this.all.includes(p)) return;
      await db.put('outbox', key, { kind, title, body, sent, id, live, at, key, goal, beat, note, why, who: session.me?.handle, source: p.source && { name: p.source.name, song: p.source.song, mix: p.source.mix, bytes: p.sourceBytes }, cover: p.coverBytes, parts: p.parts && (await Promise.all(p.parts.map(async (x) => ({ name: x.name, type: x.type, bytes: await bytes(x.blob) })))) });
      p.sourceBytes = p.sourceBytes && true;
    } catch (e) { console.warn('kept in memory only', e); }
  }
  #note = (p) => { p.kept = Promise.resolve(p.kept).then(async () => { const was = await db.get('outbox', p.key).catch(() => null); if (was && this.all.includes(p)) await db.put('outbox', p.key, { ...was, sent: p.sent, id: p.id, live: p.live, why: p.why, body: p.body }); }).catch(() => {}); };

  again(p) { p.failed = null; p.refused = false; p.why = null; this.emit(); this.#go(); }
  /** Someone is looking again: whatever the connection held up gets another try. */
  resume() { for (const p of this.all) if (p.failed && !p.refused) p.failed = null; this.emit(); this.#go(); }
  /** What the last visit left behind. A post from days ago waits for a word first. */
  async restore() {
    if (!session.signedIn) return;
    for (const o of (await db.all('outbox').catch(() => [])).sort((a, b) => a.at - b.at)) {
      if (o.who !== session.me.handle || this.all.some((p) => p.key === o.key)) continue;
      const blobOf = (b, type) => (b ? new Blob([b], { type }) : null);
      this.all.push({ ...o, progress: 0, step: 'Getting it ready', refused: !!o.why, failed: o.why || (Date.now() - o.at > 86400_000 ? 'It was still waiting to be sent' : null), source: o.source && { ...o.source, blob: async () => { if (!o.source.bytes) throw new ApiError(-1, 'no_file', "The song isn't on this phone any more"); return blobOf(o.source.bytes); } }, cover: blobOf(o.cover, 'image/jpeg'), parts: o.parts?.map((x) => ({ name: x.name, type: x.type, blob: blobOf(x.bytes, x.type) })) });
    }
    this.all = [...this.all]; this.emit(); this.#go();
  }
  /** Off the list, with nothing on the server to clear up. */
  forget(p) { this.all = this.all.filter((x) => x !== p); Promise.resolve(p.kept).then(() => db.del('outbox', p.key)).catch(() => {}); this.emit(); }
  /** Takes it away, and what the server has of it so far. */
  drop(p) { this.forget(p); p.stop?.abort(); if (p.id && p.kind !== 'verse' && (!p.live || battle(p))) session.quietly(() => api.delete(`${base(p)}/${p.id}`)); }
  /** Signed out: nothing of this account stays on its way. */
  clear() { for (const p of this.all) p.stop?.abort(); this.all = []; this.shrink?.stop(); this.shrink = null; db.clear('outbox').catch(() => {}); this.emit(); }

  // Sending -------------------------------------------------------------------
  async #go() {
    this.emit();
    if (this.#going) return;
    this.#going = true;
    this.awake();
    while (this.current) await this.#send(this.current);
    this.#going = false;
    this.awake();
  }
  /** The screen stays on while something goes up: a phone that goes to sleep stops it half way. */
  async awake() {
    try {
      if (!this.#going) { const was = this.#lock; this.#lock = null; await was?.release(); return; }
      if (document.visibilityState !== 'visible' || !navigator.wakeLock || (this.#lock && !this.#lock.released)) return;
      const lock = await navigator.wakeLock.request('screen');
      if (this.#going) this.#lock = lock; else await lock.release();
    } catch { /* low battery, or a browser without it */ }
  }
  async #send(p) {
    p.stop = new AbortController();
    const on = () => { if (p.stop.signal.aborted || !this.all.includes(p)) throw new ApiError(-1, 'cancelled', ''); };
    try {
      const lead = p.kind === 'photo' || p.parts ? 0 : await this.#ready(p, on);
      if (p.kind === 'photo') p.parts ||= [{ name: 'cover', type: 'image/jpeg', blob: p.cover }];
      const [route, words] = await this.#deliver(p, lead, on);
      this.forget(p);
      if (p.goal && p.source?.mix) studio.reached(p.source.mix);
      if (p.kind === 'song') session.posted++;
      jot('up');
      session.say(words); session.refreshMe(); arriveAt(route);
    } catch (e) {
      if (e.code === 'cancelled' || !this.all.includes(p)) return;
      const real = e instanceof ApiError ? e : (console.error(e), new ApiError(0, 'offline', '')), why = session.trouble(real), no = !real.passing;
      jot(`${no ? 'refused' : 'lost'} at ${Math.floor(p.progress * 100)}%: ${real.code} ${real.status}`);
      p.refused = no; p.failed = no ? why : 'The connection was lost';
      if (no) {
        // Nothing half done stays on the server, and no verse without its battle.
        if (p.id && p.kind !== 'verse' && (!p.live || battle(p))) session.quietly(() => api.delete(`${base(p)}/${p.id}`));
        p.sent = []; p.live = false; p.id = null; p.why = why; this.#note(p);
        this.onRefused?.(p);
      }
      this.emit();
    }
  }
  /** Waits for the converted song, and says how much of the bar that took. */
  async #ready(p, on) {
    const preview = p.kind === 'song', it = this.shrink?.fits(p.source.key, preview) ? this.shrink : new Shrink(p.source.key, p.source.blob, preview);
    if (this.shrink === it) this.shrink = null;
    const lead = it.done ? 0 : 0.5;
    while (!it.done) { p.step = it.says; p.progress = it.progress * lead; this.emit(); await wait(60); try { on(); } catch (e) { it.stop(); throw e; } }
    p.step = 'Getting it ready';
    const m = await it.made;
    if (p.goal?.matchup && m.durationMs > 90000) throw new Error("Trim this verse to 90 seconds or less.");
    p.parts = [{ name: 'audio', type: 'audio/ogg', blob: m.song }, m.preview && { name: 'preview', type: 'audio/ogg', blob: m.preview }, p.cover && { name: 'cover', type: 'image/jpeg', blob: p.cover }].filter(Boolean);
    p.body = { ...p.body, durationMs: m.durationMs, peaks: m.peaks, ...(m.hits && { hits: m.hits }), ...(m.facts && { facts: m.facts }), ...(m.mapped && { mapped: m.mapped }), bytes: p.parts.reduce((n, x) => n + x.blob.size, 0) };
    p.kept = Promise.resolve(p.kept).then(() => this.#write(p));
    return lead;
  }
  async #deliver(p, lead, on) {
    p.step = 'Sending'; p.progress = lead; this.emit(); jot('sending');
    const g = p.goal, ask = (block) => this.#patiently(p, block, on);
    // No use sending a verse to a battle that closed in the meantime.
    if (g?.kind === 'answer' && !p.live && (await ask(() => api.get(`/v1/battles/${g.battle}`))).battle.status !== 'open') throw new ApiError(409, 'battle_closed', "This battle isn't open any more");
    try { await this.#put(p, lead, ask); } catch (e) {
      // The server clears away what was left half sent for a day.
      if (e.code !== 'no_track' && e.code !== 'no_beat') throw e;
      p.sent = []; p.live = false; p.id = null; await this.#put(p, lead, ask);
    }
    const id = p.id;
    if (p.kind === 'verse') return [`/cypher/${g.cypher.id}`, 'Your verse is in'];
    if (p.kind === 'cypher') return [`/cypher/${id}`, 'Your cypher is open'];
    if (g?.kind === 'shared') return [`/track/${id}`, "It is out, on everybody's page"];
    if (g?.kind === 'cypher') return [`/track/${id}`, "The cypher is up, on everybody's page"];
    if (p.kind === 'photo') return [`/track/${id}`, 'Posted'];
    if (p.kind === 'beat') return [`/beat/${id}`, "Your beat is up. You'll hear when someone gets on it"];
    if (g?.matchup) {
      await ask(() => api.post('/v1/matches/' + encodeURIComponent(g.matchup) + '/verse', { round: g.round, trackId: id }));
      return ['/battles?tab=4', 'Round submitted'];
    }
    if (g?.kind === 'callout') {
      const b = await this.#callOut(id, g, ask), said = g.who ? `@${g.who} has been called out` : 'Your battle is open';
      // A server from before blind battles puts it up for everybody to hear, and that has to be said.
      return [`/battle/${b.id}`, g.visible || b.blind ? said : `${said}. People can hear your verse`];
    }
    if (g?.kind === 'answer') { await this.#answer(id, g, ask); return [`/battle/${g.battle}`, 'Your answer is in. Voting is open']; }
    if (g?.kind === 'contest') { const t = (await ask(() => api.get(`/v1/tracks/${id}`))).track; return [`/contest/${g.contest}`, t.contestId === g.contest ? `You're in ${g.title}` : `Posted, but ${g.title} is closed`]; }
    return [`/track/${id}`, 'Posted, and up for judging'];
  }
  /** The post itself, its files side by side, and then live. Each step that was done before is skipped. */
  async #put(p, lead, ask) {
    if (p.kind === 'verse') p.id = p.goal.cypher.id;
    if (!p.id) { const r = await ask(() => api.post(base(p), p.body)); p.id = r.cypher?.id || r.id; this.#note(p); }
    const total = Math.max(1, p.parts.reduce((n, x) => n + x.blob.size, 0)), moved = {}, show = () => { p.progress = lead + (1 - lead) * 0.96 * (Object.values(moved).reduce((a, b) => a + b, 0) / total); this.emit(); };
    // One after the other: on a slow line two at once only make each other late.
    for (const x of p.parts) {
      const size = x.blob.size, at = p.kind === 'verse' ? `${base(p)}/${p.id}/verse?ms=${p.body.durationMs}` : `${base(p)}/${p.id}/${p.kind === 'cypher' ? 'beat' : x.name}`, on = (f) => { moved[x.name] = f * size; show(); };
      if (p.sent.includes(x.name)) { on(1); continue; }
      if (x.name === 'cover') await ask(() => api.upload(at, x.blob, x.type, on, p.stop.signal)); else await inPieces(at, x.blob, x.type, on, p.stop.signal, ask);
      p.sent.push(x.name); this.#note(p);
    }
    if (p.kind === 'verse' || p.kind === 'cypher') p.live = true; // there with its file
    if (!p.live) {
      // It may have gone live and only the answer was lost.
      try { await ask(() => api.post(`${base(p)}/${p.id}/publish`)); } catch (e) { if (e.code !== 'already_published') throw e; }
      p.live = true; this.#note(p);
    }
    // The beat is up either way: a server that can't read the beat maker's note, or doesn't know of any, does without.
    if (p.kind === 'beat' && p.note) try { await ask(() => api.put(`/v1/beats/${p.id}/music`, { made: JSON.parse(p.note) })); } catch (e) { if (!(e instanceof ApiError) || e.passing) throw e; }
    p.progress = 0.98; this.emit();
  }
  async #callOut(id, g, ask) {
    try { return (await ask(() => api.post('/v1/battles', { trackId: id, to: g.who, blind: !g.visible }))).battle; } catch (e) {
      // Called out already, on a try whose answer was lost.
      const mine = e.code === 'track_in_battle' && (await api.get('/v1/battles?tab=mine')).battles.find((b) => b.by?.id === id);
      if (!mine) throw e;
      return mine;
    }
  }
  async #answer(id, g, ask) {
    try { await ask(() => api.post(`/v1/battles/${g.battle}/answer`, { trackId: id })); } catch (e) { if (e.code !== 'battle_closed' || (await api.get(`/v1/battles/${g.battle}`)).battle.to?.id !== id) throw e; }
  }
  /** Tries [block] again as long as only the connection stands in its way. */
  async #patiently(p, block, on) {
    const since = Date.now();
    for (let pause = FIRST_WAIT; ; pause = Math.min(20_000, pause * 2)) {
      on();
      try { const r = await block(); p.step = 'Sending'; return r; } catch (e) {
        on();
        if (!(e instanceof ApiError) || !e.passing || Date.now() - since > PATIENCE) throw e;
        p.step = navigator.onLine === false ? 'Waiting for a connection' : 'Trying again'; this.emit(); jot(`again at ${Math.floor(p.progress * 100)}%: ${e.code} ${e.status}`);
        const before = navigator.onLine, end = Date.now() + pause;
        // A new connection ends the wait.
        while (Date.now() < end && !(navigator.onLine && !before)) { await wait(Math.min(pause, 300)); on(); }
      }
    }
  }
}
const base = (p) => (p.kind === 'beat' ? '/v1/beats' : p.kind === 'verse' || p.kind === 'cypher' ? '/v1/cyphers' : '/v1/tracks');
const battle = (p) => p.goal?.kind === 'callout' || p.goal?.kind === 'answer';
const FORMS = /^\/(post|photo|post-beat|verse|new-cypher|collab\/new|beats)(\?|$)/;
/** After an upload: to what came of it, unless the person has gone on to something else. */
function arriveAt(route) {
  const top = session.stack[session.stack.length - 1];
  if (!top) { if (session.tab !== 'studio') session.open(route); return; }
  if (!/^\/(post|photo|post-beat|verse|new-cypher|collab\/new)(\?|$)/.test(top.path)) return;
  let n = 0;
  while (n < session.stack.length && FORMS.test(session.stack[session.stack.length - 1 - n].path)) n++;
  session.arriveOver(n, route);
}
export const uploads = new Uploads();
session.leaving.push(() => uploads.clear());
document.addEventListener('visibilitychange', () => uploads.awake());
