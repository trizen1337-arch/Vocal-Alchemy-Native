// What every screen shares: talking to the server, who is signed in, which
// screens are open, and what is fetched. The Android app's SocialSession,
// for a browser.
import { useState, useEffect, useLayoutEffect, useRef, createContext, useContext } from './vendor/preact.js';
import { emailPasswordKey, passwordKey } from './password.js';

// Small stores ---------------------------------------------------------------

/** Something that changes, and the screens that want to know. */
export class Store {
  #subs = new Set();
  #due = false;
  emit() {
    if (this.#due) return;
    this.#due = true;
    queueMicrotask(() => { this.#due = false; for (const f of [...this.#subs]) f(); });
  }
  on(f) { this.#subs.add(f); return () => this.#subs.delete(f); }
}
export function useStore(store) {
  const [, turn] = useState(0);
  useLayoutEffect(() => store.on(() => turn((n) => n + 1)), [store]);
  return store;
}

/** Whether the screen this runs in is the one in front. */
export const Front = createContext(true);
export const useFront = () => useContext(Front);

// Things kept in this browser. Private windows may refuse; then nothing is kept.
export const keep = {
  get(name, or = null) { try { const v = localStorage.getItem('dvx.' + name); return v === null ? or : JSON.parse(v); } catch { return or; } },
  set(name, value) { try { if (value === null || value === undefined) localStorage.removeItem('dvx.' + name); else localStorage.setItem('dvx.' + name, JSON.stringify(value)); } catch { /* full or refused */ } },
};

// The server -----------------------------------------------------------------

export class ApiError extends Error {
  constructor(status, code, message) { super(message); this.status = status; this.code = code; }
  /** Worth trying again by itself: no line, or the server is having a moment. */
  get passing() { return this.status === 0 || this.status === 408 || (this.status >= 500 && this.status !== 507); }
}
const FRIENDLY = {
  signed_out: 'Signed out. Sign in again', banned: 'This account is suspended', no_track: "That song isn't there any more", no_room: "That room isn't there any more",
  no_user: 'Nobody has that handle', no_battle: "That battle isn't there any more", no_beat: "That beat isn't there any more", no_crew: "That crew isn't there any more",
  not_found: "This part of Deivox isn't ready yet. Try again later", self: "That's you", blocked: 'You two have blocked each other', storage_not_ready: "Uploads aren't set up yet",
  owner_only: 'Only the owner can do that', not_yours: "That isn't yours to change", too_big: 'That file is too big', age_restricted: "This account can't do that right now", already_published: 'That is already out',
};
const friendly = (code, status) => FRIENDLY[code] || (status === 0 ? "Can't reach Deivox right now" : `Something went wrong (${status})`);

/** Notes on every song when it was heard of, so an older list never overrules what was tapped since. */
function stamp(x, t) {
  if (!x || typeof x !== 'object') return x;
  if (Array.isArray(x)) { for (const y of x) stamp(y, t); return x; }
  if (x.artist && x.id && 'likes' in x) x.seen = t;
  for (const k in x) if (x[k] && typeof x[k] === 'object') stamp(x[k], t);
  return x;
}

const authPaths = new Set(['/v1/signup', '/v1/login', '/v1/signout', '/v1/password/claim', '/v1/google/start', '/v1/google/finish']);
async function call(method, path, body, type) {
  let r;
  try {
    const raw = body instanceof Blob || body instanceof Uint8Array;
    r = await fetch(path, {
      method, credentials: 'same-origin',
      signal: authPaths.has(path) ? AbortSignal.timeout?.(60000) : undefined,
      headers: { accept: 'application/json', ...(body === undefined ? {} : { 'content-type': type || 'application/json' }) },
      body: body === undefined ? undefined : raw ? body : JSON.stringify(body),
    });
  } catch { throw new ApiError(0, 'offline', "Can't reach Deivox right now"); }
  const answer = await r.json().catch(() => {
    if (r.ok && authPaths.has(path)) {
      throw new ApiError(502, 'incomplete', 'Incomplete sign-in response');
    }
    return {};
  });
  if (answer.error === 'rules_required') session.askForRules();
  if (!r.ok) throw Object.assign(new ApiError(r.status, answer.error || `http_${r.status}`, answer.message || friendly(answer.error, r.status)), answer.missing && { missing: answer.missing });
  return stamp(answer, performance.now());
}
/** Sends a file and says how far it is, which fetch can't. */
function upload(path, blob, type, progress = () => {}, signal) {
  return new Promise((ok, no) => {
    const x = new XMLHttpRequest();
    x.open('PUT', path);
    x.setRequestHeader('content-type', type);
    x.responseType = 'text';
    // Writing has no limit of its own; on a dead line it would sit there for ever. "All of it is sent" only means that
    // the phone has it in hand: on a slow line most of it is still on its way, and nothing more is heard until the answer.
    let stalled, done = false;
    const patience = () => { clearTimeout(stalled); stalled = setTimeout(() => x.abort(), done ? 150_000 : 60_000); };
    patience();
    x.upload.onprogress = (e) => { done = !!e.total && e.loaded >= e.total; patience(); if (e.total) progress(e.loaded / e.total); };
    x.onload = () => {
      clearTimeout(stalled);
      let a = {}; try { a = JSON.parse(x.responseText); } catch { /* no words */ }
      if (a.error === 'rules_required') session.askForRules();
    if (x.status >= 200 && x.status < 300) ok(a); else no(new ApiError(x.status, a.error || `http_${x.status}`, a.message || friendly(a.error, x.status)));
    };
    x.onerror = x.onabort = () => { clearTimeout(stalled); no(new ApiError(0, signal?.aborted ? 'cancelled' : 'offline', "Can't reach Deivox right now")); };
    signal?.addEventListener('abort', () => x.abort());
    x.send(blob);
  });
}

const PIECE = { first: 256 * 1024, least: 32 * 1024, most: 1024 * 1024, quick: 5000 };
/**
 * Sends a file so that a line that breaks costs one piece and never all of it. The
 * pieces shrink where it is bad and grow where it is good. [ask] runs one step again
 * for as long as only the connection is in its way; [path] is where the whole file would go.
 */
export async function inPieces(path, blob, type, progress, signal, ask) {
  // What the address asks besides goes along with every piece.
  const [at, more] = path.split('?'), and = more ? `&${more}` : '', size = blob.size, whole = () => ask(() => upload(path, blob, type, progress, signal));
  if (size <= PIECE.first) return whole();
  let long = PIECE.first, got = null;
  for (;;) {
    let a;
    try {
      a = await ask(async () => {
        try {
          // After a break the server knows best what came through.
          if (got === null) { got = (await call('GET', `${at}/piece?size=${size}${and}`)).got; progress(got / size); }
          const from = got, part = blob.slice(from, Math.min(size, from + long)), t = performance.now();
          const r = await upload(`${at}/piece?at=${from}&size=${size}${and}`, part, 'application/octet-stream', (f) => progress((from + f * part.size) / size), signal);
          if (performance.now() - t < PIECE.quick) long = Math.min(PIECE.most, long * 2);
          return r;
        } catch (e) { got = null; long = Math.max(PIECE.least, long / 2); throw e; }
      });
    } catch (e) {
      if (e.code === 'not_found') return whole();  // a server from before the pieces
      throw e;
    }
    got = a.got; progress(got / size);
    if (a.done) return a;
  }
}
const bare = (o) => { const r = {}; for (const k in o) if (o[k] !== undefined && o[k] !== '') r[k] = o[k]; return r; };
export const q = encodeURIComponent;
export const api = {
  get: (p) => call('GET', p),
  post: (p, b) => call('POST', p, b === undefined ? undefined : bare(b)),
  /** Sends every field as it is, empty ones too. */
  put: (p, b) => call('PUT', p, b),
  patch: (p, b) => call('PATCH', p, b),
  delete: (p, b) => call('DELETE', p, b === undefined ? undefined : bare(b)),
  /** PUT where [on], DELETE where not: likes, follows, saves, mutes. */
  set: (p, on) => call(on ? 'PUT' : 'DELETE', p),
  upload,
  picture: (p, blob) => call('PUT', p, blob, 'image/jpeg'),
};

// People and songs -----------------------------------------------------------

export const label = (p) => (p ? (p.displayName && p.displayName.trim()) || p.handle || '' : '');
export const peopleOn = (t) => [t.artist, ...(t.feats || [])].filter(Boolean);
export const names = (t) => [...peopleOn(t).map(label), ...(t.guests || [])].join(', ');
export const isPhoto = (t) => t.kind === 'photo';
export const GENRES = [['boom-bap', 'Boom bap'], ['trap', 'Trap'], ['drill', 'Drill'], ['melodic', 'Melodic'], ['lo-fi', 'Lo-fi'], ['conscious', 'Conscious'], ['storytelling', 'Storytelling'], ['freestyle', 'Freestyle'], ['gospel', 'Gospel'], ['r-and-b', 'R&B'], ['rock', 'Rock'], ['electronic', 'Electronic'], ['other', 'Other']];
/** "west coast" as it is shown. */
export const kindName = (t) => ({ 'r&b': 'R&B' }[t] || (t ? t[0].toUpperCase() + t.slice(1) : t));
export const genreName = (k) => (GENRES.find((g) => g[0] === k) || [0, k])[1];
export const tidy = (n) => (n % 1 === 0 ? String(n) : n.toFixed(1));
export const beatFacts = (b) => [b.bpm ? `${tidy(b.bpm)} BPM` : null, b.key || null, b.genre ? genreName(b.genre) : null].filter(Boolean).join(' · ');
const EARS = { new: 'New judge', shaky: 'Shaky ear', fair: 'Fair ear', good: 'Good ear', sharp: 'Sharp ear', golden: 'Golden ear' };
/** What a judge's rank is called. */
export const earName = (rank) => EARS[rank] || null;
export const word = (n) => (n <= 2 ? 'Weak' : n <= 4 ? 'Rough' : ['Okay', 'Decent', 'Solid', 'Strong', 'Fire'][n - 5] || 'Perfect');

// Numbers and times ----------------------------------------------------------

// The app writes its dates day first whatever the phone is set to; so does this.
const part = (at, o) => new Date(at).toLocaleDateString(undefined, o);
const dMMM = (at) => `${new Date(at).getDate()} ${part(at, { month: 'short' })}`;
export function ago(at, now = Date.now()) {
  const s = Math.max(0, Math.floor((now - at) / 1000));
  if (s < 60) return 'now';
  if (s < 3600) return `${Math.floor(s / 60)} min`;
  if (s < 86400) return `${Math.floor(s / 3600)} h`;
  if (s < 7 * 86400) return `${Math.floor(s / 86400)} d`;
  return s < 330 * 86400 ? dMMM(at) : day(at);
}
export function left(at, now = Date.now()) {
  const m = Math.max(0, Math.floor((at - now) / 60000));
  if (m >= 2880) return `${Math.floor(m / 1440)} d ${Math.floor((m % 1440) / 60)} h`;
  if (m >= 60) return `${Math.floor(m / 60)} h ${m % 60} min`;
  return `${m} min`;
}
export const day = (at) => `${dMMM(at)} ${new Date(at).getFullYear()}`;
export const shortDay = dMMM;
export const month = (at) => `${part(at, { month: 'short' })} ${new Date(at).getFullYear()}`;
export const weekday = (at) => part(at, { weekday: 'long' });
export const wholeDay = (at) => `${weekday(at)}, ${new Date(at).getDate()} ${part(at, { month: 'long' })}`;
export const longDay = (at) => `${new Date(at).getDate()} ${part(at, { month: 'long' })}`;
export const hour = (at) => { const d = new Date(at); return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`; };
export const grouped = (n) => Math.round(n).toLocaleString('en-US');
export const compact = (n = 0) => (n >= 1e6 ? `${(n / 1e6).toFixed(1)}M` : n >= 1e5 ? `${Math.floor(n / 1000)}K` : n >= 1e4 ? `${(n / 1e3).toFixed(1)}K` : grouped(n));
export const count = (n = 0, one, many = one + 's') => (n === 1 ? `1 ${one}` : `${compact(n)} ${many}`);
export const clock = (ms) => { const s = Math.max(0, Math.floor((ms || 0) / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };

// Where we are ---------------------------------------------------------------

export const TABS = { '/': 'feed', '/studio': 'studio', '/radio': 'radio', '/listen': 'radio', '/discover': 'discover', '/me': 'me' };
const pathOf = (tab) => Object.keys(TABS).find((k) => TABS[k] === tab);
const SETTLED = 3000;
let seq = 0;

class Session extends Store {
  #me = null;
  /** null: not known yet; false: signed out. */
  get me() { return this.#me; }
  set me(x) { this.#me = x; if (x) keep.set('listener', x.hereFor === 'listen'); }
  /** Here to listen and be around people: a simpler app, without the studio. As it was last time until the server has said. */
  get listener() { return this.#me ? this.#me.hereFor === 'listen' && !this.#me.young : this.#me === null && keep.get('listener') === true; }
  tab = 'feed';
  feedSection = 0;
  selectFeedSection = (index) => {
    if (index === 4 && !this.listener) this.select('radio');
    else if (index >= 0 && index <= 3) {
      this.feedSection = index;
      if (this.tab !== 'feed') this.select('feed'); else this.emit();
    }
  };
  /** Screens over the tab, oldest first: {key, path}. */
  stack = [];
  message = null;
  offline = false;
  sheet = null;
  unreadChats = 0;
  unreadActivity = 0;
  gone = new Set();
  blockTurn = 0;
  posted = 0;
  // Never show an earlier session's recovery code before identity is known.
  get recovery() {
    return this.me?.id && this.pendingRecovery?.id === this.me.id ? this.pendingRecovery.code : null;
  }
  pendingRecovery = keep.get('recovery');
  /** What screens fetched lately, so going back shows it at once while it is fetched again. */
  kept = new Map();
  #touched = new Map();
  #follows = new Map();
  #plays = new Map();
  #bouts = new Map();
  #hush = 0;

  get signedIn() { return !!this.me; }
  isMe = (p) => !!p && !!this.me && p.handle?.toLowerCase() === this.me.handle.toLowerCase();

  // Screens ------------------------------------------------------------------

  start() {
    history.scrollRestoration = 'manual';
    const at = location.pathname + location.search;
    if (TABS[location.pathname]) this.tab = TABS[location.pathname]; else { this.stack = [{ key: ++seq, path: at }]; this.first = true; }
    history.replaceState({ n: this.stack.length, tab: this.tab }, '', at);
    addEventListener('popstate', (e) => this.#moved(e.state));
    addEventListener('online', () => this.cameBack());
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') this.cameBack(); });
  }
  #moved(state) {
    // Back closes a sheet first, and stays where it was.
    if (this.sheet) {
      history.pushState({ n: this.stack.length, tab: this.tab }, '', this.path);
      if (this.sheet.guard && !this.sheet.guard()) return;
      this.sheet = null;
      return this.emit();
    }
    const n = state?.n ?? 0;
    const at = location.pathname + location.search;
    if (state?.paths && n > this.stack.length) this.stack = state.paths.map(path => ({ key: ++seq, path }));
    else if (n < this.stack.length) this.stack = this.stack.slice(0, n);
    else if (n > this.stack.length || (n && this.stack[n - 1].path !== at)) this.stack = [...this.stack.slice(0, n - 1), { key: ++seq, path: at }];
    if (state?.tab) this.tab = state.tab;
    else if (TABS[location.pathname]) this.tab = TABS[location.pathname];
    this.emit();
    const then = this.#then; this.#then = null; then?.();
  }
  get path() { return this.stack.length ? this.stack[this.stack.length - 1].path : pathOf(this.tab); }
  open = (path) => {
    this.sheet = null;
    if (TABS[path]) return this.select(TABS[path]);
    if (this.path !== path) {
      this.stack = [...this.stack, { key: ++seq, path }];
      history.pushState({ n: this.stack.length, tab: this.tab }, '', path);
    }
    this.emit();
  };
  /** Opens [path] in place of the screen on top. */
  swap = (path) => {
    this.sheet = null;
    if (!this.stack.length) return this.open(path);
    this.stack = [...this.stack.slice(0, -1), { key: ++seq, path }];
    history.replaceState({ n: this.stack.length, tab: this.tab }, '', path);
    this.emit();
  };
  back = () => {
    if (this.sheet) return this.hideSheet();
    if (!this.stack.length) return;
    // Come to by a link from outside, there is nothing of ours behind it.
    if (this.stack.length === 1 && this.first) { this.stack = []; this.first = false; history.replaceState({ n: 0, tab: this.tab }, '', pathOf(this.tab)); return this.emit(); }
    history.back();
  };
  /** Where someone starts who came without going anywhere in particular. */
  firstTab(tab) { this.tab = tab; history.replaceState({ n: 0, tab }, '', pathOf(tab)); this.emit(); }
  /** Leaves [n] screens at once. */
  backBy = (n) => { this.sheet = null; n = Math.min(n, this.stack.length); if (this.first && n === this.stack.length) { this.first = false; this.stack = []; history.replaceState({ n: 0, tab: this.tab }, '', pathOf(this.tab)); return this.emit(); } if (n) history.go(-n); };
  /** Something too big for an address, kept for the screen it is handed to. */
  hand = (thing) => { const k = `h${++seq}`; this.handed.set(k, thing); return k; };
  handed = new Map();
  /** Puts [path] in place of the [n] screens on top. */
  arriveOver = (n, path) => { if (n <= 1) return this.swap(path); this.#then = () => this.swap(path); return history.go(1 - n); };
  #then = null;
  /** Things to clear away when the account is gone from here. */
  leaving = [];
  select = (tab) => {
    this.sheet = null;
    if (this.tab === tab && !this.stack.length) { this.again = (this.again || 0) + 1; return this.emit(); }
    // Desktop navigation can switch tabs several pages deep. Restore the whole
    // trail on browser Back so the next Back still lands on the parent.
    if (this.stack.length > 1) history.replaceState({ ...history.state, paths: this.stack.map(s => s.path) }, '', this.path);
    this.tab = tab;
    this.stack = [];
    this.first = false;
    history.pushState({ n: 0, tab }, '', pathOf(tab));
    this.emit();
  };
  show = (body, guard) => { this.sheet = { key: ++seq, body, guard }; this.emit(); };
  hideSheet = () => { if (this.sheet?.guard && !this.sheet.guard()) return; this.sheet = null; this.emit(); };
  say = (text) => {
    this.message = text;
    clearTimeout(this.#hush);
    this.#hush = setTimeout(() => { this.message = null; this.emit(); }, 4000);
    this.emit();
  };

  /** Opens what a notification or a news item points at: "track:t_1", "beatday". */
  follow_ = (target) => {
    const [kind, ...more] = target.split(':');
    const id = more.join(':');
    const to = {
      track: `/track/${id}`, battle: `/battle/${id}`, cypher: `/cypher/${id}`, contest: `/contest/${id}`, playlist: `/playlist/${id}`, beat: `/beat/${id}`, crew: `/crew/${id}`, user: `/u/${id}`, room: `/room/${id}`,
      shared: `/collab/${id}`, chat: `/chat/${id}`, collab: `/collab/${id}`, beatday: '/beatday', clash: '/charts/crews', top: '/charts/songs', judge: '/judge', chats: '/chats', activity: '/activity', feedback: `/feedback/${id}`, getfeedback: `/get-feedback/${id}`, teamreviews: '/reviews', listened: `/listened/${id}`,
      devices: '/security', me: '/me', stats: '/stats', problems: '/problems', membership: '/membership', shop: '/shop', radio: '/radio', listen: '/listen', station: `/station/${encodeURIComponent(id)}`, reports: '/reports', team: '/team', career: '/career', titles: '/titles', rules: '/rules',
    }[kind];
    // The rules are a page of their own, outside the app.
    if (kind === 'rules') open(to, '_blank', 'noopener'); else if (to) this.open(to);
  };
  go = (path) => (this.signedIn ? this.open(path) : this.open('/account'));

  // Asking the server --------------------------------------------------------

  trouble(e) {
    if (!(e instanceof ApiError)) { console.error(e); return 'Something went wrong here'; }
    if (e.code === 'signed_out' && this.me) { this.forget(); this.say(e.message); }
    if (e.status === 0 && !this.offline) { this.offline = true; this.emit(); }
    return e.status === 0 ? "Can't reach Deivox right now. The studio still works offline" : e.message;
  }
  #fine() { if (this.offline) { this.offline = false; this.emit(); } }
  /** Runs [block], turning failures into a message. */
  call = async (block) => { try { const r = await block(); this.#fine(); return r; } catch (e) { this.say(this.trouble(e)); return undefined; } };
  /** For polling: null on any failure, without a message. */
  quietly = async (block) => { try { const r = await block(); this.#fine(); return r; } catch (e) { this.trouble(e); return null; } };
  /** Runs something the server wants the password for again, asking for it when it does. */
  guarded = (block) => this.call(async () => {
    try { return await block(); } catch (e) { if (e.code !== 'confirm_first') throw e; this.askPassword(() => this.call(block)); }
  });
  askPassword = () => {};
  confirm = async (password) => api.post('/v1/me/confirm', { key: await passwordKey(this.me.handle, password) });

  // Songs, the same on every screen ------------------------------------------

  /** The song as it stands now: likes and reactions just given included, and whichever numbers are the latest. */
  now = (t) => {
    const n = Math.max(t.plays || 0, this.#plays.get(t.id) || 0);
    const x = this.#touched.get(t.id);
    if (!x || (t.seen || 0) >= x.until) return n > (t.plays || 0) ? { ...t, plays: n } : t;
    const { youLiked, likes, reactions, yourReactions, comments, link, plays } = x.t;
    return { ...t, youLiked, likes, reactions, yourReactions, comments, link, plays: Math.max(n, plays || 0) };
  };
  fresh = (t) => { this.#touched.set(t.id, { t, until: t.seen || 0 }); this.emit(); return t; };
  played(id, counted, all) { const n = all ?? (counted ? (this.#plays.get(id) || 0) + 1 : 0); if (n) { this.#plays.set(id, n); this.emit(); } }
  async #change(was, next, tell) {
    this.#touched.set(was.id, { t: next, until: Infinity });
    this.emit();
    await this.call(async () => {
      try { await tell(); } catch (e) { this.#touched.set(was.id, { t: was, until: performance.now() }); this.emit(); throw e; }
      if (this.#touched.get(was.id)?.t === next) this.#touched.set(was.id, { t: next, until: performance.now() + SETTLED });
    });
  }
  like = (t) => {
    if (!this.signedIn) return this.open('/account');
    const was = this.now(t), on = !was.youLiked;
    return this.#change(was, { ...was, youLiked: on, likes: Math.max(0, (was.likes || 0) + (on ? 1 : -1)) }, () => api.set(`/v1/tracks/${t.id}/like`, on));
  };
  react = (t, kind) => {
    if (!this.signedIn) return this.open('/account');
    const was = this.now(t), yours = was.yourReactions || [], on = !yours.includes(kind);
    const reactions = { ...was.reactions, [kind]: Math.max(0, (was.reactions?.[kind] || 0) + (on ? 1 : -1)) };
    if (!reactions[kind]) delete reactions[kind];
    return this.#change(was, { ...was, reactions, yourReactions: on ? [...yours, kind] : yours.filter((k) => k !== kind) }, () => api.set(`/v1/tracks/${t.id}/react/${kind}`, on));
  };
  commented = (t, by) => { const was = this.now(t); this.#touched.set(t.id, { t: { ...was, comments: Math.max(0, (was.comments || 0) + by) }, until: performance.now() + SETTLED }); this.emit(); };
  following = (p) => this.#follows.get(p.handle) ?? p.youFollow;
  follow = (p, on) => {
    if (!this.signedIn) return this.open('/account');
    const was = this.following(p);
    this.#follows.set(p.handle, on);
    this.emit();
    return this.call(async () => { try { await api.set(`/v1/users/${q(p.handle)}/follow`, on); } catch (e) { if (was === undefined) this.#follows.delete(p.handle); else this.#follows.set(p.handle, was); this.emit(); throw e; } });
  };
  /** The battle as it stands: what was heard and voted on here included. */
  bout = (b) => {
    const x = this.#bouts.get(b.id);
    if (!x) return b;
    const most = (k) => ({ by: Math.max(b[k]?.by || 0, x[k]?.by || 0), to: Math.max(b[k]?.to || 0, x[k]?.to || 0) });
    return { ...b, yourVote: b.yourVote ?? x.yourVote, byShare: b.byShare ?? x.byShare, votes: Math.max(b.votes || 0, x.votes || 0), comments: Math.max(b.comments || 0, x.comments || 0), heard: most('heard'), need: most('need') };
  };
  setBout(b) { this.#bouts.set(b.id, b); this.emit(); }

  // The account --------------------------------------------------------------

  keepRecovery(code) {
    if (!code) this.emailOff = null;
    this.pendingRecovery = code && this.me?.id ? { id: this.me.id, code } : null;
    keep.set('recovery', this.pendingRecovery);
    this.emit();
  }
  arrive(r) {
    if (!r?.user?.id) throw new ApiError(502, 'incomplete', 'Incomplete sign-in response');
    this.kept.clear();
    this.me = r.user;
    this.keepRecovery(r.recoveryCode);
    this.stack = [];
    this.feedSection = 0;
    this.select(this.listener ? 'radio' : 'feed');
    this.pulse();
  }
  rulesNeeded = false;
  askForRules = () => {
    if (!this.signedIn || this.rulesNeeded) return;
    this.rulesNeeded = true;
    this.emit();
  };
  dismissRules = () => { this.rulesNeeded = false; this.emit(); };
  forget() {
    this.rulesNeeded = false;
    this.me = false;
    this.unreadChats = this.unreadActivity = 0;
    this.kept.clear(); this.#touched.clear(); this.#plays.clear(); this.#follows.clear(); this.#bouts.clear();
    keep.set('listens', null);
    this.keepRecovery(null);
    for (const f of this.leaving) f();
    this.emit();
  }
  /** Somebody had an account on this device. Then signing in comes before joining. */
  get knownHere() { return !!keep.get('was'); }
  /** They said on this device that they're 18. Whoever joined before that was asked says it once. */
  get grown() { return keep.get('grown') === true; }
  sayGrown = () => { keep.set('grown', true); this.emit(); };
  async signup({ handle, name, invite, referral, password, dateOfBirth, hereFor, email, emailCode }) {
    const result = await api.post('/v1/signup', { handle, displayName: name, inviteCode: invite, referralCode: referral, dateOfBirth, hereFor, key: await passwordKey(handle, password), device: device(),
      ...(email && { email, emailCode, emailKey: await emailPasswordKey(email, password) }) });
    if (result.user && result.recoveryCode) keep.set('grown', true);
    this.arrive(result);
  }
  async login(handle, password, code) {
    const email = handle.includes('@') && !handle.startsWith('@') ? handle.trim().toLowerCase() : null;
    const proof = email ? { email, key: await emailPasswordKey(email, password) } : { handle, key: await passwordKey(handle, password) };
    this.arrive(await api.post('/v1/login', { ...proof, code, device: device() }));
  }
  async enableEmailSignIn(email, password) {
    const key = await passwordKey(this.me.handle, password);
    await api.post('/v1/me/confirm', { key });
    await api.put('/v1/me/email', { email, key, emailKey: await emailPasswordKey(email, password) });
  }
  async claim(handle, password, code) {
    const r = await api.post('/v1/password/claim', { handle, key: await passwordKey(handle, password), code, device: device() });
    this.arrive(r);
    this.emailOff = r.emailOff ? { email: r.emailOff, password } : null; this.emit();
  }
  /** Getting back in ended signing in by email. Kept with the password just typed only while the recovery code is on the screen, and never stored. */
  emailOff = null;
  async newPassword(password) {
    const identity = await api.get('/v1/me/identity').catch(error => { if (error.status !== 404) throw error; return null; });
    const email = identity?.emailSignIn ? identity.verifiedEmail : null;
    const r = await api.post('/v1/me/password', {
      key: await passwordKey(this.me.handle, password), email,
      emailKey: email ? await emailPasswordKey(email, password) : undefined,
    });
    if (r.recoveryCode) this.keepRecovery(r.recoveryCode);
    await this.refreshMe();
  }
  newRecoveryCode = () => this.guarded(async () => { const r = await api.post('/v1/me/recovery-code'); if (r.recoveryCode) this.keepRecovery(r.recoveryCode); });
  deleteAccount = () => this.guarded(async () => { await api.delete('/v1/me'); keep.set('was', null); this.forget(); this.select('studio'); this.say('Your account and everything you posted is deleted. Your songs in the studio are still here'); });
  signout = async () => {
    const result = await this.quietly(() => api.post('/v1/signout'));
    // JavaScript cannot clear the HttpOnly cookie on a failed request.
    if (!result?.ok) {
      this.say('Sign-out unconfirmed. Reconnect and sign out again before leaving this device. [DX-LOGOUT]');
      return;
    }
    this.forget();
    this.select('studio');
  };
  refreshMe = async (user) => {
    try { this.me = user || (await api.get('/v1/me')).user; this.me.team ??= this.me.owner ? 3 : this.me.role === 'admin' ? 2 : 0; this.#fine(); keep.set('was', this.me.handle); }
    catch (e) { if (e.status === 401 || e.status === 403) this.forget(); else { this.trouble(e); if (this.me === null) this.me = false; } }
    this.emit();
    return this.me;
  };
  pulse = async () => {
    if (!this.signedIn || this.me.young) return;
    const p = await this.quietly(() => api.get('/v1/pulse?barvis=1&cypher=1&shared=1&feedback=1&titles=1'));
    if (!p) return;
    this.unreadChats = p.chats || 0;
    this.unreadActivity = p.activity || 0;
    if (this.me) this.me = { ...this.me, credits: p.credits ?? this.me.credits };
    this.emit();
    if (p.titles) this.onTitles?.();
    // There is a line: whatever was heard without one goes out now.
    this.onPulse?.();
  };
  cameBack() { this.pulse(); this.onBack?.(); }

  // Small choices that stay in this browser
  flag(name, on) { if (on === undefined) return keep.get('flag.' + name, false); keep.set('flag.' + name, on || null); this.emit(); return on; }
}
export const session = new Session();
export const useSession = () => useStore(session);

/** What this is called in the list of signed-in devices. */
export function device() {
  const a = navigator.userAgent;
  const what = /iPad/.test(a) || (/Macintosh/.test(a) && navigator.maxTouchPoints > 1) ? 'iPad' : /iPhone/.test(a) ? 'iPhone' : /Android/.test(a) ? 'Android' : /Windows/.test(a) ? 'Windows' : /Mac/.test(a) ? 'Mac' : /CrOS/.test(a) ? 'Chromebook' : 'Linux';
  const by = /EdgA?\//.test(a) ? 'Edge' : /OPR\//.test(a) ? 'Opera' : /Firefox|FxiOS/.test(a) ? 'Firefox' : /SamsungBrowser/.test(a) ? 'Samsung Internet' : /Chrome|CriOS/.test(a) ? 'Chrome' : 'Safari';
  return `${what}, ${by}`;
}

// Fetching for a screen -------------------------------------------------------

const MAX_KEPT = 80;
const put = (k, v) => { session.kept.delete(k); session.kept.set(k, v); while (session.kept.size > MAX_KEPT) session.kept.delete(session.kept.keys().next().value); };

/** Something a screen fetched: null until it is here, [failed] when it couldn't be. A null key fetches nothing. */
export function useLoad(key, fetcher) {
  const [, turn] = useState(0);
  const l = useRef(null);
  if (l.current?.key !== key) {
    const mine = {
      key, value: session.kept.get(key) ?? null, failed: null, busy: false, live: true,
      set(v) { mine.value = v; if (v != null) put(key, v); if (mine.live) turn((n) => n + 1); },
      async again() {
        if (key === null) return;
        mine.busy = true; mine.failed = null; const at = (mine.turn = (mine.turn || 0) + 1);
        if (mine.live) turn((n) => n + 1);
        try { const v = await mine.fetcher(); if (at === mine.turn) { session.offline = false; mine.value = v; put(key, v); } } catch (e) { if (at === mine.turn) mine.failed = session.trouble(e); }
        if (at === mine.turn) { mine.busy = false; if (mine.live) turn((n) => n + 1); }
      },
    };
    l.current = mine;
  }
  l.current.fetcher = fetcher;
  useEffect(() => { const mine = l.current; mine.live = true; mine.again(); return () => { mine.live = false; }; }, [key]);
  return l.current;
}

/** A list that comes in pages. [fetcher](next) gives [items, next]. */
export function usePages(key, fetcher) {
  const [, turn] = useState(0);
  const l = useRef(null);
  if (l.current?.key !== key) {
    const was = session.kept.get(key);
    const mine = {
      key, items: was?.items ?? null, next: was?.next ?? null, at: was?.at ?? 0, failed: null, busy: false, live: true,
      get hasMore() { return mine.next != null; },
      async fetch(from) {
        mine.busy = true; mine.failed = null; const at = (mine.turn = (mine.turn || 0) + 1);
        if (mine.live) turn((n) => n + 1);
        try {
          const [list, next] = await mine.fetcher(from);
          if (at !== mine.turn) return;
          mine.items = from == null ? list : [...(mine.items || []), ...list];
          mine.next = next ?? null; mine.at = Date.now(); session.offline = false;
          put(key, { items: mine.items, next: mine.next, at: mine.at });
        } catch (e) { if (at === mine.turn) mine.failed = session.trouble(e); }
        if (at === mine.turn) { mine.busy = false; if (mine.live) turn((n) => n + 1); }
      },
      again: () => mine.fetch(null),
      more: () => { if (!mine.busy && mine.next != null) mine.fetch(mine.next); },
    };
    l.current = mine;
  }
  l.current.fetcher = fetcher;
  // Coming back to a list finds it as it was left, unless that was a while ago.
  useEffect(() => { const mine = l.current; mine.live = true; if (!mine.items || Date.now() - mine.at > 5 * 60_000) mine.again(); return () => { mine.live = false; }; }, [key]);
  return l.current;
}

/** Runs [work] every [ms] while this screen is in front and someone is looking. */
export function useEvery(ms, work, keys = []) {
  const front = useFront();
  const latest = useRef(work);
  latest.current = work;
  useEffect(() => {
    if (!front) return undefined;
    let over = false, timer = 0;
    const turn = async () => { if (document.visibilityState === 'visible') await latest.current(); if (!over) timer = setTimeout(turn, ms); };
    turn();
    const seen = () => { if (document.visibilityState === 'visible') { clearTimeout(timer); turn(); } };
    document.addEventListener('visibilitychange', seen);
    return () => { over = true; clearTimeout(timer); document.removeEventListener('visibilitychange', seen); };
  }, [front, ms, ...keys]);
}

/** [value] once it has stood still for [ms]. */
export function useSettled(value, ms = 300) {
  const [v, set] = useState(value);
  useEffect(() => { const t = setTimeout(() => set(value), ms); return () => clearTimeout(t); }, [value]);
  return v;
}

export async function copy(text) {
  try { await navigator.clipboard.writeText(text); } catch {
    const a = document.createElement('textarea');
    a.value = text; a.style.position = 'fixed'; a.style.opacity = '0';
    document.body.append(a); a.select(); document.execCommand('copy'); a.remove();
  }
}
/** Hands [text] to whatever the person shares with; where there is no such thing it is copied. */
export async function sendOut(text, url) {
  if (navigator.share) { try { await navigator.share(url ? { text, url } : { text }); return; } catch (e) { if (e.name === 'AbortError') return; /* the tap was too long ago for it: copied instead */ } }
  await copy(url ? `${text}\n${url}` : text);
  session.say('Copied. Paste it anywhere');
}
/** Saves a file to the device. */
export function saveAs(blob, name) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob); a.download = name;
  document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
}
