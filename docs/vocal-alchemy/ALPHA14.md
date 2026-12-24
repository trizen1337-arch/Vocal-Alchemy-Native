# Alpha 14: smooth waveforms, steady monitoring, takes that survive a device change

Branch `claude/alpha14-waves-and-takes`, on top of `claude/alpha13-instruments`. Not merged, not signed, not released.

## Waveforms

A phone take can peak below -50 dBFS and be turned up by the 36 dB a clip allows. Waveform heights were kept in 8 bits, which left about six different heights for such a voice, each 18 pixels from the next in a tall lane.

- Heights are kept in 16 bits (`Peaks.cpp`, `PeakData`).
- The shape is solid with a soft edge (`ui/Wave.kt`): one line per pixel column, centred on the pixel. Before, each line covered two pixels by half, so the wave was paler than its colour and the centre line stood out.
- A column that falls short of the line between its neighbours is brought up to it, so an even note has no comb on top. Peaks are not changed.
- Closer in than 64 frames a pixel, the edge slopes from one measurement to the next instead of making stairs.
- The timeline, Takes and Sample to kit share this code. Tiles of 512 columns are worked out once and then only moved.

## From `claude/monitoring-and-takes`

Its five commits (`1c23bb4` to `be9f952`) are taken over: the paced monitor, the speaker buffer that grows on dropouts, the readouts in Settings, screen changes that no longer close the song, and takes that carry on after a device change.

The commit under them, `448ad26` (`experiment/instrument-track-preview`), is **not** in this build. It is another version of instrument tracks, with its own song format, on FluidSynth 2.4.4. What it has and this doesn't is importing a MIDI file.

One correction: `@Immutable` had moved from `EngineStatus` to `AudioHealth`.

An instrument take that a device change interrupts keeps its notes. It does not carry on by itself, as a voice take does.

## Not checked

Nothing here has run on a phone: not the delay of hearing yourself, not real headphones going in and out, and not how smoothly the new waveforms scroll.
