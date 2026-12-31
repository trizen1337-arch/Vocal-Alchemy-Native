import { fail } from './util.js';

export function classifyBirthday(value, at) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return 'unknown';
  const birth = new Date(value + 'T00:00:00Z');
  const today = new Date(at);
  if (!Number.isFinite(+birth) || birth.toISOString().slice(0, 10) !== value || birth > today) return 'unknown';
  let years = today.getUTCFullYear() - birth.getUTCFullYear();
  if (today.toISOString().slice(5, 10) < value.slice(5)) years--;
  if (years > 125) return 'unknown';
  if (years < 13) return 'under_13';
  if (years < 16) return '13_15';
  if (years < 18) return '16_17';
  return 'adult';
}

const bands = ['under_13', '13_15', '16_17', 'adult'];
export const isMinor = (band) => bands.indexOf(band) >= 0 && band !== 'adult';

/** What a store's age range comes to: by its lower end, so that a range across two groups counts as the younger one. */
export function bandOfRange(lower) {
  if (!Number.isInteger(lower) || lower < 0 || lower > 125) return 'unknown';
  return lower < 13 ? 'under_13' : lower < 16 ? '13_15' : lower < 18 ? '16_17' : 'adult';
}
export const younger = (a, b) => (!isMinor(a) ? (isMinor(b) ? b : a === 'adult' || b === 'adult' ? 'adult' : 'unknown') : isMinor(b) && bands.indexOf(b) < bands.indexOf(a) ? b : a);

/** SQL: whether [u] isn't known to be under 18. */
export const grownSql = (u) => `(${u}.age_band IN ('unknown', 'adult') AND NOT EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = ${u}.id AND band != 'adult'))`;

// Only server-verified platform observations belong in signal. Client fields
// cannot grant capabilities. Unknown accounts from before rollout retain access.
export function ageCapabilities(user, signal = 'unknown') {
  const declared = bands.indexOf(user.age_band);
  const observed = bands.indexOf(signal);
  const restricted = !!user.age_hold || (declared >= 0 && declared < 3) || (observed >= 0 && observed < 3);
  const allowed = !restricted && !user.banned && !user.deleted;
  return {
    publish: allowed, comment: allowed, editPublicProfile: allowed, contact: allowed,
    discoverCommunity: allowed, youthFiltering: restricted, externalLinks: allowed,
    // Universal moderation is enforced independently of account preferences.
    universalSafety: true,
  };
}

export function requireAdultRegistration(value, at) {
  if (classifyBirthday(value, at) !== 'adult') {
    fail(400, 'age_required', 'Registration is unavailable with that date of birth');
  }
}

// A server-side adapter calls this only after establishing an observation's
// provenance and binding it to the current account. No HTTP route accepts it.
export async function recordVerifiedAgeSignal(env, userId, provider, band, observedAt) {
  if (!['google_play', 'os'].includes(provider) || !bands.includes(band) || !Number.isSafeInteger(observedAt)) {
    throw new TypeError('Invalid verified age observation');
  }
  await env.DB.prepare(
    `INSERT INTO account_age_signals (user_id, provider, band, observed_at)
     SELECT id, ?, ?, ? FROM users WHERE id = ? AND deleted = 0
     ON CONFLICT(user_id, provider) DO UPDATE SET band = excluded.band, observed_at = excluded.observed_at
     WHERE excluded.observed_at > account_age_signals.observed_at`,
  ).bind(provider, band, observedAt, userId).run();
}

export async function readAgeCapabilities(env, user) {
  const { results } = await env.DB.prepare('SELECT band FROM account_age_signals WHERE user_id = ?').bind(user.id).all();
  const restrictive = results.map(r => r.band).sort((a, b) => bands.indexOf(a) - bands.indexOf(b))[0];
  return ageCapabilities(user, restrictive ?? 'unknown');
}
