// node test/comments/run.mjs first.txt : what the rules make of the made-up comments
import { readFileSync } from 'node:fs';
import { readCritique } from '../../src/critique.js';
export const groupOf = (k) => (k === 'useful' ? 'pays' : k === 'insult' || k === 'hate' ? 'low' : 'no');
export const load = (f) => readFileSync(new URL(f, import.meta.url), 'utf8').split('\n').filter((l) => l && !l.startsWith('#')).map((l) => {
  const [want, text, m] = l.split(' | ').map((x) => x.trim());
  const [bars, delivery, impression] = (m ?? '').split(' ').map(Number);
  return { want, text, marks: m ? { bars, delivery, impression } : null };
});
if (process.argv[2]) {
  let ok = 0; const rows = load(process.argv[2]);
  for (const r of rows) { const c = readCritique(r.text, { marks: r.marks }), g = groupOf(c.kind); if (g === r.want) ok++; else console.log(`${r.want} -> ${g} (${c.kind})  ${r.text}\n      parts ${c.parts}; fixes ${c.fixes}; keeps ${c.keeps}; places ${c.places}`); }
  console.log(`${ok} of ${rows.length} right`);
}
