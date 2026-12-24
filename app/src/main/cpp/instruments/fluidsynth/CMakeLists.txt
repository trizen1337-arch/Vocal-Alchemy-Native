# FluidSynth 2.6.4 as Vocal Alchemy builds it: see build-config/config.h for
# what is left out and NOTICE.md for where it comes from. The upstream sources
# are unmodified. The same list builds the desktop checks.
file(STRINGS ${CMAKE_CURRENT_LIST_DIR}/sources.txt VA_FLUID_SOURCES)
list(TRANSFORM VA_FLUID_SOURCES PREPEND ${CMAKE_CURRENT_LIST_DIR}/)
add_library(va-fluidsynth STATIC ${VA_FLUID_SOURCES})
target_compile_features(va-fluidsynth PRIVATE cxx_std_17 c_std_11)
target_include_directories(va-fluidsynth PUBLIC
        ${CMAKE_CURRENT_LIST_DIR}/build-config ${CMAKE_CURRENT_LIST_DIR}/include)
target_include_directories(va-fluidsynth PRIVATE
        ${CMAKE_CURRENT_LIST_DIR}/src ${CMAKE_CURRENT_LIST_DIR}/src/drivers
        ${CMAKE_CURRENT_LIST_DIR}/src/synth ${CMAKE_CURRENT_LIST_DIR}/src/rvoice
        ${CMAKE_CURRENT_LIST_DIR}/src/midi ${CMAKE_CURRENT_LIST_DIR}/src/utils
        ${CMAKE_CURRENT_LIST_DIR}/src/sfloader ${CMAKE_CURRENT_LIST_DIR}/src/bindings
        ${CMAKE_CURRENT_LIST_DIR}/gcem/include)
target_compile_options(va-fluidsynth PRIVATE -O2 -w -fvisibility=hidden)
set_target_properties(va-fluidsynth PROPERTIES POSITION_INDEPENDENT_CODE ON)
# As upstream builds this one file.
set_source_files_properties(${CMAKE_CURRENT_LIST_DIR}/src/rvoice/fluid_iir_filter_impl.cpp
        PROPERTIES COMPILE_OPTIONS "-fno-math-errno;-ffast-math")
