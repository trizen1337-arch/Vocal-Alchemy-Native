// The picture lessons on the website: no way there while they are off, and a finger, a button or a key goes through them.
// The studio's list of files is made up here from the app's own, so this runs without the studio being built.
//   node test/lessons-browser.js chromium /tmp/look
// The pictures it takes are printed by tools/contact_sheet.py.
import assert from 'node:assert/strict';
import { readFile, readdir } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const playwright = createRequire(import.meta.url)('playwright'), [kind = 'chromium', out] = process.argv.slice(2);
const from = path.join(path.dirname(fileURLToPath(import.meta.url)), '../../app/src/main/assets/lessons');
const files = (await readdir(from, { recursive: true })).filter((f) => f.includes('.')), all = JSON.parse(await readFile(path.join(from, 'lessons.json'), 'utf8')), lessons = all.groups.flatMap((g) => g.lessons);
const browser = await playwright[kind].launch({ executablePath: process.env.BROWSER_AT }), town = await start();
try {
  const phone = async (on, who = 'sots', viewport) => {
    const ctx = await browser.newContext({ ...playwright.devices[kind === 'webkit' ? 'iPhone 13' : 'Pixel 7'], serviceWorkers: 'block', ...(viewport && { viewport }) });
    await ctx.addInitScript((yes) => { localStorage.setItem('dvx.grown', 'true'); if (yes) localStorage.setItem('dvx.lessons', 'true'); }, on);
    if (who) await ctx.addCookies([{ name: 'deivox', value: town.tokens[who], url: town.url, httpOnly: true }]);
    await ctx.route('**/studio/assets.json', (r) => r.fulfill({ json: files.map((f) => [`lessons/${f}`, 1, 0, 'x']) }));
    await ctx.route('**/studio/a/x/lessons/**', async (r) => r.fulfill({ body: await readFile(path.join(from, new URL(r.request().url()).pathname.split('/lessons/')[1])), contentType: r.request().url().endsWith('json') ? 'application/json' : 'image/webp' }));
    const p = await ctx.newPage(); p.setDefaultTimeout(20_000); p.wrong = []; p.on('pageerror', (e) => p.wrong.push(e.message));
    p.shot = async (n) => { if (out) { await p.evaluate(() => document.fonts.ready); await p.waitForTimeout(500); await p.screenshot({ path: `${out}/social-web-lessons-${n}-${kind}.png` }); } };
    return p;
  };
  assert.equal(all.on, false, 'off until the owner says so');
  const off = await phone(false);
  await off.goto(`${town.url}/settings`); await off.getByText('Report a problem').waitFor(); await off.waitForLoadState('networkidle');
  assert.equal(await off.getByText('How to use Deivox, in pictures').count(), 0);
  await off.goto(`${town.url}/lessons`); await off.getByText('Nothing here').waitFor(); assert.deepEqual(off.wrong, []);

  const p = await phone(true);
  await p.goto(`${town.url}/settings`); await p.getByText('How to use Deivox, in pictures').click();
  await p.getByText('Each one is a few taps').waitFor(); assert.equal(await p.locator('.lessonrow').count(), lessons.length); await p.shot('list');
  const first = lessons[0], at = (n, l = first) => p.getByText(`Step ${n} of ${l.steps.length}`, { exact: true }).waitFor();
  await p.locator('.lessonrow').first().click(); await at(1);
  const seen = () => p.locator('.lessonsteps img').evaluateAll((l) => l.every((i) => i.complete && i.naturalWidth > 100)); for (let i = 0; i < 50 && !(await seen()); i++) await p.waitForTimeout(100); assert.ok(await seen(), 'every picture is there');
  await p.shot('step');
  // The whole picture stands between the words and the buttons, and nothing hangs over the side.
  const fit = await p.evaluate(() => { const i = document.querySelector('.lessonsteps img').getBoundingClientRect(), b = document.querySelector('.lessonnext').getBoundingClientRect(); return [i.height > 250, i.bottom <= b.top + 1, document.documentElement.scrollWidth <= innerWidth]; }); assert.deepEqual(fit, [true, true, true]);
  await p.getByRole('button', { name: 'Next', exact: true }).click(); await at(2);
  await p.locator('.lessonsteps').evaluate((r) => { r.scrollTo({ left: 2 * r.clientWidth, behavior: 'instant' }); }); await at(3);
  await p.locator('.lessonsteps').press('ArrowLeft'); await at(2);
  await p.getByRole('button', { name: 'Back', exact: true }).last().click(); await at(1);
  for (let n = 2; n <= first.steps.length; n++) { await p.getByRole('button', { name: 'Next', exact: true }).click(); await at(n); }
  await p.shot('last');
  await p.getByRole('button', { name: 'Next lesson' }).click(); await at(1, lessons[1]); await p.getByRole('heading', { name: lessons[1].steps[0].say }).waitFor();
  await p.locator('.topbar').last().getByRole('button', { name: 'Back' }).click(); await p.getByText('Each one is a few taps').waitFor();
  assert.equal(await p.locator('.lessonno.done').count(), 1); await p.shot('list-done');
  assert.deepEqual(p.wrong, []);

  // Without an account, and on a wide screen.
  const q = await phone(true, null, { width: 1280, height: 800 });
  await q.goto(`${town.url}/lessons/2`); await q.getByRole('heading', { name: lessons[1].steps[0].say }).waitFor(); await q.shot('desk'); assert.deepEqual(q.wrong, []);
  console.log('DID lessons', kind, lessons.length, 'lessons', files.length - 2, 'pictures');
} finally { await browser.close(); town.stop(); }
