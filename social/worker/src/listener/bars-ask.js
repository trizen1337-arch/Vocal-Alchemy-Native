// What a language model is asked when somebody writes and wants a bar. First the
// thought, then the bar: asked for the bar alone it strings rhymes together and
// says nothing. What comes back is counted and weighed in bars.js before anyone
// sees it, and a last question picks the ones that hold up.

export const BARS_MODEL = '@cf/deepseek-ai/deepseek-v4.1-flash-1214';
export const BARS_OPTIONS = { max_tokens: 1200, temperature: 0.85, chat_template_kwargs: { enable_thinking: false, thinking: false } };
export const PICK_OPTIONS = { max_tokens: 260, temperature: 0.2, chat_template_kwargs: { enable_thinking: false, thinking: false } };

/**
 * How each style writes. [deep]: how many vowels in a row a good rhyme carries there, as a floor; what songs here do
 * can lift it. [rhyme]: it has to rhyme at all.
 */
export const CRAFT = {
  trap: { name: 'Trap', deep: 2, says: 'Trap: short percussive phrases with air in them, and still a thought in each. One hard, specific picture beats a clever sentence. Slant rhymes stacked on one sound for several bars. Understate the big things.' },
  'boom bap': { name: 'Boom bap', deep: 3, says: 'Boom bap: dense, conversational bars. Long rhymes, rhymes inside the bar, wordplay that pays off on the last word, and metaphors that run over several bars and keep holding when you look twice.' },
  drill: { name: 'Drill', deep: 2, says: 'Drill: cold and matter of fact. Short clauses that slide into each other, detail instead of shouting, a threat left half said. Menace comes from how calm it is.' },
  'lo-fi': { name: 'Lo-fi', deep: 2, says: 'Lo-fi hip hop: half to oneself, late at night. Small true observations, soft rhymes in odd places, humour that hurts a little.' },
  'r&b': { name: 'R&B', deep: 1, says: 'R&B: sung and close, one feeling at a time. Vowels at the ends that can be held. Simple words with one surprising detail, and a line that turns on the listener.' },
  rock: { name: 'Rock', deep: 1, says: 'Rock: plain, physical lines meant to be shouted or strained. Strong verbs, few adjectives, a picture you can stand in. Rhymes are short and land hard.' },
  metal: { name: 'Metal', deep: 1, says: 'Metal: weight and scale, weather, bodies, machines, ruin. Hard consonants, short stressed words, one image driven to its end. No comic-book gore for its own sake.' },
  country: { name: 'Country', deep: 1, says: 'Country: a story with a place, a name and an object in it. Everyday speech, a twist in the last line, wit without winking. The rhymes are clean and simple.' },
  melodic: { name: 'Melodic rap', deep: 2, says: 'Melodic rap: half sung. Short lines on two or three notes, open vowels, the same sound coming back, pain said plainly and then dressed in one expensive or shabby detail.' },
  conscious: { name: 'Conscious', deep: 3, says: 'Conscious rap: an argument made through people and things, never through slogans. Long rhymes and layered meanings, and the writer is not let off either.' },
  storytelling: { name: 'Storytelling', deep: 2, says: 'Storytelling: something happens in every bar. Who, where, what they had in their hand. Dialogue. The rhyme never bends what happened.' },
  battle: { name: 'Battle', deep: 3, says: 'Battle rap: set up and punch. The setup sounds innocent, the last words flip it. Double and triple meanings, named schemes, personal and exact. No slurs: they are what people say when they have no punch.' },
};
export const craftOf = (name) => CRAFT[String(name || '').toLowerCase()] || null;

const PARTS = {
  hook: 'This is the hook: few words, one idea, something a room can say back after hearing it once. Repeating a word on purpose is fine here.',
  chorus: 'This is the chorus: few words, one idea, something a room can sing back after hearing it once.',
  verse: 'This is a verse: every bar moves the thought or the story on.',
  bridge: 'This is the bridge: look at it from somewhere the song has not stood yet.',
  intro: 'This is the intro: say little, and make them want the next line.',
  outro: 'This is the outro: let it land. Answer the first line or leave it open on purpose.',
};

const SYSTEM = `You are Barvis, a writer in the room with a recording artist. You hand them bars they could say next, at the level of the lyricists other writers study.

A bar has to do two jobs at once. First it says something: a claim, a memory, a threat, a joke, a picture, that follows from the line before and that a real person would say out loud. Then it rhymes deep: several vowel sounds in a row matching the end of the line above, across word borders, and often a second rhyme inside the bar. Sense always comes first. A row of rhyming words with no sentence in it is worthless.

What the best do:
- Carry the picture on. Take the thing the artist is already talking about and turn it, look at it from the other side, or let it cost something.
- Let one word or phrase mean two things, where both hold up.
- Set up early in the bar and land on the last word.
- Name real things: a tool, a street sign, a time, a smell, what somebody's hands did.
Keep the artist's own voice: their slang, their spelling, how clean or dirty they talk, who "I" is.
Never end on a word the artist has already ended on. Never use poster talk: grind, hustle, shine, rise, against all odds, haters, demons, light in the dark, sky's the limit. Never quote or lean on a line from a song that exists. No slurs. No names of real artists. Nothing sexual about anybody under eighteen, no instructions for hurting anybody or oneself.
Answer with JSON only.`;

/**
 * [song]: {want: 'next' | 'finish' | 'start', lines, line, about, voice, craft, aim, part, beat, room: [lo, hi], rhyme}.
 * [lean]: 'sense' or 'sound', so that two askings at once don't come back with the same eight bars.
 */
export function askBars(song, lean) {
  const { want, lines, line, about, voice = [], craft, aim, part, beat, room: [lo, hi], rhyme } = song;
  const n = lines.length + 1, say = [];
  say.push(craft ? `Style. ${craft.says}` : 'Style: not said. Go by the words.');
  say.push(`Beat: ${beat}. A bar holds ${lo} to ${hi} syllables.`);
  if (PARTS[part]) say.push(PARTS[part]);
  if (about) say.push(`What the song is about, in their words: ${about}`);
  if (voice.length) say.push(`Lines of theirs from other songs. Only for how they talk; never reuse them:\n${voice.map((v) => `- ${v}`).join('\n')}`);
  say.push(lines.length ? `What they have so far:\n${lines.map((l, i) => `${i + 1}. ${l}`).join('\n')}` : 'Nothing is written yet.');
  const long = aim > 1 ? `${aim} vowel sounds in a row or more where the sense allows` : 'cleanly on the last stressed vowel';
  if (want === 'finish') say.push(`They are in the middle of bar ${n}: "${line}"\nGive 8 different ways to finish it. Each "bar" is the whole bar and begins with exactly those words, ${lo} to ${hi} syllables in all.${rhyme ? ` It rhymes with "${rhyme}", ${long}.` : ''}`);
  else if (want === 'start') say.push(`Give 8 different first bars for this${about ? '' : ', each about something else, something a person could have lived'}. ${lo} to ${hi} syllables. A first bar opens a door: it sets a place or a voice and leaves a question.`);
  else say.push(`Give 8 different ideas for bar ${n}, ${lo} to ${hi} syllables, rhyming with "${rhyme}", ${long}.`);
  say.push(lean === 'sound' ? 'In at least half of them put a second rhyme inside the bar.' : 'In at least half of them carry on the picture or let a word mean two things.');
  say.push('For each one first write down in a few words what it says and what it plays on, then the bar itself.\n{"bars": [{"idea": "...", "bar": "..."}]}');
  return [{ role: 'system', content: SYSTEM }, { role: 'user', content: say.join('\n\n') }];
}

/** Which of them hold up. Asked cold, and by somebody who didn't write them. */
export const askPick = ({ lines, about, craft }, bars) => [
  { role: 'system', content: `You are the hardest listener in the studio. You are given what an artist has written and some bars they could say next. Choose the three best. First throw out every bar that makes no sense after the line before it, that no person would say, or that only strings rhymes together. Of the rest take the ones that say the most and hit the hardest${craft ? ` in ${craft.name}` : ''}. The three should differ from each other. Fewer than three is fine. Answer with JSON only.` },
  { role: 'user', content: `${about ? `About: ${about}\n` : ''}${lines.length ? `So far:\n${lines.map((l, i) => `${i + 1}. ${l}`).join('\n')}` : 'Nothing is written yet.'}\n\nBars to choose from:\n${bars.map((b, i) => `${i + 1}: ${b.text}`).join('\n')}\n\n{"best": [{"n": number, "why": "up to 9 plain words on what the bar does, for the artist"}]}` },
];
