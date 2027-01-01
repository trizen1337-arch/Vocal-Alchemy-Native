import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

// account.js needs a browser. What it makes of typed numbers doesn't.
const source = readFileSync(new URL('../public/js/account.js', import.meta.url), 'utf8');
const typedDay = new Function(`${/export (function typedDay\(text\) \{[\s\S]*?\n\})/.exec(source)[1]}; return typedDay;`)();
/** As keys are pressed one by one, each after what the box showed. */
const typed = (keys) => [...keys].reduce((shown, k) => typedDay(shown + k).shown, '');

test('a birthday typed on number keys becomes a day', () => {
  for (const keys of ['04272012', '4/27/2012', '04/27/2012']) assert.equal(typedDay(typed(keys)).day, '2012-04-27', keys);
  assert.equal(typed('04272012'), '04/27/2012');
  assert.equal(typedDay('2012-04-27').shown, '04/27/2012');
  assert.equal(typedDay(typed('2/29/2012')).day, '2012-02-29');
});
test('what is no day yet stays empty, and what never will be one is said', () => {
  for (const t of ['', '04', '04/', '04/27', '04/27/201']) assert.deepEqual([typedDay(t).day, typedDay(t).wrong], ['', false], t);
  for (const t of ['13', '04/32', '02/29/2011', '04/27/1012']) assert.deepEqual([typedDay(t).day, typedDay(t).wrong], ['', true], t);
});
test('going back a key works', () => {
  assert.equal(typedDay('04/').shown, '04/'); assert.equal(typedDay('04').shown, '04'); assert.equal(typedDay('04/27/').shown, '04/27/'); assert.equal(typedDay('04/27').shown, '04/27');
});
