// Cuts a song's own Opus file into pieces short enough for speech recognition,
// without decoding any of it: the packets are taken out of their pages and put
// into new ones. So nobody uploads a second copy, and none is kept.
//
// It cuts where the packets are smallest, which is where least is going on:
// between two lines rather than through a word.

const SMALL = [10, 20, 40, 60], MS = (toc) => { const c = toc >> 3, one = c < 12 ? SMALL[c & 3] : c < 16 ? [10, 20][c & 1] : [2.5, 5, 10, 20][c & 3]; const n = [1, 2, 2][toc & 3]; return one * (n || 1); };
const TABLE = Uint32Array.from({ length: 256 }, (_, i) => { let r = i << 24; for (let k = 0; k < 8; k++) r = r & 0x80000000 ? (r << 1) ^ 0x04c11db7 : r << 1; return r >>> 0; });
const crc = (b) => { let r = 0; for (let i = 0; i < b.length; i++) r = ((r << 8) ^ TABLE[(r >>> 24) ^ b[i]]) >>> 0; return r; };

/** The packets of an Ogg Opus file, the two about the file itself first. */
export function packetsOf(file) {
  const out = []; let open = [];
  for (let at = 0; at + 27 <= file.length && file[at] === 0x4f && file[at + 1] === 0x67 && file[at + 2] === 0x67 && file[at + 3] === 0x53;) {
    const n = file[at + 26], laces = file.subarray(at + 27, at + 27 + n); let p = at + 27 + n, from = p;
    for (const l of laces) { p += l; if (l < 255) { out.push(open.length ? join([...open, file.subarray(from, p)]) : file.subarray(from, p)); open = []; from = p; } }
    if (p > from) open.push(file.subarray(from, p));
    at = p;
  }
  return out;
}
const join = (parts) => { const all = new Uint8Array(parts.reduce((n, p) => n + p.length, 0)); let at = 0; for (const p of parts) { all.set(p, at); at += p.length; } return all; };

function page(packets, granule, seq, kind) {
  const laces = packets.flatMap((p) => [...Array(Math.floor(p.length / 255)).fill(255), p.length % 255]), head = new Uint8Array(27 + laces.length), v = new DataView(head.buffer);
  head.set([0x4f, 0x67, 0x67, 0x53, 0, kind]); v.setBigInt64(6, BigInt(granule), true); v.setUint32(14, 1, true); v.setUint32(18, seq, true); head[26] = laces.length; head.set(laces, 27);
  const whole = join([head, ...packets]); new DataView(whole.buffer).setUint32(22, crc(whole), true);
  return whole;
}

// Opus packets can carry multiple frames, and later packets can use a
// different duration from the first. Size on disk is not a duration bound.
const packetMs = (packet) => (packet[0] & 3) === 3
  ? MS(packet[0]) * (packet[1] & 63)
  : MS(packet[0]);

/** Pieces of at most [most] seconds: [{from, seconds, file}]. Each is a file of its own. */
export function pieces(song, most = 25, least = 17) {
  const [head, tags, ...sound] = packetsOf(song);
  if (!head || String.fromCharCode(...head.subarray(0, 8)) !== 'OpusHead' || !sound.length) return [];
  const ms = MS(sound[0][0]), a = (s) => Math.round((s * 1000) / ms), near = Math.max(1, Math.round(150 / ms)), out = [];
  const size = new Float64Array(sound.length + 1); for (let i = 0; i < sound.length; i++) size[i + 1] = size[i] + sound[i].length;
  const busy = (i) => { const x = Math.max(0, i - near), y = Math.min(sound.length, i + near); return (size[y] - size[x]) / (y - x); };
  for (let from = 0; from < sound.length;) {
    let to = sound.length;
    if (to - from > a(most)) { to = from + a(most); for (let i = to, best = Infinity; i >= from + a(least); i--) { const b = busy(i); if (b < best) { best = b; to = i; } } }
    const files = [page([head], 0, 0, 2), page([tags], 0, 1, 0)]; let seq = 2;
    for (let i = from; i < to;) {
      const some = []; let laces = 0;
      while (i < to && some.length < 50) { const l = Math.floor(sound[i].length / 255) + 1; if (laces + l > 255) break; laces += l; some.push(sound[i++]); }
      files.push(page(some, (i - from) * ms * 48, seq++, i >= to ? 4 : 0));
    }
    const seconds = ((to - from) * ms) / 1000;
    let decodedMs = 0;
    for (let i = from; i < to; i++) decodedMs += packetMs(sound[i]);
    out.push({ from: (from * ms) / 1000, seconds, maxSeconds: Math.max(seconds, decodedMs / 1000), file: join(files) });
    from = to;
  }
  return out;
}
export const base64 = (b) => { let s = ''; for (let i = 0; i < b.length; i += 24576) s += btoa(String.fromCharCode(...b.subarray(i, i + 24576))); return s; };
