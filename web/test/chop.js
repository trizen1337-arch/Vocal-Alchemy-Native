// AutoChop on the website, with the real engine in a real browser: Barvis is
// asked, the page shows what it found, nothing changes until Chop is tapped,
// then the song has the pieces and the recording is the one it was. The sound
// is arithmetic: a tone with two rests in it.
//   node web/test/chop.js <folder for pictures> [webkit|chromium]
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
const VOX = song.tracks[1].clips[0].take.slice(6), RESTS = { [VOX]: [[4, 5], [8.5, 9.6]] };
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor(); await page.evaluate(seed, { song, takes, rests: RESTS });
  await page.goto(`${town.url}/studio`);
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await page.waitForTimeout(1500);
  await openFirst(page);
  const clips = async () => (await saved('Demo Song')).tracks[1].clips;
  const sum = () => studio(async (room, p) => { await room.host.store.need(p); const b = await room.host.store.bytes(p); let h = 0; for (let i = 0; i < b.length; i++) h = (h * 31 + b[i]) | 0; return [b.length, h]; }, `${ROOT}/Demo Song/audio/${VOX}`);
  const file = await sum(), was = await clips(); assert.equal(was.length, 1);
  await barvis(); await ask('chop my vocals'); await page.waitForTimeout(3000); await shot('chop-asked');
  assert.deepEqual(await clips(), was, 'he only shows it');
  await tap(325, 692, 1500); await shot('chop-done');
  await until('the clip is in pieces', async () => (await clips()).length > 1);
  const now = await clips(); console.log('DID chop into', now.length, now.map((c) => (c.start / 48000).toFixed(3)).join(' '));
  assert.equal(now[0].start, was[0].start); assert.equal(now.at(-1).start + now.at(-1).length, was[0].start + was[0].length);
  for (const c of now) assert.equal(c.srcStart - c.start, was[0].srcStart - was[0].start, 'nothing moved');
  // In the clip the rests are 3.5 to 4.5 s and 8 to 9.1 s, and it starts at 4 s.
  for (const [a, b] of [[7.5, 8.5], [12, 13.1]]) assert.ok(now.slice(1).some((c) => c.start / 48000 > a - 0.05 && c.start / 48000 < b + 0.05), `a cut in ${a} to ${b}`);
  assert.deepEqual(await sum(), file, 'the recording is untouched');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('chop-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
