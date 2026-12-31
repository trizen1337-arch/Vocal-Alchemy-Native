// Listening, done in a real browser over the demo town, on a phone and at a
// desk: a station, the player with its queue and its keys, looking around, what
// one is asked by, and the long list of tags.
//   node web/test/listen-browser.js [webkit|chromium] [folder for pictures]
import assert from 'node:assert/strict';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [kind = 'chromium', out] = process.argv.slice(2);
const browser = await playwright[kind].launch(), town = await start(), S = town.songs;
const call = (who, method, path, body) => fetch(`http://127.0.0.1:${town.town}${path}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body) }).then((r) => r.json());
let bad = 0;
async function run(name, size, at, work, as = 'sots') {
  const ctx = await browser.newContext({ viewport: size, hasTouch: size.width < 700 }), page = await ctx.newPage(), errors = [];
  await ctx.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); localStorage.setItem('dvx.flag.install', 'true'); } catch { /* not a page */ } });
  // The town's songs are only names: here each has a sound that a script plays, so that the player can be tried without a decoder.
  await ctx.addInitScript(() => {
    window.sounds = [];
    window.Audio = class extends EventTarget { constructor() { super(); this.src = ''; this.at = 0; this.paused = true; this.duration = 120; window.sounds.push(this); setInterval(() => { if (!this.paused) { this.at += 0.2; this.dispatchEvent(new Event('timeupdate')); } }, 200); }
      get currentTime() { return this.at; } set currentTime(v) { this.at = v; this.dispatchEvent(new Event('timeupdate')); } async play() { this.paused = false; setTimeout(() => this.dispatchEvent(new Event('playing')), 10); } pause() { this.paused = true; setTimeout(() => this.dispatchEvent(new Event('pause')), 0); } };
  });
  page.on('pageerror', (e) => errors.push(e.message)); page.setDefaultTimeout(12_000);
  const see = (t, exact = true) => page.getByText(t, { exact }).locator('visible=true').first(), press = (t, exact = true) => page.getByRole('button', { name: t, exact }).locator('visible=true').first().click();
  try {
    await page.goto(`${town.url}/dev/as/${as}?to=${encodeURIComponent(at)}`);
    await work({ page, see, press, state: () => page.evaluate(() => import('/js/player.js').then(({ player: p }) => ({ id: p.current, playing: p.playing, at: Math.round(p.positionMs / 1000), queue: p.queue.map((t) => t.id), next: p.next.map((t) => t.id), station: p.station?.key ?? null, onAir: p.onAir, shuffle: p.shuffle, repeat: p.repeat }))) });
    const spill = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth); assert.ok(spill <= 0, `${spill}px too wide`);
    assert.deepEqual(errors, []); console.log(`ok ${name}`);
  } catch (e) { bad++; console.log(`NOT OK ${name}: ${e.message.slice(0, 700)}${errors.length ? `\n  ${errors.join('\n  ')}` : ''}`); await page.screenshot({ path: `/tmp/listen-${bad}.png` }).catch(() => {}); }
  await ctx.close();
}
const PHONE = { width: 390, height: 844 }, SMALL = { width: 320, height: 568 }, DESK = { width: 1280, height: 800 }, soon = async (f, why, ms = 6000) => { const end = Date.now() + ms; let last; while (Date.now() < end) { try { last = await f(); if (last) return last; } catch (e) { last = e.message; } await new Promise((r) => setTimeout(r, 80)); } throw new Error(`${why}: ${JSON.stringify(last)}`); };

for (const [where, size] of [['phone', PHONE], ['a small phone', SMALL], ['a desk', DESK]]) {
  await run(`a station plays, goes on and opens as a player (${where})`, size, '/listen', async ({ page, see, press, state }) => {
    await see('For you').waitFor(); await page.getByRole('radio', { name: 'Your station' }).click(); await see('More about this station').waitFor(); assert.equal((await state()).id, null, 'looking plays nothing');
    await press('Play the radio'); await soon(async () => (await state()).playing, 'it plays');
    assert.equal((await state()).station, 'you');
    await page.getByLabel('Open the player').click(); await see('Up next').waitFor();
    const was = await state(); await press('Next'); await soon(async () => (await state()).id !== was.id, 'the next one');
    for (let i = 0; i < 9; i++) await press('Next');
    const now = await soon(async () => { const s = await state(); return s.playing && s.next.length > 0 && s; }, 'skips never run out'); assert.equal(now.station, 'you');
    await press('Keep playing').catch(() => {}); await see('Goes with it').click(); await soon(async () => (await page.locator('.lmqueue .row').count()) > 2, 'what goes with it');
  });
}
await run('the dial: quiet it only looks, playing it goes along, and the keys turn it', PHONE, '/radio', async ({ page, see, press, state }) => {
  const dial = (name) => page.getByRole('radio', { name, exact: true }); await see('For you').waitFor(); assert.equal(await dial('Deivox Radio').getAttribute('aria-checked'), 'true');
  await press('Play the radio'); await soon(async () => { const s = await state(); return s.playing && s.station === null; }, 'the line for everybody'); await see('On air').waitFor();
  await dial('Deivox Radio').focus(); await page.keyboard.press('ArrowRight'); await soon(async () => { const s = await state(); return s.playing && s.station === 'you'; }, 'the next station plays');
  await soon(() => page.evaluate(() => { const b = document.querySelector('.rddial'), on = b.querySelector('[aria-checked=true]').getBoundingClientRect(), r = b.getBoundingClientRect(); return Math.abs(on.left + on.width / 2 - r.left - r.width / 2) < 3; }), 'it stands at the needle');
  await press('Pause the radio'); await soon(async () => !(await state()).playing, 'paused'); await dial('First listeners').click(); await see('More about this station').waitFor(); assert.equal((await state()).station, 'you'); assert.equal((await state()).playing, false);
  await press('Play the radio'); await soon(async () => { const s = await state(); return s.playing && s.station === 'new'; }, 'that one plays, and is remembered from then on'); await page.goto(`${town.url}/listen`); await see('Coming up').waitFor(); assert.equal(await dial('First listeners').getAttribute('aria-checked'), 'true');
});
if (out) for (const [name, size] of [['desk', DESK], ['small', { width: 360, height: 640 }], ['tablet', { width: 820, height: 1180 }]]) await run(`the Radio tab as it looks (${name})`, size, '/radio', async ({ page, see, press }) => {
  await see('For you').waitFor(); await page.waitForTimeout(500); await page.screenshot({ path: `${out}/radio-${name}.png` });
  await page.getByRole('radio', { name: 'Your station' }).click(); await see('More about this station').waitFor(); await press('Play the radio'); await see('On air').waitFor(); await page.waitForTimeout(700); await page.screenshot({ path: `${out}/radio-${name}-on.png` });
});
await run('a list: shuffle, repeat, the queue and the keys', DESK, '/liked', async ({ page, see, press, state }) => {
  await soon(async () => (await page.locator('.song').count()) > 2 || (await page.locator('.row').count()) > 2, 'the list'); const got = (await call('sots', 'GET', '/v1/listen/liked')).tracks.map((t) => t.id);
  await page.evaluate(async (id) => { const { player } = await import('/js/player.js'), { api } = await import('/js/core.js'); const l = (await api.get('/v1/listen/liked')).tracks; player.song(l.find((t) => t.id === id), l); }, got[0]);
  await soon(async () => (await state()).playing, 'it plays'); await page.getByLabel('Open the player').click(); await see('Up next').waitFor();
  await press('Shuffle'); assert.equal((await state()).shuffle, true); assert.deepEqual([...(await state()).queue].sort(), [...got].sort()); await press('Shuffle is on'); assert.deepEqual((await state()).queue, got);
  await press('Repeat'); await press('Repeating the list'); await press('Repeating this song'); assert.equal((await state()).repeat, 'off');
  await page.locator('body').press('ArrowRight'); await soon(async () => (await state()).at >= 9, 'ten seconds on'); await page.locator('body').press('Shift+ArrowRight'); await soon(async () => (await state()).id === got[1], 'the next by key');
  await page.locator('body').press('s'); assert.equal((await state()).shuffle, true); await page.locator('body').press('s');
  await page.evaluate(() => document.activeElement?.blur()); // on a button, space presses that button, as it should
  await page.locator('body').press(' '); await soon(async () => !(await state()).playing, 'paused by key'); await page.locator('body').press(' '); await soon(async () => (await state()).playing, 'on again');
  const s = page.getByRole('slider', { name: 'Where in the song' }); await s.focus(); await s.press('End'); await soon(async () => (await state()).at > 60, 'the slider goes'); assert.match(await s.getAttribute('aria-valuetext'), / of /);
});
await run('after a reload it is still there, and starts only when tapped', PHONE, '/station/new', async ({ page, press, state }) => {
  await press('Play the station'); const was = await soon(async () => { const s = await state(); return s.playing && s; }, 'it plays'); await page.reload();
  await page.locator('.mini').waitFor(); const s = await state(); assert.equal(s.id, was.id); assert.equal(s.playing, false); assert.equal(s.station, 'new');
  await page.locator('.mini').getByRole('button', { name: 'Play', exact: true }).click(); await soon(async () => (await state()).playing, 'it goes on');
});
await run('a week of one\'s own: the same songs when they come back, and a note only if they want it', PHONE, '/listen', async ({ page, see, press, state }) => {
  await page.getByRole('radio', { name: 'Your week' }).click(); await see('More about this station').waitFor(); await press('Play the radio'); const was = await soon(async () => { const s = await state(); return s.playing && s; }, 'it plays'); assert.equal(was.station, 'week');
  await page.goto(`${town.url}/station/week`); await see('New every Monday, and the same all week').waitFor(); const line = (await call('sots', 'GET', '/v1/radio/station?key=week')).line.map((t) => t.id); assert.deepEqual(was.queue.slice(0, line.length), line);
  await page.goto(`${town.url}/listening`); await page.getByRole('switch', { name: 'Tell me about my new week' }).click(); await soon(async () => (await call('sots', 'GET', '/v1/listen/settings')).tell, 'kept');
});
await run('looking around: from a feel to its songs, and more or less of it', PHONE, '/explore?in=mood', async ({ page, see, press }) => {
  await page.locator('a.chip', { hasText: 'Dark' }).first().click(); await see('Night Shift').waitFor(); await press('More of this');
  await soon(async () => (await call('sots', 'GET', '/v1/listen/settings')).more.some((x) => x.key === 'mood:dark'), 'it is kept'); await press('More of this'); await soon(async () => !(await call('sots', 'GET', '/v1/listen/settings')).more.length, 'and taken back');
});
await run('your listening: what it goes by, starting over, and off', PHONE, '/listening', async ({ page, see, press }) => {
  await see('What it goes by').waitFor(); await see('Trap').waitFor(); await press('Start over', false); await page.getByRole('dialog').getByRole('button', { name: 'Start over', exact: true }).click(); await see('Nothing yet. Play and like a few songs.').waitFor();
  await page.getByRole('switch', { name: 'Suggest by what I play' }).click(); await soon(async () => (await call('sots', 'GET', '/v1/listen/settings')).personal === false, 'off'); await soon(async () => (await page.getByText('What it goes by').count()) === 0, 'nothing of it left');
  await page.getByRole('switch', { name: 'Suggest by what I play' }).click(); await soon(async () => (await call('sots', 'GET', '/v1/listen/settings')).personal === true, 'on again');
});
await run('tags: found by another name, by the group and by hand, and kept with the song', PHONE, `/edit/${S.moving}`, async ({ page, see, press }) => {
  await see('How does it sound?').waitFor(); await press('All 233'); const d = page.getByRole('dialog'), find = d.getByPlaceholder('Type to find one');
  await find.fill('rnb'); await d.getByRole('checkbox', { name: /^R&B/ }).first().click(); await find.fill('swamp funk'); await d.getByRole('button', { name: 'Add “swamp funk”' }).click(); await d.getByRole('checkbox', { name: 'Swamp funk' }).first().waitFor();
  await find.fill('trap'); await d.getByRole('checkbox', { name: 'Trap', exact: true }).first().click(); await see('4 is the most. Take one off first').waitFor(); await press('Done');
  await press('Say more about it'); await page.getByRole('radio', { name: 'Lively' }).click(); await page.getByLabel('Key', { exact: true }).fill('F# major'); await press('Save');
  const m = await soon(async () => { const { track: t } = await call('sots', 'GET', `/v1/tracks/${S.moving}`), { music } = await call('sots', 'GET', `/v1/tracks/${S.moving}/music`); return t.sound.includes('swamp funk') && { t, music }; }, 'saved');
  assert.deepEqual(m.t.sound, ['lo-fi', 'boom bap', 'r&b', 'swamp funk']); assert.equal(m.music.numbers.find((n) => n.facet === 'energy').value, '4'); assert.equal(m.music.numbers.find((n) => n.facet === 'key').value, 'F# major');
  assert.ok(m.music.words.some((w) => w.facet === 'mood' && w.term === 'hopeful'), 'what was there stays');
});
await run('a song says what it is like and who says so', DESK, `/track/${S.gold}`, async ({ see, press }) => {
  await see("What it's like").waitFor(); await press("What it's like"); await see('Said by the artist').waitFor(); await see('Goes with it').waitFor();
});
console.log(`listen in ${kind}: ${bad} not ok`);
await browser.close(); town.stop(); process.exit(bad ? 1 : 0);
