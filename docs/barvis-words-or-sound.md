# Barvis: words or sound first

Off unless the server has `BARVIS_LEADS=true`. With it off nothing he says changes (a test holds that). No migration.

## Why

A singer cares about what the song does, a lyrical rapper about the words. Until now every review opened on the words. And of the long tag lists (`music/taxonomy.js`) only sounds and kinds of writing reached him, by their bare names; what the artist says of the voice never did.

## How he decides (`listener/lead.js`, plain code)

1. **The artist's tags.** Every sound, kind of writing and voice word leans to the words or the sound, from 1 to 0. A sound without a number takes the one of what it belongs to. A subject ("love", "money") leans to neither. Up to 0.4 is sound, from 0.6 words. "Sung", "rapped" and "instrumental" count as well.
2. **His ears.** How fast the words come where they come fastest, and how many different ones there are.
3. **Both, lightly,** where tags pull apart, where tags and ears disagree, or where there is too little to go by. Whoever tags a song as worked on for its words (lyrical, wordplay, storytelling, conscious, battle and so on) is never judged by the sound alone. With no tags his ears can say "this is rapped", never "the words don't matter".

The numbers were written by hand, as the word lists were. They are open to change.

## What he says of the sound (`listener/map.js`)

`web/public/js/songmap.js` measures the song once a second (level, low end, voice range, top end, width, hits) and finds where one steps up or down and stays there. The sentences are written around those numbers. A song judged by its sound isn't sent to the model for its words, which saves that call.

## Tags

- A style is asked about by what it is: "bounce (a kind of hip hop)", "songs about trust".
- A style the model doesn't know is taken for the nearest thing it belongs to.
- `test/listener/lead.test.js` goes through every tag: saved as itself under each of its names, given back, asked about, with a lean. A new word that has none fails there. A new sound inside a family takes the family's.
- He weighs up to four tags of each kind for this. For what is a fault in a style he still goes by the first two (`RULES.barvis.goesBy`).

## Checked

- 56 changes made to copies of 7 clips the map wasn't set on: 56 of 56 found where they start, 49 where they end, one false step.
- On a beat whose arrangement is known: 7 of 7 changes found, 2 more that aren't in the plan.

## Not done

- **Nothing sends the map yet.** The website (`encode.js`, `factsOf`) and Android (`SongFacts.kt`) have to add `map: mapOf(...)` to the facts at posting. Until then a song led by its sound falls back on the whole-song measurements and still reads the words.
- Songs that switch between singing and rapping are weighed as a whole, not part by part.
- Pitch, tone and feeling can't be told from a finished mix.
- Not run on a phone, and no artist has read these reviews.
