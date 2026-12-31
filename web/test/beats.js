// "Make a beat" in a real browser: a number is the same beat as in the app, to
// the last hit, and one is made, mixed, heard and opened as a song.
//   node web/test/beats.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir, readFile } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), wrong = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 8).join(' | ')}`));
page.setDefaultTimeout(60_000);
const shot = async (n) => { await page.waitForTimeout(500); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const beat = async () => { const t = await studio((room) => (room.ready && room.controls ? room.controls.beat() : null)); if (!t) return null; const [name, state, error, at] = t.split('|'); return { name, state, error, at: +at }; };
const made = async (what) => { const t0 = Date.now(); for (;;) { const b = await beat(); if (b?.state === 'made') { assert.equal(b.error, ''); console.log(`DID ${what}: ${b.name} in ${Date.now() - t0} ms`); return b; } assert.ok(Date.now() - t0 < 180_000, `${what} takes for ever: ${JSON.stringify(b)}`); await page.waitForTimeout(100); } };
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/`);
  // As on a phone that had the studio before an update: the old sounds are still kept there, under the old names.
  // The site itself starts its service worker only away from localhost, so it's started here.
  await page.evaluate(async () => { await navigator.serviceWorker.register('/sw.js'); await navigator.serviceWorker.ready; for (let i = 0; !navigator.serviceWorker.controller; i++) { if (i > 100) throw new Error('no service worker'); await new Promise((r) => setTimeout(r, 50)); }
    const c = await caches.open('deivox-1'); for (const p of ['/studio/kits/index.json', '/studio/starter.sf2.0', '/studio/starter.sf2.1', '/studio/kits/trap-1/00.wav']) await c.put(p, new Response('[]')); });
  // From the big +, as a person would.
  const t0 = Date.now();
  await page.getByLabel('Make something').click();
  await shot('beat-menu');
  await page.getByText('Make a beat').click();
  while (!(await beat())) { assert.ok(Date.now() - t0 < 90_000, 'the page never opened'); await page.waitForTimeout(200); }
  console.log(`DID open in ${Date.now() - t0} ms`);
  const first = await made('the first'); await shot('beat');
  await page.waitForTimeout(1500);
  const later = await beat(); assert.ok(later.at > first.at, `it plays: ${first.at}, ${later.at}`);

  const lines = (await readFile(new URL('../../app/src/test/resources/beats.txt', import.meta.url), 'utf8')).split('\n').filter((l) => l && !l.startsWith('#')).map((l) => l.split(' = '));
  assert.ok(lines.length > 70);
  const here = await studio((room, all) => all.map(([w]) => { const [style, seed, variant, melody, drums, length] = w.split(' '); return room.controls.beatPrint(style, +seed, +variant, +melody, +drums, length === 'Short'); }), lines);
  const other = lines.map(([what, print], i) => [what, print, here[i]]).filter(([, a, b]) => a !== b);
  assert.equal(other.length, 0, `other beats than in the app: ${other.length} of ${lines.length}, ${JSON.stringify(other.slice(0, 4))}`);
  console.log(`DID compare ${lines.length} beats with the app's: all the same`);
  const next = (await readFile(new URL('../../app/src/test/resources/beats-v2.txt', import.meta.url), 'utf8')).split('\n').filter((l) => l && !l.startsWith('#')).map((l) => l.split(' => '));
  assert.ok(next.length >= 200);
  const web2 = await studio((room, all) => all.map(([t]) => room.controls.beatText(t)), next);
  const odd = next.map(([t, print], i) => [t, print, web2[i]]).filter(([, a, b]) => a !== b);
  assert.equal(odd.length, 0, `other beats of the new maker than in the app: ${odd.length} of ${next.length}, ${JSON.stringify(odd.slice(0, 4))}`);
  console.log(`DID compare ${next.length} beats of the new maker with the app's: all the same`);

  // Where they are on the page, in points: Close variation, then New melody.
  const tap = (x, y) => page.touchscreen.tap(x, y);
  await tap(304, 457); await page.waitForTimeout(150);
  const close = await made('a close variation'); assert.equal(close.name, `${first.name} v2`);
  await tap(108, 543); await page.waitForTimeout(150); await made('another melody'); await shot('beat-melody');
  // What can be turned is folded away below; every part of it is looked at.
  await tap(206, 668); await page.mouse.move(206, 600);
  for (const n of [1, 2, 3, 4]) { await page.mouse.wheel(0, 640); await shot(`beat-shape-${n}`); }
  await page.mouse.wheel(0, -9000); await page.waitForTimeout(300);
  const songs = () => studio((room) => room.host.store.list('/Documents/VocalAlchemyAlpha'));
  const had = await songs().catch(() => []);
  await tap(304, 832);
  for (const t1 = Date.now(); await beat(); await page.waitForTimeout(200)) assert.ok(Date.now() - t1 < 60_000, 'it never opened as a song');
  await page.waitForTimeout(2500); await shot('beat-opened');
  const now = (await songs()).filter((n) => !had.includes(n) && !n.startsWith('.')); assert.deepEqual(now, [close.name]);
  const song = JSON.parse(await studio(async (room, p) => { await room.host.store.need(p); return new TextDecoder().decode(await room.host.store.bytes(p)); }, `/Documents/VocalAlchemyAlpha/${close.name}/project.json`));
  assert.ok(song.tracks.length >= 5 && song.tracks.length <= 8, `${song.tracks.length} tracks`); assert.ok(song.tracks.every((t) => t.clips.length && t.part), 'every track knows its part');
  assert.ok(song.tracks.some((t) => Math.abs(t.gain - 0.7) > 0.01 && Math.abs(t.gain - 0.8) > 0.01), 'mixed');
  console.log('DID open it as a song:', song.tracks.map((t) => `${t.name} ${t.part} ${t.gain.toFixed(2)}`).join(', '));
  await page.waitForTimeout(1000);
  const kept = await page.evaluate(async () => (await (await caches.open('deivox-1')).keys()).map((r) => new URL(r.url).pathname).filter((p) => /^\/studio\/(kits|starter)/.test(p)));
  assert.deepEqual(kept, [], 'the old ones are gone');

  // The next one is shared as a beat: its form opens, filled in, and the song stays in the studio.
  await page.goto(`${town.url}/`); await page.getByLabel('Make something').click(); await page.getByText('Make a beat').click();
  while (!(await beat())) await page.waitForTimeout(200);
  const third = await made('one to share'); await shot('beat-share'); await tap(108, 832);
  await page.waitForURL('**/post-beat**'); await page.getByText('I made it, or I may share it').waitFor(); await shot('beat-shared');
  assert.equal(await page.getByLabel('Name', { exact: true }).inputValue(), third.name); assert.match(await page.getByLabel('Tempo', { exact: true }).inputValue(), /^\d{2,3}$/); assert.ok(await page.getByLabel('Key', { exact: true }).inputValue());
  // It goes up, and what the beat maker wrote down about it goes along.
  await page.getByText('I made it, or I may share it').click(); await page.getByRole('button', { name: 'Share it' }).click();
  await page.waitForURL('**/beat/e_**', { timeout: 240_000 }); await shot('beat-up');
  const { made: said } = await page.evaluate(async () => (await (await import('/js/core.js')).api.get(`/v1/beats/${location.pathname.split('/').pop()}/music`)).music);
  assert.match(said?.recipe || '', /^deivox-beat 2;style=/); assert.match(said.by, /^beat maker/); console.log('DID share it with its note:', said.recipe);
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('beat-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
process.exit(0);
