// A pad's sound on the record, on the website with the real engine: the page
// opens, the mouse turns it forwards and back, it runs by itself to its end,
// and the song is the one it was.
//   node web/test/scratch.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';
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
let failed = null;
const VOX = song.tracks[1].clips[0].take.slice(6);
// Where the record is, in frames, or -1 without one; and whether it runs by itself.
const place = () => studio((room) => room.host.call('deckPlace', '', 'i'));
const runs = () => studio((room) => room.host.call('deckTurning', '', 'z'));
// A button by what it does: the pages above it are as tall as their words are here.
const press = async (what, x, from, to, ok) => { for (let y = from; y <= to; y += 14) { await tap(x, y, 450); if (await ok()) { console.log('DID', what, 'at', y); return y; } } assert.fail(`no ${what}`); };
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor(); await page.evaluate(seed, { song, takes, rests: { [VOX]: [[4, 5]] } });
  await page.goto(`${town.url}/studio`);
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await page.waitForTimeout(1500);
  await tap(175, 111, 2500);
  await tap(180, 28); await tap(369, 81, 1200); await shot('scratch-sound');
  const was = await saved('Demo Song');
  assert.equal(await place(), -1, 'no record yet');
  await press('open', 206, 350, 480, async () => (await place()) === 0); await page.waitForTimeout(600); await shot('scratch-record');
  // Round the middle of the page: an eighth of a turn is 0.225 s of the sound.
  const mid = [206, 460], r = 90, at = (turn) => [mid[0] + r * Math.sin(2 * Math.PI * turn), mid[1] - r * Math.cos(2 * Math.PI * turn)];
  const turn = async (a, b) => { for (let i = 1; i <= 24; i++) { await page.mouse.move(...at(a + (b - a) * i / 24)); await page.waitForTimeout(8); } };
  await page.mouse.move(...at(0)); await page.mouse.down(); await turn(0, 0.125); await page.waitForTimeout(200);
  const there = await place(); await shot('scratch-turned'); console.log('DID turn to', there);
  assert.ok(there > 2_000 && there < 14_000, `an eighth of a turn: ${there}`);
  await page.waitForTimeout(400); assert.ok(Math.abs((await place()) - there) < 50, 'held, it stays');
  await turn(0.125, 0.04); await page.waitForTimeout(200); const back = await place(); console.log('DID turn back to', back);
  assert.ok(back < there - 1_000, `pulled back: ${back}`);
  await page.mouse.up();
  // By itself, to its end.
  const y = await press('spin', 110, 600, 760, runs); await shot('scratch-spin');
  await until('it stops at its end', async () => !(await runs())); const end = await place(); console.log('DID end at', end); assert.ok(end > there, `the end is later: ${end}`);
  // Cut is held by the mouse while it runs again from the start.
  await page.mouse.move(300, y); await page.mouse.down(); await page.waitForTimeout(300); await shot('scratch-cut'); await page.mouse.up();
  await page.setViewportSize({ width: 1280, height: 800 }); await page.waitForTimeout(900); await shot('scratch-desktop');
  await page.setViewportSize({ width: 412, height: 868 }); await page.waitForTimeout(900);
  await page.mouse.click(206, 12); await until('closed, it is gone', async () => (await place()) === -1);
  assert.deepEqual(await saved('Demo Song'), was, 'the song is as it was');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('scratch-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
