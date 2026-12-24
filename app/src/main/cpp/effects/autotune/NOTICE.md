# Bundled pitch correction: fat1 (x42-autotune) / zita-at1

Source: [x42/fat1.lv2](https://github.com/x42/fat1.lv2) at 96b3da42673b8bb270e49acc6727ee7f9d53a20d.
The pitch detector and corrector (`Retuner`) and the resampler are by Fons Adriaensen
(zita-at1, copyright 2006-2012); the LV2 plugin around them is by Robin Gareus (2016).
`retuner.*` is GPL-2.0-or-later and `resampler*` is GPL-3.0-or-later, so all of it combines
into Vocal Alchemy under GPL-3.0-or-later. fat1's COPYING and README are included in `upstream/`.

Changes for Android embedding: the two FFTW3 calls in `retuner.cc` are replaced by a small
built-in radix-2 FFT with FFTW's conventions (`upstream/retuner_fft.h`), so libfftw3f is not
needed. The pitch detection and correction algorithm is unchanged. fat1's LV2 shell
(`fat1.cc`, MIDI note input, GUI) is not used; `AutoTune.cpp` is a LADSPA wrapper that takes
the note set from a Key and a Scale control.

Stable id `builtin:va_autotune`, a mono effect run as a pair by EffectHost. Delay added at
48 kHz: 1056 samples (22 ms), or 160 samples (3.3 ms) with Low latency on. Host-side checks
are in `tools/autotune_sanity.cpp`; the audio has not been listened to on a device yet.
