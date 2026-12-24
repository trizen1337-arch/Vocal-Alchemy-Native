cmake_minimum_required(VERSION 3.22)
project(paw-engine C CXX)

find_package(oboe REQUIRED CONFIG)

add_library(paw-engine SHARED
        jni_bridge.cpp
        instruments/InstrumentJni.cpp
        AudioEngine.cpp
        BleedRemover.cpp
        ClipFx.cpp
        KeyFinder.cpp
        TempoFinder.cpp
        LatencyProbe.cpp
        EffectHost.cpp
        Mixdown.cpp
        MasteringMeter.cpp
        mastering/libebur128/ebur128/ebur128.c
        Peaks.cpp
        RtCheck.cpp
        Sampler.cpp
        Timeline.cpp
        WavFile.cpp
        effects/BuiltinEffects.cpp
        effects/tap/TapDeEsserAdapter.c
        effects/tap/TapTubeWarmthAdapter.c
        effects/tap/VocalTapEffects.cpp)

target_compile_features(paw-engine PRIVATE cxx_std_17 c_std_11)
target_include_directories(paw-engine PRIVATE effects effects/signalsmith mastering/libebur128/ebur128/queue)
# -O2 unconditionally: AGP's debug variant configures CMake with empty debug
# flags, which leaves the whole engine (audio callback included) at -O0, and
# real-time audio cannot afford that.
target_compile_options(paw-engine PRIVATE -Wall -Wextra -O2)
# Sums over whole takes: worth reordering so that they run four at a time.
set_source_files_properties(BleedRemover.cpp PROPERTIES COMPILE_OPTIONS
        "-O3;-fassociative-math;-fno-signed-zeros;-fno-trapping-math;-fno-math-errno")
target_link_libraries(paw-engine PRIVATE oboe::oboe android log dl m)


# Preview only. The source-built library has no audio backend: PAW owns Oboe.
if(VA_INSTRUMENT_PREVIEW)
    if(NOT DEFINED VA_INSTRUMENT_ROOT)
        message(FATAL_ERROR "Set VA_INSTRUMENT_ROOT to the qualified ABI build directory")
    endif()
    set(sfroot "${VA_INSTRUMENT_ROOT}/${ANDROID_ABI}")
    add_library(va-fluidsynth SHARED IMPORTED)
    set_target_properties(va-fluidsynth PROPERTIES IMPORTED_LOCATION "${sfroot}/run/libfluidsynth.so")
    target_sources(paw-engine PRIVATE instruments/Instrument.cpp instruments/FrozenInstrument.cpp instruments/MidiImport.cpp)
    target_include_directories(paw-engine PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}" "${sfroot}/build/include" "${sfroot}/fluidsynth/include")
    target_compile_definitions(paw-engine PRIVATE VA_INSTRUMENT_PREVIEW)
    target_link_libraries(paw-engine PRIVATE va-fluidsynth)
endif()
