import { applyPlayBeta } from './playBeta.js';
import { normalizeEmail, authoritativeGoogleEmail } from './identityEmail.js';
import { userFromRequest, requireUser, requireFresh, sessionFor, signup, verifySignInCode } from './auth.js';
import { reserveAnonymous } from './authLimits.js';
import { RULES } from './rules.js';
import { profileOf } from './profile.js';
import { body, fail, json, now, randomToken, sha256 } from './util.js';

const AUTH = 'https://accounts.google.com/o/oauth2/v2/auth';
const TOKEN = 'https://oauth2.googleapis.com/token';
const KEYS = 'https://www.googleapis.com/oauth2/v3/certs';
const ttl = 10 * 60_000;
const tokenPattern = /^[A-Za-z0-9_-]{32,128}$/;
const opaque = () => randomToken();
const bytes = new TextEncoder();
const decode = s => Uint8Array.from(atob(s.replaceAll('-', '+').replaceAll('_', '/')), c => c.charCodeAt(0));
const decodeJson = s => JSON.parse(new TextDecoder().decode(decode(s)));
const base64url = data => btoa(String.fromCharCode(...data)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
const challenge = async s => base64url(new Uint8Array(await crypto.subtle.digest('SHA-256', bytes.encode(s))));
const noStore = { 'cache-control': 'no-store', 'referrer-policy': 'no-referrer' };

const unavailable = (status = 503) => fail(status, 'google_unavailable', 'Google sign-in is not available here. Use your handle and password.');
const cannotLink = (status = 403) => fail(status, 'google_link_unavailable', "Google can't be linked to this account right now.");
const alreadyJoined = () => fail(409, 'google_already_linked', 'That Google account already has a Deivox account. Choose “I have an account” to sign in with it.');
const expired = () => fail(400, 'google_expired', 'That Google sign-in ran out of time. Start it again.');

function enabled(env) {
  let redirect;
  try { redirect = new URL(env.GOOGLE_REDIRECT_URI); } catch { return false; }
  return !!(env.GOOGLE_CLIENT_ID && env.GOOGLE_CLIENT_SECRET && redirect.protocol === 'https:'
    && redirect.pathname === '/v1/google/callback' && !redirect.search && !redirect.hash);
}
export async function googleAvailability(request, env) {
  const user = await userFromRequest(request, env);
  return json({
    enabled: enabled(env),
    canLink: !!user && !user.owner && !user.play_reviewer && !user.banned && user.role === 'user',
    linked: !!user?.google_subject,
  }, 200, noStore);
}

export async function startGoogle(request, env) {
  if (!enabled(env)) unavailable();
  await reserveAnonymous(env, request, 'google-start');
  const b = await body(request);
  const beta = b.beta === true;
  if (beta && b.consent !== true) fail(400, 'beta_consent_required');
  const user = (b.link === true || beta) ? await requireUser(request, env) : null;
  if (beta && user.play_reviewer) fail(403, 'beta_unavailable');
  if (user && !beta) {
    requireFresh(env, user);
    if (user.play_reviewer || user.owner || user.role !== 'user') cannotLink();
  }
  const state = opaque(), poll = opaque(), pkce = opaque(), nonce = opaque();
  await env.DB.prepare(
    'INSERT INTO google_flows (state, verifier_hash, pkce, nonce, expires_at, link_session, beta_requested) VALUES (?, ?, ?, ?, ?, ?, ?)',
  ).bind(state, await sha256(poll), pkce, nonce, now(env) + ttl, user?.session_id ?? null, beta ? 1 : 0).run();
  const url = new URL(AUTH);
  url.search = new URLSearchParams({
    client_id: env.GOOGLE_CLIENT_ID, redirect_uri: env.GOOGLE_REDIRECT_URI,
    response_type: 'code', scope: 'openid email', state, nonce, code_challenge_method: 'S256',
    code_challenge: await challenge(pkce), prompt: 'select_account',
  }).toString();
  return json({ state, poll, url: url.href }, 200, noStore);
}

async function googleClaims(get, jwt, audience, nonce, at) {
  const parts = jwt.split('.');
  if (parts.length !== 3) throw Error('Google token format');
  const header = decodeJson(parts[0]);
  if (header.alg !== 'RS256' || typeof header.kid !== 'string') throw Error('Google signing key');
  const response = await get(KEYS, { redirect: 'manual' });
  if (!response.ok) throw Error('Google signing keys unavailable');
  const { keys } = await response.json();
  const jwk = keys.find(k => k.kid === header.kid && k.kty === 'RSA' && (!k.alg || k.alg === 'RS256'));
  if (!jwk) throw Error('Google signing key unavailable');
  const key = await crypto.subtle.importKey('jwk', jwk, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
  if (!await crypto.subtle.verify('RSASSA-PKCS1-v1_5', key, decode(parts[2]), bytes.encode(parts.slice(0, 2).join('.')))) throw Error('Google signature');
  const claim = decodeJson(parts[1]);
  if (!['https://accounts.google.com', 'accounts.google.com'].includes(claim.iss)
    || claim.aud !== audience || (claim.azp && claim.azp !== audience)
    || claim.nonce !== nonce || typeof claim.exp !== 'number' || claim.exp <= at / 1000
    || typeof claim.iat !== 'number' || claim.iat > at / 1000 + 60
    || typeof claim.sub !== 'string' || !/^[A-Za-z0-9_-]{1,255}$/.test(claim.sub)) throw Error('Google claims');
  return { subject: claim.sub, email: authoritativeGoogleEmail(claim), betaEmail: claim.email_verified === true ? normalizeEmail(claim.email) : null };
}

export async function googleCallback(request, env, url) {
  const finish = (ok) => new Response(ok
    ? 'Google sign-in is ready. Return to Deivox to continue.'
    : 'Google sign-in could not finish. Return to Deivox to try again.', {
    status: ok ? 200 : 400, headers: { ...noStore, 'content-type': 'text/plain; charset=utf-8' },
  });
  const state = url.searchParams.get('state'), code = url.searchParams.get('code');
  if (!enabled(env) || !tokenPattern.test(state ?? '')) return finish(false);
  // Written down, so the app waiting for this can say so instead of waiting for the flow to expire.
  const stopped = async (claimed) => {
    await env.DB.prepare("UPDATE google_flows SET claimed = 2, pkce = '', nonce = '' WHERE state = ? AND claimed = ? AND subject IS NULL").bind(state, claimed).run();
    return finish(false);
  };
  // Google comes back with an error in place of a code when the person backs out there.
  if (!code && url.searchParams.get('error')) return stopped(0);
  if (!code || code.length > 2048) return finish(false);
  const flow = await env.DB.prepare('SELECT * FROM google_flows WHERE state = ? AND expires_at > ?').bind(state, now(env)).first();
  if (!flow || flow.claimed) return finish(false);
  const claimed = await env.DB.prepare('UPDATE google_flows SET claimed = 1 WHERE state = ? AND claimed = 0').bind(state).run();
  if (!claimed.meta.changes) return finish(false);
  try {
    const get = env.googleFetch || fetch;
    const response = await get(TOKEN, {
      method: 'POST', redirect: 'manual', headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ code, client_id: env.GOOGLE_CLIENT_ID, client_secret: env.GOOGLE_CLIENT_SECRET,
        code_verifier: flow.pkce, redirect_uri: env.GOOGLE_REDIRECT_URI, grant_type: 'authorization_code' }),
    });
    if (!response.ok) return stopped(1);
    const { id_token } = await response.json();
    const { subject, email, betaEmail } = await googleClaims(get, id_token, env.GOOGLE_CLIENT_ID, flow.nonce, now(env));
    await env.DB.prepare("UPDATE google_flows SET subject = ?, verified_email = ?, beta_email = ?, pkce = '', nonce = '' WHERE state = ?").bind(subject, flow.beta_requested ? null : email, flow.beta_requested ? betaEmail : null, state).run();
    return finish(true);
  } catch {
    return stopped(1);
  }
}

export async function finishGoogle(request, env) {
  if (!enabled(env)) unavailable();
  const b = await body(request);
  if (!tokenPattern.test(b.state ?? '') || !tokenPattern.test(b.poll ?? '')) expired();
  const flow = await env.DB.prepare(
    'SELECT state, subject, claimed, verified_email, link_session, beta_requested, beta_email FROM google_flows WHERE state = ? AND verifier_hash = ? AND expires_at > ?',
  ).bind(b.state, await sha256(b.poll), now(env)).first();
  if (!flow) expired();
  if (!flow.subject) {
    if (flow.claimed !== 2) return json({ pending: true }, 202, noStore);
    await env.DB.prepare('DELETE FROM google_flows WHERE state = ?').bind(flow.state).run();
    fail(409, 'google_cancelled', 'Google sign-in was cancelled or could not finish. Start it again.');
  }
  if (flow.beta_requested) {
    const user = await requireUser(request, env);
    if (user.session_id !== flow.link_session) fail(403, 'beta_unavailable');
    return applyPlayBeta(request, env, user, flow, b);
  }
  const linked = await env.DB.prepare('SELECT * FROM users WHERE google_subject = ? AND deleted = 0').bind(flow.subject).first();
  const emailOwner = flow.verified_email && await env.DB.prepare('SELECT id FROM users WHERE verified_email = ? AND deleted = 0').bind(flow.verified_email).first();
  if (flow.link_session) {
    const user = await requireUser(request, env);
    requireFresh(env, user);
    if (user.session_id !== flow.link_session || user.play_reviewer || user.owner || user.role !== 'user') cannotLink();
    if ((linked && linked.id !== user.id) || (user.google_subject && user.google_subject !== flow.subject)) fail(409, 'google_already_linked', linked && linked.id !== user.id ? 'That Google account already belongs to a different Deivox account.' : 'A different Google account is linked here. Unlink it first.');
    if (emailOwner && emailOwner.id !== user.id) fail(409, 'email_conflict', 'This email is reserved by a different account. Sign in to that account or request account recovery.');
    const [changed] = await env.DB.batch([
      env.DB.prepare(`UPDATE users SET google_subject = ?, verified_email = COALESCE(verified_email, ?) WHERE id = ? AND (google_subject IS NULL OR google_subject = ?)
        AND role = 'user' AND owner = 0 AND play_reviewer = 0 AND banned = 0 AND deleted = 0
        AND EXISTS (SELECT 1 FROM sessions WHERE id = ? AND user_id = users.id AND confirmed_at >= ?)
        AND NOT EXISTS (SELECT 1 FROM users WHERE google_subject = ? AND id != ?)
        AND NOT EXISTS (SELECT 1 FROM users WHERE verified_email = ? AND id != ?)
        AND EXISTS (SELECT 1 FROM google_flows WHERE state = ? AND expires_at > ?)`)
        .bind(flow.subject, flow.verified_email, user.id, flow.subject, user.session_id, now(env) - RULES.confirmMs,
          flow.subject, user.id, flow.verified_email, user.id, flow.state, now(env)),
      env.DB.prepare('DELETE FROM google_flows WHERE state = ? AND changes() > 0').bind(flow.state),
    ]);
    if (!changed.meta.changes) cannotLink(409);
    return json({ linked: true }, 200, noStore);
  }
  if (!linked) {
    if (emailOwner) fail(409, 'existing_signin_required', 'Sign in to your existing account, then link Google in Sign-in and safety.');
    if (!b.signup || typeof b.signup !== 'object') return json({ signupRequired: true }, 200, noStore);
    return signup(request, env, flow, b.signup);
  }
  if (b.signup) alreadyJoined();
  if (linked.banned || linked.play_reviewer || linked.owner || linked.role !== 'user') unavailable(403);
  await verifySignInCode(env, linked, b.code);
  const { token, id, stmt } = await sessionFor(env, linked.id, b.device, { google: flow });
  const [issued] = await env.DB.batch([
    stmt,
    env.DB.prepare('DELETE FROM google_flows WHERE state = ? AND EXISTS (SELECT 1 FROM sessions WHERE id = ?)').bind(flow.state, id),
  ]);
  if (!issued.meta.changes) expired();
  return json({ token, user: await profileOf(env, linked.id, linked.id) }, 200, noStore);
}

export async function unlinkGoogle(request, env) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  if (!user.google_subject) return json({ ok: true }, 200, noStore);
  const [changed] = await env.DB.batch([
    env.DB.prepare(`UPDATE users SET google_subject = NULL WHERE id = ? AND google_subject = ? AND length(password_hash) > 0
      AND EXISTS (SELECT 1 FROM sessions WHERE id = ? AND user_id = users.id AND confirmed_at >= ?)`)
      .bind(user.id, user.google_subject, user.session_id, now(env) - RULES.confirmMs),
    env.DB.prepare('DELETE FROM google_flows WHERE (link_session = ? OR subject = ?) AND EXISTS (SELECT 1 FROM users WHERE id = ? AND google_subject IS NULL)')
      .bind(user.session_id, user.google_subject, user.id),
    env.DB.prepare('DELETE FROM sessions WHERE user_id = ? AND id != ? AND EXISTS (SELECT 1 FROM users WHERE id = ? AND google_subject IS NULL)')
      .bind(user.id, user.session_id, user.id),
  ]);
  if (!changed.meta.changes) fail(409, 'last_signin_method', 'Set a password before unlinking Google');
  return json({ ok: true }, 200, noStore);
}
