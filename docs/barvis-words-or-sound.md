# Barvis: words or sound first

## For whoever joins this

- **Branch:** `claude/barvis-words-or-sound`, ten commits on top of `claude/deivox-web-dx-one-app` cb9c92f. Take its last commit.
- **Off:** everything new waits for `BARVIS_LEADS=true` on the server. Leave it off; turning it on is the owner's choice. What changes with it off is in the next paragraph.
- **Migration:** `0048_sound_maps.sql`, a new table for the owner's count of sound maps. Nothing else in the database changes. **The age check's branch also has a 0048** (`0048_age_access.sql`), so rename this one to `0049_sound_maps.sql` when you join them; no code names the file. Alone it has to stay 0048, because a test wants the numbers without a gap.
- **Passed:** all server tests, all website tests, the phone's build and its JVM and Compose tests, and the screens in Chromium and WebKit.
- **Put right after it failed:** the test that maps every kind of file, in both browsers and on the emulator. All eleven files did what they should; the test expected too much of two damaged ones (under five seconds of sound, "short" is the right answer), and its lost line cut off the page as well as the measuring part. See the checks on the last commit for how it went after that.
- **Also failed twice on the emulator:** `SocialOnPhoneTest.aSongGoesUpAndPlaysBack`. The song posted and played to its end; then Keep playing had already gone on to a song of the test town that can't be played, before the test looked. This branch doesn't touch playback, so the test now switches Keep playing off for that song.
- **Not run:** a real phone, a real iPhone, the live server.
- **Left:** the notes on the sound say what happens and when, not why it matters. The words half for blended songs hasn't been tried with the model since this was built.

Off unless the server has `BARVIS_LEADS=true`. With it off nothing he says changes (a test holds that), but for three things put right either way: he no longer says that the sound wasn't measured, "I lost you in lines 27 to 30" links to the time and not to 27 seconds, and it isn't said where the recording has other words than the typed ones. One migration, `0048_sound_maps.sql`, for the count of how the map goes. New ones start at 0049.

## Why

A singer cares about what the song does, a lyrical rapper about the words. Until now every review opened on the words. And of the long tag lists (`music/taxonomy.js`) only sounds and kinds of writing reached him, by their bare names; what the artist says of the voice never did.

## How he decides (`listener/lead.js`, plain code)

1. **The artist's tags.** Every sound, kind of writing and voice word leans to the words or the sound, from 1 to 0. A sound without a number takes the one of what it belongs to. A subject ("love", "money") leans to neither. Up to 0.4 is sound, from 0.6 words. "Sung", "rapped" and "instrumental" count as well.
2. **Blends go either way.** Country rap, or country and trap on one song, mixes families that are listened to in different ways, so the mix counts as neither. The other tags decide: lyrical country rap is judged by its words, sung or catchy country rap by its sound, country rap alone by both. "Rapped" by itself never makes a song lyrical. A mix whose sides are both about the sound (pop rock) stays with the sound.
3. **His ears.** How fast the words come where they come fastest, and how many different ones there are.
4. **Both, lightly,** where tags pull apart, where tags and ears disagree, or where there is too little to go by. Whoever tags a song as worked on for its words (lyrical, wordplay, storytelling, conscious, battle and so on) is never judged by the sound alone. With no tags his ears can say "this is rapped", never "the words don't matter".

### Part by part (`listener/sections.js`)

A song can have a sung hook and rapped verses, so each part is judged by what it is. The parts come from the words as they were heard and when: a pause of five seconds, a line that comes back, or a pace that changes and stays changed. Syllables a second and how much of the words comes back say whether a part is sung, rapped or both (slow words that don't come back can be slow rap or a half-heard verse, so those are never sure), eight parts at most and none under ten seconds.

The song's own lead is where it starts. A part that is clearly sung goes by the sound and one that is clearly rapped by the words, whatever the tags say; one that isn't clear goes by both. In a singer's song an unclear part stays with the sound. In a sung part what he says of the words comes last, in a rapped part what the sound does there. The song as a whole goes by the seconds that go to each. Where the sound changes just as the words start, stop or come back, he says so (`wordsAt`). A song delivered one way from start to end is left to the rule above. Without heard words there are no parts.

Why he is unsure, on nine parts of three songs: six were. Four came at 4.1 to 4.9 syllables a second, where slow rap, melodic rap and quick singing overlap; one was rap just over the edge; one was slow with nothing coming back. On the three unsure parts that are typed out in full the typed words gave 4.9, 3.7 and 4.1, in the overlap or just under it, so it isn't what he mishears: speed alone doesn't hold the answer.

Tried on the finished mix and left out, because plain beats passed for singing as easily as songs did: held notes in the voice range and the middle of the picture (0.00 to 0.16 of the time on 17 beats, 0.05 to 0.12 on 6 songs), the app's own pitch detector (`PitchTune.h`: finds a pitch 2 to 30% of the time on beats, 6 to 25% on songs, and no held note in a hook the artist calls sung), sections whose sound comes back (beats 0.09 to 0.67, songs 0.22 to 0.32, the sung hook 0.30, the verses 0.27 and 0.30), and how sharply the sound starts. A pitch has to be taken from the voice by itself. A song made in the studio has that as its own tracks; an uploaded one doesn't.

The numbers were written by hand, as the word lists were. They are open to change.

## What he says of the sound (`listener/map.js`)

The app's own `SongFacts.kt` measures the song at posting and adds `map` to the facts: for every second the level, the low end, the voice range, the top end and the width, as whole numbers in halves of a dB (`{v:1, rows:[[..5..], ..]}`, about 9 KB for a six-minute song). The website runs the same Kotlin (`web/studio/ear`), so both send the same numbers. If the map fails it is tried once more, from the finished file, within a time limit; a song never waits long or fails to post for it. Then the rest of the facts go up without it, with a short reason (`mapped`: short, silent, time, memory, damaged, code, load). `wrongWith` holds a map against the loudness curve and the bands that were measured apart from it, and one that is cut short, stuck or another song's counts as failed. `sound_maps` counts per day what worked, failed or was missing, with the reason, the app's version and phone or website, and nothing about the song or who posted it; the owner sees thirty days of it on the team page. The artist is told nothing of it: a review without measurements leaves the sound out and doesn't say so. Older apps send no map and count as missing.

The server keeps the map only with `BARVIS_LEADS` on, and only if it is version 1, five whole numbers a second in range, and as long as the song; anything else in it is dropped (`cleanMap`). It finds where something steps up or down and stays there (`stepsOf`), and the sentences are written around those numbers. A step has to be as large as the smallest one he would name, on both sides of it. A song judged by its sound isn't sent to the model for its words, which saves that call.

## Tags

- A style is asked about by what it is: "bounce (a kind of hip hop)", "songs about trust".
- A style the model doesn't know is taken for the nearest thing it belongs to.
- `test/listener/lead.test.js` goes through every tag: saved as itself under each of its names, given back, asked about, with a lean. A new word that has none fails there. A new sound inside a family takes the family's.
- With `BARVIS_LEADS` on he goes by all four sounds and all four kinds of writing a song can have, for this and for what is a fault in a style. Off, it stays the first two (`RULES.barvis.goesBy`), and the tag list on both the phone and the website says which it is. A style is asked about once and kept, so this costs a little the first time a tag is used.
- The other lists (`listener/aim.js`): 222 of 243 tags do something. Mood, moment, voice, structure and language are told to whoever reads the words; some are held against what was measured; instruments can say which side of a blend a song is on. 21 are left out by name in `LEFT`, because he can't pick one instrument or way of playing out of a finished song. A new tag or list that does nothing and isn't named there fails `test/listener/aim.test.js`.

## Checked

- The phone's build (JVM) and the website's (JS) gave the same facts and the same map, to the last number, on five whole tracks.
- Time added at posting: about 40 ms on a six-minute song that already took 1.8 s to measure, on a computer.
- Whole tracks from start to end (a finished six-minute song and eight beats): 31 of 31 claims held against plain filters. One earlier claim was false (a drop in the hats that wasn't one) and led to the rule on the size of a step.
- 56 changes made to copies of 7 clips: 55 found where they start, 46 where they end, 6 steps that weren't made.
- A map that is missing, too long, the wrong shape or out of range is dropped and the song still posts.
- 23 whole recordings (6 finished songs, 17 beats and clips): 23 maps, none failed, none wrong when measured again with separate filters. The phone's and the website's build gave the same map for all of them.
- Wrong maps put in on purpose: another song's was caught 228 of 258 times, a stuck one 23 of 23, one shifted by ten seconds 14 of 23, one played backwards 13 of 23.
- The same drop made two to six times is said once, with its times. A song's last ten seconds that can be heard are its ending and aren't named.
- Eight songs by two singers: seven had been heard, and all seven were marked as mostly sung by the pace of the words. Songs tagged for how they sound never turn to the lyrics, and a song tagged for its words goes no further than both when it is sung.
- Silence, clips under the limit, 15 minutes, mono, odd sample rates, clipping, damaged and cut-off files: no crash and no lost post.

## Not done

- The parts have been marked on three songs, and nobody has corrected them.
- The sound notes say what happens and when, not yet why it matters.
- Some wrong maps get past the check, most of all of songs that stay the same from start to end.
- Pitch, tone and feeling can't be told from a finished mix.
- Not run on a phone, and no artist has read these reviews.
- Each reason was forced and recorded as itself, on both. What leaves no trace: a phone or browser that closes the app or the page for lack of memory takes the post with it, and how often a hot or slow phone runs into the time limit shows only on real ones.
