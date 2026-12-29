import { RULES } from './rules.js';
import { fail, newId, now, sha256 } from './util.js';

// Cloudflare sets this header on ingress. Do not use X-Forwarded-For or
// caller-provided device IDs as rate-limit identities.
async function addressKey(request) {
  const address = request.headers.get('cf-connecting-ip');
  if (!address) return 'unknown';
  if (/^\d{1,3}(?:\.\d{1,3}){3}$/.test(address)) return sha256(address);
  try {
    const canonical = new URL(`http://[${address}]/`).hostname.slice(1, -1);
    const [head, tail] = canonical.split('::');
    const left = head ? head.split(':') : [];
    const right = tail ? tail.split(':') : [];
    const parts = tail === undefined ? left : [...left, ...Array(8 - left.length - right.length).fill('0'), ...right];
    // Treat IPv4-mapped addresses like their native IPv4 representation.
    if (parts.slice(0, 5).every(part => part === '0') && parts[5] === 'ffff') {
      const [high, low] = parts.slice(6).map(part => parseInt(part, 16));
      return sha256([high >> 8, high & 255, low >> 8, low & 255].join('.'));
    }
    return sha256(parts.slice(0, 4).join(':'));
  } catch {
    return 'unknown';
  }
}

export async function reserveAnonymous(env, request, scope, handle) {
  const source = `auth:${scope}:${await addressKey(request)}`;
  const limits = [[source, RULES.addressFailuresAllowed]];
  if (handle) limits.push([`${source}:${handle.toLowerCase()}`, RULES.loginFailuresAllowed]);
  return reserve(env, limits);
}

export function reserveVerified(env, scope, id) {
  return reserve(env, [[`auth:${scope}:${id}`, RULES.loginFailuresAllowed]]);
}

async function reserve(env, limits) {
  const attempt = newId();
  const at = now(env);
  // SQLite evaluates and writes the reservation in one statement. Concurrent
  // requests can't all see the same unused slots before verifying credentials.
  const result = await env.DB.prepare(
    `WITH limits(bucket, ceiling) AS (VALUES ${limits.map(() => '(?, ?)').join(', ')})
     INSERT INTO login_failures (handle, at, attempt_id)
     SELECT bucket, ?, ? FROM limits
     WHERE NOT EXISTS (
       SELECT 1 FROM limits AS candidate
       WHERE (SELECT COUNT(*) FROM login_failures
              WHERE handle = candidate.bucket AND at > ?) >= candidate.ceiling
     )`,
  ).bind(...limits.flat(), at, attempt, at - RULES.loginWindowMs).run();
  if (!result.meta.changes) fail(429, 'too_many_tries', 'Too many tries. Wait 15 minutes and try again');
  return attempt;
}

export function releaseAttempt(env, attempt) {
  return env.DB.prepare('DELETE FROM login_failures WHERE attempt_id = ?').bind(attempt);
}
