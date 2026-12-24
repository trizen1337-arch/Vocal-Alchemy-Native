#pragma once

#include <cstdint>
#include <string>

struct KeyGuess {
    bool found = false;
    int root = 0;        // 0 = C
    bool minor = false;
    float a4 = 440.0f;   // the A the music is tuned to
    float clear = 0.0f;  // lead over the next best unrelated key, 0..1
};

// The key of a stretch of a recording, meant for a beat. Which of the twelve
// notes sound, and how much, is compared with how much each is used in every
// major and minor key. Offline only: reads up to two minutes of the file.
KeyGuess findKey(const std::string& path, int64_t srcStart, int64_t length);
