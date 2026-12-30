import { flag } from './util.js';

// Can be embedded in the signup write to close enrollment atomically.
export function openEnrollmentSql(env) {
  const contact = /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(env.TAKEDOWN_CONTACT || '');
  return `(${contact ? 1 : 0}
    AND COALESCE((SELECT open AND NOT suspended FROM enrollment_policy WHERE id = 1), ${flag(env, 'OPEN_SIGNUPS') ? 1 : 0})
    AND EXISTS (SELECT 1 FROM users WHERE owner = 1 AND totp_on = 1 AND length(password_hash) > 0 AND banned = 0 AND deleted = 0))`;
}

export const referralEligible = (u, at) => `${u}.deleted = 0 AND ${u}.banned = 0 AND ${u}.play_reviewer = 0
  AND ${u}.age_hold = 0 AND ${u}.age_band = 'adult' AND ${u}.muted_until <= ${at}
  AND ${u}.verified_email IS NOT NULL AND ${u}.google_subject IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = ${u}.id AND band != 'adult')`;

export const referralEnabled = "EXISTS (SELECT 1 FROM enrollment_policy WHERE id = 1 AND generate = 1 AND suspended = 0)";
export const referralCodeOf = (value) => typeof value === 'string' ? value.trim().toUpperCase() : '';
export function availableReferral(at, code) {
  return `FROM referral_codes c JOIN users ref ON ref.id = c.user_id
    WHERE c.code = ${code} AND c.remaining > 0 AND c.expires_at > ${at}
      AND ${referralEligible('ref', at)} AND ${referralEnabled}`;
}
