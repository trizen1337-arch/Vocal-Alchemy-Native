// Barvis inside a song on the website: he turns a track up by one step of Undo,
// opens what was asked for, leaves the song for a place outside it, and steps
// that need a song wait until it stands there.
//   node web/test/barvis-song.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { seed, song, takes } from './demosong.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch({ executablePath: process.env.BROWSER_AT, ...(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--use-angle=swiftshader', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream'] } : {}) });
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), wrong = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 8).join(' | ')}`));
page.setDefaultTimeout(60_000);
const shot = async (n) => { await page.waitForTimeout(500); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const tap = async (x, y, wait = 800) => { await page.touchscreen.tap(x, y); await page.waitForTimeout(wait); };
const ROOT = '/Documents/VocalAlchemyAlpha';
const saved = async (name) => JSON.parse(await studio(async (room, p) => { await room.host.store.need(p); return new TextDecoder().decode(await room.host.store.bytes(p)); }, `${ROOT}/${name}/project.json`));
const until = async (what, ok) => { for (const t0 = Date.now(); !(await ok()); await page.waitForTimeout(300)) assert.ok(Date.now() - t0 < 25_000, what); };
const ask = async (line) => { await page.keyboard.type(line, { delay: 15 }); await page.keyboard.press('Enter'); await page.waitForTimeout(1200); };
const open = async () => { await tap(388, 28); await tap(310, 451, 1500); };
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor(); await page.evaluate(seed, { song, takes });
  // From outside: a new song, and its tempo once it stands there.
  await page.goto(town.url); await page.getByLabel('Make something').click(); await page.getByText('Ask Barvis').click(); await page.getByText("Let's go record").waitFor();
  const box = page.getByRole('dialog').getByRole('textbox'); await box.fill('what do i do next'); await box.press('Enter'); await page.getByText('You were working on “Demo Song”').waitFor();
  await box.fill('new song, 92 bpm'); await box.press('Enter');
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await page.waitForTimeout(5000); await shot('barvis-opened');
  const name = (await studio((room, root) => room.host.store.list(root), ROOT)).find((n) => !n.startsWith('.') && n !== 'Demo Song'); assert.ok(name, 'a new song');
  await until('the tempo waited for the song', async () => Math.abs((await saved(name)).tempoBpm - 92) < 0.01); console.log('DID start a song and set its tempo');
  const was = await saved(name);
  await tap(388, 28); await shot('barvis-row'); await tap(310, 451, 2500); await shot('barvis-in-song');
  assert.equal(await studio((room) => room.controls.barvis()), true, 'he hears with his table here, too');
  await ask('how do i tune my voice'); await shot('barvis-in-song-how');
  // Beside the microphone, where the browser has one that writes speech down.
  // Close the docked explanation and reopen from the dedicated Studio button.
  await tap(76, 28); await tap(76, 28);
  await ask('turn the voice up'); await shot('barvis-in-song-did');
  await until('the voice is 3 dB louder', async () => { const now = await saved(name); return now.tracks.filter((t, i) => t.gain > was.tracks[i].gain * 1.35).length > 0; });
  const now = await saved(name); console.log('DID turn up', now.tracks.filter((t, i) => t.gain !== was.tracks[i].gain).map((t) => t.name).join(', '));
  // And out of it.
  await open(); await ask('open the charts'); await page.waitForURL(/charts\/songs/, { timeout: 20_000 }); await page.getByText('Top charts').waitFor(); await shot('barvis-out'); console.log('DID leave for the charts');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('barvis-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
