import * as ambassador from './ambassador.js';
import { normalizeEmail } from './identityEmail.js';
// Accounts: a handle and a password, and a device token once signed in.
//
// The password never leaves the phone. The app stretches it (600,000 rounds
// of PBKDF2, salted with the handle) and sends the result; the server salts
// and hashes that again, and with AUTH_PEPPER set mixes in a secret that
// isn't in the database. A stolen database is slow to guess from, and the
// server's own share fits the free plan's few milliseconds per request.

import { provenEmail, withUsername } from './emailJoin.js';
import { classifyBirthday, isMinor, requireAdultRegistration, younger } from './age.js';
import { groupsOpen, keepSignal, requireOpenPlace, signalFrom, signalOn } from './ages.js';
import { RULES } from './rules.js';
import { reserveAnonymous, reserveVerified, releaseAttempt, unknownEmail } from './authLimits.js';
import { fail, json, body, now, newId, randomToken, sha256, str, HOUR, DAY } from './util.js';
import { availableReferral, openEnrollmentSql, referralCodeOf } from './enrollmentPolicy.js';
import { signupsOpen } from './moderation.js';
import { hereForOf, profileOf } from './profile.js';
import { notice, runAll } from './notices.js';
import { holdsRole } from './editorialAccess.js';

const HANDLE = /^[a-z0-9_]{3,20}$/i;

// Sessions -----------------------------------------------------------------

export async function userFromRequest(request, env) {
  const m = /^Bearer\s+(\S+)$/.exec(request.headers.get('authorization') || '');
  if (!m) return null;
  const hash = await sha256(m[1]);
  const row = await env.DB.prepare(
    `SELECT u.*, s.id session_id, s.last_seen, s.created_at session_at, s.confirmed_at,
       EXISTS (SELECT 1 FROM account_age_signals g WHERE g.user_id = u.id AND g.band != 'adult') age_signal,
       EXISTS (SELECT 1 FROM account_age_signals g WHERE g.user_id = u.id AND g.band = 'adult') age_adult
       FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?`,
  ).bind(hash).first();
  if (!row) return null;
  const t = now(env);
  if (row.last_seen < t - RULES.sessionIdleDays * DAY || row.session_at < t - RULES.sessionMaxDays * DAY) {
    await env.DB.prepare(`DELETE FROM sessions WHERE token_hash = ?`).bind(hash).run();
    return null;
  }
  // Written down now and then, so reads stay reads: the session once an
  // hour, being online every few minutes.
  await runAll(env, [
    row.last_seen < t - HOUR && env.DB.prepare(`UPDATE sessions SET last_seen = ? WHERE token_hash = ?`).bind(t, hash),
    row.last_active < t - RULES.onlineMs / 2 && env.DB.prepare(`UPDATE users SET last_active = ? WHERE id = ?`).bind(t, row.id),
  ]);
  return row;
}

const authenticated = new WeakMap();
const peeked = new WeakMap();
/** Who is asking, or null, without saying no to anybody. Read once for a request. */
export async function peekUser(request, env) {
  if (!peeked.has(request)) peeked.set(request, await userFromRequest(request, env));
  return peeked.get(request);
}

export async function requireUser(request, env) {
  if (authenticated.has(request)) return authenticated.get(request);
  const user = await peekUser(request, env);
  if (!user) fail(401, 'signed_out');
  if (user.banned) fail(403, 'banned');
  if (user.muted_until > now(env) && !quiet(request)) fail(403, 'muted', `The team has muted you for another ${howLong(user.muted_until - now(env))}. You can listen, but not post or write`);
  authenticated.set(request, user);
  return user;
}

// Someone who is muted still listens, likes, follows, votes, reports, takes
// their own things down and looks after their account.
const QUIET = new RegExp(`^/v1/(${[
  'signout', 'me/(confirm|password|recovery-code|two-step|rules|identity|email|google)', 'reports', 'activity/seen', 'career/.+', 'membership', 'shop/.+', 'judge/.+', 'tracks/[^/]+/(play|like|react/.+)', 'comments/[^/]+/like', 'users/[^/]+/(follow|block)',
  'beats/[^/]+/(save|take)', 'rooms/[^/]+/(mute|join|leave|messages/[^/]+/like)', 'messages/[^/]+/(mute|answer)', 'dm/[^/]+/like', 'battles/[^/]+/(heard|vote|decline)', 'crews/[^/]+/leave',
].join('|')})$`);
const quiet = (request) => ['GET', 'DELETE'].includes(request.method) || QUIET.test(new URL(request.url).pathname);
const howLong = (ms) => { const h = Math.ceil(ms / HOUR); return h < 2 ? 'hour' : h < 48 ? `${h} hours` : `${Math.ceil(h / 24)} days`; };

/** Where someone stands in the team: 0 not in it, 1 mod, 2 admin, 3 the owner. */
export const standing = (user) => (user?.owner ? 3 : { mod: 1, admin: 2 }[user?.role] ?? 0);
/** What someone may do there right now. Nobody helps run Deivox while their age is being looked at, or under 18. Their place waits for them. */
export const rank = (user) => (!user?.owner && (user?.age_hold || user?.age_signal || !['unknown', 'adult'].includes(user?.age_band ?? 'unknown')) ? 0 : standing(user));

/** Nobody but the owner decides about themselves, or about someone beside or above them. */
export function requireAbove(user, who) {
  if (user.owner) return;
  if (who.id === user.id) fail(403, 'yours', 'This is about you. Someone else on the team has to decide');
  if (standing(who) >= rank(user)) fail(403, 'owner_only', 'Only the owner can do that to an admin');
}

export function requireTeam(user) {
  if (rank(user) < 1) fail(403, 'team_only', 'Only the team can do that');
}

export function requireAdmin(user) {
  if (rank(user) < 2) fail(403, 'admins_only');
}

/** For changes that matter: the password was typed on this phone in the last few minutes. */
export function requireFresh(env, user) {
  if (user.confirmed_at < now(env) - RULES.confirmMs) fail(403, 'confirm_first', 'Type your password to go on');
}

const deviceName = (v) => (typeof v === 'string' ? v.replace(/[^\p{L}\p{N} ._()-]/gu, '').trim().slice(0, 40) : '');

export async function sessionFor(env, userId, device, { password = null, recovery = null, google = null, emailHash = null } = {}) {
  const token = randomToken();
  const t = now(env);
  const id = newId();
  const stmt = env.DB.prepare(
    `INSERT INTO sessions (token_hash, user_id, created_at, last_seen, id, device, confirmed_at)
     SELECT ?, id, ?, ?, ?, ?, ? FROM users
     WHERE id = ? AND banned = 0 AND deleted = 0
       AND (? IS NULL OR password_hash = ?) AND (? IS NULL OR recovery_hash = ?)
       AND (? IS NULL OR email_password_hash = ?)
       AND (? IS NULL OR (google_subject = ? AND role = 'user' AND owner = 0 AND play_reviewer = 0 AND EXISTS (
         SELECT 1 FROM google_flows WHERE state = ? AND subject = ? AND expires_at > ?
       )))`,
  ).bind(await sha256(token), t, t, id, deviceName(device), t, userId, password, password, recovery, recovery, emailHash, emailHash, google?.state ?? null, google?.subject ?? null, google?.state ?? null, google?.subject ?? null, t);
  return { token, id, stmt };
}

/** GET /v1/me/devices: where this account is signed in. */
export async function devices(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(`SELECT id, device, created_at, last_seen FROM sessions WHERE user_id = ? ORDER BY last_seen DESC`).bind(user.id).all()).results;
  return json({ devices: rows.map((r) => ({ id: r.id, device: r.device, since: r.created_at, seen: r.last_seen, here: r.id === user.session_id })) });
}

/** DELETE /v1/me/devices/:id, or every one but this without an id. */
export async function dropDevices(request, env, id = null) {
  const user = await requireUser(request, env);
  await (id
    ? env.DB.prepare(`DELETE FROM sessions WHERE user_id = ? AND id = ?`).bind(user.id, id)
    : env.DB.prepare(`DELETE FROM sessions WHERE user_id = ? AND id != ?`).bind(user.id, user.session_id)).run();
  return json({ ok: true });
}

export async function signout(request, env) {
  const token = (request.headers.get('authorization') || '').replace(/^Bearer\s+/, '');
  await env.DB.prepare(`DELETE FROM sessions WHERE token_hash = ?`).bind(await sha256(token)).run();
  return json({ ok: true });
}

// Passwords ----------------------------------------------------------------

const ROUNDS = 10_000; // on top of the phone's 600,000

const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
const unhex = (text) => Uint8Array.from(text.match(/../g) || [], (x) => parseInt(x, 16));
const utf8 = (text) => new TextEncoder().encode(text);

async function hmac(hash, key, data) {
  const k = await crypto.subtle.importKey('raw', key, { name: 'HMAC', hash }, false, ['sign']);
  return new Uint8Array(await crypto.subtle.sign('HMAC', k, data));
}

async function derive(env, key, salt, rounds, peppered) {
  const base = await crypto.subtle.importKey('raw', utf8(key), 'PBKDF2', false, ['deriveBits']);
  const bits = new Uint8Array(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: rounds }, base, 256));
  if (!peppered) return hex(bits);
  if (!env.AUTH_PEPPER) fail(503, 'setup_needed', 'Sign-in is not set up right now');
  return hex(await hmac('SHA-256', utf8(env.AUTH_PEPPER), bits));
}

async function hashKey(env, key) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const peppered = !!env.AUTH_PEPPER;
  return `${peppered ? 'k2p' : 'k2'}$${ROUNDS}$${hex(salt)}$${await derive(env, key, salt, ROUNDS, peppered)}`;
}

/** Compares every character, so the time it takes says nothing. */
function same(a, b) {
  let diff = a.length ^ b.length;
  for (let i = 0; i < Math.min(a.length, b.length); i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

async function checkKey(env, key, stored) {
  const [kind, rounds, salt, want] = (stored || '').split('$');
  if (kind !== 'k2' && kind !== 'k2p') return false;
  return same(await derive(env, key, unhex(salt), Number(rounds), kind === 'k2p'), want);
}

/** What the app made of the password: 32 bytes, base64url. The first apps sent the password itself, which is no longer taken. */
function keyFrom(value, b) {
  if (typeof value === 'string' && /^[A-Za-z0-9_-]{43}$/.test(value)) return value;
  if (b?.password !== undefined) fail(426, 'update_app', 'Update Deivox to sign in');
  fail(400, 'bad_key', 'Type your password again');
}

const DIGITS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no 0/O or 1/I
const code = (n) => [...crypto.getRandomValues(new Uint8Array(n))].map((b) => DIGITS[b & 31]).join('');
const cleanCode = (v) => (typeof v === 'string' ? v.toUpperCase().replace(/[^A-Z0-9]/g, '') : '');

/** A recovery code to write down: 16 letters in fours, 80 bits. */
const newRecovery = () => code(16).match(/.{4}/g).join('-');

// Guessing -----------------------------------------------------------------

const handleFrom = (b) => str(b.handle, { min: 3, max: 21, name: 'handle' }).replace(/^@/, '');
const byHandle = (env, handle) => env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();

// Two-step sign-in ---------------------------------------------------------

const BASE32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';

function unbase32(text) {
  const out = [];
  let bits = 0;
  let value = 0;
  for (const c of text) {
    value = (value << 5) | BASE32.indexOf(c);
    bits += 5;
    if (bits >= 8) { bits -= 8; out.push((value >> bits) & 255); }
  }
  return new Uint8Array(out);
}

/** The six digits an authenticator app shows in the 30 seconds numbered [step] (RFC 6238). */
export async function sixDigits(secret, step) {
  const message = new Uint8Array(8);
  new DataView(message.buffer).setBigUint64(0, BigInt(step));
  const h = await hmac('SHA-1', unbase32(secret), message);
  const at = h[19] & 15;
  const n = ((h[at] & 127) << 24) | (h[at + 1] << 16) | (h[at + 2] << 8) | h[at + 3];
  return String(n % 1_000_000).padStart(6, '0');
}

/** The secret is kept sealed when there is a pepper, so the database alone can't make codes. */
async function sealer(env) {
  return crypto.subtle.importKey('raw', await hmac('SHA-256', utf8(env.AUTH_PEPPER), utf8('two-step')), 'AES-GCM', false, ['encrypt', 'decrypt']);
}
async function seal(env, text) {
  if (!env.AUTH_PEPPER) return text;
  const iv = crypto.getRandomValues(new Uint8Array(12));
  return `sealed$${hex(iv)}$${hex(await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await sealer(env), utf8(text)))}`;
}
async function unseal(env, stored) {
  if (!stored?.startsWith('sealed$')) return stored;
  const [, iv, data] = stored.split('$');
  return new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unhex(iv) }, await sealer(env), unhex(data)));
}

/** Whether [digits] is right now, allowing for a clock half a minute off. A code works once. */
async function checkDigits(env, user, digits) {
  const want = String(digits || '').replace(/\D/g, '');
  if (want.length !== 6 || !user.totp_secret) return false;
  const secret = await unseal(env, user.totp_secret);
  const step = Math.floor(now(env) / 30_000);
  for (const s of [step, step - 1, step + 1]) {
    if (s <= user.totp_step || !same(await sixDigits(secret, s), want)) continue;
    const r = await env.DB.prepare(`UPDATE users SET totp_step = ? WHERE id = ? AND totp_step < ?`).bind(s, user.id, s).run();
    return r.meta.changes > 0;
  }
  return false;
}

/** POST /v1/me/two-step: a new secret for the authenticator app. Nothing changes until a code from it comes back. */
export async function startTwoStep(request, env) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  if (user.totp_on) fail(409, 'already_on', 'Two-step sign-in is already on');
  const secret = [...crypto.getRandomValues(new Uint8Array(32))].map((b) => BASE32[b & 31]).join('');
  await env.DB.prepare(`UPDATE users SET totp_secret = ?, totp_step = 0 WHERE id = ?`).bind(await seal(env, secret), user.id).run();
  return json({ secret, link: `otpauth://totp/Deivox:${encodeURIComponent(user.handle)}?secret=${secret}&issuer=Deivox` });
}

/** PUT /v1/me/two-step {code} turns it on; DELETE turns it off. */
export async function setTwoStep(request, env, on) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  if (on) {
    const b = await body(request);
    const attempt = await reserveVerified(env, 'totp-enrollment', user.session_id);
    if (!(await checkDigits(env, user, b.code))) {
      fail(400, 'bad_code', "That code isn't right. Check the app and try the next one");
    }
    await env.DB.batch([
      env.DB.prepare(`UPDATE users SET totp_on = 1 WHERE id = ?`).bind(user.id),
      releaseAttempt(env, attempt),
      env.DB.prepare(`DELETE FROM sessions WHERE user_id = ? AND id != ?`).bind(user.id, user.session_id),
    ]);
  } else {
    await env.DB.prepare(`UPDATE users SET totp_on = 0, totp_secret = NULL WHERE id = ?`).bind(user.id).run();
  }
  return json({ twoStep: on });
}

// Joining and signing in ---------------------------------------------------

const badInvite = () => fail(403, 'bad_invite', 'Check the invite code or request a new one. It may be invalid, expired or used up.');

/** POST /v1/signup {handle, key, displayName, inviteCode?, ageOk, device?} */
export async function signup(request, env, google = null, input = null) {
  const b = input ?? await body(request);
  const handle = typeof b.handle === 'string' ? b.handle.trim() : '';
  if (/^@?barv[i1l]s$/i.test(handle.replaceAll('_', ''))) fail(400, 'reserved_handle', 'Choose another handle. BARVIS is the official assistant.');
  if (!HANDLE.test(handle)) fail(400, 'bad_handle', 'Use 3–20 letters, numbers or underscores for your handle. Replace spaces with underscores.');
  await reserveAnonymous(env, request, 'signup');
  // The younger of what they typed and what the phone's store says. Neither is kept: only the group.
  const said = signalOn(env) ? signalFrom(b.ageSignal) : null;
  const group = younger(classifyBirthday(b.dateOfBirth, now(env)), said?.band ?? 'unknown');
  const young = isMinor(group);
  const opens = young && groupsOpen(env).includes(group);
  const byMail = !google && b.email != null;
  // Deivox keeps no email address of anybody under 18, and both of these would bring theirs. What Google sent is gone within ten minutes.
  if (opens && (google || byMail)) withUsername();
  if (opens) requireOpenPlace(request, env, group); else requireAdultRegistration(young ? null : b.dateOfBirth, now(env));
  const displayName = b.displayName ? str(b.displayName, { max: 40, name: 'name' }) : handle;
  const key = keyFrom(b.key, b);
  const mail = byMail ? await provenEmail(env, b) : null, mailKey = mail && keyFrom(b.emailKey);
  // Apps from before this was asked don't say, and those are for making music.
  const hereFor = b.hereFor == null ? 'make' : hereForOf(b.hereFor);

  const t = now(env);
  const first = !(await env.DB.prepare(`SELECT 1 FROM users LIMIT 1`).first());
  // Referrals use their own input. Recognize an unchanged pasted referral
  // code in old clients' invitation field as well.
  const combined = referralCodeOf(b.inviteCode);
  const pasted = /^R-[0-9A-F]{14}$/.test(combined);
  const referral = young ? '' : referralCodeOf(b.referralCode) || (pasted ? combined : '');
  const given = pasted ? '' : cleanCode(b.inviteCode);
  const badReferral = () => fail(403, 'bad_referral', 'That referral code expired or is unavailable. Check it or leave it blank.');
  // What was typed as an invitation and can't be one is said to be wrong, also while anybody may join.
  if (!first && b.inviteCode != null && (typeof b.inviteCode !== 'string' ||
      (!pasted && b.inviteCode.trim() && (!given || /[^a-z0-9\s-]/i.test(b.inviteCode))))) badInvite();
  let invite = null;
  if (first) {
    if (google || mail || young) fail(403, 'setup_needed');
    // The first account owns the place, so it isn't for whoever knocks first.
    if (!env.OWNER_CODE || !same(given, cleanCode(env.OWNER_CODE))) fail(403, 'setup_needed', 'Deivox is not open yet');
  } else if (given || !(await signupsOpen(env))) {
    if (!given) fail(403, 'invite_required', 'Deivox is invite-only for now');
    invite = await env.DB.prepare(`SELECT * FROM invites WHERE code = ? AND uses_left > 0 AND created_at > ?`).bind(given, t - RULES.inviteDays * DAY).first();
    if (!invite) badInvite();
  }
  if (referral && (first || !/^R-[0-9A-F]{14}$/.test(referral) ||
      !await env.DB.prepare(`SELECT 1 ${availableReferral('?1', '?2')}`).bind(t, referral).first())) badReferral();
  if (await byHandle(env, handle)) fail(409, 'handle_taken', 'That handle is taken. Try a different one.');

  const id = newId('u_');
  const recovery = newRecovery();
  // An invite from a crew puts the new account in that crew.
  const crewId = invite?.created_by?.startsWith('crew:') ? invite.created_by.slice(5) : null;
  const crew = crewId ? await env.DB.prepare(`SELECT * FROM crews WHERE id = ? AND status = 'live'`).bind(crewId).first() : null;
  const joins = crew && !young && crew.members_n < RULES.crewMax;
  const inviter = crew ? crew.owner_id : invite && !crewId ? invite.created_by : null;
  const { token, id: sessionId, stmt } = await sessionFor(env, id, b.device);
  const password = await hashKey(env, key);
  const recoveryHash = await sha256(cleanCode(recovery));
  // In the same transaction as signup, recheck the invitation and bootstrap
  // state. Follow-up writes can only use the row created by this request.
  const make = [
    env.DB.prepare(
      `INSERT INTO users (id, handle, display_name, role, owner, created_at, recovery_hash, password_hash, invited_by, notices_seen_at, age_band, age_source, age_recorded_at, google_subject, verified_email, email_password_hash, here_for)
       SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'self_declared', ?, ?, ?, ?, ?
       WHERE (? IS NULL OR EXISTS (SELECT 1 FROM invites WHERE code = ? AND uses_left > 0 AND created_at > ?))
         AND (? = 0 OR NOT EXISTS (SELECT 1 FROM users))
         AND (? = 1 OR ? IS NOT NULL OR ${openEnrollmentSql(env)})
         AND (? = '' OR EXISTS (SELECT 1 ${availableReferral('?', '?')}))
         AND (? IS NULL OR EXISTS (SELECT 1 FROM google_flows WHERE state = ? AND subject = ? AND expires_at > ?))`,
    ).bind(id, handle, displayName, first ? 'admin' : 'user', first ? 1 : 0, t, recoveryHash, password, inviter, t, group, t, google?.subject ?? null, google?.verified_email ?? mail?.email ?? null, mailKey ? await hashKey(env, mailKey) : null, hereFor,
      invite?.code ?? null, invite?.code ?? null, now(env) - RULES.inviteDays * DAY, first ? 1 : 0,
      first ? 1 : 0, invite?.code ?? null, referral, referral, now(env), now(env),
      google?.state ?? null, google?.state ?? null, google?.subject ?? null, now(env)),
    google && env.DB.prepare('DELETE FROM google_flows WHERE state = ? AND EXISTS (SELECT 1 FROM users WHERE id = ?)').bind(google.state, id),
    mail && env.DB.prepare('DELETE FROM email_codes WHERE hash = ? AND EXISTS (SELECT 1 FROM users WHERE id = ?)').bind(mail.hash, id),
    invite && env.DB.prepare(`UPDATE invites SET uses_left = uses_left - 1 WHERE code = ? AND EXISTS (SELECT 1 FROM users WHERE id = ?)`).bind(invite.code, id),
    referral && env.DB.prepare(`INSERT INTO referral_signups (id, recruit_id, referrer_id, created_at)
      SELECT ?1, ?2, c.user_id, ?3 FROM referral_codes c WHERE c.code = ?4 AND EXISTS (SELECT 1 FROM users WHERE id = ?2)`)
      .bind(newId('rf_'), id, t, referral),
    referral && env.DB.prepare(`UPDATE referral_codes SET remaining = remaining - 1
      WHERE code = ?1 AND EXISTS (SELECT 1 FROM referral_signups WHERE recruit_id = ?2)`).bind(referral, id),
    joins && env.DB.prepare(
      `INSERT OR IGNORE INTO crew_members (crew_id, user_id, role, joined_at)
       SELECT ?, id, 'member', ? FROM users WHERE id = ?`,
    ).bind(crew.id, t, id),
    joins && env.DB.prepare(
      `INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at)
       SELECT rooms.id, users.id, 'member', ?, 0 FROM rooms CROSS JOIN users WHERE crew_id = ? AND users.id = ?`,
    ).bind(t, crew.id, id),
    // Nobody is told about somebody under 18, and nothing of theirs is sent on, listened to or shown as online.
    young && env.DB.prepare(`UPDATE users SET hide_online = 1, no_sends = 1, no_fits = 1, barvis_off = 1, dm_from = 'connected' WHERE id = ?`).bind(id),
    !young && notice(env, { to: inviter, key: `joined:${id}`, kind: 'friend_joined', actor: id, ref: crew?.slug ?? null, requireActor: true }),
    stmt,
    // Two rooms to walk into from the first day, run by the owner.
    ...(first ? [['m_public', 'Public chat', 'Talk about anything'], ['m_collabs', 'Collabs', 'Find someone to make a song with']].flatMap(([room, name, topic]) => [
      env.DB.prepare(
        `INSERT OR IGNORE INTO rooms (id, kind, name, topic, owner_id, status, created_at, last_at, official)
         SELECT ?, 'public', ?, ?, id, 'live', ?, ?, 1 FROM users WHERE id = ?`,
      ).bind(room, name, topic, t, t, id),
      env.DB.prepare(
        `INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at)
         SELECT ?, id, 'owner', ?, ? FROM users WHERE id = ?`,
      ).bind(room, t, t, id),
    ]) : []),
  ];
  let created;
  try {
    [created] = await runAll(env, make);
  } catch (e) {
    // Two people taking the same handle in the same moment.
    if (await byHandle(env, handle)) fail(409, 'handle_taken', 'That handle is taken. Try a different one.');
    if (google && await env.DB.prepare('SELECT 1 FROM users WHERE google_subject = ?').bind(google.subject).first()) fail(409, 'google_already_linked', 'That Google account already has a Deivox account. Choose “I have an account” to sign in with it.');
    if (google?.verified_email && await env.DB.prepare('SELECT 1 FROM users WHERE verified_email = ?').bind(google.verified_email).first())
      fail(409, 'existing_signin_required', 'Sign in to your existing account, then link Google in settings');
    if (mail && await env.DB.prepare('SELECT 1 FROM users WHERE verified_email = ?').bind(mail.email).first()) fail(409, 'email_taken', 'That email already has a Deivox account. Sign in to it instead');
    throw e;
  }
  if (!created.meta.changes) {
    if (first) fail(403, 'setup_needed', 'Deivox is not open yet');
    if (invite && !await env.DB.prepare('SELECT 1 FROM invites WHERE code = ? AND uses_left > 0 AND created_at > ?')
      .bind(invite.code, now(env) - RULES.inviteDays * DAY).first()) badInvite();
    if (!invite && !(await signupsOpen(env))) fail(403, 'invite_required', 'Deivox is invite-only for now');
    if (referral && !await env.DB.prepare(`SELECT 1 ${availableReferral('?1', '?2')}`).bind(now(env), referral).first()) badReferral();
    if (google) fail(409, 'google_unavailable', 'Start Google sign-in again.');
    badInvite();
  }
  if (said) await keepSignal(env, { id }, said.source, said.band, t, sessionId);
  const result = json({ token, recoveryCode: recovery, user: await profileOf(env, id, id) }, 201);
  if (!young) await ambassador.deliver(env, id);
  return result;
}

const badLogin = () => fail(401, 'bad_login', "That doesn't match an account. Check both boxes and try again");

export async function verifySignInCode(env, user, code) {
  if (user.totp_on && !code) fail(401, 'code_needed', 'Type the 6 digits from your authenticator app');
  if (user.totp_on) {
    // An account-wide limit is safe here because the password was proved.
    const second = await reserveVerified(env, 'totp-login', user.id);
    if (!(await checkDigits(env, user, code))) {
      fail(401, 'bad_code', "That code isn't right. Check the app and try the next one");
    }
    await releaseAttempt(env, second).run();
  }
}

/** POST /v1/login {handle, key, code?, device?} */
export async function login(request, env) {
  const b = await body(request);
  const byEmail = b.email !== undefined;
  const email = byEmail ? normalizeEmail(b.email) : null;
  const handle = byEmail ? null : handleFrom(b);
  const key = keyFrom(b.key, b);
  // An email alias and handle share a guessing budget. An email nobody has gets
  // one of its own, under a keyed name, so the address itself is never stored.
  const emailUser = email && await env.DB.prepare('SELECT * FROM users WHERE verified_email = ?').bind(email).first();
  const attempt = await reserveAnonymous(env, request, 'login', byEmail ? (emailUser?.handle || (email ? await unknownEmail(env, email) : 'email:malformed')) : handle);
  const user = byEmail ? emailUser : await byHandle(env, handle);
  const stored = byEmail ? user?.email_password_hash : user?.password_hash;
  // Use the normal verification work for absent or unconfigured credentials.
  const dummy = `${env.AUTH_PEPPER ? 'k2p' : 'k2'}$${ROUNDS}$${'0'.repeat(32)}$${'0'.repeat(64)}`;
  if (!(await checkKey(env, key, stored || dummy)) || !stored || !user.password_hash || user.deleted) badLogin();
  await releaseAttempt(env, attempt).run();
  if (user.banned) fail(403, 'banned');
  await verifySignInCode(env, user, b.code);
  const others = await env.DB.prepare(`SELECT 1 FROM sessions WHERE user_id = ? LIMIT 1`).bind(user.id).first();
  const { token, id, stmt } = await sessionFor(env, user.id, b.device, { password: user.password_hash, emailHash: byEmail ? stored : null });
  const issued = await stmt.run();
  if (!issued.meta.changes) badLogin();
  await runAll(env, [
    // A pepper set since this password was made is mixed in now.
    env.AUTH_PEPPER && stored.startsWith('k2$') && env.DB.prepare(byEmail
      ? 'UPDATE users SET email_password_hash = ? WHERE id = ? AND email_password_hash = ?'
      : 'UPDATE users SET password_hash = ? WHERE id = ? AND password_hash = ?')
      .bind(await hashKey(env, key), user.id, stored),
    others && notice(env, { to: user.id, key: `signin:${id}`, kind: 'signed_in', body: deviceName(b.device) }),
  ]);
  return json({ token, user: await profileOf(env, user.id, user.id) });
}

/** POST /v1/me/confirm {key}: the password again, before something that matters. */
export async function confirm(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  if (!user.password_hash) fail(409, 'no_password', 'Set a password first');
  const key = keyFrom(b.key, b);
  const attempt = await reserveVerified(env, 'confirm', user.session_id);
  if (!(await checkKey(env, key, user.password_hash))) {
    fail(401, 'bad_password', 'That password is wrong');
  }
  const [confirmed] = await env.DB.batch([
    env.DB.prepare(`UPDATE sessions SET confirmed_at = ? WHERE id = ? AND user_id = ?
      AND EXISTS (SELECT 1 FROM users WHERE id = ? AND password_hash = ?)`)
      .bind(now(env), user.session_id, user.id, user.id, user.password_hash),
    releaseAttempt(env, attempt),
  ]);
  if (!confirmed.meta.changes) fail(401, 'signed_out');
  return json({ ok: true });
}

/**
 * POST /v1/me/password {key}: set or change it. Every other phone is signed
 * out. The first password of an account made without one comes with a
 * recovery code, the way joining does.
 */
export async function changePassword(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const key = keyFrom(b.key, b);
  if (user.password_hash) requireFresh(env, user);
  const recovery = user.password_hash ? null : newRecovery();
  // An older client cannot derive the new email key. Disable that alias until
  // the owner enables it again, so the previous password never survives.
  const emailHash = b.emailKey && user.email_password_hash && user.verified_email === normalizeEmail(b.email)
    ? await hashKey(env, keyFrom(b.emailKey)) : null;
  const passwordHash = await hashKey(env, key);
  const recoveryHash = recovery ? await sha256(cleanCode(recovery)) : user.recovery_hash;
  const t = now(env);
  const [changed] = await env.DB.batch([
    env.DB.prepare(`UPDATE users SET password_hash = ?, recovery_hash = ?, email_password_hash =
      CASE WHEN verified_email = ? AND email_password_hash IS NOT NULL THEN ? ELSE NULL END
      WHERE id = ? AND password_hash IS ? AND deleted = 0 AND banned = 0
        AND EXISTS (SELECT 1 FROM sessions WHERE id = ? AND user_id = users.id AND (? IS NULL OR confirmed_at >= ?))`)
      .bind(passwordHash, recoveryHash, user.verified_email, emailHash, user.id, user.password_hash,
        user.session_id, user.password_hash, t - RULES.confirmMs),
    env.DB.prepare(`DELETE FROM sessions WHERE user_id = ? AND id != ?
      AND EXISTS (SELECT 1 FROM users WHERE id = ? AND password_hash = ?)`).bind(user.id, user.session_id, user.id, passwordHash),
    env.DB.prepare(`UPDATE sessions SET confirmed_at = ? WHERE id = ? AND user_id = ?
      AND EXISTS (SELECT 1 FROM users WHERE id = ? AND password_hash = ?)`).bind(t, user.session_id, user.id, user.id, passwordHash),
    env.DB.prepare(`DELETE FROM password_claims WHERE user_id = ?
      AND EXISTS (SELECT 1 FROM users WHERE id = ? AND password_hash = ?)`).bind(user.id, user.id, passwordHash),
  ]);
  if (!changed.meta.changes) fail(409, 'identity_changed', 'Sign in again to update this account');
  return json(recovery ? { ok: true, recoveryCode: recovery } : { ok: true });
}

// Getting back in ----------------------------------------------------------

const badClaim = () => fail(403, 'no_claim', 'That code is wrong or used up');

/** POST /v1/password/claim: either recovery or a team reset code works once. */
export async function claimPassword(request, env) {
  const b = await body(request);
  const handle = handleFrom(b);
  const key = keyFrom(b.key, b);
  const attempt = await reserveAnonymous(env, request, 'recovery', handle);
  const hash = await sha256(cleanCode(b.code));
  const user = await byHandle(env, handle);
  const claim = await env.DB.prepare(`SELECT code_hash FROM password_claims WHERE user_id = ? AND expires_at > ?`)
    .bind(user?.id ?? '', now(env)).first();
  const recoveryMatches = same(hash, user?.recovery_hash ?? '0'.repeat(64));
  const resetMatches = same(hash, claim?.code_hash ?? '0'.repeat(64));
  if (!user || user.deleted || !((user.recovery_hash && recoveryMatches) || (claim?.code_hash && resetMatches))) badClaim();
  if (user.banned) fail(403, 'banned');

  const recovery = newRecovery();
  const recoveryHash = await sha256(cleanCode(recovery));
  const password = await hashKey(env, key);
  const { token, stmt } = await sessionFor(env, user.id, b.device, { recovery: recoveryHash });
  // Recheck the proof inside the write transaction. Once a claim rotates the
  // hash, a concurrent request with the same code can't rotate it again.
  const [changed] = await env.DB.batch([
    env.DB.prepare(
      `UPDATE users SET password_hash = ?1, recovery_hash = ?2, totp_on = 0, totp_secret = NULL, google_subject = NULL, email_password_hash = NULL
       WHERE id = ?3 AND deleted = 0 AND banned = 0 AND (recovery_hash = ?4 OR EXISTS (
         SELECT 1 FROM password_claims WHERE user_id = ?3 AND code_hash = ?4 AND expires_at > ?5
       ))`,
    ).bind(password, recoveryHash, user.id, hash, now(env)),
    env.DB.prepare(`DELETE FROM password_claims WHERE user_id = (SELECT id FROM users WHERE id = ? AND recovery_hash = ?)`).bind(user.id, recoveryHash),
    env.DB.prepare(`DELETE FROM sessions WHERE user_id = (SELECT id FROM users WHERE id = ? AND recovery_hash = ?)`).bind(user.id, recoveryHash),
    stmt,
  ]);
  if (!changed.meta.changes) badClaim();
  await releaseAttempt(env, attempt).run();
  // Whoever had the account until now may know the way in by email, so it ends here. They are told, and may turn it on again for the new password.
  return json({ token, recoveryCode: recovery, user: await profileOf(env, user.id, user.id), ...(user.email_password_hash && user.verified_email && { emailOff: user.verified_email }) });
}

/** POST /v1/me/recovery-code: a new one to write down; the old one stops working. */
export async function renewRecovery(request, env) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  const recovery = newRecovery();
  await env.DB.prepare(`UPDATE users SET recovery_hash = ? WHERE id = ?`).bind(await sha256(cleanCode(recovery)), user.id).run();
  return json({ recoveryCode: recovery });
}

/** POST /v1/admin/password-reset {handle}: a one-time code for someone who lost everything, good for a day. */
export async function adminReset(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  requireFresh(env, admin);
  const user = await byHandle(env, handleFrom(await body(request)));
  if (!user || user.deleted) fail(404, 'no_user', 'Nobody has that handle');
  if (user.owner || (user.role === 'admin' && !admin.owner)) fail(403, 'owner_only', "An admin's password can't be reset this way");
  // Whoever has the code can take the account, and with it a role that only the owner gives.
  if (!admin.owner && (await holdsRole(env, user))) fail(403, 'owner_only', 'Only the owner makes a code for someone with a role in the music');
  const reset = code(8);
  const expiresAt = now(env) + RULES.resetCodeMs;
  await env.DB.batch([
    env.DB.prepare(`INSERT OR REPLACE INTO password_claims (user_id, expires_at, code_hash) VALUES (?, ?, ?)`).bind(user.id, expiresAt, await sha256(reset)),
    env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, created_at, person_id) VALUES (?1, ?2, 'reset_password', 'user', ?3, ?4, ?3)`)
      .bind(newId('m_'), admin.id, user.id, now(env)),
  ]);
  return json({ handle: user.handle, code: reset, expiresAt }, 201);
}

/** POST /v1/invites {uses} */
export async function createInvite(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const admin = rank(user) > 1;
  const t = now(env);
  const uses = Math.max(1, Math.min(admin ? 100 : 5, Math.floor(Number(b.uses)) || 1));
  const made = code(8);
  const inserted = await env.DB.prepare(
    `INSERT INTO invites (code, created_by, uses_left, created_at)
     SELECT ?1, ?2, ?3, ?4
     WHERE ?5 = 1 OR (SELECT COUNT(*) FROM invites WHERE created_by = ?2 AND uses_left > 0 AND created_at > ?6) < ?7`,
  ).bind(made, user.id, uses, t, admin ? 1 : 0, t - RULES.inviteDays * DAY, RULES.invitesOpen).run();
  if (!inserted.meta.changes) fail(429, 'invite_limit', `You have ${RULES.invitesOpen} invites out that nobody has used yet`);
  return json({ code: made, uses, endsAt: t + RULES.inviteDays * DAY }, 201);
}

export { code as shortCode };

/** Provision or rotate a dedicated, ordinary account for Play review. */
export async function provisionPlayReviewer(request, env, handle) {
  const owner = await requireUser(request, env);
  if (!owner.owner) fail(403, 'owner_only');
  requireFresh(env, owner);
  if (ambassador.named(handle) || !HANDLE.test(handle)) fail(400, 'bad_handle');
  const b = await body(request);
  const key = keyFrom(b.key, b);
  const account = await byHandle(env, handle);
  if (account && (!account.play_reviewer || account.owner || account.role !== 'user')) fail(409, 'handle_taken');
  if (account?.banned || account?.deleted) fail(409, 'reviewer_unavailable', 'This reviewer account cannot be rotated');
  const password = await hashKey(env, key);
  const id = account?.id ?? newId('u_');
  const t = now(env);
  if (account) {
    // Match the old credential so simultaneous rotations cannot both report success.
    const [changed] = await env.DB.batch([
      env.DB.prepare(
        `UPDATE users SET password_hash = ?, recovery_hash = '', totp_on = 0, totp_secret = NULL, totp_step = 0
         WHERE id = ? AND play_reviewer = 1 AND role = 'user' AND owner = 0 AND deleted = 0 AND banned = 0 AND password_hash IS ?`,
      ).bind(password, id, account.password_hash),
      env.DB.prepare(`DELETE FROM sessions WHERE user_id = (SELECT id FROM users WHERE id = ? AND password_hash = ?)`).bind(id, password),
      env.DB.prepare(`DELETE FROM password_claims WHERE user_id = (SELECT id FROM users WHERE id = ? AND password_hash = ?)`).bind(id, password),
    ]);
    if (!changed.meta.changes) fail(409, 'reviewer_changed', 'Retry with the current account state');
  } else {
    const created = await env.DB.prepare(
      `INSERT INTO users (id, handle, display_name, role, owner, created_at, recovery_hash, password_hash, notices_seen_at, play_reviewer)
       VALUES (?, ?, 'Play Reviewer', 'user', 0, ?, '', ?, ?, 1) ON CONFLICT (handle) DO NOTHING`,
    ).bind(id, handle.toLowerCase(), t, password, t).run();
    if (!created.meta.changes) fail(409, 'handle_taken');
  }
  return json({ handle: handle.toLowerCase(), rotated: !!account }, account ? 200 : 201, { 'cache-control': 'no-store' });
}

export async function myIdentity(request, env) {
  const user = await requireUser(request, env);
  return json({
    verifiedEmail: user.verified_email ?? null,
    emailSignIn: !!user.email_password_hash && !!user.password_hash,
    canVerifyEmail: !user.play_reviewer && !user.owner && user.role === 'user',
  }, 200, { 'cache-control': 'no-store' });
}

export async function enableEmailSignIn(request, env) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  const b = await body(request);
  const email = normalizeEmail(b.email);
  if (!email || email !== user.verified_email || !user.password_hash) fail(409, 'verify_email_first', 'Verify the email address first');
  const key = keyFrom(b.key);
  const alternateKey = keyFrom(b.emailKey);
  const attempt = await reserveVerified(env, 'confirm', user.session_id);
  if (!await checkKey(env, key, user.password_hash)) fail(401, 'bad_password', 'That password is wrong');
  const [changed] = await env.DB.batch([
    env.DB.prepare(`UPDATE users SET email_password_hash = ? WHERE id = ?
      AND password_hash = ? AND verified_email = ?
      AND EXISTS (SELECT 1 FROM sessions WHERE id = ? AND user_id = users.id AND confirmed_at >= ?)`)
      .bind(await hashKey(env, alternateKey), user.id, user.password_hash, email, user.session_id, now(env) - RULES.confirmMs),
    releaseAttempt(env, attempt),
  ]);
  if (!changed.meta.changes) fail(409, 'identity_changed', 'Sign in again to update this account');
  return json({ emailSignIn: true }, 200, { 'cache-control': 'no-store' });
}

export async function removeEmailSignIn(request, env) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  if (!user.verified_email) return json({ ok: true });
  // Check the remaining usable method and invalidate the old alias atomically.
  const [changed] = await env.DB.batch([
    env.DB.prepare(`UPDATE users SET verified_email = NULL, email_password_hash = NULL WHERE id = ?
      AND verified_email = ? AND (length(password_hash) > 0 OR
        (? = 1 AND google_subject IS NOT NULL AND role = 'user' AND owner = 0 AND play_reviewer = 0))
      AND EXISTS (SELECT 1 FROM sessions WHERE id = ? AND user_id = users.id AND confirmed_at >= ?)`)
      .bind(user.id, user.verified_email, env.GOOGLE_CLIENT_ID && env.GOOGLE_CLIENT_SECRET && env.GOOGLE_REDIRECT_URI ? 1 : 0,
        user.session_id, now(env) - RULES.confirmMs),
    env.DB.prepare('DELETE FROM sessions WHERE user_id = ? AND id != ? AND changes() > 0').bind(user.id, user.session_id),
  ]);
  if (!changed.meta.changes) fail(409, 'last_signin_method', 'Keep at least one sign-in method');
  return json({ ok: true });
}
