#!/usr/bin/env bash
# Every native check that runs on a desktop, no Android SDK needed.
set -euo pipefail
cd "$(dirname "$0")/.."
c=app/src/main/cpp
gcc -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o /tmp/va_tap_deesser.o
gcc -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o /tmp/va_tap_warmth.o
g++ -std=c++17 -O2 -I"$c" tools/tap_vocal_sanity.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/tap_vocal_sanity
/tmp/tap_vocal_sanity
ebu="$c/mastering/libebur128/ebur128"
gcc -std=gnu11 -O2 -I"$ebu/queue" -c "$ebu/ebur128.c" -o /tmp/va_ebur128.o
g++ -std=c++17 -O2 -I"$c" tools/mastering_sanity.cpp "$c/MasteringMeter.cpp" "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/mastering_sanity
/tmp/mastering_sanity
g++ -std=c++17 -O2 -I"$c" tools/loudness_sanity.cpp "$c"/{MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/loudness_sanity
/tmp/loudness_sanity
g++ -std=c++17 -O2 -I"$c" tools/engine_sanity.cpp "$c"/{MasteringMeter,WavFile,Timeline,Peaks,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/engine_sanity
/tmp/engine_sanity
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/effects_sanity.cpp app/src/main/cpp/effects/BuiltinEffects.cpp -o /tmp/effects_sanity
/tmp/effects_sanity
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/sampler_sanity.cpp app/src/main/cpp/{WavFile,Sampler}.cpp -o /tmp/sampler_sanity
/tmp/sampler_sanity
g++ -std=c++17 -O3 -fassociative-math -fno-signed-zeros -fno-trapping-math -fno-math-errno -Wall -Wextra -I"$c" -c "$c/BleedRemover.cpp" -o /tmp/va_bleed.o
g++ -std=c++17 -O2 -I"$c" -I"$c/effects/signalsmith" tools/clipfx_sanity.cpp "$c"/{ClipFx,WavFile}.cpp /tmp/va_bleed.o -lpthread -o /tmp/clipfx_sanity
/tmp/clipfx_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" -I"$c/effects/signalsmith" tools/tune_sanity.cpp "$c"/{KeyFinder,TempoFinder,WavFile}.cpp -o /tmp/tune_sanity
/tmp/tune_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/recording_sanity.cpp "$c"/{LatencyProbe,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/recording_sanity
/tmp/recording_sanity
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/session_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/session_sanity
timeout 120 /tmp/session_sanity
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/monitor_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/monitor_sanity
timeout 120 /tmp/monitor_sanity
