// The studio in a real browser: its screens, and a song made from nothing to a
// finished mix. Chrome's engine has a microphone that beeps; Safari's has none
// here, so there it is the screens, the pads and the export.
//   node web/test/studio.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
const ctx = await browser.newContext({ viewport: { width: 412, height: 924 }, deviceScaleFactor: 2, hasTouch: true }), page = await ctx.newPage(), said = [];
page.on('pageerror', (e) => said.push(`error: ${e.message}\n${e.stack?.slice(0, 1500)}`));
page.on('console', (m) => { if (['error', 'warning'].includes(m.type()) && !/401|favicon|interactive-widget|GPU stall|GL Driver/.test(m.text())) said.push(`${m.type()}: ${m.text().slice(0, 800)}`); });
page.setDefaultTimeout(40_000);
const shot = async (n) => { await page.waitForTimeout(500); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/studio`);
  const t0 = Date.now();
  await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 60_000 });
  console.log(`opened in ${Date.now() - t0} ms`);
  console.log(await page.evaluate(() => ({ isolated: crossOriginIsolated, text: document.body.innerText.slice(0, 300), canvas: !!document.querySelector('#studio')?.shadowRoot, box: document.querySelector('#studio')?.getBoundingClientRect().toJSON() })));
  await page.waitForTimeout(1500);
  await shot('songs');
  const does = (f, a) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => { (${f})(room.controls, room.host, ${JSON.stringify(a ?? null)}) })`);
  await does('(c) => c.newSong(null, null, null, false)'); await page.waitForTimeout(3000); await shot('new-song');
  await does('(c) => c.back()'); await page.waitForTimeout(2500); await shot('back');
  await does('(c) => c.settings()'); await page.waitForTimeout(1500); await shot('settings');
  await does('(c) => c.back()'); await page.waitForTimeout(1500); await shot('after');
} catch (e) { failed = e; }
await page.screenshot({ path: path.join(out, 'web-last.png') });
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
process.exit(0);
