import assert from 'node:assert/strict';
import test from 'node:test';
import { checkPublication } from './beta-publication-check.mjs';

const site = 'https://deivox.example';
const revision = 'a'.repeat(40);
const android = { file: 'beta.apk', bytes: 100 };
const windows = { from: 'https://release.example/beta.exe', bytes: 200 };
const apkUrl = site + '/v1/app/' + android.file;

function fixture(overrides = {}) {
  const responses = {
    [site + '/get']: () => new Response('Deivox', { headers: { 'x-deivox-site': revision } }),
    [site + '/js/get.js']: () => new Response('https://play.google.com/apps/internaltest/4701677003797973693', {
      headers: { 'x-deivox-site': revision },
    }),
    [site + '/get.json']: () => Response.json(android),
    [site + '/get-windows.json']: () => Response.json(windows),
    [apkUrl]: ({ headers }) => {
      assert.equal(headers.Range, 'bytes=0-3');
      return new Response(Uint8Array.of(80, 75, 3, 4), { status: 206, headers: { 'content-range': 'bytes 0-3/100' } });
    },
    [windows.from]: ({ headers }) => {
      assert.equal(headers.Range, 'bytes=0-1');
      return new Response(Uint8Array.of(77, 90), { status: 206, headers: { 'content-range': 'bytes 0-1/200' } });
    },
    ...overrides,
  };
  return (url, options) => responses[url](options);
}

const check = (ask) => checkPublication(site, revision, { android, windows }, ask);

test('verified metadata and both download routes pass', () => check(fixture()));
test('the Google Play test destination is preserved', () => assert.rejects(
  check(fixture({ [site + '/js/get.js']: () => new Response('no store link', {
    headers: { 'x-deivox-site': revision },
  }) })),
  /Google Play test link is missing/,
));
test('a stale Android release blocks verification', () => assert.rejects(
  check(fixture({ [site + '/get.json']: () => Response.json({ ...android, file: 'previous.apk' }) })),
  /Android download metadata is stale/,
));
test('a stale Windows release blocks verification', () => assert.rejects(
  check(fixture({ [site + '/get-windows.json']: () => Response.json({ ...windows, bytes: 199 }) })),
  /Windows download metadata is stale/,
));
test('valid Android metadata cannot hide a missing hosted APK', () => assert.rejects(
  check(fixture({ [apkUrl]: () => new Response(null, { status: 404 }) })),
  /beta\.apk must serve a downloadable file/,
));
test('valid Windows metadata cannot hide a corrupt or unrelated file', () => assert.rejects(
  check(fixture({ [windows.from]: () => new Response(Uint8Array.of(0, 0), {
    status: 206, headers: { 'content-range': 'bytes 0-1/200' },
  }) })),
  /beta\.exe file signature/,
));
