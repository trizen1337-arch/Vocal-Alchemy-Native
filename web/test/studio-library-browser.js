// Two synthetic demo accounts; no production or external staging requests.
import assert from 'node:assert/strict';
import { chromium } from 'playwright';
import { start } from './serve.js';
const town = await start();
let browser;
try {
  browser = await chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--no-sandbox', '--enable-unsafe-swiftshader'] });
  const base = 'http://127.0.0.1:' + town.town;
  async function call(who, method, path, body) {
    const r = await fetch(base + path, { method, headers: { authorization: 'Bearer ' + town.tokens[who], 'content-type': 'application/json' }, ...(body ? { body: JSON.stringify(body) } : {}) });
    const value = await r.json();
    assert.ok(r.ok, method + ' ' + path + ': ' + r.status + ' ' + JSON.stringify(value));
    return value;
  }
  const title = 'Synthetic Library Validation';
  const { song } = await call('kaylo', 'POST', '/v1/shared', { title, invite: ['minaray'] });
  const id = song.id;
  async function view(who) {
    const context = await browser.newContext({ viewport: { width: 412, height: 868 } });
    await context.addInitScript(() => { localStorage.setItem('dvx.grown', 'true'); localStorage.setItem('dvx.flag.install', 'true'); });
    const p = await context.newPage();
    await p.goto(town.url + '/dev/as/' + who + '?to=/studio');
    for (const t = Date.now(); !(await p.evaluate(() => import('/js/studio/room.js').then(({ room }) => !!room.ready)).catch(() => false)); await p.waitForTimeout(300)) assert.ok(Date.now() - t < 90_000, 'the studio is ready');
    // Observe exactly the same view-scoped authenticated bridge the WASM list consumes.
    await p.evaluate(async () => {
      const { page } = await import('/js/studio/room.js');
      window.dxLibraryStop = page.watchLibrary(text => { window.dxLibrary = JSON.parse(text); });
    });
    const row = expected => p.waitForFunction(({ id, expected }) => {
      const row = window.dxLibrary?.projects.find(x => x.id === id);
      return row && Object.entries(expected).every(([k, v]) => row[k] === v);
    }, { id, expected }, { timeout: 30000 });
    return { p, context, row };
  }
  const host = await view('kaylo'), guest = await view('minaray');
  await host.row({ title, canOpen: true, presence: '' });
  await guest.row({ title, canOpen: false, presence: '' });
  await call('minaray', 'POST', '/v1/shared/' + id + '/join', {});
  const lease = await call('kaylo', 'POST', '/v1/shared/' + id + '/studio', { token: 'synthetic-library-host' });
  assert.equal(lease.turn, true);
  await guest.row({ title, canOpen: true, presence: 'Kay Lo is in Studio' });
  await host.row({ canOpen: true, presence: '' });
  await guest.context.setOffline(true);
  await guest.p.waitForFunction(() => window.dxLibrary?.status.startsWith('Offline') && window.dxLibrary.projects.length === 0);
  await guest.context.setOffline(false);
  await call('kaylo', 'POST', '/v1/shared/' + id + '/studio/beat', { token: 'synthetic-library-host' });
  await guest.row({ canOpen: true, presence: 'Kay Lo is in Studio' });
  await call('kaylo', 'POST', '/v1/shared/' + id + '/studio/leave', { token: 'synthetic-library-host' });
  await guest.row({ canOpen: true, presence: '' });
  await guest.p.evaluate(async () => { const { session } = await import('/js/core.js'); await session.signout(); });
  await guest.p.waitForFunction(() => window.dxLibrary?.signedIn === false && window.dxLibrary.projects.length === 0);
  console.log('Studio Library: two synthetic accounts, invitation, accepted membership, active editor, offline clearing, reconnection, leave and sign-out passed.');
} finally { await browser?.close(); town.stop(); }
