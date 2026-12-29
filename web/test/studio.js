// The studio in a real browser: its screens, and a song made from nothing to a
// finished mix. Chrome's engine has a microphone that beeps; Safari's has none
// here, so there it is the screens, the pads and the export.
//   node web/test/studio.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdir, mkdtemp, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { seed, song, takes } from './demosong.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start();
const browser = await playwright[kind].launch(kind === 'chromium' ? { args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true }), page = await ctx.newPage(), said = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => said.push(`error: ${e.message} ${(e.stack || '').split('\n').slice(0, 14).join(' | ')}`));
page.on('console', (m) => { if (['error', 'warning'].includes(m.type()) && !/401|favicon|interactive-widget|GPU stall|GL Driver/.test(m.text())) said.push(`${m.type()}: ${m.text().slice(0, 800)}`), m.type() === 'error' && Promise.all(m.args().map((a) => a.evaluate((x) => x?.stack || '').catch(() => ''))).then((t) => t.some(Boolean) && said.push(t.join(' ').split('\n').slice(0, 8).join(' | '))); });
page.setDefaultTimeout(40_000);
const shot = async (n) => { await page.waitForTimeout(500); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const ROOT = '/Documents/VocalAlchemyAlpha';
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor();
  await page.evaluate(seed, { song, takes });
  await page.goto(`${town.url}/studio`);
  const t0 = Date.now();
  await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 60_000 });
  console.log(`DID opened in ${Date.now() - t0} ms`, await page.evaluate(() => crossOriginIsolated));
  await page.waitForTimeout(1500); await shot('projects');
  // Where things are in the app's own pictures, 400 points across there.
  const at = (x, y, wait = 700) => page.touchscreen.tap(x * 1.03, y * 1.03).then(() => page.waitForTimeout(wait));
  const state = () => page.evaluate(() => import('/js/studio/room.js').then(({ room }) => ({ state: room.controls.state(), sound: room.host.ctx?.state, shown: room.shown, songs: room.host.store.list?.('/Documents/VocalAlchemyAlpha')?.length })));
  await at(170, 108, 2500); console.log('DID open', JSON.stringify(await state())); await shot('song');
  await at(300, 125); await shot('song-selected'); await at(300, 620);
  await at(226, 740, 1200); await shot('fx'); await page.evaluate(() => history.back()); await page.waitForTimeout(700);
  await at(377, 27); await shot('menu'); await page.evaluate(() => history.back()); await page.waitForTimeout(700); console.log('DID close the menu', JSON.stringify(await state()));
  const undo = async () => { await page.evaluate(() => history.back()); await page.waitForTimeout(600); };
  await at(261, 805, 1500); console.log('DID play', JSON.stringify(await state())); await shot('playing'); await at(261, 805);
  await at(337, 27, 1000); await shot('export'); await undo();
  await at(138, 740, 1000); await at(374, 273, 900); await shot('tune'); await at(374, 273); await undo();
  await at(50, 740, 1000); await shot('track'); await undo();
  await at(29, 805, 1000); await shot('mix'); await at(29, 805, 600);
  await at(209, 514, 1800); await page.waitForTimeout(4000); await at(100, 640, 150); await shot('instrument'); console.log('DID keys', await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => [room.host.call('keysReady', '', 'z'), room.host.call('keysError', '', 's')]))); await at(127, 27);
  await at(272, 27); await shot('setup'); await at(224, 27); await shot('lyrics'); await at(175, 27); await shot('beats'); await at(358, 79, 900); await shot('notes'); await at(44, 79, 900); await shot('steps');
  // Keep the very same project open as the window morphs into a desktop rack.
  await page.setViewportSize({ width: 1280, height: 800 }); await page.waitForTimeout(900); await shot('desktop-beat-rack');
  await page.setViewportSize({ width: 412, height: 868 }); await page.waitForTimeout(900);
  await at(296, 79, 900); await shot('pads'); await at(358, 79, 900); await shot('sound'); await at(127, 27, 600); await at(60, 510); await shot('tracks');
  // What the site saves is what the app saved, but for what was done to it.
  const saved = async (path) => Buffer.from(await page.evaluate((p) => import('/js/studio/room.js').then(async ({ room }) => { await room.host.store.need(p); const b = await room.host.store.bytes(p); let t = ''; for (let i = 0; i < b.length; i += 32768) t += String.fromCharCode(...b.subarray(i, i + 32768)); return btoa(t); }), path), 'base64');
  const now = JSON.parse(await saved(`${ROOT}/Demo Song/project.json`)), differs = [];
  const compare = (a, b, at) => { if (a && typeof a === 'object') for (const k of Object.keys(a)) compare(a[k], b?.[k], `${at}.${k}`); else if (typeof a === 'number' ? !(Math.abs(a - b) < 1e-6) : a !== b) differs.push(`${at}: ${a} ${b}`); };
  compare(song, now, 'song'); console.log('DID save', differs.length ? `DIFFERS ${differs.slice(0, 12).join('; ')}` : 'the same song', 'new keys:', Object.keys(now).filter((k) => !(k in song)).join(' '));
  // What the export does to files, and what the studio says, in case it goes wrong.
  await page.evaluate(() => import('/js/studio/room.js').then(({ room, page }) => {
    const s = room.host.store, t0 = Date.now(); window.did = [];
    const note = (...x) => window.did.push([Date.now() - t0, ...x].map((v) => typeof v === 'string' ? v : JSON.stringify(v)).join(' '));
    for (const n of ['rename', 'empty', 'remove']) { const own = s[n].bind(s); s[n] = (...x) => { const was = s.kind(x[0]), r = own(...x); note(n, ...x, 'was', was, '->', r); return r; }; }
    const toast = page.toast; page.toast = (t) => { note('says', String(t)); return toast(t); };
    const call = room.host.call.bind(room.host), slow = room.host.callSlow.bind(room.host);
    room.host.call = (n, ...x) => { const r = call(n, ...x); if (/mixdown/.test(n) && n !== 'mixdownPermille') note(n, r); return r; };
    room.host.callSlow = (n, ...x) => slow(n, ...x).then((r) => { if (/mixdown/.test(n)) note(n, 'done', String(r).slice(0, 200)); return r; }, (e) => { note(n, 'failed', String(e)); throw e; });
  }));
  const project = `${ROOT}/Demo Song`, original = await saved(`${project}/project.json`);
  const audio = await page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => room.host.store.list(d)), `${project}/audio`);
  const audioHash = async () => Promise.all(audio.map(async (name) =>
    createHash('sha256').update(await saved(`${project}/audio/${name}`)).digest('hex')));
  const beforeAudio = await audioHash(), published = [];
  page.on('request', (r) => { if (r.method() === 'POST' && /\/v1\/tracks(?:\?|$|\/[^/]+\/publish)/.test(r.url())) published.push(r.url()); });
  const folder = (d) => page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => room.host.store.list(d).map((n) => [n, room.host.store.size(`${d}/${n}`)])), d);
  for (const [what, y, end] of [['wav', 77, '.wav'], ['m4a', 170, '.m4a'], ['stems', 217, '.zip']]) {
    const t1 = Date.now(), done = (f) => f.find(([n]) => n.endsWith(end))?.[0];
    await at(337, 27, 600); await at(270, y, 500);
    let files = [];
    for (let i = 0; i < 80 && !done(files); i++) { files = await folder(`${ROOT}/Demo Song/mixdowns`).catch(() => []); await page.waitForTimeout(250); if (i === 5 && !done(files)) await shot(`export-${what}-running`); }
    const made = done(files);
    await page.waitForTimeout(700); console.log(`DID export ${what} in ${Date.now() - t1} ms`, JSON.stringify(files)); await shot(`export-${what}`);
    if (!made) console.log('DID find out', await page.evaluate(() => window.did.splice(0).join(' | ')));
    if (made) await writeFile(path.join(out, `made${end}`), await saved(`${ROOT}/Demo Song/mixdowns/${made}`));
    assert.ok(made, `No finished ${what} export`);
    if (made && what !== 'stems') await undo();
  }
  const completed = new Set((await folder(`${project}/mixdowns`)).map(([name]) => name));
  await at(337, 27, 600); await at(270, 77, 500);
  await page.waitForFunction(async ([d, known]) => {
    const { room } = await import('/js/studio/room.js');
    return room.host.store.list(d).some((name) => name.endsWith('.wav') && !known.includes(name));
  }, [`${project}/mixdowns`, [...completed]]);
  await undo();
  assert.deepEqual(await saved(`${project}/project.json`), original);
  assert.deepEqual(await audioHash(), beforeAudio);
  assert.deepEqual(published, [], 'audio exports stay local');
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.host.store.saveAll()));
  await page.reload();
  await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 60_000 });
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) =>
    room.shown === 'songs' && room.controls.openSong('Demo Song')));
  await page.waitForFunction(async () => (await import('/js/studio/room.js')).room.controls.state() === 'song');
  assert.deepEqual(await saved(`${project}/project.json`), original);
  assert.deepEqual(await audioHash(), beforeAudio);
  console.log('REL-001 repeated exports left the original project and source audio intact through reload');
  // Subsequent tour logging has a fresh document after reload.
  await page.evaluate(() => { window.did = []; });
  await page.setViewportSize({ width: 868, height: 412 }); await page.waitForTimeout(800); await shot('landscape');
  await page.setViewportSize({ width: 1280, height: 800 }); await page.waitForTimeout(800); await shot('desk');
  await page.setViewportSize({ width: 412, height: 868 }); await page.waitForTimeout(800); await shot('again');
  // Mastering: it listens to the song, a style is picked, and it goes on.
  await at(29, 805, 900); await at(200, 683, 12000); await shot('mastering'); await at(290, 313, 7000); await shot('mastering-tape');
  await at(200, 810, 3000); await shot('mastered'); console.log('DID master', await page.evaluate(() => window.did.splice(0).join(' | ').slice(0, 3000)));
  // A new session, and a take in it.
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.leave())); await page.waitForTimeout(1500); await shot('list');
  await at(295, 747, 900); await shot('new'); await page.mouse.click(5, 300); await page.waitForTimeout(400);
  await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => room.controls.newSong('Take test', null, null, false))); await page.waitForTimeout(3000); await shot('session');
  await at(200, 805, 3500); console.log('DID record', JSON.stringify(await state())); await shot('recording'); await at(200, 805, 2500); await shot('recorded');
  console.log('DID keep', JSON.stringify(await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => { const s = room.host.store, d = `/Documents/VocalAlchemyAlpha/${s.list('/Documents/VocalAlchemyAlpha').find((n) => n.startsWith('Take test'))}/audio`; return s.list(d).map((n) => [n, s.size(`${d}/${n}`)]); }))));
  if (kind === 'chromium') {
    // From the studio to the feed: export the take and post it.
    await at(337, 27, 600); await at(270, 77, 5000); await shot('export-take');
    await at(200, 403, 2500); console.log('DID post page', page.url()); await shot('post');
  }
  // On a beat from the library.
  await page.goto(`${town.url}/beat/${town.beats.porch}`); await page.getByRole('button', { name: 'Record on it' }).click();
  await page.waitForFunction(() => location.pathname === '/studio/song', null, { timeout: 30_000 }); await page.waitForTimeout(6000); await shot('on-a-beat');
  console.log('DID open on a beat', JSON.stringify(await page.evaluate(() => import('/js/studio/room.js').then(({ room }) => { const s = room.host.store, d = '/Documents/VocalAlchemyAlpha', n = s.list(d).find((x) => x.startsWith('Porch')); return [n, s.list(`${d}/${n}`), s.list(`${d}/${n}/audio`).map((x) => [x, s.size(`${d}/${n}/audio/${x}`)])]; }))));
  // Had it stopped, it asks the next time, as the app does.
  await page.evaluate(() => { localStorage.setItem('dvx.fault', JSON.stringify({ at: Date.now(), kind: 'engine', details: 'In the sound thread' })); });
  await page.goto(`${town.url}/studio`); await page.waitForTimeout(4000); await shot('fault');
  // Songs from the app come in by their folder.
  await at(200, 489, 900);
  const bag = await mkdtemp(path.join(tmpdir(), 'songs-')), phone = path.join(bag, 'VocalAlchemyAlpha'), from = `${ROOT}/Demo Song`;
  const all = await page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => { const s = room.host.store, out = []; const look = (p) => s.list(p).forEach((n) => (s.kind(`${p}/${n}`) === 2 ? look(`${p}/${n}`) : out.push(`${p}/${n}`))); look(d); return out; }), from);
  for (const f of all.filter((f) => !f.includes('/mixdowns/'))) { const to = path.join(phone, 'From my phone', f.slice(from.length + 1)); await mkdir(path.dirname(to), { recursive: true }); await writeFile(to, await saved(f)); }
  await at(345, 39, 1200); await shot('settings');
  let chooser = null; const asked = page.waitForEvent('filechooser', { timeout: 30_000 }).then((c) => { chooser = c; }).catch(() => {});
  for (let y = 835; y > 420 && !chooser; y -= 24) await at(90, y, 350);
  await asked; await chooser.setFiles(phone); await page.waitForTimeout(3500); await shot('brought');
  console.log('DID bring in', JSON.stringify(await page.evaluate((d) => import('/js/studio/room.js').then(({ room }) => { const s = room.host.store; return [s.list(d), s.list(`${d}/From my phone/audio`).map((n) => s.size(`${d}/From my phone/audio/${n}`))]; }), ROOT)));
} catch (e) { failed = e; }
await page.screenshot({ path: path.join(out, 'web-last.png') });
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
process.exit(0);
