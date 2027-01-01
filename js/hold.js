// Opens what the safety desk locked away (social/worker/src/safety.js, lock),
// on the owner's own machine and nowhere else: the private key is read from a
// file, stays in this page's memory, and is never sent or stored.

const b64 = (buf) => { let s = ''; for (const b of new Uint8Array(buf)) s += String.fromCharCode(b); return btoa(s); };
const un64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const RSA = { name: 'RSA-OAEP', hash: 'SHA-256' };
const START = '-----BEGIN PRIVATE KEY-----', END = '-----END PRIVATE KEY-----';

/** A new pair: the half that locks, for the server's settings, and the half that opens, for a file only the owner has. */
export async function makeKeys() {
  const pair = await crypto.subtle.generateKey({ ...RSA, modulusLength: 4096, publicExponent: new Uint8Array([1, 0, 1]) }, true, ['encrypt', 'decrypt']);
  const [pub, priv] = await Promise.all([crypto.subtle.exportKey('spki', pair.publicKey), crypto.subtle.exportKey('pkcs8', pair.privateKey)]);
  return { locks: b64(pub), opens: `${START}\n${b64(priv).replace(/.{64}/g, '$&\n').trim()}\n${END}\n` };
}

/** The key in the text of the owner's file. It can't be taken out of here again. */
export async function readKey(text) {
  const inside = String(text).split(START)[1]?.split(END)[0];
  if (!inside) throw new Error('not a key');
  return crypto.subtle.importKey('pkcs8', un64(inside.replace(/\s/g, '')), RSA, false, ['decrypt']);
}

/** What was locked, or an error if this isn't the key for it. */
export async function unlock(key, locked) {
  const b = new Uint8Array(locked), n = (b[1] << 8) | b[2];
  if (b[0] !== 1) throw new Error('unknown lock');
  const raw = await crypto.subtle.decrypt({ name: 'RSA-OAEP' }, key, b.subarray(3, 3 + n));
  const aes = await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['decrypt']);
  return new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: b.subarray(3 + n, 15 + n) }, aes, b.subarray(15 + n)));
}
