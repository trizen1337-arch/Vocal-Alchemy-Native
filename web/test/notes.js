// Drawing notes by hand, in a real browser: the page goes on answering, a tap
// makes a note, and it is there again when the notes are opened anew.
//   node web/test/notes.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const branded = ['chrome', 'msedge'].includes(kind);
const browser = await playwright[branded ? 'chromium' : kind].launch({ ...(branded ? { channel: kind } : {}), executablePath: process.env.BROWSER_AT, ...(branded || kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--use-angle=swiftshader', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream'] } : {}) });
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), wrong = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 8).join(' | ')}`));
page.setDefaultTimeout(60_000);
// A page that hangs can't be asked anything, so nobody waits for it for long.
const soon = (what, p, ms = 15_000) => { let t; return Promise.race([p, new Promise((_, no) => { t = setTimeout(() => no(new Error(`the page is stuck: ${what}`)), ms); })]).finally(() => clearTimeout(t)); };
const shot = async (n) => { await page.waitForTimeout(500); await soon(n, page.screenshot({ path: path.join(out, `web-${n}.png`) })); console.log('SHOT', n); };
const studio = (f, ...x) => soon('asking the studio', page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`));
const tap = async (x, y, wait = 800) => { await soon(`a tap at ${x}, ${y}`, page.touchscreen.tap(x, y)); await page.waitForTimeout(wait); };
const ROOT = '/Documents/VocalAlchemyAlpha';
const allNotes = async () => (await studio(async (room, root) => {
  const all = []; for (const n of room.host.store.list(root)) { const p = `${root}/${n}/project.json`; if (n.startsWith('.') || !room.host.store.kind(p)) continue; await room.host.store.need(p); all.push(new TextDecoder().decode(await room.host.store.bytes(p))); } return all;
}, ROOT)).flatMap((t) => JSON.parse(t).patterns ?? []).flatMap((p) => p.notes ?? []).map(([tick, length, pitch, velocity]) => ({ tick, length, pitch, velocity }));
const notes = async () => (await allNotes()).length;
// A note can be in the saved song a frame before it is on the screen, and on a slow machine a frame is long.
// The next click is a person's, on what they see: so the screen is drawn first.
const drawn = () => soon('drawing', page.evaluate(() => new Promise((ok) => requestAnimationFrame(() => requestAnimationFrame(ok)))));
const until = async (what, ok) => { for (const t0 = Date.now(); !(await ok()); await page.waitForTimeout(300)) assert.ok(Date.now() - t0 < 20_000, what); await drawn(); };
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/`);
  await page.getByLabel('Make something').click(); await page.getByText('Record', { exact: true }).first().click();
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await page.waitForTimeout(6000);
  await tap(34, 536, 1200); await tap(250, 507, 3000); await tap(388, 82, 1500); await tap(366, 82, 1200); await shot('notes-none');
  await tap(206, 487, 1500);
  assert.equal(await soon('after “Draw notes”', page.evaluate(() => 1)), 1); await shot('notes-new');
  await tap(200, 440); await tap(300, 520); await shot('notes-drawn');
  await until('two notes were drawn', async () => (await notes()) === 2);
  console.log('DID draw two notes');
  // Real mouse events on the shared canvas: delete exactly one note, do not
  // create notes with an empty secondary click, then wheel through pitches.
  const original = await allNotes();
  await page.mouse.click(300, 520, { button: 'right' });
  await until('secondary click deleted exactly one note', async () => (await notes()) === 1);
  const remaining = await allNotes();
  const removed = original.find((n) => !remaining.some((r) => r.tick === n.tick && r.pitch === n.pitch));
  assert.ok(removed, 'one specific note was removed');
  await page.mouse.click(300, 520, { button: 'right' });
  await page.waitForTimeout(800);
  assert.equal(await notes(), 1, 'empty secondary click leaves the score unchanged');
  await page.mouse.click(300, 520);
  await until('left click drew the note again', async () => (await notes()) === 2);
  await page.mouse.move(300, 520);
  await page.mouse.wheel(0, 120);
  await page.waitForTimeout(400);
  await page.mouse.click(300, 520);
  await until('wheel moved to a different pitch', async () => (await notes()) === 3);
  const added = (await allNotes()).find((n) => !original.some((o) => o.tick === n.tick && o.pitch === n.pitch));
  assert.ok(added && added.pitch < removed.pitch, 'wheel down moves to lower pitches');
  await page.mouse.click(300, 520, { button: 'right' });
  await until('secondary click deletes after scrolling', async () => (await notes()) === 2);
  await page.mouse.wheel(0, -120);
  console.log('DID scroll and delete with the mouse');
  // Away and back: a part that has notes, opened for the first time again.
  await tap(131, 27, 1200); await shot('notes-on-the-timeline'); await tap(181, 27, 1500); await tap(366, 82, 1500);
  assert.equal(await soon('opening notes that are there', page.evaluate(() => 1)), 1); await shot('notes-again');
  assert.equal(await notes(), 2); console.log('DID open them again');
  // And on its side.
  await page.setViewportSize({ width: 868, height: 412 }); await page.waitForTimeout(900); await shot('notes-landscape');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('notes-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
// A browser with a stuck page in it doesn't close by itself.
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
