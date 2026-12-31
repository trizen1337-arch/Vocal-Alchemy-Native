// Exercise the local client only. Never navigate to a live provider.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const engine = process.env.ENGINE || 'chromium';
const browser = await createRequire(import.meta.url)('playwright')[engine].launch({ executablePath: process.env.BROWSER_AT });
const town = await start({ args: ['--first-day'] });
try {
  const page = await browser.newPage({ viewport: { width: 360, height: 640 } });
  let starts = 0, finishes = 0;
  const button = name => page.getByRole('button', { name, exact: true });
  await page.route('**/v1/google', route => route.fulfill({ json: { enabled: true } }));
  await page.route('**/v1/google/start', route => route.fulfill({
    json: { state: 'local-' + ++starts, poll: 'fixture', url: town.url + '/mock-provider' },
  }));
  await page.route('**/v1/google/finish', route => {
    const body = route.request().postDataJSON();
    assert.equal(body.signup, undefined);
    assert.equal(body.state, 'local-' + starts);
    finishes++;
    if (finishes === 1) return route.fulfill({ status: 202, json: { pending: true } });
    if (finishes === 2) return route.fulfill({ status: 400, json: { error: 'google_expired' } });
    return route.fulfill({ json: { signupRequired: true } });
  });
  await page.goto(town.url + '/account');
  await button('I have an account').click();
  await button('Continue with Google').click();
  const link = page.getByRole('link', { name: 'Open Google' });
  assert.equal(await link.getAttribute('target'), '_blank');
  assert.match(await link.getAttribute('rel'), /noopener/);
  await button('Finish Google sign-in').click();
  await page.getByText(/Finish in the Google tab/).waitFor();
  await button('Finish Google sign-in').click();
  await page.getByText(/DX-GOOGLE-EXPIRED/).waitFor();
  // Nothing is left to finish, so it is back at the start by itself.
  assert.equal(await button('Cancel Google sign-in').count(), 0);
  await button('Continue with Google').click();
  await button('Finish Google sign-in').click();
  await page.getByText(/Choose Join/).waitFor();
  await button('Join instead').click();
  // The account chosen at Google goes along to joining: nobody has to choose it twice.
  await button('Finish Google sign-in').waitFor();
  assert.equal(await link.count(), 1);
  assert.equal(starts, 2);
  assert.equal(finishes, 3);
  console.log('Mock Google handoff, pending, expiration, retry and mode switch passed in', engine);
} finally {
  await browser.close();
  town.stop();
}
