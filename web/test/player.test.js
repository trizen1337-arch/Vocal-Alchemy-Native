// The queue and the stations of the player, with a sound that is only made believe.
import test from 'node:test';
import assert from 'node:assert/strict';

const kept = new Map(), asked = [];
class Sound extends EventTarget { currentTime = 0; duration = NaN; src = ''; paused = true; canPlayType() { return 'probably'; } async play() { this.paused = false; queueMicrotask(() => this.dispatchEvent(new Event('playing'))); } pause() { this.paused = true; } }
globalThis.localStorage ??= { getItem: (k) => kept.get(k) ?? null, setItem: (k, v) => kept.set(k, String(v)), removeItem: (k) => kept.delete(k) };
const put = (k, v) => Object.defineProperty(globalThis, k, { configurable: true, writable: true, value: v });
let sound = null;
put('Audio', class extends Sound { constructor() { super(); sound = this; } });
put('document', Object.assign(new EventTarget(), { createElement: () => new Sound(), visibilityState: 'visible', documentElement: { style: {} }, querySelector: () => null, title: '' }));
put('window', globalThis); put('location', new URL('https://deivox.test/')); put('history', { state: null, pushState() {}, replaceState() {}, back() {} });
put('addEventListener', () => {}); put('matchMedia', () => ({ matches: false, addEventListener() {} }));
let answer = () => ({});
put('fetch', async (url) => { asked.push(String(url)); return new Response(JSON.stringify(answer(String(url))), { headers: { 'content-type': 'application/json' } }); });

const { player, shuffled } = await import('../public/js/player.js');
const { session } = await import('../public/js/core.js');
session.me = { id: 'u_me', handle: 'me' };
const song = (id, more = {}) => ({ id, title: `Song ${id}`, artist: { id: `u_${id}`, handle: `h${id}`, name: id }, durationMs: 180_000, audio: `/a/${id}`, ...more });
const list = ['a', 'b', 'c', 'd', 'e'].map((x) => song(x)), ids = () => player.queue.map((t) => t.id).join('');
const settle = () => new Promise((r) => setTimeout(r, 5));
const over = async () => { sound.dispatchEvent(new Event('ended')); await settle(); };
const fresh = async () => { player.stop(); player.setShuffle(false); player.setRepeat('off'); player.setGoOn(false); asked.length = 0; await settle(); };

test('mixing keeps every song once, in any order', () => {
  const firsts = {}; for (let i = 0; i < 4000; i++) { const m = shuffled([1, 2, 3, 4]); assert.deepEqual([...m].sort(), [1, 2, 3, 4]); firsts[m[0]] = (firsts[m[0]] || 0) + 1; }
  for (const n of Object.values(firsts)) assert.ok(n > 850 && n < 1150, `${n} of 4000`);
});
test('a list plays through and stops, and a verse never leads to more', async () => {
  await fresh();
  player.song(list[3], list); await settle(); assert.equal(player.current, 'd'); assert.ok(player.playing);
  await over(); assert.equal(player.current, 'e'); assert.equal(player.hasNext, false);
  await over(); assert.equal(player.current, 'e'); assert.equal(player.playing, false); assert.equal(asked.filter((u) => u.includes('station')).length, 0);
  player.stop(); player.setGoOn(true); player.song(list[4], [list[4]], { end: true }); await settle(); assert.equal(player.hasNext, false); await over();
  assert.equal(asked.filter((u) => u.includes('station')).length, 0);
});
test('shuffle mixes what comes, and off it is the list as it was', async () => {
  await fresh();
  player.song(list[1], list); player.setShuffle(true);
  assert.equal(ids()[0], 'b'); assert.equal([...ids()].sort().join(''), 'abcde');
  player.drop('d'); player.add(song('z')); player.setShuffle(false);
  assert.equal(ids(), 'abcez'); assert.equal(player.next.map((t) => t.id).join(''), 'cez');
});
test('repeat goes round the list, or stays on the song', async () => {
  await fresh();
  player.song(list[1], list.slice(0, 2)); await settle(); player.setRepeat(); assert.equal(player.repeat, 'all');
  await over(); assert.equal(player.current, 'a');
  player.setRepeat(); assert.equal(player.repeat, 'one'); sound.currentTime = 180; await over(); assert.equal(player.current, 'a'); assert.equal(sound.currentTime, 0);
  player.skip(1); await settle(); assert.equal(player.current, 'b', 'skipped by hand it does go on');
  player.setRepeat(); assert.equal(player.repeat, 'off');
});
test('the queue can be added to, moved, emptied and jumped in', async () => {
  await fresh();
  player.song(list[0], list); await settle();
  player.add(list[4], true); assert.equal(ids(), 'aebcd', 'one that is there already moves');
  player.move('d', -1); assert.equal(ids(), 'aebdc'); player.move('d', -999); assert.equal(ids(), 'adebc'); player.move('a', 2); assert.equal(ids(), 'adebc', 'what is on stays');
  player.jump('b'); await settle(); assert.equal(player.current, 'b'); player.drop('b'); assert.equal(ids(), 'adebc');
  player.clearNext(); assert.equal(ids(), 'adeb'); assert.equal(player.next.length, 0);
});
test('a station asks for more in time, and says what was on and what was skipped', async () => {
  await fresh();
  let n = 0; answer = (u) => (u.includes('station') ? { station: { key: 'mood:dark', name: 'Dark', by: 'computed' }, line: Array.from({ length: 5 }, () => song(`s${n++}`)), why: { [`s${n - 1}`]: { kind: 'fit', text: 'Dark' } } } : {});
  await player.tuneTo('mood:dark'); await settle(); assert.equal(player.station.name, 'Dark'); assert.equal(player.current, 's0'); assert.equal(player.hasNext, true);
  assert.equal(player.skip(1), true); await settle(); player.skip(1); await settle();
  const more = asked.filter((u) => u.includes('&not=')).at(-1); assert.ok(more, 'asked ahead'); assert.match(more, /not=s0,s1/); assert.match(more, /skip=s0/);
  assert.ok(player.queue.length > 5); assert.equal(new Set(player.queue.map((t) => t.id)).size, player.queue.length);
  for (let i = 0; i < 80; i++) { player.skip(1); await settle(); } // Skips never run out, and the list doesn't grow without end.
  assert.ok(player.playing); assert.ok(player.queue.length < 40, `${player.queue.length} kept`); assert.ok(asked.at(-1).length < 900);
  await player.tuneTo('mood:dark'); assert.equal(player.playing, false, 'a second tap is a pause');
});
test('when a list is over, songs like the last one follow if that is wanted', async () => {
  await fresh(); player.setGoOn(true);
  answer = (u) => (u.includes('song%3Aa') || u.includes('song:a') ? { station: { key: 'song:a', name: 'Like Song a', by: 'computed' }, line: [song('a'), song('q')], why: {} } : {});
  player.song(list[0], [list[0]]); await settle(); await over(); await settle();
  assert.equal(player.current, 'q'); assert.equal(player.station.key, 'song:a');
});
test('what was on is there again after a reload, silent until it is tapped, and only for the same person', async () => {
  await fresh(); answer = () => ({});
  player.song(list[2], list); await settle(); sound.currentTime = 42; sound.duration = 180; sound.dispatchEvent(new Event('durationchange')); sound.dispatchEvent(new Event('timeupdate'));
  const was = kept.get('dvx.playing'); assert.ok(was); player.stop(); assert.equal(kept.get('dvx.playing'), undefined, 'closed, it is forgotten');
  kept.set('dvx.playing', was); session.me = { id: 'u_other' }; player.restore(); assert.equal(player.current, null);
  session.me = { id: 'u_me', handle: 'me' }; player.restore(); assert.equal(player.current, 'c'); assert.equal(player.playing, false); assert.equal(player.next.map((t) => t.id).join(''), 'de');
  player.toggle(); await settle(); assert.ok(player.playing); assert.ok(sound.currentTime > 40, `goes on at ${sound.currentTime}`);
});
