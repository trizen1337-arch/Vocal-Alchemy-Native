// Real website relay and local Worker, using synthetic accounts.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
let town;
try {
  town = await start();
  const origin = 'http://127.0.0.1:' + town.town;
  async function admin(method, path, body) {
    const r = await fetch(origin + path, {
      method, headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' },
      body: JSON.stringify(body),
    });
    assert.ok(r.ok, `${method} ${path}: ${r.status}`);
  }
  await admin('POST', '/demo/shop', { site: town.url }); // Locks the synthetic owner.
  await admin('POST', '/v1/me/confirm', { key: keyOf('test-pass-123') });
  await admin('PUT', '/v1/admin/enrollment', { open: true, generate: true, rewards: false, suspended: false,
    credits: 0, minDays: 7, minSongs: 1, dailyUserCap: 0, dailyTotalCap: 0 });

  const page = await browser.newPage({ viewport: { width: 390, height: 844 } });
  const referral = 'R-00000000000000';
  await page.goto(town.url + '/account?referral=' + referral);
  await page.getByRole('button', { name: 'I have an invite code' }).waitFor();
  assert.equal(await page.getByLabel('Invite code', { exact: true }).count(), 0);
  assert.equal(await page.getByLabel('Referral code', { exact: true }).inputValue(), referral);
  assert.equal(await page.getByRole('link', {name: 'Continue in the Android app'}).getAttribute('href'), 'deivox://referral/' + referral);
  await page.getByLabel('Handle', { exact: true }).fill('open_beta_artist');
  await page.getByLabel('Password', { exact: true }).fill('synthetic local browser password');
  await page.getByLabel('Confirm password', { exact: true }).fill('synthetic local browser password');
  await page.getByLabel('Date of birth').fill('1990-01-01');
  const join = page.getByRole('button', { name: 'Join', exact: true });
  await join.click();
  await page.locator('#signup-referral-error').getByText(/expired or is unavailable/).waitFor();
  await page.getByLabel('Referral code', { exact: true }).fill('');
  await join.click();
  await page.getByText('Write this down', { exact: false }).first().waitFor();
  await page.goto(town.url + '/career');
  await page.getByRole('heading', { name: 'Referrals' }).waitFor();
  await page.getByText('Referral rewards are paused.').waitFor();
  console.log('Open signup, referral link and validation, and Career status passed in mobile Chromium.');
} finally {
  await browser.close();
  town?.stop();
}
