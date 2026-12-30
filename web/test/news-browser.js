// Run with Playwright installed: node web/test/news-browser.js
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--no-sandbox'] });
const town = await start();
try {
  for (const width of [390, 1360]) {
    const context = await browser.newContext({ viewport: { width, height: 800 }, hasTouch: width < 500 });
    await context.addInitScript(() => {
      localStorage.setItem('dvx.flag.install', 'true');
      localStorage.setItem('dvx.grown', 'true');
    });
    await context.addCookies([{ name: 'deivox', value: town.tokens.sots, url: town.url, httpOnly: true }]);
    const page = await context.newPage();
    const runtimeErrors = [];
    page.on('pageerror', (error) => runtimeErrors.push(error.message));
    page.setDefaultTimeout(12000);
    await page.goto(town.url);
    await page.getByRole('tab', { name: 'News' }).click();
    await page.getByRole('button', { name: 'New announcement' }).click();
    const title = `Release announcement ${width}`;
    await page.getByRole('textbox', { name: 'Title', exact: true }).fill(title);
    await page.getByRole('textbox', { name: 'Text', exact: true }).fill('**Better** sound\n\n- *Now available*\n- <script>plain text</script>');
    await page.getByRole('textbox', { name: 'Optional link' }).fill('javascript:alert(1)');
    assert.equal(await page.getByRole('button', { name: 'Preview announcement' }).isDisabled(), true);
    await page.getByRole('textbox', { name: 'Optional link' }).fill('https://example.com/download');
    await page.getByRole('button', { name: 'Preview announcement' }).click();
    await page.getByRole('heading', { name: 'Announcement preview' }).waitFor();
    assert.equal(await page.locator('strong').getByText('Better', { exact: true }).count(), 1);
    assert.equal(await page.getByRole('link', { name: 'Open announcement link' }).getAttribute('href'), 'https://example.com/download');
    await page.getByText('<script>plain text</script>', { exact: true }).waitFor();
    const before = await page.request.get(town.url + '/v1/news');
    assert.equal((await before.json()).news.some((item) => item.title === title), false);
    await page.getByRole('button', { name: 'Publish announcement' }).click();
    const card = (name) => page.locator('.panel').filter({ has: page.getByRole('heading', { name, exact: true }) });
    let published = card(title);
    await published.getByRole('button', { name: 'Pin', exact: true }).click();
    await published.getByRole('button', { name: 'Unpin', exact: true }).click();
    await published.getByRole('button', { name: 'Pin', exact: true }).waitFor();
    await published.getByRole('button', { name: 'Edit', exact: true }).click();
    await page.getByRole('textbox', { name: 'Title', exact: true }).fill(title + ' revised');
    await page.getByRole('button', { name: 'Preview announcement' }).click();
    await page.getByRole('button', { name: 'Save changes' }).click();
    published = card(title + ' revised');
    await published.getByRole('button', { name: 'Archive', exact: true }).click();
    await published.waitFor({ state: 'hidden' });
    await page.getByRole('button', { name: 'Show archived' }).click();
    await published.getByRole('button', { name: 'Restore', exact: true }).click();
    await published.waitFor({ state: 'hidden' });
    await page.getByRole('button', { name: 'Show published' }).click();
    await published.getByRole('button', { name: 'Delete', exact: true }).click();
    await page.getByRole('dialog').filter({ has: page.getByRole('heading', { name: 'Delete announcement?' }) }).getByRole('button', { name: 'Delete', exact: true }).click();
    await published.waitFor({ state: 'hidden' });
    await page.goto(town.url + '/news');
    await page.getByRole('button', { name: 'New announcement' }).waitFor();
    assert.deepEqual(runtimeErrors, []);
    await context.close();
    console.log(`Owner News workflow passed at ${width}px`);
  }

  const listener = await browser.newContext();
  await listener.addInitScript(() => localStorage.setItem('dvx.grown', 'true'));
  await listener.addCookies([{ name: 'deivox', value: town.tokens.kaylo, url: town.url, httpOnly: true }]);
  const page = await listener.newPage();
  await page.goto(town.url + '/news');
  await page.getByRole('heading', { name: 'Battles are here' }).waitFor();
  assert.equal(await page.getByRole('button', { name: 'New announcement' }).count(), 0);
  assert.equal(await page.getByRole('button', { name: 'Edit', exact: true }).count(), 0);
  await listener.close();
  console.log('Listener News remains read-only');
} finally {
  town.stop();
  await browser.close();
}
