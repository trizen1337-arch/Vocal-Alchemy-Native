// A new person's first hour in Deivox, over the invented demo town: joins,
// records on a beat, makes the voice sound good, posts, makes a beat, finds
// music and judges. Every picture comes with the places worth a circle.
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, which = 'live', only = ''] = process.argv.slice(2);
const here = path.dirname(fileURLToPath(import.meta.url));
await mkdir(out, { recursive: true });
const beat = await readFile(path.join(here, 'beat.opus'));
const town = await start();
const browser = await playwright.chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', `--use-file-for-fake-audio-capture=${path.join(here, 'voice.wav')}`, '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] });
const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true, userAgent: 'Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Mobile Safari/537.36' });
await ctx.addInitScript(() => { try { localStorage.setItem('dvx.flag.install', 'true'); } catch { /* not a page */ } });
// The town's songs are only names: this gives them all one tune to play.
await ctx.route(/\/v1\/(media|beats|judge)\/[^/]+\/(audio|preview)/, (r) => {
  const h = /bytes=(\d+)-(\d*)/.exec(r.request().headers().range || '');
  if (!h) return r.fulfill({ status: 200, contentType: 'audio/ogg', body: beat, headers: { 'accept-ranges': 'bytes' } });
  const a = +h[1], b = h[2] ? Math.min(+h[2], beat.length - 1) : beat.length - 1;
  return r.fulfill({ status: 206, contentType: 'audio/ogg', body: beat.subarray(a, b + 1), headers: { 'accept-ranges': 'bytes', 'content-range': `bytes ${a}-${b}/${beat.length}` } });
});
const page = await ctx.newPage(), said = [], marks = {};
page.setDefaultTimeout(15_000);
page.on('pageerror', (e) => said.push(`error: ${e.message}`));
page.on('console', (m) => { if (m.type() === 'error' && !/401|favicon|interactive-widget|GPU stall/.test(m.text())) said.push(`console: ${m.text().slice(0, 300)}`); });
const wait = (ms) => page.waitForTimeout(ms);
/** A picture, with where each of [at] stands in it. */
const shot = async (n, at = {}, ms = 500) => {
  await wait(ms); marks[n] = {};
  for (const [k, l] of Object.entries(at)) { const b = await l.boundingBox({ timeout: 4000 }).catch(() => null); if (b) marks[n][k] = [b.x, b.y, b.width, b.height].map(Math.round); else console.log('FAIL mark', n, k); }
  await page.screenshot({ path: path.join(out, `${n}.png`) }); console.log('SHOT', n, JSON.stringify(marks[n]));
};
const vis = (l) => l.locator('visible=true').first();
const btn = (name, exact = true) => vis(page.getByRole('button', { name, exact }));
const link = (name) => vis(page.getByRole('link', { name }));
const text = (t, exact = true) => vis(page.getByText(t, { exact }));
const field = (l) => vis(page.getByLabel(l, { exact: true }));
const tap = async (x, y, ms = 800) => { await page.touchscreen.tap(x, y); await wait(ms); };
const room = (f, ...x) => page.evaluate(`import('/js/studio/room.js').then(({ room }) => (${f})(room, ...${JSON.stringify(x)}))`);
const call = (who, method, p, body) => fetch(`http://127.0.0.1:${town.town}${p}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body) }).then((r) => r.json());
const mine = async (method, p, body) => page.evaluate(([m, u, b]) => fetch(u, { method: m, headers: { 'content-type': 'application/json' }, body: b && JSON.stringify(b) }).then((r) => r.json()), [method, p, body]);
const later = (ms) => fetch(`http://127.0.0.1:${town.town}/demo/later`, { method: 'POST', body: JSON.stringify({ ms }) });
const nav = { feed: btn('Feed'), studio: btn('Studio'), plus: btn('Make something'), discover: btn('Discover'), me: btn('Me') };
const ready = async () => { await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 60_000 }); await wait(1500); };

const PARTS = {
  async join() {
    await page.goto(town.url + '/'); await ready(); await shot('in-1-front', { ...nav });
    await btn('Feed').click(); await text('Get heard by people', false).waitFor(); await shot('in-2-form', { handle: field('Handle'), name: field('Artist name'), join: btn('Join') });
    const { code } = await call('sots', 'POST', '/v1/invites', {});
    for (const [k, v] of [['Handle', 'kidcomet'], ['Artist name', 'Kid Comet'], ['Password', 'three words here'], ['Invite code', code]]) await field(k).fill(v);
    await page.getByRole('checkbox', { name: "I'm 13 or older" }).click(); await btn('Join').scrollIntoViewIfNeeded(); await shot('in-3-filled', { code: field('Invite code'), old: vis(page.getByRole('checkbox', { name: "I'm 13 or older" })), join: btn('Join') });
    await btn('Join').click(); await text('Write this down').waitFor(); await shot('in-4-code', { code: vis(page.locator('.codebox')), safe: btn('I have it somewhere safe') });
    await btn('I have it somewhere safe').click(); await text('Judge now').waitFor(); await wait(1500);
    await shot('in-5-feed', { ...nav, judge: btn('Judge now'), bell: btn('Activity'), chats: btn('Chats'), play: vis(page.locator('.songcard button[aria-label^=Play], button[aria-label^=Play]')), like: vis(page.getByRole('button', { name: 'Like' })) });
  },
  async song() {
    await page.goto(town.url + '/'); await text('Judge now').waitFor(); await btn('Make something').click(); await wait(500);
    await shot('song-1-plus', { find: vis(page.getByRole('button', { name: /^Find a beat/ })), record: vis(page.getByRole('button', { name: /^Record/ })), post: vis(page.getByRole('button', { name: /^Post a song/ })) });
    await page.getByRole('button', { name: /^Find a beat/ }).click(); await text('Most used').waitFor(); await wait(1200);
    await shot('song-2-beats', { play: vis(page.locator('.beatplay')), row: vis(page.locator('.beatrow a')) });
    await vis(page.locator('.beatrow a')).click(); await btn('Record on it').waitFor(); await wait(1000); await shot('song-3-beat', { record: btn('Record on it') });
    await btn('Record on it').click(); await page.waitForFunction(() => location.pathname === '/studio/song', null, { timeout: 30_000 }); await wait(6000); await shot('song-4-studio');
    await tap(206, 829, 2500); await shot('song-5-counting', {}, 0); await wait(7000); await shot('song-6-recording', {}, 0); await wait(5000);
    await tap(206, 829, 2500); await shot('song-7-recorded');
    console.log('DID going on after the stop', JSON.stringify(await room('(r) => [r.controls.state(), r.host.ctx?.state]')));
    await tap(142, 829, 2200); await shot('song-8-from-the-top', {}, 0); await tap(269, 829, 900); await shot('song-9-after');
  },
  async voice() {
    await tap(176, 762, 1500); await shot('voice-1-effects'); await tap(206, 226, 1500); await shot('voice-2-tapped'); await tap(300, 226, 1500); await shot('voice-3-tapped');
    await tap(108, 762, 1500); await shot('voice-4-tune'); await tap(376, 281, 1500); await shot('voice-5-tune-on'); await tap(108, 762, 1000); await shot('voice-6-closed');
    await tap(30, 829, 1200); await shot('voice-7-mixer'); await tap(30, 829, 800);
  },
  async post() {
    await tap(347, 28, 900); await shot('post-1-menu'); await tap(240, 79, 9000); await shot('post-2-saved');
    await tap(206, 415, 3000); await shot('post-3-page');
    await field('Name').fill('First Light'); await page.evaluate(() => document.activeElement.blur()); await text('Ready,', false).waitFor(); await shot('post-4-named', { name: field('Name'), post: btn('Post it'), picture: vis(page.getByRole('button', { name: /Add a picture/ })) }); await btn('Post it').click(); await page.waitForURL(/\/track\//); await text('Posted', false).waitFor().catch(() => {}); await shot('post-5-up', { share: btn('Share') }); await wait(5000);
    await shot('post-6-song', { share: btn('Share') }); await btn('Share').click(); await wait(600); await shot('post-7-share', { link: vis(page.getByRole('button', { name: /^Send a link/ })) });
  },
  async beat() {
    await page.goto(`${town.url}/`); await text('Judge now').waitFor(); await btn('Studio').click(); await ready(); await shot('beat-1-studio');
    if (which === 'live') { await tap(206, 770, 900); await shot('beat-2-new'); await tap(75, 663, 3500); } else { await tap(300, 770, 900); await shot('beat-2-new'); await tap(260, 663, 3500); }
    await shot('beat-3-song'); await tap(180, 28, 1200); await shot('beat-4-empty'); await tap(206, 359, 1500); await shot('beat-5-added');
    await tap(206, 407, 1500); await shot('beat-6-kits'); await tap(206, 330, 2500); await shot('beat-7-kit'); await tap(242, 82, 1200); await shot('beat-8-steps');
  },
  async quick() {
    if (which === 'live') return;
    await page.goto(town.url + '/'); await text('Judge now').waitFor(); await btn('Make something').click(); await wait(500); await shot('quick-1-plus', { make: vis(page.getByRole('button', { name: /^Make a beat/ })) });
    await vis(page.getByRole('button', { name: /^Make a beat/ })).click(); for (let i = 0; i < 300 && !/\|made\|/.test(await room('(r) => (r.ready && r.controls ? r.controls.beat() : null)') || ''); i++) await wait(200);
    await shot('quick-2-beat'); await tap(206, 832, 5000); await shot('quick-3-opened');
  },
  async find() {
    await page.goto(`${town.url}/`); await text('Judge now').waitFor(); await btn('Discover').click(); await text('Get recognized').waitFor(); await wait(1200);
    await shot('find-1-discover', { search: vis(page.locator('.searchbox')), charts: link('Charts'), beats: link(/^Beats/), radio: vis(page.locator('a[href="/radio"]')), judge: link('Judge new music') });
    await vis(page.locator('.searchbox')).click(); await vis(page.getByPlaceholder('Artists, songs and more')).fill('night'); await wait(1500); await shot('find-2-search', { box: vis(page.getByPlaceholder('Artists, songs and more')) });
    await page.goto(`${town.url}/charts/songs`); await wait(1500); await shot('find-3-charts');
    await page.goto(`${town.url}/u/minaray`); await wait(1500); await shot('find-4-artist', { follow: btn('Follow'), message: vis(page.getByRole('button', { name: /Message/ })) });
    await page.goto(`${town.url}/`); await text('Judge now').waitFor(); await wait(1200); await shot('find-5-feed', { ...nav, play: vis(page.locator('button[aria-label^=Play]')), like: vis(page.getByRole('button', { name: /^Like/ })), comment: vis(page.getByRole('button', { name: /Comment/ })), share: vis(page.getByRole('button', { name: /^Share/ })) });
    await page.goto(`${town.url}/radio`); await wait(1500); await shot('find-6-radio');
    await page.goto(`${town.url}/me`); await wait(1500); await shot('find-7-me');
  },
  async judge() {
    await page.goto(`${town.url}/`); await btn('Judge now').click(); await text('judged today').waitFor(); await shot('judge-1-go', { go: btn('Go'), how: btn('How it works') });
    await btn('Go').click(); await text('Impression').waitFor(); await wait(1500); await shot('judge-2-hear');
    for (const [k, n] of [['Bars', 8], ['Delivery', 7], ['Impression', 9]]) { const s = vis(page.getByRole('slider', { name: k })), b = await s.boundingBox(); await page.mouse.click(b.x + 14 + ((b.width - 28) * (n - 1)) / 9, b.y + b.height / 2); }
    await shot('judge-3-marks', { bars: vis(page.getByRole('slider', { name: 'Bars' })), delivery: vis(page.getByRole('slider', { name: 'Delivery' })), impression: vis(page.getByRole('slider', { name: 'Impression' })) });
    const a = (await mine('POST', '/v1/judge/next')).assignment; await later(200_000); await mine('POST', `/v1/judge/${a.id}/ping`, { positionMs: a.needMs + 1000 }); await wait(3500);
    await shot('judge-4-rate', { rate: btn('Rate it'), words: vis(page.locator('textarea')) });
    await btn('Rate it').click(); await text("You've earned", false).waitFor(); await shot('judge-5-who');
  },
};
for (const [n, run] of Object.entries(PARTS)) {
  if (only && !only.split(',').includes(n)) continue;
  try { await run(); console.log('DID', n); } catch (e) { console.log('FAIL', n, String(e.stack || e).slice(0, 700).replace(/\n/g, ' | ')); await shot(`${n}-failed`).catch(() => {}); }
}
await writeFile(path.join(out, 'marks.json'), JSON.stringify(marks));
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop(); process.exit(0);
