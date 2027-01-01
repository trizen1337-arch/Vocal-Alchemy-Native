// Listener, artist or both: asked when joining, a simpler app for listeners,
// and changed back and forth. In a real browser, over the demo town.
//   node web/test/here-for-browser.js [folder for pictures] [chromium|webkit]
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { start } from './serve.js';

const [out, kind = 'chromium'] = process.argv.slice(2);
const browser = await createRequire(import.meta.url)('playwright')[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT } : {});
let town;
try {
  town = await start();
  const origin = 'http://127.0.0.1:' + town.town;
  const admin = async (method, path, body) => {
    const r = await fetch(origin + path, { method, headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' }, body: JSON.stringify(body) });
    assert.ok(r.ok, `${method} ${path}: ${r.status}`); return r.json();
  };
  await admin('POST', '/demo/shop', { site: town.url }); // Locks the synthetic owner.
  await admin('POST', '/v1/me/confirm', { key: keyOf('test-pass-123') });
  await admin('PUT', '/v1/admin/enrollment', { open: true, generate: false, rewards: false, suspended: false, credits: 0, minDays: 7, minSongs: 1, dailyUserCap: 0, dailyTotalCap: 0 });

  const context = await browser.newContext({ viewport: { width: 390, height: 844 } });
  await context.addInitScript(() => localStorage.setItem('dvx.flag.install', 'true'));
  const page = await context.newPage(), errors = [];
  page.setDefaultTimeout(10_000); page.on('pageerror', (e) => errors.push(e.message));
  const shot = async (name) => { if (out) { await page.waitForTimeout(500); await page.screenshot({ path: `${out}/${name}.png` }); } };
  const bar = async () => page.locator('.bottombar > div').first().getByRole('button').evaluateAll((l) => l.map((b) => b.getAttribute('aria-label')));
  const tab = (name) => page.locator('.bottombar > div').first().getByRole('button', { name, exact: true }).click();
  const seen = (t) => page.getByText(t, { exact: true }).locator('visible=true');
  const mode = () => page.getByRole('switch', { name: /Listener mode/ });

  await page.goto(town.url + '/account');
  await page.getByRole('button', { name: 'Create a username-based account' }).click();
  assert.equal(await page.getByRole('radio', { name: 'Both' }).getAttribute('aria-checked'), 'true');
  await page.getByLabel('Artist name').waitFor();
  await page.getByRole('radio', { name: 'Listener' }).click();
  await page.getByRole('heading', { name: 'Hear new artists first' }).waitFor();
  await shot('herefor-join');
  await page.getByLabel('Handle', { exact: true }).fill('just_listening');
  await page.getByLabel('Password', { exact: true }).fill('synthetic local browser password');
  await page.getByLabel('Confirm password', { exact: true }).fill('synthetic local browser password');
  await page.getByLabel('Date of birth').fill('1990-01-01');
  await page.getByRole('button', { name: 'Join', exact: true }).click();
  await page.getByRole('button', { name: 'I have it somewhere safe' }).click();

  // Four tabs, and the studio isn't one of them.
  assert.deepEqual(await bar(), ['Radio', 'Feed', 'Discover', 'Me']);
  await shot('herefor-feed');
  await tab('Radio');
  await page.getByRole('heading', { name: 'Radio', exact: true }).waitFor(); assert.equal(new URL(page.url()).pathname, '/radio');
  await seen('Songs you like').first().waitFor();
  assert.equal(await page.getByRole('button', { name: 'Back', exact: true }).locator('visible=true').count(), 0, 'a tab has nothing to go back to');
  assert.equal(await seen('Open the studio').count(), 0);
  await shot('herefor-listen');
  // The same tab after a reload, at once.
  await page.reload(); await page.getByRole('heading', { name: 'Radio', exact: true }).waitFor(); assert.deepEqual(await bar(), ['Radio', 'Feed', 'Discover', 'Me']);
  await tab('Discover'); await seen('Judge new music').waitFor();
  for (const t of ['Collabs', 'Beats', 'Contests', 'Get recognized']) assert.equal(await seen(t).count(), 0, t);
  await shot('herefor-discover');
  await page.goBack(); await page.getByRole('heading', { name: 'Radio', exact: true }).waitFor();
  await tab('Me'); await seen('Songs you like are under Radio').waitFor(); assert.equal(await seen('Not posted').count(), 0);
  await page.getByLabel('More to do').click(); await seen('Station').waitFor();
  assert.equal(await seen('Make a beat').count(), 0); await shot('herefor-plus');

  // From the + to the whole app, and in Settings back again.
  await seen('Make music too').click();
  await page.waitForURL('**/studio'); assert.deepEqual(await bar(), ['Feed', 'Studio', 'Discover', 'Me']);
  await page.goto(town.url + '/settings');
  await mode().waitFor(); assert.equal(await mode().getAttribute('aria-checked'), 'false'); await seen('Studio settings').waitFor();
  await mode().click(); await page.waitForFunction(() => document.querySelector('[role=switch][aria-checked=true]')?.textContent.includes('Listener mode'));
  assert.equal(await seen('Studio settings').count(), 0); await shot('herefor-settings');
  await page.goto(town.url + '/'); await page.waitForFunction(() => document.querySelector('.bottombar')?.textContent.includes('Radio') && !document.querySelector('.bottombar').textContent.includes('Studio')); assert.deepEqual(await bar(), ['Radio', 'Feed', 'Discover', 'Me']);
  // Asked for by its address, the studio still opens: it is out of the way, not locked.
  await page.goto(town.url + '/studio'); await page.waitForTimeout(500); assert.equal(new URL(page.url()).pathname, '/studio');

  // An artist sees what an artist always saw.
  const artist = await browser.newPage({ viewport: { width: 390, height: 844 } });
  await artist.goto(`${town.url}/dev/as/kaylo?to=/listen`);
  await artist.getByRole('heading', { name: 'Radio', exact: true }).waitFor();
  await artist.getByText('Open the studio').waitFor();
  await artist.goto(town.url + '/discover'); await artist.getByText('Get recognized').waitFor(); await artist.getByLabel('Make something').waitFor();
  assert.deepEqual(errors, []);
  console.log(`Listener, artist or both passed in ${kind}.`);
} finally {
  await browser.close();
  town?.stop();
}
