// The owner's screen for who helps, in a real browser over the demo town: giving, stacking and
// taking off, with the password first. Run with Playwright installed, as with authorization-browser.js.
//   node web/test/roles-browser.js [folder for pictures]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { passwordKey } from '../public/js/password.js';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const out = process.argv[2];
if (out) await mkdir(out, { recursive: true });
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
let town;
try {
  town = await start();
  const api = async (who, method, path, payload) => {
    const r = await fetch(`http://127.0.0.1:${town.town}${path}`, { method, headers: { authorization: 'Bearer ' + town.tokens[who], 'content-type': 'application/json' }, body: payload && JSON.stringify(payload) });
    return { status: r.status, body: await r.json() };
  };
  const kaylo = async () => (await api('sots', 'GET', '/v1/admin/editorial/kaylo')).body.person;
  async function open(who, path, viewport = { width: 412, height: 924 }) {
    const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2 });
    await ctx.addInitScript(() => { localStorage.setItem('dvx.grown', 'true'); });
    await ctx.addCookies([{ name: 'deivox', value: town.tokens[who], url: town.url, httpOnly: true }]);
    const page = await ctx.newPage();
    page.on('pageerror', (e) => { throw e; });
    await page.goto(town.url + path);
    return page;
  }
  const look = (page, name) => out && page.screenshot({ path: `${out}/${name}.png`, fullPage: false });
  const saved = (page) => page.waitForResponse((r) => r.request().method() !== 'GET' && /\/v1\/admin\/(editorial|roles)/.test(r.url()));

  // The town's accounts have a stand-in for a password. The owner gets one that can be typed.
  assert.equal((await api('sots', 'POST', '/v1/me/confirm', { key: keyOf('test-pass-123') })).status, 200);
  assert.equal((await api('sots', 'POST', '/v1/me/password', { key: await passwordKey('sots', 'test-pass-123') })).status, 200);
  // What was typed before has run out, so the first switch asks for the password. A wrong one gives nothing.
  await fetch(`http://127.0.0.1:${town.town}/demo/later`, { method: 'POST', body: JSON.stringify({ ms: 2 * 3600_000 }) });
  const p = await open('sots', '/helper/kaylo');
  const role = (name) => p.getByRole('switch', { name });
  await role(/Reviewer.*Hears/).waitFor();
  await look(p, 'social-helper-before');
  await role(/Music Curator/).click();
  const password = p.locator('input[type=password]');
  await password.waitFor();
  await password.fill('not-the-password');
  await p.getByRole('button', { name: 'Go on', exact: true }).click();
  await p.getByRole('dialog').locator('p[style]').waitFor();
  assert.deepEqual((await kaylo()).can, []);
  await password.fill('test-pass-123');
  let answer = saved(p);
  await p.getByRole('button', { name: 'Go on', exact: true }).click();
  assert.equal((await answer).status(), 200);
  await p.waitForFunction(() => [...document.querySelectorAll('[role=switch]')].some((x) => /Music Curator/.test(x.textContent + x.ariaLabel) && x.ariaChecked === 'true'));

  // One more role and a title on top. None brings another.
  for (const name of [/Official Judge/, /Founding Curator/]) {
    answer = saved(p); await role(name).click(); assert.equal((await answer).status(), 200);
  }
  let now = await kaylo();
  assert.deepEqual([now.role, [...now.can].sort(), now.titles], ['user', ['curator', 'judge'], ['founding_curator']]);
  assert.equal(await role(/Reviewer.*Hears/).getAttribute('aria-checked'), 'false');
  // A place in the team next to them: the roles stay.
  answer = saved(p); await p.getByRole('radio', { name: /^Mod/ }).click(); assert.equal((await answer).status(), 200);
  await p.getByText('Comes with being a mod').waitFor();
  now = await kaylo();
  assert.deepEqual([now.role, [...now.can].sort()], ['mod', ['curator', 'judge', 'reviewer']]);
  await p.waitForTimeout(400);
  await look(p, 'social-helper-stacked');
  // One off, the others stay.
  answer = saved(p); await role(/Official Judge/).click(); assert.equal((await answer).status(), 200);
  assert.deepEqual([...(await kaylo()).can].sort(), ['curator', 'reviewer']);
  // Everything off at once, but the title.
  await p.getByRole('button', { name: 'Take everything off' }).click();
  await p.getByRole('button', { name: 'Take it all off' }).click();
  await p.getByText('All of it is off').waitFor();
  now = await kaylo();
  assert.deepEqual([now.role, now.can, now.titles], ['user', [], ['founding_curator']]);

  // Mods and admins without the role: the list says so, and one press puts it right.
  assert.equal((await api('sots', 'PUT', '/v1/admin/editorial/quietstorm', { kind: 'permission', key: 'curator', enabled: false })).status, 200);
  assert.equal((await api('sots', 'POST', '/v1/admin/roles', { handle: 'minaray', role: 'admin' })).status, 200);
  const list = await open('sots', '/helpers');
  await list.getByText('Who picks Featured songs?').waitFor();
  assert.equal(await list.getByRole('button', { name: 'Make curator' }).count(), 1, 'the mod it was taken from is not asked about again');
  await list.waitForTimeout(400);
  await look(list, 'social-helpers-curators');
  answer = saved(list); await list.getByRole('button', { name: 'Make curator' }).click(); assert.equal((await answer).status(), 200);
  await list.getByText('Admin, Music Curator').waitFor();
  assert.equal(await list.getByText('Who picks Featured songs?').count(), 0);

  // An admin gives a place as a mod, and nothing else.
  const admin = await open('minaray', '/helpers');
  await admin.getByText('Quiet Storm').first().waitFor();
  assert.equal(await admin.getByText('Who picks Featured songs?').count(), 0);
  await admin.getByRole('button', { name: 'Change' }).first().click();
  await admin.getByRole('radio', { name: /^Mod/ }).waitFor();
  assert.equal(await admin.getByRole('radio', { name: /^Admin/ }).count(), 0);
  assert.equal(await admin.getByRole('switch').count(), 0);
  assert.equal((await api('minaray', 'GET', '/v1/admin/editorial/kaylo')).status, 403);
  assert.equal((await api('minaray', 'PUT', '/v1/admin/editorial/kaylo', { kind: 'permission', key: 'judge', enabled: true })).status, 403);
  // Someone who only curates has no way into the team's pages.
  assert.equal((await api('kaylo', 'GET', '/v1/admin/team?roles=1')).status, 403);
  const desk = await open('sots', '/helper/quietstorm', { width: 1280, height: 800 });
  await desk.getByRole('switch', { name: /Music Curator/ }).waitFor();
  await look(desk, 'social-helper-desk');
  console.log('Who helps: roles given, stacked and taken off on the website');
} finally {
  await browser.close();
  town?.stop();
}
