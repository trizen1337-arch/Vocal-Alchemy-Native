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
const nav = { feed: btn('Feed'), studio: btn('Studio'), plus: btn('Make something'), discover: btn('Discover'), me: btn('Me') };
const ready = async () => { await page.waitForFunction(() => document.querySelector('#studio.on') || document.body.innerText.includes("didn't open"), null, { timeout: 60_000 }); await wait(1500); };

// Where things stand in the studio, which is one picture to the browser: x, y, width, height.
const S = {
  share: [324, 4, 48, 48], menu: [364, 4, 44, 48], red: [170, 793, 72, 72], dnd: [63, 495, 286, 56], beats: [156, 4, 46, 48], tracks: [106, 4, 46, 48], metro: [357, 805, 48, 48], start: [119, 805, 48, 48], play: [245, 805, 48, 48], sliders: [6, 805, 48, 48],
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

/** A wheel turned over one place: right, and down. */
const slide = async (x, y, dx, dy = 0, ms = 700) => { await page.mouse.move(x, y); await page.mouse.wheel(dx, dy); await wait(ms); };
/** A beat with a short take on it. */
const take = async () => { await page.goto(town.url + '/beats'); await wait(2000); await vis(page.locator('.beatrow a')).click(); await wait(1500); await btn('Record on it').click(); await inStudio(); await tap(206, 829, 1500); await tap(206, 523, 7000); await tap(206, 829, 2500); };
/** Until the beat that is being made is there. */
const made = async () => { for (let i = 0; i < 300 && !/\|made\|/.test((await room('(r) => (r.ready && r.controls ? r.controls.beat() : null)').catch(() => '')) || ''); i++) await wait(200); };
const PARTS = {
  async join() {
    lesson('1', 'Get in', 'Make your account. It is free.');
    await page.goto(town.url + '/'); await ready();
    await step('Open the website, then tap Feed.', 'deivox.risingsunresell.workers.dev', nav.feed, { after: 1500 });
    for (const [k, v] of [['Handle', 'kidcomet'], ['Artist name', 'Kid Comet'], ['Password', 'three words here'], ['Confirm password', 'three words here']]) await field(k).fill(v);
    await page.evaluate(() => document.activeElement.blur());
    { const q = await boxOf(field('Handle')), z = await boxOf(field('Confirm password')); await step('Fill in these boxes.', 'The handle is your @name, with no spaces.', [q[0], q[1], q[2], z[1] + z[3] - q[1]], { act: async () => {} }); }
    await vis(page.getByLabel('Date of birth')).fill('1999-05-14'); await page.evaluate(() => document.activeElement.blur());
    await btn('Join').scrollIntoViewIfNeeded();
    await step('Add your birthday, then tap Join.', 'Deivox is for 18 and up. No invite code? Leave it empty.', [vis(page.getByLabel('Date of birth')), btn('Join')], { tapOn: 1, after: 2500 });
    await text('Write this down').waitFor();
    await step('Save this code somewhere safe.', 'It gets you back in if you forget your password.', [vis(page.locator('.codebox')), btn('I have it somewhere safe')], { tapOn: 1, after: 2500 });
    await text('Judge now').waitFor(); await wait(1500);
    await step("You're in! These buttons take you everywhere.", null, [nav.feed, nav.studio, nav.plus, nav.discover, nav.me], { act: null, look: 'map' });
  },
  async song() {
    lesson('2', 'Make your first song', 'Pick a beat, press the red button, sing or rap.');
    await home();
    await step('Tap the big + button.', null, nav.plus);
    await step('Tap Find a beat.', 'A beat is the music you sing or rap over.', vis(page.getByRole('button', { name: /^Find a beat/ })), { after: 1800 });
    await step('Tap play to hear a beat. Like it? Tap its name.', null, [vis(page.locator('.beatplay')), vis(page.locator('.beatrow a'))], { tapOn: 1, after: 1800 });
    await step('Tap Record on it.', 'If your phone asks to use the microphone, say yes.', btn('Record on it'), { act: async ([[x, y, w, h]]) => { await page.touchscreen.tap(x + w / 2, y + h / 2); await inStudio(); } });
    await step('Headphones on. Tap the red button.', null, S.red, { after: 1500 });
    await step('Tap Record and go!', 'The beat starts. Everything you sing or say is recorded.', S.dnd, { after: 9000 });
await step('Done? Tap the red button again.', null, S.red, { before: 0, after: 2500 });
    await step('Go back to the start, then press play.', 'Not happy? Tap Retake to record it again.', [S.start, S.play], { before: 0, act: async () => { await tap(143, 829, 700); await tap(269, 829, 2500); await tap(269, 829, 900); } });
  },
  async voice() {
    lesson('3', 'Make your voice sound good', 'You are still in your song. Nothing here can break it.');
    await step('Tap Effects.', null, S.effects, { after: 1500 });
    await step('Tap a name to try that sound.', 'Press play to listen. Slide sideways for more.', [8, 196, 340, 48], { act: async () => tap(189, 224, 1500) });
    await step('Want more or less of it? Turn a knob.', 'Or tap its number and type the one you want.', [66, 391, 280, 138], { act: async () => { await tap(127, 448, 1500); await peek('typing'); await tap(206, 110, 1200); } });
    await step('A bit off key? Tap Tune.', null, S.tune, { after: 1500 });
    await step('Turn this on.', 'It pulls your voice onto the right notes.', S.switch_, { after: 2500 });
    await step('Too loud or too quiet? Tap the sliders.', null, S.sliders, { after: 1500 });
    await step('Tap Mix for me.', 'Deivox sets how loud everything is.', [8, 632, 396, 44], { after: 7000 });
    await step('Tap Keep it.', null, [16, 810, 380, 48], { after: 2000 });
  },
  async post() {
    lesson('4', 'Put your song out', 'Name it, post it, send it to your friends.');
    await wait(500);
    await step('Tap the arrow at the top.', null, S.share);
    await step('Tap Post to Deivox.', null, [110, 56, 256, 46], { act: async () => { await tap(200, 80, 1500); await page.getByLabel('Name', { exact: true }).first().waitFor({ timeout: 60_000 }); await wait(1500); } });
    await field('Name').fill('First Light'); await page.evaluate(() => document.activeElement.blur()); await wait(1500);
    await step('Give it a name, then tap Post it.', 'Everything else here can wait.', [field('Name'), btn('Post it')], { act: async () => { await btn('Post it').click(); await wait(2500); } });
    const ok = btn('Accept house rules');
    if (await ok.count()) { await step('First time? Read the house rules, then accept.', null, ok, { act: async () => { await ok.click(); await wait(2500); if (!/track/.test(page.url())) await btn('Post it').click().catch(() => {}); await page.waitForURL(/\/track\//, { timeout: 30_000 }); await wait(6500); } }); }
    await step("It's up! Now tap Share.", 'Judges score it without knowing it is yours.', btn('Share'));
    await step('Tap Send a link and text it to your friends.', 'They can listen without an account.', vis(page.getByRole('button', { name: /^Send a link/ })), { act: null });
  },
  async find() {
    lesson('5', 'Find songs and people', 'Hear what others make, and follow who you like.');
    await home();
    await step('Tap Discover.', null, nav.discover, { after: 1800 });
    await step('Just want to listen? Tap play on the radio.', 'It is free, with no ads.', [27, 87, 54, 54], { act: async () => {} });
    await vis(page.locator('.searchbox')).click(); await wait(700);
    await vis(page.getByPlaceholder('Artists, songs and more')).fill('mina'); await page.evaluate(() => document.activeElement.blur()); await wait(1500);
    const person = vis(page.getByText('Mina Ray', { exact: true })), b = await person.boundingBox();
    await step('Looking for someone? Type a name, then tap it.', 'It finds songs and beats too.', [vis(page.getByPlaceholder('Artists, songs and more')), [12, Math.round(b.y - 14), 388, 60]], { act: async () => { await person.click(); await wait(2000); } });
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
    await step('Say what works and what could be better.', 'Name a part, like the hook or the voice.', [20, 557, 372, 84], { act: async () => {} });
    const a = (await mine('POST', '/v1/judge/next')).assignment; await later(200_000); await mine('POST', `/v1/judge/${a.id}/ping`, { positionMs: a.needMs + 1000 }); await btn('Rate it').waitFor(); await mine('GET', '/v1/community-rules').then((p) => mine('POST', '/v1/me/rules', { version: p.version, accepted: true }));
    await step('Keep listening until this turns gold. Then tap it.', null, btn('Rate it'), { after: 2000 });
    await wait(2000);
    await step('Now you see whose song it was.', 'Helpful words earn credits. Credits get your own song heard.', [50, 74, 312, 100], { act: null });
  },
  async quick() {
    lesson('7', 'Make a beat the easy way', 'No skills needed. Deivox makes it, you pick.');
    await home();
    await step('Tap the big + button.', null, nav.plus);
    await step('Tap Make a beat.', null, vis(page.getByRole('button', { name: /^Make a beat/ })), { act: async ([[x, y, w, h]]) => { await page.touchscreen.tap(x + w / 2, y + h / 2); for (let i = 0; i < 300 && !/\|made\|/.test((await room('(r) => (r.ready && r.controls ? r.controls.beat() : null)').catch(() => '')) || ''); i++) await wait(200); await wait(2500); } });
    await step('Pick a style. The beat plays by itself.', 'Slide sideways for more: R&B, rock, country and others.', [14, 53, 384, 40], { act: async () => {} });
    await step('Not feeling it? Tap Another.', null, [16, 417, 186, 76], { act: async ([[x, y, w, h]]) => { await page.touchscreen.tap(x + w / 2, y + h / 2); await wait(500); for (let i = 0; i < 300 && !/\|made\|/.test(await room('(r) => r.controls.beat()') || ''); i++) await wait(200); await wait(2500); } });
    await step('Love it? Tap Open in the studio.', null, [210, 804, 186, 52], { act: async () => { await tap(303, 830); for (let i = 0; i < 200 && await room('(r) => r.controls.beat()'); i++) await wait(200); await wait(4000); } });
    await step('Add your voice: tap the red button, then Record.', 'It gets its own line under the beat. Then do lessons 3 and 4.', S.red, { after: 1500 }); await peek('quick-dnd', 0); await tap(206, 523, 4000); await peek('quick-rec', 0); await tap(206, 829, 1800); await peek('quick-done');
  },
  async drums() {
    lesson('8', 'Build your own drums', 'Put every hit where you want it.');
    await home(); await btn('Studio').click(); await ready();
    await step('Tap Studio, then Start empty.', 'Have songs? Tap + New song, then Blank project.', [nav.studio, [15, 494, 380, 88]], { tapOn: 1, after: 3500 });
    await step('Tap Beats.', null, S.beats, { after: 1200 });
    await step('Tap + Beat track.', null, [134, 310, 144, 52], { after: 2500 });
    const col = (n) => 86 + n * 20.75, row = { kick: 205, snare: 253, clap: 301, hat: 349 }, put = async (r, ...n) => { for (const x of n) await tap(col(x), row[r], 160); };
    await put('kick', 0, 7, 10);
    await step('Tap a box. The sound plays at that moment.', 'Each row is one sound. Left to right is time.', [7, 184, 398, 42], { act: async () => { await put('snare', 4, 12); await put('hat', 0, 2, 4, 6, 8, 10, 12, 14); } });
    await step('Tap the green play button to hear it.', null, [354, 112, 50, 42], { before: 700, after: 2600 });
    await tap(379, 133, 700);
    await step('Tap Place four times.', 'Now your drums play four times in a row in your song.', [8, 681, 396, 42], { act: async () => { for (let i = 0; i < 4; i++) await tap(206, 701, 700); } });
  },
  async notes() {
    lesson('9', 'Add a melody by hand', 'You are still in the song from lesson 8.');
    await wait(2500);
    await step('Tap the little + next to Beats 1.', null, [87, 60, 44, 44], { after: 1200 });
    await step('Tap Instrument.', null, [92, 163, 270, 44], { after: 2500 });
    await step('Pick a sound, then tap the X.', null, [[8, 396, 396, 42], [364, 60, 44, 44]], { act: async () => { await tap(100, 417, 2500); await tap(388, 82, 1500); } });
    await step('Tap Notes.', null, [333, 64, 70, 36], { after: 1200 });
    await step('Tap Draw notes.', null, [143, 458, 124, 56], { after: 1500 });
    await step('Tap the grid to place notes.', 'Higher up sounds higher. Left to right is time.', [50, 238, 354, 490], { act: async () => { for (const [x, y] of [[70, 470], [115, 422], [160, 374], [206, 422], [252, 350], [297, 374], [343, 422]]) await tap(x, y, 450); } });
    await step('Tap the green play button to hear it.', 'Tap a note and pull its end to make it longer.', [334, 112, 50, 42], { after: 2500 });
    await peek('notes-going', 0); await tap(359, 133, 800); await tap(129, 28, 1500); await peek('notes-song');
  },
  async fxlook() {
    lesson('x', 'spots', ''); await take();
    await tap(176, 764, 1500); await peek('f-open');
    await tap(90, 224, 1000); await peek('f-say');
    await tap(200, 290, 600); await page.keyboard.type('warm, clear words, a little reverb', { delay: 15 }); await peek('f-said', 900);
    await tap(372, 224, 900); await peek('f-back');
    await slide(200, 300, 4000); await peek('f-end');
    await tap(360, 300, 1200); await peek('f-add');
    await slide(200, 270, 400); await peek('f-kinds'); await slide(200, 270, 400); await peek('f-kinds2');
    await slide(200, 270, -4000); await tap(150, 224, 600); await page.keyboard.type('room', { delay: 15 }); await peek('f-search', 900);
    await tap(150, 340, 1500); await peek('f-picked');
  },
  async beatlook() {
    lesson('x', 'spots', ''); await home(); await nav.plus.click(); await wait(900); await vis(page.getByRole('button', { name: /^Make a beat/ })).click(); await made(); await wait(2500);
    await peek('m-made'); await tap(206, 530, 800); await peek('m-shape');
    for (const n of [1, 2, 3, 4, 5]) { await slide(206, 600, 0, 420); await peek(`m-shape${n}`); }
    await slide(206, 600, 0, -6000); await tap(206, 680, 900); await peek('m-closed');
    await tap(303, 830); for (let i = 0; i < 200 && await room('(r) => r.controls.beat()'); i++) await wait(200); await wait(4000); await peek('m-open');
    await tap(179, 28, 1500); await peek('m-steps');
    await tap(318, 82, 1000); await peek('m-pads'); await tap(376, 82, 1000); await peek('m-sound');
    await tap(255, 82, 800); await tap(124, 132, 900); await peek('m-pattern'); await tap(206, 600, 700); await tap(38, 132, 1200); await peek('m-kits');
  },
  async walk() {
    lesson('x', 'spots', '');
    await home(); await nav.studio.click(); await ready(); await peek('w-in', 2500);
    await tap(206, 480, 4500); await peek('w-third'); await tap(20, 28, 2500); await peek('w-list');
    await page.goto(town.url + '/beats'); await wait(2000); await vis(page.locator('.beatrow a')).click(); await wait(1500); await btn('Record on it').click(); await inStudio();
    await tap(206, 829, 1500); await tap(206, 523, 6000); await peek('w-going', 0); await tap(206, 829, 2500); await peek('w-take');
    await tap(244, 764, 1200); await peek('w-ask');
  },
  async bandlab() {
    lesson('10', 'Coming from BandLab?', 'You know most of this already. Here is where it sits.');
    await home(); await nav.studio.click(); await ready(); await wait(800);
    await step('Your Library is the Studio tab.', 'Tap a song to open it.', [nav.studio, [14, 208, 384, 62]], { act: async () => { await tap(180, 238, 5000); await tap(388, 709, 900); } });
    await peek('b-song');
    await step('Add Track is this +.', null, [8, 511, 50, 50], { after: 1400 });
    await step('Voice, instruments, drums, sampler: all here.', null, [10, 346, 392, 374], { act: async () => {} });
    await step('Bring a BandLab song over with Import.', 'Save its tracks as WAV in BandLab first.', [18, 736, 184, 116], { act: async () => { await tap(385, 322, 1000); } });
    await peek('b-closed');
    await step('AutoPitch is called Tune.', null, [97, 737, 88, 54], { act: async () => {} });
    await step('Effects and presets are here.', null, [198, 737, 68, 54], { act: async () => {} });
    await step('Mix View is the sliders.', 'Mastering is in there too.', S.sliders, { act: async () => {} });
    await step('Done? The arrow posts it or saves it as a file.', null, S.share, { act: null });
  },
};
for (const [n, run] of Object.entries(PARTS)) {
  if (only && n !== 'join' && !only.split(',').includes(n)) continue;
  try { await run(); console.log('DID', n); } catch (e) { console.log('FAIL', n, String(e.stack || e).slice(0, 700).replace(/\n/g, ' | ')); await peek(`${n}-failed`).catch(() => {}); }
}
await writeFile(path.join(out, 'marks.json'), JSON.stringify({ which, size: [412, 868], lessons }));
for (const s of [...new Set(said)].slice(0, 20)) console.log('SAID', s);
await browser.close(); town.stop(); process.exit(0);
