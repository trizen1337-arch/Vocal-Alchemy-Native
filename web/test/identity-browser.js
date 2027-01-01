// Run against the local demo only. No provider credentials or live accounts.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const playwright = createRequire(import.meta.url)('playwright');
const engine = process.env.ENGINE || 'chromium';
const browser = await playwright[engine].launch({ executablePath: process.env.BROWSER_AT });
const town = await start({ args: ['--first-day'] });
try {
  const response = await fetch('http://127.0.0.1:' + town.town + '/v1/invites', {
    method: 'POST', headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' }, body: '{}',
  });
  assert.ok(response.ok);
  const { code } = await response.json();
  const page = await browser.newPage(process.env.DEVICE ? playwright.devices[process.env.DEVICE] : { viewport: { width: 390, height: 844 } });
  page.setDefaultTimeout(45000);
  await page.goto(town.url + '/account');
  await page.getByRole('button', { name: 'Create a username-based account' }).click();
  const confirm = page.getByLabel('Confirm password', { exact: true });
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
  // A grey button says why, and a birthday is typed on the phone's number keys.
  const still = page.locator('#still-missing');
  assert.equal(await still.innerText(), 'Still missing: a handle with 3 to 20 letters, numbers or underscores, the password a second time, under Confirm password, your whole date of birth.');
  await date.pressSequentially('04272012');
  assert.equal(await date.inputValue(), '04/27/2012');
  await page.getByText('April 27, 2012', { exact: true }).waitFor();
  assert.doesNotMatch(await still.innerText(), /date of birth/);
  await date.fill('');
  await date.pressSequentially('13');
  await page.locator('#signup-date-error').filter({ hasText: 'no such day' }).waitFor();
  await date.fill('2015-01-01');
  assert.ok(await join.isDisabled());
  await handle.fill('Register_Test');
  await page.getByLabel('Artist name').fill('DJ Moon & Co.');
  await confirm.fill('not the same');
  await page.locator('#confirm-error').waitFor();
  assert.ok(await join.isDisabled());
  assert.equal(await still.innerText(), 'Still missing: the same password in both boxes.');
  await confirm.fill('local browser password');
  assert.equal(await still.count(), 0);
  assert.equal(await handle.getAttribute('aria-invalid'), null);
  await join.click();
  await page.locator('#signup-date-error').filter({ hasText: 'Registration is unavailable' }).waitFor();
  assert.equal(await date.getAttribute('aria-describedby'), 'signup-date-error');
  assert.equal(await page.evaluate(() => localStorage.getItem('dvx.grown')), null);
  await date.fill('1990-01-01');
  await page.evaluate(() => { Object.defineProperty(navigator, 'cookieEnabled', { configurable: true, value: false }); });
  await join.click();
  await page.getByText(/DX-COOKIES/).waitFor();
  await page.evaluate(() => delete navigator.cookieEnabled);
  let calls = 0;
  await page.route('**/v1/signup', async route => {
    calls++;
    if (calls === 1) {
      await new Promise(resolve => setTimeout(resolve, 300));
      return route.abort();
    }
    if (calls === 2) return route.fulfill({ status: 201, body: '{' });
    if (calls === 3) return route.fulfill({ status: 426, json: { error: 'update_app' } });
    return route.continue();
  });
  await page.locator('form.accountform').evaluate(form => { form.requestSubmit(); form.requestSubmit(); });
  await page.getByText(/DX-JOIN-NETWORK/).waitFor();
  assert.equal(calls, 1);
  await join.click();
  await page.getByText(/DX-JOIN-SERVICE/).waitFor();
  await join.click();
  await page.getByText(/DX-UPDATE/).waitFor();
  assert.equal(await confirm.inputValue(), 'local browser password');
  assert.equal(await date.inputValue(), '01/01/1990');
  assert.equal(await page.getByLabel('Invite code', { exact: true }).inputValue(), code);
  assert.equal(await handle.inputValue(), 'Register_Test');
  await join.click();
  await page.getByRole('heading', { name: 'Write this down' }).waitFor();
  assert.equal(await page.evaluate(() => localStorage.getItem('dvx.grown')), 'true');
  await page.reload();
  await page.getByRole('heading', { name: 'Write this down' }).waitFor();
  const identity = () => page.evaluate(async () => (await import('/js/core.js')).session.me?.id);
  const id = await identity();
  assert.ok(id);
  const recovery = await page.locator('.codebox').innerText();
  await page.context().clearCookies();
  await page.goto(town.url + '/account');
  // Somebody was signed in here before, so it opens on signing in.
  await page.getByRole('heading', { name: 'Good to see you' }).waitFor();
  assert.equal(await page.getByRole('heading', { name: 'Write this down' }).count(), 0);
  await page.getByLabel('Handle or email').fill('Register_Test');
  await page.getByRole('button', { name: 'I lost my password' }).click();
  await page.getByLabel('Code', { exact: true }).fill(recovery);
  await page.getByLabel('New password', { exact: true }).fill('new local password');
  await page.getByLabel('Confirm password').fill('new local password');
  await page.getByRole('button', { name: 'Set the password and sign in' }).click();
  await page.getByRole('heading', { name: 'Write this down' }).waitFor();
  assert.equal(await identity(), id);
  await page.getByRole('button', { name: 'I have it somewhere safe' }).click();
  const signout = () => page.evaluate(async () => (await import('/js/core.js')).session.signout());
  await page.route('**/v1/signout', route => route.abort(), { times: 1 });
  await signout();
  assert.equal(await identity(), id);
  await page.getByText(/DX-LOGOUT/).waitFor();
  await signout();
  assert.equal(await identity(), undefined);
  await page.goto(town.url + '/account');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await page.getByLabel('Handle or email').fill('Register_Test');
  await page.getByLabel('Password', { exact: true }).fill('new local password');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await page.waitForFunction(async expected => (await import('/js/core.js')).session.me?.id === expected, id);
  console.log('Registration, interrupted requests, recovery and re-login passed in', engine, process.env.DEVICE || '390px');
} finally {
  await browser.close();
  town.stop();
}
