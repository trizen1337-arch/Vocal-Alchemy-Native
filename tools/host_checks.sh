#!/usr/bin/env bash
# Every native check that runs on a desktop, no Android SDK needed.
set -euo pipefail
cd "$(dirname "$0")/.."
c=app/src/main/cpp
# fat1 pitch correction, built once and linked wherever the host is.
for f in AutoTune upstream/retuner upstream/resampler upstream/resampler-table; do
  src="$c/effects/autotune/$f.cpp"; [ -f "$src" ] || src="$c/effects/autotune/$f.cc"
  g++ -std=c++17 -O2 -c "$src" -o "/tmp/va_at_$(basename "$f").o"
done
AT=(/tmp/va_at_AutoTune.o /tmp/va_at_retuner.o /tmp/va_at_resampler.o /tmp/va_at_resampler-table.o)
gcc -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o /tmp/va_tap_deesser.o
gcc -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o /tmp/va_tap_warmth.o
g++ -std=c++17 -O2 -I"$c" tools/tap_vocal_sanity.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/tap_vocal_sanity
g++ -std=c++17 -O2 -I"$c" tools/autotune_sanity.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -lpthread -o /tmp/autotune_sanity
/tmp/autotune_sanity
/tmp/tap_vocal_sanity
ebu="$c/mastering/libebur128/ebur128"
gcc -std=gnu11 -O2 -I"$ebu/queue" -c "$ebu/ebur128.c" -o /tmp/va_ebur128.o
g++ -std=c++17 -O2 -I"$c" tools/mastering_sanity.cpp "$c/MasteringMeter.cpp" "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/mastering_sanity
/tmp/mastering_sanity
g++ -std=c++17 -O2 -I"$c" tools/loudness_sanity.cpp "$c"/{MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/loudness_sanity
/tmp/loudness_sanity
g++ -std=c++17 -O2 -I"$c" tools/engine_sanity.cpp "$c"/{MasteringMeter,WavFile,Timeline,Peaks,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/engine_sanity
/tmp/engine_sanity
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/effects_sanity.cpp app/src/main/cpp/effects/BuiltinEffects.cpp -o /tmp/effects_sanity
/tmp/effects_sanity
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/sampler_sanity.cpp app/src/main/cpp/{WavFile,Sampler}.cpp -o /tmp/sampler_sanity
/tmp/sampler_sanity
g++ -std=c++17 -O2 -I"$c" -I"$c/effects/signalsmith" tools/clipfx_sanity.cpp "$c"/{ClipFx,WavFile}.cpp -o /tmp/clipfx_sanity
/tmp/clipfx_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/recording_sanity.cpp "$c"/{LatencyProbe,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/recording_sanity
/tmp/recording_sanity
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/session_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "${AT[@]}" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/session_sanity
timeout 120 /tmp/session_sanity
