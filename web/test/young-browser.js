// Local synthetic accounts only; no live service or migration.
// BROWSER_AT=/usr/bin/chromium node web/test/young-browser.js
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const town = await start();
let browser;
try {
  browser = await chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--no-sandbox'] });
  const base = 'http://127.0.0.1:' + town.town;
  async function api(method, path, token, body) {
    const r = await fetch(base + path, { method, headers: { ...(token ? { authorization: 'Bearer ' + token } : {}), ...(body ? { 'content-type': 'application/json' } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}) });
    const data = await r.json();
    assert.ok(r.ok, method + ' ' + path + ': ' + r.status + ' ' + JSON.stringify(data));
    return data;
  }
  async function page(token, width = 390) {
    const c = await browser.newContext({ viewport: { width, height: 844 } });
    await c.addInitScript(() => { localStorage.setItem('dvx.flag.install', 'true'); localStorage.setItem('dvx.grown', 'true'); });
    if (token) await c.addCookies([{ name: 'deivox', value: token, url: town.url, httpOnly: true }]);
    const p = await c.newPage();
    p.setDefaultTimeout(12000);
    return p;
  }
  const boss = town.tokens.sots;
  assert.equal((await api('GET', '/v1/shelf')).on, false);
  await api('POST', '/demo/ages', boss, { plain: true });
  await api('POST', '/demo/shop', boss, { site: town.url }); // Lock the demo owner.
  const guest = await page(null);
  await guest.goto(town.url + '/shelf');
  await guest.getByText('No songs here yet', { exact: true }).waitFor();
  const born = new Date(); born.setUTCFullYear(born.getUTCFullYear() - 16); born.setUTCDate(1);
  const { code } = await api('POST', '/v1/invites', boss, { uses: 1 });
  const member = await api('POST', '/v1/signup', null, { handle: 'synthetic_youth', key: keyOf('test-pass-123'), inviteCode: code, dateOfBirth: born.toISOString().slice(0, 10) });
  assert.equal(member.user.young.state, 'parent');
  const kid = await page(member.token);
  await kid.goto(town.url + '/');
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  assert.equal(await kid.locator('nav.bottombar button').count(), 3);
  for (const name of ['Studio', 'Songs', 'Me']) await kid.locator('nav.bottombar').getByRole('button', { name, exact: true }).waitFor();
  // A direct URL must not make an adult screen appear.
  await kid.goto(town.url + '/chats');
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  await kid.goto(town.url + '/collab/new');
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  await api('POST', '/demo/ages', boss, { plain: true });
  const pass = await api('POST', '/v1/me/young/code', member.token);
  await api('POST', '/v1/parent', boss, { code: pass.code, agreed: true, words: '1' });
  await kid.reload();
  await kid.getByText('Almost there', { exact: true }).waitFor();
  await api('POST', '/v1/admin/young', boss, { handle: 'synthetic_youth', ok: true });
  await kid.reload();
  await kid.getByRole('button', { name: 'Picked', exact: true }).waitFor();
  await kid.locator('nav.bottombar').getByRole('button', { name: 'Me', exact: true }).click();
  assert.equal(await kid.getByRole('button', { name: 'Post a song', exact: true }).count(), 0);
  await api('PATCH', '/v1/parent/synthetic_youth', boss, { mayPost: true });
  await kid.reload();
  await kid.locator('nav.bottombar').getByRole('button', { name: 'Me', exact: true }).click();
  await kid.getByRole('button', { name: 'Post a song', exact: true }).waitFor();
  await api('DELETE', '/v1/parent/synthetic_youth', boss);
  await kid.reload();
  await kid.locator('nav.bottombar').getByRole('button', { name: 'Songs', exact: true }).click();
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  const parent = await page(boss, 1100);
  await parent.goto(town.url + '/parent');
  await parent.getByText('Someone young you look after', { exact: true }).first().waitFor();
  console.log('Youth browser: shelf, restricted routes, consent, permission, revocation and desktop parent page passed.');
} finally {
  await browser?.close();
  town.stop();
}
