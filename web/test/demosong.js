// The song the Android app's own pictures show (app/src/test/.../Fixtures.kt),
// put where the studio keeps songs, with sound that draws the same waves.
const SR = 48000, sec = (s) => Math.trunc(s * SR);
const usb = 'usb:M-Track Duo', clip = (id, take, srcStart, length, start, more = {}) => ({ id, take: take && `audio/${take}`, srcStart: sec(srcStart), length: sec(length), start: sec(start), ...more });
const track = (id, name, o = {}) => ({ id, name, gain: 1, pan: 0, mute: false, solo: false, armed: false, inputDevice: 'mic', inputMode: 1, monitor: false, clips: [], effects: [], ...o });
const fx = (plugin, values, o = {}) => ({ plugin: `builtin:${plugin}`, values, bypass: false, mix: 1, ...o });
const [g1, g2, vox, drums, spare] = ['take_20260805-141210_t1.wav', 'take_20260805-141830_t1.wav', 'take_20260805-142605_t2.wav', 'take_20260805-143120_t3.wav', 'take_20260805-143950_t2.wav'];
export const takes = { [g1]: 9, [g2]: 12, [vox]: 14, [drums]: 21, [spare]: 6 };
export const song = {
  version: 2, name: 'Demo Song', sampleRate: SR,
  tracks: [
    track(1, 'Guitar', { armed: true, monitor: true, inputDevice: usb, gain: 0.9, pan: -0.25, clips: [clip(1, g1, 0, 8, 0, { fadeIn: sec(0.15) }), clip(2, g2, 1, 10, 10, { fadeOut: sec(1.2) })], effects: [fx('paw_comp', [-18, 4, 10, 120, 3]), fx('paw_eq3', [1.5, -2, 800, 3], { mix: 0.8 })] }),
    track(2, 'Vox', { inputDevice: usb, inputMode: 2, gain: 1.1, clips: [clip(3, vox, 0.5, 12, 4, { fadeIn: sec(0.3), fadeOut: sec(0.8) })], effects: [fx('paw_reverb', [60, 40, 20, 30], { mix: 0.35 }), fx('paw_delay', [250, 30, 20], { bypass: true })] }),
    track(3, 'Drums', { mute: true, inputDevice: 'usb:', inputMode: 3, gain: 0.75, pan: 0.1, clips: [clip(4, drums, 0, 20, 0)] }),
    track(4, 'Bass'),
    track(5, 'Beats 1', { kind: 1, inputDevice: '', inputMode: 0, samples: [[1, 'Kick', 0, 0.4, 1], [2, 'Snare', 1, 0.3, 1], [3, 'Hat', 2, 0.1, 0.7]].map(([id, name, a, l, gain]) => ({ id, name, take: `audio/${drums}`, srcStart: sec(a), length: sec(l), gain })), clips: [clip(5, '', 0, 7.5, 2, { pattern: 1 })] }),
  ],
  master: track(-1, 'Master', { inputMode: 0, gain: 0.95, effects: [fx('paw_limiter', [-1, -0.3, 50])] }),
  nextTrackId: 6, nextClipId: 6,
  patterns: [{ id: 1, name: 'Groove', track: 5, beats: 7, unit: 8, grouping: [2, 2, 3], bars: 1, stepsPerBeat: 2, hits: [...[0, 4, 8].map((t) => [1, t * 240]), ...[2, 6, 10, 12].map((t) => [2, t * 240]), ...[0, 1, 2, 3, 4, 5, 6].map((t) => [3, t * 480])].map(([sample, tick]) => ({ sample, tick, velocity: 1 })) }],
  nextPatternId: 2, nextSampleId: 4, tempoBpm: 112, beatsPerBar: 4, beatUnit: 4, loopStart: sec(4), loopEnd: sec(12), loopEnabled: true, clickEnabled: false, countInBars: 0, micBoostDb: 0, lyrics: 'First line of the verse\nand the second after it\n\nthen the hook', takeOrigins: {},
};
/** Runs in the page, before the studio has started. */
/** [rests] are the seconds of a take where nothing is heard: { name: [[from, to]] }. */
export const seed = async ({ song, takes, rests = {} }) => {
  const d = await new Promise((ok) => { const r = indexedDB.open('deivox-studio', 1); r.onupgradeneeded = () => { r.result.createObjectStore('names', { keyPath: 'id' }); r.result.createObjectStore('bytes'); }; r.onsuccess = () => ok(r.result); });
  const t = d.transaction(['names', 'bytes'], 'readwrite'), dir = `/Documents/VocalAlchemyAlpha/${song.name}`;
  let id = 100;
  const put = (path, bytes) => { id++; t.objectStore('names').put({ id, dir: !bytes, size: bytes?.length || 0, time: 1786043160000, path }); for (let c = 0; bytes && c * 262144 < bytes.length; c++) { const b = new Uint8Array(262144); b.set(bytes.subarray(c * 262144, (c + 1) * 262144)); t.objectStore('bytes').put(b.buffer, [id, c]); } };
  put('/Documents'); put('/Documents/VocalAlchemyAlpha'); put(dir); put(`${dir}/audio`); put(`${dir}/project.json`, new TextEncoder().encode(JSON.stringify(song)));
  const hash = (s) => { let h = 0; for (const c of s) h = (Math.imul(h, 31) + c.charCodeAt(0)) | 0; return ((h % 1000) + 1000) % 1000; };
  for (const [name, seconds] of Object.entries(takes)) {
    const n = seconds * 48000, w = new Uint8Array(44 + n * 4), v = new DataView(w.buffer), s = (o, x) => [...x].forEach((c, i) => { w[o + i] = c.charCodeAt(0); });
    s(0, 'RIFF'); v.setUint32(4, w.length - 8, true); s(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, 2, true); v.setUint32(24, 48000, true); v.setUint32(28, 192000, true); v.setUint16(32, 4, true); v.setUint16(34, 16, true); s(36, 'data'); v.setUint32(40, n * 4, true);
    const seed = hash(name) / 10, quiet = rests[name] || [];
    for (let i = 0; i < n; i++) {
      const at = Math.floor(i / 64), beat = Math.sin(at * 0.35 + seed * 2) > 0.75 ? 1 : 0.55;
      const amp = Math.min(1, Math.max(0.04, Math.abs(0.55 + 0.45 * Math.sin(at * 0.011 + seed)) * beat + 0.15 * Math.sin(at * 0.13 + seed * 3)));
      const x = quiet.some(([a, b]) => i >= a * 48000 && i < b * 48000) ? 0 : Math.round(Math.sin(i * 0.12) * amp * 0.94 * 32767); v.setInt16(44 + i * 4, x, true); v.setInt16(46 + i * 4, x, true);
    }
    put(`${dir}/audio/${name}`, w);
  }
  await new Promise((ok) => { t.oncomplete = ok; }); d.close();
};
