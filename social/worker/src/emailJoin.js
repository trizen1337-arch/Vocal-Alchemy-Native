// Joining with an email address: a code goes there, and whoever types it has shown that the mail is theirs. Off while
// Deivox can't send mail (youngMail.js has the one way out for all of it). The address is kept with the account only once
// there is one; until then just a scrambled form of it is, for a quarter of an hour. Nobody under 18 joins this way.

import { classifyBirthday, isMinor, requireAdultRegistration } from './age.js';
import { emailHash, mailCode, reserveAnonymous, reserveCodeMail } from './authLimits.js';
import { normalizeEmail } from './identityEmail.js';
import { body, fail, now, privateJson } from './util.js';
import { mailOn } from './youngMail.js';

const CODE_FOR = 15 * 60_000, TRIES = 10;
const addressOf = (v) => normalizeEmail(v) ?? fail(400, 'bad_email', "That doesn't look like an email address");
const needMail = (env) => { if (!mailOn(env)) fail(503, 'email_unavailable', "Joining by email isn't open. Use a username"); };
/** The same words wherever somebody under 18 picked Google or email: nothing of either is kept, and they go on with a username. */
export const withUsername = () => fail(403, 'young_password', "Under 18, join with a username. Deivox doesn't keep an email address of yours, so we ask for a parent's instead");
/** Said before anything is sent or kept. Where under 18 isn't open at all, it is what anybody that age hears. */
export function requireGrown(env, dateOfBirth, opens) {
  const group = classifyBirthday(dateOfBirth, now(env));
  if (isMinor(group) && opens(group)) withUsername();
  requireAdultRegistration(dateOfBirth, now(env));
}

/** POST /v1/email/start {email, dateOfBirth}. The answer is the same whether an account has that address or not. */
export async function startEmail(request, env, opens) {
  needMail(env);
  const b = await body(request), email = addressOf(b.email);
  requireGrown(env, b.dateOfBirth, opens);
  await reserveAnonymous(env, request, 'email-start');
  const hash = await emailHash(env, email);
  await reserveCodeMail(env, hash);
  const code = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1_000_000).padStart(6, '0');
  await env.DB.prepare('INSERT INTO email_codes (hash, code_hash, expires_at) VALUES (?1, ?2, ?3) ON CONFLICT(hash) DO UPDATE SET code_hash = ?2, expires_at = ?3, tries = 0').bind(hash, await mailCode(env, `${hash}:${code}`), now(env) + CODE_FOR).run();
  try {
    await env.MAIL.send({ from: env.MAIL_FROM, to: email, subject: 'Your code for Deivox', text: `${code} is your code for joining Deivox. It works for 15 minutes.\n\nIf you didn't ask for it, you can ignore this mail. Nobody from Deivox will ask you for the code.` });
  } catch (e) {
    console.error(JSON.stringify({ at: 'code mail', error: String(e?.code || e?.name || 'failed') }));
    fail(502, 'mail_failed', "The mail didn't go out. Try again in a while");
  }
  return privateJson({ ok: true });
}

/** The address, when its code is right. A code can be tried ten times, the right one included. */
export async function provenEmail(env, b) {
  needMail(env);
  const email = addressOf(b.email), hash = await emailHash(env, email), code = String(b.emailCode ?? '').replace(/\D/g, '');
  const row = await env.DB.prepare('UPDATE email_codes SET tries = tries + 1 WHERE hash = ? AND expires_at > ? AND tries < ? RETURNING code_hash').bind(hash, now(env), TRIES).first();
  if (!row) fail(400, 'email_expired', 'That code ran out. Send a new one');
  if (code.length !== 6 || row.code_hash !== await mailCode(env, `${hash}:${code}`)) fail(400, 'bad_email_code', "That code isn't right. Look at the newest mail");
  if (await env.DB.prepare('SELECT 1 FROM users WHERE verified_email = ?').bind(email).first()) fail(409, 'email_taken', 'That email already has a Deivox account. Sign in to it instead');
  return { email, hash };
}
/** POST /v1/email/check {email, emailCode}, before the rest of the form. */
export async function checkEmail(request, env) { await provenEmail(env, await body(request)); return privateJson({ ok: true }); }
export const sweepCodes = (env) => env.DB.prepare('DELETE FROM email_codes WHERE expires_at < ?').bind(now(env));
