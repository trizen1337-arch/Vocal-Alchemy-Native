# The instrument checks as programs of their own, for a desktop and, with the
# NDK's toolchain file, for a phone or emulator. They build the same sources
# and the same FluidSynth settings the app does.
cmake_minimum_required(VERSION 3.22)
project(instrument-checks C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_C_STANDARD 11)
if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()
set(repo ${CMAKE_CURRENT_LIST_DIR}/../..)
set(cpp ${repo}/app/src/main/cpp)
add_subdirectory(${cpp}/instruments/fluidsynth fluidsynth)
find_package(Threads REQUIRED)

add_library(engine STATIC
        ${cpp}/AudioEngine.cpp ${cpp}/LatencyProbe.cpp ${cpp}/RtCheck.cpp ${cpp}/Peaks.cpp
        ${cpp}/MasteringMeter.cpp ${cpp}/WavFile.cpp ${cpp}/Timeline.cpp ${cpp}/EffectHost.cpp
        ${cpp}/Mixdown.cpp ${cpp}/Sampler.cpp ${cpp}/effects/BuiltinEffects.cpp
        ${cpp}/effects/tap/VocalTapEffects.cpp ${cpp}/effects/tap/TapDeEsserAdapter.c
        ${cpp}/effects/tap/TapTubeWarmthAdapter.c ${cpp}/mastering/libebur128/ebur128/ebur128.c
        ${cpp}/instruments/Instrument.cpp ${cpp}/instruments/FrozenInstrument.cpp ${cpp}/instruments/LiveKeys.cpp)
# The simulated audio device stands in for Oboe.
target_include_directories(engine PUBLIC ${repo}/tools/fakes ${cpp} ${cpp}/instruments
        PRIVATE ${cpp}/effects ${cpp}/effects/signalsmith ${cpp}/mastering/libebur128/ebur128/queue)
target_compile_options(engine PRIVATE -O2)
target_link_libraries(engine PUBLIC va-fluidsynth Threads::Threads ${CMAKE_DL_LIBS} m)
if(ANDROID)
    target_link_libraries(engine PUBLIC log)
endif()
foreach(check instrument_sanity instrument_mix_sanity keys_sanity starter_levels)
    add_executable(${check} ${repo}/tools/${check}.cpp)
    target_compile_options(${check} PRIVATE -O2)
    target_link_libraries(${check} PRIVATE engine)
endforeach()
