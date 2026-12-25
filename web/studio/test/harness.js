// Runs the engine for browsers in Node: the same program, the page's own code
// around it, a sound thread that the test drives, and storage in a Map.
import { createRequire } from 'node:module'
import { readFileSync } from 'node:fs'
import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { Worker } from 'node:worker_threads'
import { Host } from '../page/engine-host.js'

export const root = fileURLToPath(new URL('..', import.meta.url))
const require = createRequire(import.meta.url)

export class Memory {
  constructor() { this.n = new Map(); this.b = new Map(); this.full = false }
  async open() {}
  async names() { return [...this.n.values()] }
  async chunk(id, c) { return this.b.get(id + ':' + c) }
  async write({ gone, names, chunks }) {
    if (this.full) throw new Error('QuotaExceededError')
    for (const id of gone) { this.n.delete(id); for (const k of [...this.b.keys()]) if (k.startsWith(id + ':')) this.b.delete(k) }
    for (const x of names) this.n.set(x.id, x)
    for (const [id, c, b] of chunks) this.b.set(id + ':' + c, b)
  }
}

export async function engine(db = new Memory()) {
  const make = require(join(root, 'build/test/engine.js'))
  const wasm = readFileSync(join(root, 'build/test/engine.wasm'))
  const memory = new WebAssembly.Memory({ initial: 1024, maximum: 32768, shared: true })
  const m = await make({ wasmMemory: memory, wasmBinary: wasm })
  m.wasmMemory = memory
  const site = join(root, 'build/site')
  const host = new Host(m, JSON.parse(readFileSync(join(site, 'slow.json'))), { store: db, fetchBytes: (p) => readFile(join(site, p)).then((b) => b.buffer.slice(b.byteOffset, b.byteOffset + b.byteLength)) })
  host.wasm = wasm
  await host.store.open()
  host.end = () => { clearInterval(host.store.timer); clearInterval(host.looking); m.PThread.terminateAllThreads() }
  return host
}

/** The browser's sound thread. run(blocks, input) gives back what was played. */
export async function soundThread(host) {
  const m = host.m
  const w = new Worker(new URL('./sound-thread.js', import.meta.url), { workerData: {
    worklet: readFileSync(join(root, 'page/worklet.js'), 'utf8'),
    options: { bytes: new Uint8Array(host.wasm).slice().buffer, memory: m.wasmMemory, self: m._web_worklet_self(), stack: m._web_worklet_stack(), stackSize: m._web_worklet_stack_size(), buffers: m._web_worklet_buffers() },
  } })
  const next = () => new Promise((ok, no) => { w.once('message', ok); w.once('error', no) })
  await next()
  return {
    run(blocks, input = null, pace = 0) { w.postMessage({ blocks, input, pace }); return next() },
    end: () => w.terminate(),
  }
}

/** A 48 kHz WAV of floats. */
export function wav(channels, rate = 48000) {
  const n = channels[0].length, c = channels.length
  const b = Buffer.alloc(44 + n * c * 4)
  b.write('RIFF', 0); b.writeUInt32LE(36 + n * c * 4, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16)
  b.writeUInt16LE(3, 20); b.writeUInt16LE(c, 22); b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * c * 4, 28); b.writeUInt16LE(c * 4, 32); b.writeUInt16LE(32, 34)
  b.write('data', 36); b.writeUInt32LE(n * c * 4, 40)
  for (let i = 0; i < n; i++) for (let k = 0; k < c; k++) b.writeFloatLE(channels[k][i], 44 + (i * c + k) * 4)
  return new Uint8Array(b)
}
export function put(host, path, bytes) {
  const s = host.store
  for (let at = path.indexOf('/', 1); at > 0; at = path.indexOf('/', at + 1)) s.mkdir(path.slice(0, at))
  if (!s.empty(path) || s.write(path, 0, bytes, 0, bytes.length) !== bytes.length) throw new Error('could not write ' + path)
}
