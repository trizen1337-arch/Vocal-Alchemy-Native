/* FluidSynth's configuration in Vocal Alchemy: the synthesizer and its SF2
 * loader. No audio or MIDI driver, shell, network, plugin host, sndfile or
 * DLS loader, and one thread. Used for Android and for the desktop checks. */
#ifndef CONFIG_H
#define CONFIG_H

#define HAVE_ERRNO_H 1
#define HAVE_FCNTL_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_LIMITS_H 1
#define HAVE_MATH_H 1
#define HAVE_PTHREAD_H 1
#define HAVE_SIGNAL_H 1
#define HAVE_STDARG_H 1
#define HAVE_STDINT_H 1
#define HAVE_STDIO_H 1
#define HAVE_STDLIB_H 1
#define HAVE_STRINGS_H 1
#define HAVE_STRING_H 1
#define HAVE_SYS_MMAN_H 1
#define HAVE_SYS_STAT_H 1
#define HAVE_SYS_TIME_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_UNISTD_H 1
#define STDC_HEADERS 1

#define PACKAGE "fluidsynth"

/* All voices in single precision, as a phone wants it. */
#define WITH_FLOAT 1
#define SUPPORTS_VLA 1

#define HAVE_SINF 1
#define HAVE_COSF 1
#define HAVE_FABSF 1
#define HAVE_POWF 1
#define HAVE_SQRTF 1
#define HAVE_LOGF 1
#define HAVE_SOCKLEN_T 1

#define OSAL_cpp11 1
#define HAVE_CXX_FILESYSTEM 1

#endif
