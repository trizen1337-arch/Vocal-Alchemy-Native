// Read-only verification before announcing a release.
// node web/test/beta-publication-check.mjs https://YOUR-SITE GENERATED_SITE_SHA
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';

async function checkArtifact(ask, url, { bytes, magic }) {
  const response = await ask(url, { headers: { Range: `bytes=0-${magic.length - 1}` } });
  try {
    assert.equal(response.status, 206, `${url} must serve a downloadable file`);
    assert.equal(response.headers.get('content-range'), `bytes 0-${magic.length - 1}/${bytes}`, `${url} size`);
    assert.deepEqual(new Uint8Array(await response.arrayBuffer()), new Uint8Array(magic), `${url} file signature`);
  } finally {
    if (!response.bodyUsed) await response.body?.cancel();
  }
}

export async function checkPublication(address, revision, { android, windows }, ask = fetch) {
  assert.match(revision || '', /^[a-f0-9]{40}$/, 'Supply the generated publication commit SHA');
  const origin = new URL(address).origin;
  const live = async (path) => {
    const response = await ask(origin + path, { cache: 'no-store' });
    assert.equal(response.status, 200, path);
    return response;
  };
  const [page, script, apkMetadata, exeMetadata] = await Promise.all([
    live('/get'), live('/js/get.js'), live('/get.json'), live('/get-windows.json'),
  ]);
  await page.body?.cancel();
  assert.equal(page.headers.get('x-deivox-site'), revision, 'Worker snapshot has not activated');
  assert.equal(script.headers.get('x-deivox-site'), revision, 'Download page script is from an earlier snapshot');
  assert.match(await script.text(), /https:\/\/play\.google\.com\/apps\/internaltest\/4701677003797973693/, 'Existing Google Play test link is missing');
  for (const [response, expected, label] of [[apkMetadata, android, 'Android'], [exeMetadata, windows, 'Windows']]) {
    const actual = await response.json();
    assert.deepEqual(actual, expected, `${label} download metadata is stale or differs from the verified release`);
  }
  // The published artifacts are fully hashed during release verification. A range
  // probe verifies that the website resolves each exact release metadata entry.
  await Promise.all([
    checkArtifact(ask, `${origin}/v1/app/${android.file}`, { bytes: android.bytes, magic: [80, 75, 3, 4] }),
    checkArtifact(ask, windows.from, { bytes: windows.bytes, magic: [77, 90] }),
  ]);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [address, revision] = process.argv.slice(2);
  if (!address) throw Error('Supply the site origin and generated publication commit SHA');
  const metadata = (name) => readFile(new URL(`../public/${name}.json`, import.meta.url), 'utf8').then(JSON.parse);
  const [android, windows] = await Promise.all([metadata('get'), metadata('get-windows')]);
  await checkPublication(address, revision, { android, windows });
  console.log('Active Android and Windows downloads verified for ' + revision);
}
