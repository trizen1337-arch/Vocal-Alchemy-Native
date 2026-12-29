cmake_minimum_required(VERSION 3.22)
project(paw-engine C CXX)

find_package(oboe REQUIRED CONFIG)
add_subdirectory(instruments/fluidsynth)

add_library(paw-engine SHARED
        jni_bridge.cpp
        instruments_jni.cpp
        AudioEngine.cpp
        BleedRemover.cpp
        ClipFx.cpp
        KeyFinder.cpp
        MixTone.cpp
        TempoFinder.cpp
        LatencyProbe.cpp
        EffectHost.cpp
        Mixdown.cpp
        MasteringMeter.cpp
        mastering/libebur128/ebur128/ebur128.c
        Peaks.cpp
        RtCheck.cpp
        Sampler.cpp
        SoundMap.cpp
        Timeline.cpp
        WavFile.cpp
        effects/BuiltinEffects.cpp
        instruments/FrozenInstrument.cpp
        instruments/Instrument.cpp
        instruments/LiveKeys.cpp
        effects/tap/TapDeEsserAdapter.c
        effects/tap/TapTubeWarmthAdapter.c
        effects/tap/VocalTapEffects.cpp)

target_compile_features(paw-engine PRIVATE cxx_std_17 c_std_11)
target_include_directories(paw-engine PRIVATE . effects effects/signalsmith mastering/libebur128/ebur128/queue)
# -O2 unconditionally: AGP's debug variant configures CMake with empty debug
# flags, which leaves the whole engine (audio callback included) at -O0, and
# real-time audio cannot afford that.
target_compile_options(paw-engine PRIVATE -Wall -Wextra -O2)
# Sums over whole takes: worth reordering so that they run four at a time.
set_source_files_properties(BleedRemover.cpp PROPERTIES COMPILE_OPTIONS
        "-O3;-fassociative-math;-fno-signed-zeros;-fno-trapping-math;-fno-math-errno")
target_link_libraries(paw-engine PRIVATE oboe::oboe va-fluidsynth android log dl m)
