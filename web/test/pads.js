// Pieces of a recording on sampler pads, on the website with the real engine:
// Barvis is asked, the list opens, a piece is heard, nothing changes until the
// button is tapped, then the pads have the pieces and nothing else is another.
// The sound is arithmetic: a tone with two rests in it.
//   node web/test/pads.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { openFirst } from './songs.js';
import { seed, song, takes } from './demosong.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch({ executablePath: process.env.BROWSER_AT, ...(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--use-angle=swiftshader', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream'] } : {}) });
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), wrong = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 8).join(' | ')}`));
page.setDefaultTimeout(60_000);
const shot = async (n) => { await page.waitForTimeout(500); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const tap = async (x, y, wait = 800) => { await page.touchscreen.tap(x, y); await page.waitForTimeout(wait); };
const ROOT = '/Documents/VocalAlchemyAlpha';
const saved = async (name) => JSON.parse(await studio(async (room, p) => { await room.host.store.need(p); return new TextDecoder().decode(await room.host.store.bytes(p)); }, `${ROOT}/${name}/project.json`));
const until = async (what, ok) => { for (const t0 = Date.now(); !(await ok()); await page.waitForTimeout(300)) assert.ok(Date.now() - t0 < 25_000, what); };
const ask = async (line) => { await page.keyboard.type(line, { delay: 15 }); await page.keyboard.press('Enter'); await page.waitForTimeout(1200); };
const barvis = async () => { await tap(388, 28); await tap(310, 451, 1500); };
let failed = null;
// Everything that was there is there and the same. A song that was never saved by the app gets its marks (uid) with the first change.
const same = (now, was, what) => {
  if (was === null || typeof was !== 'object') return assert.equal(now, was, what);
  if (Array.isArray(was)) assert.equal(now?.length, was.length, what);
  for (const k of Object.keys(was)) same(now?.[k], was[k], `${what}: ${k}`);
};
const VOX = song.tracks[1].clips[0].take.slice(6), RESTS = { [VOX]: [[4, 5], [8.5, 9.6]] };
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor(); await page.evaluate(seed, { song, takes, rests: RESTS });
  await page.goto(`${town.url}/studio`);
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await page.waitForTimeout(1500);
  await openFirst(page);
  const clips = async () => (await saved('Demo Song')).tracks[1].clips;
  const sum = () => studio(async (room, p) => { await room.host.store.need(p); const b = await room.host.store.bytes(p); let h = 0; for (let i = 0; i < b.length; i++) h = (h * 31 + b[i]) | 0; return [b.length, h]; }, `${ROOT}/Demo Song/audio/${VOX}`);
  // What there was is what there is, but for the pads that are new.
  const file = await sum(), was = await saved('Demo Song');
  const kit = async () => (await saved('Demo Song')).tracks.find((t) => t.id === 5).samples;
  await barvis(); await ask('chop my vocals and put them on my pads'); await page.waitForTimeout(3000); await shot('pads-asked');
  assert.deepEqual(await saved('Demo Song'), was, 'he only shows it');
  // The first piece by itself, and quiet again.
  await tap(319, 316, 1200); await shot('pads-hear'); await tap(319, 316);
  assert.deepEqual(await saved('Demo Song'), was, 'listening changes nothing');
  await tap(269, 717, 1500); await shot('pads-done');
  await until('the pads have the pieces', async () => (await kit()).length > 3);
  const now = await saved('Demo Song'), pads = await kit(), clip = was.tracks[1].clips[0], from = was.tracks.find((t) => t.id === 5).samples;
  const got = pads.slice(from.length); console.log('DID put on pads', got.length, got.map((p) => ((p.srcStart - clip.srcStart + clip.start) / 48000).toFixed(3)).join(' '));
  same(pads.slice(0, from.length), from, 'the pads that were there');
  assert.ok(got.length >= 3 && got.length <= 29);
  for (const [i, p] of got.entries()) {
    assert.equal(p.take, clip.take); assert.ok(p.srcStart >= clip.srcStart && p.srcStart + p.length <= clip.srcStart + clip.length);
    assert.ok(i === 0 || p.srcStart >= got[i - 1].srcStart + got[i - 1].length, 'in the order they are played');
  }
  // The rests are silent, so none of them is on a pad: 4 to 5 s and 8.5 to 9.6 s of the recording.
  for (const [a, b] of RESTS[VOX]) for (const p of got) assert.ok(p.srcStart / 48000 >= b - 0.1 || (p.srcStart + p.length) / 48000 <= a + 0.1, `no silence from ${a} on a pad`);
  same(now.tracks.map((t) => t.clips), was.tracks.map((t) => t.clips), 'every clip is where it was, whole');
  assert.deepEqual(await sum(), file, 'the recording is untouched');
  // One Undo, the arrow at the bottom, takes them off again.
  await tap(86, 829, 1500); await until('undone', async () => (await kit()).length === from.length);
  same((await saved('Demo Song')).tracks, was.tracks, 'as before');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('pads-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
