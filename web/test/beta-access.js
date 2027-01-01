// Run with Playwright installed: node web/test/beta-access.js
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  for (const [platform, width, first] of [
    ['Android', 320, 'On Android'], ['iPhone', 390, 'In your browser'],
    ['Android', 768, 'On Android'], ['Windows', 1360, 'On Windows'],
  ]) {
    const page = await browser.newPage({ viewport: { width, height: 800 }, userAgent: 'Mozilla/5.0 (' + platform + ')' });
    page.setDefaultTimeout(6000);
    await page.goto(town.url + '/get');
    const apk = page.locator('a[download]');
    await apk.waitFor();
    assert.equal(await page.locator('.getit h2').first().innerText(), first);
    const play = page.locator('a[href="https://play.google.com/apps/internaltest/4701677003797973693"]');
    assert.ok(await play.isVisible());
    assert.match(await page.locator('.getit.android').innerText(), /tester list/);
    const { file } = await (await page.request.get(town.url + '/get.json')).json();
    assert.equal(await apk.getAttribute('href'), '/v1/app/' + file);
    assert.equal(await apk.getAttribute('download'), file);
    // Whichever Windows file the page's own details name, and its checksums beside it.
    const windows = await (await page.request.get(town.url + '/get-windows.json')).json();
    for (const address of [windows.from, windows.from.replace(/[^/]+$/, 'SHA256SUMS')])
      assert.ok(await page.locator(`a[href="${address}"]`).isVisible(), address);
    assert.ok(await page.getByRole('button', { name: 'Open Deivox' }).isVisible());
    if (platform === 'iPhone') assert.ok(await page.getByText('Put it on your Home Screen').isVisible());
    assert.ok(await page.locator('.beta-access, .getit, .getit .push').evaluateAll(nodes =>
      nodes.every(n => n.scrollWidth <= n.clientWidth + 1 && n.getBoundingClientRect().right <= innerWidth)));
    if (width === 1360) {
      const panels = await page.locator('.getit').evaluateAll(nodes => nodes.map(n => n.offsetTop));
      assert.equal(panels[0], panels[1]);
    }
    await page.route('**/get.json', r => r.fulfill({ status: 503, body: 'unavailable' }));
    await page.reload();
    await page.getByText('APK details are unavailable', { exact: false }).waitFor();
    assert.equal(await apk.count(), 0);
    await page.getByRole('link', { name: 'Download for Windows' }).waitFor();
    assert.ok(await play.isVisible());
    // Where the apps are paused (src/hosted.js, APPS_PAUSED_IN): the browser, and no app at all.
    await page.route('**/get*.json', r => r.fulfill({ json: { paused: true } }));
    await page.reload();
    await page.getByText("can't be downloaded where you are", { exact: false }).waitFor();
    assert.equal(await page.locator('.getit').count(), 1);
    assert.equal(await play.count() + await apk.count() + await page.getByRole('link', { name: 'Download for Windows' }).count(), 0);
    assert.ok(await page.getByRole('button', { name: 'Open Deivox' }).isVisible());
    console.log(platform, width, 'passed');
    await page.close();
  }
} finally {
  town.stop();
  await browser.close();
}
