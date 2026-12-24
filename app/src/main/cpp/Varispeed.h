// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

// Sound read at any place and at any speed, forwards or backwards: what a pad
// turned up or down plays with, and what a finger on a record will.
//
// A windowed sinc over twelve frames to each side. Read faster than it was
// recorded, the window widens with the speed, so what would fold back over the
// top of the band is gone before it can. Reading allocates nothing.
class Varispeed {
public:
    static constexpr int kSide = 12;
    static constexpr int kFine = 512;        // places between two frames
    static constexpr double kMostWide = 4.0;  // two octaves up

    // Built on first use: call it once off the audio thread.
    static const Varispeed& get() {
        static const Varispeed one;
        return one;
    }

    // The interleaved stereo frame at pos of [0, frames), for reading on at
    // speed (its size counts, not its sign). Outside there is silence.
    inline void read(const float* stereo, int64_t frames, double pos, double speed, float& l, float& r) const {
        const double wide = std::clamp(std::fabs(speed), 1.0, kMostWide);
        const double step = kFine / wide;
        const auto first = static_cast<int64_t>(std::ceil(pos - kSide * wide));
        const auto last = static_cast<int64_t>(std::floor(pos + kSide * wide));
        float sl = 0.0f, sr = 0.0f;
        double at = (static_cast<double>(std::max<int64_t>(first, 0)) - pos) * step;
        for (int64_t i = std::max<int64_t>(first, 0), end = std::min(last, frames - 1); i <= end; ++i, at += step) {
            const double a = std::fabs(at);
            const int k = static_cast<int>(a);
            if (k >= kSide * kFine) continue;
            const float f = static_cast<float>(a - k);
            const float h = mTable[k] + f * (mTable[k + 1] - mTable[k]);
            sl += stereo[2 * i] * h;
            sr += stereo[2 * i + 1] * h;
        }
        const float level = static_cast<float>(1.0 / wide);
        l = sl * level;
        r = sr * level;
    }

private:
    Varispeed() : mTable(static_cast<size_t>(kSide) * kFine + 2, 0.0f) {
        constexpr double kPi = 3.14159265358979323846, kCut = 0.92, kBeta = 8.0;
        auto bessel = [](double x) {
            double sum = 1.0, term = 1.0;
            for (int k = 1; k < 40; ++k) { term *= (x / (2 * k)) * (x / (2 * k)); sum += term; }
            return sum;
        };
        for (int k = 0; k <= kSide * kFine; ++k) {
            const double t = static_cast<double>(k) / kFine, u = t / kSide;
            const double sinc = t == 0 ? kCut : std::sin(kPi * kCut * t) / (kPi * t);
            mTable[k] = static_cast<float>(sinc * bessel(kBeta * std::sqrt(std::max(0.0, 1 - u * u))) / bessel(kBeta));
        }
    }
    std::vector<float> mTable;
};
