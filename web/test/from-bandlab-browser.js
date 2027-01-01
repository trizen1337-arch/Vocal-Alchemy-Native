// The page for people from BandLab at a phone's width and a computer's, over the
// demo town with the switch on. No live server is touched.
//   node web/test/from-bandlab-browser.js [webkit|chromium] [folder for pictures]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [kind = 'webkit', into] = process.argv.slice(2);
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT } : {});
const off = await start(), on = await start({ vars: { FROM_BANDLAB: 'true' } });
try {
  if (into) await mkdir(into, { recursive: true });
  for (const [name, width] of [['small', 320], ['phone', 390], ['computer', 1100]]) {
    const page = await browser.newPage({ viewport: { width, height: 844 }, deviceScaleFactor: 2 }), wrong = [];
    page.on('pageerror', (e) => wrong.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') wrong.push(m.text()); });
    await page.goto(`${on.url}/from-bandlab`); await page.evaluate(() => document.fonts.ready.then(() => 0));
    if (into) await page.screenshot({ path: `${into}/web-${name}.png`, fullPage: true });
    assert.deepEqual(wrong, [], name);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `${name}: wider than the screen`);
    assert.ok(await page.evaluate(() => [...document.fonts].some((f) => f.status === 'loaded') && document.images[0].naturalWidth > 0), `${name}: lettering and mark`);
    if (name === 'phone') { await page.getByRole('link', { name: 'Open the studio' }).click(); await page.waitForURL('**/studio'); await page.locator('#app .boot').waitFor({ state: 'detached' }); }
    await page.close();
  }
  const page = await browser.newPage();
  await page.goto(`${off.url}/from-bandlab`); await page.locator('#app .boot').waitFor({ state: 'detached' });
  assert.equal(await page.title(), 'Deivox'); assert.equal(await page.getByText('Coming from BandLab').count(), 0);
  console.log(`from-bandlab: fine in ${kind}`);
} finally { await browser.close(); on.stop(); off.stop(); }
