// The Google way in, on the screen: called off, run out of time, and changing
// between joining and signing in. Google itself is played by this test; the
// backend's own tests go through the real token and key checks.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';
import { keyOf } from '../../social/worker/test/harness.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
const password = 'test-pass-123';
try {
  for (const width of [360, 1360]) {
    const context = await browser.newContext({ viewport: { width, height: 820 } });
    await context.addInitScript(() => { localStorage.setItem('dvx.grown', 'true'); });
    const page = await context.newPage();
    page.setDefaultTimeout(12000);
    let started = 0, sent = [];
    const answers = [];
    await page.route('**/v1/google', (route) => route.fulfill({ json: { enabled: true, canLink: true, linked: false } }));
    await page.route('**/v1/google/start', (route) => {
      started++;
      return route.fulfill({ json: { state: 's'.repeat(40) + started, poll: 'p'.repeat(43), url: 'https://accounts.google.com/o/oauth2/v2/auth?state=x' } });
    });
    await page.route('**/v1/google/finish', async (route) => {
      sent.push(route.request().postDataJSON());
      const next = answers.shift();
      assert.ok(next, 'one answer for each finish');
      if (next.arrive) {
        const response = await route.fetch({ url: route.request().url().replace('/google/finish', '/login'), postData: { handle: 'sots', key: keyOf(password) } });
        return route.fulfill({ response });
      }
      return route.fulfill(next);
    });
    const button = (name) => page.getByRole('button', { name, exact: true });
    const over = (error, message) => ({ status: 409, json: { error, message } });

    await page.goto(town.url + '/account');
    await page.getByRole('heading', { name: 'Join Deivox' }).waitFor();
    await button('Sign in').click();
    const begin = button('Continue with Google'), finish = button('Finish Google sign-in'), says = page.locator('.barvisways [role=status]');

    // Not back from Google yet: it waits, and nothing is lost.
    await begin.click();
    answers.push({ status: 202, json: { pending: true } });
    await finish.click();
    await says.filter({ hasText: 'Finish in the Google tab' }).waitFor();

    // Called off at Google: said so, and it starts again from the first button.
    answers.push(over('google_cancelled', 'Google sign-in was cancelled or could not finish. Start it again.'));
    await finish.click();
    await says.filter({ hasText: 'cancelled' }).waitFor();
    await begin.waitFor();
    assert.equal(await finish.count(), 0);
    await begin.click();
    await finish.waitFor();
    assert.equal(started, 2);
    await says.waitFor({ state: 'detached' }); // a new start clears what went wrong

    // Too late.
    answers.push({ status: 400, json: { error: 'google_expired', message: 'That Google sign-in ran out of time. Start it again.' } });
    await finish.click();
    await says.filter({ hasText: 'DX-GOOGLE-EXPIRED' }).waitFor();
    await begin.click();

    // No account yet: joining goes on with the same flow.
    answers.push({ json: { signupRequired: true } });
    await finish.click();
    await page.getByText(/One more step/).waitFor();
    assert.equal(await button('Join').count(), 0, 'Google finishes it, not the button for a username');
    assert.ok(await finish.isDisabled(), 'joining still needs its own fields');
    await page.getByLabel('Handle', { exact: true }).fill(' @New_One ');
    await page.getByLabel('Password', { exact: true }).fill('a long password here');
    await page.getByLabel('Confirm password', { exact: true }).fill('a long password here');
    await page.getByLabel('Date of birth').fill('1990-01-01');
    await page.getByText(/Still missing: an invite code/).waitFor(); // this town is by invitation
    await page.getByLabel('Invite code', { exact: true }).fill('ABCDEFGH');
    answers.push(over('google_already_linked', 'That Google account already has a Deivox account. Choose “I have an account” to sign in with it.'));
    await finish.click();
    await says.filter({ hasText: 'already has a Deivox account' }).waitFor();
    assert.equal(sent.at(-1).signup.handle, 'new_one');
    assert.match(sent.at(-1).signup.key, /^[A-Za-z0-9_-]{43}$/);

    // And back to signing in, still with the same one. A second step is asked for once.
    await button('I have an account').click();
    assert.equal(started, 3);
    answers.push({ status: 401, json: { error: 'code_needed', message: 'Type the 6 digits from your authenticator app' } });
    await finish.click();
    await page.getByLabel('Authenticator code', { exact: true }).fill('123456');
    answers.push({ arrive: true });
    await finish.click();
    await page.locator('.page.account').waitFor({ state: 'detached' });
    assert.equal(sent.at(-1).code, '123456');
    assert.equal(sent.at(-1).signup, undefined);
    assert.equal(new Set(sent.slice(-4).map((x) => x.state)).size, 1);

    // Linking after the typed password no longer counts asks for it again, and then finishes.
    await page.goto(town.url + '/security');
    await button('Link Google sign-in').click();
    answers.push({ status: 403, json: { error: 'confirm_first', message: 'Type your password to go on' } }, { json: { linked: true } });
    await finish.click();
    await page.getByRole('heading', { name: 'Your password' }).or(page.getByText('Your password', { exact: true })).first().waitFor();
    await page.getByLabel('Password', { exact: true }).fill(password);
    await page.route('**/v1/me/confirm', (route) => route.fulfill({ json: { ok: true } }));
    await button('Go on').click();
    await page.getByText('Google sign-in linked').waitFor();

    assert.deepEqual(answers, []);
    console.log('Google called off, too late, switched and linked at', width, 'px');
    await context.close();
  }

  // A code belongs to a handle: an email there says so before anything is sent.
  const page = await browser.newPage({ viewport: { width: 390, height: 820 } });
  page.setDefaultTimeout(12000);
  await page.goto(town.url + '/account');
  await page.getByText('Recover your account', { exact: true }).click();
  await page.getByLabel('Handle', { exact: true }).fill('me@gmail.com');
  await page.getByText('Type your handle here, not your email').waitFor();
  // Without words from the server a refusal is said in the app's own.
  await page.goto(town.url + '/account');
  const said = await page.evaluate(async () => { const { api } = await import('/js/core.js'); return api.get('/v1/me').then(() => null, (e) => e.message); });
  assert.equal(said, 'Signed out. Sign in again');
  console.log('Recovery by handle, and refusals in words, passed');
} finally {
  await browser.close();
  town.stop();
}
