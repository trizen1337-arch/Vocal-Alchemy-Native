// What a review by the team looks at, always the same, so that two reviews of
// one song by two people can be held side by side. Every mark is one of five
// sentences, not a number somebody has a feeling about.

const PARTS = {
  writing: { name: 'Writing', ask: 'What do the words do? Name a line.', steps: ['Hard to tell what it is about', 'There is an idea, but most lines only fill the bar', 'Clear, and some lines land', 'Strong lines from start to end', 'Lines people will say to each other'] },
  delivery: { name: 'Delivery', ask: 'Do you believe them? Where most, where least?', steps: ['Sounds read off a page', 'The energy comes and goes', 'Convincing most of the way', 'Convincing all the way, with changes that fit', 'Nobody else could have done it like this'] },
  flow: { name: 'Flow and timing', ask: 'How do they sit on the beat, and do they change it up?', steps: ['Off the beat too often to follow', 'On the beat, with places that rush or drag', 'Steady, one pattern most of the way', 'In the pocket, and it changes when it should', 'The timing alone makes you play it again'] },
  beat: { name: 'Beat and fit', ask: 'Do voice and beat belong together?', steps: ['They work against each other', 'The beat is fine, but for another song', 'They fit', 'They lift each other', 'You can’t think of one without the other'] },
  voice: { name: 'Voice', ask: 'Pitch, tone and control. Where does it shine, where does it slip?', steps: ['Out of tune too often to enjoy', 'In tune here, off there', 'In tune, with a tone of its own in places', 'Sure from the lowest note to the highest', 'You’d know this voice anywhere'] },
  feeling: { name: 'Feeling', ask: 'What do you feel, and when?', steps: ['It stays far away', 'You hear what is meant, but don’t feel it', 'It gets to you in places', 'It has you from the first verse', 'It stays with you after the song'] },
  melody: { name: 'Melody', ask: 'What do you hum afterwards?', steps: ['Nothing stays', 'One part stays, the rest wanders', 'The hook stays', 'Every part has a tune of its own', 'You hum it hours later'] },
  idea: { name: 'The idea', ask: 'What is the one thing this is built on?', steps: ['Hard to find one', 'There is one, and it gets lost', 'Clear, and it carries the beat', 'Strong, and it grows', 'You know it after two bars'] },
  drums: { name: 'Drums and bass', ask: 'Do they move you? Name the sound that does or doesn’t.', steps: ['They fall apart', 'They keep time and no more', 'They groove', 'They groove and change with the parts', 'Nobody sits still'] },
  sounds: { name: 'Sounds', ask: 'Do they belong together?', steps: ['Picked at random, by the sound of it', 'Some fit, some stick out', 'They fit', 'They fit, and some are its own', 'A sound you’d know it by'] },
  shape: { name: 'How it is built', ask: 'What changes, and when?', steps: ['One loop from start to end', 'Parts come and go without a reason', 'A start, a middle and an end', 'Every part leads to the next', 'It tells a story without a word'] },
  mix: { name: 'Mix', ask: 'What is too loud, too quiet or in the way? Say where.', steps: ['Hard to hear what matters', 'You hear everything, but parts fight', 'Clean, with a few things to fix', 'Clear on a phone and on speakers', 'Could be on the radio tomorrow'] },
  replay: { name: 'Replay value', ask: 'Would you play it again? Why, or why not yet?', steps: ['Once was enough', 'Maybe one part of it', 'Yes, now and then', 'Yes, today', 'It’s on again already'] },
};

export const KINDS = {
  rap: { name: 'Rapped', parts: ['writing', 'delivery', 'flow', 'beat', 'mix', 'replay'] },
  sung: { name: 'Sung', parts: ['writing', 'voice', 'feeling', 'melody', 'mix', 'replay'] },
  beat: { name: 'No vocals', parts: ['idea', 'drums', 'sounds', 'shape', 'mix', 'replay'] },
};
const SUNG = ['gospel', 'r-and-b', 'melodic', 'rock'];

/** What it most likely is, by its style. Whoever reviews it has the last word. */
export const kindFor = (genre) => (SUNG.includes(genre) ? 'sung' : 'rap');
export const partOf = (id) => PARTS[id];
export const form = () => ({ kinds: Object.entries(KINDS).map(([id, k]) => ({ id, name: k.name, parts: k.parts.map((p) => ({ id: p, ...PARTS[p] })) })) });
