// The two pages Google Play asks for: anyone can open them, and they name the app.
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';

const read = async (path, env = {}) => {
  const r = await world(env).get(path);
  assert.equal(r.status, 200, path);
  return new TextDecoder().decode(r.body);
};

test('deleting an account can be done from a page without the app', async () => {
  const page = await read('/delete-account', { SITE_URL: 'https://deivox.example', TAKEDOWN_CONTACT: 'hi@example.com' });
  for (const x of ['Deivox', 'https://deivox.example/settings', 'mailto:hi@example.com', 'What is deleted', 'What is kept']) assert.ok(page.includes(x), x);
});

test('the child safety page says no in the words Google looks for', async () => {
  const page = await read('/child-safety', { TAKEDOWN_CONTACT: 'hi@example.com' });
  for (const x of ['Deivox', 'child sexual abuse and exploitation (CSAE)', 'CSAM', 'NCMEC', 'mailto:hi@example.com']) assert.ok(page.includes(x), x);
});
