// Accounts: a handle and a password, and a device token once signed in.
// Older accounts made before passwords keep their recovery code. While
// sign-ups are closed (crew stage) every new account needs an invite code.

import { RULES } from './rules.js';
import { fail, json, body, now, newId, randomToken, sha256, str, flag } from './util.js';
import { moderationReady } from './moderation.js';

const HANDLE = /^[a-z0-9_]{3,20}$/i;

export async function userFromRequest(request, env) {
  const auth = request.headers.get('authorization') || '';
  const m = /^Bearer\s+(\S+)$/.exec(auth);
  if (!m) return null;
  const hash = await sha256(m[1]);
  const row = await env.DB.prepare(
    `SELECT u.* FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?`,
  ).bind(hash).first();
  if (!row) return null;
  const t = now(env);
  // Touch at most once an hour so reads stay reads.
  await env.DB.prepare(`UPDATE sessions SET last_seen = ? WHERE token_hash = ? AND last_seen < ?`)
    .bind(t, hash, t - 3600_000).run();
  return row;
}

export async function requireUser(request, env) {
  const user = await userFromRequest(request, env);
  if (!user) fail(401, 'signed_out');
  if (user.banned) fail(403, 'banned');
  return user;
}

export function requireAdmin(user) {
  if (user.role !== 'admin') fail(403, 'admins_only');
}

async function issueSession(env, userId) {
  const token = randomToken();
  const t = now(env);
  await env.DB.prepare(`INSERT INTO sessions (token_hash, user_id, created_at, last_seen) VALUES (?, ?, ?, ?)`)
    .bind(await sha256(token), userId, t, t).run();
  return token;
}

const PBKDF2_ROUNDS = 10_000; // low enough for the Workers free plan's CPU limit; failures are rate limited

function hex(buf) {
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

function unhex(text) {
  const out = new Uint8Array(text.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(text.slice(i * 2, i * 2 + 2), 16);
  return out;
}

async function derive(password, salt, rounds) {
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveBits']);
  return hex(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: rounds }, key, 256));
}

export async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  return `pbkdf2$${PBKDF2_ROUNDS}$${hex(salt)}$${await derive(password, salt, PBKDF2_ROUNDS)}`;
}

export async function checkPassword(password, stored) {
  if (!stored) return false;
  const [kind, rounds, salt, want] = stored.split('$');
  if (kind !== 'pbkdf2') return false;
  const got = await derive(password, unhex(salt), Number(rounds));
  // Compare every character, so timing says nothing.
  let diff = got.length ^ want.length;
  for (let i = 0; i < Math.min(got.length, want.length); i++) diff |= got.charCodeAt(i) ^ want.charCodeAt(i);
  return diff === 0;
}

function newPassword(value) {
  if (typeof value !== 'string' || value.length < 8) fail(400, 'weak_password', 'Use at least 8 characters');
  if (value.length > 128) fail(400, 'long_password', 'Keep it under 128 characters');
  return value;
}

/** POST /v1/signup {handle, password, displayName, inviteCode?, ageOk} */
export async function signup(request, env) {
  const b = await body(request);
  const handle = str(b.handle, { min: 3, max: 20, name: 'handle' });
  if (!HANDLE.test(handle)) fail(400, 'bad_handle', 'Letters, numbers and _ only, 3-20 long');
  // The app asks; the server refuses to make an account without the answer.
  if (b.ageOk !== true) fail(400, 'age_required', 'Deivox is for people 13 and up');
  const displayName = b.displayName ? str(b.displayName, { max: 40, name: 'name' }) : handle;
  const password = newPassword(b.password);

  const open = flag(env, 'OPEN_SIGNUPS') && moderationReady(env);
  const t = now(env);
  const userCount = (await env.DB.prepare(`SELECT COUNT(*) n FROM users`).first()).n;
  const first = userCount === 0;
  let invite = null;
  if (!open && !first) {
    const code = typeof b.inviteCode === 'string' ? b.inviteCode.trim().toUpperCase() : '';
    if (!code) fail(403, 'invite_required', 'Deivox is invite-only for now');
    invite = await env.DB.prepare(`SELECT * FROM invites WHERE code = ? AND uses_left > 0`).bind(code).first();
    if (!invite) fail(403, 'bad_invite', 'That invite code is used up or wrong');
  }
  if (await env.DB.prepare(`SELECT 1 FROM users WHERE handle = ?`).bind(handle).first()) {
    fail(409, 'handle_taken');
  }

  const id = newId('u_');
  const recovery = randomToken(18);
  // The first account is the owner's, and runs the review queue.
  const role = first ? 'admin' : 'user';
  const stmts = [
    env.DB.prepare(
      `INSERT INTO users (id, handle, display_name, role, created_at, recovery_hash, password_hash) VALUES (?, ?, ?, ?, ?, ?, ?)`,
    ).bind(id, handle, displayName, role, t, await sha256(recovery), await hashPassword(password)),
  ];
  if (invite) stmts.push(env.DB.prepare(`UPDATE invites SET uses_left = uses_left - 1 WHERE code = ?`).bind(invite.code));
  await env.DB.batch(stmts);
  // An invite from a crew owner puts the new account in that crew.
  if (invite && invite.created_by && invite.created_by.startsWith('crew:')) {
    await env.DB.prepare(`INSERT OR IGNORE INTO crew_members (crew_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`)
      .bind(invite.created_by.slice(5), id, t).run();
  }
  const token = await issueSession(env, id);
  return json({ token, user: await profileOf(env, id, id) }, 201);
}

/** POST /v1/login {handle, password} */
export async function login(request, env) {
  const b = await body(request);
  const handle = str(b.handle, { min: 3, max: 21, name: 'handle' }).replace(/^@/, '');
  const password = typeof b.password === 'string' ? b.password : '';
  const t = now(env);
  const recent = (await env.DB.prepare(`SELECT COUNT(*) n FROM login_failures WHERE handle = ? AND at > ?`)
    .bind(handle, t - RULES.loginWindowMs).first()).n;
  if (recent >= RULES.loginFailuresAllowed) fail(429, 'too_many_tries', 'Too many tries. Wait 15 minutes and try again');
  const user = await env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();
  if (!user || !(await checkPassword(password, user.password_hash))) {
    await env.DB.prepare(`INSERT INTO login_failures (handle, at) VALUES (?, ?)`).bind(handle, t).run();
    if (user && !user.password_hash) fail(401, 'no_password', 'This account has no password yet');
    fail(401, 'bad_login', "That handle and password don't match");
  }
  if (user.banned) fail(403, 'banned');
  await env.DB.prepare(`DELETE FROM login_failures WHERE handle = ?`).bind(handle).run();
  const token = await issueSession(env, user.id);
  return json({ token, user: await profileOf(env, user.id, user.id) });
}

/** POST /v1/me/password {current, password}: set or change it while signed in. */
export async function changePassword(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const password = newPassword(b.password);
  if (user.password_hash && !(await checkPassword(String(b.current || ''), user.password_hash))) {
    fail(401, 'bad_password', 'Your current password is wrong');
  }
  await env.DB.prepare(`UPDATE users SET password_hash = ? WHERE id = ?`).bind(await hashPassword(password), user.id).run();
  return json({ ok: true });
}

const RESET_LETTERS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no 0/O or 1/I

function resetCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(8));
  return [...bytes].map((b) => RESET_LETTERS[b % RESET_LETTERS.length]).join('');
}

/** POST /v1/admin/password-reset {handle}: an admin makes a one-time reset code, good for 24 hours. */
export async function adminReset(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  const b = await body(request);
  const handle = str(b.handle, { min: 3, max: 21, name: 'handle' }).replace(/^@/, '');
  const user = await env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();
  if (!user) fail(404, 'no_user');
  const code = resetCode();
  const expiresAt = now(env) + RULES.resetCodeMs;
  await env.DB.prepare(`INSERT OR REPLACE INTO password_claims (user_id, expires_at, code_hash) VALUES (?, ?, ?)`)
    .bind(user.id, expiresAt, await sha256(code)).run();
  return json({ handle: user.handle, code, expiresAt }, 201);
}

/**
 * POST /v1/password/claim {handle, password, code?}: sets a new password
 * inside a reset window. A window an admin opened needs its code; one the
 * site's owner opened from Cloudflare for an account with no password
 * doesn't. Either way it works once, and wrong codes count as failed sign-ins.
 */
export async function claimPassword(request, env) {
  const b = await body(request);
  const handle = str(b.handle, { min: 3, max: 21, name: 'handle' }).replace(/^@/, '');
  const password = newPassword(b.password);
  const code = typeof b.code === 'string' ? b.code.trim().toUpperCase().replace(/[^A-Z0-9]/g, '') : '';
  const t = now(env);
  const recent = (await env.DB.prepare(`SELECT COUNT(*) n FROM login_failures WHERE handle = ? AND at > ?`)
    .bind(handle, t - RULES.loginWindowMs).first()).n;
  if (recent >= RULES.loginFailuresAllowed) fail(429, 'too_many_tries', 'Too many tries. Wait 15 minutes and try again');
  const user = await env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();
  const claim = user && await env.DB.prepare(`SELECT * FROM password_claims WHERE user_id = ? AND expires_at > ?`).bind(user.id, t).first();
  let ok = !!claim;
  if (ok && claim.code_hash) ok = !!code && (await sha256(code)) === claim.code_hash;
  if (ok && !claim.code_hash && user.password_hash) ok = false; // an open window is only for accounts with no password
  if (!ok) {
    await env.DB.prepare(`INSERT INTO login_failures (handle, at) VALUES (?, ?)`).bind(handle, t).run();
    fail(403, 'no_claim', 'That reset code is wrong or used up');
  }
  if (user.banned) fail(403, 'banned');
  await env.DB.batch([
    env.DB.prepare(`UPDATE users SET password_hash = ? WHERE id = ?`).bind(await hashPassword(password), user.id),
    env.DB.prepare(`DELETE FROM password_claims WHERE user_id = ?`).bind(user.id),
    env.DB.prepare(`DELETE FROM sessions WHERE user_id = ?`).bind(user.id),
    env.DB.prepare(`DELETE FROM login_failures WHERE handle = ?`).bind(handle),
  ]);
  const token = await issueSession(env, user.id);
  return json({ token, user: await profileOf(env, user.id, user.id) });
}

/** POST /v1/signin {handle, recoveryCode}: moves the account to this phone. */
export async function signin(request, env) {
  const b = await body(request);
  const handle = str(b.handle, { min: 3, max: 20, name: 'handle' });
  const code = str(b.recoveryCode, { min: 8, max: 64, name: 'recovery code' });
  const user = await env.DB.prepare(`SELECT * FROM users WHERE handle = ?`).bind(handle).first();
  if (!user || user.recovery_hash !== (await sha256(code))) fail(401, 'bad_recovery');
  if (user.banned) fail(403, 'banned');
  // A used recovery code is spent: hand back a new one.
  const recovery = randomToken(18);
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM sessions WHERE user_id = ?`).bind(user.id),
    env.DB.prepare(`UPDATE users SET recovery_hash = ? WHERE id = ?`).bind(await sha256(recovery), user.id),
  ]);
  const token = await issueSession(env, user.id);
  return json({ token, recoveryCode: recovery, user: await profileOf(env, user.id, user.id) });
}

export async function signout(request, env) {
  const auth = request.headers.get('authorization') || '';
  const token = auth.replace(/^Bearer\s+/, '');
  await env.DB.prepare(`DELETE FROM sessions WHERE token_hash = ?`).bind(await sha256(token)).run();
  return json({ ok: true });
}

export async function profileOf(env, id, viewerId) {
  const u = await env.DB.prepare(`SELECT * FROM users WHERE id = ?`).bind(id).first();
  if (!u) return null;
  const counts = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM follows WHERE followee_id = ?1) followers,
            (SELECT COUNT(*) FROM follows WHERE follower_id = ?1) following,
            (SELECT COUNT(*) FROM tracks WHERE user_id = ?1 AND status = 'live') tracks`,
  ).bind(id).first();
  const out = {
    id: u.id,
    handle: u.handle,
    displayName: u.display_name,
    bio: u.bio,
    followers: counts.followers,
    following: counts.following,
    tracks: counts.tracks,
    premium: u.premium_until > now(env),
  };
  if (viewerId === id) {
    out.role = u.role;
    out.credits = u.credits;
    out.storageUsed = (await env.DB.prepare(
      `SELECT COALESCE(SUM(bytes), 0) b FROM tracks WHERE user_id = ? AND status != 'removed'`,
    ).bind(id).first()).b;
  } else if (viewerId) {
    const rel = await env.DB.prepare(
      `SELECT EXISTS(SELECT 1 FROM follows WHERE follower_id = ?1 AND followee_id = ?2) following,
              EXISTS(SELECT 1 FROM follows WHERE follower_id = ?2 AND followee_id = ?1) followsYou,
              EXISTS(SELECT 1 FROM blocks WHERE blocker_id = ?1 AND blocked_id = ?2) blocked`,
    ).bind(viewerId, id).first();
    out.youFollow = !!rel.following;
    out.followsYou = !!rel.followsYou;
    out.youBlocked = !!rel.blocked;
  }
  return out;
}

export async function me(request, env) {
  const user = await requireUser(request, env);
  return json({ user: await profileOf(env, user.id, user.id), open: flag(env, 'OPEN_SIGNUPS') && moderationReady(env) });
}

/** PATCH /v1/me {displayName?, bio?} */
export async function updateMe(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const name = b.displayName !== undefined ? str(b.displayName, { min: 1, max: 40, name: 'name' }) : user.display_name;
  const bio = b.bio !== undefined ? str(b.bio, { max: 300, name: 'bio' }) : user.bio;
  await env.DB.prepare(`UPDATE users SET display_name = ?, bio = ? WHERE id = ?`).bind(name, bio, user.id).run();
  return json({ user: await profileOf(env, user.id, user.id) });
}

/** POST /v1/invites {uses}: any member can bring people in while closed. */
export async function createInvite(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const uses = Math.max(1, Math.min(user.role === 'admin' ? 100 : 5, Number(b.uses) || 1));
  const code = randomToken(6).replace(/[-_]/g, 'X').toUpperCase().slice(0, 8);
  await env.DB.prepare(`INSERT INTO invites (code, created_by, uses_left, created_at) VALUES (?, ?, ?, ?)`)
    .bind(code, user.id, uses, now(env)).run();
  return json({ code, uses }, 201);
}
