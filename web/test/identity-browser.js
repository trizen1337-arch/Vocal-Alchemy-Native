// Run against the local demo only. No provider credentials or live accounts.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  const response = await fetch('http://127.0.0.1:' + town.town + '/v1/invites', {
    method: 'POST', headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' }, body: '{}',
  });
  assert.ok(response.ok);
  const { code } = await response.json();
  const page = await browser.newPage({ viewport: { width: 390, height: 844 } });
  page.setDefaultTimeout(12000);
  await page.goto(town.url + '/account');
  const date = page.getByLabel('Date of birth');
  assert.equal(await date.inputValue(), '');
  const handle = page.getByLabel('Handle', { exact: true });
  await handle.fill('register test');
  await page.locator('#signup-handle-error').filter({ hasText: 'Replace spaces with underscores' }).waitFor();
  assert.equal(await handle.getAttribute('aria-invalid'), 'true');
  await page.getByLabel('Password', { exact: true }).fill('local browser password');
  await page.getByLabel('Invite code', { exact: true }).fill(code);
  const join = page.getByRole('button', { name: 'Join', exact: true });
  assert.ok(await join.isDisabled());
  await date.fill('2015-01-01');
  assert.ok(await join.isDisabled());
  await handle.fill('register_test');
  assert.equal(await handle.getAttribute('aria-invalid'), null);
  await join.click();
  await page.locator('#signup-date-error').filter({ hasText: 'Registration is unavailable' }).waitFor();
  assert.equal(await date.getAttribute('aria-describedby'), 'signup-date-error');
  await date.fill('1990-01-01');
  await join.click();
  await page.getByRole('heading', { name: 'Write this down' }).waitFor();
  console.log('Neutral date field, adult-only registration and invite preservation passed in Chromium.');
} finally {
  await browser.close();
  town.stop();
}
