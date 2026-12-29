import { createRequire } from 'node:module';
import { start } from './serve.js';
import assert from 'node:assert/strict';
const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  for (const [platform, width, path] of [
    ['Windows', 1300, '/chat/minaray'], ['iPhone', 375, '/room/' + town.plaza],
    ['Macintosh', 1024, '/room/' + town.unity], ['Android', 360, '/chat/minaray'],
  ]) {
    const context = await browser.newContext({ viewport: { width, height: 820 }, userAgent: 'Mozilla/5.0 (' + platform + ')', hasTouch: width < 500 });
    const p = await context.newPage();
    p.setDefaultTimeout(18000);
    p.on('pageerror', e => console.error(e.message));
    await p.addInitScript(() => { localStorage.setItem("dvx.grown", "true"); localStorage.setItem("dvx.flag.install", "true"); });
    await p.goto(town.url + '/dev/as/sots?to=' + path);
    // A second client receives the change through the ordinary chat poll.
    const observer = platform === 'Windows' ? await p.context().newPage() : null;
    if (observer) {
      observer.setDefaultTimeout(18000);
      await observer.goto(town.url + path);
      await observer.locator('.bubble:not(.mine)').last().waitFor();
      await observer.bringToFront();
    }
    const bubble = p.locator('.bubble:not(.mine)').last();
    const open = bubble.getByLabel('React to message');
    await open.waitFor();
    if (width < 500) {
      const b = bubble.locator('.bub');
      await b.dispatchEvent('pointerdown', { pointerType: 'touch', button: 0 });
      await p.locator('.emoji-grid').first().waitFor();
      await b.dispatchEvent('pointerup', { pointerType: 'touch' });
    } else await open.press('Enter');
    await p.locator('.sheet .emoji-grid button').filter({ hasText: '🔥' }).first().click();
    const fire = bubble.locator('.blikes').filter({ hasText: '🔥' });
    const remote = observer?.locator('.bubble:not(.mine)').last().locator('.blikes').filter({ hasText: '🔥' });
    if (remote) await remote.waitFor();
    await fire.click();
    await fire.waitFor({ state: 'detached' });
    if (remote) {
      await remote.waitFor({ state: 'detached' });
      await observer.close();
    }
    await p.getByLabel('Insert emoji').first().click();
    await p.getByText('All emoji', { exact: true }).click();
    await p.locator('.catalog button').first().click();
    assert.ok(await p.getByPlaceholder('Message').inputValue());
    console.log(platform, path, 'passed');
    await context.close();
  }
} finally { await browser.close(); town.stop(); }
