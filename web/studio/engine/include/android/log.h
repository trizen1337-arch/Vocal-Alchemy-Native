#pragma once
#include <cstdio>
enum { ANDROID_LOG_INFO = 4, ANDROID_LOG_WARN = 5, ANDROID_LOG_ERROR = 6 };
// Nothing is logged for the people who use the site.
#ifdef WEB_LOG
#define __android_log_print(level, tag, ...) (std::fprintf(stderr, "[%s] ", tag), std::fprintf(stderr, __VA_ARGS__), std::fputc('\n', stderr))
#else
#define __android_log_print(level, tag, ...) ((void)(level), 0)
#endif
