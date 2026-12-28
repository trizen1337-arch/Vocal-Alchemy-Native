#pragma once

#include <algorithm>
#include <array>
#include <cmath>

// Keeps a stereo signal under full scale, where a speaker or a 16-bit file
// would cut the tops off flat. That cut is the fuzz of a voice that is too
// loud: a phone's microphone is turned up 16 dB, and somebody who raps right
// into it is far over.
//
// Below the ceiling it hands on every sample as it came, bit for bit. Over it,
// the whole signal is turned down, both sides alike, and let up again slowly.
//
// Live it looks nowhere ahead, so it adds no delay for the singer: the first
// top of a loud stretch is held at the ceiling for a moment, and what follows
// it is already turned down. Offline it may look ahead, and bends nothing.
//
// Fixed size, no allocation: the audio callback runs one.
class PeakGuard {
public:
    static constexpr float kCeiling = 0.989f;  // -0.1 dBFS
    static constexpr int kMostAhead = 256;

    explicit PeakGuard(int ahead = 0) : mAhead(std::clamp(ahead, 0, kMostAhead)) {}

    void rest() {
        mLine.fill(0.0f);
        mAt = 0;
        mGain = 1.0f;
        mSlope = 0.0f;
        mHold = 0;
    }
    // How many frames later the sound comes out.
    int ahead() const { return mAhead; }
    float gain() const { return mGain; }

    // In place, interleaved.
    void run(float* x, int frames) {
        for (int i = 0; i < frames; ++i) {
            float l = x[2 * i], r = x[2 * i + 1];
            const float top = std::max(std::fabs(l), std::fabs(r));
            if (top * mGain > kCeiling || (mAhead > 0 && top > kCeiling)) {
                const float want = kCeiling / top;
                if (mAhead == 0) {
                    mGain = want;
                } else if (want < mGain) {
                    // Down in a straight line, there when this frame comes out.
                    mSlope = std::max(mSlope, (mGain - want) / static_cast<float>(mAhead));
                }
                mTo = mHold > 0 ? std::min(mTo, want) : want;
                mHold = mAhead + kHold;
            }
            if (mAhead > 0) {
                const size_t at = static_cast<size_t>(mAt) * 2;
                std::swap(l, mLine[at]);
                std::swap(r, mLine[at + 1]);
                if (++mAt >= mAhead) mAt = 0;
            }
            if (mHold > 0) {
                --mHold;
                if (mAhead > 0 && mGain > mTo) {
                    mGain = std::max(mTo, mGain - mSlope);
                    if (mGain <= mTo) mSlope = 0.0f;
                }
            } else if (mGain < 1.0f) {
                mGain += kLetUp * (1.0f - mGain);
                if (mGain > 0.9999f) mGain = 1.0f;
            }
            if (mGain != 1.0f) {
                l = std::clamp(l * mGain, -kCeiling, kCeiling);
                r = std::clamp(r * mGain, -kCeiling, kCeiling);
            }
            x[2 * i] = l;
            x[2 * i + 1] = r;
        }
    }

private:
    // Longer than half a turn of the lowest bass, so that it isn't let up and
    // turned down again within one.
    static constexpr int kHold = 1440;          // 30 ms at 48 kHz
    static constexpr float kLetUp = 0.000139f;  // 150 ms

    int mAhead;
    int mAt = 0, mHold = 0;
    float mGain = 1.0f, mTo = 1.0f, mSlope = 0.0f;
    std::array<float, static_cast<size_t>(kMostAhead) * 2> mLine{};
};
