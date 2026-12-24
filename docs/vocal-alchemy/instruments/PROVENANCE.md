# FluidSynth prototype provenance

- Upstream: https://github.com/FluidSynth/fluidsynth
- Pinned upstream release v2.4.4 (commit
  8a76c4f8c1cfa1476bbb3106dbfae5a6fc047fff, verified tag ref).
  Public headers fetched from this exact source. The header templates
  `include/fluidsynth.cmake` and `include/fluidsynth/version.h.in` were
  configured for the shared library/version; underlying headers unchanged.
  https://github.com/FluidSynth/fluidsynth/blob/8a76c4f8c1cfa1476bbb3106dbfae5a6fc047fff/LICENSE
- Host runtime `libfluidsynth.so.3` reports version 2.4.4. Its local Debian
  package copyright identifies LGPL-2.1-or-later for the library generally,
  with certain files LGPL-2-or-later or MIT. Host shared runtime used rather
  than a new static embedded build; source of system packaging was not
  independently rebuilt. No upstream sources or library binaries distributed
  with this experiment. The user-facing app fork is GPL-3.0.
- Android build notes:
  https://github.com/FluidSynth/fluidsynth/blob/8a76c4f8c1cfa1476bbb3106dbfae5a6fc047fff/doc/android/README.md
  Android output-driver support does not imply this app should use that driver;
  this design pulls PCM into PAW's one engine.
- Licensing FAQ:
  https://github.com/FluidSynth/fluidsynth/blob/8a76c4f8c1cfa1476bbb3106dbfae5a6fc047fff/doc/wiki/LicensingFAQ.md
  The future distributed native build must include appropriate notices,
  corresponding source/build scripts and satisfy LGPL relinking conditions
  and GPL fork obligations. Audit exact build flags/transitive libraries,
  including any SF2/SF3 decompression support, and license each SoundFont
  independently; an open-source synthesizer license does not license all
  samples/instruments. No model or sample assets incorporated here.
- New code: SPDX GPL-3.0-or-later, compatible with GPL-3.0 fork; no proprietary
  BandLab implementation, presets or assets. Test SoundFont is generated on
  demand from an elementary diagnostic tone, never committed or delivered.
