# Alpha 19: drums, pads and more instruments

Branch `claude/alpha19-drums`, on top of `claude/alpha18-knobs`. Not merged, not signed, not released.

First of three builds for making beats. Next: a chopper for samples and a turntable to scratch on, then swing, rolls, 808 slides and arranging. Alpha 20 joined the app with the social side in between.

## Kits

Eight kits of sixteen sounds: Trap, Boom bap, Drill, Lo-fi, Analog, Club, Live, Hands. A new beat track begins with the kit that was chosen last.

- Every sound is computed by `tools/starter_drums.py` from sines and noise. Nothing is sampled or copied. They may be used in any music.
- Every kit has the same sixteen places in the same order, and each place is about as loud in every kit. So a pattern goes on when the kit changes, and its balance holds. Levels and pans of the pads stay, their other settings start over.
- A single pad can take any sound out of any kit, and any audio file from the phone. Up to 32 pads on a track, up to 30 seconds on a pad (10 before).
- Songs name a kit sound by where it is in the app (`kit/trap-1/00.wav`), nothing is copied. A kit that gets better one day gets another number, so old songs keep their sound.

## Pads

Three pages for a beat track: Steps, Pads, Sound.

| On a pad | |
| --- | --- |
| Start and End | Two handles on the wave |
| Pitch, Fine | Two octaves each way, and cents |
| Volume, Pan, Fade in, Fade out | |
| Reverse | |
| Hold | Sounds while the pad is held; in a pattern, as long as it was held |
| One at a time | A new hit ends the one before. 808s, crashes and effects come that way |
| Group 1 to 4 | Pads that cut each other off. The hats of every kit are group 1 |

Knobs are heard while they turn when the beat runs, and once when they are let go of when it doesn't.

## Playing it in

Record on the transport, with a beat track open: a count-in if one is set, then the pattern goes round and every tap joins it. The kick on the first pass, the hats on the next. Tidy moves taps onto the steps, off leaves them as played. Stopping leaves the pattern running; the whole take is one undo step. Without a pattern one of two bars is made.

- A tap is placed by what the ear heard when the finger landed: the output's delay is taken off, and that of effects.
- A hit that was put a little later than the finger is not played a second time in the same round.
- The click runs while the pattern is empty, and after that when the metronome is on.

## Instruments

54 instead of 15, sorted: keys, bass, bells, guitars and plucks, strings and voices, brass and winds, leads, pads. Computed like the first ones (`tools/starter_sounds.py`). The old fifteen are the same down to the sample and keep their numbers.

## Underneath

`Varispeed.h` reads a sound at any place and any speed, both ways: a windowed sinc that widens with the speed, so nothing folds back when a sound is turned up. Checked: tones from two octaves down to two up are clean to better than 75 dB. The turntable will use the same.

A bank of samples shares its sounds with the one before, so a knob costs nothing, and what is sounding plays on. Until now, a change to the kit cut off everything that rang.

## Size

The app grows by about 33 MB: 14 for the kits, 19 for the instruments.

## Not checked

No one has heard these sounds yet. They were made to measure: level, pitch, how fast they start, where their energy lies. Whether a kick hits is for ears to say. How long a tap takes to sound on the phone, and whether playing in lands where it was meant, can only be found out there.
