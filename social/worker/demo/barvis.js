// Stands in for Barvis's model in the demo town: the same answers every time,
// for the one song that has words, and something harmless for any other.
const say = (x) => ({ choices: [{ message: { content: JSON.stringify(x) } }] });
const WICKED = {
  short: { about: 'a hard year, and still having something to say', sounds_like: 'southern storytelling rap', fits: 'yes', details: ['a prayer in the glove box', 'Dust on the dash'],
    strong: [{ line: 1, quote: 'a prayer in the glove box', why: "It puts faith where people keep the papers, so you know this car has been needed." }, { line: 3, quote: 'the storm and the roof and the raindrop', why: 'You are the trouble, the cover and the smallest part of it, all in one line.' }],
    weak: [{ line: 2, quote: 'Mama said walk like you know', what: 'loose_end', why: 'She gets one line and is gone, and her advice never gets tested.', try: 'Let it come back when the pain does.' }, { line: 4, quote: 'the day that the pain stops', what: 'unclear', why: 'It could be a good day or the last one.', try: 'Pick one.' }] },
  deep: { about: 'a hard year, and still having something to say', path: 'It starts in the car, looks back at a lesson, and ends on a verse kept for later.', parts: [{ part: 1, does: 'It sets the scene with things you can touch and then turns to who you are.', best: { line: 1, quote: 'Dust on the dash and a prayer in the glove box', why: 'Two things in one car say how long the road was.' }, work: { line: 2, quote: 'Mama said walk like you know', what: 'loose_end', why: 'Her advice is never tested in what comes after.', try: 'Let it come back when the pain does.' } }], next: 'Give the last line a day, a street or a name.' },
};
const TAKES = { repeats: 'fine', plain_words: 'fine', dense_rhymes: 'wanted', few_rhymes: 'wrong', vague: 'wrong', few_words: 'wrong', late_voice: 'wrong', buried_voice: 'wrong', distorted: 'depends', flat_loud: 'wrong', quiet_parts: 'fine', dark: 'fine', bright: 'wrong', big_low: 'wanted', thin_low: 'wrong', narrow: 'fine', cut_end: 'fine', long: 'wrong', short: 'fine' };

export const FACTS = { v: 1, seconds: 210, lufs: -6.1, peakDb: 0.6, spread: 3.1, silentStart: 0, silentEnd: 0, gaps: [], endDb: -21, floorDb: -12, hiss: 0, bands: [-3.1, -7.9, -10.2, -7.4, -15, -18.2, -24], sideDb: -10, corr: 0.88, leftRight: 0.1, clipped: [] };
export const HEARD = [[14.2, 17.8, 'Dust on the dash and a prayer in the glove box'], [18, 21.4, 'Mama said walk like you know where the road stops'], [21.6, 25, 'I been the storm and the roof and the rain drop'], [25.2, 29, 'Still got a verse for the day that the pain stops'], [31, 34, 'yeah South Wicked']];
export const model = {
  run: async (name, o) => {
    if (/whisper/.test(name)) return { segments: [], transcription_info: { language: 'en' } };
    if (/clef/.test(name)) return { answers: {} };
    const u = o.messages[1].content;
    if (u.includes('Lines to look at again')) return say({ lines: /again: ([\d, ]+)/.exec(u)[1].split(', ').map((n) => ({ line: Number(n), holds: n === '4' ? 'unsure' : 'weak', why: 'You leave it open.' })) });
    if (/^(Style|Kind of writing): "/.test(u)) return say({ known: 'yes', closest: ['boom bap'], cares: ['story', 'wordplay', 'imagery'], takes: TAKES });
    if (u.startsWith("The artist's line")) return say({ meant: [] });
    const wicked = u.includes('glove box');
    return say(u.includes('Part 1\n') ? (wicked ? WICKED.deep : { parts: [] }) : wicked ? WICKED.short : { strong: [], weak: [], details: [] });
  },
};
