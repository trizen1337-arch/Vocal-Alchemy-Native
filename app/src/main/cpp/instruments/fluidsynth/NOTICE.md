# FluidSynth in Vocal Alchemy

- Upstream: https://github.com/FluidSynth/fluidsynth, version 2.6.4, commit
  `38a823746e55b19aa703efaecd5933e214bc2d6f`. Licence: LGPL-2.1-or-later
  (`LICENSE`), authors in `AUTHORS`.
- `gcem/` is https://github.com/kthohr/gcem as FluidSynth 2.6.4 pins it.
  Licence: Apache-2.0 (`gcem/LICENSE`). Header-only, used while compiling.
- Nothing in `src/`, `include/` or `gcem/` is changed. What differs from a
  stock build is which files are compiled (`sources.txt`) and the settings in
  `build-config/`: no audio or MIDI drivers, no shell, no sequencer files, no
  DLS, no libsndfile (so no SF3), no GLib, one thread.
- It is linked statically into `libpaw-engine.so`. Vocal Alchemy is GPL-3.0 and
  its whole source is public, so anyone can rebuild it with a changed
  FluidSynth, which is what the LGPL asks for.

## Why 2.6.4

The experiment was built on 2.4.4. Releases up to 2.6.1 can write out of bounds
while they read a crafted SF2 (CVE-2026-111123), and this app opens SoundFonts
from anywhere. Since 2.5 it also no longer needs GLib.

To move to another release: replace `src/`, `include/` and `gcem/`, look at
upstream's `src/CMakeLists.txt` for files that came or went, and run
`tools/host_checks.sh`.
