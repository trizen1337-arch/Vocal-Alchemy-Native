import { parentPort, workerData } from 'node:worker_threads'
import vm from 'node:vm'
let Made
globalThis.currentTime = 0
globalThis.AudioWorkletProcessor = class { constructor() { this.port = { postMessage: () => parentPort.postMessage('ready') } } }
globalThis.registerProcessor = (name, C) => { Made = C }
vm.runInThisContext(workerData.worklet)
const p = new Made({ processorOptions: workerData.options })
parentPort.on('message', ({ blocks, input, pace }) => {
  const out = [new Float32Array(blocks * 128), new Float32Array(blocks * 128)]
  const o = [new Float32Array(128), new Float32Array(128)]
  const late = new Int32Array(new SharedArrayBuffer(4))
  const t0 = performance.now()
  for (let b = 0; b < blocks; b++) {
    const mic = input ? input.map((c) => { const x = new Float32Array(128); x.set(c.subarray(b * 128, b * 128 + 128)); return x }) : []
    p.process([mic], [o])
    out[0].set(o[0], b * 128)
    out[1].set(o[1], b * 128)
    globalThis.currentTime += 128 / 48000
    if (pace) Atomics.wait(late, 0, 0, pace)
  }
  parentPort.postMessage({ out, ms: performance.now() - t0 })
})
