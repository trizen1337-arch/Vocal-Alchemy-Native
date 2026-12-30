// Small helpers shared by every route: responses, errors, ids, hashing, time.

export class HttpError extends Error {
  constructor(status, code, message) {
    super(message || code);
    this.status = status;
    this.code = code;
  }
}

export const fail = (status, code, message) => {
  throw new HttpError(status, code, message);
};

export function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', ...headers },
  });
}

export const privateJson = (data) => json(data, 200, { 'cache-control': 'private, no-store' });

export async function body(request) {
  const type = request.headers.get('content-type') || '';
  if (!type.includes('application/json')) return {};
  try {
    const value = await request.json();
    return value && typeof value === 'object' ? value : {};
  } catch {
    fail(400, 'bad_json');
  }
}

/** Clock and randomness come from env so tests can fix them. */
export const now = (env) => (env.clock ? env.clock() : Date.now());
export const rand = (env) => (env.random ? env.random() : Math.random());

const ALPHABET = '0123456789abcdefghjkmnpqrstvwxyz';
export function newId(prefix = '') {
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  let s = '';
  for (const b of bytes) s += ALPHABET[b & 31];
  return prefix + s;
}

export function randomToken(bytes = 32) {
  const raw = crypto.getRandomValues(new Uint8Array(bytes));
  return base64url(raw);
}

export function base64url(raw) {
  let s = '';
  for (const b of raw) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export async function sha256(text) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** "2026-12-24" in UTC. */
export function dayOf(ms) {
  return new Date(ms).toISOString().slice(0, 10);
}

/** ISO week, "2026-W52". Weeks start Monday, UTC. */
export function weekOf(ms) {
  const d = new Date(ms);
  const day = (d.getUTCDay() + 6) % 7; // Monday = 0
  const thursday = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() - day + 3));
  const yearStart = Date.UTC(thursday.getUTCFullYear(), 0, 1);
  const week = Math.ceil(((thursday - yearStart) / 86400000 + 1) / 7);
  return `${thursday.getUTCFullYear()}-W${String(week).padStart(2, '0')}`;
}

/** Monday 00:00 UTC of the week holding [ms]. */
export function weekStart(ms) {
  const d = new Date(ms);
  const day = (d.getUTCDay() + 6) % 7;
  return Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() - day);
}

export const HOUR = 3600_000;
export const DAY = 24 * HOUR;

export function str(value, { min = 0, max = 200, name = 'field' } = {}) {
  if (typeof value !== 'string') fail(400, 'bad_field', `${name} must be text`);
  const v = value.trim();
  if (v.length < min || v.length > max) fail(400, 'bad_field', `${name} must be ${min}-${max} characters`);
  return v;
}

export function int(value, { min, max, name = 'field' } = {}) {
  const v = Number(value);
  if (!Number.isInteger(v) || v < min || v > max) fail(400, 'bad_field', `${name} must be a whole number ${min}-${max}`);
  return v;
}

export function flag(env, name) {
  return String(env[name] || '').toLowerCase() === 'true';
}

export function num(env, name, fallback) {
  const v = Number(env[name]);
  return Number.isFinite(v) && env[name] !== undefined && env[name] !== '' ? v : fallback;
}

/** The song store (R2). Until the bucket is bound, audio routes say so instead of failing. */
export function bucket(env) {
  if (!env.MEDIA) fail(503, 'storage_not_ready', 'Song storage is not set up yet');
  return env.MEDIA;
}

/** Adds to a number that is more than a count of rows; those the database keeps itself (migration 0007). */
export const bump = (env, table, column, id, by = 1, key = 'id') =>
  env.DB.prepare(`UPDATE ${table} SET ${column} = MAX(0, ${column} + ?) WHERE ${key} = ?`).bind(by, id);

/** "?, ?, ?" for a list of ids. */
export const marks = (list) => list.map(() => '?').join(', ');

// Beta 5 put permanent recognition into these queues. Keep its cached
// lineups separate even if that Worker refills them during a rollout.
const cacheKey = (key) => (key === 'hot' || key === 'radio') ? `${key}:2` : key;

/** Work whose answer is the same for everyone, kept for [ttlMs] in the database. */
export async function cached(env, key, ttlMs, make) {
  const versionedKey = cacheKey(key);
  const t = now(env);
  const hit = await env.DB.prepare(`SELECT value FROM cache WHERE key = ? AND until > ?`).bind(versionedKey, t).first();
  if (hit) return JSON.parse(hit.value);
  const value = await make();
  await env.DB.prepare(`INSERT OR REPLACE INTO cache (key, value, until) VALUES (?, ?, ?)`)
    .bind(versionedKey, JSON.stringify(value), t + ttlMs).run();
  return value;
}

/** For after a change people expect to see at once. */
export const forget = (env, key) => env.DB.prepare(`DELETE FROM cache WHERE key = ?`).bind(cacheKey(key));
