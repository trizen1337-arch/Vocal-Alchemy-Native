// Local browser smoke test. Run with Playwright installed, as with authorization-browser.js.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
let town;
try {
  town = await start();
  const id = town.songs.mecca;
  const write = async (method, path, payload) => {
    const r = await fetch(`http://127.0.0.1:${town.town}${path}`, {
      method, headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' },
      body: JSON.stringify(payload),
    });
    assert.ok(r.ok, `${method} ${path}: ${r.status}`);
  };
  await write('POST', '/v1/me/confirm', { key: keyOf('test-pass-123') });
  await write('PUT', '/v1/admin/editorial/kaylo', { kind: 'permission', key: 'curator', enabled: true });

  async function song(handle, viewport) {
    const ctx = await browser.newContext({ viewport });
    await ctx.addInitScript(() => { localStorage.setItem('dvx.grown', 'true'); });
    await ctx.addCookies([{ name: 'deivox', value: town.tokens[handle], url: town.url, httpOnly: true }]);
    const page = await ctx.newPage();
    await page.goto(town.url + '/track/' + id);
    await page.getByRole('heading', { name: 'Song', exact: true }).waitFor();
    await page.getByText('Cypher on 5th', { exact: true }).first().waitFor();
    return page;
  }

  const desktop = await song('minaray', { width: 1280, height: 800 });
  assert.equal(await desktop.getByRole('button', { name: 'Editorial selections' }).count(), 0);

  const phone = await song('kaylo', { width: 390, height: 844 });
  const open = () => phone.getByRole('button', { name: 'Editorial selections' }).click();
  const feature = phone.getByRole('switch', { name: /Featured song/ });
  const spotlight = phone.getByRole('switch', { name: /Feature artist/ });
  const post = (route) => phone.waitForResponse((r) => r.url().endsWith(route) && r.request().method() === 'POST');
  await open();
  assert.equal(await feature.getAttribute('aria-checked'), 'true');
  assert.equal(await spotlight.getAttribute('aria-checked'), 'false');
  await spotlight.click();
  await phone.getByPlaceholder('Introduce them to listeners').fill('Three distinct verses share the same pocket.');
  const promotion = post('/v1/admin/spotlight');
  await phone.getByRole('button', { name: 'Approve spotlight', exact: true }).click();
  assert.equal((await promotion).status(), 200);
  await open();
  assert.equal(await spotlight.getAttribute('aria-checked'), 'true');
  assert.equal(await feature.getAttribute('aria-checked'), 'true');
  await feature.click();
  const revoked = post('/v1/admin/feature');
  await phone.getByRole('button', { name: 'Revoke recognition', exact: true }).click();
  assert.equal((await revoked).status(), 200);
  await open();
  assert.equal(await feature.getAttribute('aria-checked'), 'false');
  assert.equal(await spotlight.getAttribute('aria-checked'), 'true');

  const owner = await song('sots', { width: 1280, height: 800 });
  await owner.getByRole('button', { name: 'Editorial selections' }).click();
  await owner.getByText('Someone independent must approve this song.').waitFor();
  assert.equal(await owner.getByRole('switch', { name: /Featured song/ }).count(), 0);
  console.log('Editorial selections passed on mobile and desktop');
} finally {
  await browser.close();
  town?.stop();
}
