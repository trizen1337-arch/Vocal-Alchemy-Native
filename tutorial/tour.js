// A new person's first hour in Deivox, over the invented demo town: joins,
// records on a beat, makes the voice sound good, posts, makes a beat, finds
// music and judges. Every picture comes with the places worth a circle.
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, which = 'live', dpr = '3', only = ''] = process.argv.slice(2);
const here = path.dirname(fileURLToPath(import.meta.url));
await mkdir(out, { recursive: true });
const beat = await readFile(path.join(here, 'beat.opus'));
const town = await start();
{ // Open sign-up, as on the live site: the invented owner gets a password and two-step first.
  const { keyOf } = await import('../../social/worker/test/harness.js'), to = async (m, p, b) => { const r = await fetch(`http://127.0.0.1:${town.town}${p}`, { method: m, headers: { authorization: `Bearer ${town.tokens.sots}`, 'content-type': 'application/json' }, body: JSON.stringify(b) }); if (!r.ok) console.log('DID not', p, r.status); };
  await to('POST', '/demo/shop', { site: town.url }); await to('POST', '/v1/me/confirm', { key: keyOf('test-pass-123') });
  await to('PUT', '/v1/admin/enrollment', { open: true, generate: false, rewards: false, suspended: false, credits: 0, minDays: 7, minSongs: 1, dailyUserCap: 0, dailyTotalCap: 0 }); await to('POST', '/demo/shop', { site: '' });
}
const browser = await playwright.chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', `--use-file-for-fake-audio-capture=${path.join(here, 'voice.wav')}`, '--enable-unsafe-swiftshader', '--use-angle=swiftshader'] });
const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: +dpr, hasTouch: true, userAgent: 'Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Mobile Safari/537.36' });
await ctx.addInitScript(() => { try { localStorage.setItem('dvx.flag.install', 'true'); } catch { /* not a page */ } });
// The town's songs are only names: this gives them all one tune to play.
await ctx.route(/\/v1\/(media|beats|judge)\/[^/]+\/(audio|preview)/, (r) => {
  const h = /bytes=(\d+)-(\d*)/.exec(r.request().headers().range || '');
  if (!h) return r.fulfill({ status: 200, contentType: 'audio/ogg', body: beat, headers: { 'accept-ranges': 'bytes' } });
  const a = +h[1], b = h[2] ? Math.min(+h[2], beat.length - 1) : beat.length - 1;
  return r.fulfill({ status: 206, contentType: 'audio/ogg', body: beat.subarray(a, b + 1), headers: { 'accept-ranges': 'bytes', 'content-range': `bytes ${a}-${b}/${beat.length}` } });
});
const page = await ctx.newPage(), said = [];
page.setDefaultTimeout(15_000);
page.on('pageerror', (e) => said.push(`error: ${e.message}`));
page.on('console', (m) => { if (m.type() === 'error' && !/401|favicon|interactive-widget|GPU stall/.test(m.text())) said.push(`console: ${m.text().slice(0, 300)}`); });
const wait = (ms) => page.waitForTimeout(ms);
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
const nav = { feed: btn('Feed'), studio: btn('Studio'), plus: btn('Make something'), radio: btn('Radio'), discover: btn('Discover'), me: btn('Me') };
const ready = async () => { await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 60_000 }); await wait(1500); };

// Where things stand in the studio, which is one picture to the browser: x, y, width, height.
const S = {
  share: [324, 4, 48, 48], menu: [364, 4, 44, 48], red: [170, 793, 72, 72], start: [119, 805, 48, 48], play: [245, 805, 48, 48], sliders: [6, 805, 48, 48],
  effects: [144, 737, 64, 54], tune: [76, 737, 64, 54], retake: [212, 737, 64, 54], names: [132, 202, 236, 44], sound: [159, 204, 60, 40], switch_: [332, 272, 60, 34], close: [366, 204, 40, 40],
};
const lessons = [];
let now = null;
const lesson = (id, title, about) => { now = { id, title, about, steps: [] }; lessons.push(now); };
const boxOf = async (t) => { if (Array.isArray(t)) return t; const b = await t.boundingBox({ timeout: 5000 }); if (!b) throw new Error('nothing to circle'); return [b.x, b.y, b.width, b.height].map(Math.round); };
/** One step: what it looks like before the tap, what to say about it and where to tap. Then it does just that: a finger in the middle of the circle. */
const step = async (say, more, at, { act, before = 500, after = 900, tapOn = 0, look } = {}) => {
  await wait(before);
  const ats = at.length && typeof at[0] === 'number' ? [at] : Array.isArray(at) ? at : [at], boxes = [];
  for (const t of ats) boxes.push(await boxOf(t));
  const id = `${now.id}-${now.steps.length + 1}`;
  await page.screenshot({ path: path.join(out, `${id}.png`), timeout: 60_000 });
  now.steps.push({ id, say, more, boxes, look }); console.log('SHOT', id, JSON.stringify(boxes));
  if (act === null) return;
  if (act) await act(boxes); else { const [x, y, w, h] = boxes[tapOn]; await page.touchscreen.tap(x + w / 2, y + h / 2); }
  await wait(after);
};
/** A picture to look at while making this, not part of it. */
const peek = async (n, ms = 400) => { await wait(ms); await page.screenshot({ path: path.join(out, `x-${n}.png`), timeout: 60_000 }); console.log('SHOT', n); };
const home = async () => { await page.goto(`${town.url}/`); await text('Judge now').waitFor(); await page.locator('button[aria-label^=Play]').first().waitFor(); await wait(1200); };
const inStudio = async () => { await page.waitForFunction(() => location.pathname === '/studio/song', null, { timeout: 40_000 }); await wait(5000); };

const PARTS = {
  async join() {
    lesson('1', 'Get in', 'Make your account. It is free.');
    await page.goto(town.url + '/'); await ready();
    await step('Open the website, then tap Feed.', 'deivox.risingsunresell.workers.dev', nav.feed, { after: 1500 });
    await peek('join-top');
    for (const [k, v] of [['Handle', 'kidcomet'], ['Artist name', 'Kid Comet'], ['Password', 'three words here'], ['Confirm password', 'three words here']]) await field(k).fill(v);
    await page.evaluate(() => document.activeElement.blur());
    await step('Pick a name and a password.', null, field('Handle'), { act: async () => {} });
    await vis(page.getByLabel('Date of birth')).fill('1999-05-14'); await page.evaluate(() => document.activeElement.blur());
    await btn('Join').scrollIntoViewIfNeeded();
    await step('Add your birthday, then tap Join.', null, [vis(page.getByLabel('Date of birth')), btn('Join')], { tapOn: 1, after: 2500 });
    await peek('join-after'); await text('Write this down').waitFor();
    await step('Save this code somewhere safe.', null, [vis(page.locator('.codebox')), btn('I have it somewhere safe')], { tapOn: 1, after: 2500 });
    await peek('join-rules');
    const agree = page.getByRole('button', { name: /agree|accept/i }); if (await agree.count()) { console.log('DID rules', await agree.allInnerTexts()); await step('Read the house rules and agree.', null, vis(agree), { after: 1800 }); }
    await peek('join-in');
    await text('Judge now').waitFor(); await wait(1500);
    await step("You're in! These buttons take you everywhere.", null, [nav.feed, nav.studio, nav.plus, nav.radio, nav.discover, nav.me], { act: null, look: 'map' });
  },
  async song() {
    lesson('2', 'Make your first song', 'Pick a beat, press the red button, rap or sing.');
    await home();
    await step('Tap the big + button.', null, nav.plus);
    await step('Tap Find a beat.', 'A beat is the music you rap or sing over.', vis(page.getByRole('button', { name: /^Find a beat/ })), { after: 1800 });
    await step('Tap play to hear a beat. Like it? Tap its name.', null, [vis(page.locator('.beatplay')), vis(page.locator('.beatrow a'))], { tapOn: 1, after: 1800 });
    await step('Tap Record on it.', 'If your phone asks to use the microphone, say yes.', btn('Record on it'), { act: async ([[x, y, w, h]]) => { await page.touchscreen.tap(x + w / 2, y + h / 2); await inStudio(); } });
    await step('Headphones on. Tap the red button and go!', 'The beat starts, and everything you say is recorded.', S.red, { after: 11000 });
    await step('Finished? Tap the red button again.', 'The beat keeps playing after that. That is normal.', S.red, { before: 0, after: 2500 });
    await step('Tap this to hear it from the start.', 'Not happy? Tap Retake. It starts recording again right away.', [S.start, S.retake], { before: 0, after: 2500, look: 'second' });
    await step('Tap here to stop the music.', 'That is a song started! Lesson 3 makes it sound better.', S.play, { before: 0, after: 900 });
  },
  async voice() {
    lesson('3', 'Make your voice sound good', 'You are still in your song. Nothing here can break it.');
    await step('Tap Effects.', 'Effects change how your voice sounds.', S.effects, { after: 1500 });
    await step('Tap a name to try that sound.', 'Slide the names sideways to see more.', S.names, { act: async () => tap(189, 224, 1500) });
    await step('Tap play and listen. Then try another one.', null, S.play, { act: async () => { await tap(269, 829, 2500); await tap(269, 829, 600); await tap(275, 224, 1200); } });
    await step('A bit off key? Tap Tune.', 'Tune pulls your voice onto the right notes.', S.tune, { after: 1500 });
    await step('Flip this switch on.', 'It finds the right notes for you from the beat.', S.switch_, { after: 3000 });
    await step('Voice too loud or too quiet? Tap the sliders.', null, S.sliders, { after: 1500 });
    await step('Tap Mix for me.', 'Deivox sets how loud everything is.', [8, 632, 396, 44], { after: 7000 });
    await step('Tap Keep it.', 'Press play first if you want to hear it.', [16, 810, 380, 48], { after: 2000 });
    await peek('voice-kept');
  },
  async post() {
    lesson('4', 'Put your song out', 'Save it, name it, and let people hear it.');
    if (!(await room('(r) => r.controls.state()'))?.startsWith?.('song')) console.log('DID state before post', JSON.stringify(await room('(r) => r.controls.state()')));
    await wait(500);
    await step('Tap the arrow at the top.', 'It means: get this song out of the studio.', S.share);
    await step('Tap WAV, 16-bit.', 'That saves the whole song as one file.', [110, 56, 256, 46], { after: 9000 });
    await step('Tap Post to Deivox.', null, [66, 390, 280, 52], { after: 3000 });
    await field('Name').fill('First Light'); await page.evaluate(() => document.activeElement.blur()); await text('Ready,', false).waitFor();
    await step('Give it a name, then tap Post it.', 'Everything else on this page can wait.', [[16, 250, 380, 50], btn('Post it')], { act: async () => { await btn('Post it').click(); await page.waitForURL(/\/track\//); await wait(6500); } });
    await step("It's up! Now tap Share.", 'Up to ten people will score it, without knowing it is yours.', btn('Share'));
    await step('Tap Send a link and text it to your friends.', 'They can listen without an account.', vis(page.getByRole('button', { name: /^Send a link/ })), { act: null });
  },
  async find() {
    lesson('5', 'Find songs and people', 'Hear what others make, and follow who you like.');
    await home();
    await step('Tap Discover.', null, nav.discover, { after: 1800 });
    await step('Just want to listen? Tap play on the radio.', null, [27, 87, 54, 54], { act: async () => {} });
    await step('Looking for someone? Tap here and type.', 'A person, a song, a beat: it finds them all.', vis(page.locator('.searchbox')), { after: 700 });
    await vis(page.getByPlaceholder('Artists, songs and more')).fill('mina'); await page.evaluate(() => document.activeElement.blur()); await wait(1500);
    const person = vis(page.getByText('Mina Ray', { exact: true })), b = await person.boundingBox();
    await step('Tap the one you want.', null, [12, Math.round(b.y - 14), 388, 60], { act: async () => { await person.click(); await wait(2000); } });
    await step('Tap Follow to keep up with them.', 'Their new songs show up in your Feed, under Following.', btn('Follow'));
    await home();
    await step('Back in your Feed, tap the thumb on songs you like.', 'Tap Comment further down to say why.', vis(page.getByRole('button', { name: /^Like/ })));
  },
  async judge() {
    lesson('6', 'Judge songs, get judged', 'Score a song for someone. Then someone scores yours.');
    await home();
    await step('Tap Judge now.', 'It is at the top of your Feed.', btn('Judge now'), { after: 1500 });
    await step('Tap Go. A song starts to play.', 'You are not told whose it is, so it stays fair.', btn('Go'), { after: 1800 });
    const marks = [['Bars', 8], ['Delivery', 7], ['Impression', 9]].map(([k, n]) => [vis(page.getByRole('slider', { name: k })), n]), slide = async () => { for (const [s, n] of marks) { const q = await s.boundingBox(); await page.mouse.click(q.x + 14 + ((q.width - 28) * (n - 1)) / 9, q.y + q.height / 2); } };
    await slide();
    await step('Slide these three to score it.', 'Bars: the words. Delivery: the voice. Impression: does it stick with you?', [12, 356, 388, 210], { act: async () => {} });
    await vis(page.locator('textarea')).fill('The hook stays in my head. Bring the voice up a little.'); await page.evaluate(() => document.activeElement.blur());
    await step('Say what works and what could be better.', 'Be honest and kind. The artist reads this.', [20, 557, 372, 84], { act: async () => {} });
    const a = (await mine('POST', '/v1/judge/next')).assignment; await later(200_000); await mine('POST', `/v1/judge/${a.id}/ping`, { positionMs: a.needMs + 1000 }); await btn('Rate it').waitFor();
    await step('Keep listening until this turns gold. Then tap it.', null, btn('Rate it'), { after: 2000 });
    await text("You've earned", false).waitFor();
    await step('Now you see whose song it was.', 'And you earned a credit. Credits get your own song heard.', [50, 74, 312, 100], { act: null });
  },
  async quick() {
    lesson('7', 'Make a beat the easy way', 'No skills needed. Deivox makes it, you pick.');
    await home();
    await step('Tap the big + button.', null, nav.plus);
    await step('Tap Make a beat.', null, vis(page.getByRole('button', { name: /^Make a beat/ })), { act: async ([[x, y, w, h]]) => { await page.touchscreen.tap(x + w / 2, y + h / 2); for (let i = 0; i < 300 && !/\|made\|/.test((await room('(r) => (r.ready && r.controls ? r.controls.beat() : null)').catch(() => '')) || ''); i++) await wait(200); await wait(2500); } });
    await step('Pick a style. The beat plays by itself.', 'Trap, boom bap, drill and lo-fi are kinds of rap beats.', [14, 53, 384, 40], { act: async () => {} });
    await step('Not feeling it? Tap Another.', 'Tap it as often as you like.', [16, 417, 186, 76], { act: async ([[x, y, w, h]]) => { await page.touchscreen.tap(x + w / 2, y + h / 2); await wait(500); for (let i = 0; i < 300 && !/\|made\|/.test(await room('(r) => r.controls.beat()') || ''); i++) await wait(200); await wait(2500); } });
    await step('Love it? Tap Open in the studio.', null, [16, 804, 380, 52], { act: async () => { await tap(206, 830); for (let i = 0; i < 200 && await room('(r) => r.controls.beat()'); i++) await wait(200); await wait(4000); } });
    await step('Now add your voice. Tap + Audio.', 'It gives your voice its own line under the beat.', [8, 508, 70, 44], { after: 1500 });
    await peek('quick-audio');
    await step('Headphones on. Tap the red button and go!', 'Tap it again when you are done. Then do lessons 3 and 4.', S.red, { after: 4000 });
    await peek('quick-rec', 0); await tap(206, 829, 1500); await tap(269, 829, 600);
  },
  async drums() {
    lesson('8', 'Build your own drums', 'Put every hit where you want it. No playing needed.');
    await home(); await btn('Studio').click(); await ready();
    await step('Tap Studio, then + New song.', 'No songs yet? Then the button is in the middle of the page.', [nav.studio, [211, 744, 185, 52]], { tapOn: 1 });
    await step('Tap Blank project.', 'An empty song. You fill it.', [136, 642, 256, 44], { after: 3500 });
    await step('Tap + Drums.', null, [85, 202, 76, 44], { after: 2500 });
    await peek('drums-pads');
    await step('Tap Steps.', 'Here you place sounds by hand, one tap each.', [211, 65, 63, 34], { after: 1200 });
    const col = (n) => 86 + n * 20.75, row = { kick: 205, snare: 253, clap: 301, hat: 349 }, put = async (r, ...n) => { for (const x of n) await tap(col(x), row[r], 160); };
    await put('kick', 0, 7, 10);
    await step('Tap a box and the sound plays at that moment.', 'Each row is one sound. Left to right is time.', [7, 184, 398, 42], { act: async () => { await put('snare', 4, 12); await put('hat', 0, 2, 4, 6, 8, 10, 12, 14); } });
    await step('Tap the purple button to hear it go round.', 'Change boxes while it plays. Tap a box again to clear it.', S.red, { before: 700, after: 2600 });
    await peek('drums-going', 0); await tap(206, 829, 700);
    await step('Tap Place at bar 1. Then tap it three more times.', 'Now your drums play four times in a row in your song.', [8, 681, 396, 42], { act: async () => { for (let i = 0; i < 4; i++) await tap(206, 701, 700); } });
    await peek('drums-placed-4', 3000);
  },
  async notes() {
    lesson('9', 'Add a melody by hand', 'You are still in the song from lesson 8.');
    await tap(180, 28, 1000);
    await step('Tap the little + next to Beats 1.', null, [88, 60, 44, 44], { after: 900 });
    await step('Tap Instrument.', 'Piano, bass, bells, strings and many more.', [92, 164, 270, 42], { after: 2500 });
    await step('Tap Piano, then tap the X.', 'Or any other sound you like.', [[8, 396, 396, 42], [366, 60, 44, 44]], { act: async () => { await tap(100, 417, 1500); await tap(388, 82, 1500); } });
    await step('Tap Notes.', 'Play is for playing the keys. Notes is for placing them.', [335, 65, 66, 34], { after: 1200 });
    await step('Tap Draw notes.', null, [146, 460, 120, 52], { after: 1500 });
    for (let i = 0; i < 5; i++) { const t = Date.now(); const f = await page.evaluate(() => new Promise((ok) => { let n = 0; const t0 = performance.now(); const go = () => { n++; performance.now() - t0 > 1000 ? ok(n) : requestAnimationFrame(go); }; requestAnimationFrame(go); })); console.log('DID frames on the note page', f, 'in', Date.now() - t, 'ms'); }
    await peek('notes-grid'); await tap(150, 300, 700); await peek('notes-one'); await tap(200, 340, 700); await tap(260, 320, 700); await peek('notes-put');
  },
  async walk() {
    lesson('w', 'walk', '');
    await home(); await nav.studio.click(); await ready(); await peek('w-library');
    await tap(305, 770, 900); await peek('w-newsong');
    await tap(305, 560, 4500); await peek('w-vocal');
    await tap(206, 829, 5000); await peek('w-record'); await tap(206, 829, 1500); await peek('w-recorded');
    await tap(...[388, 28], 900); await peek('w-menu');
  },
  async tiles() {
    lesson('t', 'tiles', '');
    await home(); await nav.plus.click(); await peek('t-plus');
    await vis(page.getByRole('button', { name: /^Record/ })).click(); await inStudio(); await peek('t-record');
    await tap(206, 829, 5000); await peek('t-going'); await tap(206, 829, 1800); await peek('t-take');
    await tap(206, 764, 1500); await peek('t-row');
  },
};
for (const [n, run] of Object.entries(PARTS)) {
  if (only && n !== 'join' && !only.split(',').includes(n)) continue;
  try { await run(); console.log('DID', n); } catch (e) { console.log('FAIL', n, String(e.stack || e).slice(0, 700).replace(/\n/g, ' | ')); await peek(`${n}-failed`).catch(() => {}); }
}
await writeFile(path.join(out, 'marks.json'), JSON.stringify({ which, size: [412, 868], lessons }));
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop(); process.exit(0);
