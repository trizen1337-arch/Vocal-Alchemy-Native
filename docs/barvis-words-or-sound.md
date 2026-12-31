# Barvis: words or sound first

Off unless the server has `BARVIS_LEADS=true`. With it off nothing he says changes (a test holds that). No migration.

## Why

A singer cares about what the song does, a lyrical rapper about the words. Until now every review opened on the words. And of the long tag lists (`music/taxonomy.js`) only sounds and kinds of writing reached him, by their bare names; what the artist says of the voice never did.

## How he decides (`listener/lead.js`, plain code)

1. **The artist's tags.** Every sound, kind of writing and voice word leans to the words or the sound, from 1 to 0. A sound without a number takes the one of what it belongs to. A subject ("love", "money") leans to neither. Up to 0.4 is sound, from 0.6 words. "Sung", "rapped" and "instrumental" count as well.
2. **Blends go either way.** Country rap, or country and trap on one song, mixes families that are listened to in different ways, so the mix counts as neither. The other tags decide: lyrical country rap is judged by its words, sung or catchy country rap by its sound, country rap alone by both. "Rapped" by itself never makes a song lyrical. A mix whose sides are both about the sound (pop rock) stays with the sound.
3. **His ears.** How fast the words come where they come fastest, and how many different ones there are.
4. **Both, lightly,** where tags pull apart, where tags and ears disagree, or where there is too little to go by. Whoever tags a song as worked on for its words (lyrical, wordplay, storytelling, conscious, battle and so on) is never judged by the sound alone. With no tags his ears can say "this is rapped", never "the words don't matter".

The numbers were written by hand, as the word lists were. They are open to change.

## What he says of the sound (`listener/map.js`)

The app's own `SongFacts.kt` measures the song at posting and adds `map` to the facts: for every second the level, the low end, the voice range, the top end and the width, as whole numbers in halves of a dB (`{v:1, rows:[[..5..], ..]}`, about 9 KB for a six-minute song). The website runs the same Kotlin (`web/studio/ear`), so both send the same numbers. If the map fails, the rest of the facts and the song still go up.

The server keeps the map only with `BARVIS_LEADS` on, and only if it is version 1, five whole numbers a second in range, and as long as the song; anything else in it is dropped (`cleanMap`). It finds where something steps up or down and stays there (`stepsOf`), and the sentences are written around those numbers. A step has to be as large as the smallest one he would name, on both sides of it. A song judged by its sound isn't sent to the model for its words, which saves that call.

## Tags

- A style is asked about by what it is: "bounce (a kind of hip hop)", "songs about trust".
- A style the model doesn't know is taken for the nearest thing it belongs to.
- `test/listener/lead.test.js` goes through every tag: saved as itself under each of its names, given back, asked about, with a lean. A new word that has none fails there. A new sound inside a family takes the family's.
- With `BARVIS_LEADS` on he goes by all four sounds and all four kinds of writing a song can have, for this and for what is a fault in a style. Off, it stays the first two (`RULES.barvis.goesBy`), and the tag list on both the phone and the website says which it is. A style is asked about once and kept, so this costs a little the first time a tag is used.
- Instruments, mood, rhythm and the other lists don't reach him yet.

## Checked

- The phone's build (JVM) and the website's (JS) gave the same facts and the same map, to the last number, on five whole tracks.
- Time added at posting: about 40 ms on a six-minute song that already took 1.8 s to measure, on a computer.
- Whole tracks from start to end (a finished six-minute song and eight beats): 31 of 31 claims held against plain filters. One earlier claim was false (a drop in the hats that wasn't one) and led to the rule on the size of a step.
- 56 changes made to copies of 7 clips: 55 found where they start, 46 where they end, 6 steps that weren't made.
- A map that is missing, too long, the wrong shape or out of range is dropped and the song still posts.

## Not done

- Only one of the whole tracks has singing or rapping on it. Members' songs weren't used, since they are only on the live server.
- Songs that switch between singing and rapping are weighed as a whole, not part by part.
- Pitch, tone and feeling can't be told from a finished mix.
- Not run on a phone, and no artist has read these reviews.
