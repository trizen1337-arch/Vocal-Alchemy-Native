// Opens the site as it is live, signed out and as anyone would, and looks: the
// front page, the rules, and a song in the studio, which stays in this browser.
// It signs in to nothing, joins nothing and posts nothing.
//   node web/test/live.js <address> <folder for pictures> [webkit|chromium|plain]
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';

const [live, out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const chrome = kind !== 'webkit';
const browser = await playwright[chrome ? 'chromium' : 'webkit'].launch(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : kind === 'plain' ? { args: ['--disable-gpu', '--disable-software-rasterizer'] } : {});
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), said = [], failed = [];
let bytes = 0;
page.on('pageerror', (e) => said.push(`error: ${e.message}`));
page.on('console', (m) => { if (m.type() === 'error') said.push(`console: ${m.text().slice(0, 300)}`); });
page.on('response', (r) => { bytes += Number(r.headers()['content-length'] || 0); if (r.status() >= 400) said.push(`${r.status()} ${new URL(r.url()).pathname}`); });
const shot = async (n) => { await page.waitForTimeout(600); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); };
const step = async (n, work) => { try { console.log('LIVE', n, JSON.stringify(await work())); } catch (e) { failed.push(n); console.log('LIVE', n, 'FAILED', e.message.split('\n')[0]); } };
page.setDefaultTimeout(40_000);
await step('webgl', () => page.evaluate(() => !!document.createElement('canvas').getContext('webgl2')));
await step('front page', async () => { const r = await page.goto(live + '/'), h = r.headers(); await page.waitForURL('**/studio'); await page.getByRole('button', { name: 'Feed', exact: true }).click(); await page.getByText('Get heard by people').waitFor(); await shot('front'); return [r.status(), h['cross-origin-embedder-policy'], h['content-security-policy']?.length > 100, await page.evaluate(() => crossOriginIsolated)]; });
await step('rules', async () => { const r = await page.request.get(live + '/rules'); return [r.status(), (await r.text()).length]; });
await step('server', async () => { const r = await page.request.get(live + '/v1/app'); return [r.status(), (await r.text()).slice(0, 160)]; });
await step('another address may not write', async () => { const r = await page.request.post(live + '/v1/login', { headers: { origin: 'https://example.com' }, data: {} }); return r.status(); });
await step('studio', async () => { const t = Date.now(); await page.goto(live + '/studio'); await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 90_000 }); const how = await page.evaluate(() => import('/js/studio/room.js').then(async ({ room }) => { for (let i = 0; i < 200 && !room.ready && !room.failed; i++) await new Promise((r) => setTimeout(r, 100)); return room.failed || (room.ready ? 'ready' : 'still starting'); })), ms = Date.now() - t; await page.waitForTimeout(1500); await shot('studio'); if (kind === 'plain') { if (!/can't draw/.test(how)) throw new Error(`Without graphics it should say so, not: ${how}`); return [ms, how]; } if (how !== 'ready') throw new Error(how); return [ms, how, await page.evaluate(() => !!document.querySelector('#studio.on'))]; });
if (kind !== 'plain') await step('a song', async () => {
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.newSong('First try', null, null, false))); await page.waitForTimeout(3000); await shot('song');
  await page.touchscreen.tap(206, 829); await page.waitForTimeout(3500); await shot('recording');
  const state = await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => [room.controls.state(), room.host.ctx?.state]));
  await page.touchscreen.tap(206, 829); await page.waitForTimeout(2000); await shot('after'); return state;
});
// What came last: people on songs, judges' words, and a beat made from scratch. Nothing of it asks for an account.
await step('collaborators and judges', async () => { const r = await page.request.get(live + '/v1/tags'), f = await page.request.get(live + '/js/tagging.js'), j = await (await page.request.get(live + '/js/judge.js')).text(); if (r.status() !== 401 || f.status() !== 200 || !j.includes('No credit this time')) throw new Error(`${r.status()} ${f.status()}`); return 'there'; });
if (kind !== 'plain') await step('a beat', async () => {
  await page.goto(live + '/'); await page.waitForURL('**/studio'); await page.getByRole('button', { name: 'Feed', exact: true }).click(); await page.getByLabel('Make something').click(); await page.getByText('Make a beat').click();
  const ask = () => page.evaluate(() => import('/js/studio/room.js').then(({ room }) => (room.ready && room.controls ? room.controls.beat() : null)));
  for (const t = Date.now(); ; await page.waitForTimeout(400)) { const b = await ask(); if (b?.split('|')[1] === 'made') { await shot('beat'); if (b.split('|')[2]) throw new Error(b); return b; } if (Date.now() - t > 120_000) throw new Error(`never made: ${b}`); }
});
if (kind !== 'plain') await step('draw notes', async () => {
  await page.goto(live + '/studio'); await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await page.waitForTimeout(1500);
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.newSong('Second try', null, null, false))); await page.waitForTimeout(3500);
  for (const [x, y, wait] of [[216, 536, 3500], [388, 82, 1500], [366, 82, 1500], [206, 487, 1500]]) { await page.touchscreen.tap(x, y); await page.waitForTimeout(wait); }
  const alive = await Promise.race([page.evaluate(() => 1), new Promise((ok) => setTimeout(() => ok(0), 12_000))]); if (!alive) throw new Error('the page is stuck');
  await page.touchscreen.tap(200, 440); await shot('notes'); return 'alive';
});
await step('barvis', async () => {
  await page.goto(live + '/'); await page.waitForURL('**/studio'); await page.getByRole('button', { name: 'Feed', exact: true }).click(); await page.getByLabel('Make something').click(); await page.getByText('Ask Barvis').click(); await page.getByText("Let's go record").waitFor();
  const box = page.getByRole('dialog').getByRole('textbox'), ask = async (l) => { await box.fill(l); await box.press('Enter'); };
  await ask('how do i tune my voice'); await page.getByText('Tune your voice', { exact: true }).waitFor(); await shot('barvis');
  // One that only his trained part gets, so his table came along.
  await ask('plugged in a usb mic and its not picking it up'); await page.getByText('Plug it in with a USB-C cable').waitFor(); await ask('follow kaylo'); await page.getByText('That one is yours to tap').waitFor(); return 'answers';
});
for (const s of [...new Set(said)].slice(0, 15)) console.log('LIVE said', s);
await browser.close();
process.exit(failed.length ? 1 : 0);
