#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>

// What the singer hears of themselves, paced to the speaker.
//
// The input and output are two streams. The output's callback asks for exactly
// `frames` frames; the input hands over whatever it has finished capturing,
// which on a phone comes in its own bursts at its own phase: one output burst
// finds nothing, the next finds two. Passing that straight through, as the
// engine used to, plays a gap in one burst and throws half of the next away,
// which is the crackle of hearing yourself through the app. A pitch tracker
// downstream hears every one of those cuts as a new note.
//
// This keeps a short cushion of input between the two: every input frame goes
// in, exactly `frames` come out, in order, with nothing skipped or repeated
// while the cushion holds. When it runs dry (the input stalled, or its clock
// runs slow) it fades out instead of cutting, waits for a slightly deeper
// cushion, and fades back in. When it fills beyond what the jitter needs (the
// input's clock runs fast, or a stall came back as a burst), it skips the
// excess under a short crossfade, so the delay stays where it started.
//
// Callback thread only, fixed capacity, no allocation: reset() may be called
// from the control thread only while the streams are stopped.
class MonitorFifo {
public:
    static constexpr int kCapacity = 16384;  // stereo frames, ~340 ms at 48 kHz
    static constexpr int kFade = 64;         // frames, ~1.3 ms
    static constexpr int kMaxCushion = 4096; // beyond ~85 ms monitoring is no use anyway

    struct Stats {
        int64_t underruns = 0;  // times the cushion ran dry while playing
        int64_t skips = 0;      // times excess was skipped to hold the delay
        int64_t overflows = 0;  // input arrived with no room (should never happen)
        int cushion = 0;        // frames held back beyond one output burst
        int fill = 0;           // frames waiting right now
    };

    void reset() {
        mRead = mWrite = 0;
        mPriming = true;
        mFadeIn = 0;
        mCushion = 0;
        mMaxPush = 0;
        mMinFill = kCapacity;
        mMinFillPending = 0;
        mWindow = 0;
        mLastL = mLastR = 0.0f;
        mStats = Stats{};
    }

    int fill() const { return static_cast<int>(mWrite - mRead); }
    const Stats& stats() const { return mStats; }

    // Interleaved stereo in. Never blocks; a frame with no room drops the
    // oldest frame instead (counted), which only a callback that stopped
    // pulling for a third of a second could cause.
    void push(const float* stereo, int n) {
        if (n <= 0) return;
        mMaxPush = std::max(mMaxPush, n);
        const int room = kCapacity - fill();
        if (n > room) {
            mRead += n - room;
            ++mStats.overflows;
        }
        for (int i = 0; i < n; ++i) {
            const int64_t at = (mWrite + i) & kMask;
            mBuf[2 * at] = stereo[2 * i];
            mBuf[2 * at + 1] = stereo[2 * i + 1];
        }
        mWrite += n;
    }

    // Exactly `frames` interleaved stereo frames out.
    void pull(float* out, int frames) {
        if (frames <= 0) return;
        if (mPriming) {
            // The first cushion covers the input's own burst: with bursts of C
            // frames landing at their own phase, a pull can find up to C fewer
            // than it needs before the next one arrives.
            if (mCushion == 0) mCushion = std::min(kMaxCushion, std::max(0, mMaxPush - frames) + kFade);
            if (fill() < frames + mCushion) {
                std::fill(out, out + 2 * frames, 0.0f);
                mLastL = mLastR = 0.0f;
                return;
            }
            // Start at the newest audio the cushion allows, not the oldest: a
            // long wait must not become a long delay.
            mRead = mWrite - (frames + mCushion);
            mPriming = false;
            mFadeIn = kFade;
            mMinFill = kCapacity;
            mWindow = 0;
        }

        const int have = fill();
        if (have < frames) {
            // Dry: play what there is, fading out from it, then wait for a
            // deeper cushion. A fade is a dip; a cut is a click.
            int i = 0;
            for (; i < have; ++i) {
                const float g = have - i <= kFade ? static_cast<float>(have - i) / kFade : 1.0f;
                take(out, i, g * fadeInGain());
            }
            float l = mLastL, r = mLastR;
            for (; i < frames; ++i) {
                l *= 0.9f;
                r *= 0.9f;
                out[2 * i] = l;
                out[2 * i + 1] = r;
            }
            ++mStats.underruns;
            mCushion = std::min(kMaxCushion, mCushion + frames);
            mPriming = true;
            mLastL = mLastR = 0.0f;
            publish();
            return;
        }

        // Too deep for long enough: skip the excess under a crossfade. Looked
        // at once per window so ordinary jitter is never mistaken for drift.
        const int excess = mMinFillPending;
        mMinFillPending = 0;
        if (excess > 0 && have - excess >= frames + kFade && mFadeIn == 0) {
            const int64_t from = mRead;
            for (int i = 0; i < frames; ++i) {
                const int64_t a = (from + i) & kMask, b = (from + excess + i) & kMask;
                const float w = i < kFade ? static_cast<float>(i + 1) / kFade : 1.0f;
                out[2 * i] = mBuf[2 * a] * (1.0f - w) + mBuf[2 * b] * w;
                out[2 * i + 1] = mBuf[2 * a + 1] * (1.0f - w) + mBuf[2 * b + 1] * w;
            }
            mRead += excess + frames;
            ++mStats.skips;
            mLastL = out[2 * (frames - 1)];
            mLastR = out[2 * (frames - 1) + 1];
        } else {
            for (int i = 0; i < frames; ++i) take(out, i, fadeInGain());
        }

        // What was left after this pull is what the jitter actually needed.
        mMinFill = std::min(mMinFill, fill());
        mWindow += frames;
        if (mWindow >= kWindowFrames) {
            // Room for one more output burst of jitter is kept on top of the
            // cushion; anything that sat unused beyond it for a whole window
            // is delay nobody needs.
            const int spare = mMinFill - mCushion - frames;
            if (spare > kFade) mMinFillPending = spare;
            mMinFill = kCapacity;
            mWindow = 0;
        }
        publish();
    }

private:
    static constexpr int64_t kMask = kCapacity - 1;
    static constexpr int kWindowFrames = 24000;  // half a second at 48 kHz
    static_assert((kCapacity & (kCapacity - 1)) == 0, "power of two");

    float fadeInGain() {
        if (mFadeIn <= 0) return 1.0f;
        const float g = 1.0f - static_cast<float>(mFadeIn) / kFade;
        --mFadeIn;
        return g;
    }

    void take(float* out, int i, float g) {
        const int64_t at = mRead & kMask;
        mLastL = out[2 * i] = mBuf[2 * at] * g;
        mLastR = out[2 * i + 1] = mBuf[2 * at + 1] * g;
        ++mRead;
    }

    void publish() {
        mStats.cushion = mCushion;
        mStats.fill = fill();
    }

    std::array<float, static_cast<size_t>(kCapacity) * 2> mBuf{};
    int64_t mRead = 0, mWrite = 0;
    bool mPriming = true;
    int mFadeIn = 0;
    int mCushion = 0;
    int mMaxPush = 0;
    int mMinFill = kCapacity;
    int mMinFillPending = 0;
    int mWindow = 0;
    float mLastL = 0.0f, mLastR = 0.0f;
    Stats mStats;
};
