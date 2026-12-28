const test = require('node:test');
const assert = require('node:assert/strict');
const { frame } = require('./inserts.cjs');
test('stereo stream preserves headers and signed samples', () => {
  const data = new Float32Array([.125, -.25, 0, 0]);
  const raw = frame(2, 134, 2, 1, new Uint8Array(data.buffer));
  assert.deepEqual([0, 4, 8, 12].map(offset => raw.readUInt32LE(offset)), [2, 134, 2, 1]);
  assert.equal(raw.readFloatLE(16), .125);
  assert.equal(raw.readFloatLE(20), -.25);
});
test('project reopen, bypass, export and failure recovery', async () => {
  const { installInserts } = await import('../web/public/js/studio/inserts.js');
  const page = {}, memory = new ArrayBuffer(65536);
  const calls = [], sent = [], warnings = [];
  let receive, job = 4096, live = true;
  const m = {
    _vst_attach(...args) { calls.push(args); return 1; },
    _vst_misses: () => 0, _vst_packet: () => 128,
    _vst_pull() { const pending = live; live = false; return pending; },
    _vst_push(n) { calls.push(['reply', n]); },
    _vst_job() { const address = job; job = 0; return address; },
    _vst_done(...args) { calls.push(['finish', ...args]); },
    _vst_toggle(...args) { calls.push(['mode', ...args]); }
  };
  const bridge = {
    listen(fn) { receive = fn; },
    send(msg) { sent.push(msg); },
    control: async (action, key) => action === 'song' ? (key ? { keys: [2] } : null) : 'bypass'
  };
  installInserts(page, { memory, m }, bridge, text => warnings.push(text));
  const effect = { id: 'a', track: 2, latency: 1, name: 'Probe' };
  new Uint32Array(memory, 4096, 4).set([19, 0, 2, 1]);
  try {
    await page.vstSong('a', 48000);
    assert.equal(page.vstLabel(2), 'VST3 · Load');
    receive(effect);
    assert.equal(page.vstLabel(2), 'Probe');
    await new Promise(r => setTimeout(r, 25));
    assert.deepEqual(sent.map(r => [r.op, r.index, r.data.byteLength]), [[1, 0, 1024], [2, 19, 16]]);
    receive({ ...sent[0], id: 'previous' });
    receive(sent[0]);
    receive(sent[1]);
    await page.vstOpen(2);
    assert.equal(page.vstLabel(2), 'Off · Probe');
    assert.deepEqual(calls, [[0, 2, 48000, 1], ['reply', 0], ['finish', 19, 1], ['mode', 0, 1]]);
    receive({ ...effect, error: 'failed' });
    assert.equal(page.vstLabel(2), 'VST3 · Load');
    assert.equal(warnings.at(-1), 'failed');
  } finally { await page.vstSong(null, 0); }
  assert.equal(page.vstLabel(2), '+ VST3');
});
