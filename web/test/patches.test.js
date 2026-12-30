// What the website's studio changes in the app's files. An object keeps only the
// last of two entries for one file, without a word, and the first one's changes are lost.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { patches } from '../studio/patches.mjs';

test('every file of the app stands once in patches.mjs', () => {
  const names = [...readFileSync(new URL('../studio/patches.mjs', import.meta.url), 'utf8').matchAll(/^ {2}'([^']+\.kt)':/gm)].map((m) => m[1]);
  assert.ok(names.length > 10);
  assert.deepEqual(names.filter((n, i) => names.indexOf(n) !== i), []);
  assert.deepEqual([...names].sort(), Object.keys(patches).sort());
});
