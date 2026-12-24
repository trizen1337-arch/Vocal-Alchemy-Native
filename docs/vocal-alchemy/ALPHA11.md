# Alpha 11: live pitch correction, and what a beat is

Branch `claude/alpha11-tune`, on top of `claude/alpha10-vocals`. Not merged, not signed, not released.

## Pitch correction

`cpp/effects/PitchTune.h`, as the built-in `paw_tune`. It is the first effect of a track, so it works the same while monitoring, playing and exporting. The microphone is recorded before it: a take is always as it was sung, and key, speed and amount can be changed or taken off later. It is stored as an ordinary effect (`model/Tune.kt`); rack, Depth and "Compare dry" leave it alone.

How: autocorrelation of the last 20 ms finds the cycle every 2.7 ms. The sound is read from a short line at another speed, and the reading point steps by whole cycles where the wave matches. Formants move with the pitch, which at these sizes (three semitones at most, mostly well under one) is small.

- Delay: 0.2 ms at least. While it corrects, up to about one and a quarter cycles of the voice: some 12 ms at the lowest rap voice, 6 ms an octave up. It isn't compensated on the timeline.
- Range 65 to 950 Hz. Seven scales. The key is one for the song, speed and amount are per track.
- The card shows the note heard and the note it goes to.

fat1 (branch `claude/autotune-fat1-test`) was measured beside it with the same made-up voices: both land within 0.1 cent and sound equally clean. fat1 leaves 24 of 50 cents of a vibrato at its fastest, this 8; fat1 delays by 22 ms, or 3.3 in its low latency mode. So one engine is in the app, and fat1 stays on its branch in case real voices say otherwise.

## Key and tempo of a beat

`KeyFinder` and `TempoFinder`, offline. After Add beat a line over the timeline offers the tempo, its half and its double. Nothing changes until it is tapped. Switching pitch correction on for the first time takes the key of the beat.

The branch `experiment/beat-key-analysis` (aubio, libKeyFinder) was run on the same 36 made-up beats in six styles: it withheld tempo and key for all of them, by its own caution, and needs FFTW on Android. These finders got 32 tempos exactly, 4 at half or double, and the seven notes of the key in 35.

## Checked, and not

- `tools/tune_sanity.cpp`: six vowels on every note from E2 to A5, vibrato, slides, 432 Hz tuning, burst sizes, three sample rates, 24 beats.
- On the emulator: the note heard and its target during playback, and an export.
- Not checked: a real voice, a real beat, a phone, or how it sounds to ears. The test beats were written by the same hand as the finders.
