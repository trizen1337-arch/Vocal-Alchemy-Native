// Leagues and Battle Radio went up on the website while the server didn't have them (ledger PR-011).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handle } from '../src/index.js';
import { asked, missing, WEB, APP } from './routes.js';

const here = async (path) => (await handle(new Request(`http://x${path}`, { method: 'HEAD' }), {})).status;

test('the server has every address the website and the app ask for', async () => {
  for (const [dir, ends, least] of [[WEB, '.js', 150], [APP, '.kt', 170]]) {
    const all = asked(dir, ends);
    assert.ok(all.size > least, `only ${all.size} found in ${dir}`);
    assert.deepEqual(await missing(all.keys(), here), []);
  }
});

test('and an address nobody has is noticed', async () => {
  assert.deepEqual(await missing(['/v1/leagues', '/v1/leaguez', '/v1/battles/x/promote'], here), ['/v1/leaguez']);
});
