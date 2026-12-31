// The station cards' pictures: the app and the website draw the same ones, and a station without its own gets the plain one.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { artOf } from '../public/js/stationArt.js';

const read = (p) => readFile(new URL(p, import.meta.url), 'utf8');
const list = (t, q) => [...t.matchAll(new RegExp(`${q}([^${q}]*)${q}`, 'g'))].map((m) => m[1]).join('|').toLowerCase();

test('the app has the same drawings as the website', async () => {
  const kt = (await read('../../app/src/main/kotlin/org/paw/app/social/StationArt.kt')).split('\n').filter((l) => l.startsWith('    StationArt(listOf('));
  const js = (await read('../public/js/stationArt.js')).split('\n').filter((l) => l.startsWith('  { keys: ['));
  assert.equal(kt.length, 13); assert.equal(js.length, 13);
  js.forEach((l, i) => {
    const color = /color: '#?(\w*)'/.exec(l)[1].toLowerCase(), move = /move: '(\w+)'/.exec(l)[1];
    assert.equal(/Color\(0xff(\w+)\)/i.exec(kt[i])?.[1].toLowerCase() ?? '', color);
    assert.ok(kt[i].includes(`ArtMove.${move},`));
    assert.equal(list(kt[i], '"'), list(l.replace(/color: '[^']*', move: '[^']*', /, ''), "'"));
  });
});
test('which card gets which', () => {
  assert.equal(artOf('energy:calm').color, '#7a4a38');
  assert.equal(artOf('sound:hip hop').move, 'turn');
  assert.deepEqual([artOf('sound:zydeco').color, artOf('mood:dreamy').move], ['', 'drift']);
  for (const k of ['moment:driving', 'voice:sung', 'list:p_1', 'you']) assert.equal(artOf(k), null);
});
