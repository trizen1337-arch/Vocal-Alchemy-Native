// Does drawing notes by hand hold up on the website? In both engines.
import { mkdir } from 'node:fs/promises';
import * as playwright from 'playwright';
import { start } from './serve.js';
const [out, kind = 'chromium', dpr = '2'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
for (const drums of [false, true]) {
  const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: +dpr, hasTouch: true })).newPage();
  page.setDefaultTimeout(60_000);
  page.on('pageerror', (e) => console.log('SAID error', e.message, (e.stack || '').split('\n').slice(0, 14).join(' | ')));
  page.on('console', (m) => { if (m.type() === 'error' && !/401/.test(m.text())) console.log('SAID', m.text().slice(0, 300)); });
  page.on('framenavigated', (f) => { if (f === page.mainFrame()) console.log('DID go to', new URL(f.url()).pathname); });
  const tap = async (x, y, ms = 1300) => { await page.touchscreen.tap(x, y); await page.waitForTimeout(ms); };
  const shot = async (n) => { try { await page.screenshot({ path: `${out}/${kind}-${drums ? 'drums' : 'plain'}-${n}.png` }); } catch (e) { console.log('FAIL shot', n, e.message.split('\n')[0]); } };
  try {
    await page.goto(`${town.url}/dev/as/sots?to=/studio`); await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 60_000 }); await page.waitForTimeout(1500);
    await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.newSong('Notes', null, null, false))); await page.waitForTimeout(3000);
    await tap(180, 28);
    if (drums) { await tap(206, 359, 2500); await tap(242, 82); await tap(86, 205); await tap(206, 701); await tap(110, 82); await tap(140, 185, 2500); } else await tap(206, 425, 2500);
    await shot('1'); await tap(100, 417); await tap(388, 82); await tap(367, 82); await shot('2');
    console.log('DID', kind, dpr, drums ? 'after drums' : 'plain', 'now Draw notes'); await tap(206, 486, 2500);
    console.log('DID at', page.url(), 'fault', await page.evaluate(() => localStorage.getItem('dvx.fault'))); await shot('3');
    await tap(150, 300, 700); await tap(200, 340, 700); await tap(260, 320, 700); await shot('4'); console.log('DID end at', page.url(), 'fault', await page.evaluate(() => localStorage.getItem('dvx.fault')));
  } catch (e) { console.log('FAIL', kind, drums, String(e.stack || e).slice(0, 400).replace(/\n/g, ' | ')); await shot('failed'); }
}
await browser.close(); town.stop(); process.exit(0);
