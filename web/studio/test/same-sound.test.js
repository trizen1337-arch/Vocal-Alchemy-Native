// The same mix from the engine as phones run it and from the one the site has:
// every effect as it comes and with its controls moved, and what differs.
import test from 'node:test'
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { engine, put, root, wav } from './harness.js'

const c = join(root, '../../app/src/main/cpp'), dir = mkdtempSync(join(tmpdir(), 'same-'))
const run = (cmd, args, o) => execFileSync(cmd, args, { stdio: ['pipe', 'pipe', 'inherit'], maxBuffer: 1 << 26, ...o })

test('every effect sounds as it does in the app', async (t) => {
  for (const [s, o] of [['effects/tap/TapDeEsserAdapter.c', 'a.o'], ['effects/tap/TapTubeWarmthAdapter.c', 'b.o'], ['mastering/libebur128/ebur128/ebur128.c', 'c.o']]) run('gcc', ['-std=gnu11', '-O2', '-w', `-I${c}/mastering/libebur128/ebur128/queue`, `-I${c}/effects`, `-I${c}`, "-c", join(c, s), '-o', join(dir, o)])
  run('g++', ['-std=c++17', '-O2', '-w', `-I${c}`, `-I${c}/effects`, `-I${c}/effects/signalsmith`, join(root, 'test/same-sound.cpp'), ...['MasteringMeter', 'WavFile', 'Timeline', 'EffectHost', 'Mixdown', 'Sampler', 'effects/BuiltinEffects', 'effects/tap/VocalTapEffects'].map((f) => join(c, `${f}.cpp`)), ...['a.o', 'b.o', 'c.o'].map((f) => join(dir, f)), '-ldl', '-lm', '-o', join(dir, 'mix')])
  // A voice of sorts: a gliding tone with overtones, in phrases, over some hiss.
  let r = 1, turn = 0
  const noise = () => { r = Math.imul(r, 1103515245) + 12345 | 0; return (r >>> 16 & 0x7fff) / 16384 - 1 }
  const voice = Float32Array.from({ length: 96000 }, (_, i) => { const t = i / 48000; turn += 2 * Math.PI * (180 + 60 * Math.sin(t * 2.2)) / 48000; const on = Math.max(0, Math.sin(t * 7)) ** 0.5; return on * (0.3 * Math.sin(turn) + 0.15 * Math.sin(2 * turn) + 0.08 * Math.sin(5 * turn)) + 0.01 * noise() })
  const h = await engine()
  t.after(() => h.end())
  h.call('scanEffects', 's', 's', '')
  const src = wav([voice, voice.map((x, i) => 0.8 * (voice[i - 40] ?? 0))])
  put(h, '/songs/in.wav', src); writeFileSync(join(dir, 'in.wav'), src)
  const mixes = [['-', [], 'dry']]
  for (const e of JSON.parse(readFileSync(join(c, '../../test/resources/effects.json')))) {
    mixes.push([e.id, e.ports.map((p) => p.def), 'as it comes'])
    mixes.push([e.id, e.ports.map((p) => { const v = p.def + (p.max - p.def) * 0.4; return p.toggle ? 1 - p.def : p.int ? Math.round(v) : v }), 'moved'])
  }
  run(join(dir, 'mix'), [], { input: mixes.map(([id, v], n) => `${dir}/${n}.wav ${dir}/in.wav 960 0.9 -0.25 ${id} ${v.join(' ')}`).join('\n') + '\n' })
  const far = []
  for (const [n, [id, v, how]] of mixes.entries()) {
    h.call('mixdownBegin', '', 'v')
    const some = id === '-' ? [] : [id], add = (track, master, clips, gain, pan, ids) => h.call('mixdownAddTrack', 'izffzzLJJJJJFLAZFsiI', 'v', track, master, gain, pan, false, false, clips ? ['/songs/in.wav'] : [], clips ? [0] : [], clips ? [96000] : [], clips ? [480] : [], clips ? [960] : [], clips ? [4800] : [], clips ? [1] : [], ids, ids.length ? [v] : [], ids.map(() => false), ids.map(() => 1), 'a', 0, [])
    add(1, false, true, 0.9, -0.25, some); add(-1, true, false, 1, 0, [])
    assert.equal(await h.callSlow('mixdownRun', 'isij', 's', 48000, '/songs/out.wav', 32, 120000), '')
    const phone = new Uint8Array(readFileSync(join(dir, `${n}.wav`))), site = new Uint8Array(phone.length)
    assert.equal(h.store.size('/songs/out.wav'), phone.length)
    h.store.read('/songs/out.wav', 0, site, 0, site.length)
    const at = phone.length - 120000 * 8, a = new Float32Array(phone.slice(at).buffer), b = new Float32Array(site.slice(at).buffer)
    let top = 0, off = 0, sum = 0
    for (let i = 0; i < a.length; i++) { top = Math.max(top, Math.abs(a[i])); off = Math.max(off, Math.abs(a[i] - b[i])); sum += (a[i] - b[i]) ** 2 }
    const db = (x) => (x ? Math.round(200 * Math.log10(x)) / 10 : -Infinity)
    far.push([db(off), db(Math.sqrt(sum / a.length)), id, how, top])
    assert.ok(top > 0 && Number.isFinite(top), `${id} is silent`)
  }
  far.sort((a, b) => b[0] - a[0])
  console.log(`# exact: ${far.filter((f) => f[0] === -Infinity).length} of ${far.length}; farthest: ${far.slice(0, 12).map(([o, m, id, how]) => `${id} ${how} ${o} dB (${m})`).join(', ')}`)
  assert.ok(far[0][0] < -80, `${far[0][2]} differs by ${far[0][0]} dB`)
})
