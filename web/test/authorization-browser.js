// Run with Playwright installed: node web/test/authorization-browser.js
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { jpeg } from '../../social/worker/test/fakes.js';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright');
const browser = await chromium.launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
try {
  const social = 'http://127.0.0.1:' + town.town;
  async function write(method, path, token, payload) {
    const photo = payload instanceof Uint8Array;
    const res = await fetch(social + path, {
      method, headers: { authorization: 'Bearer ' + token, 'content-type': photo ? 'image/jpeg' : 'application/json' },
      body: photo ? payload : JSON.stringify(payload),
    });
    assert.ok(res.ok, `${method} ${path}: ${res.status}`);
    return res.json();
  }

  const host = town.tokens.sots, guest = town.tokens.kaylo;
  await write('PUT', '/v1/users/kaylo/follow', host);
  await write('PUT', '/v1/users/sots/follow', guest);
  const { room } = await write('POST', '/v1/rooms', host, { name: 'Private test room', kind: 'private', people: ['kaylo'] });
  const { room: withPicture } = await write('PUT', `/v1/rooms/${room.id}/picture`, host, jpeg(900));
  const image = withPicture.picture;
  assert.match(image, /^\/v1\/pictures\//);

  const member = await browser.newContext();
  const outsider = await browser.newContext();
  const signedOut = await browser.newContext();
  await member.addCookies([{ name: 'deivox', value: guest, url: town.url, httpOnly: true }]);
  await outsider.addCookies([{ name: 'deivox', value: town.tokens.minaray, url: town.url, httpOnly: true }]);
  const first = await member.request.get(town.url + image);
  assert.equal(first.status(), 200);
  assert.equal(first.headers()['cache-control'], 'private, no-store');
  assert.equal((await outsider.request.get(town.url + image)).status(), 404);
  assert.equal((await signedOut.request.get(town.url + image)).status(), 401);
  const oldUrl = image.replace(/^\/v1\/pictures\//, '/i/');
  assert.equal((await signedOut.request.get(town.url + oldUrl)).status(), 404);
  await write('DELETE', `/v1/rooms/${room.id}/members/kaylo`, host);
  assert.equal((await member.request.get(town.url + image)).status(), 404);
  console.log('Private room image authorization and revocation passed through the website');
} finally {
  town.stop();
  await browser.close();
}
