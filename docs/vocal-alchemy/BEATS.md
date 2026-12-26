# Making beats

What a full beat maker has, what Deivox has of it, and the order in which the rest is built. December 26, 2026.

## There

- 8 kits of 16 sounds, own sounds and stretches of a recording on pads; per pad pitch, start, end, fades, reverse, level, side,
  hold, and pads that cut each other.
- Steps in any time signature, patterns up to eight bars, placed on the timeline and looped there.
- 49 instruments in eight kinds (keys, bass, bells, guitars and plucks, strings and voices, brass and winds, leads, pads), and
  any SF2 SoundFont. Keyboard lit in the song's key, piano roll with length and volume per note, timing tidied.
- 48 effects on every track, Mix for me over all parts, mastering, WAV and stems.

## How a beat is played in

The round button on the Beats screen sets the pattern going; what is tapped meanwhile joins it and shows on the strip over
the pads at once. Every round is a step to undo. "Write" off, and taps are only heard. What is played with nothing running is
remembered until a pause of four seconds, and "Keep it" makes it a pattern: the speed is worked out from the taps
(`model/Jam.kt`), and becomes the song's when the song is empty. The same for the keys. Along to the running song it goes where
it was played. No input is open on the Beats screen (`SongController.micAway`), and Record with a beat track chosen brings
the pads instead of recording the room.

## Missing, in this order

1. **Real recorded instruments.** All 49 are synthesized: fine for keys, basses and leads, not for horns and strings. Source:
   Versilian Studios Chamber Orchestra 2 Community Edition (github.com/sgossner/VSCO-2-CE, CC0): trumpet, trombone, French
   horn, tuba, string sections and solos, flute, clarinet, oboe, upright piano, organ. A second font of our own of about
   20 MB, looped and levelled as the first one is.
2. **Feel.** Swing, volume per step (hits have one already, the grid only sets full), rolls and half steps on hats, and
   repeating a pad while it is held.
3. **808 slides.** One note gliding into the next, and a bass that ducks under the kick.
4. **Chords.** Pads that play a chord of the song's key, and an arpeggio.
5. **Chop.** A sample cut at its hits and laid on the pads by itself.
6. **Arrange.** Intro, verse, hook as blocks that are copied and moved; a second version of a pattern with a fill.
7. **MIDI.** Files in and out, and a keyboard or pads over USB and Bluetooth.
8. **Loops to start from,** made by us, and the turntable.
