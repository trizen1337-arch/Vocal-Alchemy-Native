# SPDX-License-Identifier: GPL-3.0-or-later
cmake_minimum_required(VERSION 3.16)
project(VaSpeakerExperiment LANGUAGES C CXX)
set(SPEEX ${CMAKE_CURRENT_SOURCE_DIR}/third_party/speexdsp)
add_library(va_speaker_speex STATIC
    ${SPEEX}/libspeexdsp/mdf.c
    ${SPEEX}/libspeexdsp/fftwrap.c
    ${SPEEX}/libspeexdsp/smallft.c)
target_compile_definitions(va_speaker_speex PRIVATE FLOATING_POINT USE_SMALLFT EXPORT=)
target_include_directories(va_speaker_speex SYSTEM PUBLIC ${SPEEX}/include ${SPEEX}/libspeexdsp)
set_target_properties(va_speaker_speex PROPERTIES POSITION_INDEPENDENT_CODE ON C_STANDARD 99)
add_library(va_speaker_cleanup STATIC speaker_cleanup.cpp calibrated_fir.cpp)
target_compile_features(va_speaker_cleanup PUBLIC cxx_std_17)
target_include_directories(va_speaker_cleanup PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(va_speaker_cleanup PUBLIC va_speaker_speex m)
set_target_properties(va_speaker_cleanup PROPERTIES POSITION_INDEPENDENT_CODE ON)
include(CTest)
if(BUILD_TESTING AND NOT ANDROID)
  add_executable(speaker_cleanup_tests test_speaker_cleanup.cpp)
  target_link_libraries(speaker_cleanup_tests PRIVATE va_speaker_cleanup)
  add_test(NAME speaker_cleanup_tests COMMAND speaker_cleanup_tests)
endif()
