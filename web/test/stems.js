// What there is to add to a song is behind one plus, and stems come in through
// it: several files at once, and a zip of them, each on a track of its own from
// the first bar.
//   node web/test/stems.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import { deflateRawSync } from 'node:zlib';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), ROOT = '/Documents/VocalAlchemyAlpha', NAME = 'Stem test';
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader'] } : {});
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), wrong = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 6).join(' | ')}`)); page.setDefaultTimeout(60_000);
const rest = (ms) => new Promise((r) => setTimeout(r, ms));
const shot = async (n) => { await rest(700); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const tap = async (x, y, after = 900) => { await page.touchscreen.tap(x, y); await rest(after); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const song = async () => JSON.parse(await studio(async (room, root, name) => { const s = room.host.store; await s.saveAll(); const n = s.list(root).find((x) => x.startsWith(name)); if (!n) return 'null'; const p = `${root}/${n}/project.json`; await s.need(p); return new TextDecoder().decode(await s.bytes(p)); }, ROOT, NAME));
const until = async (what, look, ms = 60_000) => { for (const t = Date.now(); ; await rest(300)) { const x = await look().catch(() => null); if (x) return x; if (Date.now() - t > ms) throw new Error(`never: ${what}`); } };
function wav(seconds, hz, rate = 44100) {
  const n = Math.round(seconds * rate), b = Buffer.alloc(44 + n * 2);
  b.write('RIFF', 0); b.writeUInt32LE(b.length - 8, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * 2, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) b.writeInt16LE(Math.round(Math.sin((i * hz * 2 * Math.PI) / rate) * 9000), 44 + i * 2);
  return b;
}
const crc = (b) => { let c = -1; for (const x of b) { c ^= x; for (let k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0xedb88320 : c >>> 1; } return ~c >>> 0; };
/** As other studios make them: a folder inside, packed. */
function zip(files) {
  const parts = [], list = []; let at = 0;
  for (const [name, data] of files) {
    const n = Buffer.from(name), z = deflateRawSync(data), h = Buffer.alloc(30), c = Buffer.alloc(46), sum = crc(data);
    h.writeUInt32LE(0x04034b50, 0); h.writeUInt16LE(20, 4); h.writeUInt16LE(8, 8); h.writeUInt32LE(sum, 14); h.writeUInt32LE(z.length, 18); h.writeUInt32LE(data.length, 22); h.writeUInt16LE(n.length, 26);
    c.writeUInt32LE(0x02014b50, 0); c.writeUInt16LE(20, 4); c.writeUInt16LE(20, 6); c.writeUInt16LE(8, 10); c.writeUInt32LE(sum, 16); c.writeUInt32LE(z.length, 20); c.writeUInt32LE(data.length, 24); c.writeUInt16LE(n.length, 28); c.writeUInt32LE(at, 42);
    parts.push(h, n, z); list.push(c, n); at += 30 + n.length + z.length;
  }
  const l = Buffer.concat(list), e = Buffer.alloc(22); e.writeUInt32LE(0x06054b50, 0); e.writeUInt16LE(files.length, 8); e.writeUInt16LE(files.length, 10); e.writeUInt32LE(l.length, 12); e.writeUInt32LE(at, 16);
  return Buffer.concat([...parts, l, e]);
}
/** The plus, and Import in the window it opens. */
async function bring(plus, files, look) {
  await tap(...plus); if (look) await shot(look);
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.touchscreen.tap(110, 790)]);
  await chooser.setFiles(files);
}
let failed = null;
try {
  await page.goto(`${town.url}/studio`); await page.waitForFunction(() => document.querySelector('#studio.on'), null, { timeout: 90_000 }); await rest(1500);
  await studio((room, n) => room.controls.newSong(n, null, null, false), NAME); await until('the song', song); await rest(2500); await shot('stems-new');
  await bring([34, 538], [{ name: 'Night Shift_beat 92bpm.wav', mimeType: 'audio/wav', buffer: wav(6, 110) }, { name: 'Night Shift_Lead.wav', mimeType: 'audio/wav', buffer: wav(5, 330) }, { name: 'Night Shift_Hook.wav', mimeType: 'audio/wav', buffer: wav(4, 440) }], 'stems-add');
  const s = await until('the stems', async () => { const x = await song(); return x.tracks.filter((t) => t.clips.length).length === 3 && x; });
  const full = s.tracks.filter((t) => t.clips.length); assert.deepEqual(full.map((t) => t.name), ['Beat', 'Lead', 'Hook']); assert.ok(full.every((t) => t.clips[0].start === 0)); assert.ok(full[0].backing); assert.ok(Math.abs(s.tempoBpm - 92) < 0.1);
  assert.ok(Math.abs(full[1].clips[0].length - 5 * 48000) < 600, `as long as it was, not ${full[1].clips[0].length}`); await shot('stems-in'); console.log('DID bring three stems in at once:', full.map((t) => t.name).join(', '));
  // The list is longer now: the plus is found by pushing the tracks up.
  await page.mouse.move(60, 400); await page.mouse.wheel(0, 900); await rest(900); await shot('stems-below');
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), (async () => { await tap(34, 600); await shot('stems-again'); await page.touchscreen.tap(110, 790); })()]);
  await chooser.setFiles({ name: 'Rest of them.zip', mimeType: 'application/zip', buffer: zip([['Stems/Ad-libs.wav', wav(3, 550)], ['__MACOSX/Stems/._Ad-libs.wav', Buffer.from('shadow')], ['Stems/Keys.wav', wav(7, 220)], ['Stems/read me.txt', Buffer.from('hello')]]) });
  const z = await until('the zip', async () => { const x = await song(); return x.tracks.filter((t) => t.clips.length).length === 5 && x; }); assert.deepEqual(z.tracks.slice(0, 5).map((t) => t.name), ['Beat', 'Lead', 'Hook', 'Ad-libs', 'Keys']); assert.equal(z.tracks.length, 8); await shot('stems-zip'); console.log('DID bring a zip of stems in');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('stems-failed').catch(() => {}); console.log('WRONG', page.url(), wrong.join('\n')); }
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
