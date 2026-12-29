// Run with node web/test/social-layout.js and optionally BROWSER_AT.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  const page = await browser.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  page.setDefaultTimeout(10000);
  await page.addInitScript(() => localStorage.setItem('dvx.grown', 'true'));
  await page.goto(town.url + '/dev/as/sots');
  const song = page.locator('.feed .song:has(.art)').first();
  await song.waitFor();
  for (const width of [1360, 1120, 1024, 960, 720, 390, 1440]) {
    await page.setViewportSize({ width, height: width === 720 ? 480 : 900 });
    await page.locator('.listening').waitFor({ state: width >= 1120 ? 'visible' : 'hidden' });
    const art = await song.locator('.art').boundingBox();
    const foot = await song.locator('.foot').boundingBox();
    assert.equal(foot.x >= art.x + art.width, width >= 720, String(width));
    assert.ok(foot.x + foot.width <= width);
    assert.equal(await page.locator('.shortcuts').isVisible(), width >= 720);
    assert.equal(await page.evaluate(() => document.body.scrollWidth), width);
  }
  await page.locator('.listening .row a').first().click();
  await page.waitForURL('**/track/*');
  const track = page.url();
  await page.locator('.shortcuts a[href="/chats"]').click();
  await page.waitForURL('**/chats');
  await page.locator('.bottombar [aria-label="Me"]').click();
  await page.locator('.artistpage .head').waitFor();
  await page.goBack();
  await page.waitForURL('**/chats');
  await page.goBack();
  await page.waitForURL(track);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.locator('.bottombar').waitFor({ state: 'hidden' });
  await page.goBack();
  await song.waitFor();
  await page.locator('.bottombar').waitFor();
  assert.deepEqual(errors, []);
} finally {
  await browser.close();
  town.stop();
}
