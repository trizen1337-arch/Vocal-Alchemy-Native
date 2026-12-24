#pragma once

#include <cstdint>
#include <string>

struct TempoGuess {
    bool found = false;
    float bpm = 0.0f;    // of a steady beat; half or double can be as right
    float clear = 0.0f;  // lead over the next unrelated tempo, 0..1
};

// The tempo of a stretch of a recording that keeps one, as a produced beat
// does. Anything that wanders, or has no rhythm, is not found. Offline only:
// reads up to two minutes of the file.
TempoGuess findTempo(const std::string& path, int64_t srcStart, int64_t length);
