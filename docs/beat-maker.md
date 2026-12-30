# Beat maker: handoff

*There are two makers now.* This page is about the first, which still makes every beat it ever made. The second, what it understands
and how to change it: `beat-maker-v2.md`. How to find out by ear which is better: `beat-listening-test.md`.

What it is for: a user picks a style, hears a whole beat, and opens it as ordinary tracks they can edit. It is
made by rules and seeds, offline. The owner also wants to use it to stock the app's beat library.

*Steps 1 and 2 are done (26 December 2026).* It stands behind Make a beat in the song list and in the big + of the
social side, in the app and on the website: `BeatRoom.kt` mixes and plays, `ui/BeatPage.kt` shows. "Mix for me" listens
to the hook only, which takes a fifth of the time, and leaves 3 dB for a voice; the whole beat is measured while it
plays and turned down if anything goes over. `app/src/test/resources/beats.txt` holds fingerprints of 194 beats, the first ones for the library among them: the
app's tests and the website's (`web/test/beats.js`) both have to come to them. After a change that is meant to change
beats, `Desk prints` writes the file again. The credit stands on the Credits page in both.

## What is in it

- `app/src/main/kotlin/org/paw/app/model/BeatMaker.kt`: `makeBeat(BeatRecipe(...), kitOf)` returns a `MadeBeat`
  whose `song` is a normal `Song` with tracks, patterns, hits, notes, clips and effects.
- `tools/beat_maker`: renders beats on a desktop with the app's own engine, Mix for me and mastering.

`BeatRecipe`: `style` (Trap, BoomBap, Drill, Lofi), `seed`, `variant` (0 is the beat, others change about `change`
percent of the small decisions), `fresh` (new dice for one layer: "keep the drums, another melody"), `length`,
and optional `bpm` and `key`. The timing, the sounds and the drummer's hand hang on `seed` itself, so a fresh layer keeps
them: "New melody" plays on the same instrument.

`makeBeat` leaves the faders at rough levels and the master empty. The sample beats the owner heard went through Mix for
me with `style.mix` and then the app's mastering (`Desk.mixed` and `Desk.mastered` in `tools/beat_maker/Desk.kt`). A beat
opened to record on wants the mix and not the mastering; one for the library wants both.

## What was checked in the first version

- 240 beats were packed as project files and reopened by the app's own opener with the same notes. 6,000 seeds in
  each style gave no repeated melody.
- The key finder agreed on 5 of 6 sample beats; it heard Drill 4 a fifth away. The tempo finder agreed on all, with
  Drill at half time.
- Written against alpha 24 at 4a24a6d. This branch starts from 34fe83d, where the 240 beats were made, packed and
  reopened again.

## Boom bap, 26 December 2026

The owner: "it dont have that real boom bap sound". What was changed, for this style alone (the others come to the same
fingerprints as before):

- *Drums.* The kit `boom-bap-2`, "Dusty breaks", is made from recorded drums (Virtuosity Drums, CC0) by
  `tools/break_kit.py`: played slower than sampled, 12 bits, 31 kHz. `boom-bap-1` stays for songs that have it.
- *Kicks* are whole lines, an opening bar and an answer (`OPENINGS`, `ANSWERS`), not one roll of the dice for each step.
  Ghost notes on the snare, no rolls in the fills: the drums drop out, or the snare says it twice.
- *The music.* The first try had computed instruments, a bit crusher and a tune, and the owner heard "a Zelda beat ... or
  early Nintendos". Now it is recordings (`tools/recorded_sounds.py`: piano, Rhodes, double bass, strings, horns, sax, muted
  trumpet, jazz guitar, at the end of the starter font), no crusher and no tune. `MINOR_LOOPS` are one chord a bar, mostly two of them.
  `GRIPS`: the hand keeps its shape on every chord, as one sampled chord does. `chops` plays pieces of the bar, each cut off
  by the next. `answers`: a few blues notes in every fourth bar, and nothing in the verse.
- *Sound.* Filter and tape on the music, the drums about 3 dB in front. `STEMS=1` before `Desk render` says how loud each part is.

Measured on the engine, not judged by an ear: that is the owner's to do.

## Bands, 26 December 2026

R&B, rock, metal and country are in `model/BandMaker.kt`: `makeBeat` hands them over by `BeatStyle.band`. Same recipes, same
dice, but written from the riff: the drums and the bass follow it, there is a guitar on each side, and verse and hook are
played differently. Every part is a `Player` with its own sound, chain and level. A new style goes to the end of `BeatStyle`,
since a recipe counts by its place. The owner has not said yet how these sound.

*After reading up on how these are played and recorded (27 December 2026).* Each style now has kinds, by the seed (`"kind"`):

- *Country.* Two-step, train beat or a shuffle with a walking bass (`lilt`: the second eighth comes late). A pedal steel lies
  under the voice on two notes and moves as little as it can; every fourth bar it is pulled up into the next chord ("Steel bend"
  starts a whole tone low). Honky-tonk piano between the beats, or the picked guitar. Fiddle, steel or Telecaster in front, the
  last two in sixths. Upright bass in some.
- *R&B.* Either a band behind the beat (snare 12 to 30 ms late, hats on time, ghost notes, recorded drums, bass slides on a
  track of their own) or a machine and a sub. A clean guitar in two voices where the singer breathes, from the second verse on.
- *Rock.* The verse is muted eighths, a clean picked guitar with an echo between the eighths, or bass and drums alone, and the
  second verse gets a guitar more. The tune sometimes in octaves.
- *Metal.* Thrash, modern (low, broken up, half time) or, from 150 up, a blast beat with the chord picked in sixteenths. The bass
  is split: clean below 320 Hz, and once more through an amp above 380 Hz.

`second` on a `Player` keeps it out of the first verse. Not done: brushes (no recording at hand), four rhythm guitars at once
(two more tracks for a phone to carry), a bass that ducks under the kick.

## Better sound, 27 December 2026

The owner asked for the most premium beats this can make, and for the first ones in the library. What held it back,
measured and not heard: trap, drill and lo-fi played computed sounds over one loop, the tune lay 7 to
13 dB under the drums, an 808 could not slide, and boom bap was nearly mono.

- *Trap, drill, lo-fi and boom bap* are now in `model/StudioMaker.kt`. A beat goes somewhere: an intro from far away, a drop
  before a hook, a second hook with more in it, a second half of a verse that isn't the first again (`Scene`). Sounds are
  picked as a set that fits together (`TRAP_SETS` and so on). `tune` writes forty tunes and keeps the one that moves by steps,
  rests on the chord and leaves air for a voice; `answer` fills its longest hole on another instrument.
- *R&B, rock, metal and country* take their tunes from `tune` as well, R&B has a new machine side, and later hooks get one
  more hand of percussion.
- *Nineteen sounds* at the end of the starter font (`tools/studio_sounds.py`), +14 MB. *Four kits*: `trap-2`, `drill-2`,
  `lofi-2`, `rnb-1` (`tools/studio_kits.py`), +6 MB. The first 70 sounds measure exactly as before, and no older kit has changed.
  The order to make the font again: `starter_sounds.py`, `recorded_sounds.py`, `studio_sounds.py`.
- *The one change to the engine* is in `cpp/instruments/Instrument.cpp`: on a sound whose name begins with "Slide 808",
  a note that starts while another is held bends that voice to its own pitch, for as long as the two overlap, and strikes
  nothing new. Every other sound plays as before. `tools/starter_levels.cpp` measures it.

A song that is saved keeps its notes, sounds and kits, so it sounds as it did. A *recipe* (style and seed) now comes to another
beat than before: "Trap 48213" in a new app isn't the old one. An app from before this can't play a song that uses the new
sounds or kits.

Where the new recordings come from, all of them CC0 1.0: Versilian Community Sample Library (grand piano, FM keys, harp,
vibraphone, hand chimes, thumb piano, ocarina, claps, cymbals), VSCO 2 Community Edition (flute, spiccato, plucked strings, brass),
Virtuosity Drums (kick, snare, hats, shaker). Computed here, nobody else's: the 808s, round bass, felt piano's felt, analog pluck,
night pad, dark choir, vinyl. Older and still in use: the Rhodes and the drummers' timing are CC BY 4.0 and need their credit.

Known by measuring: 200 to 300 seeds in each style give a different tune nearly every time (boom bap 278 of 300, R&B 286, the rest
all), the same seed gives the same beat, two trap beats share about half of their drum hits, long notes that rub against the chord
are 1 to 4 percent except where the blues wants them (boom bap, R&B). *Not known: how it sounds to an ear.* That is the owner's to say.

`tools/beat_maker/first-beats.json` lists the beats put before the owner, with names: style, seed, tempo, key. `Desk scout` prints
what is known about hundreds of seeds without playing them, `Desk render` makes the master and the project file.

## Suggested order

1. *Done.* A page behind Make a beat: style, play, then Another, New melody, New drums, Close variation, Open in the studio.
2. *Done.* Tests in the style of `app/src/test/kotlin/org/paw/app/model`: same recipe gives the same song, every hit and
   note is in range, the song survives save and open. Then the same recipe on the website.
3. A close variation keeps 86% (drill) to 94% (lo-fi) of its drums, which may be too close; `change` is the setting.
4. *Done.* 808 slides.
5. *Done.* The first beats, on a page to keep or drop. Nothing posts by itself. The server allows 10 beats a day per
   account today.

## Before it ships

- Credits: the drummer's feel in `HANDS` comes from six performances in the Groove MIDI Dataset, Google LLC,
  CC BY 4.0. It needs a line on the Credits and licenses page.
- The same recipe gives anyone the same beat, so do not offer these as exclusive.
- `STARTER_ORDER` in BeatMaker.kt copies the order of the starter instruments. A test should fail if they part.

## Small models, looked at and left out for now

GrooVAE (about 16 MB) could loosen a drum pattern later, if a listener hears the difference. The others were too
big, not licensed for this, or gave finished audio nobody can edit.
