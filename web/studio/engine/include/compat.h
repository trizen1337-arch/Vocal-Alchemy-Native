// Put in front of every C++ file: what bionic has and emscripten hasn't.
#pragma once
#ifdef __cplusplus
#include <sys/types.h>
#include <unistd.h>
#ifndef SYS_gettid
#define SYS_gettid 0
inline long syscall(long) { return 0; }  // only asked for this thread's number, to raise its priority
#endif
#endif
