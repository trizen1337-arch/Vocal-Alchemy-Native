# Alpha 10: vocal racks

Branch `claude/alpha10-vocals`, on top of `claude/alpha9-studio`. Not merged, not signed, not released.

## A rack

`model/Rack.kt`: a chain at full strength (`base`), Depth, Space, whether takes are matched, and the trim. `Track.effects` is always `rack.effects()`, so playback, export and an older app need to know nothing about racks. When a song is opened and the two disagree, the chain wins and the rack is dropped.

- **Depth** scales settings, not wet against dry: ratios towards 1:1, boosts and cuts towards 0 dB, low and high cuts towards the edges. Blending a filtered voice with itself hardly changes a low cut and smears phase.
- **Space** is the share of echo and room, on its own.
- An edit by hand becomes the rack's new full strength and marks the name ", changed".

## Level

A compressor's threshold only means something at a known level. Applying a rack, or recording onto one, brings each take's voice to -20 dBFS (`Engine.voiceLevel`, active speech only) with the clip's own volume. A volume set by hand is kept, a take with no voice is left alone, and no peak is pushed past full.

The track is then measured with and without the chain and the difference put into a trailing gain, which the screen doesn't list. So "Compare dry" compares tone, not loudness.

## The racks

Clean lead, Warm lead, Doubles, Ad-libs and South Wicked, in `model/VocalPresets.kt`. The first four start at half Depth. Low cut first, then a mud guard that only cuts when 320 Hz takes more than its share of the voice, two light compressors, no lift above 10 kHz. Doubles have no chorus: panning two takes is wider and stays in tune in mono.

South Wicked follows settings read off BandLab screenshots. Its three bands above 1.6 kHz weren't visible and stand at zero, and its compressor is a stand-in, not a copy.

Racks saved by the user are in `vocal-racks.json` beside the songs. A file that can't be read is renamed, never written over.

## Also

- Export: "Dry stems, no effects" (no effects, fader or pan; clip edits and volumes stay).
- Opening a song no longer deletes an empty audio file less than a minute old, which could be one just being written.

## Checked, and not

- On the emulator, with a synthetic voice: takes 20 dB apart land within 0.6 dB of the target; with any rack, at half and full Depth, loudness is within 1 dB of dry.
- Not checked: a real voice, a real phone, or how any of it sounds to ears.

## Later

Echo throws on phrase ends, a warning when the beat bleeds into a take, live pitch correction.
