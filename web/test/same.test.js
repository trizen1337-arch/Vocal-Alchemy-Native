// Where the website and the app have to come to the same answer.
import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { passwordKey } from '../public/js/password.js';
import { oggPackets, packetFrames, oggToCaf } from '../public/js/caf.js';
import { pageSum, endAt, feeder, previewStart, shapeOf } from '../public/js/encode.js';

const kotlin = (f) => readFile(new URL(`../../app/src/main/kotlin/org/paw/app/${f}`, import.meta.url), 'utf8');

test('the same password makes the same key as in the app', async () => {
  assert.equal(await passwordKey('@SotS ', 'three words here'), 'Dhzc7xmfvWRGDffug6hR-zizNWKLHS8q7-Kwrgisc4I');
});
test('songs go up at the same quality, with the same preview', async () => {
  const k = await kotlin('social/OpusExport.kt'), w = await readFile(new URL('../public/js/encode.js', import.meta.url), 'utf8');
  assert.match(k, /SONG_BITRATE = 128_000/); assert.match(w, /SONG_BITRATE = 128_000/); assert.match(k, /PREVIEW_BITRATE = 96_000/); assert.match(w, /PREVIEW_BITRATE = 96_000/); assert.match(k, /BARS = 120/); assert.match(w, /BARS = 120/);
  assert.equal(previewStart(48000 * 20), 0); assert.equal(previewStart(48000 * 200), 48000 * 60); assert.equal(previewStart(48000 * 35), 48000 * 5);
});
test('a song has the same shape', () => {
  const n = 48000 * 12, l = new Float32Array(n).map((_, i) => (i < n / 2 ? 0.25 : 0.5)), s = shapeOf(l, n);
  assert.equal(s, 'i'.repeat(60) + 'z'.repeat(60)); assert.equal(shapeOf(l, 40), '');
});
test('the encoder gets the song where it starts, and all of it', () => {
  const n = 100_000, l = new Float32Array(n).fill(0.5), f = feeder(l, l, 0, n); let sum = 0;
  for (let at = 0; at < f.all; at += 4800) { const [a] = f.take(at, 4800); assert.equal(a.length, 4800); for (const x of a) sum += x; }
  assert.equal(sum, n / 2); assert.equal(f.take(0, 4800)[0].findIndex((x) => x > 0), 3840 - 336);
});
test('pages end where the song ends', () => {
  const p = new Uint8Array(27 + 1 + 4); p.set([79, 103, 103, 83]); p[26] = 1; p[27] = 4;
  endAt(p, 2 ** 33 + 5); const v = new DataView(p.buffer);
  assert.equal(v.getUint32(6, true), 5); assert.equal(v.getUint32(10, true), 2); assert.equal(p[5] & 4, 4);
  const said = v.getUint32(22, true); v.setUint32(22, 0, true); assert.equal(pageSum(p), said);
});
test('an Opus packet is as long as it says', () => {
  assert.equal(packetFrames(new Uint8Array([0xfc])), 960); assert.equal(packetFrames(new Uint8Array([0xfd])), 1920); assert.equal(typeof oggPackets, 'function'); assert.equal(typeof oggToCaf, 'function');
});
test('every word of a screen that both have is the same', async () => {
  // The app's own words, screen by screen: whatever stands in quotes there and is a sentence has to be somewhere here too.
  const { readdir } = await import('node:fs/promises'), dir = new URL('../public/js/', import.meta.url);
  const here = (await Promise.all((await readdir(dir)).filter((f) => f.endsWith('.js')).map((f) => readFile(new URL(f, dir), 'utf8')))).join('\n').replace(/\\'/g, "'");
  const web = here.replace(/\s+/g, ' ');
  /** The words between the $names and ${sums} of a Kotlin string. */
  const pieces = (t) => { const out = ['']; let deep = 0; for (let i = 0; i < t.length; i++) { if (deep) { if (t[i] === '{') deep++; else if (t[i] === '}') deep--; } else if (t[i] === '$' && t[i + 1] === '{') { deep = 1; i++; out.push(''); } else if (t[i] === '$' && /\w/.test(t[i + 1])) { while (/\w/.test(t[i + 1] || '')) i++; out.push(''); } else out[out.length - 1] += t[i]; } return out; };
  /** Every string of a Kotlin file, the ones inside a sum inside a string too. */
  function strings(src) {
    const out = [];
    const read = (i, stop) => { while (i < src.length) { const c = src[i]; if (c === stop) return i; if (c === '{') { i = read(i + 1, '}') + 1; continue; } if (c === "'") { i += src[i + 1] === '\\' ? 4 : 3; continue; } if (c === '"') { let j = i + 1; while (j < src.length && src[j] !== '"') { if (src[j] === '\\') j += 2; else if (src[j] === '$' && src[j + 1] === '{') j = read(j + 2, '}') + 1; else j++; } out.push(src.slice(i + 1, j)); i = j + 1; continue; } i++; } return i; };
    read(0); return out;
  }
  const missing = [];
  for (const f of ['FeedScreens', 'Cards', 'JudgeScreens', 'BattleScreens', 'CypherScreens', 'CrewScreens', 'ChatScreens', 'AccountScreens', 'ActivityScreens', 'StatsScreens', 'PostScreens', 'HelpScreens', 'MemberScreens', 'TeamScreens', 'TeamTools', 'RadioScreens', 'DiscoverScreens', 'ProfileScreens', 'Actions', 'SocialShell', 'Uploads', 'Look']) {
    const src = (await kotlin(`social/${f}.kt`)).replace(/^\s*(\/\/|\*|\/\*\*).*$/gm, '').replace(/^(package|import).*$/gm, '');
    for (const x of strings(src)) for (const p of pieces(x)) { const t = p.replace(/\\"/g, '"').replace(/\\n/g, ' ').replace(/\s+/g, ' ').replace(/^[ .,:·()"]+|[ :·("@#]+$/g, ''); if (/^[A-Z@#].*[a-z]{3}/.test(t) && t.length > 4 && !/^[A-Z][A-Za-z.]+$/.test(t) && !web.includes(t)) missing.push(`${f}: ${t}`); }
  }
  const known = new Set(JSON.parse(await readFile(new URL('./known-words.json', import.meta.url), 'utf8')).map((x) => x.words));
  assert.deepEqual([...new Set(missing)].filter((x) => !known.has(x.split(': ').slice(1).join(': '))), []);
});
test('what phones keep for good is what we have under that name', async () => {
  // sw.js and encode.js never ask again for these. A new version needs a new name.
  const print = async (f) => createHash('sha256').update(await readFile(new URL(`../public/js/vendor/${f}`, import.meta.url))).digest('hex').slice(0, 16);
  assert.deepEqual({ encoder: await print('opus-encoder.js'), preact: await print('preact.js') }, { encoder: 'c3a64a87b2868e37', preact: '72284e8e9079c878' });
});
