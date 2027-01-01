// Where the website and the app have to come to the same answer.
import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { passwordKey } from '../public/js/password.js';
import { oggPackets, packetFrames, oggToCaf } from '../public/js/caf.js';
import { hitsOf, readHits, writeHits, swayAt } from '../public/js/hits.js';
import { pageSum, endAt, feeder, previewStart, shapeOf } from '../public/js/encode.js';

const kotlin = (f) => readFile(new URL(`../../app/src/main/kotlin/org/paw/app/${f}`, import.meta.url), 'utf8');

test('the same password makes the same key as in the app', async () => {
  assert.equal(await passwordKey('@SotS ', 'three words here'), 'Dhzc7xmfvWRGDffug6hR-zizNWKLHS8q7-Kwrgisc4I');
});
test('the colours are the same, and each has one place', async () => {
  const theme = await kotlin('ui/Theme.kt'), css = await readFile(new URL('../public/app.css', import.meta.url), 'utf8');
  for (const name of ['bg', 'well', 'panel', 'raised', 'up', 'line', 'text', 'dim', 'ink', 'accent', 'on', 'red', 'green', 'warn']) {
    const app = theme.match(new RegExp(`val ${name} = Color\\(0xFF([0-9A-F]{6})\\)`))?.[1], site = css.match(new RegExp(`--${name}: #([0-9A-F]{6});`))?.[1];
    assert.ok(app, name); assert.equal(site, app, name);
  }
});
test('the ring and the reactions are the same', async () => {
  const { ring, lit, ANSWERS } = await import('../public/js/pulse.js'), k = await kotlin('social/Pulse.kt');
  assert.deepEqual(ring('0000zzzz', 2), [0, 1]); assert.equal(new Set(ring('', 64)).size, 1); assert.deepEqual([0, 1, 2, 3].map((i) => lit(i, 4, 0.625)), [1, 1, 0.5, 0]);
  for (const [kind, [show, , ms]] of Object.entries(ANSWERS)) { assert.ok(ms >= 200 && ms <= 450, kind); assert.match(k, new RegExp(`"${kind}" to Answer\\(Show\\.${show[0].toUpperCase()}${show.slice(1)}, .*, ${ms}, `), kind); }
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
/** Four bars of a beat at 90: kicks, hats all the way through, a pad and a voice over it. */
function beat(rate, { drums = true } = {}) {
  const n = Math.round(rate * 60 / 90 * 16), l = new Float32Array(n), kicks = []; let seed = 7; const noise = () => (((seed = (seed * 48271) % 2147483647) / 2147483647) * 2 - 1);
  for (let i = 0; i < n; i++) { const t = i / rate; l[i] = 0.05 * Math.sin(2 * Math.PI * 220 * t) + 0.12 * Math.sin(2 * Math.PI * 330 * t) * (Math.sin(2 * Math.PI * 1.7 * t) > 0 ? 1 : 0); }
  if (drums) for (let bar = 0; bar < 4; bar++) for (const at of [0, 1.75, 2.5]) { const s = Math.round((bar * 4 + at) * 60 / 90 * rate); kicks.push((s / rate) * 1000); for (let j = 0; j < rate * 0.25 && s + j < n; j++) { const t = j / rate; l[s + j] += 0.7 * Math.sin(2 * Math.PI * (50 * t + 4 * (1 - Math.exp(-t * 40)))) * Math.exp(-t * 14); } }
  for (let k = 0; drums && k < 32; k++) { const s = Math.round(k * 30 / 90 * rate); for (let j = 0; j < rate * 0.03 && s + j < n; j++) l[s + j] += 0.2 * noise() * Math.exp(-j / (rate * 0.008)); }
  return { l, n, kicks };
}
test('a cover moves on the kicks, and not on the hats or the voice', () => {
  for (const rate of [48_000, 8000]) {
    const { l, n, kicks } = beat(rate), hits = readHits(hitsOf(l, l, n, rate)), strong = hits.filter(([, h]) => h > 0.4);
    for (const k of kicks) assert.ok(strong.some(([ms]) => Math.abs(ms - k) <= 30), `${rate}: the kick at ${k} is missing: ${JSON.stringify(strong.slice(0, 8))}`);
    assert.ok(strong.length <= kicks.length + 1, `${rate}: ${strong.length} hits for ${kicks.length} kicks`);
  }
  const { l, n } = beat(48_000, { drums: false });
  assert.ok(readHits(hitsOf(l, l, n)).length > 5, 'without drums it goes by the voice');
  assert.equal(hitsOf(new Float32Array(96_000), new Float32Array(96_000), 96_000), '', 'nothing in silence');
  const far = [[120, 0.5], [90_000, 1]]; assert.deepEqual(readHits(writeHits(far)).map(([ms, h]) => [ms, Math.round(h * 10) / 10]), far);
  assert.match(writeHits(Array.from({ length: 5000 }, (_, i) => [i * 300, 1])), /^([\w-]{3}){2000}$/);
  assert.deepEqual(swayAt([], 500), { out: 0, side: 1 }); assert.equal(swayAt([[1000, 1]], 900).out, 0);
  assert.ok(swayAt([[1000, 1]], 1040).out > 0.7 && swayAt([[1000, 1]], 1600).out < 0.05);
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
  for (const f of ['FeedScreens', 'Cards', 'JudgeScreens', 'BattleScreens', 'CypherScreens', 'CrewScreens', 'ChatScreens', 'AccountScreens', 'ActivityScreens', 'StatsScreens', 'PostScreens', 'HelpScreens', 'MemberScreens', 'TeamScreens', 'TeamTools', 'RoleScreens', 'RadioScreens', 'ListenScreens', 'DiscoverScreens', 'ProfileScreens', 'Actions', 'SocialShell', 'Uploads', 'Look', 'Titles', 'TitleArt']) {
    const src = (await kotlin(`social/${f}.kt`)).replace(/^\s*(\/\/|\*|\/\*\*).*$/gm, '').replace(/^(package|import).*$/gm, '');
    for (const x of strings(src)) for (const p of pieces(x)) { const t = p.replace(/\\"/g, '"').replace(/\\n/g, ' ').replace(/\s+/g, ' ').replace(/^[ .,:·()"]+|[ :·("@#]+$/g, ''); if (/^[A-Z@#].*[a-z]{3}/.test(t) && t.length > 4 && !/^[A-Z][A-Za-z.]+$/.test(t) && !web.includes(t)) missing.push(`${f}: ${t}`); }
  }
  const known = new Set(JSON.parse(await readFile(new URL('./known-words.json', import.meta.url), 'utf8')).map((x) => x.words));
  assert.deepEqual([...new Set(missing)].filter((x) => !known.has(x.split(': ').slice(1).join(': '))), []);
});
test('a title is drawn from the same numbers', async () => {
  const web = await readFile(new URL('../public/js/title.js', import.meta.url), 'utf8'), app = await kotlin('social/TitleArt.kt');
  const of = (name, src) => Number(new RegExp(`\\b${name} = ([\\d.]+)`).exec(src)?.[1]);
  for (const n of ['R', 'THICK', 'LETTER', 'LEAST', 'GAP', 'EASY', 'MOST', 'RING', 'RINGTHICK', 'CAP', 'SPACE', 'ICON', 'AFTER', 'ENDS', 'LETTERED']) assert.ok(of(n, web) > 0 && of(n, web) === of(n, app), `${n}: ${of(n, web)} and ${of(n, app)}`);
  const wide = (src, at) => Object.fromEntries([...src.slice(src.indexOf(at)).slice(0, 1400).matchAll(/(?:'(.)'|\b([A-Z0-9])|("'"))(?::| to) (\d(?:\.\d+)?)/g)].map((m) => [m[1] ?? m[2] ?? "'", Number(m[4])]));
  const a = wide(web, 'const WIDE'), b = wide(app.replace("'\\''", `"'"`), 'val WIDE');
  assert.equal(Object.keys(a).length, 41); assert.deepEqual(b, a);
});
test('what phones keep for good is what we have under that name', async () => {
  // sw.js and encode.js never ask again for these. A new version needs a new name.
  const print = async (f) => createHash('sha256').update(await readFile(new URL(`../public/js/vendor/${f}`, import.meta.url))).digest('hex').slice(0, 16);
  assert.deepEqual({ encoder: await print('opus-encoder.js'), preact: await print('preact.js') }, { encoder: 'c3a64a87b2868e37', preact: '72284e8e9079c878' });
});
