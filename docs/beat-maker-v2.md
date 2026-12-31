# Beat Maker 2: the engineering contract

Contract version 1, 30 December 2026 (DX-BEAT-SPEC-001). This is the one document that rules `engine = 2`. The research it was
reconciled from (DX-BEAT-V2-001, DX-BEAT-FACTORY-001, DX-BEAT-RESEARCH-002, DX-BEAT-CELESTIAL-001, CELESTIAL-OMEGA and its two
supplements) are proposals; where one of them says something else, this page wins. `docs/beat-maker.md` stays the record of engine 1.
A change to a rule below raises the contract version and says what happens to recipes that exist.

## 1. What can't change

1. **Engine 1 is frozen.** A `BeatRecipe` with `engine = 1` makes the same beat for ever: 194 fingerprints in `beats.txt`, on the JVM
   and in the browser. Engine 2 lives in files of its own and has fingerprints of its own (`beats-v2.txt`).
2. **A beat is an ordinary song.** Tracks, patterns, hits, notes, clips, effects. Nothing in `project.json` or `.deivox` is new. The
   research asked for a `beat` key in the project and for tick offsets, cents and gains on hits and notes: those are format changes, which
   wait for the owner. Until then a recipe lives in the app's own drawer and as a line of text that can be copied.
3. **Decisions are whole numbers.** `Int`, or `Long` with a bound that is written down. Floats only set knobs of effects and faders.
4. **One seed, many dice.** Every decision has a die of its own by layer and name. Names in engine 2 begin with `v2.` and are only added
   to, never renamed.
5. **Statistics are preferences.** A genre's numbers choose; they never forbid a user's own choice.

## 2. How a beat is made

`Recipe → Plan → parts → playable → Song`. A part reads the plan and nothing else, so that what one part does can't be a surprise to
another, and rolling one again can't change a second one behind anybody's back.

| Node | Decides | Reads |
|---|---|---|
| Song | tempo, key, scale, the set of sounds, the groove's swing | |
| Form | sections, phrases, tension of every bar, who speaks when (`turns`), which part is in where | Song |
| Harmony | the chord spans of every scene, cadences, harmonic rhythm | Song, Form |
| Groove | where the genre leans, the kick line, the shared drift of the players | Song, Form |
| Motif | the cell everything melodic is made of | Song, Form, Harmony |
| Drums | hats, snares, ghosts, percussion, fills | Groove, Form |
| Bass | its line | Groove, Harmony, Form |
| Chords | voicing, rhythm of the hand, the bed | Harmony, Groove, Form |
| Melody | tune, answer, counter-line | Motif, Harmony, Form |

*Hierarchy.* Song → section → phrase (four bars, with a letter and an ending: open, half, home) → bar → event. A motif is a rhythm and a
row of steps of the scale. Phrases state it, repeat it, move it with the harmony, cut it, turn it over, stretch it and answer it. A repeat is
kept on purpose: at most two things change where a phrase comes back.

*Regenerating.* Each node carries a `Roll` (seed, variant, change and shape). A new roll for one node leaves the others' rolls alone.

*Locks are hard.* Locking a part pins its own roll and the roll of every node it reads. So a locked bass keeps its harmony and its kick
line, and new drums are written over the same kick line. What the locked part plays, on which sound and where, is equal before and after, by
test. A change that can't be made without touching a locked part (tempo, key, scale, style, length, form) isn't made: the maker answers with what it
would touch, and does it only after a yes. Mix for me may still move its fader.

## 3. Music

*Genre profiles are data* (`Genres.kt`): tempo and felt tempo, swing and lean, kick lines and answers, back beat, hat grids, timelines,
what the bass does under the kick, scales and loops with weights, chord length, sizes of chords, hands, sound sets, rhythms of tunes,
forms, chains. Every number in one is hand-set or comes from engine 1. None is derived from a corpus, and the file says so.

*Rhythm.* Kick lines are whole lines, never a die for each step. The bass has a declared relation to them. Ghosts stand only where the
genre allows, never on a kick, always under the accents. Fills stand at the ends of phrases and grow with the step in tension. Cross-rhythms are
Euclidean cycles that come round again within two bars or are cut at the phrase. Timing is one slow drift that all players share, a
lean for each instrument, and a crumb for each hit, louder hits earlier. It isn't independent noise.

*Harmony.* A loop is a known one of the genre, or sampled. Sampling is exact: weights of zero stay zero, the first chord has a prior, the loop must
close, and the last chord obeys the ending that the phrase wants. Harmony can also be a drone or a riff: then no function is imposed.
Voicings move as little as they can, in whole numbers; parallel fifths cost something only where a genre says so. Chords last about as long as
the felt tempo makes comfortable, faster before a hook.

*Tune.* Long and leaning notes rest on the chord. Others are passing or neighbour notes, reached and left by step; a suspension is held
from the chord before and falls by step. One highest note. Scales with a way up and a way down use each where it belongs.

*Playable.* Range, one voice for what has one voice, breath for what has lungs, two hands, six strings, four limbs, chokes. Electronic sounds are
exempt. Repairs are counted.

*A style keeps to its own.* Rock, metal and country are played by people with instruments: nothing computed, in the drums either. Country has an
acoustic guitar, always, and around it a fiddle, a clean electric guitar, a banjo, a steel or a piano, in the keys that guitars like. Eight-oh-eights
stay in trap, drill and R&B. A test holds all of that over 120 beats a style; only a blend that somebody asks for steps over it.

*Nobody plays a note the same way twice.* The five sounds of `tools/live_sounds.py` have other recordings for soft and loud, and takes that go round by
the last digit of the velocity, since a SoundFont has no other way. On the steel and the fiddle a velocity that leaves 3 when divided by 4 starts low
and is pulled up; `touched` decides which notes that is. No pedal steel with a licence to give it away was found, so that one is an electric guitar:
no pick, a swaying bar, and one string of a chord that bends while the others lie still.

*Blending takes whole things.* A blend names a donor for each dimension (sounds, tunes, harmony, percussion, chain). More blend moves more
dimensions in a fixed order; the back beat, the kick, the tempo and the form stay with the first genre. Nothing is averaged. What doesn't fit
(half time over full time, harmony and scale from two places) is put right by a rule and said.

*Room for a voice.* Every sound's spectrum was measured on the app's own engine at three heights (`Desk tones`). From it comes an estimate of
how much a part puts into 200 Hz to 5 kHz, weighted for rap or for singing, note by note. It thins, moves and softens parts in verses, and
sets a small dip in the chain. It is an estimate: it doesn't hear the effects, and no voice has been tested against it.

*Two outputs.* To record on: Mix for me, nothing on the master, 3 dB and more left. To listen to: the app's mastering on top. The
first is what "Open in the studio" gives.

## 4. Harmonic Intelligence (optional, off by default)

One table of bindings: `source → relationship → target → transformation → influence`. It is part of the plan, so it changes what
the parts are told and never writes notes past them.

| Kind of source | Examples | Said about it |
|---|---|---|
| Proportion | overtones, just thirds and fifths, Pythagorean fifths, the Platonic 1 2 3 4 8 9 27 | arithmetic |
| Measured | TRAPPIST-1, HD 110067, Kepler-223, the Moon's months, planets' perihelion and aphelion speeds | measured, with the paper |
| Tradition | Yaman's way up and down; Kepler's own planetary songs | who taught it and when |
| Shape | golden section, Euclidean cycles, nested cycles | arithmetic |
| Hybrid | OMEGA, an experiment | a hypothesis |

Targets: rhythm, harmony, melody, tuning, phrase lengths, arrangement, modulation, interplay, expression. Influence 0 is exactly the same beat as
without it, by test. No text in the app says that a beat is better, healing or in tune with anything because of this.

*Phase* is closed-form and rational: at step `n` a cycle of `num/den` steps stands at `(n·den mod num)/num`. With `n < 2^20`, `num, den < 2^20`
every product is below `2^40`. Nothing is added up, so nothing drifts. Meetings of two cycles are counted, `k` times the synodic period, and
each is one event at the first step not before it: none is heard twice and none is missed.

*Tuning.* The notes that the app stores are keys of a piano. `Note` has no cents, the project has none, and the synthesizer is only told key and
strength (its one bend is inside "Slide 808"). So a ratio lands on the nearest key and the plan reports how many cents were lost. **Microtonal playback is
not offered.** It needs a format change, an event path for bends on three platforms, and a test on each.

## 5. What was wrong in the research

| Where | It says | What holds |
|---|---|---|
| CELESTIAL §4.1, §7, §10 | A 32-bit phase step "eliminates drift", wraps "with zero drift" | The step is rounded down: a third is short by 1/2^32 each cycle, 1/112 by 32/2^32. It is quantized. Exact fractions replace it |
| CELESTIAL §10 test 2 | 3:2 leaves "exact zero remainder" after 10^7 ticks | It can't, for the same reason |
| Supplement | `phaseQ32()` is "lossless" | It is a rounded projection of the exact phase, for display only |
| CELESTIAL, detectAlignment | Fires while two bodies are within a window | Fires again on every tick of the window. Meetings are counted instead |
| CELESTIAL, OrbitalBodySpec | One field called a period ratio, used once as a frequency | Periods and frequencies are different types here, and turn into each other by swapping |
| CELESTIAL, TRAPPIST-1 cents | +3.86 to +22.74 | With the periods of Agol et al. 2021 the steps away from the whole-number chain are 3.30, 5.42, 7.73, 10.57, 10.65, 22.67 cents, 60.33 added up from h to b |
| CELESTIAL | `log2` and `Double` inside generation | Only for the cents that are shown |
| RESEARCH R3.1 pseudocode | Rescales each start's weights by its own maximum; `coerceAtLeast(1)` | The first biases the start chord, the second makes forbidden moves possible. Backward sums in `Long`, one scale: rows sum to at most 100 and loops have at most 8 chords, and an end counts at most 5, so below 5·10^18, half of what a `Long` holds |
| V2 §4.4 | Average two genres' tables | Withdrawn by RESEARCH R6.1; donors instead |
| V2 §5 | Syncopation and drum overlap must hit one target in every genre | Withdrawn; they are reported, not enforced |
| V2 §5 | Vocal room from the pitch of notes, 200 Hz to 4 kHz | Pitch isn't where the energy is. Measured spectra instead |
| V2 §4.2 | A lock stores a snapshot of notes in the project | A format change, and it can clash with new harmony. Pinned rolls instead |
| V2 §4.3 | JSON profiles read at start | Needs a loader and a parser on two platforms for no gain today. Kotlin data, same shape |
| V2 §6.1 | Unknown keys in `project.json` are harmless | Not relied on: no key is added |
| V2 §4.5 | Dark is minor, bright is major | Mood leans on register, density and sounds first, and on scale only a little |
| FACTORY G6, G7 | Similarity gates prove that a beat is unique | They flag pairs for a person. Nothing here is offered as exclusive |
| FACTORY §8 | 5 to 15 s to render a beat | 20 s for 28 bars with mixing and mastering on this build machine; not measured on his |

## 6. The Factory's door

`BeatEngine` is all that a batch tool needs: text to recipe and back, make, a print for each part, likeness of two beats, what each sound
is and whose. No price, licence, shop or upload. `Desk batch` runs it on a desktop, can be stopped and started again, and marks near-twins and
sounds without a known licence. A person approves; it publishes nothing.

## 7. What says it works

*Checked by machine:* 194 old fingerprints; new ones, equal on the JVM and in the browser; the same recipe twice; text and back; every lock over
many new rolls; influence 0; ranges and playability; phases and meetings against brute force; sampling against its exact odds; save and
open; measured loudness and peak on renders. *Described, never a score:* variety, overlap of drums, repeats, room for a voice.
*Not known until somebody listens:* whether it sounds better than engine 1. `docs/beat-listening-test.md` is how to find out, blind.
