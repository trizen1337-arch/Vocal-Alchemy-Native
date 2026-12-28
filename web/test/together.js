// A song made together by two people, each in a browser of their own: one is in
// the studio, the other is warned and can only listen and write; the words go in
// with the save, then the other gets the turn and records; and only the one who
// started it publishes it, with both on it.
//   node web/test/together.js <folder for pictures> [webkit|chromium]
import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { seed, song as demo, takes } from './demosong.js';

const [out, kind = 'webkit'] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), ROOT = '/Documents/VocalAlchemyAlpha', TITLE = 'Late train';
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--enable-unsafe-swiftshader'] } : {});
const wrong = [], rest = (ms) => new Promise((r) => setTimeout(r, ms));
async function someone(handle) {
  const page = await (await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true })).newPage();
  await page.addInitScript(() => { try { localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); localStorage.setItem('dvx.grown', 'true'); } catch {} });  // quiet.js is about that
  page.on('pageerror', (e) => wrong.push(`${handle}: ${e.message} ${(e.stack || '').split('\n').slice(0, 6).join(' | ')}`)); page.setDefaultTimeout(60_000);
  const studio = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
  return {
    page, studio, handle,
    shot: async (n) => { await rest(700); await page.screenshot({ path: path.join(out, `web-${n}.png`) }); console.log('SHOT', n); },
    /** The song as it is saved on this person's device. */
    song: async () => JSON.parse(await studio(async (room, root, name) => { const s = room.host.store; await s.saveAll(); const n = s.list(root).find((x) => x.startsWith(name)); if (!n) return 'null'; const p = `${root}/${n}/project.json`; await s.need(p); return new TextDecoder().decode(await s.bytes(p)); }, ROOT, TITLE)),
    tap: async (x, y, after = 700) => { await page.touchscreen.tap(x, y); await rest(after); },
  };
}
const call = async (who, method, at, body) => { const r = await fetch(`http://127.0.0.1:${town.town}${at}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body) }); return r.json(); };
const until = async (what, look, ms = 60_000) => { for (const t = Date.now(); ; await rest(300)) { const x = await look().catch(() => null); if (x) return x; if (Date.now() - t > ms) throw new Error(`never: ${what}`); } };
/** A drum at 120 for sixteen seconds. */
function wav(bpm = 120, seconds = 16, rate = 48000) {
  const n = seconds * rate, b = Buffer.alloc(44 + n * 2), beat = (60 / bpm) * rate;
  b.write('RIFF', 0); b.writeUInt32LE(b.length - 8, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * 2, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) { const at = i % beat, k = Math.floor(i / beat) % 4; b.writeInt16LE(Math.round(Math.sin(at * (k % 2 ? 0.12 : 0.012)) * Math.exp(-at / 2600) * 24000), 44 + i * 2); }
  return b;
}
const h = await someone('kaylo'), g = await someone('minaray');
let failed = null, id;
const song = async (who = 'kaylo') => (await call(who, 'GET', `/v1/shared/${id}`)).song;
try {
  // A song of his own, which nobody else is on: it is for the end.
  await h.page.goto(`${town.url}/dev/as/kaylo?to=/credits`); await h.page.getByText('Built on PAW').waitFor(); await h.page.evaluate(seed, { song: demo, takes });
  // Starting it, on a beat of one's own.
  await h.page.goto(`${town.url}/dev/as/kaylo?to=/collab/new`);
  await h.page.getByPlaceholder('What are you calling it?').fill(TITLE);
  await h.page.getByText('Pick a beat').click(); await h.page.getByText('A file', { exact: true }).click();
  const [chooser] = await Promise.all([h.page.waitForEvent('filechooser'), h.page.getByText('A file on this phone').click()]);
  await chooser.setFiles({ name: 'drum 120bpm.wav', mimeType: 'audio/wav', buffer: wav() });
  await h.page.getByRole('button', { name: 'A hook', exact: true }).click(); await h.page.getByPlaceholder('@handle').fill('minaray'); await h.page.getByText('Add @minaray').click(); await h.shot('together-new');
  await h.page.getByRole('button', { name: 'Start it' }).click(); await h.page.waitForURL('**/studio/song');
  id = (await call('kaylo', 'GET', '/v1/shared?tab=mine')).songs.find((s) => s.title === TITLE).id;
  await until('the beat in the song', async () => (await h.song())?.tracks.some((t) => t.clips.length)); await h.shot('together-host');
  assert.equal((await song()).inStudio.who.handle, 'kaylo'); console.log('DID start one, and is in the studio with it', id);

  // Saved from the line under the top bar: everybody has it now, and the studio is still his.
  await until('the save', async () => { if ((await song()).version > 0) return true; await h.tap(368, 82, 4000); return false; });
  const first = await until('a mix to listen to', async () => { const s = await song(); return s.mix && s; }); assert.deepEqual([first.version, first.inStudio.who.handle, first.parts.length], [1, 'kaylo', 1]);
  console.log('DID save it for everybody', JSON.stringify(first.mix));

  // The other says yes, comes in, and is warned.
  await g.page.goto(`${town.url}/dev/as/minaray?to=/collab/${id}`); await g.page.getByText("I'm in", { exact: true }).click(); await g.page.getByText('Kay Lo is in the studio with it now').waitFor(); await g.shot('together-page');
  await g.page.getByText('Listen in the studio').click(); await g.page.waitForURL('**/studio/song');
  const theirs = await until('the song on the other device', async () => { const s = await g.song(); return s?.tracks.some((t) => t.clips.length) && s; }); await rest(1500); await g.shot('together-warned');
  const mine = await h.song(); assert.deepEqual(theirs.tracks.map((t) => [t.uid, t.clips.map((c) => [c.start, c.length])]), mine.tracks.map((t) => [t.uid, t.clips.map((c) => [c.start, c.length])]), 'the same song');
  await g.tap(206, 560, 1200); await g.shot('together-looking'); // "Just look"
  await g.tap(206, 830, 2500); await g.tap(206, 830, 1500); assert.deepEqual((await g.song()).tracks.map((t) => t.clips.length), theirs.tracks.map((t) => t.clips.length), 'nothing is recorded while somebody else is in'); assert.equal((await song()).inStudio.who.handle, 'kaylo');
  console.log('DID warn and keep the song as it is');

  // Words go in with the host's save as he leaves.
  await g.page.goBack(); await g.page.waitForURL(`**/collab/${id}`); await g.page.getByText('Write lyrics').click(); await g.page.getByRole('radio', { name: 'Hook' }).click();
  await g.page.getByPlaceholder('Write your part').fill('Late train, last car\nWe ride it to the end'); await g.page.getByText('Send my lyrics').click(); await g.page.getByText('Goes in when Kay Lo saves').waitFor(); await g.shot('together-words');
  await until('him hearing of them', async () => { await rest(42_000); return true; }); await h.shot('together-new-words');
  await h.page.goBack(); const saved = await until('the save on the way out', async () => { const s = await song(); return s.version === 2 && !s.inStudio && s; });
  assert.match(saved.lyrics, /\[Hook: Mina Ray\]\nLate train, last car\nWe ride it to the end/); assert.equal(saved.words.length, 0); await rest(1500); assert.ok(h.page.url().endsWith(`/collab/${id}`) && g.page.url().endsWith(`/collab/${id}`), `back is one step, not to ${h.page.url()} and ${g.page.url()}`); console.log('DID put the words in on leaving');

  // Now it is her turn. She records over it.
  await g.page.reload(); await g.page.getByText('Open in the studio').click(); await g.page.waitForURL('**/studio/song');
  await until('her turn', async () => (await song()).inStudio?.who.handle === 'minaray'); await until('the words in her song', async () => /last car/.test((await g.song())?.lyrics)); await rest(1500); await g.shot('together-turn');
  if (kind === 'chromium') {
    await g.tap(206, 830, 5000); await g.tap(206, 830, 2500); await until('her take', async () => (await g.song()).tracks.filter((t) => t.clips.length).length > 1); await g.shot('together-recorded');
    await g.page.goBack(); const two = await until('her save', async () => { const s = await song(); return s.version === 3 && !s.inStudio && s; }, 90_000);
    assert.deepEqual([...new Set(two.parts.map((p) => p.by.handle))].sort(), ['kaylo', 'minaray']); console.log('DID record on it:', two.parts.map((p) => `${p.name} by ${p.by.handle}, ${p.from} to ${p.to}`).join('; '));

    // He opens it again and publishes it. She couldn't have.
    assert.equal((await call('minaray', 'POST', '/v1/tracks', { title: TITLE, durationMs: 16000, sharedId: id })).error !== undefined, true);
    await h.page.goto(`${town.url}/collab/${id}`); await h.page.getByText('Mina Ray, ').first().waitFor(); await h.shot('together-done'); await h.page.getByText('Open in the studio').click(); await h.page.waitForURL('**/studio/song');
    await until('her take on his device', async () => (await h.song()).tracks.filter((t) => t.clips.length).length > 1); await rest(2000); await h.shot('together-both');
    await h.tap(337, 27); await h.shot('together-export'); await h.tap(270, 77, 9000); // "Post to Deivox"
    const out = h.page.getByRole('button', { name: 'Publish it' }); await out.waitFor(); await h.shot('together-publish'); await out.click(); await h.page.waitForURL('**/track/*');
    const t = (await call('minaray', 'GET', `/v1/tracks/${h.page.url().split('/').pop()}`)).track; assert.deepEqual(t.feats.map((p) => p.handle), ['minaray']); assert.equal((await song()).status, 'posted'); console.log('DID publish it, with both on it');

    // What is out leads on to a new project, which begins with a copy (the one that came out is his alone again): his own song stays as it is, and nobody else's business.
    await h.page.getByText('Link a Studio project').click(); await h.page.getByText('Choose a Studio song').click(); await h.page.getByText('Pick one of your songs').click(); await h.page.getByRole('dialog').getByText(demo.name, { exact: true }).click(); await h.shot('together-link');
    await h.page.getByRole('button', { name: 'Start it' }).click(); await h.page.waitForURL('**/studio/song');
    const next = await until('the new project with the song in it', async () => (await call('kaylo', 'GET', '/v1/shared?tab=mine')).songs.find((s) => s.status === 'open' && s.id !== id && s.title === TITLE && s.version > 0), 120_000);
    const folders = await h.studio(async (room, root) => { const s = room.host.store; await s.saveAll(); const out = []; for (const n of s.list(root)) { const p = `${root}/${n}/together.json`; if (s.kind(`${root}/${n}/project.json`)) out.push([n, s.kind(p) !== 0]); } return out; }, ROOT);
    assert.deepEqual([folders.filter((x) => x[0].startsWith(TITLE)).map((x) => x[1]).sort(), folders.filter((x) => x[0] === demo.name).map((x) => x[1])], [[false, true], [false]], JSON.stringify(folders));
    const at = `/v1/tracks/${t.id}`; assert.equal((await call('kaylo', 'GET', at)).track.collabId, next.id); assert.equal((await call('beatdoctor', 'GET', at)).track?.collabId, undefined, 'by invitation only, so nobody else sees it');
    assert.ok((await call('minaray', 'GET', `/v1/shared/${next.id}`)).error, 'and she is not on the new one by herself'); await h.shot('together-linked'); console.log('DID start a project from a song that is out');
  }
  assert.deepEqual(wrong, []);
} catch (e) { failed = e; await h.shot('together-failed').catch(() => {}); await g.shot('together-failed-other').catch(() => {}); console.log('WRONG', h.page.url(), g.page.url(), wrong.join('\n')); }
await browser.close(); town.stop();
if (failed) { console.error(failed); process.exit(1); }
