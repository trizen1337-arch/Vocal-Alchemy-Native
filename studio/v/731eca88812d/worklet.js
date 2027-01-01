// The engine's audio callback, on the browser's own sound thread: the same
// program on the same memory as the page's, called for every 128 frames.
class Deivox extends AudioWorkletProcessor {
  constructor({ processorOptions: o }) {
    super()
    this.memory = o.memory
    this.at = o.buffers
    const module = new WebAssembly.Module(o.bytes)
    const imports = {}
    const now = () => currentTime * 1000
    const real = {
      memory: o.memory,
      emscripten_get_now: now,
      emscripten_date_now: () => Date.now(),
      emscripten_memcpy_big: (to, from, n) => { const b = new Uint8Array(o.memory.buffer); b.copyWithin(to, from, from + n) },
      emscripten_check_blocking_allowed: () => {},
      _emscripten_notify_thread_queue: () => {},
    }
    for (const i of WebAssembly.Module.imports(module)) (imports[i.module] ??= {})[i.name] = real[i.name] ?? (() => { throw new Error('not on the sound thread: ' + i.name) })
    const x = this.x = new WebAssembly.Instance(module, imports).exports
    // A thread of its own to the engine: who it is, its stack, its variables.
    x._emscripten_thread_init(o.self, 0, 0, 0)
    x.emscripten_stack_set_limits(o.stack, o.stack - o.stackSize)
    x.stackRestore(o.stack)
    x.emscripten_tls_init()
    this.views()
    this.port.postMessage('ready')
  }
  views() {
    this.buffer = this.memory.buffer
    const f = (i) => new Float32Array(this.buffer, this.at + i * 512, 128)
    this.in = [f(0), f(1)]
    this.out = [f(2), f(3)]
  }
  process([mic], [speaker]) {
    if (this.buffer !== this.memory.buffer) this.views()  // the memory grew
    const n = Math.min(2, mic?.length ?? 0)
    for (let c = 0; c < n; c++) this.in[c].set(mic[c])
    this.x.web_audio_process(n)
    for (let c = 0; c < speaker.length; c++) speaker[c].set(this.out[Math.min(1, c)])
    return true
  }
}
registerProcessor('deivox', Deivox)
