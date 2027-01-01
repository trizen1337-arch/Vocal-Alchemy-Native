import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';

const at = new URL('../../app/src/main/assets/lessons/', import.meta.url), read = (n) => JSON.parse(readFileSync(new URL(n, at), 'utf8'));
const withSame = new Function(`${/export (const withSame = .*)/.exec(readFileSync(new URL('../public/js/lessons.js', import.meta.url), 'utf8'))[1]}; return withSame;`)();

test('the lessons for under 18: safety first, every picture there, and no number that points elsewhere', () => {
  const young = withSame(read('young.json').groups, read('lessons.json').groups).flatMap((g) => g.lessons), glyphs = readFileSync(new URL('../public/js/glyphs.js', import.meta.url), 'utf8');
  assert.deepEqual(young.slice(0, 3).map((l) => l.id), ['safe', 'report', 'flag']);
  const all = new Set([...readdirSync(at), ...readdirSync(new URL('young/', at)).map((n) => `young/${n}`)]), used = new Set();
  for (const l of young) {
    assert.ok(l.steps?.length, l.id ?? l.same);
    for (const s of l.steps) { if (s.picture) { assert.ok(all.has(s.picture), s.picture); used.add(s.picture); } else assert.ok(new RegExp(`\\n  ${s.icon}: `).test(glyphs), s.say); }
    assert.ok(![l.title, l.about, ...l.steps.flatMap((s) => [s.say, s.more ?? ''])].some((t) => /lessons? \d/.test(t)), l.id);
  }
  assert.deepEqual([...all].filter((n) => n.startsWith('young/') && !used.has(n)), []);
  for (const id of ['1', '2', '4', '5', '6']) assert.ok(!young.some((l) => l.id === id));
});
