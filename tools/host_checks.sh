#!/usr/bin/env bash
# Every native check that runs on a desktop, no Android SDK needed.
set -euo pipefail
cd "$(dirname "$0")/.."
c=app/src/main/cpp
g++ -std=c++17 -O2 -Itools/fakes -I"$c" tools/input_calibration_sanity.cpp -o /tmp/input_calibration_sanity
/tmp/input_calibration_sanity
gcc -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o /tmp/va_tap_deesser.o
gcc -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o /tmp/va_tap_warmth.o
g++ -std=c++17 -O2 -I"$c" tools/tap_vocal_sanity.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/tap_vocal_sanity
/tmp/tap_vocal_sanity
ebu="$c/mastering/libebur128/ebur128"
gcc -std=gnu11 -O2 -I"$ebu/queue" -c "$ebu/ebur128.c" -o /tmp/va_ebur128.o
g++ -std=c++17 -O2 -I"$c" tools/mastering_sanity.cpp "$c"/{MasteringMeter,MixTone,WavFile}.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/mastering_sanity
/tmp/mastering_sanity
g++ -std=c++17 -O2 -I"$c" tools/loudness_sanity.cpp "$c"/{MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/loudness_sanity
/tmp/loudness_sanity
g++ -std=c++17 -O2 -I"$c" tools/engine_sanity.cpp "$c"/{MasteringMeter,WavFile,Timeline,Peaks,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/engine_sanity
/tmp/engine_sanity
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/effects_sanity.cpp app/src/main/cpp/effects/BuiltinEffects.cpp -o /tmp/effects_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/library_sanity.cpp "$c/effects/BuiltinEffects.cpp" -o /tmp/library_sanity
/tmp/library_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/effect_audit.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/effect_audit
/tmp/effect_audit
g++ -std=c++17 -O1 -I"$c" tools/effect_catalog.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/effect_catalog
/tmp/effect_catalog | diff - app/src/test/resources/effects.json || { echo "FAIL  the tests have another catalogue: /tmp/effect_catalog > app/src/test/resources/effects.json"; exit 1; }
/tmp/effects_sanity
g++ -std=c++17 -O2 -Wall -Wextra -Iapp/src/main/cpp tools/scratch_sanity.cpp app/src/main/cpp/{WavFile,Sampler}.cpp -o /tmp/scratch_sanity
/tmp/scratch_sanity
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/sampler_sanity.cpp app/src/main/cpp/{WavFile,Sampler}.cpp -o /tmp/sampler_sanity
/tmp/sampler_sanity
g++ -std=c++17 -O3 -fassociative-math -fno-signed-zeros -fno-trapping-math -fno-math-errno -Wall -Wextra -I"$c" -c "$c/BleedRemover.cpp" -o /tmp/va_bleed.o
g++ -std=c++17 -O2 -I"$c" -I"$c/effects/signalsmith" tools/clipfx_sanity.cpp "$c"/{ClipFx,WavFile}.cpp /tmp/va_bleed.o -lpthread -o /tmp/clipfx_sanity
/tmp/clipfx_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" -I"$c/effects/signalsmith" tools/tune_sanity.cpp "$c"/{KeyFinder,TempoFinder,WavFile}.cpp -o /tmp/tune_sanity
# AutoChop: the curves it goes by, where exactly it cuts, and that a chopped clip sounds as it did.
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" -I"$c/effects/signalsmith" tools/soundmap_sanity.cpp "$c"/{SoundMap,WavFile}.cpp -o /tmp/soundmap_sanity
/tmp/soundmap_sanity | grep -v "^PASS"
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" -I"$c/effects/signalsmith" tools/autochop_sanity.cpp "$c"/{Sampler,SoundMap,Timeline,WavFile}.cpp -o /tmp/autochop_sanity
/tmp/autochop_sanity
/tmp/tune_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/recording_sanity.cpp "$c"/{LatencyProbe,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/recording_sanity
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/tail_sanity.cpp "$c"/{LatencyProbe,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/tail_sanity
/tmp/tail_sanity
/tmp/recording_sanity
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/session_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/session_sanity
timeout 120 /tmp/session_sanity
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/recovery_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/recovery_sanity
timeout 120 /tmp/recovery_sanity
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/split_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/split_sanity
timeout 120 /tmp/split_sanity
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/timing_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/timing_sanity
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/room_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/room_sanity
timeout 60 /tmp/room_sanity
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/routing_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/routing_sanity
timeout 60 /tmp/routing_sanity
# A chain stands still in a long silence, and nobody hears that it did.
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/rest_sanity.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/rest_sanity
timeout 90 /tmp/rest_sanity | grep -v "^PASS"
# The tuning styles: as loud as the plain tuning, and their singers on the right notes.
g++ -std=c++17 -O2 -Wall -Wextra -I"$c" tools/style_sanity.cpp "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o -ldl -lm -o /tmp/style_sanity
timeout 60 /tmp/style_sanity
timeout 240 /tmp/timing_sanity | grep -v "^PASS  paw_[a-z0-9_]*: \(its\|says\|changes\)"
# FluidSynth as the app builds it, and everything that plays through it.
cmake -S tools/instrument_checks -B /tmp/va_instruments -DCMAKE_BUILD_TYPE=Release > /dev/null
cmake --build /tmp/va_instruments -j "$(nproc)" > /tmp/va_instruments.log 2>&1 || { tail -40 /tmp/va_instruments.log; exit 1; }
python3 tools/diagnostic_sf2.py /tmp/va_diagnostic.sf2
/tmp/va_instruments/instrument_sanity /tmp/va_diagnostic.sf2
rm -rf /tmp/va_instruments_out && mkdir -p /tmp/va_instruments_out
/tmp/va_instruments/instrument_mix_sanity /tmp/va_diagnostic.sf2 /tmp/va_instruments_out
timeout 120 /tmp/va_instruments/keys_sanity /tmp/va_diagnostic.sf2
# The sounds that come with the app: there, in tune and level with each other.
/tmp/va_instruments/starter_levels app/src/main/assets/starter.sf2
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/monitor_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/monitor_sanity
timeout 120 /tmp/monitor_sanity
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/audio_diagnostics_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/audio_diagnostics_sanity
timeout 60 /tmp/audio_diagnostics_sanity
g++ -std=c++17 -O2 -pthread -Itools/fakes -I"$c" tools/input_calibration_capture_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/input_calibration_capture_sanity
timeout 60 /tmp/input_calibration_capture_sanity
# Smart Input from outside: its windows under a live callback, takes that stay raw, and the defects still open.
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/smart_input_verification.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/smart_input_verification
timeout 60 /tmp/smart_input_verification
# Clicks and fuzz: a held note while a singer's day happens to it.
g++ -std=c++17 -O2 -Wall -Wextra -pthread -Itools/fakes -I"$c" tools/clean_sanity.cpp "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" /tmp/va_tap_deesser.o /tmp/va_tap_warmth.o /tmp/va_ebur128.o -ldl -lm -o /tmp/clean_sanity
timeout 60 /tmp/clean_sanity
