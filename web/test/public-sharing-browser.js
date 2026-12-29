// Render both public pages against the local demo Worker while signed out.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  const id = town.songs.wicked;
  const social = 'http://127.0.0.1:' + town.town;
  const put = path => fetch(social + path, {
    method: 'PUT', headers: { authorization: 'Bearer ' + town.tokens.sots, 'content-type': 'application/json' }, body: '{}',
  });
  assert.equal((await put('/v1/me/public-profile')).status, 200);
  assert.equal((await put('/v1/tracks/' + id + '/share')).status, 200);
  for (const width of [390, 1360]) {
    const context = await browser.newContext({ viewport: { width, height: 800 } });
    const page = await context.newPage();
    await page.goto(town.url + '/artist/sots');
    await page.getByRole('heading', { name: 'Public songs' }).waitFor();
    const song = page.getByRole('link', { name: 'South Wicked' });
    assert.ok((await song.getAttribute('href')).endsWith('/s/' + id));
    await page.goto(town.url + '/s/' + id);
    await page.getByRole('heading', { name: /South Wicked/ }).waitFor();
    assert.ok(await page.locator('audio[controls]').isVisible());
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
