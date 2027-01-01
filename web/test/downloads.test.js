import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { downloadInfo } from '../public/js/get-metadata.js';
import { VERSION } from '../public/js/version.js';

const info = (name) => JSON.parse(readFileSync(new URL(`../public/${name}.json`, import.meta.url)));
const apk = info('get'), exe = info('get-windows');

test('the downloads are the ones of this app, and an unsigned Windows app says so', () => {
  const { android, windows } = downloadInfo(apk, exe);
  // The site goes up before the new files are published, so its own get.json may name the version before. What is
  // published since then stands in the bucket as app/get.json and app/get-windows.json (src/hosted.js).
  const n = (v) => +/^0\.1\.0-beta\.(\d+)$/.exec(v)[1];
  assert.ok([n(VERSION), n(VERSION) - 1].includes(n(android.version)), android.version);
  assert.equal(windows.arch, 'x64');
  assert.equal(windows.signed, false);
  assert.ok(windows.notes.endsWith(`/tag/deivox-v${android.version}`));
});

test('unverified or mismatched assets are omitted without suppressing the other platform', () => {
  const { android, windows } = downloadInfo(apk, { ...exe, from: 'https://example.test/build.exe', bytes: 0 });
  assert.ok(android);
  assert.equal(windows, null);
});

test('Windows metadata works independently of the hosted Android APK override', () => {
  const { android, windows } = downloadInfo(null, exe);
  assert.equal(android, null);
  assert.ok(windows);
});
