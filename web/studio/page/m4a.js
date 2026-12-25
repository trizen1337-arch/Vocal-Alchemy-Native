// AAC in an M4A file: the browser's encoder where it has one, and the few boxes
// of MP4 that hold a single track of sound.
const RATE = 48000, FRAME = 1024

export async function encodeM4a(store, from, to, bitrate, progress) {
  const total = (store.size(from) - 44) / 4
  if (total <= 0) throw new Error('Nothing to encode')
  const config = { codec: 'mp4a.40.2', sampleRate: RATE, numberOfChannels: 2, bitrate }
  if (!globalThis.AudioEncoder || !(await AudioEncoder.isConfigSupported(config)).supported) throw new Error("This browser can't make an M4A. Choose WAV instead")
  const packets = []
  let about = null, wrong = null
  const encoder = new AudioEncoder({
    output(chunk, meta) { if (meta?.decoderConfig?.description) about = bytes(meta.decoderConfig.description); const b = new Uint8Array(chunk.byteLength); chunk.copyTo(b); packets.push(b) },
    error(e) { wrong = e },
  })
  encoder.configure(config)
  const PIECE = FRAME * 48, raw = new Uint8Array(PIECE * 4)
  try {
    for (let at = 0; at < total; at += PIECE) {
      if (wrong) throw wrong
      const n = Math.min(PIECE, total - at)
      store.read(from, 44 + at * 4, raw, 0, n * 4)
      const pcm = new Int16Array(raw.buffer, 0, n * 2), f = new Float32Array(n * 2)
      for (let i = 0; i < n; i++) { f[i] = pcm[2 * i] / 32768; f[n + i] = pcm[2 * i + 1] / 32768 }
      const data = new AudioData({ format: 'f32-planar', sampleRate: RATE, numberOfFrames: n, numberOfChannels: 2, timestamp: Math.round(at / RATE * 1e6), data: f })
      encoder.encode(data)
      data.close()
      while (encoder.encodeQueueSize > 8) await new Promise((r) => setTimeout(r, 4))
      if (!progress(Math.min(1, (at + n) / total))) throw new Error('Cancelled')
    }
    await encoder.flush()
  } finally { if (encoder.state !== 'closed') encoder.close() }
  if (wrong) throw wrong
  // Encoders begin with a frame or two of run-up; players skip what the edit says.
  const lead = Math.max(0, packets.length * FRAME - total) >= 2 * FRAME ? 2112 : Math.max(0, packets.length * FRAME - total)
  const file = m4a(packets, about ?? new Uint8Array([0x11, 0x90]), total, Math.min(lead, packets.length * FRAME - total), bitrate)
  if (!store.empty(to)) throw new Error('Storage is full or failing')
  for (let at = 0; at < file.length; at += 1 << 20) if (store.write(to, at, file, at, Math.min(1 << 20, file.length - at)) < 0) throw new Error('Storage is full or failing')
}

const bytes = (b) => (b instanceof ArrayBuffer ? new Uint8Array(b) : new Uint8Array(b.buffer, b.byteOffset, b.byteLength))
const u8 = (...v) => new Uint8Array(v), u16 = (v) => u8(v >> 8, v), u32 = (v) => u8(v >>> 24, v >>> 16, v >>> 8, v)
const text = (s) => Uint8Array.from(s, (c) => c.charCodeAt(0))
const join = (...p) => { const out = new Uint8Array(p.reduce((n, x) => n + x.length, 0)); let at = 0; for (const x of p) { out.set(x, at); at += x.length } return out }
const box = (name, ...p) => { const b = join(...p); return join(u32(b.length + 8), text(name), b) }
const full = (name, version, flags, ...p) => box(name, u32(version << 24 | flags), ...p)
const zeros = (n) => new Uint8Array(n)
const MATRIX = join(u32(0x10000), zeros(12), u32(0x10000), zeros(12), u32(0x40000000))

export function m4a(packets, asc, frames, lead, bitrate) {
  const size = packets.reduce((n, p) => n + p.length, 0), all = packets.length * FRAME
  const tag = (t, ...p) => { const b = join(...p); return join(u8(t, 0x80, 0x80, 0x80, b.length), b) }
  const esds = full('esds', 0, 0, tag(3, u16(0), u8(0), tag(4, u8(0x40, 0x15, 0, 0, 0), u32(bitrate), u32(bitrate), tag(5, asc)), tag(6, u8(2))))
  const mp4a = box('mp4a', zeros(6), u16(1), zeros(8), u16(2), u16(16), zeros(4), u32(RATE * 65536 >>> 0), esds)
  const moov = (offset) => box('moov',
    full('mvhd', 0, 0, zeros(8), u32(RATE), u32(frames), u32(0x10000), u16(0x100), zeros(10), MATRIX, zeros(24), u32(2)),
    box('trak',
      full('tkhd', 0, 7, zeros(8), u32(1), zeros(4), u32(frames), zeros(8), u16(0), u16(0), u16(0x100), u16(0), MATRIX, zeros(8)),
      box('edts', full('elst', 0, 0, u32(1), u32(frames), u32(lead), u32(0x10000))),
      box('mdia',
        full('mdhd', 0, 0, zeros(8), u32(RATE), u32(all), u16(0x55c4), u16(0)),
        full('hdlr', 0, 0, zeros(4), text('soun'), zeros(12), text('SoundHandler\0')),
        box('minf', full('smhd', 0, 0, zeros(4)), box('dinf', full('dref', 0, 0, u32(1), full('url ', 0, 1))),
          box('stbl',
            full('stsd', 0, 0, u32(1), mp4a),
            full('stts', 0, 0, u32(1), u32(packets.length), u32(FRAME)),
            full('stsc', 0, 0, u32(1), u32(1), u32(packets.length), u32(1)),
            full('stsz', 0, 0, u32(0), u32(packets.length), join(...packets.map((p) => u32(p.length)))),
            full('stco', 0, 0, u32(1), u32(offset)))))))
  const head = box('ftyp', text('M4A '), u32(0), text('M4A mp42isom'))
  const at = head.length + moov(0).length + 8
  return join(head, moov(at), u32(size + 8), text('mdat'), ...packets)
}
