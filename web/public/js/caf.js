// Ogg and CAF are two wrappers for the same Opus packets. Safari has played
// Opus in CAF for years and Opus in Ogg only since iOS 18.4, so an older
// iPhone gets the packets moved over. Nothing is decoded; nothing is lost.

const u32 = (b, o) => (b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24)) >>> 0;

/** The packets of an Ogg stream, its channel count, how much to skip at the start, and the length it says it has. */
export function oggPackets(b) {
  const packets = [];
  let part = [], o = 0, granule = 0;
  while (o + 27 <= b.length) {
    if (b[o] !== 0x4f || b[o + 1] !== 0x67 || b[o + 2] !== 0x67 || b[o + 3] !== 0x53) throw new Error('not an Ogg page');
    const n = b[o + 26];
    let at = o + 27 + n;
    const g = u32(b, o + 6) + u32(b, o + 10) * 2 ** 32;
    let ended = false;
    for (let i = 0; i < n; i++) {
      const len = b[o + 27 + i];
      part.push(b.subarray(at, at + len));
      at += len;
      if (len < 255) {
        const all = part.length === 1 ? part[0] : join(part);
        packets.push(all);
        part = [];
        ended = true;
      }
    }
    if (ended && g < 2 ** 63) granule = g;
    o = at;
  }
  const head = packets[0];
  if (!head || String.fromCharCode(...head.subarray(0, 8)) !== 'OpusHead') throw new Error('not Opus');
  return { packets: packets.slice(2), channels: head[9], preSkip: head[10] | (head[11] << 8), granule };
}
function join(parts) {
  const all = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let o = 0;
  for (const p of parts) { all.set(p, o); o += p.length; }
  return all;
}

/** How many samples at 48 kHz a packet holds (RFC 6716, 3.1). */
export function packetFrames(p) {
  const config = p[0] >> 3;
  const one = config < 12 ? [480, 960, 1920, 2880][config & 3] : config < 16 ? [480, 960][config & 1] : [120, 240, 480, 960][config & 3];
  const code = p[0] & 3;
  return one * (code === 0 ? 1 : code < 3 ? 2 : p[1] & 63);
}

export function oggToCaf(ogg) {
  const { packets, channels, preSkip, granule } = oggPackets(ogg);
  const frames = packets.map(packetFrames);
  const total = frames.reduce((a, b) => a + b, 0);
  const per = frames.every((f) => f === frames[0]) ? frames[0] : 0;
  // Sizes in the packet table are base 128, big end first; frame counts too where they differ.
  const table = [];
  const vary = (v) => { const s = [v & 127]; while ((v = Math.floor(v / 128)) > 0) s.unshift((v & 127) | 128); table.push(...s); };
  packets.forEach((p, i) => { vary(p.length); if (!per) vary(frames[i]); });
  const bytes = packets.reduce((n, p) => n + p.length, 0);
  const out = new Uint8Array(8 + 12 + 32 + 12 + 24 + table.length + 12 + 4 + bytes);
  const v = new DataView(out.buffer);
  let o = 0;
  const text = (s) => { for (const c of s) out[o++] = c.charCodeAt(0); };
  const n32 = (x) => { v.setUint32(o, x); o += 4; };
  const n64 = (x) => { v.setUint32(o, Math.floor(x / 2 ** 32)); v.setUint32(o + 4, x >>> 0); o += 8; };
  text('caff'); v.setUint16(o, 1); v.setUint16(o + 2, 0); o += 4;
  text('desc'); n64(32);
  v.setFloat64(o, 48000); o += 8;
  text('opus'); n32(0); n32(0); n32(per); n32(channels); n32(0);
  text('pakt'); n64(24 + table.length);
  const valid = granule > preSkip ? Math.min(granule - preSkip, total - preSkip) : total - preSkip;
  n64(packets.length); n64(valid); n32(preSkip); n32(Math.max(0, total - preSkip - valid));
  out.set(table, o); o += table.length;
  text('data'); n64(4 + bytes); n32(0);
  for (const p of packets) { out.set(p, o); o += p.length; }
  return out;
}
