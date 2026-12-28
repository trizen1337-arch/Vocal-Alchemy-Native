const test = require('node:test');
const assert = require('node:assert/strict');
const { isWav, packagePath } = require('./effects.cjs');

test('only bounded WAV data is offered to the native host', () => {
  const source = Buffer.alloc(44);
  source.write('RIFF');
  source.write('WAVE', 8);
  assert.equal(isWav(new Uint8Array(source)), true);
  assert.equal(isWav(source.subarray(0, 30)), false);
  assert.equal(isWav('C:/audio.wav'), false);
  assert.equal(isWav(null), false);
  source.write('xxxx', 8);
  assert.equal(isWav(source), false);
});

test('the VST3 package and a standalone plug-in are both accepted', () => {
  assert.equal(packagePath('D:/Effects/Track.vst3'), 'D:/Effects/Track.vst3');
  assert.equal(packagePath('D:/FX/Room.vst3/Contents/x86_64-win/Room.vst3'), 'D:/FX/Room.vst3');
  assert.equal(packagePath('D:/FX/Room.vst3/other/dir/Stage.vst3'), 'D:/FX/Room.vst3/other/dir/Stage.vst3');
});
