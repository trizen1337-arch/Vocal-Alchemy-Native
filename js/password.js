// The password never leaves the browser: what is sent is a key worked out from
// it, the very same one the Android app makes (PasswordKey.kt), so one account
// works in both.
const ROUNDS = 600_000;

export async function passwordKey(handle, password) {
  const bytes = new TextEncoder();
  const salt = bytes.encode('deivox:' + handle.trim().replace(/^@/, '').toLowerCase());
  const base = await crypto.subtle.importKey('raw', bytes.encode(password.normalize('NFKC')), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: ROUNDS }, base, 256);
  return btoa(String.fromCharCode(...new Uint8Array(bits))).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}
export function emailPasswordKey(email, password) {
  return passwordKey('email:' + email.trim().toLowerCase(), password);
}
export const MIN_PASSWORD = 8;
