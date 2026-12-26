// Prints Barvis's feedback on every test song: node test/listener/show.js [part of a name]
import { CASES, yard, lyricsOf, wroteFor, MEASURED } from './cases.js';
import { readLyrics } from '../../src/listener/words.js';
import { compare } from '../../src/listener/heard.js';
import { check } from '../../src/listener/check.js';
import { listen, asText } from '../../src/listener/listen.js';

export function hear(name, meant = []) {
  const c = CASES[name], style = yard(c, meant), lyrics = readLyrics(lyricsOf(c)), m = MEASURED[c.song], words = check(wroteFor(name), { lyrics, style });
  const heard = m && compare(lyrics, m.heard, m.facts.seconds);
  return { ...listen({ facts: m?.facts, lyrics, heard, words, style }), words, style };
}
if (process.argv[1]?.endsWith('show.js')) {
  let shown = 0, dropped = 0;
  for (const n of Object.keys(CASES).filter((k) => k.includes(process.argv[2] || ''))) {
    const r = hear(n, /meant/.test(n) ? ['buried_voice'] : []);
    console.log(`\n===== ${n}\n${asText(r)}`);
    shown += r.words.good.length + r.words.weak.length; dropped += r.words.dropped.length;
    for (const d of r.words.dropped) console.log(`   (dropped: ${d.why} | ${d.quote} | ${d.say})`);
  }
  console.log(`\nPoints the model made that were kept: ${shown}, dropped: ${dropped}`);
}
