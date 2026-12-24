# Alpha 14 (Deivox): the new name, smooth waveforms, steady monitoring, takes that survive a device change

Branch `claude/alpha14-waves-and-takes`, on top of `claude/alpha13-instruments`. Not merged, not signed, not released.

## The name

The app is called Deivox, with the icon and artwork of the owner's brand kit (v1): adaptive, themed and fallback icons, the start-up colour, the head of the song list, the first-run screen and Settings. Unchanged on purpose: the application ID, the signing, the file provider and the folders `Documents/VocalAlchemyAlpha` and `Documents/VocalAlchemyPreview`. A new ID would make it another app to Android, and the songs would stay with the old one. PAW's notices stay as they are.

## Waveforms

A phone take can peak below -50 dBFS and be turned up by the 36 dB a clip allows. Waveform heights were kept in 8 bits, which left about six different heights for such a voice, each 18 pixels from the next in a tall lane.

- Heights are kept in 16 bits (`Peaks.cpp`, `PeakData`).
- The shape is solid with a soft edge (`ui/Wave.kt`): one line per pixel column, centred on the pixel. Before, each line covered two pixels by half, so the wave was paler than its colour and the centre line stood out.
- A column that falls short of the line between its neighbours is brought up to it, so an even note has no comb on top. Peaks are not changed.
- Closer in than 64 frames a pixel, the edge slopes from one measurement to the next instead of making stairs.
- The timeline, Takes and Sample to kit share this code. Tiles of 512 columns are worked out once and then only moved.

## Effects

Every effect was measured against its own settings. The equalizers, filter, gate, delay, limiters and mud guard were right. So was the compressor: 2:1 to 16:1 land within 0.5 dB of the textbook curve and the attack is within a quarter of what it says (now checked in `tools/effects_sanity.cpp`). Three things were not:

- **Quiet takes never reached the compressors.** A phone hears a voice at arm's length near -65 dBFS. The racks are set for one at -20, and a take was turned up by 36 dB at most. On such a take every compressor took off exactly 0 dB. The limit is 54 dB now, and the app says when it had to turn a take up by more than 36, because the hiss comes up with it.
- **The de-esser was about five times too strong.** Its gain reduction was a sum divided by the wrong number, so a loud S came out softer than a soft one; in the racks only the mix held it back. It is 2:1 above its threshold now, and the racks' settings were set again to take off about as much of a normal S as before. Songs that already have a rack keep their old de-esser settings, which now do less: choose the rack again for the new ones.
- **Nothing showed whether a compressor was working.** Its card, and the de-esser's, now say how far they are turning the voice down.

South Wicked is still a stand-in in two places: its compressor, and the three bands above 1.6 kHz, which weren't on the screenshots.

## From `claude/monitoring-and-takes`

Its five commits (`1c23bb4` to `be9f952`) are taken over: the paced monitor, the speaker buffer that grows on dropouts, the readouts in Settings, screen changes that no longer close the song, and takes that carry on after a device change.

The commit under them, `448ad26` (`experiment/instrument-track-preview`), is **not** in this build. It is another version of instrument tracks, with its own song format, on FluidSynth 2.4.4. What it has and this doesn't is importing a MIDI file.

One correction: `@Immutable` had moved from `EngineStatus` to `AudioHealth`.

An instrument take that a device change interrupts keeps its notes. It does not carry on by itself, as a voice take does.

## Not checked

Nothing here has run on a phone, and no effect has been judged by ear: not the delay of hearing yourself, not real headphones going in and out, and not how smoothly the new waveforms scroll.
