// A cypher from the first tap to the song, in a real browser: a beat of one's
// own, a verse sung over it, somebody else's beside it, and both on one timeline.
//   node web/test/cypher.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), ROOT = '/Documents/VocalAlchemyAlpha';
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : {});
const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage(), wrong = [];
await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
page.on('pageerror', (e) => wrong.push(`${e.message} ${(e.stack || '').split('\n').slice(0, 6).join(' | ')}`));
page.setDefaultTimeout(60_000);
const shot = async (n) => { await page.waitForTimeout(700); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); };
const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const call = (who, method, at, body) => fetch(`http://127.0.0.1:${town.town}${at}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, ...(body instanceof Uint8Array ? { 'content-type': 'audio/ogg' } : { 'content-type': 'application/json' }) }, body: body instanceof Uint8Array ? body : body && JSON.stringify(body) });
/** The song that starts with [name], as it is saved. */
const song = async (name) => JSON.parse(await studio(async (room, root, name) => { const s = room.host.store; await s.saveAll(); const n = s.list(root).find((x) => x.startsWith(name)); if (!n) return 'null'; const p = `${root}/${n}/project.json`; await s.need(p); return new TextDecoder().decode(await s.bytes(p)); }, ROOT, name));
const until = async (what, look, ms = 60_000) => { for (const t = Date.now(); ; await page.waitForTimeout(300)) { const x = await look().catch(() => null); if (x) return x; if (Date.now() - t > ms) throw new Error(`never: ${what}`); } };
/** Forty seconds of a drum at 120: four bars are eight seconds. */
function wav(bpm = 120, seconds = 40, rate = 48000) {
  const n = seconds * rate, b = Buffer.alloc(44 + n * 2), beat = (60 / bpm) * rate;
  b.write('RIFF', 0); b.writeUInt32LE(b.length - 8, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * 2, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) { const at = i % beat, k = Math.floor(i / beat) % 4; b.writeInt16LE(Math.round(Math.sin(at * (k % 2 ? 0.12 : 0.012)) * Math.exp(-at / 2600) * 24000), 44 + i * 2); }
  return b;
}
let failed = null;
try {
  await page.goto(`${town.url}/dev/as/kaylo?to=/new-cypher`);
  await page.getByPlaceholder('Friday round').fill('Test round');
  await page.getByText('Pick a beat').click(); await page.getByText('A file', { exact: true }).click();
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.getByText('A file on this phone').click()]);
  await chooser.setFiles({ name: 'drum 120bpm.wav', mimeType: 'audio/wav', buffer: wav() });
  await page.getByText('4', { exact: true }).first().click(); await page.getByText('2', { exact: true }).first().click(); await page.getByText('This beat is mine to share').click(); await shot('cypher-new');
  assert.equal(await page.getByLabel('Tempo').inputValue(), '120', 'the tempo is read out of the name');
  await page.getByRole('button', { name: 'Start it' }).click();
  await page.waitForURL('**/cypher/*'); const id = page.url().split('/').pop(); await page.getByText('Record my verse').waitFor(); await shot('cypher-page');
  console.log('DID start one on a beat of its own', id);

  // The verse: two bars to come in, the four, two after.
  await page.getByText('Record my verse').click(); await page.waitForURL('**/studio/song');
  const s = await until('the beat in place', async () => { const x = await song('Test round'); return x?.tracks.some((t) => t.backing && t.clips.length === 3) ? x : null; });
  const beat = s.tracks.find((t) => t.backing), L = beat.clips[1].length;
  assert.ok(Math.abs(L - 8 * 48000) < 200, `four bars at 120 are eight seconds, not ${L / 48000}`); assert.deepEqual(beat.clips.map((c) => c.start), [0, L / 2, L / 2 + L].map(Math.round)); assert.ok(Math.abs(s.tempoBpm - 120) < 0.1);
  await page.waitForTimeout(1500); await shot('cypher-verse');
  if (kind === 'chromium') {
  await page.touchscreen.tap(206, 830); await page.waitForTimeout(5000); await page.touchscreen.tap(206, 830); await page.waitForTimeout(2500);
  await page.touchscreen.tap(337, 27); await page.waitForTimeout(700); await shot('cypher-export');
  await page.touchscreen.tap(270, 77);
  const file = await until('the verse as a file', () => studio((room, root) => { const st = room.host.store, d = `${root}/${st.list(root).find((x) => x.startsWith('Test round'))}/mixdowns`, n = st.list(d).find((x) => x.endsWith(' verse.wav')); return n && !n.endsWith('.part') ? [n, st.size(`${d}/${n}`)] : null; }, ROOT));
  await page.waitForTimeout(1500); await shot('cypher-send');
  assert.ok(Math.abs(file[1] - 16 * 48000 * 6) < 8000, `sixteen seconds in 24 bits and two channels, not ${file[1]}`);
  await page.touchscreen.tap(200, 430); await page.getByText('Send my verse').waitFor(); await shot('cypher-verse-page');
  await page.getByText('Send my verse').click(); await page.waitForURL(`**/cypher/${id}`); await page.getByText('Verse is in', { exact: true }).waitFor();
  console.log('DID record a verse and send it', JSON.stringify(file));
  } else {
    // WebKit on a server has no microphone: the beat stands in for a voice.
    const sound = new Uint8Array(await (await call('kaylo', 'GET', `/v1/cyphers/${id}/beat`)).arrayBuffer());
    assert.equal((await call('kaylo', 'PUT', `/v1/cyphers/${id}/verse?ms=16000`, sound)).status, 200); await page.goto(`${town.url}/cypher/${id}`);
  }

  // Somebody else takes the other spot, with the same words.
  const mine = new Uint8Array(await (await call('kaylo', 'GET', `/v1/cyphers/${id}/verses/kaylo`)).arrayBuffer());
  assert.equal((await call('minaray', 'POST', `/v1/cyphers/${id}/join`)).status, 200); assert.equal((await call('minaray', 'PUT', `/v1/cyphers/${id}/verse?ms=16000`, mine)).status, 200);
  await page.reload(); await page.getByText('Put it together').click(); await page.waitForURL('**/studio/song');
  const all = await until('both on one timeline', async () => { const list = await studio((room, root) => room.host.store.list(root).filter((x) => x.startsWith('Test round')), ROOT); for (const n of list) { const x = await song(n); if (x?.tracks.length === 3 && x.tracks[0].backing) return x; } return null; });
  await page.waitForTimeout(2000); await shot('cypher-together');
  const [under, one, two] = all.tracks; assert.deepEqual([one.name, two.name], ['Kay Lo', 'Mina Ray']);
  const at = (t) => t.clips[0].start - t.clips[0].srcStart + L / 2; assert.ok(Math.abs(at(two) - at(one) - under.clips.at(-2).length) < 3, 'one after the other, by one time round');
  for (let i = 1; i < under.clips.length; i++) assert.equal(under.clips[i].start, under.clips[i - 1].start + under.clips[i - 1].length, 'the beat goes on without a gap');
  console.log('DID put both together:', all.tracks.map((t) => `${t.name} ${t.clips.map((c) => (c.start / 48000).toFixed(2)).join('/')}`).join(', '));
  // Mixed and posted, it's on both pages.
  await page.touchscreen.tap(337, 27); await page.waitForTimeout(700); await page.touchscreen.tap(270, 77); await page.waitForTimeout(8000); await shot('cypher-made'); await page.touchscreen.tap(200, 430);
  await page.getByText('Post the cypher').waitFor(); await shot('cypher-post'); await page.getByText('Post the cypher').click(); await page.waitForURL('**/track/*');
  const t = (await (await call('minaray', 'GET', `/v1/tracks/${page.url().split('/').pop()}`)).json()).track; assert.deepEqual(t.feats.map((p) => p.handle), ['minaray']); await shot('cypher-up');
  console.log('DID post it, with everyone on it');
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await shot('cypher-failed').catch(() => {}); console.log('WRONG', page.url(), wrong.join('\n')); }
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
