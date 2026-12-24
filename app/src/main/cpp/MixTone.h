#pragma once

#include <array>
#include <cstdint>
#include <functional>
#include <string>
#include <vector>

// What a finished song, or a mix on its way to be one, sounds like as a whole:
// how loud, how much of each part of the range, how wide. Two of these are
// what matching one song to another goes by.
struct MixTone {
    // The bands of the Fine EQ (effects/LibraryEffects.h), two to an octave and
    // a half, from 25 Hz to 16 kHz.
    static constexpr int kBands = 15;
    static constexpr std::array<float, kBands> kHz = {25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 16000};
    static constexpr float kNone = -120.0f;

    // A stretch of three seconds.
    struct Stretch { float lufs = kNone, peakDb = kNone; };

    std::string error;  // empty when all of the below holds
    float lufs = kNone;
    float peakDb = kNone;  // of the samples
    float sideDb = kNone;  // the sides against the middle, over 200 Hz
    std::array<float, kBands> bandDb{};  // power in each band, quiet moments left out
    std::vector<Stretch> stretches;
    int64_t frames = 0;
    int sampleRate = 0;
};

// Reads the whole file. Offline only.
MixTone listenTo(const std::string& path, const std::function<bool()>& cancelled = {});
