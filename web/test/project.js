// A song into a project file in one browser and out of it in another, then the
// same with a file from the Android app: every byte of its sound, everything of
// the song, and files that are cut off or not one at all.
//   node web/test/project.js <folder for pictures> [webkit|chromium] [file of an app-made project]
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { MORE, SHARE, line, mine } from './songs.js';
import { seed, song, takes } from './demosong.js';

const [out, kind = 'webkit', fromApp = path.join(import.meta.dirname, 'from-the-app.deivox')] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), ROOT = '/Documents/VocalAlchemyAlpha';
const browser = await playwright[kind].launch({ ...(process.env.CHROME ? { executablePath: process.env.CHROME } : {}), ...(kind === 'chromium' ? { args: ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {}) });
const said = [];

async function phone(name, songs) {
  const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 1, hasTouch: true, acceptDownloads: true }), page = await ctx.newPage();
  page.setDefaultTimeout(60_000); await ctx.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); } catch { /* not a page */ } });
  page.on('pageerror', (e) => said.push(`${name}: ${e.message}`));
  page.on('console', (m) => m.type() === 'error' && !/401|favicon|WebGL|GPU stall|interactive-widget/.test(m.text()) && said.push(`${name}: ${m.text().slice(0, 500)}`));
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor();
  // One clip as loud as the editor lets it be: that has to travel as well.
  const loud = { ...song, tracks: song.tracks.map((t, i) => (i === 0 ? { ...t, clips: t.clips.map((c, k) => (k === 0 ? { ...c, gain: 501 } : c)) } : t)) };
  if (songs) await page.evaluate(seed, { song: loud, takes });
  await page.goto(`${town.url}/studio`);
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 60_000 }); await page.waitForTimeout(2000);
  const it = {
    page,
    shot: async (n) => { await page.waitForTimeout(400); await page.screenshot({ path: path.join(out, `web-project-${n}.png`) }); },
    // Places in the app's own pictures, 400 points across.
    tap: async (x, y, wait = 800) => { await page.touchscreen.tap(x * 1.03, y * 1.03); await page.waitForTimeout(wait); },
    /** The first song's row opened, and Share in it. */
    share: async (n) => { await mine(page); await page.touchscreen.tap(...MORE); await page.waitForTimeout(800); await it.shot(n); await page.touchscreen.tap(...SHARE); await line(page, true); await page.waitForTimeout(1500); },
    /** Where the one violet button at least this wide is, from [top] down: the list's chosen filter is violet as well. */
    button: async (wide = 240, top = 0) => {
      const png = (await page.screenshot()).toString('base64');
      return page.evaluate(async ([b64, wide, top]) => {
        const bmp = await createImageBitmap(await (await fetch('data:image/png;base64,' + b64)).blob()), c = document.createElement('canvas');
        c.width = bmp.width; c.height = bmp.height; const g = c.getContext('2d'); g.drawImage(bmp, 0, 0);
        const d = g.getImageData(0, 0, c.width, c.height).data, rows = [];
        let left = c.width, right = 0;
        for (let y = top; y < c.height; y++) { let n = 0, l = c.width, r = 0; for (let x = 0; x < c.width; x += 4) { const i = (y * c.width + x) * 4; if (d[i] > 150 && d[i] < 175 && d[i + 1] > 130 && d[i + 1] < 165 && d[i + 2] > 240) { n++; l = Math.min(l, x); r = x; } } if (n * 4 > wide) { rows.push(y); left = Math.min(left, l); right = Math.max(right, r); } }
        return rows.length > 20 ? { x: (left + right) / 2, y: (rows[0] + rows[rows.length - 1]) / 2, high: rows[rows.length - 1] - rows[0] } : null;
      }, [png, wide, top]);
    },
    main: async (what, wait = 60_000) => {
      const end = Date.now() + wait; let b = null;
      while (!b && Date.now() < end) { b = await it.button(); if (!b) await page.waitForTimeout(300); }
      if (!b) { await it.shot(`${name}-no-button`); throw new Error(`${name}: no button for “${what}”`); }
      return b;
    },
    songs: () => page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => room.host.store.list(d).filter((n) => !n.startsWith('.'))), ROOT),
    file: async (p) => Buffer.from(await page.evaluate((p) => import('/js/studio/room.js').then(async ({ room }) => { const b = await room.host.store.bytes(p); let t = ''; for (let i = 0; i < b.length; i += 32768) t += String.fromCharCode(...b.subarray(i, i + 32768)); return btoa(t); }), p), 'base64'),
    audio: (s) => page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => room.host.store.list(d)), `${ROOT}/${s}/audio`),
    open: async (file) => {
      // With no song yet it is one of the two small buttons at the bottom, else in the menu over New song. On a busy machine
      // the box before it may still be going, or its menu coming, when it is tapped: then all of it again, from where things are now.
      let chooser = null;
      for (let i = 0; !chooser && i < 5; i++) {
        if (i) { await page.touchscreen.tap(4, 400); await page.waitForTimeout(1000); }
        // Nothing of their own, but something shared with them: that is the list as well.
        const b = await it.button(80, 200), empty = !b && !(await it.songs().catch(() => [])).length;
        if (!empty && !b) continue;
        if (empty) { await page.waitForTimeout(1500); await it.shot('empty'); } else { await page.touchscreen.tap(b.x, b.y); await page.waitForTimeout(900 + 600 * i); }
        const coming = page.waitForEvent('filechooser', { timeout: 6_000 }).catch(() => null);
        await page.touchscreen.tap(...(empty ? [109, 770] : [b.x, b.y - b.high / 2 - 32]));
        chooser = await coming;
      }
      assert.ok(chooser, 'New song opens a file');
      await chooser.setFiles(file);
    },
  };
  return it;
}
const sha = (b) => createHash('sha256').update(b).digest('hex');
let failed = null;
try {
  const a = await phone('a', true);
  await a.share('row');
  let b = await a.main('Make the file'); await a.shot('asking');
  await a.page.touchscreen.tap(b.x, b.y);
  await a.page.waitForTimeout(1500); b = await a.main('Send it'); await a.shot('made');
  const down = a.page.waitForEvent('download', { timeout: 20_000 });
  await a.page.touchscreen.tap(b.x, b.y + 62);
  const got = await down, file = path.join(out, 'from-the-site.deivox');
  await got.saveAs(file);
  const bytes = await readFile(file);
  console.log('DID make', got.suggestedFilename(), bytes.length);
  assert.equal(got.suggestedFilename(), 'Demo Song.deivox');
  console.log('DID', execFileSync('unzip', ['-t', file]).toString().trim().split('\n').slice(-2).join(' | '));
  const text = JSON.parse(execFileSync('unzip', ['-p', file, 'manifest.json'], { maxBuffer: 1e8 }).toString());
  for (const f of text.files) assert.equal(sha(execFileSync('unzip', ['-p', file, f.path], { maxBuffer: 1e9 })), f.sha256, f.path);
  // What the song uses, and nothing about the box it was recorded with.
  assert.ok(!JSON.stringify(text).includes('142605_t2') === false && !execFileSync('unzip', ['-p', file, 'project.json']).toString().includes('M-Track'));

  const c = await phone('b', false);
  await c.open(file);
  await c.page.waitForTimeout(1500); b = await c.main('Open it'); await c.shot('opened');
  assert.deepEqual(await c.songs(), ['Demo Song']);
  const there = JSON.parse(await c.file(`${ROOT}/Demo Song/project.json`)), here = JSON.parse(await a.file(`${ROOT}/Demo Song/project.json`));
  const plain = (s) => ({ ...s, clickEnabled: 0, countInBars: 0, micBoostDb: 0, takeOrigins: 0, tracks: s.tracks.map((t) => ({ ...t, inputDevice: 0, inputMode: 0, armed: 0, monitor: 0 })), master: { ...s.master, inputDevice: 0, inputMode: 0 } });
  assert.deepEqual(plain(there), plain(here));
  assert.ok(there.tracks.every((t) => !t.armed && !t.monitor && (t.kind || t.inputDevice === 'mic')));
  for (const n of await c.audio('Demo Song')) assert.equal(sha(await c.file(`${ROOT}/Demo Song/audio/${n}`)), sha(await a.file(`${ROOT}/Demo Song/audio/${n}`)), n);
  console.log('DID open it elsewhere, the same', (await c.audio('Demo Song')).length, 'recordings');
  await c.page.touchscreen.tap(b.x, b.y); await c.page.waitForTimeout(3000); await c.shot('open-song');
  assert.equal(await c.page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.state())), 'song');
  // It is still there after the browser was closed.
  await c.page.goto(`${town.url}/studio`); await c.page.waitForFunction(() => document.querySelector('#studio.on')); await c.page.waitForTimeout(2000);
  assert.deepEqual(await c.songs(), ['Demo Song']);

  // The same again stays one song.
  await c.open(file); await c.page.waitForTimeout(1500); b = await c.main('Open it'); await c.shot('already');
  assert.deepEqual(await c.songs(), ['Demo Song']);
  await c.page.touchscreen.tap(b.x, b.y + 57); await c.page.waitForTimeout(700);
  // One that was cut off, and one that never was one.
  for (const [n, bad] of [['cut', bytes.subarray(0, bytes.length / 2)], ['else', Buffer.from('RIFF nothing')], ['bit', Buffer.from(bytes).fill(7, bytes.length >> 1, (bytes.length >> 1) + 2)]]) {
    const f = path.join(out, `${n}.deivox`); await writeFile(f, bad);
    await c.open(f); await c.page.waitForTimeout(1500); b = await c.main('OK'); await c.shot(`bad-${n}`);
    assert.deepEqual(await c.songs(), ['Demo Song'], n);
    assert.ok(!(await c.page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => room.host.store.list(d)), ROOT)).some((x) => x.startsWith('.opening')), n);
    await c.page.touchscreen.tap(b.x, b.y); await c.page.waitForTimeout(700);
  }
  // One the Android app made.
  if (await readFile(fromApp).catch(() => null)) {
    await c.open(fromApp); await c.page.waitForTimeout(1500); b = await c.main('Open it'); await c.shot('from-the-app');
    const name = (await c.songs()).find((n) => n !== 'Demo Song'), made = JSON.parse(await c.file(`${ROOT}/${name}/project.json`)), was = JSON.parse(execFileSync('unzip', ['-p', fromApp, 'project.json']).toString());
    const close = (x, y, at) => { if (x && typeof x === 'object') for (const k of Object.keys(x)) close(x[k], y?.[k], `${at}.${k}`); else if (typeof x === 'number') assert.ok(Math.abs(x - y) < 1e-6, `${at}: ${x} ${y}`); else assert.equal(y, x, at); };
    close(was, made, 'song');
    for (const n of await c.audio(name)) assert.equal(sha(await c.file(`${ROOT}/${name}/audio/${n}`)), sha(execFileSync('unzip', ['-p', fromApp, `audio/${n}`], { maxBuffer: 1e9 })), n);
    console.log('DID open one from the app:', name, made.lyrics.length, 'letters,', made.patterns.length, 'patterns');
    await c.page.touchscreen.tap(b.x, b.y); await c.page.waitForTimeout(3000); await c.shot('app-song');
    // And back into a file here, for the app's own test to open (app/src/test/resources/from-the-site.deivox).
    await c.page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.leave())); await c.page.waitForTimeout(1500);
    await c.share('app-row'); b = await c.main('Make the file'); await c.page.touchscreen.tap(b.x, b.y);
    await c.page.waitForTimeout(1500); b = await c.main('Send it');
    const back = c.page.waitForEvent('download', { timeout: 20_000 }); await c.page.touchscreen.tap(b.x, b.y + 62);
    const small = path.join(out, 'small.deivox'); await (await back).saveAs(small);
    if (kind === 'chromium') for (const l of (await readFile(small)).toString('base64').match(/.{1,4000}/g)) console.log('SITEFILE', l);
  } else console.log('DID NOT have a file from the app');
} catch (e) { failed = e; }
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
process.exit(0);
