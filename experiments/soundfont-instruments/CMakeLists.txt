cmake_minimum_required(VERSION 3.20)
project(va_instrument_experiment LANGUAGES CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
find_path(FLUID_INCLUDE_DIR fluidsynth.h REQUIRED)
find_library(FLUID_LIBRARY NAMES fluidsynth libfluidsynth.so.3 REQUIRED)
add_library(va_instrument STATIC Instrument.cpp)
target_include_directories(va_instrument PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}" PRIVATE "${FLUID_INCLUDE_DIR}")
target_link_libraries(va_instrument PUBLIC "${FLUID_LIBRARY}")
# Test data is generated separately; do not package a SoundFont or create
# FluidSynth audio/MIDI drivers from this target.
add_executable(va_instrument_test test.cpp)
target_include_directories(va_instrument_test PRIVATE "${FLUID_INCLUDE_DIR}")
target_link_libraries(va_instrument_test PRIVATE va_instrument)
