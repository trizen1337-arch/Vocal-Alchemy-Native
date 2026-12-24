# Exact source and license provenance

- **aubio 0.4.9**: [source commit](https://github.com/aubio/aubio/tree/90bd27a23123fcc524c31787c9c8fc0ae4c79378).
  Paul Brossier and contributors; GPL-3.0-or-later per individual source-file
  notices and COPYING. The scratch host compiled its upstream C analysis files
  unchanged, using the bundled Ooura FFT and no optional media/driver backends.
  Ooura: Takuya Ooura 1996–2001, permissive use/copy/modify/distribute notice
  and credit request at [original package](https://www.kurims.kyoto-u.ac.jp/~ooura/fft.html).
  Retain that notice alongside aubio's GPL notice in a future combined build.
- **libKeyFinder** 2.2.8 C++:
  [source commit](https://github.com/mixxxdj/libkeyfinder/tree/941e517ebf853c2153a8b9d6efcc0c729199aa0b).
  Ibrahim Sha'ath and Mixxx contributors, GPL-3.0-or-later per source notices
  and LICENSE. The existing fftadapter.cpp and upstream code compiled unchanged;
  no alternative implementation was substituted.
- **FFTW** 3.3.10 header:
  [source commit](https://github.com/FFTW/fftw3/tree/7184fc796279cfa70e4ba62519ac2938054584e6).
  Matteo Frigo and MIT; `api/fftw3.h` has its own two-condition permissive
  license, explicitly only for that header. The FFTW implementation separately
  carries GPL-2.0-or-later per its source-file notices and COPYING; do not
  conflate header and library license. Host linked the installed
  libfftw3.so.3 -> libfftw3.so.3.6.10 runtime. The source/header pin is
  verified; binary package source build provenance was not independently
  reproduced. No FFTW binary/header is committed or shipped. Production
  should build from audited pinned GPL-2.0-or-later source with notices and
  complete corresponding source. Verify the exact selected source and
  combined obligations before any Android distribution; nominal GPL version
  ranges are compatible with a GPLv3 project, not a release legal sign-off.
- Prototype wrapper/test source is GPL-3.0-or-later, preserving this repository's
  GPL-3.0 license. Dependencies are external scratch checkouts with exact
  commits. No source snippets copied into wrapper and no binary dependency
  published. Any future compiled app distribution requires full corresponding
  source/build instructions and all notices, including Ooura, FFTW and TAU
  dependencies if others are added. No runtime download.

# Diagnostic score benchmarks

The procedural host test uses isolated tones/chords and non-musical periodic
clicks only. Two optional additional score tests used **public-domain**
Mutopia-generated MIDI transcriptions of nineteenth-century editions and the
already-installed FluidSynth and TimGM6mb SoundFont for local renders, never
a commercial recording. No score, MIDI, soundfont or audio asset is committed.
The supplied file hash must match before optional rerun.

| Score | Edition / provenance | MIDI hash (SHA-256) |
|---|---|---|
| Mozart Gigue in G major K.574, 1789 | Breitkopf und Härtel, 1880s; [Mutopia public-domain entry 239](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=239). [MIDI](https://www.mutopiaproject.org/ftp/MozartWA/KV574/k574/k574.mid) | bbd4b3a0381ff099cd9e5c26a55e68c0819d4f08d37c79d17314f2f1c1f041c6 |
| Mozart Sonata K.457, C minor, first movement | Schirmer 1918 and Breitkopf & Härtel 1878; [Mutopia public-domain entry 356](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=356). [MIDI](https://www.mutopiaproject.org/ftp/MozartWA/KV457/sonata1/sonata1.mid) | 2361be7e5ad570164438b972f81a818ae80f5d3d0422ca5fe9f82682ab9b896e |

Render input: existing public-domain MIDI interpreted by local FluidSynth at
48 kHz stereo PCM16, sample-timed player, no chorus/reverb, up to 90 s (K.457
is excerpted); first-20-second excerpt obtained by trimming that same render.
No original composition, regeneration of missing music, or copyrighted media.
The host had the SoundFont already installed; its distribution license was
not audited for packaging, and it must not be packaged based on this test.
Analysis produces only tempo/key JSON metrics. Use the same synthesizer and
soundfont for close numerical repeatability, and verify scores' rankings and
withheld suggestions. This is diagnostic evidence, not a listening test.
