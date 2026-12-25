import test from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { encodeM4a } from '../page/m4a.js'
import { root } from './harness.js'

test('an M4A of our own encoder holds the same sound, in the same place', async (t) => {
  const make = createRequire(import.meta.url)(join(root, 'build/test/aac.js')), wasmBinary = readFileSync(join(root, 'build/test/aac.wasm')), n = 100_000, files = new Map()
  const wav = new Uint8Array(44 + n * 4), v = new DataView(wav.buffer), was = new Float32Array(n)
  for (let i = 0; i < n; i++) { was[i] = 0.5 * Math.sin(i * i * 0.0000004 + i * 0.02) * (0.6 + 0.4 * Math.sin(i / 3000)); v.setInt16(44 + i * 4, was[i] * 32767, true); v.setInt16(46 + i * 4, -was[i] * 16383, true) }
  files.set('a.wav', wav)
  const store = { size: (p) => files.get(p).length, empty: (p) => { files.set(p, new Uint8Array(0)); return true }, read: (p, at, to, from, c) => { to.set(files.get(p).subarray(at, at + c), from); return c }, write: (p, at, b, from, c) => { const x = files.get(p), y = new Uint8Array(Math.max(x.length, at + c)); y.set(x); y.set(b.subarray(from, from + c), at); files.set(p, y); return c } }
  let last = 0
  await encodeM4a(store, 'a.wav', 'a.m4a', 256_000, (p) => { last = p; return true }, () => make({ wasmBinary }))
  assert.equal(last, 1)
  await assert.rejects(encodeM4a(store, 'a.wav', 'b.m4a', 256_000, () => false, () => make({ wasmBinary })), /Cancelled/)
  const at = join(mkdtempSync(join(tmpdir(), 'm4a-')), 'a.m4a')
  writeFileSync(at, files.get('a.m4a'))
  let got
  try { got = execFileSync('ffmpeg', ['-v', 'error', '-i', at, '-f', 'f32le', '-'], { maxBuffer: 1 << 26 }) } catch (e) { if (e.code === 'ENOENT') return t.skip('no ffmpeg'); throw e }
  const f = new Float32Array(new Uint8Array(got).buffer)
  assert.ok(Math.abs(f.length / 2 - n) <= 1024, `${f.length / 2} frames`)
  const off = (shift) => { let s = 0; for (let i = 5000; i < n - 5000; i++) s += (f[2 * (i + shift)] - was[i]) ** 2; return Math.sqrt(s / (n - 10000)) }
  let best = 0; for (let s = -1200; s <= 1200; s++) if (off(s) < off(best)) best = s
  console.log(`# late by ${best} frames, ${(20 * Math.log10(off(best))).toFixed(1)} dB off, ${files.get('a.m4a').length} bytes`)
  assert.equal(best, 0); assert.ok(off(0) < 0.01)
})
