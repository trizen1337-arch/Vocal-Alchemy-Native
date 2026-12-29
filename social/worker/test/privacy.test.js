// What /privacy says about addresses and logs, held against what is really set up and kept.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { world, keyOf } from './harness.js';
import { scheduled } from '../src/index.js';

const DAY = 24 * 3600_000;
const text = (r) => new TextDecoder().decode(r.body);

test('an upload by the book keeps the line per visit off, and errors on', () => {
  const toml = readFileSync(new URL('../wrangler.toml', import.meta.url), 'utf8');
  const part = (name) => toml.split(`[${name}]`)[1]?.split(/^\[/m)[0] ?? '';
  assert.match(part('observability.logs'), /^enabled = true$/m);
  assert.match(part('observability.logs'), /^invocation_logs = false$/m);
  assert.match(part('observability.traces'), /^enabled = false$/m);
  assert.match(toml, /^TAKEDOWN_CONTACT = "[^@"\s]+@[^"\s]+\.[^"\s]+"/m, 'the legal pages need somebody to write to');
});

test('no internet address stands anywhere in the database, and the scrambled ones go in time without a visitor', async () => {
  const w = world({ AUTH_PEPPER: 'p'.repeat(64) });
  const boss = await w.user('boss');
  const song = await w.track(boss);
  await w.put(`/v1/tracks/${song}/share`, boss);
  const from = { headers: { 'cf-connecting-ip': '203.0.113.77' }, cf: { country: 'US', region: 'Michigan', city: 'Detroit', postalCode: '48201', latitude: '42.33', longitude: '-83.04' } };
  await w.call('POST', '/v1/login', { json: { handle: 'boss', key: keyOf('wrong') }, ...from });
  assert.equal((await w.call('POST', `/s/${song}/heard`, from)).body.counted, true);
  assert.equal((await w.call('POST', '/v1/problems', { json: { id: 'p_aaaaaaaaaaaaaa', kind: 'told', what: 'it broke' }, ...from })).status, 201);
  const all = () => {
    const db = w.env.DB.db;
    return db.prepare(`SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'`).all().map(({ name }) => JSON.stringify(db.prepare(`SELECT * FROM "${name}"`).all())).join('\n');
  };
  for (const word of ['203.0.113', 'Detroit', '48201', '42.33', '83.04']) assert.ok(!all().includes(word), word);
  assert.ok(w.sql(`SELECT COUNT(*) n FROM login_failures`).n > 0);
  w.advance(DAY + 3600_000);
  await scheduled({ scheduledTime: w.now() }, w.env);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM login_failures`).n, 0);
});

test('/privacy says what is written down when something breaks', async () => {
  const page = text(await world({}).get('/privacy'));
  assert.match(page, /No list of visits is kept/);
  assert.match(page, /gone after 7 days/);
});
