# Bundled vocal DSP: TAP plugins

Original author: Tom Szilagyi (copyright 2004). Original source snapshot is the [LMMS mirror](https://github.com/LMMS/tap-plugins/tree/85640223047d49a305e90ba1b92303eb066ba474), which mirrors the [TAP source repository](https://git.hq.sig7.se/tap-plugins.git).
The source notices explicitly allow GPL version 2 or any later version; Vocal Alchemy combines them under its GPL-3.0-or-later-compatible distribution. The original COPYING and README are included. The host uses the existing LADSPA ABI.

The two modules are TAP DeEsser (2147) and TAP TubeWarmth (2158). The C files are modified for Android embedding, keeping the parameter layout and, in TubeWarmth, the audio algorithm: static descriptor metadata instead of process-exiting allocation, namespaced entry points in separate translation units, finite-input limits outside normal audio range, de-esser table index bounds, low-level floor, sample-rate cap, reset and run-adding safety.

The de-esser's detector is changed (alpha 14). The gain reduction is the mean over its 10 ms window; upstream divides the sum by 100 whatever the window holds, which at 48 kHz made it 4.8 times too strong. The sidechain corner no longer rings by 13 dB. The threshold is a peak level in dBFS and the ratio is 2:1, which `tools/tap_vocal_sanity.cpp` checks.

 The callback paths allocate no memory. No proprietary plugin code, presets, sounds or assets are used.

The stable project IDs are builtin:tap_deesser and builtin:tap_tubewarmth. They go through the standard EffectHost as paired mono instances. The bundled native tests exercise actual host processing, bypass, finite/bounded output, stereo isolation, and expected vocal behavior before an Android release. Device audio still needs real recording/playback testing.
