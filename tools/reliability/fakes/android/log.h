#pragma once
#include <cstdio>
#define ANDROID_LOG_INFO 4
#define ANDROID_LOG_ERROR 6
#define ANDROID_LOG_FATAL 7
#define __android_log_print(prio, tag, ...) ((void)(prio), std::fprintf(stderr, __VA_ARGS__), std::fputc('\n', stderr))
