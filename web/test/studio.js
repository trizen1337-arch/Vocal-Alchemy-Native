// The studio in a real browser: its screens, and a song made from nothing to a
// finished mix. Chrome's engine has a microphone that beeps; Safari's has none
// here, so there it is the screens, the pads and the export.
//   node web/test/studio.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { seed, song, takes } from './demosong.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true }), page = await ctx.newPage(), said = [];
page.on('pageerror', (e) => said.push(`error: ${e.message}\n${e.stack?.slice(0, 1500)}`));
page.on('console', (m) => { if (['error', 'warning'].includes(m.type()) && !/401|favicon|interactive-widget|GPU stall|GL Driver/.test(m.text())) said.push(`${m.type()}: ${m.text().slice(0, 800)}`); });
page.setDefaultTimeout(40_000);
const shot = async (n) => { await page.waitForTimeout(500); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor();
  await page.evaluate(seed, { song, takes });
  await page.goto(`${town.url}/studio`);
  const t0 = Date.now();
  await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 60_000 });
  console.log(`DID opened in ${Date.now() - t0} ms`, await page.evaluate(() => crossOriginIsolated));
  await page.waitForTimeout(1500); await shot('projects');
  // Where things are in the app's own pictures, 400 points across there.
  const at = (x, y, wait = 700) => page.touchscreen.tap(x * 1.03, y).then(() => page.waitForTimeout(wait));
  const state = () => page.evaluate(() => import('/js/studio/room.js').then(({ room }) => ({ state: room.controls.state(), sound: room.host.ctx?.state, shown: room.shown, songs: room.host.store.list?.('/Documents/VocalAlchemyAlpha')?.length })));
  await at(170, 108, 2500); console.log('DID open', JSON.stringify(await state())); await shot('song');
  await at(300, 125); await shot('song-selected'); await at(300, 640);
  await at(226, 740, 1200); await shot('fx'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await at(377, 27); await shot('menu'); await page.evaluate(() => history.back()); await page.waitForTimeout(700); console.log('DID close the menu', JSON.stringify(await state()));
  await at(175, 27); await shot('beats'); await at(224, 27); await shot('lyrics'); await at(272, 27); await shot('mix'); await at(127, 27); await shot('tracks');
  await at(261, 805, 1500); console.log('DID play', JSON.stringify(await state())); await shot('playing'); await at(261, 805);
  await at(337, 27, 1200); await shot('export'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await at(138, 740, 1200); await shot('tune'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await at(29, 805, 1000); await shot('sliders'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await at(60, 514, 1000); await shot('add-audio'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await at(209, 514, 1500); await shot('add-instrument'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await page.setViewportSize({ width: 868, height: 412 }); await page.waitForTimeout(800); await shot('landscape');
  await page.setViewportSize({ width: 1280, height: 800 }); await page.waitForTimeout(800); await shot('desk');
  await page.setViewportSize({ width: 412, height: 868 }); await page.waitForTimeout(800); await shot('again');
  // A new session, and a take in it.
  await page.evaluate(() => { if (location.pathname !== '/studio') history.back(); }); await page.waitForTimeout(1500); await shot('list');
  await at(200, 747, 900); await shot('new'); await page.mouse.click(5, 300); await page.waitForTimeout(400);
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.newSong('Take test', null, null, false))); await page.waitForTimeout(3000); await shot('session');
  await at(200, 805, 3500); console.log('DID record', JSON.stringify(await state())); await shot('recording'); await at(200, 805, 2500); await shot('recorded');
  console.log('DID keep', JSON.stringify(await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => { const s = room.host.store, d = `/Documents/VocalAlchemyAlpha/${s.list('/Documents/VocalAlchemyAlpha').find((n) => n.startsWith('Take test'))}/audio`; return s.list(d).map((n) => [n, s.size(`${d}/${n}`)]); }))));
} catch (e) { failed = e; }
await page.screenshot({ path: path.join(out, 'web-last.png') });
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
process.exit(0);
