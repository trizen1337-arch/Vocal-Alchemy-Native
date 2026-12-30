// The page's side of the engine: calls into it, the files it works on, the
// sound card and the microphone. The studio's Kotlin sees only `host`.
import { Store } from './store.js'
import { encodeM4a } from './m4a.js'

const enc = new TextEncoder(), dec = new TextDecoder()
// These write their answer into the arrays they are given.
const FILLS = new Set(['engineState', 'engineMeters', 'effectScope'])

export class Host {
  /** @param m the engine's module, started @param slow the names of the calls that run on a thread */
  constructor(m, slow, { base = '', store = null, fetchBytes = null } = {}) {
    this.m = m
    this.base = base
    this.slow = new Map(slow.map((n, i) => [n, i]))
    this.env = m._web_env()
    this.jobs = new Map()
    this.nextJob = 1
    this.store = new Store(this, store, fetchBytes ?? ((p) => fetch('/studio/' + p).then((r) => { if (!r.ok) throw new Error(r.status); return r.arrayBuffer() })))
    this.ctx = null
  }
  get memory() { return this.m.wasmMemory.buffer }
  u8(at, n) { return new Uint8Array(this.memory, at, n) }
  /** Room for [n] bytes; free it with m._free. */
  room(n) { const at = this.m._malloc(n); if (!at) throw new Error('No memory left'); return at }
  /** For a report when the engine stops: numbers only. */
  how() { const mb = (n) => Math.round(n / 1048576), t = this.m.PThread; return `memory ${mb(this.memory.byteLength)} of ${this.most ?? '?'} MB, files ${mb(this.filesHeld ?? 0)} MB, threads ${t?.runningWorkers?.length ?? '?'}, jobs ${[...this.running?.values() ?? []].join(' ') || 'none'}` }

  // ---- text and arrays ----
  /** Text the engine can read; free it with m._free. */
  text(s) {
    const b = enc.encode(s)
    const at = this.room(b.length + 1)
    const to = this.u8(at, b.length + 1)
    to.set(b)
    to[b.length] = 0
    return at
  }
  read(at) {
    const all = new Uint8Array(this.memory)
    let end = at
    while (all[end]) end++
    return dec.decode(all.slice(at, end))  // a copy: decoders refuse shared memory
  }
  withText(strings, use) {
    const at = strings.map((s) => this.text(s))
    try { return use(...at) } finally { at.forEach((p) => this.m._free(p)) }
  }

  // ---- Java objects ----
  make(code, v) {
    const m = this.m
    const fill = (kind, n, View, set) => {
      const a = m._web_array(kind.charCodeAt(0), n)
      if (n) set(new View(this.memory, m._web_data(a), n))
      return a
    }
    switch (code) {
      case 's': return this.withText([v], (p) => m._web_string(p))
      case 'I': return fill('I', v.length, Int32Array, (to) => to.set(v))
      case 'F': return fill('F', v.length, Float32Array, (to) => to.set(v))
      case 'Z': return fill('Z', v.length, Uint8Array, (to) => { for (let i = 0; i < v.length; i++) to[i] = v[i] ? 1 : 0 })
      case 'J': return fill('J', v.length, BigInt64Array, (to) => { for (let i = 0; i < v.length; i++) to[i] = BigInt(v[i]) })
      case 'L': case 'A': {
        const items = Array.from(v, (x) => this.make(code === 'L' ? 's' : 'F', x))
        return fill('L', items.length, Uint32Array, (to) => to.set(items))
      }
      case 'c': {  // a flag that is raised from here while the call runs
        const f = m._web_flag(v.value ? 1 : 0)
        v.raised = (on) => m._web_flag_set(f, on ? 1 : 0)
        return f
      }
    }
    throw new Error('no such argument: ' + code)
  }
  take(code, o) {
    const m = this.m
    const n = code === 's' ? 0 : m._web_length(o)
    const at = code === 's' ? 0 : m._web_data(o)
    switch (code) {
      case 's': return this.read(m._web_string_chars(o))
      case 'S': return new Int16Array(this.memory, at, n).slice()
      case 'I': return new Int32Array(this.memory, at, n).slice()
      case 'F': return new Float32Array(this.memory, at, n).slice()
      case 'J': return Float64Array.from(new BigInt64Array(this.memory, at, n), Number)
      case 'L': return Array.from(new Uint32Array(this.memory, at, n).slice(), (p) => this.read(m._web_string_chars(p)))
    }
    throw new Error('no such result: ' + code)
  }

  /** One of Engine.kt's calls. sig has a letter for each argument (gen.mjs). */
  call(name, sig, ret, ...args) {
    const held = []
    const real = args.map((v, i) => {
      const c = sig[i]
      if (c === 'j') return BigInt(Math.trunc(v))
      if (c === 'z') return v ? 1 : 0
      if ('ifd'.includes(c)) return v
      const o = this.make(c, v)
      held.push(o)
      return o
    })
    let got = this.m['_Java_org_paw_app_Engine_' + name](this.env, 0, ...real)
    if (FILLS.has(name)) args.forEach((v, i) => { if ('IFJ'.includes(sig[i])) { const back = this.take(sig[i], real[i]); for (let k = 0; k < back.length; k++) v[k] = back[k] } })
    held.forEach((o) => this.m._web_free(o))
    if (name === 'setAudioDiagnostics') this.diagnosticEvents = args[0] ? {} : null
    if (ret === 'v') return undefined
    if (ret === 'z') return got !== 0
    if (ret === 'j') return Number(got)
    if ('ifd'.includes(ret)) return got
    const out = this.take(ret, got)
    this.m._web_free(got)
    if (name === 'audioDiagnostics') {
      const report = JSON.parse(out)
      if (report.input) report.input.requestedRouteMatched = this.micSettings?.selectedTrackMatched ?? null
      if (report.output) report.output.requestedRouteMatched = this.outputSelection === 'explicit' ? true : null
      report.browser = {
        contextRateHz: this.ctx?.sampleRate ?? null,
        input: this.micSettings ?? null,
        outputSelection: this.outputSelection ?? 'system default',
        outputBaseLatencyMs: this.ctx?.baseLatency === undefined ? null : this.ctx.baseLatency * 1000,
        events: this.diagnosticEvents ?? {},
        inputHardwareXrunsAvailable: false,
      }
      return JSON.stringify(report)
    }
    return out
  }

  /** One that takes a while, on a thread of the engine. */
  callSlow(name, sig, ret, ...args) {
    const m = this.m
    const slots = this.room(8 * (args.length + 1))
    const held = []
    args.forEach((v, i) => {
      const c = sig[i]
      const o = 'jizfd'.includes(c) ? 0 : this.make(c, v)
      if (o) held.push(o)
      const view = new DataView(this.memory, slots + 8 * (i + 1), 8)
      if (c === 'j' || c === 'i') view.setBigInt64(0, BigInt(Math.trunc(v)), true)
      else if (c === 'z') view.setBigInt64(0, v ? 1n : 0n, true)
      else if (c === 'f' || c === 'd') view.setFloat64(0, v, true)
      else view.setUint32(0, o, true)
    })
    const id = this.nextJob++;
    (this.running ??= new Map()).set(id, name)
    return new Promise((done) => {
      this.jobs.set(id, () => {
        this.running.delete(id)
        const view = new DataView(this.memory, slots, 8)
        let out
        if (ret === 'i') out = Number(BigInt.asIntN(32, view.getBigInt64(0, true)))
        else if (ret === 'f' || ret === 'd') out = view.getFloat64(0, true)
        else if (ret !== 'v') { const o = view.getUint32(0, true); out = this.take(ret, o); m._web_free(o) }
        args.forEach((v, i) => { if (sig[i] === 'c') v.raised = null })
        held.forEach((o) => m._web_free(o))
        m._free(slots)
        done(out)
      })
      m._web_job(id, this.slow.get(name), slots)
      this.look()
    })
  }
  // The engine can't call the page from a thread without its loop, so the page looks.
  look() {
    if (this.looking) return
    this.looking = setInterval(() => {
      this.store.serve()
      for (const [id, done] of this.jobs) if (this.m._web_job_done(id)) { this.jobs.delete(id); done() }
      if (this.jobs.size === 0) { clearInterval(this.looking); this.looking = null }
    }, 4)
  }

  diagnosticEvent(name) {
    if (this.diagnosticEvents) this.diagnosticEvents[name] = (this.diagnosticEvents[name] ?? 0) + 1
  }

  copyAudioDiagnostics(report, copied, downloaded) {
    const download = () => {
      const url = URL.createObjectURL(new Blob([report], { type: 'application/json' }))
      const a = document.createElement('a')
      a.href = url
      a.download = 'deivox-audio-diagnostics.json'
      a.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
      downloaded()
    }
    if (navigator.clipboard?.writeText) navigator.clipboard.writeText(report).then(copied, download)
    else download()
  }

  // ---- sound ----
  /** Opens the speaker and, for inputId other than 0, the microphone; "" when it worked. */
  async openStreams(inputId, outputId, rate, builtin) {
    try {
      await this.openContext(rate)
      this.outputSelection = 'system default'
      if (this.ctx.setSinkId) {
        const sink = outputId > 1 ? this.outputs?.get(outputId) : ''
        try {
          if (sink === undefined) throw new Error('Device unavailable')
          await this.ctx.setSinkId(sink)
          if (outputId > 1) this.outputSelection = 'explicit'
        } catch {
          this.outputSelection = 'requested output unavailable'
          this.diagnosticEvent('outputSelectionFailed')
        }
      }
      this.closeMic()
      this.micSettings = null
      const speakerOnly = async (message = '') => {
        await this.wake()
        this.m._web_sound(this.ctx.sampleRate, 0, this.outMs(), 0)
        const error = this.call('openStreams', 'iiiz', 's', 0, outputId, rate, builtin)
        return error || message
      }
      let channels = 0, inMs = 0
      if (inputId !== 0) {
        const want = { echoCancellation: false, noiseSuppression: false, autoGainControl: false, channelCount: { ideal: 2 }, sampleRate: { ideal: rate } }
        const device = this.inputs?.get(inputId)
        if (!builtin) {
          if (!device) {
            this.diagnosticEvent('inputSelectionFailed')
            return await speakerOnly('The selected microphone is unavailable. Reconnect it or choose another input.')
          }
          want.deviceId = { exact: device }
        }
        // Without a microphone the song still plays; pressing Record says what to do.
        const stream = await this.mic(want).catch((e) => { if (['NotAllowedError', 'NotFoundError'].includes(e?.name)) return null; throw e })
        if (!stream && !builtin) {
          this.diagnosticEvent('inputSelectionFailed')
          return await speakerOnly('Could not open the selected microphone. Check permissions and reconnect it.')
        }
        if (!stream) return await speakerOnly()
        this.stream = stream
        const track = stream.getAudioTracks()[0]
        if (!track) {
          this.diagnosticEvent('inputSelectionFailed')
          this.closeMic()
          return await speakerOnly('The selected microphone did not provide an audio track.')
        }
        const set = track.getSettings?.() ?? {}
        channels = Math.min(2, Math.max(1, set.channelCount ?? 1))
        const number = value => Number.isFinite(value) ? value : null
        const flag = value => typeof value === 'boolean' ? value : null
        this.micSettings = {
          requestedRateHz: rate, requestedChannels: 2,
          trackRateHz: number(set.sampleRate), trackSampleBits: number(set.sampleSize),
          trackChannels: number(set.channelCount),
          selectedTrackMatched: want.deviceId && typeof set.deviceId === 'string' ? set.deviceId === device : null,
          echoCancellation: flag(set.echoCancellation), noiseSuppression: flag(set.noiseSuppression),
          autoGainControl: flag(set.autoGainControl),
        }
        inMs = (set.latency > 0 ? set.latency : 0.01) * 1000
        this.micGone = false
        // The microphone is taken away: for a call, by another app, or because it was unplugged. What
        // was sung up to then is kept, so the studio hears of it before the sound is opened anew.
        track.addEventListener('ended', () => { if (this.stream !== stream) return; this.diagnosticEvent('inputEnded'); this.micGone = true; this.onMicTaken?.(); this.m._web_sound_lost() })
        // It can also only go dead, and come back. A short blink is nobody's business.
        track.addEventListener('mute', () => setTimeout(() => { if (this.stream === stream && track.muted) { this.diagnosticEvent('inputMuted'); this.micGone = true; this.onMicTaken?.() } }, 250))
        track.addEventListener('unmute', () => { if (this.stream === stream) { this.diagnosticEvent('inputUnmuted'); this.micGone = false } })
        this.lookAgain?.()  // names are only told once the microphone is allowed
        this.source = this.ctx.createMediaStreamSource(stream)
        this.source.connect(this.node)
      }
      await this.wake()
      this.m._web_sound(this.ctx.sampleRate, channels, this.outMs(), inMs)
      const error = this.call('openStreams', 'iiiz', 's', inputId, outputId, rate, builtin)
      if (error) this.closeMic()
      return error
    } catch (e) {
      this.diagnosticEvent('streamOpenFailed')
      this.call('closeStreams', '', 'v')
      this.closeMic()
      return String(e?.message ?? e)
    }
  }
  /** Asks for the microphone; the stream is used by the next openStreams. */
  async mic(want) {
    const audioSession = globalThis.navigator?.audioSession
    if (audioSession) try { audioSession.type = 'play-and-record' } catch { /* older Safari */ }
    return navigator.mediaDevices.getUserMedia({ audio: want })
  }
  outMs() { return Math.max(0.1, ((this.ctx.outputLatency || 0) + (this.ctx.baseLatency || 0)) * 1000) }
  async openContext(rate) {
    if (this.ctx && this.ctx.state !== 'closed') return
    const Ctx = globalThis.AudioContext ?? globalThis.webkitAudioContext
    this.ctx = new Ctx({ sampleRate: rate, latencyHint: 'interactive' })
    await this.ctx.audioWorklet.addModule(this.base + 'worklet.js')
    const m = this.m
    this.node = new AudioWorkletNode(this.ctx, 'deivox', {
      numberOfInputs: 1, numberOfOutputs: 1, outputChannelCount: [2], channelCount: 2, channelCountMode: 'max', channelInterpretation: 'discrete',
      processorOptions: { bytes: this.wasm, memory: m.wasmMemory, self: m._web_worklet_self(), stack: m._web_worklet_stack(), stackSize: m._web_worklet_stack_size(), buffers: m._web_worklet_buffers() },
    })
    this.node.onprocessorerror = () => { this.diagnosticEvent('processorError'); this.broken = true; console.error('the sound stopped'); this.onStopped?.('The sound thread ended') }
    this.node.port.onmessage = (e) => { this.said = e.data }
    this.node.connect(this.ctx.destination)
    // A call, or another app, takes the sound away: iPhones say so.
    this.ctx.addEventListener('statechange', () => { if (this.ctx.state === 'interrupted') { this.diagnosticEvent('contextInterrupted'); this.onSoundTaken?.() } })
  }
  /** Browsers hold sound back until a touch, and a call can take it away. */
  async wake() {
    if (this.ctx && this.ctx.state !== 'running' && this.ctx.state !== 'closed') await Promise.race([this.ctx.resume().catch(() => {}), new Promise((r) => setTimeout(r, 1500))])
    if (this.ctx?.state === 'running') this.m._web_sound_latency(this.outMs())
  }
  /** Plays one file by itself, or with no path stops the one that plays. */
  async playFile(path, gain, done) {
    const mine = (this.playing = {}), was = this.player
    this.player = null
    try { was?.stop() } catch { /* it had ended */ }
    if (!path) return
    try {
      await this.wake()
      const sound = await this.ctx.decodeAudioData((await this.store.bytes(path)).buffer)
      if (this.playing !== mine) return
      const from = this.ctx.createBufferSource(), level = this.ctx.createGain()
      from.buffer = sound
      level.gain.value = gain()
      from.connect(level).connect(this.ctx.destination)
      from.onended = () => { if (this.playing === mine) { this.player = null; done() } }
      this.player = from
      from.start()
    } catch (e) { console.error(e); if (this.playing === mine) done() }
  }
  /** Any sound the browser can read, at 48 kHz, in one or two channels. */
  async decode(path) {
    const Ctx = globalThis.OfflineAudioContext ?? globalThis.webkitOfflineAudioContext
    const ctx = new Ctx(2, 1, 48000), b = (await this.store.bytes(path)).buffer
    const s = await new Promise((ok, no) => { ctx.decodeAudioData(b, ok, (e) => no(e ?? new Error('no decoder')))?.catch?.(no) })
    return { rate: s.sampleRate, channels: Array.from({ length: Math.min(2, s.numberOfChannels) }, (_, i) => s.getChannelData(i)) }
  }
  encodeM4a(from, to, bitrate, progress) { return encodeM4a(this.store, from, to, bitrate, progress, async () => (await import(this.base + 'aac.js')).default({ locateFile: (f) => this.base + f })) }

  /** Calls back with the microphones and speakers there are, now and when they change. */
  watchDevices(tell) {
    const look = async () => {
      let all = []
      try { all = await navigator.mediaDevices.enumerateDevices() } catch { /* none to be seen */ }
      if (over) return
      const named = all.filter((d) => d.label && d.deviceId && !['default', 'communications'].includes(d.deviceId))
      const own = /built-?in|internal|iphone|ipad|macbook|imac|camera|webcam|microphone array|realtek|speakerphone|android|bottom|front|back/i, air = /airpods|bluetooth|hands-?free|buds|wireless/i, head = /headset|headphone|earphone|earbud|wired/i
      this.inputs = new Map(); this.outputs = new Map()
      const inputs = [], outputs = []
      for (const d of named.filter((d) => d.kind === 'audioinput')) if (!own.test(d.label) && !air.test(d.label) && !head.test(d.label)) {
        const id = routeId(d)
        this.inputs.set(id, d.deviceId)
        inputs.push({ id, name: plain(d.label) })
      }
      // What the device plays through by itself. A page isn't told which that
      // is; a headset's own microphone gives it away.
      const mics = named.filter((d) => d.kind === 'audioinput').map((d) => d.label)
      const bt = mics.find((l) => air.test(l)), wired = mics.find((l) => head.test(l))
      outputs.push(bt ? { id: 1, name: plain(bt), kind: 'bluetooth' } : wired ? { id: 1, name: 'Headphones', kind: 'wired' } : { id: 1, name: 'Phone speaker', kind: 'speaker' })
      if ('setSinkId' in (globalThis.AudioContext?.prototype ?? {})) for (const d of named.filter((d) => d.kind === 'audiooutput')) {
        const id = routeId(d)
        this.outputs.set(id, d.deviceId)
        outputs.push({ id, name: plain(d.label), kind: 'other' })
      }
      const now = JSON.stringify([inputs, outputs])
      if (now !== was) { was = now; tell(inputs, outputs) }
    }
    const plain = (l) => l.replace(/\s*\([0-9a-f]{4}:[0-9a-f]{4}\)$/i, '')
    const ids = new Map()
    const routeId = d => {
      const key = d.kind + ':' + d.deviceId
      if (!ids.has(key)) ids.set(key, ids.size + 2)
      return ids.get(key)
    }
    let over = false, was = ''
    this.lookAgain = look
    look()
    navigator.mediaDevices?.addEventListener?.('devicechange', look)
    return () => { over = true; navigator.mediaDevices?.removeEventListener?.('devicechange', look) }
  }
  closeMic() {
    this.source?.disconnect()
    this.stream?.getTracks().forEach((t) => t.stop())
    this.source = this.stream = null
  }
  closeStreams() {
    this.call('closeStreams', '', 'v')
    this.closeMic()
    this.ctx?.suspend().catch(() => {})
    const audioSession = globalThis.navigator?.audioSession
    if (audioSession) try { audioSession.type = 'auto' } catch { /* older Safari */ }
  }
}

/** Starts the engine. */
export async function start(base) {
  const [{ default: make }, slow, wasm] = await Promise.all([
    import(base + 'engine.js'),
    fetch(base + 'slow.json').then((r) => r.json()),
    fetch(base + 'engine.wasm').then((r) => r.arrayBuffer()),
  ])
  let memory, most
  // Phones differ in how much one page may ask for.
  for (const pages of [32768, 16384, 8192]) try { memory = new WebAssembly.Memory({ initial: 1024, maximum: pages, shared: true }); most = pages / 16; break } catch { /* less, then */ }
  if (!memory) throw new Error('This browser can\'t run the studio')
  const m = await make({ wasmMemory: memory, wasmBinary: wasm, locateFile: (f) => base + f })
  m.wasmMemory = memory
  const host = new Host(m, slow, { base })
  host.wasm = wasm
  host.most = most
  // Files the song isn't playing are let go past this, and come back from the browser's storage when they are needed.
  m._files_most(Math.min(most * 0.55, (navigator.deviceMemory ?? 4) <= 4 ? 420 : 900) * 1048576)
  setInterval(() => { host.filesHeld = m._files_held() }, 2000)
  await host.store.open()
  addEventListener('pointerdown', () => { if (host.stream || host.node) host.wake() }, { capture: true, passive: true })
  return host
}
