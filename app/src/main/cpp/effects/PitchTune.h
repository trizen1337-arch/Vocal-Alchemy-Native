// Vocal Alchemy live pitch correction.
//
// Copyright (C) 2026 Vocal Alchemy contributors
//
// This program is free software: you can redistribute it and/or modify it
// under the terms of the GNU General Public License as published by the Free
// Software Foundation, either version 3 of the License, or (at your option)
// any later version. It comes WITHOUT ANY WARRANTY; see the GNU General
// Public License, <https://www.gnu.org/licenses/>, for details.
//
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include <algorithm>
#include <cmath>
#include <initializer_list>
#include <iterator>
#include <vector>

// Notes of a scale, counted in semitones over its key, as a set.
constexpr unsigned scaleNotes(std::initializer_list<int> notes) {
    unsigned m = 0;
    for (int n : notes) m |= 1u << n;
    return m;
}

// Made to be sung through: the voice comes out a few milliseconds after it
// goes in. The sound is read back from a short line at a slightly different
// speed, which moves its pitch; when the reading point gets too close to the
// writing point, or too far from it, it steps by whole cycles of the voice,
// where the two sides look the same, under a short crossfade. Between notes,
// on consonants and on breath the speed is 1 and nothing is touched.
//
// So the voice wanders a little around being lateness() behind. Whenever it
// pauses it goes back to exactly that, and every phrase starts on time.
//
// The resonances of the voice move with the pitch. A correction is at most a
// tone and a half, mostly well under one, so that stays small.
//
// Pitch comes from a normalised autocorrelation (after McLeod's MPM) of the
// last 20 ms at a quarter of the rate, refined at the full rate, every 2.7 ms.
class PitchTune {
public:
    struct Settings {
        int key = 0;            // 0 = C
        int scale = 0;          // index into scaleMask()
        float speedMs = 40.0f;  // time to reach the note
        float amount = 1.0f;    // how much of the way
        float a4 = 440.0f;
    };

    static constexpr int kScales = 7;
    // Bit n: the note n semitones over the key belongs.
    static unsigned scaleMask(int scale) {
        static constexpr unsigned kMasks[kScales] = {
                0xFFF,  // every note
                scaleNotes({0, 2, 4, 5, 7, 9, 11}),  // major
                scaleNotes({0, 2, 3, 5, 7, 8, 10}),  // minor
                scaleNotes({0, 2, 4, 7, 9}),         // major pentatonic
                scaleNotes({0, 3, 5, 7, 10}),        // minor pentatonic
                scaleNotes({0, 3, 5, 6, 7, 10}),     // blues
                scaleNotes({0, 2, 3, 5, 7, 8, 11}),  // harmonic minor
        };
        return kMasks[scale < 0 || scale >= kScales ? 0 : scale];
    }

    // How far behind the voice comes out, in the middle: 3 ms.
    static int lateness(double rate) { return std::max(kTaps / 2 + 2, static_cast<int>(std::lround(rate * 0.003))); }

    // Allocates; everything after it is real-time safe.
    void init(float rate) {
        mRate = rate;
        mDec = std::max(1, static_cast<int>(std::lround(rate / 12000.0f)));
        mLowRate = rate / mDec;
        int size = 1;
        while (size < rate * 0.12f) size <<= 1;
        for (auto* ring : {&mLine[0], &mLine[1], &mFull}) ring->assign(size, 0.0f);
        mMask = size - 1;
        size = 1;
        while (size < mLowRate * 0.06f) size <<= 1;
        mLow.assign(size, 0.0f);
        mLowMask = size - 1;
        mWindow = static_cast<int>(mLowRate * 0.020f);
        mMinLag = std::max(4, static_cast<int>(mLowRate / 950.0f));
        mMaxLag = static_cast<int>(mLowRate / 65.0f);
        mNsdf.assign(mMaxLag + 2, 0.0f);
        mHop = std::max(32, static_cast<int>(rate * 0.0027f) / mDec * mDec);
        buildTable();
        mTiltCoef = 1.0f - std::exp(-2.0f * kPi * 250.0f / rate);
        mHp.highPass(65.0f, 0.707f, rate);
        mLp1.lowPass(1900.0f, 0.541f, rate);
        mLp2.lowPass(1900.0f, 1.307f, rate);
        reset();
    }

    void reset() {
        for (auto* ring : {&mLine[0], &mLine[1], &mFull, &mLow}) std::fill(ring->begin(), ring->end(), 0.0f);
        mHp.reset(); mLp1.reset(); mLp2.reset();
        mWrite = mLowWrite = 0;
        mTilt = 0.0f;
        mSinceHop = 0;
        mPeriod = mRate * 0.005f;
        mVoiced = false;
        mMisses = 0;
        mNote = -1;
        mShift = 0.0f;
        mRatio = mRatioGoal = 1.0f;
        std::fill(std::begin(mRecent), std::end(mRecent), 0.0f);
        mKnown = 0;
        mHeard = mTarget = 0.0f;
        mDelay = static_cast<float>(lateness(mRate));
        mFading = false;
        mStill = 0;
    }

    // The note being sung and the note it is brought to, as MIDI numbers with
    // cents behind the point; 0 when no note is being sung.
    float heard() const { return mHeard; }
    float target() const { return mTarget; }

    // In place or not. Both sides move as one: a voice in the middle stays there.
    void process(const float* inL, const float* inR, float* outL, float* outR, int n, const Settings& s) {
        for (int i = 0; i < n; ++i) {
            listen(inL[i], inR[i], s);
            read(outL[i], outR[i]);
            ++mWrite;
        }
    }

protected:
    // Takes in one sample and, every so often, a new look at the pitch.
    void listen(float l, float r, const Settings& s) {
        mLine[0][mWrite & mMask] = l;
        mLine[1][mWrite & mMask] = r;
        const float f = mLp2.run(mLp1.run(mHp.run(0.5f * (l + r))));
        mFull[mWrite & mMask] = f;
        // Leaning on the low end: a vowel that rings on the voice's second
        // harmonic must not pass for a voice an octave up.
        mTilt += (f - mTilt) * mTiltCoef;
        if (mWrite % mDec == 0) mLow[mLowWrite++ & mLowMask] = mTilt;
        if (++mSinceHop >= mHop) {
            mSinceHop = 0;
            hop(s);
        }
    }

    static constexpr int kTaps = 16, kPhases = 1024, kRecent = 5;
    static constexpr float kMaxShift = 3.0f;  // semitones
    static constexpr float kPi = 3.14159265358979f;

    struct Filter {
        float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0, z1 = 0, z2 = 0;
        void reset() { z1 = z2 = 0.0f; }
        float run(float x) {
            const float y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            if (std::fabs(z1) < 1e-20f) z1 = 0.0f;
            if (std::fabs(z2) < 1e-20f) z2 = 0.0f;
            return y;
        }
        void lowPass(float hz, float q, float rate) {
            const float w = 2.0f * kPi * hz / rate, c = std::cos(w), al = std::sin(w) / (2.0f * q), a0 = 1.0f + al;
            b1 = (1.0f - c) / a0; b0 = b2 = b1 * 0.5f; a1 = -2.0f * c / a0; a2 = (1.0f - al) / a0;
        }
        void highPass(float hz, float q, float rate) {
            const float w = 2.0f * kPi * hz / rate, c = std::cos(w), al = std::sin(w) / (2.0f * q), a0 = 1.0f + al;
            b0 = b2 = (1.0f + c) * 0.5f / a0; b1 = -2.0f * b0; a1 = -2.0f * c / a0; a2 = (1.0f - al) / a0;
        }
    };

    // Kaiser-windowed sinc, one row per fraction of a sample.
    void buildTable() {
        auto bessel = [](double x) {
            double sum = 1.0, term = 1.0;
            for (int k = 1; k < 30; ++k) { term *= (x / (2.0 * k)) * (x / (2.0 * k)); sum += term; }
            return sum;
        };
        mTable.resize(static_cast<size_t>(kPhases) * kTaps);
        for (int p = 0; p < kPhases; ++p) {
            double sum = 0.0, row[kTaps];
            for (int t = 0; t < kTaps; ++t) {
                const double x = t - (kTaps / 2 - 1) - static_cast<double>(p) / kPhases;
                const double e = x / (kTaps / 2);
                const double w = std::fabs(e) >= 1.0 ? 0.0 : bessel(6.0 * std::sqrt(1.0 - e * e)) / bessel(6.0);
                row[t] = (x == 0.0 ? 1.0 : std::sin(kPi * x) / (kPi * x)) * w;
                sum += row[t];
            }
            for (int t = 0; t < kTaps; ++t) mTable[static_cast<size_t>(p) * kTaps + t] = static_cast<float>(row[t] / sum);
        }
    }

    float at(const std::vector<float>& line, const float* row, long base) const {
        float y = 0.0f;
        for (int t = 0; t < kTaps; ++t) y += line[(base + t) & mMask] * row[t];
        return y;
    }

    void readAt(float delay, float& l, float& r) const {
        const float back = std::ceil(delay);
        int phase = static_cast<int>((back - delay) * kPhases + 0.5f);
        long base = mWrite - static_cast<long>(back) - (kTaps / 2 - 1);
        if (phase >= kPhases) { phase = 0; ++base; }
        const float* row = &mTable[static_cast<size_t>(phase) * kTaps];
        l = at(mLine[0], row, base);
        r = at(mLine[1], row, base);
    }

    float fadeFor(float step) const { return std::clamp(step * 0.7f, mRate * 0.0015f, mRate * 0.005f); }
    // Room for the interpolator, and for what a rising pitch eats up while a
    // crossfade is still running.
    static float floorDelay(float ratio, float fade) { return kTaps / 2 + 2.0f + std::max(0.0f, ratio - 1.0f) * fade; }
    // Whole cycles, at least 2.5 ms of them, so a high voice isn't all seams.
    float stepFor() const { return mPeriod * std::ceil(mRate * 0.0025f / mPeriod); }

    void read(float& l, float& r) {
        mRatio += (mRatioGoal - mRatio) * mRatioCoef;
        if (!mFading) {
            const float step = stepFor(), fade = fadeFor(step), low = floorDelay(std::max(mRatio, mRatioGoal), fade);
            const float jump = mDelay < low ? step : mDelay > low + 1.25f * step ? -step : 0.0f;
            const float home = static_cast<float>(lateness(mRate));
            if (mStill >= 3 && mRatio == 1.0f && mRatioGoal == 1.0f && mDelay != home) {
                mNext = home;
                mFading = true;
                mFade = 0.0f;
                mFadeStep = 1.0f / fade;
            } else if (jump != 0.0f) {
                mNext = mDelay + align(jump);
                if (mNext < low) mNext = mDelay + step;
                mFading = true;
                mFade = 0.0f;
                mFadeStep = 1.0f / fade;
            }
        }
        readAt(mDelay, l, r);
        const float move = 1.0f - mRatio;
        if (mFading) {
            float l2, r2;
            readAt(mNext, l2, r2);
            mFade += mFadeStep;
            const float x = std::min(mFade, 1.0f), w = x * x * (3.0f - 2.0f * x);
            l += (l2 - l) * w;
            r += (r2 - r) * w;
            mNext += move;
            if (mFade >= 1.0f) {
                mDelay = mNext;
                mFading = false;
                return;
            }
        }
        mDelay += move;
    }

    // The detector's cycle is a few milliseconds old; the wave itself says
    // exactly how far the next lookalike is.
    float align(float jump) const {
        if (!mVoiced) return jump;
        const long from = mWrite - static_cast<long>(mDelay);
        const int span = std::clamp(static_cast<int>(mPeriod), 64, 320);
        const int reach = std::max(2, static_cast<int>(std::fabs(jump) * 0.04f));
        const long back = std::lround(jump);
        float best = -1e30f, before = 0.0f, after = 0.0f, prev = 0.0f;
        int bestAt = 0;
        bool wantAfter = false;
        for (int d = -reach; d <= reach; ++d) {
            // Backwards from both reading points, over what is there for sure.
            float xy = 0.0f, yy = 1e-12f;
            for (int i = 0; i < span; ++i) {
                const float y = mFull[(from - back - d - i) & mMask];
                xy += mFull[(from - i) & mMask] * y;
                yy += y * y;
            }
            const float c = xy / std::sqrt(yy);
            if (wantAfter) { after = c; wantAfter = false; }
            if (c > best) { best = c; bestAt = d; before = d == -reach ? c : prev; wantAfter = true; after = c; }
            prev = c;
        }
        return static_cast<float>(back + bestAt) + parabola(before, best, after);
    }

    // Where between three neighbours the top is.
    static float parabola(float a, float b, float c) {
        const float d = a - 2.0f * b + c;
        return d < -1e-12f ? std::clamp(0.5f * (a - c) / d, -0.5f, 0.5f) : 0.0f;
    }

    // Finds the cycle in the last moment of voice, in samples; 0 for none.
    float findPeriod() {
        const long end = mLowWrite - 1;
        float e0 = 0.0f;
        for (int i = 0; i < mWindow; ++i) { const float v = mLow[(end - i) & mLowMask]; e0 += v * v; }
        const bool still = e0 / mWindow < 1e-6f;  // room, not voice
        mStill = still ? std::min(mStill + 1, 1000) : 0;
        if (still) return 0.0f;
        float eLag = e0;
        // Unrolled copies keep the inner loop free of masking.
        const int need = mWindow + mMaxLag + 1;
        for (int i = 0; i < need; ++i) mScratch[i] = mLow[(end - i) & mLowMask];
        for (int lag = 1; lag <= mMaxLag; ++lag) {
            const float in = mScratch[mWindow + lag - 1], out = mScratch[lag - 1];
            eLag += in * in - out * out;
            float xy = 0.0f;
            for (int i = 0; i < mWindow; ++i) xy += mScratch[i] * mScratch[i + lag];
            mNsdf[lag] = 2.0f * xy / (e0 + std::max(eLag, 0.0f) + 1e-12f);
        }
        int lag = 1;
        while (lag <= mMaxLag && mNsdf[lag] > 0.0f) ++lag;  // out of the hill at zero
        float top = 0.0f;
        for (int k = std::max(lag, mMinLag); k < mMaxLag; ++k) top = std::max(top, mNsdf[k]);
        if (top < (mVoiced ? 0.70f : 0.82f)) return 0.0f;
        int pick = 0;
        const float last = mVoiced ? mPeriod / mDec : 0.0f;
        for (int k = std::max(lag, mMinLag); k < mMaxLag; ++k) {
            if (mNsdf[k] < mNsdf[k - 1] || mNsdf[k] < mNsdf[k + 1]) continue;
            // A held note keeps its octave unless another is clearly better.
            const bool same = last > 0.0f && std::fabs(k - last) < 0.12f * last + 1.0f;
            if (same && mNsdf[k] > 0.85f * top) { pick = k; break; }
            if (!pick && mNsdf[k] > 0.93f * top) pick = k;
        }
        if (!pick) return 0.0f;
        const float coarse = (pick + parabola(mNsdf[pick - 1], mNsdf[pick], mNsdf[pick + 1])) * mDec;
        return refine(coarse);
    }

    // The same measure at the full rate, around the answer.
    float refine(float coarse) const {
        // Two cycles and a half: the shorter the look back, the fresher the answer.
        const int span = static_cast<int>(std::clamp(2.5f * coarse, mRate * 0.007f, mRate * 0.016f)), reach = mDec, mid = static_cast<int>(coarse + 0.5f);
        float v[2 * 8 + 3];
        const int r = std::min(reach, 8);
        int best = 0;
        for (int d = -r - 1; d <= r + 1; ++d) {
            float xy = 0.0f, yy = 1e-12f, xx = 0.0f;
            for (int i = 0; i < span; i += 2) {
                const float x = mFull[(mWrite - i) & mMask], y = mFull[(mWrite - i - mid - d) & mMask];
                xy += x * y;
                xx += x * x;
                yy += y * y;
            }
            v[d + r + 1] = 2.0f * xy / (xx + yy);
        }
        for (int k = 1; k <= 2 * r + 1; ++k) if (best == 0 || v[k] > v[best]) best = k;
        return mid + (best - r - 1) + parabola(v[best - 1], v[best], v[best + 1]);
    }

    int nearestNote(float pitch, const Settings& s) const {
        const unsigned mask = scaleMask(s.scale);
        auto belongs = [&](int note) { return (mask >> (((note - s.key) % 12 + 12) % 12)) & 1u; };
        int best = static_cast<int>(std::lround(pitch));
        float gap = 1e9f;
        for (int n = static_cast<int>(pitch) - 4; n <= static_cast<int>(pitch) + 5; ++n)
            if (belongs(n) && std::fabs(n - pitch) < gap) { gap = std::fabs(n - pitch); best = n; }
        // On the fence between two notes, stay where you are.
        if (mNote >= 0 && belongs(mNote) && std::fabs(mNote - pitch) < gap + 0.2f) return mNote;
        return best;
    }

    void hop(const Settings& s) {
        const float period = findPeriod();
        const float hopMs = 1000.0f * mHop / mRate;
        float goal = 0.0f, glideMs = 8.0f;
        if (period > 0.0f) {
            const float pitch = 69.0f + 12.0f * std::log2(mRate / period / std::max(s.a4, 1.0f));
            // A leap is a new note: nothing before it says where it is going.
            if (!mVoiced || std::fabs(pitch - mRecent[1]) > 1.5f) mKnown = 0;
            if (!mVoiced) std::fill(std::begin(mRecent), std::end(mRecent), pitch);
            for (int i = kRecent - 1; i > 0; --i) mRecent[i] = mRecent[i - 1];
            mRecent[0] = pitch;
            mKnown = std::min(mKnown + 1, kRecent);
            const float a = mRecent[0], b = mRecent[1], c = mRecent[2];
            const float steady = std::max(std::min(a, b), std::min(std::max(a, b), c));
            mVoiced = true;
            mMisses = 0;
            mPeriod = period;
            mNote = nearestNote(steady, s);
            glideMs = std::max(s.speedMs, 3.0f);
            // The estimate is as old as the middle of what it was made from.
            // Where the pitch is moving, a fast setting aims at where it is by
            // now; a slow one follows the note and not its movement anyway.
            float ahead = 0.0f;
            if (mKnown == kRecent) {
                const float slope = (2.0f * (mRecent[0] - mRecent[4]) + mRecent[1] - mRecent[3]) / (10.0f * hopMs);
                const float ageMs = 1000.0f / mRate * (0.5f * std::clamp(2.5f * period, mRate * 0.007f, mRate * 0.016f) + 0.5f * period)
                        + 1.5f * hopMs + glideMs;
                ahead = std::clamp(slope * ageMs, -0.6f, 0.6f) * std::exp(-(glideMs - 3.0f) / 25.0f);
            }
            goal = std::clamp(mNote - steady - ahead, -kMaxShift, kMaxShift);
            mHeard = steady;
            mTarget = steady + (mNote - steady) * s.amount;
        } else if (mVoiced && ++mMisses < 3) {
            return;  // one unclear moment inside a note is not its end
        } else {
            mVoiced = false;
            mNote = -1;
            mHeard = mTarget = 0.0f;
        }
        mShift += (goal - mShift) * (1.0f - std::exp(-hopMs / glideMs));
        if (std::fabs(mShift) < 1e-4f && goal == 0.0f) mShift = 0.0f;
        const float semis = mShift * s.amount;
        mRatioGoal = semis == 0.0f ? 1.0f : std::exp2(semis / 12.0f);
        if (mRatioGoal == 1.0f && std::fabs(mRatio - 1.0f) < 1e-5f) mRatio = 1.0f;
        mRatioCoef = 1.0f - std::exp(-3.0f / mHop);
    }

    float mRate = 48000.0f, mLowRate = 12000.0f;
    int mDec = 4, mWindow = 240, mMinLag = 12, mMaxLag = 184, mHop = 128;
    std::vector<float> mLine[2], mFull, mLow, mNsdf, mTable;
    float mScratch[1024] = {};
    long mMask = 0, mLowMask = 0, mWrite = 0, mLowWrite = 0;
    int mSinceHop = 0, mMisses = 0, mNote = -1, mKnown = 0;
    Filter mHp, mLp1, mLp2;
    float mPeriod = 240.0f, mRecent[kRecent] = {}, mShift = 0.0f, mTilt = 0.0f, mTiltCoef = 0.03f;
    float mRatio = 1.0f, mRatioGoal = 1.0f, mRatioCoef = 0.02f;
    float mDelay = 16.0f, mNext = 0.0f, mFade = 0.0f, mFadeStep = 0.0f;
    float mHeard = 0.0f, mTarget = 0.0f;
    bool mVoiced = false, mFading = false;
    int mStill = 0;  // looks at the pitch since there was anything to hear
};
