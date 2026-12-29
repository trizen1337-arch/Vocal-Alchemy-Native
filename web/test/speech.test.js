// Simulated Web Speech API events, no recordings or network requests.
import test from 'node:test';
import assert from 'node:assert/strict';

let current;
class Fake {
  constructor() { current = this; }
  start() {}
  stop() { this.onend(); }
  abort() { this.onend(); }
}
globalThis.webkitSpeechRecognition = Fake;
const { ears } = await import('../public/js/ears.js');
const row = (isFinal, ...words) => Object.assign(words.map(transcript => ({ transcript })), { isFinal });
function begin(service = ears) {
  const events = [];
  service.listen(s => events.push(['draft', s]), s => events.push(['final', s]), s => events.push(['error', s]));
  return events;
}

test('regional setting, multiple segments, pauses and alternatives', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  ears.language = 'en-IN';
  const events = begin();
  assert.equal(current.lang, 'en-IN');
  assert.equal(current.maxAlternatives, 4);
  const first = row(true, 'could you');
  current.onresult({ results: [first] });
  t.mock.timers.tick(1500);
  current.onspeechstart();
  t.mock.timers.tick(900);
  assert.equal(events.length, 1);
  current.onresult({ results: [first, row(false, 'please')] });
  current.onresult({ results: [first, row(true, 'open my feet?', 'open my feed?', 'open my feed?')] });
  t.mock.timers.tick(1801);
  assert.deepEqual(events.at(-1), ['final', 'could you open my feet?']);
  assert.deepEqual(ears.alternatives, ['could you open my feed?']);
});
test('interim fragments and noise never become final', () => {
  for (const error of ['no-speech', 'aborted', 'audio-capture', 'not-allowed', 'network', 'language-not-supported']) {
    const events = begin();
    current.onresult({ results: [row(false, 'delete')] });
    current.onerror({ error });
    current.onend();
    assert.deepEqual(events.map(e => e[0]), ['draft', 'error']);
  }
  const events = begin();
  current.onresult({ results: [row(true, 'record'), row(false, 'wait')] });
  ears.enough();
  assert.equal(events.at(-1)[0], 'error');
});
test('fast retry ignores late results and avoids double completion', () => {
  const old = begin(), stale = current;
  const events = begin();
  stale.onresult({ results: [row(true, 'stop')] });
  stale.onend();
  assert.deepEqual(old, []);
  current.onresult({ results: [row(true, 'play')] });
  ears.enough();
  current.onend();
  assert.deepEqual(events, [['draft', 'play'], ['final', 'play']]);
});
test('unavailable recognizer and startup failure leave typing available', async () => {
  delete globalThis.webkitSpeechRecognition;
  const unsupported = (await import('../public/js/ears.js?unsupported')).ears;
  assert.equal(unsupported.here, false);
  assert.match(begin(unsupported)[0][1], /type/i);
  globalThis.SpeechRecognition = class { constructor() { throw Error(); } };
  const unavailable = (await import('../public/js/ears.js?unavailable')).ears;
  assert.match(begin(unavailable)[0][1], /type/i);
});
test('a stalled provider releases the session and reports one failure', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const events = begin();
  current.stop = () => {};
  t.mock.timers.tick(30000);
  t.mock.timers.tick(4001);
  assert.deepEqual(events.map(e => e[0]), ['error']);
  current.onend();
  assert.equal(events.length, 1);
});
test('installed iPhone fallback and rapid regional selection', async () => {
  Object.defineProperty(globalThis.navigator, 'standalone', { configurable: true, value: true });
  try {
    assert.equal((await import('../public/js/ears.js?installed')).ears.here, false);
  } finally { delete globalThis.navigator.standalone; }
  ears.language = 'en-GB';
  begin();
  ears.language = 'en-AU';
  assert.equal(current.lang, 'en-GB');
  ears.stop();
  ears.language = 'en-AU';
  begin();
  assert.equal(current.lang, 'en-AU');
  ears.stop();
});
