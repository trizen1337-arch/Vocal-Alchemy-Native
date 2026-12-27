// The browser goes down in the middle of a take: opened again, the studio has
// it back, says so, and puts it where it was only when it is told to.
//   node web/test/found.js <folder for pictures> chromium
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'chromium'] = process.argv.slice(2);
if (kind !== 'chromium') { console.log('No microphone here'); process.exit(0); }
await mkdir(out, { recursive: true });
const town = await start(), ROOT = '/Documents/VocalAlchemyAlpha';
const browser = await playwright.chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] });
const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true }), wrong = [], rest = (ms) => new Promise((r) => setTimeout(r, ms));
await ctx.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); } catch {} });
let page;
const shot = async (n) => { await rest(700); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const until = async (what, look, ms = 40_000) => { for (const t = Date.now(); ; await rest(250)) { const x = await look().catch(() => null); if (x) return x; if (Date.now() - t > ms) throw new Error(`never: ${what}`); } };
const folder = () => studio((room, root) => room.host.store.list(root).find((x) => x.startsWith('Lost take')), ROOT);
const song = () => studio(async (room, root) => { const s = room.host.store; await s.saveAll(); const n = s.list(root).find((x) => x.startsWith('Lost take')), p = `${root}/${n}/project.json`; await s.need(p); return new TextDecoder().decode(await s.bytes(p)); }, ROOT).then(JSON.parse);
const files = async (sub) => studio((room, d) => room.host.store.list(d), `${ROOT}/${await folder()}/${sub}`);
const enter = async () => {
  page = await ctx.newPage(); page.setDefaultTimeout(60_000);
  page.on('console', (m) => { if (['error', 'info', 'warning'].includes(m.type()) && !/401|GPU stall|GL Driver|interactive/.test(m.text())) console.log('SAID', m.text().slice(0, 300)); });
  page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 6).join(' | ')}`));
  await page.goto(`${town.url}/studio`); await until('the studio', () => studio((room) => !!(room.ready && room.controls)), 90_000);
};
let failed = null;
try {
  page = await ctx.newPage(); await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor(); await page.close();
  await enter(); await studio((room) => room.controls.newSong('Lost take', null, null, false)); await rest(3000);
  await page.touchscreen.tap(206, 829);
  await until('a take', async () => (await studio((room) => room.controls.state())) === 'recording'); await rest(6000);
  const held = await studio(async (room, d) => { const n = room.host.store.list(d); return n.map((x) => [x, room.host.store.size(`${d}/${x}`)]); }, `${ROOT}/${await folder()}/audio`);
  console.log('DID record', JSON.stringify(held));
  assert.ok(held.some(([n]) => n.endsWith('.wav.rec')), 'a journal beside the take');
  // No goodbye: the process is gone, as when a phone needs the memory.
  const cdp = await browser.newBrowserCDPSession(); const { targetInfos } = await cdp.send('Target.getTargets');
  page.on('crash', () => console.log('DID go down'));
  await page.goto('chrome://crash').catch(() => {}); void targetInfos; await rest(1500); await page.close().catch(() => {});

  await enter(); await rest(1500);
  console.log('PROBE', JSON.stringify(await studio(async (room, d) => {
    const s = room.host.store, w = s.list(d).find((x) => x.endsWith('.wav')), j = `${d}/${w}.rec`; await s.need(j); await s.need(`${d}/${w}`);
    const head = [...(await s.bytes(`${d}/${w}`)).subarray(0, 64)];
    return [s.list(d), new TextDecoder().decode(await s.bytes(j)), head, await room.host.callSlow('recoverTake', 'ss', 'J', j, '/cache/x.wav').then((x) => [...x].map(String), (e) => String(e))];
  }, `${ROOT}/${await folder()}/audio`)));
  // Into the song: the first in the list.
  await page.touchscreen.tap(170, 111); await rest(3500);
  console.log('DID find', JSON.stringify(await studio((room, d) => room.host.store.list(d).map((x) => [x, room.host.store.kind(`${d}/${x}`), room.host.store.size(`${d}/${x}`)]), `${ROOT}/${await folder()}/audio`)));
  await until('the recovered take', async () => (await files('audio')).some((n) => /r_t\d+\.wav$/.test(n)));
  await shot('found-take');
  const before = await song();
  assert.equal(before.tracks.flatMap((t) => t.clips ?? []).filter((c) => c.take).length, 0, 'nothing on the timeline by itself');
  await page.touchscreen.tap(...(JSON.parse(process.env.FOUND_AT || '[206,652]'))); await rest(1500); await shot('found-placed');
  const clip = await until('it is on the timeline', async () => (await song()).tracks.flatMap((t) => t.clips ?? []).find((c) => c.take));
  const kept = held.find(([n]) => n.endsWith('.wav'))[1];
  console.log('DID place', clip.length / 48000, 'seconds; on the disk were', kept);
  assert.ok(clip.length > 48000 * 4, `${clip.length} frames`);
  await until('the journal goes', async () => !(await files('audio')).some((n) => n.endsWith('.rec')));
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('found-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
