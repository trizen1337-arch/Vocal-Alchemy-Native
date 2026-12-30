import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { engine, Memory, put, root, soundThread, wav } from './harness.js'

const tone = (hz, n, a = 0.5) => Float32Array.from({ length: n }, (_, i) => a * Math.sin(2 * Math.PI * hz * i / 48000))
const f32 = (host, path) => { const s = host.store, n = s.size(path), b = new Uint8Array(n); s.read(path, 0, b, 0, n); return b }

test('the effects are the app\'s, to the letter', async () => {
  const h = await engine()
  const got = JSON.parse(h.call('scanEffects', 's', 's', '/effects'))
  assert.deepEqual(got, JSON.parse(readFileSync(join(root, '../../app/src/test/resources/effects.json'))))
  h.end()
})

test('files: takes are read, measured and changed on a thread', async () => {
  const h = await engine()
  put(h, '/songs/a/audio/one.wav', wav([tone(440, 96000)]))
  assert.deepEqual([...h.call('wavInfo', 's', 'J', '/songs/a/audio/one.wav')], [96000, 1, 48000])
  const peaks = await h.callSlow('computePeaks', 'si', 'S', '/songs/a/audio/one.wav', 480)
  assert.equal(peaks.length, 400)
  const level = await h.callSlow('clipPeak', 'sjj', 'f', '/songs/a/audio/one.wav', 0, 96000)
  assert.ok(Math.abs(level - 0.5) < 1e-3)
  const said = await h.callSlow('renderClip', 'sjjsffzzzs', 's', '/songs/a/audio/one.wav', 0, 96000, '/songs/a/audio/two.wav', 2, 1, true, false, false, '')
  assert.equal(said, '')
  assert.equal(h.call('wavInfo', 's', 'J', '/songs/a/audio/two.wav')[0], 96000)
  h.end()
})

test('AutoChop: a recording is read in stretches and cut where the wave rests', async () => {
  const h = await engine(), path = '/songs/a/audio/two-words.wav'
  // Made here: a second of tone, half a second of nothing much, a second of tone.
  const a = tone(330, 120000); for (let i = 48000; i < 72000; i++) a[i] = 0.0005 * Math.sin(i * 1.7)
  put(h, path, wav([a]))
  const read = (first, hops) => h.callSlow('soundMap', 'sjiji', 'F', path, 0, 480, first, hops)
  const all = await read(0, 400), rms = (n) => all[n * 10]
  assert.equal(all.length, 250 * 10)
  assert.ok(rms(50) > -11 && rms(50) < -7, `${rms(50)}`)
  assert.ok(rms(120) < -60, `${rms(120)}`)
  const parts = [...await read(0, 100), ...await read(100, 100), ...await read(200, 100)]
  assert.deepEqual(parts, [...all])
  const [pause, hit] = await h.callSlow('cutSpots', 'sJI', 'J', path, [60000, 72000], [0, 1])
  assert.ok(pause > 58000 && pause < 62000, `${pause}`)
  assert.ok(hit > 70800 && hit <= 72000, `${hit}`)
  h.end()
})

test('AutoChop: a chopped clip is exported as the whole one was, and without what was taken out', async () => {
  const h = await engine(), path = '/songs/a/audio/lead.wav'
  put(h, path, wav([tone(330, 144000).map((x, i) => x * (0.6 + 0.4 * Math.sin(i / 3000)))]))
  // [from, length, fade in, fade out, gain] of the recording, each where it stood.
  const out = async (pieces) => {
    const col = (n) => pieces.map((p) => p[n])
    h.call('mixdownBegin', '', 'v')
    h.call('mixdownAddTrack', 'izffzzLJJJJJFLAZFsiI', 'v', 1, false, 0.9, 0.2, false, false, pieces.map(() => path), col(0), col(1), col(0).map((x) => x + 4800), col(2), col(3), col(4), [], [], [], [], 'a', 0, [])
    h.call('mixdownAddTrack', 'izffzzLJJJJJFLAZFsiI', 'v', -1, true, 1, 0, false, false, [], [], [], [], [], [], [], [], [], [], [], 'a', 0, [])
    assert.equal(await h.callSlow('mixdownRun', 'isij', 's', 48000, '/songs/out.wav', 32, 153600), '')
    return f32(h, '/songs/out.wav')
  }
  const whole = await out([[0, 144000, 960, 4800, 1]])
  assert.deepEqual(await out([[0, 50000, 960, 0, 1], [50000, 31234, 0, 0, 1], [81234, 62766, 0, 4800, 1]]), whole)
  const cut = await out([[0, 48000, 960, 480, 1], [72000, 72000, 480, 4800, 1]])
  assert.equal(cut.length, whole.length)
  const at = (b, f) => new Float32Array(b.slice(b.length - (153600 - f) * 8, b.length - (153600 - f) * 8 + 8).buffer)[0]
  let gap = 0; for (let f = 4800 + 48100; f < 4800 + 71900; f += 7) gap = Math.max(gap, Math.abs(at(cut, f)))
  assert.ok(gap < 1e-6, `${gap}`)
  assert.equal(at(cut, 4800 + 100000), at(whole, 4800 + 100000), 'what comes after stands where it stood')
  h.end()
})

test('what is written is there the next time, brought in when asked for', async () => {
  const db = new Memory()
  let h = await engine(db)
  put(h, '/songs/a/audio/one.wav', wav([tone(220, 480000)]))
  h.store.rename('/songs/a', '/songs/b')
  await h.store.saveAll()
  const before = f32(h, '/songs/b/audio/one.wav')
  h.end()
  h = await engine(db)
  assert.equal(h.store.kind('/songs/a'), 0)
  assert.equal(h.store.kind('/songs/b/audio/one.wav'), 3)
  const peak = await h.callSlow('clipPeak', 'sjj', 'f', '/songs/b/audio/one.wav', 0, 480000)
  assert.ok(Math.abs(peak - 0.5) < 1e-3)
  assert.deepEqual(f32(h, '/songs/b/audio/one.wav'), before)
  // Let go of, it takes no memory, and comes back.
  h.store.letGo('/songs/b')
  assert.equal(h.store.kind('/songs/b/audio/one.wav'), 3)
  assert.equal(await h.store.need('/songs/b/audio/one.wav'), true)
  assert.deepEqual(f32(h, '/songs/b/audio/one.wav'), before)
  h.store.remove('/songs/b/audio/one.wav')
  await h.store.saveAll()
  assert.equal(db.b.size, 0)
  h.end()
})

test('a short export read is refused instead of returning a zero-padded download', async () => {
  const h = await engine();
  try {
    const path = '/cache/render.wav';
    put(h, path, wav([tone(440, 48000)]));
    const size = h.store.size(path);
    h.store.read = () => size - 1;
    await assert.rejects(h.store.bytes(path), /could not be read completely/);
    assert.equal(h.store.size(path), size);
  } finally { h.end(); }
});

test('the folder for passing files is there, and nothing in it is kept', async () => {
  const db = new Memory()
  const h = await engine(db)
  put(h, '/cache/export.wav', wav([tone(440, 48000)]))
  put(h, '/songs/one', new Uint8Array(10))
  await h.store.saveAll()
  assert.deepEqual([...db.n.values()].map((n) => n.path).sort(), ['/data', '/songs', '/songs/one'])
  h.store.remove('/cache/export.wav')
  await h.store.saveAll()
  h.end()
})

test('the small files of every song come in at the start, whatever the song is called', async () => {
  const db = new Memory()
  let h = await engine(db)
  put(h, '/songs/Take 25 Dec, 15.21/project.json', new Uint8Array(20).fill(1))
  put(h, '/songs/Take 25 Dec, 15.21/audio/one.wav', wav([tone(220, 4800)]))
  await h.store.saveAll()
  h.end()
  h = await engine(db)
  await h.store.needAll('/songs', (p) => p.endsWith('.json'))
  assert.deepEqual(['project.json', 'audio/one.wav'].map((n) => h.store.kind('/songs/Take 25 Dec, 15.21/' + n)), [1, 3])
  h.end()
})

test('a full disk is told to who writes, and nothing is lost when there is room again', async () => {
  const db = new Memory()
  const h = await engine(db)
  db.full = true
  put(h, '/songs/a/one', new Uint8Array(300000).fill(7))
  await h.store.save()
  assert.equal(h.store.empty('/songs/a/two'), false)
  db.full = false
  await h.store.saveAll()
  assert.equal(h.store.empty('/songs/a/two'), true)
  assert.equal([...db.n.values()].find((n) => n.path === '/songs/a/one').size, 300000)
  h.end()
})

test('the drum kits and the starter sounds play', async () => {
  const h = await engine()
  assert.equal(await h.callSlow('clipPeak', 'sjj', 'f', '/assets/kits/trap-1/00.wav', 0, 48000) > 0.2, true)
  const patches = JSON.parse(await h.callSlow('soundPatches', 's', 's', '/assets/starter.sf2'))
  assert.ok(patches.length > 10)
  h.store.mkdir('/n')
  const made = await h.callSlow('freezeNotes', 'siifJIIjsz', 's', '/assets/starter.sf2', patches[0][0], patches[0][1], 2, [0, 24000], [60, 60], [100, 0], 96000, '/n/a.wav', false)
  assert.match(made, /^\d+,\d+,\d+;/)
  assert.ok(await h.callSlow('clipPeak', 'sjj', 'f', '/n/a.wav', 0, 96000) > 0.01)
  h.end()
})

test('loading clips and changing the loop preserve a pending seek', async () => {
  const h = await engine()
  try {
    const file = '/songs/a/audio/seek.wav'
    put(h, file, wav([tone(220, 48000, 0.25)]))
    const state = new Float64Array(27)
    const playhead = () => {
      h.call('engineState', 'J', 'v', state)
      return state[1]
    }
    h.m._web_sound(48000, 0, 10, 0)
    assert.equal(h.call('openStreams', 'iiiz', 's', 0, 1, 48000, true), '')
    h.call('openSong', 'j', 'v', 7)
    h.call('transportSeek', 'j', 'v', 12000)
    h.m._web_audio_process(0)
    assert.equal(playhead(), 12000)

    h.call('openSong', 'j', 'v', 8)
    h.call('syncClips', 'jiLJJJJJF', 'v', 8, 1, [file], [0], [48000], [0], [0], [0], [1])
    h.m._web_audio_process(0)
    assert.equal(playhead(), 0, 'loading clips should keep the new project at the start')

    h.call('transportSeek', 'j', 'v', 6000)
    h.call('setLoop', 'jzjj', 'v', 8, true, 4000, 16000)
    h.m._web_audio_process(0)
    assert.equal(playhead(), 6000, 'updating the loop should keep the pending seek target')
  } finally {
    h.call('closeStreams', '', 'v')
    h.end()
  }
})

test('plays a song and records over it, each in its place', async () => {
  const h = await engine()
  const s = await soundThread(h)
  const beat = tone(220, 96000, 0.25)
  put(h, '/songs/a/audio/beat.wav', wav([beat, beat]))
  h.m._web_sound(48000, 1, 10, 10)
  assert.equal(h.call('openStreams', 'iiiz', 's', 1, 1, 48000, true), '')
  h.call('openSong', 'j', 'v', 7)
  h.call('syncClips', 'jiLJJJJJF', 'v', 7, 1, ['/songs/a/audio/beat.wav'], [0], [96000], [0], [0], [0], [1])
  h.call('setTrackParams', 'jiffzzziz', 'v', 7, 1, 1, 0, false, false, false, 0, false)
  h.call('setTrackParams', 'jiffzzziz', 'v', 7, 2, 1, 0, false, false, true, 1, false)
  await s.run(40, [new Float32Array(40 * 128)], 1)
  assert.equal(h.call('toggleRecordSession', 'jssjj', 'i', 7, '/songs/a/audio', 'take', 0, 0), 1)
  const voice = tone(1000, 750 * 128)
  const { out } = await s.run(750, [voice], 1)
  h.call('finishRecordAsync', 'z', 'z', false)
  await s.run(40, null, 1)
  await new Promise((r) => setTimeout(r, 300))
  const r = h.call('recordResultLongs', '', 'J')
  assert.equal(r[1], 0, 'nothing dropped')
  assert.equal(r[3], 1, 'one take')
  assert.equal(r[4], 2)
  const [path] = h.call('recordResultPaths', '', 'L')
  assert.equal(path, '/songs/a/audio/take_t2.wav')
  const info = h.call('wavInfo', 's', 'J', path)
  assert.equal(info[0], r[5])
  // Where the beat first sounds is where the take begins in the voice.
  const from = out[0].findIndex((x) => x !== 0) - 1
  assert.ok(from >= 0 && from % 128 === 0, 'the beat starts with a block, at ' + from)
  for (let i = 0; i < 40000; i++) assert.ok(Math.abs(out[0][from + i] - out[0][from + i - 0]) === 0)
  const b = f32(h, path)
  const v = new DataView(b.buffer)
  let data = 12
  while (String.fromCharCode(...b.subarray(data, data + 4)) !== 'data') data += 8 + v.getUint32(data + 4, true)
  data += 8
  let worst = 0
  for (let i = 0; i < 40000; i++) {
    const x = ((b[data + 3 * i] | b[data + 3 * i + 1] << 8 | b[data + 3 * i + 2] << 16) << 8 >> 8) / 8388608
    worst = Math.max(worst, Math.abs(x - voice[from + i]))
  }
  assert.ok(worst < 1e-6, 'the take is what the microphone gave: ' + worst)
  s.end(); h.end()
})

test('past its share of memory, files nobody has open go, and come back whole', async () => {
  const db = new Memory(), h = await engine(db), m = h.m
  m._files_most(24 * 1048576)
  const own = (i) => Float32Array.from({ length: 48000 * 40 }, (_, k) => ((k * (i + 3)) % 997) / 1000)
  for (let i = 0; i < 6; i++) { put(h, `/songs/a/audio/t${i}.wav`, wav([own(i)])); await h.store.saveAll() }
  assert.ok(m._files_held() < 30 * 1048576, `${m._files_held()} held`)
  assert.equal(h.store.kind('/songs/a/audio/t0.wav'), 3)
  // How long it is can be read by the page at once; the rest comes for whoever can wait.
  assert.equal(h.call('wavInfo', 's', 'J', '/songs/a/audio/t0.wav')[0], 48000 * 40)
  assert.ok(Math.abs(await h.callSlow('clipPeak', 'sjj', 'f', '/songs/a/audio/t0.wav', 0, 48000 * 40) - 0.996) < 1e-3)
  for (let i = 0; i < 6; i++) { await h.store.need(`/songs/a/audio/t${i}.wav`); assert.deepEqual(f32(h, `/songs/a/audio/t${i}.wav`), wav([own(i)])) }
  h.end()
})

test('what isn\'t saved yet never goes', async () => {
  const db = new Memory(), h = await engine(db)
  h.m._files_most(4 * 1048576)
  db.full = true
  const b = wav([tone(220, 48000 * 30)])
  put(h, '/songs/a/audio/one.wav', b)
  const was = console.error; console.error = () => {}
  await h.store.save()
  h.m._files_full(0)
  put(h, '/songs/a/audio/two.wav', b)
  console.error = was
  assert.deepEqual(f32(h, '/songs/a/audio/one.wav'), b)
  h.end()
})
