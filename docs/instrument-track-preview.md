# Vocal Alchemy: isolated instrument-track preview

Base: Claude Alpha.12 speaker branch green revision af638fbbaf2b9776bd739aebd880158de7f33e1c.
Driver-free FluidSynth source qualification: c34f49ac225843fe32be92b4e7f64c0d0d0e5eda;
CI run 51488752848 (ARM64 and x86_64 builds, 52/52 adapter and 25/25 mixer
checks on x86_64 Android). FluidSynth 2.4.4 is LGPL-2.1-or-later; GLib
and other static dependency licensing/relink requirements must be audited
before distributing any app containing the library. No SoundFont pack,
musical MIDI, proprietary code or generated music is bundled.

This preview adds **Import MIDI instrument** in the song menu. Choose your
own authorized SF2 and MIDI Type 0/1 PPQ files and a preset bank/program.
The explicit single-preset revoice preserves the original tempo map,
supported performance controls and note timing; initial MIDI patch choices
are replaced by the selected preset, and mid-song patch changes, unsupported
events, malformed files and unresolved notes are refused. No beat or note
generation, piano roll, live MIDI recording, SF3 or other sample formats yet.
The two-second release tail is part of the rendered length. SAf copies are
bounded and verified; the source and cache are separate, uniquely named
project assets. No project tempo change, microphone routing, separate mixer,
audio driver or transport; normal mixer/effects/clip tools handle the frozen
cache. A recipe records version, patch, frame length and SHA-256 of both
sources and derived PCM. Undo leaves the sources as asset history; redo
restores the lane. Whole-folder backup is required to preserve this bundle.
A missing cache reports a warning; re-import from original assets is the
current recovery route. Preset browsing, MIDI editing, regeneration/relink
UI, and live low-latency synthesis are later passes.

The preview has its own application ID and Documents folder. No existing
alpha/Claude data is changed; the feature stays disabled without
-PvaInstrumentPreview=true and a qualified -PvaInstrumentRoot=<directory>.
No public APK/release/owner signing. CI runs native tests, builds both
architectures, and drives the Android controller with an isolated diagnostic
note to verify source preservation, route protection, undo/redo and export.
Actual hardware test, licensing/relink audit, UX review and full regression
on the eventual merge base remain release gates.

Audio imports are independent of this feature. MP3, M4A/AAC and WAV remain
unchanged; the Alpha.12 platform decoder recognizes FLAC/Ogg/Opus suffix
hints too, but actual device decoding, truncated input, concurrent publication,
sample rates/channels and codec support need a distinct import-reliability pass.
