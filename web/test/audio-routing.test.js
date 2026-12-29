import assert from 'node:assert/strict';
import test from 'node:test';
import { Host } from '../studio/page/engine-host.js';

test('browser input route IDs survive reordered and unplugged devices', async (t) => {
  const host = Object.create(Host.prototype);
  const a = { kind: 'audioinput', label: 'Samson C01U Pro', deviceId: 'browser-private-a' };
  const b = { kind: 'audioinput', label: 'Other USB mic', deviceId: 'browser-private-b' };
  let devices = [a, b], changed, listed;
  Object.defineProperty(globalThis.navigator, 'mediaDevices', {
    configurable: true,
    value: {
      enumerateDevices: async () => devices,
      addEventListener: (_, listener) => { changed = listener; },
      removeEventListener: () => {},
    },
  });
  t.after(() => { delete globalThis.navigator.mediaDevices; });
  const close = host.watchDevices(inputs => { listed = inputs; });
  t.after(close);
  await new Promise(resolve => setImmediate(resolve));
  const original = new Map(listed.map(input => [input.name, input.id]));
  devices = [b, a];
  await changed();
  assert.equal(host.inputs.get(original.get(a.label)), a.deviceId);
  assert.equal(host.inputs.get(original.get(b.label)), b.deviceId);
  devices = [b];
  await changed();
  assert.equal(host.inputs.has(original.get(a.label)), false);
  assert.equal(host.inputs.get(original.get(b.label)), b.deviceId);
  devices = [a, b];
  await changed();
  assert.equal(host.inputs.get(original.get(a.label)), a.deviceId);
});

test('browser does not capture the default microphone for a missing external input', async () => {
  const host = Object.create(Host.prototype);
  const calls = [];
  host.inputs = new Map();
  host.ctx = { sampleRate: 48000 };
  host.openContext = async () => {};
  host.closeMic = () => {};
  host.wake = async () => {};
  host.m = { _web_sound: () => {} };
  host.outMs = () => 10;
  host.call = (...args) => { calls.push(args); return ''; };
  host.mic = async () => assert.fail('must not request the default microphone');
  const result = await host.openStreams(2, 0, 48000, false);
  assert.match(result, /selected microphone is unavailable/);
  assert.deepEqual(calls, [['openStreams', 'iiiz', 's', 0, 0, 48000, false]]);
});

test('browser diagnostics export an explicit allowlist of negotiated track properties', async () => {
  const host = Object.create(Host.prototype);
  const track = {
    getSettings: () => ({
      deviceId: 'browser-private-a', groupId: 'browser-private-group', sampleRate: 44100,
      channelCount: 1, sampleSize: 24, echoCancellation: false, noiseSuppression: true,
    }),
    addEventListener: () => {},
  };
  host.inputs = new Map([[2, 'browser-private-a']]);
  host.ctx = { sampleRate: 48000, createMediaStreamSource: () => ({ connect: () => {} }) };
  host.openContext = async () => {};
  host.closeMic = () => {};
  host.wake = async () => {};
  host.outMs = () => 10;
  host.m = { _web_sound: () => {} };
  host.call = () => '';
  host.mic = async (constraints) => {
    assert.deepEqual(constraints.deviceId, { exact: 'browser-private-a' });
    assert.equal(constraints.autoGainControl, false);
    return { getAudioTracks: () => [track] };
  };
  assert.equal(await host.openStreams(2, 0, 48000, false), '');
  assert.deepEqual(host.micSettings, {
    requestedRateHz: 48000, requestedChannels: 2, trackRateHz: 44100, trackSampleBits: 24,
    trackChannels: 1, selectedTrackMatched: true, echoCancellation: false, noiseSuppression: true,
    autoGainControl: null,
  });
  assert.doesNotMatch(JSON.stringify(host.micSettings), /browser-private|deviceId|groupId/);
  host.m._Java_org_paw_app_Engine_audioDiagnostics = () => 1;
  host.m._web_free = () => {};
  host.take = () => '{"input":{"requestedRouteMatched":false},"output":{}}';
  const report = JSON.parse(Host.prototype.call.call(host, 'audioDiagnostics', '', 's'));
  assert.equal(report.input.requestedRouteMatched, true);
  assert.equal(report.browser.contextRateHz, 48000);
  assert.equal(report.browser.inputHardwareXrunsAvailable, false);
  assert.doesNotMatch(JSON.stringify(report), /browser-private|deviceId|groupId/);
});
