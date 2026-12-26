// What Barvis can find in a song: by measuring it, by counting its words, or
// by holding what was heard against what was written. None of it is good or bad
// by itself. Whether it is, the style decides (style.js) and before that the
// artist, who may have meant it.
//
// [ask] is what a style is asked about it, in words that mean the same in any
// kind of music.

export const TRAITS = {
  repeats: 'the same words come back over and over and make up most of the lyrics',
  plain_words: 'the wording is simple and everyday, with little wordplay',
  dense_rhymes: 'rhymes everywhere, several in a line and many syllables long',
  few_rhymes: 'most lines do not rhyme',
  vague: 'the lyrics name nothing concrete: no names, places, objects or scenes',
  uneven_lines: 'lines of very different lengths, one crammed and the next short',
  few_words: 'very few lyrics, with long stretches without a voice',
  no_hook: 'no chorus or hook: no words that come back',
  late_hook: 'the hook first comes after more than a minute',
  late_voice: 'more than 30 seconds pass before the first voice',
  buried_voice: 'the voice sits so low in the mix that many words cannot be made out',
  distorted: 'the whole mix is distorted, as if recorded or mastered too hot',
  flat_loud: 'very loud with the same loudness from start to end',
  quiet_parts: 'big differences between quiet and loud parts',
  dark: 'hardly any treble: a dull, muffled top end',
  bright: 'a lot of sharp treble',
  big_low: 'sub and bass are by far the biggest thing in the mix',
  thin_low: 'hardly any bass',
  narrow: 'almost mono: hardly anything to the sides',
  hiss: 'steady hiss or tape noise that can be heard in the quiet spots',
  cut_end: 'the song stops dead instead of ending or fading',
  long: 'longer than six minutes',
  short: 'shorter than two minutes',
};

/** What people come to a style for. A style names three, and Barvis looks at those first. */
export const CARES = {
  hook: 'a hook that sticks', story: 'a story that goes somewhere', wordplay: 'wordplay and punchlines', rhyme: 'rhyme craft',
  imagery: 'images and scenes', honesty: 'saying something true about oneself', message: 'having something to say about the world',
  attitude: 'attitude and presence', groove: 'groove and bounce', mood: 'mood and texture', singalong: 'words a crowd can sing',
  tension: 'tension and release', playing: 'how the instruments are played', voice: 'the voice itself', surprise: 'turns nobody expects',
};
