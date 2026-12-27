// How well models small enough for a phone write bars. Made-up lyrics only.
import { askBars, craftOf } from '../../social/worker/src/listener/bars-ask.js';
import { sift, weigh, count, plainLine } from '../../social/worker/src/listener/bars.js';
import { wordsIn } from '../../social/worker/src/listener/words.js';
const [name, way] = process.argv.slice(2);
const SONGS = [
  { style: 'boom bap', bpm: 90, room: [11, 15], part: 'verse', lines: ['The kettle clicks at five and the street still has its coat on', "I count the change for bus fare, there's a hole where it's supposed to go on"] },
  { style: 'trap', bpm: 142, room: [6, 10], part: 'hook', lines: ['Two phones and neither one is ringing', 'Same porch where my uncle did his drinking'] },
  { style: 'country', bpm: 104, room: [8, 12], part: 'verse', lines: ['Your boots are by the door like you just stepped out for a smoke', "The dog still waits at suppertime, I haven't told him it's broke"] },
  { style: 'battle', bpm: 88, room: [11, 15], part: 'verse', lines: ['You rent a car for every video and park it by the curb', "Then walk home in the rain, man, that's a sentence, not a verb"] },
];
const SHORT = 'You write song lyrics with a recording artist: concrete, clever, plain-spoken, deep rhymes. No poster talk, no real names, no slurs.';
async function chat(messages, { max = 700, temperature = 0.9, json = false } = {}) {
  const t = Date.now();
  const r = await (await fetch('http://127.0.0.1:8080/v1/chat/completions', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ messages, max_tokens: max, temperature, chat_template_kwargs: { enable_thinking: false }, ...(json && { response_format: { type: 'json_object' } }) }) })).json();
  return { text: r.choices?.[0]?.message?.content || JSON.stringify(r).slice(0, 300), out: r.usage?.completion_tokens, in: r.usage?.prompt_tokens, s: (Date.now() - t) / 1000 };
}
for (const s of SONGS) {
  const rhyme = wordsIn(s.lines.at(-1)).slice(-3).join(' '), craft = craftOf(s.style);
  const song = { want: 'next', lines: s.lines, line: '', about: '', craft, aim: craft.deep, part: s.part, beat: `${s.bpm} BPM`, room: s.room, rhyme };
  console.log(`\n### ${name} | ${s.style}\n  ${s.lines.join('\n  ')}`);
  for (const w of ['full', 'plain']) {
    let raw = [], n = 0, sec = 0;
    if (w === 'full') { const r = await chat(askBars(song, 'sense'), { max: 1000, json: true }); n += r.out; sec += r.s; try { raw = JSON.parse(r.text).bars; } catch { raw = []; } }
    else {
      const end = wordsIn(s.lines.at(-1)).at(-1);
      const r = await chat([{ role: 'system', content: SHORT }, { role: 'user', content: `${craft.says}\n\nThe song so far:\n${s.lines.join('\n')}\n\nWrite 12 different lines that could come next. Each has ${s.room[0]} to ${s.room[1]} syllables, follows from what was said and rhymes with "${end}". One line each, nothing else.` }], { max: 500 });
      n += r.out; sec += r.s; raw = r.text.split('\n').map((l) => ({ idea: '', bar: plainLine(l) })).filter((x) => x.bar);
    }
    const pile = sift(raw, song);
    console.log(`  -- ${w}: ${raw.length} written, ${pile.length} hold up, ${n} tokens in ${sec.toFixed(0)} s`);
    for (const b of pile.slice(0, 3)) console.log(`     > ${b.text}   (${b.syllables ?? count(b.text)})`);
    if (!pile.length) for (const b of raw.slice(0, 2)) console.log(`     x ${b.bar || b.text}`);
  }
}
