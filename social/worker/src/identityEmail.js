export function normalizeEmail(value) {
  if (typeof value !== 'string') return null;
  const email = value.trim().toLowerCase();
  return email.length <= 254 && /^[a-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[a-z0-9-]+(?:\.[a-z0-9-]+)+$/.test(email) ? email : null;
}

export function authoritativeGoogleEmail(claim) {
  const email = normalizeEmail(claim.email);
  if (!email || claim.email_verified !== true) return null;
  // Google is authoritative for Gmail and hosted Workspace identities.
  // It may have verified a third-party mailbox only when the Google account was created.
  return email.endsWith('@gmail.com') || claim.hd === email.split('@')[1] ? email : null;
}
