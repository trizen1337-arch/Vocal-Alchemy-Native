const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const bundle = require('./assets.cjs');

test('Windows serves the bundled Studio library but uses its authenticated network session for shared projects', async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'deivox-library-'));
  const origin = 'https://deivox.example.test';
  try {
    fs.mkdirSync(path.join(root, 'js/studio'), { recursive: true });
    const module = fs.readFileSync(path.join(__dirname, '../web/public/js/studio/library.js'), 'utf8');
    fs.writeFileSync(path.join(root, 'js/studio/library.js'), module);
    fs.writeFileSync(path.join(root, '_headers'), '/*\n  Cross-Origin-Opener-Policy: same-origin\n/v1/*\n');
    const calls = [];
    const route = bundle(root, origin, request => { calls.push(request); return Response.json({ songs: [] }); });
    const local = await route(new Request(origin + '/js/studio/library.js'));
    assert.equal(local.status, 200);
    assert.match(local.headers.get('content-type'), /javascript/);
    assert.equal(await local.text(), module);
    assert.equal(calls.length, 0);
    const request = new Request(origin + '/v1/shared?tab=mine', { credentials: 'same-origin' });
    assert.deepEqual(await (await route(request)).json(), { songs: [] });
    assert.equal(calls[0], request);
  } finally { fs.rmSync(root, { recursive: true, force: true }); }
});
