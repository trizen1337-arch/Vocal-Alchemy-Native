# Alpha 16: the effects library

Branch `claude/alpha16-effects-library`, on top of `claude/alpha15-south-wicked`. Not merged, not signed, not released.

The owner photographed BandLab's whole effects catalogue and asked for what can be had of it, and then for every effect, old and new, to be tested and made as good as it can be.

## The list

"Add effect" opens 47 effects in nine kinds, each with a line that says what it is for, a search that also knows other names ("sidechain", "wah", "ping pong"), and stars. A starred effect stands first; the de-esser starts with a star, as it had one in BandLab. An effect comes in set so that it can be heard, at about the loudness that went in (`model/EffectLibrary.kt`).

## What is new

| Kind | Effects |
| --- | --- |
| One knob | Brighter, Bassy, Clearer, Punchy, Leveller, Roomy, Dirty, Toasty |
| Tone | Picture EQ (seven points on a curve, with the sound moving behind it), Exciter |
| Dynamics | Fast compressor, Multiband compressor, Shaper |
| Space | Plate reverb, Shimmer, Spring reverb |
| Grit | Tape, Amp and speaker (two guitar amps, phone, radio), Crusher |
| Movement | Flanger, Vibrato, Moving filter (by itself or as a wah) |
| Voices | Voice shifter (note and singer apart), Harmony (one or two voices in the song's key) |
| On the beat | Gater, Pumper, Reverser |
| Level and width | Width |

Gater, Pumper and Reverser count their time in ms or notes, like the delay, follow the tempo, and hang on the song's own time: playback and export agree. Harmony sings in the key the pitch correction is set to, and moves with it; without one it asks the beat.

All of it is our own code, from published methods: the plate after Dattorro (JAES 1997), the voices as pitch-synchronous grains after Hamon, Moulines and Charpentier.

Slapback and Echo doubler use the fast compressor now.

## What the tests found, and what was done

`tools/effect_audit.cpp` puts all 48 (the 47 and the pitch correction) through the same questions: whole at every end of every control and in 40 mixtures, with a loud voice, noise, a tick and an offset; silent after sound, exactly; the same on every start, in every block size, in place; as loud at 44.1, 48 and 96 kHz; no memory asked for while playing; what it costs; and no click when a control jumps from one end to the other. `tools/library_sanity.cpp` holds each new one against what it says it does, in numbers. Both run with `tools/host_checks.sh`.

Of the 1068 questions, 54 went wrong the first time. Five of those were the question: it called an EQ with every band at its most too loud, and the limit was raised from 46 to 60 dB. What counts as a click is anything over -50 dBFS above 6 kHz when a control jumps its whole range (first set at -54). The rest were real. In the effects that were already there:

- **Clicks when a control moves fast**, in both older EQs, the compressor, the limiters, the filter's mode switch, the delay and the de-esser's monitor switch, as loud as -24 dBFS. All of them slide now, and the worst that is left is -55.
- **The delay slid to a new time** like a tape changing speed. It fades over now, so a tempo change is no longer a howl.
- **The reverb ticked**: a hard end of a word was heard as separate echoes. Four more smearing stages and its tail is as even as noise. Same length, same level.
- **Drive lost its top**, 2 dB at 10 kHz and 6 dB at 16. It is back.
- **Tube warmth** sounded slightly different on every start, so two exports of one song differed.

So a song that has the reverb, the delay or the drive on it sounds a little different from alpha 15: smoother, and brighter for the drive.

In the new ones, before anybody heard them: the plate's tail was a third too short, a long shimmer could grow without end, the spring had no drip, the amp had false tones at -19 dB (now -49, at twice the sample rate), the voices got up to 5 dB louder or softer from note to note (now 0.7), and the multiband held 1.5 dB less than it said.

## What is not there

- **Feedback Killer**: it is for a microphone in front of loudspeakers. Speaker Mode takes the beat out of a take instead.
- **29 guitar amps and the pedals named after brands**: one amp with three knobs and a choice of speakers, and Drive.
- **A second or third of the same thing**: BandLab lists several compressors, EQs and delays that differ mostly in their looks.
- Limits: pitch shift and harmony are for one voice at a time. They add 3 to 12 ms. The clean limiter adds 1.5 ms and the amp 0.1.

## Not checked

Nothing here has run on a phone, and no effect has been judged by ear. The make-believe voice of the tests is a buzz through three vowels, not a singer.
