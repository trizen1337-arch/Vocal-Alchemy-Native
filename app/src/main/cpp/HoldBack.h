#pragma once

#include <algorithm>
#include <cstring>
#include <vector>

// Holds stereo sound back by a number of frames, so that it lines up with
// something that takes that long to come out. The number may change while it
// plays; it then moves over to the new place under a short crossfade.
//
// Allocates when made and never again. Held back by nothing it hands on every
// sample as it came, bit for bit.
class HoldBack {
public:
    // 85 ms at 48 kHz: far more than any chain of effects needs.
    static constexpr int kMost = 4095;

    void prepare() {
        mLine.assign(static_cast<size_t>(kSize) * 2, 0.0f);
        rest();
    }
    void rest() {
        std::fill(mLine.begin(), mLine.end(), 0.0f);
        mAt = 0;
        mNow = mNext = 0;
        mFade = 0;
    }
    int now() const { return mNext; }

    // Without a crossfade, for a place that never changes.
    void set(int frames) { mNow = mNext = std::clamp(frames, 0, kMost); mFade = 0; }

    // In place, interleaved.
    void run(float* x, int frames, int want) {
        want = std::clamp(want, 0, kMost);
        for (int done = 0; done < frames;) {
            const int n = std::min(frames - done, kStep);
            step(x + 2 * done, n, want);
            done += n;
        }
    }

private:
    static constexpr int kSize = 8192, kMask = kSize - 1, kStep = 1024, kFadeFrames = 480;

    void step(float* x, int n, int want) {
        for (int i = 0; i < n; ++i) {
            const size_t at = static_cast<size_t>((mAt + i) & kMask) * 2;
            mLine[at] = x[2 * i];
            mLine[at + 1] = x[2 * i + 1];
        }
        if (mFade == 0 && want != mNow) {
            mNext = want;
            mFade = kFadeFrames;
        }
        if (mFade > 0 || mNow > 0) {
            for (int i = 0; i < n; ++i) {
                const size_t a = static_cast<size_t>((mAt + i - mNow) & kMask) * 2;
                float l = mLine[a], r = mLine[a + 1];
                if (mFade > 0) {
                    const size_t b = static_cast<size_t>((mAt + i - mNext) & kMask) * 2;
                    const float w = 1.0f - static_cast<float>(--mFade) / kFadeFrames;
                    l += (mLine[b] - l) * w;
                    r += (mLine[b + 1] - r) * w;
                    if (mFade == 0) mNow = mNext;
                }
                x[2 * i] = l;
                x[2 * i + 1] = r;
            }
        }
        mAt = (mAt + n) & kMask;
    }

    std::vector<float> mLine;
    int mAt = 0;
    int mNow = 0, mNext = 0, mFade = 0;
};
