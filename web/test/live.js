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
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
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
// The test app goes straight to the test server, not through the website.
if (live.includes('deivox-staging')) await step('the test app\'s server', async () => { const at = live.replace('deivox-staging', 'deivox-social-staging'), r = await page.request.get(at + '/v1/health'), f = await page.request.get(at + '/v1/features'); if (r.status() !== 200) throw new Error(`${r.status()}`); return [r.status(), await f.json()]; });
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
await step('cyphers and the new shelves', async () => { const r = await page.request.get(live + '/v1/cyphers'), f = await (await page.request.get(live + '/js/cyphers.js')).text(), d = await (await page.request.get(live + '/js/discover.js')).text(); if (r.status() !== 401 || !f.includes('Record my verse') || !d.includes('First listens')) throw new Error(`${r.status()}`); return 'there'; });
await step('collabs', async () => { const r = await page.request.get(live + '/v1/shared'), f = await (await page.request.get(live + '/js/collabs.js')).text(), d = await (await page.request.get(live + '/js/discover.js')).text(); if (r.status() !== 401 || !f.includes('Everyone adds what they want') || !d.includes('/collabs?tab=0')) throw new Error(`${r.status()}`); return 'there'; });
if (kind !== 'plain') await step('the plus', async () => {
  await page.goto(live + '/studio');
  for (const t = Date.now(); !(await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => !!(room.ready && room.controls))).catch(() => false)); await page.waitForTimeout(500)) if (Date.now() - t > 90_000) throw new Error('the studio never got ready');
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.newSong('Plus try', null, null, false))); await page.waitForTimeout(3500);
  await page.touchscreen.tap(34, 536); await page.waitForTimeout(1200); await shot('plus');
  const [c] = await Promise.all([page.waitForEvent('filechooser', { timeout: 20_000 }), page.touchscreen.tap(110, 790)]); return c.isMultiple() ? 'takes several files' : 'takes only one';
});
// A phone that had the studio before: the old sounds lie in its cache under their old names.
if (kind !== 'plain') await step('as a returning phone', () => page.evaluate(async () => { await navigator.serviceWorker.ready; const c = await caches.open('deivox-1'); for (const p of ['/studio/kits/index.json', '/studio/starter.sf2.0', '/studio/starter.sf2.1']) await c.put(p, new Response('[]')); return 'old ones put in'; }));
if (kind !== 'plain') await step('a beat', async () => {
  await page.goto(live + '/'); await page.waitForURL('**/studio'); await page.getByRole('button', { name: 'Feed', exact: true }).click(); await page.getByLabel('Make something').click(); await page.getByText('Make a beat').click();
  const ask = () => page.evaluate(() => import('/js/studio/room.js').then(({ room }) => (room.ready && room.controls ? room.controls.beat() : null)));
  for (const t = Date.now(); ; await page.waitForTimeout(400)) { const b = await ask(); if (b?.split('|')[1] === 'made') { await shot('beat'); if (b.split('|')[2]) throw new Error(b); await page.waitForTimeout(3000); return [b, await page.evaluate(async () => (await (await caches.open('deivox-1')).keys()).filter((r) => /studio\/(kits|starter)/.test(r.url)).length + ' old ones left')]; } if (Date.now() - t > 120_000) throw new Error(`never made: ${b}`); }
});
// The app, the way a phone gets it: whole and the right one, and going on in the middle after a break.
if (kind === 'plain') await step('the app', async () => {
  const about = await (await fetch(live + '/get.json')).json(), middle = Math.floor(about.bytes / 2), at = `${live}/v1/app/${about.file}`;
  const all = await fetch(at), bytes = Buffer.from(await all.arrayBuffer()), print = (await import('node:crypto')).createHash('sha256').update(bytes).digest('hex');
  const rest = await fetch(at, { headers: { range: `bytes=${middle}-${middle + 999}` } }), part = Buffer.from(await rest.arrayBuffer());
  if (print !== about.sha256 || bytes.length !== about.bytes || rest.status !== 206 || !part.equals(bytes.subarray(middle, middle + 1000))) throw new Error(`${all.status} ${bytes.length} ${print} ${rest.status} ${part.length}`);
  return [about.name, all.headers.get('content-type'), all.headers.get('content-disposition'), bytes.length, 'the right print', rest.headers.get('content-range')];
});
// The website is the one built from this app, and has the question for the house rules in it.
if (kind === 'plain') await step('this version', async () => {
  const wants = /versionName\s*=\s*"([^"]+)"/.exec(await (await import('node:fs/promises')).readFile(new URL('../../app/build.gradle.kts', import.meta.url), 'utf8'))[1];
  const has = /VERSION = '([^']+)/.exec(await (await page.request.get(`${live}/js/version.js`)).text())?.[1], rules = await page.request.get(live + '/v1/community-rules');
  if (has !== wants || rules.status() !== 200) throw new Error(`${has}, not ${wants}; house rules ${rules.status()}`);
  return [has, await rules.json()];
});
for (const s of [...new Set(said)].slice(0, 15)) console.log('LIVE said', s);
await browser.close();
process.exit(failed.length ? 1 : 0);
