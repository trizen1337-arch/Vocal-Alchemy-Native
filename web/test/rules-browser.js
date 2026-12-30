// Run with Playwright installed: node web/test/rules-browser.js
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';
import { keyOf } from '../../social/worker/test/harness.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  const social = 'http://127.0.0.1:' + town.town;
  for (const width of [1360, 390]) {
    async function request(path, method, json, token) {
      const response = await fetch(social + path, {
        method,
        headers: { 'content-type': 'application/json', ...(token && { authorization: 'Bearer ' + token }) },
        body: JSON.stringify(json),
      });
      assert.ok(response.ok, path + ' returned ' + response.status);
      return response.json();
    }
    const handle = 'review' + width;
    await request('/v1/admin/play-reviewer/' + handle, 'PUT', { key: keyOf(handle) }, town.tokens.sots);
    const { token } = await request('/v1/login', 'POST', { handle, key: keyOf(handle) });
    const context = await browser.newContext({ viewport: { width, height: 800 }, hasTouch: width < 500 });
    await context.addInitScript(() => { localStorage.setItem('dvx.grown', 'true'); localStorage.setItem('dvx.flag.install', 'true'); });
    await context.addCookies([{ name: 'deivox', value: token, url: town.url, httpOnly: true }]);
    const page = await context.newPage();
    page.setDefaultTimeout(12000);
    await page.goto(town.url + '/room/' + town.plaza);
    await page.getByRole('button', { name: 'Join the chat' }).click();
    const draft = 'An original review test chat message';
    const input = page.getByPlaceholder('Message');
    await input.fill(draft);
    await page.getByRole('button', { name: 'Send', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: 'House rules' });
    await dialog.waitFor();
    const [rules] = await Promise.all([
      context.waitForEvent('page'),
      dialog.getByRole('link', { name: /Read the house rules/ }).click(),
    ]);
    await rules.getByRole('heading', { name: 'House rules' }).waitFor();
    await rules.close();
    await dialog.getByRole('button', { name: 'Not now' }).click();
    assert.equal(await input.inputValue(), draft);
    await page.getByRole('button', { name: 'Send', exact: true }).click();
    await dialog.getByRole('button', { name: 'Accept house rules' }).click();
    await dialog.waitFor({ state: 'hidden' });
    assert.equal(await input.inputValue(), draft);
    await page.getByRole('button', { name: 'Send', exact: true }).click();
    await page.getByText(draft, { exact: true }).waitFor();
    // Taken back in Settings: nothing more goes up until the rules are accepted again.
    await page.goto(town.url + '/settings');
    await page.getByRole('button', { name: /Take back my agreement/ }).click();
    await page.getByRole('button', { name: 'Take it back', exact: true }).click();
    const again = page.getByRole('button', { name: /Agree to the house rules/ });
    await again.waitFor();
    const refused = await fetch(social + '/v1/rooms/' + town.plaza + '/messages', {
      method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + token }, body: JSON.stringify({ body: 'No' }),
    });
    assert.equal((await refused.json()).error, 'rules_required');
    await page.reload();
    await again.click();
    await dialog.getByRole('button', { name: 'Accept house rules' }).click();
    await page.getByRole('button', { name: /Take back my agreement/ }).waitFor();
    await request('/v1/rooms/' + town.plaza + '/messages', 'POST', { body: 'Agreed again ' + width }, token);
    console.log('Rules consent and reviewer access passed at', width, 'px');
    await context.close();
  }
} finally {
  await browser.close();
  town.stop();
}
