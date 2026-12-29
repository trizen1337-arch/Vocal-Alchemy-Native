// Browser checks use the local demo and intercept the email credential request.
// The backend suite exercises the real email and Google verification paths.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';
import { emailPasswordKey } from '../public/js/password.js';
import { keyOf } from '../../social/worker/test/harness.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
const email = 'sots@gmail.com';
const password = 'test-pass-123';
try {
  for (const width of [390, 1360]) {
    const context = await browser.newContext({ viewport: { width, height: 820 } });
    await context.addInitScript(() => { localStorage.setItem('dvx.grown', 'true'); });
    const page = await context.newPage();
    page.setDefaultTimeout(12000);
    let sawEmail = false;
    await page.route('**/v1/login', async route => {
      const payload = route.request().postDataJSON();
      assert.equal(payload.email, email);
      assert.equal(payload.key, await emailPasswordKey(email, password));
      assert.equal(payload.handle, undefined);
      sawEmail = true;
      // Feed the ordinary local demo account into the real gateway.
      const response = await route.fetch({ postData: {
        handle: 'sots', key: keyOf(password), code: payload.code, device: payload.device,
      } });
      assert.ok(response.ok(), 'Demo login returned ' + response.status());
      await route.fulfill({ response });
    });
    await page.route('**/v1/me/identity', route => route.fulfill({
      json: { verifiedEmail: email, emailSignIn: true, canVerifyEmail: true },
    }));
    await page.route('**/v1/google', route => route.fulfill({
      json: { enabled: true, canLink: true, linked: true },
    }));
    await page.goto(town.url + '/account');
    await page.getByRole('button', { name: 'I have an account', exact: true }).click();
    await page.getByLabel('Handle or email', { exact: true }).fill(email);
    await page.getByLabel('Password', { exact: true }).fill(password);
    await Promise.all([
      page.waitForResponse(r => r.url().endsWith('/v1/login') && r.ok()),
      page.getByRole('button', { name: 'Sign in', exact: true }).click(),
    ]);
    await page.goto(town.url + '/security');
    await page.getByText(email, { exact: true }).waitFor();
    await page.getByText('Unlink Google sign-in', { exact: true }).waitFor();
    await page.getByText('Remove verified email', { exact: true }).waitFor();
    assert.ok(sawEmail);
    console.log('Email sign-in and identity controls passed at', width, 'px');
    await context.close();
  }
} finally {
  await browser.close();
  town.stop();
}
