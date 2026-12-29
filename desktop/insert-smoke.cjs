// CI only, independent of any local plug-in installation.
const path = require('node:path');
const assert = require('node:assert/strict');
async function exercise(instrument = false) {
  const { room, page } = await import('/js/studio/room.js');
  const h = room.host, m = h.m;
  const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
  const name = instrument ? 'KeysProbe' : 'Probe';
  if (instrument) page.midiSequence(1, [256, 47000], [60, 60], [64, 0]);
  for (let i = 0; i < 200 && page.vstLabel(1) !== name; ++i) await wait(50);
  if (page.vstLabel(1) !== name) throw Error('Probe failed to attach');
  const file = '/cache/input.wav', n = 48000;
  const b = new Uint8Array(44 + n * 8), v = new DataView(b.buffer);
  const tag = (at, s) => b.set(new TextEncoder().encode(s), at);
  tag(0, 'RIFF'); tag(8, 'WAVEfmt '); tag(36, 'data');
  for (const [i, x] of [[4, b.length - 8], [16, 16], [24, n], [28, n * 8], [40, n * 8]]) v.setUint32(i, x, true);
  for (const [i, x] of [[20, 3], [22, 2], [32, 8], [34, 32]]) v.setUint16(i, x, true);
  for (let i = 44; i < b.length; i += 8) {
    v.setFloat32(i, 0.25, true);
    v.setFloat32(i + 4, -0.5, true);
  }
  h.store.empty(file);
  h.store.write(file, 0, b, 0, b.length);
  h.call('mixdownBegin', '', 'v');
  for (const master of [false, true]) {
    const arr = x => master ? [] : [x];
    h.call('mixdownAddTrack', 'izffzzLJJJJJFLAZFsiI', 'v', master ? -1 : 1, master, 1, 0, false, false,
      arr(file), arr(0), arr(n), arr(0), arr(0), arr(0), arr(1), [], [], [], [], 'a', 0, []);
  }
  const error = await h.callSlow('mixdownRun', 'isij', 's', n, '/cache/output.wav', 32, n);
  if (error) throw Error(error);
  const out = await h.store.bytes('/cache/output.wav');
  const floats = new Float32Array(out.slice(-n * 8).buffer);
  const left = floats[20000], right = floats[20001];
  if (instrument ? (Math.abs(left - 64/127) > .002 || right !== -left || floats[100] || floats[94400]) :
      (Math.abs(left - 0.125) > 1e-5 || Math.abs(right + 0.25) > 1e-5))
    throw Error('Incorrect VST3 render ' + [left, right]);
  // Drive the same 128-frame callback as AudioWorklet without requiring an
  // audio device on the CI machine. Pause between bursts for native IPC.
  m._web_sound(n, 0, 10, 0);
  const opened = h.call('openStreams', 'iiiz', 's', 0, 1, n, true);
  if (opened) throw Error(opened);
  h.call('openSong', 'j', 'v', instrument ? 8 : 7);
  h.call('syncClips', 'jiLJJJJJF', 'v', instrument ? 8 : 7, 1, [file], [0], [n], [0], [0], [0], [1]);
  h.call('setTrackParams', 'jiffzzziz', 'v', instrument ? 8 : 7, 1, 1, 0, false, false, false, 0, false);
  h.call('transportPlayPause', '', 'i');
  const offset = m._web_worklet_buffers() + 1024;
  for (const bypass of [0, 1, 0]) {
    m._vst_toggle(0, bypass);
    let matched = 0;
    const observed = { silence: 0, dry: 0, wet: 0, other: 0 }, runs = [];
    for (let i = 0; i < 96; i++) {
      m._web_audio_process(0);
      const out = new Float32Array(h.memory, offset, 256);
      const expected = bypass ? 0.25 : instrument ? 64/127 : 0.125;
      const matches = (left, right) => Math.abs(out[90] - left) < 0.001 && Math.abs(out[218] - right) < 0.001;
      if (matches(expected, -(instrument && !bypass ? 1 : 2) * expected)) ++matched;
      const kind = matches(0, 0) ? 'silence' : matches(0.25, -0.5) ? 'dry'
        : matches(instrument ? 64/127 : 0.125, instrument ? -64/127 : -0.25) ? 'wet' : 'other';
      ++observed[kind];
      if (runs.at(-1)?.kind === kind) ++runs.at(-1).count;
      else runs.push({ block: i, kind, count: 1, left: out[90], right: out[218] });
      if (i % 3 === 2) await wait(9);
    }
    if (matched < 32) throw Error('VST3 playback mismatch ' + JSON.stringify({
      name, bypass, matched, observed, runs: runs.slice(0, 24),
    }));
  }
  h.call('transportStopAll', '', 'v');
  h.call('closeStreams', '', 'v');
  return true;
}
module.exports = async (wc, test) => {
  await wc.executeJavaScript("import('/js/studio/room.js').then(({page}) => page.vstSong('CI mixer test', 48000))");
  test(path.resolve('vst3/build/Probe_artefacts/Release/VST3/Probe.vst3'));
  assert.equal(await wc.executeJavaScript('(' + exercise.toString() + ')()'), true);
  await wc.executeJavaScript("import('/js/studio/room.js').then(({page}) => page.vstSong('CI instrument test', 48000))");
  test(path.resolve('vst3/build/KeysProbe_artefacts/Release/VST3/KeysProbe.vst3'), true);
  assert.equal(await wc.executeJavaScript('(' + exercise.toString() + ')(true)'), true);
  console.log('Studio MIDI to native instrument, bypass and export passed');
  console.log('Studio to native VST3 and back through the mixer passed');
};
