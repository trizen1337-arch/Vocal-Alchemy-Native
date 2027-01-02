import { RULES } from './rules.js';
import { DAY, fail, newId, now } from './util.js';

const secretOf = (env) => env.AUTH_ADDRESS_KEY || env.AUTH_PEPPER || fail(503, 'setup_needed', 'Sign-in is not set up right now');

async function keyed(env, purpose, value) {
  const bytes = new TextEncoder();
  const key = await crypto.subtle.importKey('raw', bytes.encode(secretOf(env)), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  const result = await crypto.subtle.sign('HMAC', key, bytes.encode(`deivox/${purpose}/v1:${value}`));
  return [...new Uint8Array(result)].map(byte => byte.toString(16).padStart(2, '0')).join('');
}

/** What stands for an email no account has. It is limited like one that has, so that being slowed down says nothing about who is here. */
export const unknownEmail = async (env, email) => 'email:' + await keyed(env, 'auth-email', email);

// Cloudflare sets this header on ingress. Do not use X-Forwarded-For or
// caller-provided device IDs as rate-limit identities.
async function addressKey(env, request) {
  secretOf(env); // without it nobody is let in, address or not
  const digest = value => keyed(env, 'auth-address', value);
  const address = request.headers.get('cf-connecting-ip');
  if (!address) return 'unknown';
  if (/^\d{1,3}(?:\.\d{1,3}){3}$/.test(address)) return digest(address);
  try {
    const canonical = new URL(`http://[${address}]/`).hostname.slice(1, -1);
    const [head, tail] = canonical.split('::');
    const left = head ? head.split(':') : [];
    const right = tail ? tail.split(':') : [];
    const parts = tail === undefined ? left : [...left, ...Array(8 - left.length - right.length).fill('0'), ...right];
    // Treat IPv4-mapped addresses like their native IPv4 representation.
    if (parts.slice(0, 5).every(part => part === '0') && parts[5] === 'ffff') {
      const [high, low] = parts.slice(6).map(part => parseInt(part, 16));
      return digest([high >> 8, high & 255, low >> 8, low & 255].join('.'));
    }
    return digest(parts.slice(0, 4).join(':'));
  } catch {
    return 'unknown';
  }
}

export async function reserveAnonymous(env, request, scope, handle) {
  const source = `auth:${scope}:${await addressKey(env, request)}`;
  const limits = [[source, RULES.addressFailuresAllowed]];
  if (handle) limits.push([`${source}:${handle.toLowerCase()}`, RULES.loginFailuresAllowed]);
  return reserve(env, limits);
}

export function reserveVerified(env, scope, id) {
  return reserve(env, [[`auth:${scope}:${id}`, RULES.loginFailuresAllowed]]);
}

/** Mail to a parent: so many a day for one account, and for one address whoever gives it. Kept for a day (settle.js). */
export async function reserveMail(env, id, hash) {
  await reserve(env, [[`young-mail:${id}`, 3], [`young-mail:${hash}`, 5], ['all-mails', mailsADay(env)]], DAY, "That's all the mail for today. Look in the spam folder too, or try again tomorrow");
}
// Every mail past what the plan includes costs money, so all code mails together have a limit too: CODE_MAILS_A_DAY, or this
// where it isn't set or isn't a whole number. 0 sends none.
// One rolling 24-hour budget shared atomically by parent mail and adult joining codes.
// Per database: the provider's account-wide limit still applies across environments.
const MAILS_A_DAY = 100;
export const mailsADay = (env) => { const n = String(env.MAILS_A_DAY ?? '').trim(); return /^\d{1,6}$/.test(n) ? +n : MAILS_A_DAY; };
const CODE_MAILS_A_DAY = 50;
export const codeMailsADay = (env) => { const n = String(env.CODE_MAILS_A_DAY ?? '').trim(); return /^\d{1,6}$/.test(n) ? +n : CODE_MAILS_A_DAY; };
/** A code for joining: so many a day for one address, and so many for everybody together. */
export async function reserveCodeMail(env, hash) {
  const mine = await reserve(env, [[`code-mail:${hash}`, 5]], DAY, "That's all the mail for today. Look in the spam folder too, or try again tomorrow");
  try { await reserve(env, [['code-mails', codeMailsADay(env)], ['all-mails', mailsADay(env)]], DAY, 'full'); }
  catch (e) {
    if (e.code !== 'too_many_tries') throw e;
    // Nothing went out, so it isn't one of theirs.
    await releaseAttempt(env, mine).run();
    fail(429, 'mail_full', 'No more codes can go out by mail today. Join with a username instead. It works right away');
  }
}
export const emailHash = (env, email) => keyed(env, 'join-email', email);
export const mailCode = (env, value) => keyed(env, 'join-code', value);
/** What stands for a parent's address. The address itself is never kept. */
export const parentHash = (env, email) => keyed(env, 'young-parent', email);

async function reserve(env, limits, within = RULES.loginWindowMs, full = 'Too many tries. Wait 15 minutes and try again') {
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
  ).bind(...limits.flat(), at, attempt, at - within).run();
  if (!result.meta.changes) fail(429, 'too_many_tries', full);
  return attempt;
}

export function releaseAttempt(env, attempt) {
  return env.DB.prepare('DELETE FROM login_failures WHERE attempt_id = ?').bind(attempt);
}
