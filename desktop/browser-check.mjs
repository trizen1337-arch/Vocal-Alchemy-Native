import assert from 'node:assert/strict';
import { start } from '../web/test/serve.js';
import { chromium, firefox, webkit, devices } from 'playwright';
const target = process.argv[2];
const type = target === 'firefox' ? firefox : target.startsWith('webkit') ? webkit : chromium;
const browser = await type.launch(type === chromium ? { channel: target, args: ['--enable-unsafe-swiftshader'] } : {});
const town = await start();
try {
  const page = await browser.newPage(target === 'webkit-phone' ? devices['iPhone 13'] : { viewport: { width: 1366, height: 768 } });
  const errors = [];
  page.on('pageerror', e => { errors.push(e.message); console.error(e.message); });
  await page.addInitScript(() => { localStorage.setItem('dvx.grown','true'); localStorage.setItem('deivox.studio.paw.quietReminder','false'); });
  await page.goto(town.url + '/dev/as/sots?to=/studio');
  await page.waitForSelector('#studio.on canvas', {timeout: 90000});
  await page.waitForFunction(async () => (await import('/js/studio/room.js')).room.ready, null, {timeout:90000});
  assert.ok(await page.evaluate(() => crossOriginIsolated && typeof SharedArrayBuffer === 'function'));
  const canvas = page.locator('#studio.on canvas').first();
  const box = await canvas.boundingBox();
  assert.ok(box && box.width > 250 && box.height > 200);
  await page.screenshot({ path: target + '.png' });
  assert.deepEqual(errors, []);
  console.log(target, browser.version(), box);
} finally { await browser.close(); town.stop(); }
