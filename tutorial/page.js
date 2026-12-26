import { mkdir } from 'node:fs/promises';
import * as playwright from 'playwright';
const [out] = process.argv.slice(2); await mkdir(out, { recursive: true });
const card = await playwright.chromium.launch(), said = [];
for (const [n, width, height] of [['phone', 390, 844], ['small', 360, 640], ['desk', 1280, 800]]) {
  const page = await (await card.newContext({ viewport: { width, height }, deviceScaleFactor: 1 })).newPage();
  page.on('pageerror', (e) => said.push(e.message));
  await page.route('**/c/*.webp', (r) => r.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="1080" height="1920"><rect width="1080" height="1920" fill="#19213A"/><circle cx="540" cy="1500" r="120" fill="none" stroke="#D8FF3E" stroke-width="16"/></svg>' }));
  await page.route('http://page.test/', (r) => r.fulfill({ contentType: 'text/html', path: new URL('./page.html', import.meta.url).pathname }));
  await page.goto('http://page.test/'); await page.waitForTimeout(800); await page.screenshot({ path: `${out}/${n}-top.png` });
  await page.locator('#lesson-2').scrollIntoViewIfNeeded(); await page.evaluate(() => document.querySelector('#lesson-2').scrollIntoView()); await page.waitForTimeout(900); await page.screenshot({ path: `${out}/${n}-lesson.png` });
  const row = page.locator('#lesson-2 ol'); await row.focus(); await page.keyboard.press('ArrowRight'); await page.waitForTimeout(900);
  console.log('DID', n, 'spill', await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), 'moved', await row.evaluate((e) => e.scrollLeft));
}
console.log('SAID', said.join(' | ') || 'nothing'); await card.close();
