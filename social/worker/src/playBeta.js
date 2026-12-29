import { requireFresh, requireUser } from './auth.js';
import { classifyBirthday, readAgeCapabilities } from './age.js';
import { normalizeEmail } from './identityEmail.js';
import { body, fail, json, now } from './util.js';

const noStore = { 'cache-control': 'no-store' };
const contact = value => {
  const email = normalizeEmail(value);
  return email && /^[a-z0-9]/.test(email) ? email : null;
};
const optIn = 'https://play.google.com/apps/internaltest/4701677003797973693';
const seatAvailable = `EXISTS (
  SELECT 1 FROM play_beta_pool WHERE inventory_ready = 1 AND
  external_seats + (SELECT COUNT(*) FROM play_beta_entries WHERE holds_seat = 1) < capacity
)`;
const memberEntry = (env, user) => env.DB.prepare('SELECT email, status FROM play_beta_entries WHERE user_id = ?').bind(user.id).first();

export async function myPlayBeta(request, env) {
  const user = await requireUser(request, env);
  const application = await memberEntry(env, user);
  const open = await env.DB.prepare('SELECT inventory_ready FROM play_beta_pool').first();
  return json({ application, needsBirthday: user.age_band !== 'adult', open: !!open.inventory_ready, owner: !!user.owner,
    optIn: application?.status === 'enrolled' ? optIn : null }, 200, noStore);
}

// Uses verified claims from the existing session-bound Google flow. An email
// verified for beta contact is never promoted into an authentication alias.
export async function applyPlayBeta(request, env, user, flow, input) {
  if (!contact(flow.beta_email)) fail(403, 'beta_email_unverified', 'Choose a Google account with a verified email');
  if (input.consent !== true) fail(400, 'beta_consent_required', 'Agree to use your email for Google Play testing first');
  if (user.play_reviewer || !(await readAgeCapabilities(env, user)).publish
    || (user.age_band !== 'adult' && (user.age_band !== 'unknown' || classifyBirthday(input.dateOfBirth, now(env)) !== 'adult'))) {
    fail(403, 'beta_age_required', 'This account is unavailable for Android beta enrollment');
  }
  const [written] = await env.DB.batch([
    env.DB.prepare(`INSERT INTO play_beta_entries (email, user_id, status, consent_at, updated_at)
      SELECT ?1, ?2, 'pending', ?3, ?3
      WHERE EXISTS (SELECT 1 FROM google_flows WHERE state = ?4 AND link_session = ?5
        AND beta_requested = 1 AND beta_email = ?1 AND expires_at > ?3)
        AND EXISTS (SELECT 1 FROM users WHERE id = ?2 AND banned = 0 AND deleted = 0 AND age_hold = 0
          AND play_reviewer = 0 AND age_band IN ('adult','unknown'))
        AND EXISTS (SELECT 1 FROM sessions WHERE id = ?5 AND user_id = ?2)
        AND NOT EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = ?2 AND band != 'adult')
        AND NOT EXISTS (SELECT 1 FROM play_beta_entries WHERE user_id = ?2 AND email != ?1)
      ON CONFLICT(email) DO UPDATE SET user_id = excluded.user_id, consent_at = excluded.consent_at,
        updated_at = excluded.updated_at,
        status = CASE WHEN status = 'withdrawn' AND holds_seat = 0 THEN 'pending' ELSE status END
      WHERE (user_id IS NULL OR user_id = excluded.user_id) AND NOT (status = 'withdrawn' AND holds_seat = 1)`)
      .bind(flow.beta_email, user.id, now(env), flow.state, user.session_id),
    env.DB.prepare('DELETE FROM google_flows WHERE state = ? AND changes() > 0').bind(flow.state),
  ]);
  if (!written.meta.changes) fail(409, 'beta_existing_application', 'A beta application already exists or is awaiting removal from Play');
  const application = await memberEntry(env, user);
  return json({ application, optIn: application?.status === 'enrolled' ? optIn : null }, 200, noStore);
}

export async function withdrawPlayBeta(request, env) {
  const user = await requireUser(request, env);
  // Reservations that may already be in Play remain until the owner confirms removal.
  await env.DB.prepare("UPDATE play_beta_entries SET status = 'withdrawn', updated_at = ? WHERE user_id = ? AND status IN ('pending','waitlisted','approved','enrolled')")
    .bind(now(env), user.id).run();
  return json({ ok: true }, 200, noStore);
}

async function requireOwner(request, env) {
  const owner = await requireUser(request, env);
  if (!owner.owner) fail(403, 'owner_only');
  requireFresh(env, owner);
}
const approved = "status = 'approved' AND holds_seat = 1";
export async function reviewPlayBeta(request, env) {
  await requireOwner(request, env);
  const pool = await env.DB.prepare('SELECT * FROM play_beta_pool').first();
  const { results } = await env.DB.prepare(
    'SELECT email, status, holds_seat, updated_at FROM play_beta_entries ORDER BY updated_at, email LIMIT 15000',
  ).all();
  return json({ pool, entries: results }, 200, noStore);
}

export async function exportPlayBeta(request, env) {
  await requireOwner(request, env);
  const { results } = await env.DB.prepare(`SELECT email FROM play_beta_entries WHERE ${approved} ORDER BY email`).all();
  return new Response(results.map(r => r.email).join('\n') + '\n', {
    headers: { ...noStore, 'content-type': 'text/csv; charset=utf-8', 'content-disposition': 'attachment; filename="deivox-play-beta.csv"' },
  });
}

export async function managePlayBeta(request, env) {
  await requireOwner(request, env);
  const input = await body(request);
  const at = now(env);
  if (input.action === 'inventory') {
    const { capacity, externalSeats, inventoryReady } = input;
    if (!Number.isInteger(capacity) || capacity < 1 || capacity > 10000 || !Number.isInteger(externalSeats)
      || externalSeats < 0 || typeof inventoryReady !== 'boolean') fail(400, 'bad_beta_capacity');
    const r = await env.DB.prepare(`UPDATE play_beta_pool SET capacity = ?1, external_seats = ?2, inventory_ready = ?3
      WHERE ?2 + (SELECT COUNT(*) FROM play_beta_entries WHERE holds_seat = 1) <= ?1`)
      .bind(capacity, externalSeats, inventoryReady ? 1 : 0).run();
    if (!r.meta.changes) fail(409, 'beta_capacity_in_use', 'Capacity is below the number of seats already in use');
    return json({ ok: true }, 200, noStore);
  }

  const email = contact(input.email);
  if (!email) fail(400, 'bad_beta_email');
  if (input.action === 'manual' && input.fromInventory === true) {
    if (input.confirmed !== true) fail(400, 'confirm_play_state');
    const [inserted] = await env.DB.batch([
      env.DB.prepare(`INSERT INTO play_beta_entries (email, status, holds_seat, updated_at)
        SELECT ?, 'enrolled', 1, ? WHERE EXISTS (
          SELECT 1 FROM play_beta_pool WHERE inventory_ready = 1 AND external_seats > 0)
        ON CONFLICT(email) DO UPDATE SET status = 'enrolled', holds_seat = 1, updated_at = excluded.updated_at
        WHERE status IN ('pending', 'waitlisted') AND holds_seat = 0`).bind(email, at),
      env.DB.prepare('UPDATE play_beta_pool SET external_seats = external_seats - 1 WHERE changes() > 0'),
    ]);
    if (!inserted.meta.changes) fail(409, 'beta_state_changed');
    return json({ entry: { status: 'enrolled', holds_seat: 1 } }, 200, noStore);
  }
  const queries = {
    approve: `UPDATE play_beta_entries SET status = CASE WHEN ${seatAvailable} THEN 'approved' ELSE 'waitlisted' END,
      holds_seat = CASE WHEN ${seatAvailable} THEN 1 ELSE 0 END, updated_at = ? WHERE email = ? AND status IN ('pending', 'waitlisted')`,
    enroll: `UPDATE play_beta_entries SET status = 'enrolled', updated_at = ? WHERE email = ? AND ${approved}`,
    decline: "UPDATE play_beta_entries SET status = 'declined', updated_at = ? WHERE email = ? AND status IN ('pending', 'waitlisted')",
    waitlist: "UPDATE play_beta_entries SET status = 'waitlisted', updated_at = ? WHERE email = ? AND status = 'pending'",
    withdraw: "UPDATE play_beta_entries SET status = 'withdrawn', updated_at = ? WHERE email = ? AND status IN ('approved','enrolled')",
    release: "UPDATE play_beta_entries SET holds_seat = 0, updated_at = ? WHERE email = ? AND status = 'withdrawn'",
    manual: `INSERT INTO play_beta_entries (email, status, holds_seat, updated_at)
      SELECT ?2, 'enrolled', 1, ?1 WHERE ${seatAvailable}
      ON CONFLICT(email) DO UPDATE SET status = 'enrolled', holds_seat = 1, updated_at = excluded.updated_at
      WHERE status IN ('pending', 'waitlisted') AND holds_seat = 0`,
  };
  if (!Object.hasOwn(queries, input.action)) fail(400, 'bad_beta_action');
  if (['enroll', 'manual', 'release'].includes(input.action) && input.confirmed !== true) fail(400, 'confirm_play_state');
  const r = await env.DB.prepare(queries[input.action]).bind(at, email).run();
  if (!r.meta.changes) fail(409, 'beta_state_changed', 'The current status or available capacity does not allow that action');
  if (input.action === 'release') {
    await env.DB.prepare("DELETE FROM play_beta_entries WHERE email = ? AND status = 'withdrawn' AND holds_seat = 0 AND user_id IS NULL").bind(email).run();
  }
  const entry = await env.DB.prepare('SELECT status, holds_seat FROM play_beta_entries WHERE email = ?').bind(email).first();
  return json({ entry }, 200, noStore);
}
