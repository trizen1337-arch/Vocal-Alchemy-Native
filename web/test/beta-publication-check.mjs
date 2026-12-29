// Read-only verification against an activated publication snapshot.
// node web/test/beta-publication-check.mjs https://YOUR-SITE GENERATED_SITE_SHA
import assert from 'node:assert/strict';

const [address, revision] = process.argv.slice(2);
if (!address || !/^[a-f0-9]{40}$/.test(revision || '')) throw Error('Supply the site origin and generated publication commit SHA');
const origin = new URL(address).origin;
const path = '/js/get.js';
const raw = 'https://raw.githubusercontent.com/trizen1337-arch/Vocal-Alchemy-Native';
const [page, actual, expected] = await Promise.all([
  fetch(origin + '/get'), fetch(origin + path, { cache: 'no-store' }), fetch(raw + '/' + revision + path),
]);
assert.equal(page.status, 200, '/get must be served');
assert.equal(actual.status, 200);
assert.equal(expected.status, 200);
const activated = actual.headers.get('x-deivox-site');
if (activated) assert.equal(activated, revision, 'Worker snapshot has not activated');
const got = await actual.text();
assert.equal(got, await expected.text(), 'Live /get script differs from the expected publication snapshot');
assert.match(got, /4701677003797973693/);
assert.match(got, /Download APK/);
const installer = got.match(/href="(https:\/\/github\.com\/[^"]+\.exe)"/)?.[1];
assert.ok(installer, 'Windows download is missing');
const file = await fetch(installer, { headers: { Range: 'bytes=0-1' } });
try {
  assert.equal(file.status, 206);
  assert.match(file.headers.get('content-range') || '', /^bytes 0-1\/[1-9]\d+$/);
  assert.deepEqual(new Uint8Array(await file.arrayBuffer()), new Uint8Array([77, 90]));
} finally {
  if (!file.bodyUsed) await file.body?.cancel();
}
console.log('Active download page and Windows EXE verified for ' + revision);
