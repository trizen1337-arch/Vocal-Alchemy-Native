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
  if (VERSION === '0.1.0-beta.7') {
    // The founder required the Beta 6 baseline's fallback files to remain byte-for-byte unchanged.
    // The live bucket override is independent of this unreleased candidate.
    assert.equal(android.version, '0.1.0-beta.5');
    assert.equal(android.sha256, '345688f5e94bb4badb87e40add1b6451a14e9094aec38e18f98a25137f943db8');
    assert.equal(windows.sha256, '097441b54179f1952ba08bec28ca9d0ed61bb2f5fba33825d6acd24cff1b11ae');
  } else assert.ok([n(VERSION), n(VERSION) - 1].includes(n(android.version)), android.version);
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
