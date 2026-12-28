// Before the first take a page can only ask for Do Not Disturb, once, with a
// way to never hear of it again. And a microphone that is taken away mid-take,
// or only goes dead: what was sung is kept, it says so, and it goes on there.
//   node web/test/quiet.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), ROOT = '/Documents/VocalAlchemyAlpha', KEY = 'deivox.studio.paw.quietReminder';
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
const wrong = [], rest = (ms) => new Promise((r) => setTimeout(r, ms));
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage();
await page.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); } catch {} });
page.setDefaultTimeout(60_000); page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 6).join(' | ')}`));
const shot = async (n) => { await rest(700); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const tap = async (x, y, after = 900) => { await page.touchscreen.tap(x, y); await rest(after); };
const state = () => studio((room) => room.controls.state());
const song = () => studio(async (room, root) => { const s = room.host.store; await s.saveAll(); const n = s.list(root).find((x) => x.startsWith('Quiet try')), p = `${root}/${n}/project.json`; await s.need(p); return new TextDecoder().decode(await s.bytes(p)); }, ROOT).then(JSON.parse);
const clips = async () => (await song()).tracks.flatMap((t) => t.clips ?? []).filter((c) => c.take);
const until = async (what, look, ms = 25_000) => { for (const t = Date.now(); ; await rest(250)) { const x = await look().catch(() => null); if (x) return x; if (Date.now() - t > ms) throw new Error(`never: ${what}. ${JSON.stringify(await state().catch(() => 0))}`); } };
const open = async (fresh) => {
  await page.goto(`${town.url}/studio`);
  await until('the studio', () => studio((room) => !!(room.ready && room.controls)), 90_000);
  if (fresh) { await studio((room) => room.controls.newSong('Quiet try', null, null, false)); await rest(3000); }
};
const RECORD = [206, 829];
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor();
  await open(true); console.log('DID open', JSON.stringify(await state()));
  await tap(...RECORD, 1500); await shot('quiet-remind');
  assert.notEqual(await state(), "recording", 'the reminder comes before the take');
  const box = JSON.parse(process.env.QUIET_AT || '{"never":[322,449],"record":[206,523],"on":[206,645]}');
  await tap(...box.never); await shot('quiet-never'); await tap(...box.record, 3500);
  console.log('DID record', JSON.stringify(await state()), await page.evaluate((k) => localStorage.getItem(k), KEY));
  assert.equal(await page.evaluate((k) => localStorage.getItem(k), KEY), 'false');
  if (kind === 'chromium') {
    // The microphone is taken away: a call on a phone, a plug pulled out.
    await until('a take', async () => (await state()) === "recording");
    await rest(1500);
    await studio((room) => { const t = room.host.stream.getAudioTracks()[0]; t.stop(); t.dispatchEvent(new Event('ended')); });
    const [first] = await until('the take was kept', async () => { const c = await clips(); return c.length === 1 && c; });
    await shot('quiet-mic-gone'); console.log('DID keep', first.length / 48000, JSON.stringify(await state()));
    assert.ok(first.length > 48000);
    const cut = await studio(async (room, root) => { const s = room.host.store, n = s.list(root).find((x) => x.startsWith('Quiet try')), p = `${root}/${n}/cut.json`; await s.need(p); return new TextDecoder().decode(await s.bytes(p)); }, ROOT).then(JSON.parse);
    assert.equal(cut.at, first.start + first.length); assert.equal(cut.why, 'Mic');
    // On from there, without the reminder, and this time the microphone only goes dead.
    await tap(...(box.on ?? [206, 720]), 1000);
    await until('it goes on', async () => (await state()) === "recording", 40_000); await rest(4500); await shot('quiet-goes-on');
    await studio((room) => { const t = room.host.stream.getAudioTracks()[0]; Object.defineProperty(t, 'muted', { value: true, configurable: true }); t.dispatchEvent(new Event('mute')); });
    const two = await until('the second part', async () => { const c = await clips(); return c.length === 2 && c; });
    assert.ok(Math.abs(two[1].start - cut.at) < 24000, `${two[1].start} goes on at ${cut.at}`);
    await shot('quiet-dead'); console.log('DID notice a dead microphone', two.map((c) => [c.start, c.length]));
  }
  // Opened again: not a word.
  await open(false); assert.equal(await page.evaluate((k) => localStorage.getItem(k), KEY), 'false');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('quiet-failed').catch(() => {}); console.log('WRONG', wrong.join('\n')); }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
