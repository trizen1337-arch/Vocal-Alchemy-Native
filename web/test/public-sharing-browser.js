// Render both public pages against the local demo Worker while signed out.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required'] });
const out = process.argv[2];
const town = await start();
try {
  const social = 'http://127.0.0.1:' + town.town;
  const put = path => fetch(social + path, {
    method: 'PUT', headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' }, body: '{}',
  });
  // A song that really plays, posted as people post them: the demo's own hold no sound.
  const { readFile } = await import('node:fs/promises');
  const auth = { authorization: 'Bearer ' + town.tokens.sots }, songMs = 8_007;
  const song = await readFile(new URL('../../social/worker/test/listener/songs/short.opus', import.meta.url));
  const made = await (await fetch(social + '/v1/tracks', { method: 'POST', headers: { ...auth, 'content-type': 'application/json' }, body: JSON.stringify({ title: 'South Wicked', durationMs: songMs, peaks: '1379cgkoszwrnjfb7359dhlpt' }) })).json(), id = made.id;
  assert.equal((await fetch(social + '/v1/tracks/' + id + '/audio', { method: 'PUT', headers: { ...auth, 'content-type': 'audio/ogg' }, body: song })).status, 200);
  assert.equal((await fetch(social + '/v1/tracks/' + id + '/publish', { method: 'POST', headers: { ...auth, 'content-type': 'application/json' }, body: '{}' })).status, 200);
  assert.equal((await put('/v1/me/public-profile')).status, 200);
  assert.equal((await put('/v1/tracks/' + id + '/share')).status, 200);
  // Pictures as a phone sends them.
  const picture = await readFile(new URL('../public/icons/icon-512.png', import.meta.url));
  for (const path of ['/v1/me/avatar', '/v1/tracks/' + id + '/cover']) {
    assert.equal((await fetch(social + path, { method: 'PUT', headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'image/png' }, body: picture })).status, 200);
  }
  const whole = page => page.evaluate(() => [...document.images].length > 0 && [...document.images].every(i => i.complete && i.naturalWidth > 0));
  for (const [width, old] of [[390, false], [390, true], [1360, false]]) {
    const context = await browser.newContext({ viewport: { width, height: 800 }, deviceScaleFactor: 2 });
    const page = await context.newPage(), wrong = [];
    page.on('pageerror', e => wrong.push(e.message));
    page.on('console', m => m.type() === 'error' && wrong.push(m.text()));
    // Safari before 18.4 has no Ogg. Here the box it knows isn't known, so only the way there is looked at.
    if (old) await page.addInitScript(() => { HTMLMediaElement.prototype.canPlayType = () => ''; });
    await page.goto(town.url + '/artist/sots', { waitUntil: 'load' });
    assert.ok(await whole(page), 'every picture on the artist page is there');
    if (out && !old) await page.screenshot({ path: `${out}/share-artist-${width}.png` });
    await page.getByRole('heading', { name: 'Public songs' }).waitFor();
    const link = page.getByRole('link', { name: 'South Wicked' });
    assert.ok((await link.getAttribute('href')).endsWith('/s/' + id));
    await page.goto(town.url + '/s/' + id);
    await page.getByRole('heading', { name: /South Wicked/ }).waitFor();
    await page.waitForLoadState('load');
    assert.ok(await whole(page), 'the cover is there');
    assert.match(await page.locator('.end').textContent(), /^[1-9]\d*:\d\d$|^0:[0-5][1-9]$/);
    if (old) {
      const box = page.waitForResponse(r => r.url().endsWith('/js/caf.js'));
      await page.getByRole('button', { name: 'Play' }).click();
      assert.equal((await box).status(), 200);
      await page.waitForFunction(() => document.querySelector('audio').src.startsWith('blob:'));
    } else {
      await page.getByRole('button', { name: 'Play' }).click();
      await page.getByRole('button', { name: 'Pause' }).waitFor();
      await page.waitForFunction(() => document.querySelector('audio').currentTime > 0.5 && document.querySelector('.now').textContent !== '');
      if (out) await page.screenshot({ path: `${out}/share-song-${width}.png` });
      await page.getByRole('button', { name: 'Pause' }).click();
      assert.equal(await page.locator('audio').evaluate(a => a.paused), true);
      assert.deepEqual(wrong, []);
    }
    assert.equal(await page.locator('a[href^="deivox://"]').count(), 0);
    assert.ok((await page.locator('meta[property="og:title"]').getAttribute('content')).includes('South Wicked'));
    const audio = await page.request.get(town.url + '/s/' + id + '/audio', { headers: { range: 'bytes=0-1' } });
    assert.equal(audio.status(), 206);
    assert.equal((await audio.body()).length, 2);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
    console.log('Signed-out public artist and song passed at', width, 'px');
    await context.close();
  }
} finally {
  await browser.close();
  town.stop();
}
