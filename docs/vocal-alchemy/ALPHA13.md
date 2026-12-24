# Alpha 13: instrument tracks

Branch `claude/alpha13-instruments`, on top of `claude/alpha12-speaker` with `experiment/soundfont-headless` (`c34f49a`) merged in. Not merged, not signed, not released.

## What happens

- "+ Instrument" makes a track that plays a sound. Beats mode shows its keyboard, or its notes. Fifteen starter sounds come with the app; "+ Add a SoundFont" copies in any `.sf2`.
- Record with an instrument chosen writes down what is played: notes, never the microphone, and it can't be armed for one. The count-in, the loop and the click work as they do for a voice. With "Tidy" on, the notes are then moved onto the sixteenths as a step of its own, so one undo has them as they were played.
- Notes are drawn, moved, stretched, made louder or softer and deleted by touch. Parts are clips on the timeline: they are trimmed, split, looped and duplicated like drum patterns.
- The keys outside the song's key are dimmed when a voice in the song is tuned to one.
- If the SoundFont of a track is missing, the track says so and export stops, instead of leaving the part out.

## How

- **Playback is a file.** The notes of a track are rendered to audio off the audio thread (`NoteFreezer`, `freezeNotes`), and playback, export, stems and mastering read that file like a recording. It lies in the song's `notes` folder, is named after the music and the sound in it, and can be thrown away: the song saves the notes. Silence is left out of the file.
- **The keyboard is live.** A thread of its own holds the synth and keeps a few milliseconds ahead; the audio callback only copies (`LiveKeys`).
- **Fonts** are in `sounds` beside the songs, named after their content, so a song finds its sound on another phone that has the same file. Nothing is uploaded.
- **FluidSynth is 2.6.4**, not the 2.4.4 of the experiment, because of an out-of-bounds write when a crafted SF2 is read, fixed after 2.6.1. See `app/src/main/cpp/instruments/fluidsynth/NOTICE.md`.
- **The starter sounds** are computed by `tools/starter_sounds.py`. No recordings, so no rights of anyone's.

## Fixed on the way

Play or Record could start one burst (about 4 ms) before the count-in was seen, if the tap fell in the wrong microseconds of the audio callback. For a take that would have put its start before the count-in. The callback now reads the two values in the order they are written.

## Not in it

MIDI files, MIDI keyboards, SF3, sustain pedal, pitch bend, and drawing with more than one instrument in view.
