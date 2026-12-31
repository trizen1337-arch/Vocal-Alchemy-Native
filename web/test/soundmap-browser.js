// A post in a real browser, from file to post: every kind of song file gets its
// sound map, a line that fails while the measuring loads is tried once more, and
// a song goes up without a map when it can't be had.
//   node web/test/soundmap-browser.js [webkit|chromium]
import assert from 'node:assert/strict';
import { readdir, readFile } from 'node:fs/promises';
import * as playwright from 'playwright';
import { start } from './serve.js';

const kind = process.argv[2] || 'chromium', from = new URL('../../app/src/androidTest/assets/sounds/', import.meta.url);
const browser = await playwright[kind].launch({ executablePath: process.env.BROWSER_AT }), town = await start(), page = await browser.newPage();
let failed = null;
const make = (name, bytes) => page.evaluate(async ([name, b64]) => {
  const { make } = await import('/js/encode.js'), t = performance.now();
  try {
    const m = await make(new File([Uint8Array.from(atob(b64), (c) => c.charCodeAt(0))], name));
    return { ms: m.durationMs, size: m.song.size, mapped: m.mapped, rows: m.facts?.map?.rows, took: performance.now() - t };
  } catch (e) { return { error: String(e.message) }; }
}, [name, bytes.toString('base64')]);
try {
  await page.goto(`${town.url}/dev/as/sots?to=/credits`); await page.getByText('Built on PAW').waitFor();
  let worked = 0;
  for (const name of (await readdir(from)).sort()) {
    const r = await make(name, await readFile(new URL(name, from)));
    // What this browser can't open at all can't be posted either, and the person is told.
    if (r.error) { console.log('CANNOT OPEN', name, r.error); assert.match(r.error, /^Couldn't/); assert.ok(!/\.(mp3|m4a|wav)$/.test(name) || name === 'cut.mp3', name); continue; }
    console.log('DID', name, r.ms, 'ms of song,', r.rows?.length, 'rows, in', Math.round(r.took), 'ms', JSON.stringify(r.mapped));
    // Browsers don't get equally much out of a damaged file. Under five seconds there is nothing to map, and that is what is said.
    const damaged = name === 'cut.mp3' || name === 'scratched.mp3';
    if (damaged && r.ms < 5000) { assert.deepEqual([r.mapped.why, r.rows], ['short', undefined]); continue; }
    assert.equal(r.mapped.why, '', name); assert.equal(r.mapped.on, 'web'); assert.ok(Math.abs(r.rows.length - r.ms / 1000) <= 1, name);
    if (!damaged) { const drop = r.rows[1][0] - r.rows.at(-1)[0]; assert.ok(drop >= 21 && drop <= 27, `${name} drops by ${drop}`); }
    worked++;
  }
  assert.ok(worked >= 5, `${worked} kinds`);
  const song = await readFile(new URL('a.mp3', from)), fresh = async () => { await page.reload(); await page.getByText('Built on PAW').waitFor(); };
  // The measuring part alone: the page has a barvis.js of its own, and without that one it wouldn't open.
  const measuring = '**/studio/v/**/barvis.js*';
  // The measuring part fails to load once.
  let cut = 1, asked = 0; await page.route(measuring, (r) => { asked++; return cut-- > 0 ? r.abort() : r.continue(); }); await fresh();
  let r = await make('a.mp3', song); console.log('DID lose the line once', JSON.stringify(r.mapped)); assert.deepEqual([r.mapped.why, r.mapped.tries, r.rows.length], ['', 2, 9]);
  // It never loads: the song is there all the same, and it is said why.
  cut = 99; asked = 0; await fresh(); r = await make('a.mp3', song); console.log('DID do without', JSON.stringify(r.mapped)); assert.ok(r.size > 10_000); assert.deepEqual([r.mapped.why, r.mapped.tries, r.rows], ['load', 2, undefined]);
  // It hangs: the song doesn't wait for good.
  await page.unroute(measuring); await page.route(measuring, () => {}); await fresh(); r = await make('a.mp3', song); console.log('DID not wait for good', Math.round(r.took), JSON.stringify(r.mapped)); assert.equal(r.mapped.why, 'time'); assert.ok(r.took < 30_000);
} catch (e) { failed = e; }
await Promise.race([browser.close(), new Promise((ok) => setTimeout(ok, 5000))]); town.stop();
if (failed) console.error(failed);
process.exit(failed ? 1 : 0);
