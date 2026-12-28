// PAW built-in effects: 3-band EQ, compressor, stereo delay, reverb,
// chorus, noise gate, peak limiter, resonant filter.
//
// Copyright (C) 2026 PAW contributors
//
// This program is free software: you can redistribute it and/or modify it
// under the terms of the GNU General Public License as published by the Free
// Software Foundation, either version 3 of the License, or (at your option)
// any later version.
//
// This program is distributed in the hope that it will be useful, but WITHOUT
// ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
// FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
// more details. You should have received a copy of the GNU General Public
// License along with this program. If not, see <https://www.gnu.org/licenses/>.
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include "BuiltinEffects.h"
#include "PitchTune.h"
#include "VoiceGrains.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <type_traits>
#include <vector>
#include <iterator>
#include <initializer_list>
#include <new>
#include <utility>

namespace {

constexpr float kPi = 3.14159265358979f;
constexpr float kTwoPi = 6.28318530717959f;
constexpr float kSqrt2 = 1.41421356237309f;

// run() is chopped into chunks this long; parameters are re-smoothed once per
// chunk (0.67 ms at 48 kHz) and, where a jump would be audible, ramped per
// sample across it. Keeps glide times independent of the host's block size.
constexpr unsigned long kChunk = 32;
constexpr float kSmoothSec = 0.01f;

// Denormals cost hundreds of cycles on some ARM cores; snap filter and delay
// state to zero once it stops mattering.
constexpr float kTiny = 1e-20f;

inline float flush(float v) {
    return (v > -kTiny && v < kTiny) ? 0.0f : v;
}

inline float clampf(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

inline float dbToGain(float db) {
    return std::pow(10.0f, db * 0.05f);
}

// Fractional read from a circular line of `len` frames whose next write goes to
// `write`. `d` is the delay in samples and must be >= 1 and <= len - 2, so the
// interpolated pair never straddles the write cursor.
inline float tapLine(const float* buf, unsigned long len, unsigned long write, float d) {
    const unsigned long di = static_cast<unsigned long>(d);
    const float frac = d - static_cast<float>(di);
    unsigned long i0 = write + len - di;
    if (i0 >= len) i0 -= len;
    const unsigned long i1 = i0 == 0 ? len - 1 : i0 - 1;
    return buf[i0] + (buf[i1] - buf[i0]) * frac;
}

inline unsigned long wrapInc(unsigned long i, unsigned long len) {
    return i + 1 == len ? 0 : i + 1;
}

// One-pole smoother stepped once per chunk. Callers that need sample-accurate
// motion take value() before step() and ramp between the two.
class Smooth {
public:
    void configure(float coeff) { mCoeff = coeff; }
    void snap(float v) { mValue = v; }
    float value() const { return mValue; }

    float step(float target) {
        mValue = target + mCoeff * (mValue - target);
        return mValue;
    }

private:
    float mValue = 0.0f;
    float mCoeff = 0.0f;
};

// One smoother's way through a chunk, a sample at a time. Standing still it adds
// nothing, so a setting nobody touches stays exact.
struct Slide {
    float at, by;
    Slide(Smooth& s, float target, unsigned long n) : at(s.value()) { by = (s.step(target) - at) / static_cast<float>(n); }
    // The same for a setting in dB, as the gain it stands for.
    static Slide gain(Smooth& s, float target, unsigned long n) {
        Slide out(s, target, n);
        const float from = dbToGain(out.at);
        out.by = (dbToGain(s.value()) - from) / static_cast<float>(n);
        out.at = from;
        return out;
    }
    float next() { return at += by; }
};

// RBJ cookbook biquad, transposed direct form II, state for two channels.
// Coefficients are normalised by division so a 0 dB setting yields b == a and
// therefore bit-exact unity gain. New coefficients are reached in a straight
// line over a chunk, since a filter switched between two settings ticks: all the
// way between two stable filters is stable too. The first ones after reset()
// count at once.
struct Biquad {
    float mB0 = 1.0f, mB1 = 0.0f, mB2 = 0.0f, mA1 = 0.0f, mA2 = 0.0f;
    float mZ1[2] = {0.0f, 0.0f};
    float mZ2[2] = {0.0f, 0.0f};
    float mTo[5] = {}, mBy[5] = {};
    unsigned mLeft = 0;
    bool mFresh = true;

    void reset() {
        mZ1[0] = mZ1[1] = mZ2[0] = mZ2[1] = 0.0f;
        if (mLeft > 0) land();
        mFresh = true;
    }

    // Both channels share the coefficients; the first one moves them on.
    inline float process(int ch, float x) {
        if (mLeft > 0 && ch == 0) glide();
        // A cut at 20 Hz keeps two large numbers that nearly cancel, and rounding
        // them down one at a time can leave it humming at -400 dB for good.
        if (x == 0.0f && std::fabs(mZ1[ch]) < 1e-15f && std::fabs(mZ2[ch]) < 1e-15f) mZ1[ch] = mZ2[ch] = 0.0f;
        const float y = mB0 * x + mZ1[ch];
        mZ1[ch] = flush(mB1 * x - mA1 * y + mZ2[ch]);
        mZ2[ch] = flush(mB2 * x - mA2 * y);
        return y;
    }

    void setLowShelf(float freq, float gainDb, float rate) {
        const float A = std::pow(10.0f, gainDb * 0.025f);
        const float w0 = 2.0f * kPi * freq / rate;
        const float cw = std::cos(w0);
        const float alpha = std::sin(w0) * 0.5f * kSqrt2;  // shelf slope S = 1
        const float beta = 2.0f * std::sqrt(A) * alpha;
        const float ap1 = A + 1.0f, am1 = A - 1.0f;
        normalise(A * (ap1 - am1 * cw + beta),
                  2.0f * A * (am1 - ap1 * cw),
                  A * (ap1 - am1 * cw - beta),
                  ap1 + am1 * cw + beta,
                  -2.0f * (am1 + ap1 * cw),
                  ap1 + am1 * cw - beta);
    }

    void setHighShelf(float freq, float gainDb, float rate) {
        const float A = std::pow(10.0f, gainDb * 0.025f);
        const float w0 = 2.0f * kPi * freq / rate;
        const float cw = std::cos(w0);
        const float alpha = std::sin(w0) * 0.5f * kSqrt2;
        const float beta = 2.0f * std::sqrt(A) * alpha;
        const float ap1 = A + 1.0f, am1 = A - 1.0f;
        normalise(A * (ap1 + am1 * cw + beta),
                  -2.0f * A * (am1 + ap1 * cw),
                  A * (ap1 + am1 * cw - beta),
                  ap1 - am1 * cw + beta,
                  2.0f * (am1 - ap1 * cw),
                  ap1 - am1 * cw - beta);
    }

    void setPeaking(float freq, float gainDb, float q, float rate) {
        const float A = std::pow(10.0f, gainDb * 0.025f);
        const float w0 = 2.0f * kPi * freq / rate;
        const float cw = std::cos(w0);
        const float alpha = std::sin(w0) / (2.0f * q);
        normalise(1.0f + alpha * A, -2.0f * cw, 1.0f - alpha * A,
                  1.0f + alpha / A, -2.0f * cw, 1.0f - alpha / A);
    }

    void setCut(bool high, float freq, float rate) {  // Butterworth, 12 dB an octave
        const float w0 = 2.0f * kPi * freq / rate;
        const float cw = std::cos(w0);
        const float alpha = std::sin(w0) * 0.5f * kSqrt2;
        const float one = high ? 1.0f - cw : 1.0f + cw;  // high cut, or low cut
        normalise(0.5f * one, high ? one : -one, 0.5f * one, 1.0f + alpha, -2.0f * cw, 1.0f - alpha);
    }

private:
    void land() {
        mB0 = mTo[0]; mB1 = mTo[1]; mB2 = mTo[2]; mA1 = mTo[3]; mA2 = mTo[4];
        mLeft = 0;
    }
    void glide() {
        if (--mLeft == 0) { land(); return; }
        mB0 += mBy[0]; mB1 += mBy[1]; mB2 += mBy[2]; mA1 += mBy[3]; mA2 += mBy[4];
    }
    void normalise(float b0, float b1, float b2, float a0, float a1, float a2) {
        const float to[5] = {b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
        const float at[5] = {mB0, mB1, mB2, mA1, mA2};
        for (int i = 0; i < 5; ++i) {
            mTo[i] = to[i];
            mBy[i] = (to[i] - at[i]) / static_cast<float>(kChunk);
        }
        mLeft = kChunk;
        if (mFresh) { land(); mFresh = false; }
    }
};

// Two-pole cut that can be off altogether, at the end of its control's range.
// It comes and goes over a few milliseconds.
struct Cut {
    Biquad f;
    float mix = 0.0f, by = 0.0f;
    bool on = false, fresh = true;

    void reset() { f.reset(); mix = 0.0f; on = false; fresh = true; }
    // Off, the last frequency stays, for the fade.
    void set(bool wanted, bool high, float hz, float rate) {
        if (wanted) {
            if (!on && mix == 0.0f) f.reset();
            f.setCut(high, hz, rate);
        }
        turn(wanted, rate);
    }
    void turn(bool wanted, float rate) {
        on = wanted;
        by = 1.0f / (kSmoothSec * rate);
        if (fresh) { mix = on ? 1.0f : 0.0f; fresh = false; }
    }
    inline float process(int ch, float x) {
        if (ch == 0 && mix != (on ? 1.0f : 0.0f)) mix = clampf(mix + (on ? by : -by), 0.0f, 1.0f);
        if (mix == 0.0f) return x;
        const float y = f.process(ch, x);
        return mix == 1.0f ? y : x + mix * (y - x);
    }
};

// The four audio ports every built-in ends with, fetched in one go. A unit the
// host has not fully connected yields the null object, so run() bails on one
// test.
struct AudioPorts {
    const float* inL = nullptr;
    const float* inR = nullptr;
    float* outL = nullptr;
    float* outR = nullptr;

    bool connected() const { return inL && inR && outL && outR; }
};

// Shared plumbing: port pointers, sample rate, smoothing coefficient, and the
// "snap parameters on the first run after activate" flag (connect_port may
// arrive either side of activate, so targets are only readable in run()).
template <unsigned long N>
struct EffectBase {
    static constexpr unsigned long kPortCount = N;
    // Audio ports are the last four of every built-in: In L/R, Out L/R.
    static constexpr unsigned long kFirstAudioPort = N - 4;

    LADSPA_Data* mPort[N] = {};
    float mRate = 48000.0f;
    float mSmoothCoeff = 0.0f;
    bool mSnap = true;

    void initBase(float rate) {
        mRate = rate;
        mSmoothCoeff = std::exp(-static_cast<float>(kChunk) / (kSmoothSec * rate));
    }

    float ctl(unsigned long port) const { return mPort[port] ? *mPort[port] : 0.0f; }

    AudioPorts ports() const {
        AudioPorts p;
        for (unsigned long i = kFirstAudioPort; i < N; ++i)
            if (!mPort[i]) return p;
        p.inL = mPort[kFirstAudioPort];
        p.inR = mPort[kFirstAudioPort + 1];
        p.outL = mPort[kFirstAudioPort + 2];
        p.outR = mPort[kFirstAudioPort + 3];
        return p;
    }

    // One-pole coefficient for a time constant in milliseconds. Attack,
    // release and detector ballistics across three effects are all this.
    float ballistic(float ms) const { return std::exp(-1000.0f / (ms * mRate)); }

    // Parameter smoothers start settled on the first run after activate rather
    // than gliding up from zero, which would fade every effect in.
    void snapAll(std::initializer_list<std::pair<Smooth*, float>> targets) {
        if (!mSnap) return;
        for (const auto& [smooth, value] : targets) smooth->snap(value);
        mSnap = false;
    }
};

/*** 3-band EQ *************************************************************/

constexpr float kLowShelfHz = 200.0f;
constexpr float kHighShelfHz = 4000.0f;
constexpr float kMidQ = 1.0f;
constexpr float kMaxEqDb = 24.0f;

struct Eq3 : EffectBase<8> {
    enum Port { kLowDb, kMidDb, kMidHz, kHighDb, kInL, kInR, kOutL, kOutR };

    Biquad mLow, mMid, mHigh;
    Smooth mLowDb, mMidDb, mMidHz, mHighDb;
    // Sentinel forces a coefficient update on the first chunk.
    float mSetLowDb = 1e30f, mSetMidDb = 1e30f, mSetMidHz = 1e30f, mSetHighDb = 1e30f;

    bool init(float rate) {
        initBase(rate);
        mLowDb.configure(mSmoothCoeff);
        mMidDb.configure(mSmoothCoeff);
        mMidHz.configure(mSmoothCoeff);
        mHighDb.configure(mSmoothCoeff);
        return true;
    }

    void activate() {
        mLow.reset();
        mMid.reset();
        mHigh.reset();
        mSetLowDb = mSetMidDb = mSetMidHz = mSetHighDb = 1e30f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;

        const float maxHz = 0.45f * mRate;
        const float lowTarget = clampf(ctl(kLowDb), -kMaxEqDb, kMaxEqDb);
        const float midTarget = clampf(ctl(kMidDb), -kMaxEqDb, kMaxEqDb);
        const float hzTarget = clampf(ctl(kMidHz), 30.0f, maxHz);
        const float highTarget = clampf(ctl(kHighDb), -kMaxEqDb, kMaxEqDb);
        snapAll({{&mLowDb, lowTarget},
                 {&mMidDb, midTarget},
                 {&mMidHz, hzTarget},
                 {&mHighDb, highTarget}});

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);

            // Coefficients update at chunk rate off smoothed gains; only the
            // filters whose setting moved are recomputed.
            const float lowDb = mLowDb.step(lowTarget);
            const float midDb = mMidDb.step(midTarget);
            const float midHz = mMidHz.step(hzTarget);
            const float highDb = mHighDb.step(highTarget);
            if (lowDb != mSetLowDb) {
                mLow.setLowShelf(kLowShelfHz, lowDb, mRate);
                mSetLowDb = lowDb;
            }
            if (midDb != mSetMidDb || midHz != mSetMidHz) {
                mMid.setPeaking(midHz, midDb, kMidQ, mRate);
                mSetMidDb = midDb;
                mSetMidHz = midHz;
            }
            if (highDb != mSetHighDb) {
                mHigh.setHighShelf(kHighShelfHz, highDb, mRate);
                mSetHighDb = highDb;
            }

            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i];
                const float r = io.inR[i];
                const float yl = mHigh.process(0, mMid.process(0, mLow.process(0, l)));
                const float yr = mHigh.process(1, mMid.process(1, mLow.process(1, r)));
                io.outL[i] = yl;
                io.outR[i] = yr;
            }
            done += n;
        }
    }
};

/*** Compressor ************************************************************/

struct Comp : EffectBase<10> {
    enum Port {
        kThreshDb, kRatio, kAttackMs, kReleaseMs, kMakeupDb, kHolding, kInL, kInR, kOutL, kOutR
    };

    float mEnv = 0.0f;  // linear peak envelope of the stereo max
    Smooth mThresh, mRatioS, mMakeup;
    float mSetAttack = -1.0f, mSetRelease = -1.0f;
    float mAttackCoeff = 0.0f, mReleaseCoeff = 0.0f;

    bool init(float rate) {
        initBase(rate);
        mThresh.configure(mSmoothCoeff);
        mRatioS.configure(mSmoothCoeff);
        mMakeup.configure(mSmoothCoeff);
        return true;
    }

    void activate() {
        mEnv = 0.0f;
        mSetAttack = mSetRelease = -1.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;

        const float threshTarget = clampf(ctl(kThreshDb), -60.0f, 0.0f);
        const float ratioTarget = clampf(ctl(kRatio), 1.0f, 16.0f);
        const float attackMs = clampf(ctl(kAttackMs), 0.1f, 500.0f);
        const float releaseMs = clampf(ctl(kReleaseMs), 1.0f, 5000.0f);
        const float makeupTarget = clampf(ctl(kMakeupDb), 0.0f, 24.0f);
        snapAll({{&mThresh, threshTarget}, {&mRatioS, ratioTarget}, {&mMakeup, makeupTarget}});
        if (attackMs != mSetAttack) {
            mAttackCoeff = ballistic(attackMs);
            mSetAttack = attackMs;
        }
        if (releaseMs != mSetRelease) {
            mReleaseCoeff = ballistic(releaseMs);
            mSetRelease = releaseMs;
        }
        float least = 1.0f;  // the most it turned down, without the makeup

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            Slide thresh = Slide::gain(mThresh, threshTarget, n), ratio(mRatioS, ratioTarget, n);
            Slide makeup = Slide::gain(mMakeup, makeupTarget, n);

            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i];
                const float r = io.inR[i];
                const float det = std::fmax(std::fabs(l), std::fabs(r));
                const float coeff = det > mEnv ? mAttackCoeff : mReleaseCoeff;
                mEnv = flush(det + coeff * (mEnv - det));

                // At ratio 1:1 slope is 0 and pow(x, -0) is exactly 1, so the
                // straight-wire case stays bit-exact.
                const float from = thresh.next(), slope = 1.0f - 1.0f / ratio.next();
                float g = makeup.next();
                if (mEnv > from) {
                    const float held = std::pow(mEnv / from, -slope);
                    least = std::fmin(least, held);
                    g *= held;
                }
                io.outL[i] = l * g;
                io.outR[i] = r * g;
            }
            done += n;
        }
        if (mPort[kHolding]) *mPort[kHolding] = -20.0f * std::log10(least);
    }
};

/*** Delay *****************************************************************/

constexpr float kMaxDelaySec = 2.0f;
constexpr float kMaxFeedback = 0.95f;  // guarantees the tail decays

// The last four came later, after the ones old songs have saved: at their
// defaults they aren't there. The cuts shape what is heard of the echoes and
// not what goes round again, so each repeat has the colour of the first.
//
// Spread makes the echoes wide without leaning to a side or thinning out in
// mono: a second, slightly later tap is added on the left and taken off on
// the right, so it is gone when the two are summed.
//
// With Bounce the repeats change sides instead, first left, then right, each
// one Feedback quieter than the last, and Spread is how far out they go.
constexpr float kDelayLowCutHz = 20.0f;     // as low as the control goes: off
constexpr float kDelayHighCutHz = 20000.0f;  // as high as it goes: off
constexpr float kDelaySpreadSec = 0.011f;
constexpr float kDelayFadeSec = 0.03f;

struct Delay : EffectBase<11> {
    enum Port { kTimeMs, kFeedbackPct, kMixPct, kLowCutHz, kHighCutHz, kSpreadPct, kBounce, kInL, kInR, kOutL, kOutR };

    float* mBuf = nullptr;  // two channels, mLen frames each, laid end to end
    unsigned long mLen = 0;
    unsigned long mWrite = 0;
    Smooth mFb, mMix, mSpread, mBounce;
    // Another time is another place to read from: the echoes fade over to it.
    // Sliding there would play them faster or slower on the way.
    float mTap = 1.0f, mNext = 1.0f, mOver = 0.0f;  // mOver runs 0..1 while it changes
    Cut mLowCut, mHighCut;
    float mSetLow = -1.0f, mSetHigh = -1.0f;

    ~Delay() { delete[] mBuf; }

    bool init(float rate) {
        initBase(rate);
        mFb.configure(mSmoothCoeff);
        mMix.configure(mSmoothCoeff);
        mSpread.configure(mSmoothCoeff);
        mBounce.configure(mSmoothCoeff);
        mLen = static_cast<unsigned long>(kMaxDelaySec * rate) + 8;
        mBuf = new (std::nothrow) float[mLen * 2];
        if (!mBuf) return false;
        std::memset(mBuf, 0, sizeof(float) * mLen * 2);
        return true;
    }

    void activate() {
        std::memset(mBuf, 0, sizeof(float) * mLen * 2);
        mWrite = 0;
        mOver = 0.0f;
        mLowCut.reset();
        mHighCut.reset();
        mSetLow = mSetHigh = -1.0f;
        mSnap = true;
    }

    void cut(Cut& f, float& set, bool high, float hz) {
        if (set == hz) return;
        f.set(high ? hz < kDelayHighCutHz : hz > kDelayLowCutHz, high, std::min(hz, 0.45f * mRate), mRate);
        set = hz;
    }

    inline float tap(const float* buf, float d) const {
        return tapLine(buf, mLen, mWrite, d);
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected() || !mBuf) return;

        const float maxDelay = static_cast<float>(mLen - 2);
        const float delayTarget =
                clampf(ctl(kTimeMs) * 0.001f * mRate, 1.0f, maxDelay);
        const float fbTarget = clampf(ctl(kFeedbackPct) * 0.01f, 0.0f, kMaxFeedback);
        const float mixTarget = clampf(ctl(kMixPct) * 0.01f, 0.0f, 1.0f);
        const float spreadTarget = clampf(ctl(kSpreadPct) * 0.01f, 0.0f, 1.0f);
        const float bounceTarget = ctl(kBounce) >= 0.5f ? 1.0f : 0.0f;
        if (mSnap) mTap = mNext = delayTarget;
        snapAll({{&mFb, fbTarget}, {&mMix, mixTarget}, {&mSpread, spreadTarget}, {&mBounce, bounceTarget}});
        cut(mLowCut, mSetLow, false, clampf(ctl(kLowCutHz), kDelayLowCutHz, 2000.0f));
        cut(mHighCut, mSetHigh, true, clampf(ctl(kHighCutHz), 500.0f, kDelayHighCutHz));
        const float overInc = 1.0f / (kDelayFadeSec * mRate);

        float* bufL = mBuf;
        float* bufR = mBuf + mLen;

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            // Everything ramps per sample: a stepped mix or feedback zippers.
            Slide back(mFb, fbTarget, n), wet(mMix, mixTarget, n), wide(mSpread, spreadTarget, n), turns(mBounce, bounceTarget, n);

            for (unsigned long i = done; i < done + n; ++i) {
                const float fb = back.next(), mix = wet.next(), spread = wide.next();
                float bounce = turns.next();
                if (std::fabs(bounce - bounceTarget) < 1e-4f) bounce = bounceTarget;
                if (mOver == 0.0f && mTap != delayTarget) { mNext = delayTarget; mOver = overInc; }

                const float l = io.inL[i];
                const float r = io.inR[i];
                float wl = tap(bufL, mTap);
                float wr = tap(bufR, mTap);
                float ol = 0.0f, orr = 0.0f;  // the second, later pair for Spread
                const bool side = spread > 1e-4f && bounce < 1.0f;
                const float later = kDelaySpreadSec * mRate;
                if (side) { ol = tap(bufL, std::min(mTap + later, maxDelay)); orr = tap(bufR, std::min(mTap + later, maxDelay)); }
                if (mOver > 0.0f) {
                    const float w = mOver * mOver * (3.0f - 2.0f * mOver);
                    wl += w * (tap(bufL, mNext) - wl);
                    wr += w * (tap(bufR, mNext) - wr);
                    if (side) {
                        ol += w * (tap(bufL, std::min(mNext + later, maxDelay)) - ol);
                        orr += w * (tap(bufR, std::min(mNext + later, maxDelay)) - orr);
                    }
                    mOver += overInc;
                    if (mOver >= 1.0f) { mTap = mNext; mOver = 0.0f; }
                }

                float outL = 0.0f, outR = 0.0f, inL = 0.0f, inR = 0.0f;
                if (bounce < 1.0f) {
                    inL = l + wl * fb;
                    inR = r + wr * fb;
                    outL = wl;
                    outR = wr;
                    if (side) {
                        const float even = 1.0f / std::sqrt(1.0f + spread * spread);  // as loud as without
                        const float add = 0.5f * spread * (ol + orr);
                        outL = even * (wl + add);
                        outR = even * (wr - add);
                    }
                }
                if (bounce > 0.0f) {
                    const float even = std::sqrt(2.0f / (1.0f + (1.0f - spread) * (1.0f - spread)));
                    inL += bounce * (0.5f * (l + r) + wr * fb - inL);
                    inR += bounce * (wl * fb - inR);
                    outL += bounce * (even * (wl + (1.0f - spread) * wr) - outL);
                    outR += bounce * (even * (wr + (1.0f - spread) * wl) - outR);
                }
                bufL[mWrite] = flush(inL);
                bufR[mWrite] = flush(inR);
                outL = mHighCut.process(0, mLowCut.process(0, outL));
                outR = mHighCut.process(1, mLowCut.process(1, outR));
                io.outL[i] = l + (outL - l) * mix;
                io.outR[i] = r + (outR - r) * mix;
                mWrite = wrapInc(mWrite, mLen);
            }
            done += n;
        }
    }
};

/*** Reverb ****************************************************************/

// Freeverb topology (Jezar at Dreampoint, public domain): eight parallel
// damped comb filters into four series allpasses, per channel, with the right
// channel's lines lengthened by a fixed spread so the two decorrelate. The
// tunings are quoted at 44.1 kHz and scaled to whatever rate we're given.
constexpr int kCombCount = 8;
constexpr int kAllpassCount = 4;
constexpr int kCombTuning[kCombCount] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
constexpr int kAllpassTuning[kAllpassCount] = {556, 441, 341, 225};
constexpr int kStereoSpread = 23;
// Freeverb stops there, and a word's hard end is heard ticking through its
// combs. Four short allpasses more smear every tick into its neighbours; being
// true ones, they change neither the level nor the length of the tail.
constexpr int kSmearCount = 4;
constexpr int kSmearTuning[kSmearCount] = {179, 107, 61, 31};
constexpr float kSmear = 0.6f;
constexpr float kTuningRate = 44100.0f;

constexpr float kReverbInGain = 0.015f;   // freeverb's fixed send level
constexpr float kAllpassFeedback = 0.5f;
// Comb feedback runs 0.70 .. 0.95. The upper end is short of freeverb's 0.98:
// a minute-long tail is not a musical setting and the extra headroom keeps the
// wet path from piling up at extreme sizes.
constexpr float kRoomScale = 0.25f;
constexpr float kRoomOffset = 0.70f;
constexpr float kDampScale = 0.4f;
constexpr float kMaxPredelaySec = 0.2f;

struct Reverb : EffectBase<8> {
    enum Port { kSizePct, kDampPct, kPredelayMs, kMixPct, kInL, kInR, kOutL, kOutR };

    float* mBuf = nullptr;  // every line, laid end to end
    float* mComb[2][kCombCount] = {};
    unsigned long mCombLen[2][kCombCount] = {};
    unsigned long mCombIdx[2][kCombCount] = {};
    float mCombStore[2][kCombCount] = {};  // one-pole damping state per comb
    float* mAllpass[2][kAllpassCount] = {};
    unsigned long mAllpassLen[2][kAllpassCount] = {};
    unsigned long mAllpassIdx[2][kAllpassCount] = {};
    float* mSmear[2][kSmearCount] = {};
    unsigned long mSmearLen[2][kSmearCount] = {};
    unsigned long mSmearIdx[2][kSmearCount] = {};
    float* mPre[2] = {};
    unsigned long mPreLen = 0;
    unsigned long mPreWrite = 0;
    unsigned long mTotal = 0;
    Smooth mSize, mDamp, mPredelay, mMix;

    ~Reverb() { delete[] mBuf; }

    bool init(float rate) {
        initBase(rate);
        mSize.configure(mSmoothCoeff);
        mDamp.configure(mSmoothCoeff);
        mPredelay.configure(mSmoothCoeff);
        mMix.configure(mSmoothCoeff);

        const float scale = rate / kTuningRate;
        const unsigned long spread =
                static_cast<unsigned long>(kStereoSpread * scale + 0.5f);
        auto scaled = [scale](int tuning, int ch, unsigned long spr) {
            const unsigned long n =
                    static_cast<unsigned long>(tuning * scale + 0.5f) + (ch ? spr : 0);
            return n < 4 ? 4ul : n;
        };

        mTotal = 0;
        for (int c = 0; c < 2; ++c) {
            for (int k = 0; k < kCombCount; ++k) {
                mCombLen[c][k] = scaled(kCombTuning[k], c, spread);
                mTotal += mCombLen[c][k];
            }
            for (int k = 0; k < kAllpassCount; ++k) {
                mAllpassLen[c][k] = scaled(kAllpassTuning[k], c, spread);
                mTotal += mAllpassLen[c][k];
            }
            for (int k = 0; k < kSmearCount; ++k) {
                mSmearLen[c][k] = scaled(kSmearTuning[k], c, spread / 2);
                mTotal += mSmearLen[c][k];
            }
        }
        mPreLen = static_cast<unsigned long>(kMaxPredelaySec * rate) + 8;
        mTotal += 2 * mPreLen;

        mBuf = new (std::nothrow) float[mTotal];
        if (!mBuf) return false;
        std::memset(mBuf, 0, sizeof(float) * mTotal);

        float* p = mBuf;
        for (int c = 0; c < 2; ++c) {
            for (int k = 0; k < kCombCount; ++k) {
                mComb[c][k] = p;
                p += mCombLen[c][k];
            }
            for (int k = 0; k < kAllpassCount; ++k) {
                mAllpass[c][k] = p;
                p += mAllpassLen[c][k];
            }
            for (int k = 0; k < kSmearCount; ++k) {
                mSmear[c][k] = p;
                p += mSmearLen[c][k];
            }
        }
        mPre[0] = p;
        p += mPreLen;
        mPre[1] = p;
        return true;
    }

    void activate() {
        std::memset(mBuf, 0, sizeof(float) * mTotal);
        for (int c = 0; c < 2; ++c) {
            for (int k = 0; k < kCombCount; ++k) {
                mCombIdx[c][k] = 0;
                mCombStore[c][k] = 0.0f;
            }
            for (int k = 0; k < kAllpassCount; ++k) mAllpassIdx[c][k] = 0;
            for (int k = 0; k < kSmearCount; ++k) mSmearIdx[c][k] = 0;
        }
        mPreWrite = 0;
        mSnap = true;
    }

    // One channel of the comb bank + allpass chain over a chunk, line after line
    // instead of sample after sample: the same sums in the same order, without
    // going to sixteen places in memory for each of them.
    template<class F>
    static void along(float* line, unsigned long len, unsigned long& idx, unsigned long n, F step) {
        for (unsigned long done = 0; done < n;) {
            const unsigned long run = std::min(n - done, len - idx);
            step(line + idx, done, run);
            done += run;
            idx += run;
            if (idx == len) idx = 0;
        }
    }
    void tank(int c, const float* send, float* __restrict acc, unsigned long n, float feedback, float damp1, float damp2) {
        std::fill_n(acc, n, 0.0f);
        for (int k = 0; k < kCombCount; ++k) {
            float store = mCombStore[c][k];
            along(mComb[c][k], mCombLen[c][k], mCombIdx[c][k], n, [&](float* __restrict b, unsigned long at, unsigned long run) {
                const float* in = send + at;
                float* out = acc + at;
                for (unsigned long i = 0; i < run; ++i) {
                    const float was = b[i];
                    store = flush(was * damp2 + store * damp1);
                    b[i] = flush(in[i] + store * feedback);
                    out[i] += was;
                }
            });
            mCombStore[c][k] = store;
        }
        for (int k = 0; k < kAllpassCount; ++k)
            along(mAllpass[c][k], mAllpassLen[c][k], mAllpassIdx[c][k], n, [&](float* __restrict b, unsigned long at, unsigned long run) {
                float* x = acc + at;
                for (unsigned long i = 0; i < run; ++i) {
                    const float stored = b[i], in = x[i];
                    b[i] = flush(in + stored * kAllpassFeedback);
                    x[i] = stored - in;
                }
            });
        for (int k = 0; k < kSmearCount; ++k)
            along(mSmear[c][k], mSmearLen[c][k], mSmearIdx[c][k], n, [&](float* __restrict b, unsigned long at, unsigned long run) {
                float* x = acc + at;
                for (unsigned long i = 0; i < run; ++i) {
                    const float stored = b[i], v = x[i] - kSmear * stored;
                    b[i] = flush(v);
                    x[i] = stored + kSmear * v;
                }
            });
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected() || !mBuf) return;

        const float maxPre = static_cast<float>(mPreLen - 2);
        const float sizeTarget = clampf(ctl(kSizePct) * 0.01f, 0.0f, 1.0f);
        const float dampTarget = clampf(ctl(kDampPct) * 0.01f, 0.0f, 1.0f);
        const float preTarget =
                clampf(ctl(kPredelayMs) * 0.001f * mRate, 1.0f, maxPre);
        const float mixTarget = clampf(ctl(kMixPct) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mSize, sizeTarget},
                 {&mDamp, dampTarget},
                 {&mPredelay, preTarget},
                 {&mMix, mixTarget}});

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float fn = static_cast<float>(n);
            // Size and damping are filter coefficients, so chunk rate is enough.
            // Pre-delay and mix ramp per sample, same as the delay's do.
            float send[kChunk], dry[2][kChunk], wet[2][kChunk], mixes[kChunk];
            const float feedback = mSize.step(sizeTarget) * kRoomScale + kRoomOffset;
            const float damp1 = mDamp.step(dampTarget) * kDampScale;
            const float damp2 = 1.0f - damp1;
            float pre = mPredelay.value();
            float mix = mMix.value();
            const float preInc = (mPredelay.step(preTarget) - pre) / fn;
            const float mixInc = (mMix.step(mixTarget) - mix) / fn;

            for (unsigned long i = done; i < done + n; ++i) {
                pre += preInc;
                mix += mixInc;
                const float pd = clampf(pre, 1.0f, maxPre);

                const float l = io.inL[i];
                const float r = io.inR[i];
                const float pl = tapLine(mPre[0], mPreLen, mPreWrite, pd);
                const float pr = tapLine(mPre[1], mPreLen, mPreWrite, pd);
                mPre[0][mPreWrite] = flush(l);
                mPre[1][mPreWrite] = flush(r);
                mPreWrite = wrapInc(mPreWrite, mPreLen);

                send[i - done] = (pl + pr) * kReverbInGain;
                dry[0][i - done] = l;
                dry[1][i - done] = r;
                mixes[i - done] = mix;
            }
            tank(0, send, wet[0], n, feedback, damp1, damp2);
            tank(1, send, wet[1], n, feedback, damp1, damp2);
            for (unsigned long i = 0; i < n; ++i) {
                io.outL[done + i] = dry[0][i] + (wet[0][i] - dry[0][i]) * mixes[i];
                io.outR[done + i] = dry[1][i] + (wet[1][i] - dry[1][i]) * mixes[i];
            }
            done += n;
        }
    }
};

/*** Chorus ****************************************************************/

// Delay of kChorusBaseMs, swept +/- depth * kChorusSwingMs by a sine LFO. The
// right channel reads a quarter-cycle ahead, which is what opens the image up.
constexpr float kChorusBaseMs = 12.0f;
constexpr float kChorusSwingMs = 7.0f;
constexpr float kChorusMaxSec = 0.05f;
constexpr float kChorusPhaseOffset = 0.25f;

struct Chorus : EffectBase<7> {
    enum Port { kRateHz, kDepthPct, kMixPct, kInL, kInR, kOutL, kOutR };

    float* mBuf = nullptr;  // two channels, mLen frames each, end to end
    unsigned long mLen = 0;
    unsigned long mWrite = 0;
    float mPhase = 0.0f;  // LFO position in cycles, [0, 1)
    Smooth mRateS, mDepth, mMix;

    ~Chorus() { delete[] mBuf; }

    bool init(float rate) {
        initBase(rate);
        mRateS.configure(mSmoothCoeff);
        mDepth.configure(mSmoothCoeff);
        mMix.configure(mSmoothCoeff);
        mLen = static_cast<unsigned long>(kChorusMaxSec * rate) + 8;
        mBuf = new (std::nothrow) float[mLen * 2];
        if (!mBuf) return false;
        std::memset(mBuf, 0, sizeof(float) * mLen * 2);
        return true;
    }

    void activate() {
        std::memset(mBuf, 0, sizeof(float) * mLen * 2);
        mWrite = 0;
        mPhase = 0.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected() || !mBuf) return;

        const float maxDelay = static_cast<float>(mLen - 2);
        const float base = clampf(kChorusBaseMs * 0.001f * mRate, 1.0f, maxDelay);
        const float swing = kChorusSwingMs * 0.001f * mRate;
        const float rateTarget = clampf(ctl(kRateHz), 0.0f, 20.0f);
        const float depthTarget = clampf(ctl(kDepthPct) * 0.01f, 0.0f, 1.0f);
        const float mixTarget = clampf(ctl(kMixPct) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mRateS, rateTarget}, {&mDepth, depthTarget}, {&mMix, mixTarget}});

        float* bufL = mBuf;
        float* bufR = mBuf + mLen;

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float fn = static_cast<float>(n);
            float depth = mDepth.value();
            float mix = mMix.value();
            const float step = mRateS.step(rateTarget) / mRate;
            const float depthInc = (mDepth.step(depthTarget) - depth) / fn;
            const float mixInc = (mMix.step(mixTarget) - mix) / fn;

            for (unsigned long i = done; i < done + n; ++i) {
                depth += depthInc;
                mix += mixInc;
                const float dl = clampf(base + swing * depth * std::sin(kTwoPi * mPhase),
                                        1.0f, maxDelay);
                const float dr = clampf(
                        base + swing * depth *
                                       std::sin(kTwoPi * (mPhase + kChorusPhaseOffset)),
                        1.0f, maxDelay);
                mPhase += step;
                if (mPhase >= 1.0f) mPhase -= 1.0f;

                const float l = io.inL[i];
                const float r = io.inR[i];
                const float wl = tapLine(bufL, mLen, mWrite, dl);
                const float wr = tapLine(bufR, mLen, mWrite, dr);
                bufL[mWrite] = flush(l);
                bufR[mWrite] = flush(r);
                io.outL[i] = l + (wl - l) * mix;
                io.outR[i] = r + (wr - r) * mix;
                mWrite = wrapInc(mWrite, mLen);
            }
            done += n;
        }
    }
};

/*** Noise gate ************************************************************/

// Below the open threshold by this much, the gate commits to closing. The
// deadband stops a signal sitting on the threshold from chattering.
constexpr float kGateHysteresis = 0.708f;  // -3 dB
constexpr float kGateDetectRelMs = 10.0f;

struct Gate : EffectBase<8> {
    enum Port {
        kThreshDb, kAttackMs, kHoldMs, kReleaseMs, kInL, kInR, kOutL, kOutR
    };

    float mEnv = 0.0f;    // peak detector, instant attack
    float mGain = 0.0f;   // smoothed gate gain; never steps, so never clicks
    unsigned long mHold = 0;
    bool mOpen = false;
    Smooth mThresh;
    float mSetAttack = -1.0f, mSetRelease = -1.0f;
    float mAttackCoeff = 0.0f, mReleaseCoeff = 0.0f, mDetectCoeff = 0.0f;

    bool init(float rate) {
        initBase(rate);
        mThresh.configure(mSmoothCoeff);
        mDetectCoeff = ballistic(kGateDetectRelMs);
        return true;
    }

    void activate() {
        mEnv = 0.0f;
        mGain = 0.0f;
        mHold = 0;
        mOpen = false;
        mSetAttack = mSetRelease = -1.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;

        const float threshTarget = clampf(ctl(kThreshDb), -80.0f, 0.0f);
        const float attackMs = clampf(ctl(kAttackMs), 0.1f, 100.0f);
        const float holdMs = clampf(ctl(kHoldMs), 0.0f, 500.0f);
        const float releaseMs = clampf(ctl(kReleaseMs), 1.0f, 1000.0f);
        snapAll({{&mThresh, threshTarget}});
        if (attackMs != mSetAttack) {
            mAttackCoeff = ballistic(attackMs);
            mSetAttack = attackMs;
        }
        if (releaseMs != mSetRelease) {
            mReleaseCoeff = ballistic(releaseMs);
            mSetRelease = releaseMs;
        }
        const unsigned long holdSamples =
                static_cast<unsigned long>(holdMs * 0.001f * mRate);

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            Slide thresh = Slide::gain(mThresh, threshTarget, n);

            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i];
                const float r = io.inR[i];
                const float det = std::fmax(std::fabs(l), std::fabs(r));
                mEnv = det > mEnv ? det : flush(det + mDetectCoeff * (mEnv - det));

                const float openAt = thresh.next(), closeAt = openAt * kGateHysteresis;
                if (mEnv >= openAt) {
                    mOpen = true;
                    mHold = holdSamples;
                } else if (mEnv < closeAt) {
                    if (mHold > 0) {
                        --mHold;
                    } else {
                        mOpen = false;
                    }
                }

                const float target = mOpen ? 1.0f : 0.0f;
                const float coeff = target > mGain ? mAttackCoeff : mReleaseCoeff;
                mGain = flush(target + coeff * (mGain - target));
                io.outL[i] = l * mGain;
                io.outR[i] = r * mGain;
            }
            done += n;
        }
    }
};

/*** Limiter ***************************************************************/

// Peak limiter for the master bus. The detector attacks instantly, so the gain
// is already down on the sample that needs it: no lookahead, and no overshoot
// to clip afterwards. Only the recovery is smoothed.
struct Limiter : EffectBase<7> {
    enum Port { kThreshDb, kCeilingDb, kReleaseMs, kInL, kInR, kOutL, kOutR };

    float mEnv = 0.0f;
    Smooth mThresh, mCeiling;
    float mSetRelease = -1.0f;
    float mReleaseCoeff = 0.0f;

    bool init(float rate) {
        initBase(rate);
        mThresh.configure(mSmoothCoeff);
        mCeiling.configure(mSmoothCoeff);
        return true;
    }

    void activate() {
        mEnv = 0.0f;
        mSetRelease = -1.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;

        const float threshTarget = clampf(ctl(kThreshDb), -24.0f, 0.0f);
        const float ceilTarget = clampf(ctl(kCeilingDb), -24.0f, 0.0f);
        const float releaseMs = clampf(ctl(kReleaseMs), 1.0f, 1000.0f);
        snapAll({{&mThresh, threshTarget}, {&mCeiling, ceilTarget}});
        if (releaseMs != mSetRelease) {
            mReleaseCoeff = ballistic(releaseMs);
            mSetRelease = releaseMs;
        }

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            // Threshold maps to ceiling, so lowering the threshold makes the
            // whole signal louder rather than just squashing the top off.
            Slide thresh = Slide::gain(mThresh, threshTarget, n), top = Slide::gain(mCeiling, ceilTarget, n);

            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i];
                const float r = io.inR[i];
                const float det = std::fmax(std::fabs(l), std::fabs(r));
                mEnv = det > mEnv ? det : flush(det + mReleaseCoeff * (mEnv - det));

                const float threshLin = thresh.next(), ceiling = top.next();
                float g = ceiling / threshLin;
                if (mEnv > threshLin) g *= threshLin / mEnv;
                // Exact by construction; the clamp only catches rounding.
                io.outL[i] = clampf(l * g, -ceiling, ceiling);
                io.outR[i] = clampf(r * g, -ceiling, ceiling);
            }
            done += n;
        }
    }
};

/*** True peak limiter *****************************************************/

// The mastering limiter. A sample-peak limiter lets the waveform between two
// samples rise past its ceiling, which a converter or an AAC encoder then
// clips. This one measures that waveform (4x, 12 taps a phase, the BS.1770
// layout) and looks ahead, so the gain is already down when the peak arrives
// and moves smoothly instead of stepping. Same three controls as the peak
// limiter. It delays its output by kDelay samples, 1.5 ms at 48 kHz.
// Keeps the waveform itself, and not only its samples, under 1: looks a little
// ahead, and has the gain down in time.
struct PeakGuard {
    static constexpr int kTaps = 12;
    static constexpr int kPhases = 4;
    static constexpr int kLook = 64;  // window the gain has to come down in
    static constexpr int kDelay = kLook + kTaps / 2;
    static constexpr int kLine = 128;  // power of two, above kDelay

    float mFir[kPhases][kTaps];
    float mL[kLine], mR[kLine];
    // Minimum of the wanted gain over the look-ahead, as a monotonic queue.
    float mQueueGain[kLine];
    uint32_t mQueueAt[kLine];
    uint32_t mHead = 0, mTail = 0;
    float mBox[kLook];
    double mBoxSum = 0.0;
    float mHeld = 1.0f;
    uint32_t mPos = 0;

    void init() {
        for (int p = 0; p < kPhases; ++p) {
            double sum = 0.0;
            for (int t = 0; t < kTaps; ++t) {
                const double x = t - (kTaps / 2 - 1) - static_cast<double>(p) / kPhases;
                const double sinc = std::fabs(x) < 1e-9 ? 1.0 : std::sin(M_PI * x) / (M_PI * x);
                const double w = 0.5 + 0.5 * std::cos(M_PI * x / (kTaps / 2 + 0.5));
                mFir[p][t] = static_cast<float>(sinc * w);
                sum += sinc * w;
            }
            for (float& c : mFir[p]) c = static_cast<float>(c / sum);
        }
        rest();
    }

    void rest() {
        std::fill(std::begin(mL), std::end(mL), 0.0f);
        std::fill(std::begin(mR), std::end(mR), 0.0f);
        std::fill(std::begin(mBox), std::end(mBox), 1.0f);
        mBoxSum = kLook;
        mHead = mTail = 0;
        mHeld = 1.0f;
        mPos = 0;
    }

    // Loudest point of the waveform around the sample kTaps/2 back.
    float truePeak(const float* line) const {
        float peak = 0.0f;
        for (int p = 0; p < kPhases; ++p) {
            float v = 0.0f;
            for (int t = 0; t < kTaps; ++t)
                v += mFir[p][t] * line[(mPos + kLine - (kTaps - 1) + t) & (kLine - 1)];
            peak = std::fmax(peak, std::fabs(v));
        }
        return peak;
    }

    // Takes a pair in and gives back the gain for the one that comes out,
    // kDelay later. `release` brings the gain up again.
    float step(float l, float r, float release, float& outL, float& outR) {
        // Garbage from an effect upstream must not stick in the gain.
        mL[mPos & (kLine - 1)] = std::isfinite(l) ? flush(l) : 0.0f;
        mR[mPos & (kLine - 1)] = std::isfinite(r) ? flush(r) : 0.0f;
        const float peak = std::fmax(truePeak(mL), truePeak(mR));
        const float want = peak > 1.0f ? 1.0f / peak : 1.0f;

        while (mTail != mHead && mQueueGain[(mTail - 1) & (kLine - 1)] >= want) --mTail;
        mQueueGain[mTail & (kLine - 1)] = want;
        mQueueAt[mTail & (kLine - 1)] = mPos;
        ++mTail;
        if (mPos - mQueueAt[mHead & (kLine - 1)] >= static_cast<uint32_t>(kLook)) ++mHead;
        const float low = mQueueGain[mHead & (kLine - 1)];
        // Down at once, up by the release; the box below turns the
        // step down into a ramp that ends on the peak.
        mHeld = low < mHeld ? low : low + release * (mHeld - low);
        if (1.0f - mHeld < 1e-7f) mHeld = 1.0f;

        const uint32_t at = mPos % kLook;
        mBoxSum += static_cast<double>(mHeld) - mBox[at];
        mBox[at] = mHeld;
        if (at == kLook - 1) {  // drop the rounding the running sum collects
            mBoxSum = 0.0;
            for (float b : mBox) mBoxSum += b;
        }
        const uint32_t out = (mPos + kLine - kDelay) & (kLine - 1);
        outL = mL[out];
        outR = mR[out];
        ++mPos;
        return static_cast<float>(mBoxSum / kLook);
    }
};

struct TruePeakLimiter : EffectBase<7> {
    enum Port { kThreshDb, kCeilingDb, kReleaseMs, kInL, kInR, kOutL, kOutR };

    PeakGuard mGuard;
    Smooth mThresh, mCeiling;
    float mSetRelease = -1.0f, mReleaseCoeff = 0.0f;

    bool init(float rate) {
        initBase(rate);
        mThresh.configure(mSmoothCoeff);
        mCeiling.configure(mSmoothCoeff);
        mGuard.init();
        activate();
        return true;
    }

    void activate() {
        mGuard.rest();
        mSetRelease = -1.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float threshTarget = clampf(ctl(kThreshDb), -24.0f, 0.0f);
        const float ceilTarget = clampf(ctl(kCeilingDb), -24.0f, 0.0f);
        const float releaseMs = clampf(ctl(kReleaseMs), 1.0f, 1000.0f);
        snapAll({{&mThresh, threshTarget}, {&mCeiling, ceilTarget}});
        if (releaseMs != mSetRelease) {
            mReleaseCoeff = ballistic(releaseMs);
            mSetRelease = releaseMs;
        }
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            Slide thresh = Slide::gain(mThresh, threshTarget, n), top = Slide::gain(mCeiling, ceilTarget, n);
            for (unsigned long i = done; i < done + n; ++i) {
                // Scaled so that full scale is the ceiling.
                const float makeup = 1.0f / thresh.next(), ceiling = top.next();
                float l, r;
                const float g = mGuard.step(io.inL[i] * makeup, io.inR[i] * makeup, mReleaseCoeff, l, r) * ceiling;
                io.outL[i] = l * g;
                io.outR[i] = r * g;
            }
            done += n;
        }
    }
};

/*** Gain ******************************************************************/

// Plain level, ahead of anything that reacts to level. Mastering uses it to
// bring every mix to the same place before the compressor and limiter see it.
struct Gain : EffectBase<5> {
    enum Port { kGainDb, kInL, kInR, kOutL, kOutR };
    Smooth mGain;

    bool init(float rate) {
        initBase(rate);
        mGain.configure(mSmoothCoeff);
        return true;
    }

    void activate() { mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float target = clampf(ctl(kGainDb), -24.0f, 24.0f);
        snapAll({{&mGain, target}});
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float from = dbToGain(mGain.value());
            const float inc = (dbToGain(mGain.step(target)) - from) / static_cast<float>(n);
            float g = from;
            for (unsigned long i = done; i < done + n; ++i) {
                io.outL[i] = io.inL[i] * g;
                io.outR[i] = io.inR[i] * g;
                g += inc;
            }
            done += n;
        }
    }
};

/*** Graphic EQ ************************************************************/

// Eight octave-spaced bands, 100 Hz to 12.8 kHz: the faders people know from
// phone studios, for shaping a tone by hand.
constexpr int kEqBands = 8;
constexpr float kEqBandHz[kEqBands] = {100.0f, 200.0f, 400.0f, 800.0f, 1600.0f, 3200.0f, 6400.0f, 12800.0f};

struct GraphicEq : EffectBase<kEqBands + 5> {
    static constexpr unsigned long kLevelDb = kEqBands;  // after the bands: songs saved without it read 0

    Biquad mBand[kEqBands];
    Smooth mDb[kEqBands], mLevel;
    float mSet[kEqBands];

    bool init(float rate) {
        initBase(rate);
        for (Smooth& s : mDb) s.configure(mSmoothCoeff);
        mLevel.configure(mSmoothCoeff);
        return true;
    }

    void activate() {
        for (Biquad& b : mBand) b.reset();
        std::fill(std::begin(mSet), std::end(mSet), 1e30f);
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        float target[kEqBands];
        for (int b = 0; b < kEqBands; ++b) {
            target[b] = clampf(ctl(b), -15.0f, 15.0f);
            if (mSnap) mDb[b].snap(target[b]);
        }
        const float levelTarget = clampf(ctl(kLevelDb), -15.0f, 15.0f);
        if (mSnap) mLevel.snap(levelTarget);
        mSnap = false;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            for (int b = 0; b < kEqBands; ++b) {
                const float db = mDb[b].step(target[b]);
                if (db == mSet[b]) continue;
                mBand[b].setPeaking(std::min(kEqBandHz[b], 0.45f * mRate), db, kSqrt2, mRate);
                mSet[b] = db;
            }
            float level = dbToGain(mLevel.value());
            const float levelInc = (dbToGain(mLevel.step(levelTarget)) - level) / static_cast<float>(n);
            for (unsigned long i = done; i < done + n; ++i) {
                float l = io.inL[i], r = io.inR[i];
                for (Biquad& b : mBand) {
                    l = b.process(0, l);
                    r = b.process(1, r);
                }
                io.outL[i] = l * level;
                io.outR[i] = r * level;
                level += levelInc;
            }
            done += n;
        }
    }
};

/*** What moves with the song **********************************************/

// The phase of a slow wave that hangs on the song's own time and not on when
// the effect was switched on: a word is at the same place of it every time it
// is played, and in the export.
struct SongWave {
    int64_t songFrame = -1;  // of the next run, from the host; -1 while the song stands still
    double phase = 0.0;      // cycles, 0 to 1
    float setHz = -1.0f;
    unsigned long steady = 0;  // frames since the speed last moved

    void reset() { *this = SongWave(); }

    // Before a run of `count` frames. While the speed is being turned the wave
    // runs on from where it is: minutes into a song the smallest step would
    // throw it around.
    void begin(float hz, float rate, unsigned long count) {
        steady = setHz < 0.0f ? static_cast<unsigned long>(rate) : hz == setHz ? steady + count : 0;
        setHz = hz;
        if (songFrame >= 0 && steady > 0.1f * rate) phase = static_cast<double>(songFrame) * hz / rate;
        songFrame = -1;
        phase -= std::floor(phase);
    }

    void advance(double cycles) {
        phase += cycles;
        phase -= std::floor(phase);
    }
};

/*** Tremolo and auto-pan **************************************************/

// One slow wave on the volume. Spread is how far the right side's wave runs
// from the left's: at 0 both swell together, at 180 one comes up as the other
// goes down and the voice crosses over. Depth is what is taken off at the
// bottom. The power moves in a straight line, so a voice crossing over is as
// loud in the middle as at the sides.
struct Tremolo : EffectBase<7> {
    enum Port { kHz, kSpread, kDepth, kInL, kInR, kOutL, kOutR };

    SongWave mWave;
    float mL = 1.0f, mR = 1.0f, mGlide = 0.0f;

    bool init(float rate) {
        initBase(rate);
        mGlide = 1.0f - ballistic(5.0f);  // so a jump in the song is no click
        return true;
    }

    void activate() {
        mWave.reset();
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float hz = clampf(ctl(kHz), 0.01f, 20.0f);
        const double apart = clampf(ctl(kSpread), 0.0f, 180.0f) / 360.0;
        const float least = 1.0f - clampf(ctl(kDepth) * 0.01f, 0.0f, 1.0f);
        const float taken = 1.0f - least * least;
        mWave.begin(hz, mRate, count);

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            auto at = [&](double cycles) {
                return std::sqrt(1.0f - taken * (0.5f - 0.5f * static_cast<float>(std::sin(2.0 * 3.14159265358979 * cycles))));
            };
            const float toL = at(mWave.phase), toR = at(mWave.phase + apart);
            if (mSnap) { mL = toL; mR = toR; mSnap = false; }
            for (unsigned long i = done; i < done + n; ++i) {
                mL += mGlide * (toL - mL);
                mR += mGlide * (toR - mR);
                const float l = io.inL[i], r = io.inR[i];
                io.outL[i] = l * mL;
                io.outR[i] = r * mR;
            }
            mWave.advance(static_cast<double>(n) * hz / mRate);
            done += n;
        }
    }
};

/*** Phaser ****************************************************************/

// Four allpasses whose corner sweeps up and down, against the voice itself:
// two notches that wander through it. Resonance feeds the end back to the
// start, which makes the peaks between them sing.
constexpr float kPhaserLowHz = 250.0f;
constexpr float kPhaserHighHz = 2800.0f;

struct Phaser : EffectBase<6> {
    enum Port { kHz, kResonance, kInL, kInR, kOutL, kOutR };
    static constexpr int kStages = 4;

    SongWave mWave;
    float mZ[2][kStages] = {}, mLast[2] = {};
    float mBend = 0.0f, mGlide = 0.0f;
    Smooth mBack;

    bool init(float rate) {
        initBase(rate);
        mBack.configure(mSmoothCoeff);
        mGlide = 1.0f - std::exp(-static_cast<float>(kChunk) / (0.005f * rate));
        return true;
    }

    void activate() {
        mWave.reset();
        std::memset(mZ, 0, sizeof mZ);
        mLast[0] = mLast[1] = 0.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float hz = clampf(ctl(kHz), 0.01f, 20.0f);
        const float backTarget = ctl(kResonance) >= 0.5f ? 0.7f : 0.25f;
        mWave.begin(hz, mRate, count);
        const bool first = mSnap;
        snapAll({{&mBack, backTarget}});

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float up = 0.5f - 0.5f * static_cast<float>(std::cos(2.0 * 3.14159265358979 * mWave.phase));
            const float t = std::tan(kPi * kPhaserLowHz * std::pow(kPhaserHighHz / kPhaserLowHz, up) / mRate);
            const float to = (t - 1.0f) / (t + 1.0f);
            // In small steps through the chunk, so a sweep is no staircase.
            const float from = first && done == 0 ? to : mBend;
            mBend = from + (first && done == 0 ? 1.0f : mGlide) * (to - from);
            const float inc = (mBend - from) / static_cast<float>(n);
            Slide resonance(mBack, backTarget, n);
            float a = from;
            for (unsigned long i = done; i < done + n; ++i) {
                a += inc;
                const float back = resonance.next();
                const float in[2] = {io.inL[i], io.inR[i]};
                float out[2];
                for (int c = 0; c < 2; ++c) {
                    float x = in[c] - back * mLast[c];
                    for (float& z : mZ[c]) {
                        const float y = a * x + z;
                        z = flush(x - a * y);
                        x = y;
                    }
                    mLast[c] = flush(x);
                    out[c] = 0.707f * (in[c] + x);
                }
                io.outL[i] = out[0];
                io.outR[i] = out[1];
            }
            mWave.advance(static_cast<double>(n) * hz / mRate);
            done += n;
        }
    }
};

/*** Doubler ***************************************************************/

// Two more of the same singer, a moment late and never quite in tune: each
// copy's delay wanders on two slow waves that don't meet, as a second take
// would. Depth is how far they stray (about 12 cents at most), Spread how far
// apart they stand from the voice, which stays in the middle.
constexpr float kDoublerMs[2] = {17.0f, 26.0f};
constexpr float kDoublerSwingMs = 3.0f;
constexpr float kDoublerHz[2][2] = {{0.29f, 0.47f}, {0.23f, 0.41f}};
constexpr float kDoublerLevel = 0.6f;

struct Doubler : EffectBase<6> {
    enum Port { kDepthPct, kSpreadPct, kInL, kInR, kOutL, kOutR };

    float* mBuf = nullptr;
    unsigned long mLen = 0, mWrite = 0;
    double mTurn[2][2] = {};
    Smooth mDepth, mSpread;

    ~Doubler() { delete[] mBuf; }

    bool init(float rate) {
        initBase(rate);
        mDepth.configure(mSmoothCoeff);
        mSpread.configure(mSmoothCoeff);
        mLen = static_cast<unsigned long>(0.045f * rate) + 8;
        mBuf = new (std::nothrow) float[mLen];
        if (!mBuf) return false;
        std::memset(mBuf, 0, sizeof(float) * mLen);
        return true;
    }

    void activate() {
        std::memset(mBuf, 0, sizeof(float) * mLen);
        std::memset(mTurn, 0, sizeof mTurn);
        mWrite = 0;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected() || !mBuf) return;
        const float depthTarget = clampf(ctl(kDepthPct) * 0.01f, 0.0f, 1.0f);
        const float spreadTarget = clampf(ctl(kSpreadPct) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mDepth, depthTarget}, {&mSpread, spreadTarget}});

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            float d[2], inc[2];
            const float was = mDepth.value(), now = mDepth.step(depthTarget);
            for (int v = 0; v < 2; ++v) {
                auto at = [&](float depth) {
                    const double wander = 0.6 * std::sin(2.0 * 3.14159265358979 * mTurn[v][0]) +
                                          0.4 * std::sin(2.0 * 3.14159265358979 * mTurn[v][1]);
                    return (kDoublerMs[v] + kDoublerSwingMs * depth * static_cast<float>(wander)) * 0.001f * mRate;
                };
                d[v] = at(was);
                for (int w = 0; w < 2; ++w) {
                    mTurn[v][w] += static_cast<double>(kDoublerHz[v][w]) * static_cast<double>(n) / mRate;
                    mTurn[v][w] -= std::floor(mTurn[v][w]);
                }
                inc[v] = (at(now) - d[v]) / static_cast<float>(n);
            }
            // A copy in the middle is on both sides, at half the power each.
            const float s0 = mSpread.value(), s1 = mSpread.step(spreadTarget);
            auto side = [](float s) { return kDoublerLevel * std::sqrt(std::fmax(0.0f, 0.5f + 0.5f * s)); };
            float near = side(s0), far = side(-s0);
            const float nearInc = (side(s1) - near) / static_cast<float>(n), farInc = (side(-s1) - far) / static_cast<float>(n);
            for (unsigned long i = done; i < done + n; ++i) {
                near += nearInc;
                far += farInc;
                d[0] += inc[0];
                d[1] += inc[1];
                const float l = io.inL[i], r = io.inR[i];
                const float a = tapLine(mBuf, mLen, mWrite, d[0]);
                const float b = tapLine(mBuf, mLen, mWrite, d[1]);
                mBuf[mWrite] = 0.5f * (l + r);
                io.outL[i] = l + near * a + far * b;
                io.outR[i] = r + near * b + far * a;
                mWrite = wrapInc(mWrite, mLen);
            }
            done += n;
        }
    }
};

/*** Drive *****************************************************************/

// A curve taken between the samples is their average on the way, which costs
// 2 dB at 10 kHz and 6 at 16. This puts them back, to within half a dB up to
// 18 kHz, and the half sample of delay with them.
struct TopUp {
    float last = 0.0f;
    float run(float y) { return last = flush(1.7f * y - 0.7f * last); }
};

// Distortion that starts as an edge and ends as fuzz: the wave is pushed into
// a curve that rounds off its tops, a little earlier on one side than on the
// other. The curve is followed between the samples and not only at them
// (its slope over each step, "antiderivative antialiasing"), which keeps down
// the false tones a digital clipper folds back into the voice.
//
// Drive 0 to 10 is 0 to 40 dB into the curve, most of it early on the knob,
// as on a pedal. What comes out is brought back to about the level that went
// in, so Drive changes the sound and Level the loudness.
struct Drive : EffectBase<7> {
    enum Port { kDrive, kToneHz, kLevelDb, kInL, kInR, kOutL, kOutR };
    static constexpr double kLean = 0.18;  // off centre: the even harmonics

    Smooth mInto, mLevel, mTone;
    double mWas[2] = {kLean, kLean}, mArea[2] = {area(kLean), area(kLean)};
    float mDcIn[2] = {}, mDcOut[2] = {}, mLow[2] = {};
    TopUp mTop[2];
    float mDcKeep = 0.0f;

    static double area(double u) {  // log(cosh(u)), whose slope is tanh(u)
        const double a = std::fabs(u);
        return a + std::log1p(std::exp(-2.0 * a)) - 0.69314718055994531;
    }

    bool init(float rate) {
        initBase(rate);
        for (Smooth* s : {&mInto, &mLevel, &mTone}) s->configure(mSmoothCoeff);
        mDcKeep = std::exp(-kTwoPi * 12.0f / rate);
        return true;
    }

    void activate() {
        for (int c = 0; c < 2; ++c) {
            mWas[c] = kLean;
            mArea[c] = area(kLean);
            mDcIn[c] = mDcOut[c] = mLow[c] = mTop[c].last = 0.0f;
        }
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float left = 1.0f - 0.1f * clampf(ctl(kDrive), 0.0f, 10.0f);
        const float into = 40.0f * (1.0f - left * left);
        const float level = clampf(ctl(kLevelDb), -24.0f, 24.0f);
        const float tone = std::log2(clampf(ctl(kToneHz), 500.0f, 20000.0f));
        snapAll({{&mInto, into}, {&mLevel, level}, {&mTone, tone}});
        const float still = static_cast<float>(std::tanh(kLean));

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float fn = static_cast<float>(n);
            // Level with what a voice's louder half goes through at.
            auto back = [](float g) { return 0.25f / std::tanh(0.25f * g); };
            float g = dbToGain(mInto.value());
            float out = dbToGain(mLevel.value()) * back(g);
            const float toG = dbToGain(mInto.step(into));
            const float gInc = (toG - g) / fn;
            const float outInc = (dbToGain(mLevel.step(level)) * back(toG) - out) / fn;
            const float hz = std::exp2(mTone.step(tone));
            const float keep = hz >= 19999.0f ? 0.0f : std::exp(-kTwoPi * hz / mRate);

            for (unsigned long i = done; i < done + n; ++i) {
                g += gInc;
                out += outInc;
                const float in[2] = {io.inL[i], io.inR[i]};
                float y[2];
                for (int c = 0; c < 2; ++c) {
                    const double u = static_cast<double>(in[c]) * g + kLean;
                    const double a = area(u), step = u - mWas[c];
                    const double bent = std::fabs(step) > 1e-5 ? (a - mArea[c]) / step : std::tanh(0.5 * (u + mWas[c]));
                    mWas[c] = u;
                    mArea[c] = a;
                    const float x = mTop[c].run(static_cast<float>(bent) - still);
                    mDcOut[c] = flush(x - mDcIn[c] + mDcKeep * mDcOut[c]);
                    mDcIn[c] = x;
                    mLow[c] = flush(mDcOut[c] + keep * (mLow[c] - mDcOut[c]));
                    y[c] = mLow[c] * out;
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
    }
};

/*** Opto compressor *******************************************************/

// The kind with a light and a photocell in it, worked by two knobs: Squeeze
// moves the threshold down into the voice, Gain is what comes after. What is
// known of the classic is kept: about 10 ms to take hold, half of it let go
// within some 60 ms and the rest over 0.5 to 5 s, slower the longer and deeper
// it was held; near 3:1 in Compress and as good as a limit in Limit, both with
// a soft knee. Its tubes' colour is not here.
//
// The knobs run 0 to 100 as they do on every one of these, and no maker says
// what a step is in dB. Here a step of Squeeze is half a dB of threshold and
// a step of Gain 0.4 dB, with 50 leaving the level as it was.
constexpr float kOptoAttackMs = 10.0f;
constexpr float kOptoQuickMs = 20.0f;     // the first half: 95% of it gone in 60 ms
constexpr float kOptoSlowestMs = 1700.0f;  // the rest: 95% gone in three of these
constexpr float kOptoSlowMs = 170.0f;
constexpr float kOptoLearnMs = 2000.0f;    // how the cell remembers being lit
constexpr float kOptoForgetMs = 5000.0f;
constexpr float kOptoLitDb = 10.0f;        // held this far down counts as fully lit

struct Opto : EffectBase<8> {
    enum Port { kGain, kSqueeze, kMode, kHolding, kInL, kInR, kOutL, kOutR };

    float mPeak = 0.0f;                 // the louder side, falling over 10 ms
    float mQuick = 0.0f, mSlow = 0.0f;  // dB, each half of what is held
    float mLit = 0.0f;                  // 0 to 1
    Smooth mGainDb, mSqueeze, mSlope;
    float mFall = 0.0f, mAttack = 0.0f, mQuickOff = 0.0f;

    bool init(float rate) {
        initBase(rate);
        for (Smooth* s : {&mGainDb, &mSqueeze, &mSlope}) s->configure(mSmoothCoeff);
        mFall = ballistic(10.0f);
        mAttack = ballistic(kOptoAttackMs);
        mQuickOff = ballistic(kOptoQuickMs);
        return true;
    }

    void activate() {
        mPeak = mQuick = mSlow = mLit = 0.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float gainTarget = 0.4f * (clampf(ctl(kGain), 0.0f, 100.0f) - 50.0f);
        const float squeezeTarget = clampf(ctl(kSqueeze), 0.0f, 100.0f);
        const float slopeTarget = ctl(kMode) >= 0.5f ? 0.99f : 2.0f / 3.0f;
        snapAll({{&mGainDb, gainTarget}, {&mSqueeze, squeezeTarget}, {&mSlope, slopeTarget}});
        float most = 0.0f;

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float squeeze = mSqueeze.step(squeezeTarget);
            const float thresh = -0.5f * squeeze;
            const float half = 0.5f * std::min(10.0f, squeeze);  // half the knee
            // The last few steps down to 0 fade it out: at 0 nothing is held.
            const float slope = mSlope.step(slopeTarget) * std::min(1.0f, 0.2f * squeeze);
            const float from = dbToGain(thresh - half);  // nothing to do below this
            float gain = dbToGain(mGainDb.value());
            const float gainInc = (dbToGain(mGainDb.step(gainTarget)) - gain) / static_cast<float>(n);
            const float held = mQuick + mSlow;
            mLit = flush(mLit + (std::min(1.0f, held / kOptoLitDb) - mLit) *
                                        (1.0f - std::exp(-1000.0f * static_cast<float>(n) /
                                                         ((held > mLit * kOptoLitDb ? kOptoLearnMs : kOptoForgetMs) * mRate))));
            const float slowOff = ballistic(kOptoSlowMs + (kOptoSlowestMs - kOptoSlowMs) * mLit);

            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i];
                const float r = io.inR[i];
                const float det = std::fmax(std::fabs(l), std::fabs(r));
                mPeak = det > mPeak ? det : flush(mPeak * mFall);
                float want = 0.0f;  // dB, for each half
                if (mPeak > from && slope > 0.0f) {
                    const float over = 20.0f * std::log10(mPeak) - thresh;
                    want = 0.5f * slope * (over >= half ? over : (over + half) * (over + half) / (4.0f * half));
                }
                mQuick = flush(want + (want > mQuick ? mAttack : mQuickOff) * (mQuick - want));
                mSlow = flush(want + (want > mSlow ? mAttack : slowOff) * (mSlow - want));
                const float down = mQuick + mSlow;
                most = std::fmax(most, down);
                const float g = down > 0.0f ? gain * dbToGain(-down) : gain;
                io.outL[i] = l * g;
                io.outR[i] = r * g;
                gain += gainInc;
            }
            done += n;
        }
        if (mPort[kHolding]) *mPort[kHolding] = most;
    }
};

/*** Mud guard *************************************************************/

// Turns the boxy low mids down only while they stick out. What it goes by is
// the band's share of the voice, not its level: a loud line and a quiet one
// with the same tone are treated the same, and a voice that isn't boxy is
// passed through untouched.
struct MudGuard : EffectBase<6> {
    enum Port { kFreqHz, kAmountDb, kInL, kInR, kOutL, kOutR };

    static constexpr float kShareFrom = 0.34f;  // up to here it is the voice
    static constexpr float kShareFull = 0.68f;  // from here it is the room

    // Detector: a band-pass around the frequency beside everything above the
    // rumble, both as power.
    float mBp1 = 0.0f, mBp2 = 0.0f, mHp = 0.0f, mHpIn = 0.0f;
    float mBand = 0.0f, mAll = 0.0f;
    float mCut = 0.0f, mSetCut = 1e30f, mSetHz = -1.0f;
    float mG = 0.0f, mA1 = 0.0f, mA2 = 0.0f, mA3 = 0.0f, mK = 1.0f;
    float mHpCoeff = 0.0f, mPowerCoeff = 0.0f, mDown = 0.0f, mUp = 0.0f;
    Smooth mHz, mAmount;
    Biquad mEq;

    bool init(float rate) {
        initBase(rate);
        mHz.configure(mSmoothCoeff);
        mAmount.configure(mSmoothCoeff);
        mHpCoeff = std::exp(-kTwoPi * 90.0f / rate);
        mPowerCoeff = ballistic(35.0f);
        const float chunkMs = 1000.0f * static_cast<float>(kChunk) / rate;
        mDown = std::exp(-chunkMs / 25.0f);
        mUp = std::exp(-chunkMs / 160.0f);
        return true;
    }

    void activate() {
        mBp1 = mBp2 = mHp = mHpIn = mBand = mAll = mCut = 0.0f;
        mSetCut = 1e30f;
        mSetHz = -1.0f;
        mEq.reset();
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float hzTarget = clampf(ctl(kFreqHz), 100.0f, 2000.0f);
        const float amountTarget = clampf(ctl(kAmountDb), 0.0f, 12.0f);
        snapAll({{&mHz, hzTarget}, {&mAmount, amountTarget}});

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float hz = mHz.step(hzTarget);
            const float amount = mAmount.step(amountTarget);
            const bool moved = hz != mSetHz;
            if (moved) {
                const float g = std::tan(kPi * hz / mRate);
                mA1 = 1.0f / (1.0f + g * (g + mK));
                mA2 = g * mA1;
                mA3 = g * mA2;
                mSetHz = hz;
            }
            for (unsigned long i = done; i < done + n; ++i) {
                const float x = 0.5f * (io.inL[i] + io.inR[i]);
                mHp = flush(mHpCoeff * (mHp + x - mHpIn));
                mHpIn = x;
                const float v3 = x - mBp2;
                const float v1 = mA1 * mBp1 + mA2 * v3;
                const float v2 = mBp2 + mA2 * mBp1 + mA3 * v3;
                mBp1 = flush(2.0f * v1 - mBp1);
                mBp2 = flush(2.0f * v2 - mBp2);
                const float band = v1 * mK;
                mBand = flush(band * band + mPowerCoeff * (mBand - band * band));
                mAll = flush(mHp * mHp + mPowerCoeff * (mAll - mHp * mHp));
            }
            // Under -70 dBFS there is no voice to judge.
            const float share = mAll > 1e-7f ? mBand / mAll : 0.0f;
            const float t = clampf((share - kShareFrom) / (kShareFull - kShareFrom), 0.0f, 1.0f);
            const float want = amount * t * t * (3.0f - 2.0f * t);
            mCut = want + (want > mCut ? mDown : mUp) * (mCut - want);
            if (mCut < 1e-4f) mCut = 0.0f;
            if (moved || mCut != mSetCut) {
                mEq.setPeaking(hz, -mCut, 1.0f, mRate);
                mSetCut = mCut;
            }
            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i], r = io.inR[i];
                io.outL[i] = mEq.process(0, l);
                io.outR[i] = mEq.process(1, r);
            }
            done += n;
        }
    }
};

/*** Resonant filter *******************************************************/

// Topology-preserving 2-pole state variable filter (Zavalishin / Simper),
// stable for any cutoff and Q the user can dial in, including cutoffs pushed
// at Nyquist, where a naive Chamberlin SVF is not.
struct Filter : EffectBase<7> {
    enum Port { kMode, kCutoffHz, kResonance, kInL, kInR, kOutL, kOutR };

    float mIc1[2] = {0.0f, 0.0f};
    float mIc2[2] = {0.0f, 0.0f};
    Smooth mCutoff, mRes, mHigh;
    float mG = 0.0f, mA1 = 0.0f, mA2 = 0.0f, mA3 = 0.0f, mK = 0.0f;

    bool init(float rate) {
        initBase(rate);
        mCutoff.configure(mSmoothCoeff);
        mRes.configure(mSmoothCoeff);
        mHigh.configure(mSmoothCoeff);
        return true;
    }

    void activate() {
        mIc1[0] = mIc1[1] = mIc2[0] = mIc2[1] = 0.0f;
        mSnap = true;
    }

    void setCoeffs(float g, float k) {
        mG = g;
        mK = k;
        mA1 = 1.0f / (1.0f + g * (g + mK));
        mA2 = g * mA1;
        mA3 = g * mA2;
    }

    // `high` is how much of what comes out is the high-pass, 0 or 1 but while
    // the switch moves.
    inline float process(int ch, float x, float high) {
        const float v3 = x - mIc2[ch];
        const float v1 = mA1 * mIc1[ch] + mA2 * v3;
        const float v2 = mIc2[ch] + mA2 * mIc1[ch] + mA3 * v3;
        mIc1[ch] = flush(2.0f * v1 - mIc1[ch]);
        mIc2[ch] = flush(2.0f * v2 - mIc2[ch]);
        return high <= 0.0f ? v2 : high >= 1.0f ? x - mK * v1 - v2 : v2 + high * (x - mK * v1 - 2.0f * v2);
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;

        // 0.49 * rate keeps tan() well short of its pole at Nyquist.
        const float maxHz = 0.49f * mRate;
        const float highTarget = ctl(kMode) >= 0.5f ? 1.0f : 0.0f;
        const float cutoffTarget = clampf(ctl(kCutoffHz), 10.0f, maxHz);
        const float resTarget = clampf(ctl(kResonance), 0.5f, 16.0f);
        const bool first = mSnap;
        snapAll({{&mCutoff, cutoffTarget}, {&mRes, resTarget}, {&mHigh, highTarget}});
        if (first) setCoeffs(std::tan(kPi * cutoffTarget / mRate), 1.0f / resTarget);

        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float g = std::tan(kPi * mCutoff.step(cutoffTarget) / mRate), k = 1.0f / mRes.step(resTarget);
            const bool moves = g != mG || k != mK;
            const float gInc = (g - mG) / static_cast<float>(n), kInc = (k - mK) / static_cast<float>(n);
            Slide highPart(mHigh, highTarget, n);

            for (unsigned long i = done; i < done + n; ++i) {
                if (moves) i + 1 == done + n ? setCoeffs(g, k) : setCoeffs(mG + gInc, mK + kInc);
                const float high = std::fabs(highPart.next() - highTarget) < 1e-4f ? highTarget : highPart.at;
                const float l = io.inL[i];
                const float r = io.inR[i];
                io.outL[i] = process(0, l, high);
                io.outR[i] = process(1, r, high);
            }
            done += n;
        }
    }
};

/*** Pitch correction *****************************************************/

// The voice brought onto a key; the work is in PitchTune.h. The two controls
// that point outwards say what is heard and where it is taken, for the screen.
struct Tune : EffectBase<11> {
    enum Port { kKey, kScale, kSpeedMs, kAmount, kA4, kHeard, kTarget, kInL, kInR, kOutL, kOutR };

    PitchTune mTune;

    bool init(float rate) {
        initBase(rate);
        mTune.init(rate);
        return true;
    }

    void activate() { mTune.reset(); }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        PitchTune::Settings s;
        s.key = static_cast<int>(clampf(ctl(kKey), 0.0f, 11.0f) + 0.5f);
        s.scale = static_cast<int>(clampf(ctl(kScale), 0.0f, PitchTune::kScales - 1.0f) + 0.5f);
        s.speedMs = clampf(ctl(kSpeedMs), 1.0f, 1000.0f);
        s.amount = clampf(ctl(kAmount) * 0.01f, 0.0f, 1.0f);
        s.a4 = clampf(ctl(kA4), 400.0f, 480.0f);
        mTune.process(io.inL, io.inR, io.outL, io.outR, static_cast<int>(count), s);
        if (mPort[kHeard]) *mPort[kHeard] = mTune.heard();
        if (mPort[kTarget]) *mPort[kTarget] = mTune.target();
    }
};

/*** Descriptors ***********************************************************/

constexpr LADSPA_PortDescriptor kCtlIn = LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL;
constexpr LADSPA_PortDescriptor kCtlOut = LADSPA_PORT_OUTPUT | LADSPA_PORT_CONTROL;
constexpr LADSPA_PortDescriptor kAudioIn = LADSPA_PORT_INPUT | LADSPA_PORT_AUDIO;
constexpr LADSPA_PortDescriptor kAudioOut = LADSPA_PORT_OUTPUT | LADSPA_PORT_AUDIO;

constexpr LADSPA_PortRangeHintDescriptor kBounded =
        LADSPA_HINT_BOUNDED_BELOW | LADSPA_HINT_BOUNDED_ABOVE;
constexpr LADSPA_PortRangeHintDescriptor kBoundedLog = kBounded | LADSPA_HINT_LOGARITHMIC;

// Ranges are chosen so the LADSPA default rules land on the intended value: a
// logarithmic 125..8000 Hz port with DEFAULT_MIDDLE is 1 kHz.
const LADSPA_PortDescriptor kEq3Ports[Eq3::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kEq3PortNames[Eq3::kPortCount] = {
        "Low (dB)", "Mid (dB)", "Mid Freq (Hz)", "High (dB)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kEq3Hints[Eq3::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 24.0f},
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 24.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 125.0f, 8000.0f},
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 24.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kCompPorts[Comp::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlOut,
        kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kCompPortNames[Comp::kPortCount] = {
        "Threshold (dB)", "Ratio (:1)", "Attack (ms)", "Release (ms)", "Makeup (dB)", "Holding (dB)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kCompHints[Comp::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_HIGH, -60.0f, 0.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 1.0f, 16.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 1.0f, 100.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 10.0f, 1000.0f},
        {kBounded | LADSPA_HINT_DEFAULT_0, 0.0f, 24.0f},
        {0, 0.0f, 0.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kDelayPorts[Delay::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kDelayPortNames[Delay::kPortCount] = {
        "Time (ms)", "Feedback (%)", "Mix (%)", "Low cut (Hz)", "High cut (Hz)", "Spread (%)", "Bounce (0=Off 1=On)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kDelayHints[Delay::kPortCount] = {
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 20.0f, 2000.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 95.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 100.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MINIMUM, kDelayLowCutHz, 2000.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MAXIMUM, 500.0f, kDelayHighCutHz},
        {kBounded | LADSPA_HINT_DEFAULT_0, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_0, 0.0f, 1.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kReverbPorts[Reverb::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kReverbPortNames[Reverb::kPortCount] = {
        "Size (%)", "Damping (%)", "Pre-delay (ms)", "Mix (%)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kReverbHints[Reverb::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_MIDDLE, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_MIDDLE, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_0, 0.0f, 200.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 100.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kChorusPorts[Chorus::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kChorusPortNames[Chorus::kPortCount] = {
        "Rate (Hz)", "Depth (%)", "Mix (%)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kChorusHints[Chorus::kPortCount] = {
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 0.05f, 10.0f},
        {kBounded | LADSPA_HINT_DEFAULT_MIDDLE, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 100.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kGatePorts[Gate::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kGatePortNames[Gate::kPortCount] = {
        "Threshold (dB)", "Attack (ms)", "Hold (ms)", "Release (ms)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kGateHints[Gate::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_LOW, -80.0f, 0.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_LOW, 0.1f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 500.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 10.0f, 1000.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

// Threshold and ceiling both default to 0 dB: out of the box the limiter is a
// transparent brick wall that only ever stops the master clipping.
const LADSPA_PortDescriptor kLimiterPorts[Limiter::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kLimiterPortNames[Limiter::kPortCount] = {
        "Threshold (dB)", "Ceiling (dB)", "Release (ms)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kLimiterHints[Limiter::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 0.0f},
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 0.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 1.0f, 1000.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

// Mode is an INTEGER port rather than TOGGLED: LADSPA forbids combining
// TOGGLED with bounds, and the UI renders every control port off its bounds.
const LADSPA_PortDescriptor kFilterPorts[Filter::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kFilterPortNames[Filter::kPortCount] = {
        "Mode (0=LP 1=HP)", "Cutoff (Hz)", "Resonance (Q)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kFilterHints[Filter::kPortCount] = {
        {kBounded | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_0, 0.0f, 1.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MAXIMUM, 20.0f, 20000.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MINIMUM, 0.707f, 16.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kTpPorts[TruePeakLimiter::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const LADSPA_PortDescriptor kGainPorts[Gain::kPortCount] = {
        kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kGainPortNames[Gain::kPortCount] = {
        "Gain (dB)", "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kGainHints[Gain::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 24.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kEq8Ports[GraphicEq::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn,
        kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kEq8PortNames[GraphicEq::kPortCount] = {
        "100 Hz (dB)", "200 Hz (dB)", "400 Hz (dB)", "800 Hz (dB)",
        "1.6 kHz (dB)", "3.2 kHz (dB)", "6.4 kHz (dB)", "12.8 kHz (dB)", "Level (dB)",
        "Input L", "Input R", "Output L", "Output R"};
constexpr LADSPA_PortRangeHint kEq8Band = {kBounded | LADSPA_HINT_DEFAULT_0, -15.0f, 15.0f};
const LADSPA_PortRangeHint kEq8Hints[GraphicEq::kPortCount] = {
        kEq8Band, kEq8Band, kEq8Band, kEq8Band, kEq8Band, kEq8Band, kEq8Band, kEq8Band, kEq8Band,
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kMudPorts[MudGuard::kPortCount] = {
        kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kMudPortNames[MudGuard::kPortCount] = {
        "Frequency (Hz)", "Most cut (dB)", "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kMudHints[MudGuard::kPortCount] = {
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 150.0f, 800.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 12.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kTremoloPorts[Tremolo::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kTremoloPortNames[Tremolo::kPortCount] = {
        "Speed (Hz)", "Spread (deg)", "Depth (%)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kTremoloHints[Tremolo::kPortCount] = {
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 0.05f, 15.0f},
        {kBounded | LADSPA_HINT_DEFAULT_MAXIMUM, 0.0f, 180.0f},
        {kBounded | LADSPA_HINT_DEFAULT_MIDDLE, 0.0f, 100.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kPhaserPorts[Phaser::kPortCount] = {
        kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kPhaserPortNames[Phaser::kPortCount] = {
        "Speed (Hz)", "Resonance (0=Low 1=High)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kPhaserHints[Phaser::kPortCount] = {
        {kBoundedLog | LADSPA_HINT_DEFAULT_LOW, 0.05f, 8.0f},
        {kBounded | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_0, 0.0f, 1.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kDoublerPorts[Doubler::kPortCount] = {
        kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kDoublerPortNames[Doubler::kPortCount] = {
        "Depth (%)", "Spread (%)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kDoublerHints[Doubler::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_MAXIMUM, 0.0f, 100.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kDrivePorts[Drive::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kDrivePortNames[Drive::kPortCount] = {
        "Drive", "Tone (Hz)", "Level (dB)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kDriveHints[Drive::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 10.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 500.0f, 20000.0f},
        {kBounded | LADSPA_HINT_DEFAULT_0, -24.0f, 24.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kOptoPorts[Opto::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlOut, kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kOptoPortNames[Opto::kPortCount] = {
        "Gain", "Squeeze", "Mode (0=Compress 1=Limit)", "Holding (dB)",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kOptoHints[Opto::kPortCount] = {
        {kBounded | LADSPA_HINT_DEFAULT_MIDDLE, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_LOW, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_0, 0.0f, 1.0f},
        {0, 0.0f, 0.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

const LADSPA_PortDescriptor kTunePorts[Tune::kPortCount] = {
        kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlIn, kCtlOut, kCtlOut,
        kAudioIn, kAudioIn, kAudioOut, kAudioOut};
const char* const kTunePortNames[Tune::kPortCount] = {
        "Key", "Scale", "Speed (ms)", "Amount (%)", "Tuning (Hz)", "Heard", "Target",
        "Input L", "Input R", "Output L", "Output R"};
const LADSPA_PortRangeHint kTuneHints[Tune::kPortCount] = {
        {kBounded | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_0, 0.0f, 11.0f},
        {kBounded | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_0, 0.0f, PitchTune::kScales - 1.0f},
        {kBoundedLog | LADSPA_HINT_DEFAULT_MIDDLE, 4.0f, 400.0f},
        {kBounded | LADSPA_HINT_DEFAULT_MAXIMUM, 0.0f, 100.0f},
        {kBounded | LADSPA_HINT_DEFAULT_440, 415.0f, 466.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f},
        {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}, {0, 0.0f, 0.0f}};

template <class T>
LADSPA_Handle instantiateEffect(const LADSPA_Descriptor*, unsigned long rate) {
    T* self = new (std::nothrow) T();
    if (!self) return nullptr;
    if (!self->init(static_cast<float>(rate))) {
        delete self;
        return nullptr;
    }
    return self;
}

template <class T>
void connectEffectPort(LADSPA_Handle handle, unsigned long port, LADSPA_Data* data) {
    if (port < T::kPortCount) static_cast<T*>(handle)->mPort[port] = data;
}

template <class T>
void activateEffect(LADSPA_Handle handle) {
    static_cast<T*>(handle)->activate();
}

template <class T>
void runEffect(LADSPA_Handle handle, unsigned long count) {
    static_cast<T*>(handle)->run(count);
}

template <class T>
void cleanupEffect(LADSPA_Handle handle) {
    delete static_cast<T*>(handle);
}

template <class T>
LADSPA_Descriptor describe(unsigned long id, const char* label, const char* name,
                           const LADSPA_PortDescriptor* ports,
                           const char* const* portNames,
                           const LADSPA_PortRangeHint* hints) {
    LADSPA_Descriptor d = {};
    d.UniqueID = id;
    d.Label = label;
    d.Properties = LADSPA_PROPERTY_HARD_RT_CAPABLE;
    d.Name = name;
    d.Maker = "PAW";
    d.Copyright = "GPL-3.0-or-later";
    d.PortCount = T::kPortCount;
    d.PortDescriptors = ports;
    d.PortNames = portNames;
    d.PortRangeHints = hints;
    d.instantiate = &instantiateEffect<T>;
    d.connect_port = &connectEffectPort<T>;
    d.activate = &activateEffect<T>;
    d.run = &runEffect<T>;
    d.cleanup = &cleanupEffect<T>;
    return d;
}

#include "LibraryEffects.h"

}  // namespace

const LADSPA_Descriptor* pawBuiltinDescriptor(unsigned long index) {
    // IDs are local to the built-in set; nothing dlopens these, so they need
    // no registration with the LADSPA ID authority.
    static const LADSPA_Descriptor kEq3 = describe<Eq3>(
            0xD0B01, "paw_eq3", "PAW 3-Band EQ",
            kEq3Ports, kEq3PortNames, kEq3Hints);
    static const LADSPA_Descriptor kComp = describe<Comp>(
            0xD0B02, "paw_comp", "PAW Compressor",
            kCompPorts, kCompPortNames, kCompHints);
    static const LADSPA_Descriptor kDelay = describe<Delay>(
            0xD0B03, "paw_delay", "PAW Delay",
            kDelayPorts, kDelayPortNames, kDelayHints);
    static const LADSPA_Descriptor kReverb = describe<Reverb>(
            0xD0B04, "paw_reverb", "PAW Reverb",
            kReverbPorts, kReverbPortNames, kReverbHints);
    static const LADSPA_Descriptor kChorus = describe<Chorus>(
            0xD0B05, "paw_chorus", "PAW Chorus",
            kChorusPorts, kChorusPortNames, kChorusHints);
    static const LADSPA_Descriptor kGate = describe<Gate>(
            0xD0B06, "paw_gate", "PAW Noise Gate",
            kGatePorts, kGatePortNames, kGateHints);
    static const LADSPA_Descriptor kLimiter = describe<Limiter>(
            0xD0B07, "paw_limiter", "PAW Limiter",
            kLimiterPorts, kLimiterPortNames, kLimiterHints);
    static const LADSPA_Descriptor kFilter = describe<Filter>(
            0xD0B08, "paw_filter", "PAW Filter",
            kFilterPorts, kFilterPortNames, kFilterHints);
    static const LADSPA_Descriptor kTruePeak = describe<TruePeakLimiter>(
            0xD0B0A, "paw_tplimiter", "PAW True Peak Limiter",
            kTpPorts, kLimiterPortNames, kLimiterHints);
    static const LADSPA_Descriptor kGain = describe<Gain>(
            0xD0B09, "paw_gain", "PAW Gain",
            kGainPorts, kGainPortNames, kGainHints);
    static const LADSPA_Descriptor kEq8 = describe<GraphicEq>(
            0xD0B0B, "paw_eq8", "PAW Graphic EQ",
            kEq8Ports, kEq8PortNames, kEq8Hints);
    static const LADSPA_Descriptor kMud = describe<MudGuard>(
            0xD0B0C, "paw_mud", "PAW Mud Guard",
            kMudPorts, kMudPortNames, kMudHints);

    static const LADSPA_Descriptor kTune = describe<Tune>(
            0xD0B0D, "paw_tune", "PAW Pitch Correction",
            kTunePorts, kTunePortNames, kTuneHints);
    static const LADSPA_Descriptor kOpto = describe<Opto>(
            0xD0B0E, "paw_opto", "PAW Opto Compressor",
            kOptoPorts, kOptoPortNames, kOptoHints);
    static const LADSPA_Descriptor kTremolo = describe<Tremolo>(
            0xD0B0F, "paw_tremolo", "PAW Tremolo and Pan",
            kTremoloPorts, kTremoloPortNames, kTremoloHints);
    static const LADSPA_Descriptor kDriveFx = describe<Drive>(
            0xD0B10, "paw_drive", "PAW Drive",
            kDrivePorts, kDrivePortNames, kDriveHints);
    static const LADSPA_Descriptor kDoublerFx = describe<Doubler>(
            0xD0B11, "paw_doubler", "PAW Doubler",
            kDoublerPorts, kDoublerPortNames, kDoublerHints);
    static const LADSPA_Descriptor kPhaserFx = describe<Phaser>(
            0xD0B12, "paw_phaser", "PAW Phaser",
            kPhaserPorts, kPhaserPortNames, kPhaserHints);

    // The library, in LibraryEffects.h.
    static const LADSPA_Descriptor kLibrary[] = {
            describeKnobs<Fet>(0xD0B13, "paw_fet", "PAW Fast Compressor"),
            describeKnobs<MultiBand>(0xD0B14, "paw_multiband", "PAW Multiband Compressor"),
            describeKnobs<Shaper>(0xD0B15, "paw_shaper", "PAW Shaper"),
            describeKnobs<PictureEq>(0xD0B16, "paw_picture_eq", "PAW Picture EQ"),
            describeKnobs<Plate>(0xD0B17, "paw_plate", "PAW Plate Reverb"),
            describeKnobs<Shimmer>(0xD0B18, "paw_shimmer", "PAW Shimmer"),
            describeKnobs<Spring>(0xD0B19, "paw_spring", "PAW Spring Reverb"),
            describeKnobs<Flanger>(0xD0B1A, "paw_flanger", "PAW Flanger"),
            describeKnobs<Vibrato>(0xD0B1B, "paw_vibrato", "PAW Vibrato"),
            describeKnobs<MovingFilter>(0xD0B1C, "paw_moving_filter", "PAW Moving Filter"),
            describeKnobs<Gater>(0xD0B1D, "paw_gater", "PAW Gater"),
            describeKnobs<Pumper>(0xD0B1E, "paw_pumper", "PAW Pumper"),
            describeKnobs<Reverser>(0xD0B1F, "paw_reverser", "PAW Reverser"),
            describeKnobs<Crusher>(0xD0B20, "paw_crusher", "PAW Crusher"),
            describeKnobs<Tape>(0xD0B21, "paw_tape", "PAW Tape"),
            describeKnobs<Exciter>(0xD0B22, "paw_exciter", "PAW Exciter"),
            describeKnobs<Amp>(0xD0B23, "paw_amp", "PAW Amp and Speaker"),
            describeKnobs<Width>(0xD0B24, "paw_width", "PAW Width"),
            describeKnobs<VoiceShift>(0xD0B25, "paw_voice", "PAW Voice Shifter"),
            describeKnobs<Harmony>(0xD0B26, "paw_harmony", "PAW Harmony"),
            describeKnobs<Brighter>(0xD0B27, "paw_brighter", "PAW Brighter"),
            describeKnobs<Bassy>(0xD0B28, "paw_bassy", "PAW Bassy"),
            describeKnobs<Clearer>(0xD0B29, "paw_clearer", "PAW Clearer"),
            describeKnobs<Punchy>(0xD0B2A, "paw_punchy", "PAW Punchy"),
            describeKnobs<Leveller>(0xD0B2B, "paw_leveller", "PAW Leveller"),
            describeKnobs<Roomy>(0xD0B2C, "paw_roomy", "PAW Roomy"),
            describeKnobs<Dirty>(0xD0B2D, "paw_dirty", "PAW Dirty"),
            describeKnobs<Toasty>(0xD0B2E, "paw_toasty", "PAW Toasty"),
            describeKnobs<FineEq>(0xD0B2F, "paw_eq15", "PAW Fine EQ"),
            describeKnobs<Maximizer>(0xD0B30, "paw_maximizer", "PAW Maximizer"),
            describeKnobs<MakeRoom>(0xD0B31, "paw_make_room", "PAW Make Room"),
    };
    constexpr unsigned long kFirst = 18;
    static_assert(kFirst + std::size(kLibrary) == kPawBuiltinCount, "count them in BuiltinEffects.h");
    if (index >= kFirst) return index < kPawBuiltinCount ? &kLibrary[index - kFirst] : nullptr;

    switch (index) {
        case 0: return &kEq3;
        case 1: return &kComp;
        case 2: return &kDelay;
        case 3: return &kReverb;
        case 4: return &kChorus;
        case 5: return &kGate;
        case 6: return &kLimiter;
        case 7: return &kFilter;
        case 8: return &kGain;
        case 9: return &kTruePeak;
        case 10: return &kEq8;
        case 11: return &kMud;
        case 12: return &kTune;
        case 13: return &kOpto;
        case 14: return &kTremolo;
        case 15: return &kDriveFx;
        case 16: return &kDoublerFx;
        case 17: return &kPhaserFx;
        default: return nullptr;
    }
}

namespace {
// Where an effect keeps the song's position, for those that have a place for it.
template <class T>
auto songPlaceOf(T* fx, int) -> decltype(&fx->mWave.songFrame) { return &fx->mWave.songFrame; }
template <class T>
auto songPlaceOf(T* fx, long) -> decltype(&fx->mGrid.songFrame) { return &fx->mGrid.songFrame; }

template <class... T>
int64_t* songPlace(const LADSPA_Descriptor* d, LADSPA_Handle h) {
    int64_t* found = nullptr;
    ((d->run == &runEffect<T> ? (found = songPlaceOf(static_cast<T*>(h), 0), 0) : 0), ...);
    return found;
}
int64_t* placeIn(const LADSPA_Descriptor* d, LADSPA_Handle h) {
    return songPlace<Tremolo, Phaser, Flanger, Vibrato, MovingFilter, Gater, Pumper, Reverser>(d, h);
}
}  // namespace

bool pawFollowsSong(const LADSPA_Descriptor* d) {
    return d->run == &runEffect<Tremolo> || d->run == &runEffect<Phaser> || d->run == &runEffect<Flanger> || d->run == &runEffect<Vibrato> ||
           d->run == &runEffect<MovingFilter> || d->run == &runEffect<Gater> || d->run == &runEffect<Pumper> || d->run == &runEffect<Reverser>;
}

void pawSongPosition(const LADSPA_Descriptor* d, LADSPA_Handle handle, int64_t frame) {
    if (int64_t* place = placeIn(d, handle)) *place = frame;
}

bool pawHearsVoices(const LADSPA_Descriptor* d) { return d->run == &runEffect<MakeRoom>; }

void pawVoices(const LADSPA_Descriptor* d, LADSPA_Handle handle, const float* voices) {
    if (pawHearsVoices(d)) static_cast<MakeRoom*>(handle)->mVoices = voices;
}

bool pawTakesAtOnce(const LADSPA_Descriptor* d, unsigned long port) {
    return port == 0 && (d->run == &runEffect<Delay> || d->run == &runEffect<Gater> || d->run == &runEffect<Pumper> || d->run == &runEffect<Reverser>);
}

bool pawScope(const LADSPA_Descriptor* d, LADSPA_Handle handle, float* out, unsigned n) {
    if (d->run != &runEffect<PictureEq> || n > PictureEq::kScope / 2) return false;
    static_cast<const PictureEq*>(handle)->look(out, n);
    return true;
}

int pawLateness(const LADSPA_Descriptor* d, double rate) {
    if (d->run == &runEffect<TruePeakLimiter>) return PeakGuard::kDelay;
    if (d->run == &runEffect<Maximizer>) return PeakGuard::kDelay + 3;  // and the clipper
    if (d->run == &runEffect<Amp>) return 4;
    if (d->run == &runEffect<Tune> || d->run == &runEffect<VoiceShift>) return PitchTune::lateness(rate);
    return 0;
}

int64_t pawKeeps(const LADSPA_Descriptor* d, const float* controls, double rate) {
    auto ms = [&](float v, float most) { return 0.001 * clampf(v, 0.0f, most) * rate; };
    const auto spare = static_cast<int64_t>(0.05 * rate);
    // The later pair of Spread, and the bounce to the other side and back, come on top of the time.
    if (d->run == &runEffect<Delay>)
        return static_cast<int64_t>(ms(controls[Delay::kTimeMs], kMaxDelaySec * 1000.0f) * (controls[Delay::kBounce] >= 0.5f ? 2.0 : 1.0) + kDelaySpreadSec * rate) + spare;
    // What went in at the start of a slice comes out at the end of the next.
    if (d->run == &runEffect<Reverser>) return static_cast<int64_t>(2.0 * ms(controls[Reverser::kTimeMs], kSliceMaxMs) + 0.012 * rate) + spare;
    for (unsigned long i = 0; i < kPawBuiltinCount; ++i)
        // The rooms and everything short: dense from the first moment on.
        if (pawBuiltinDescriptor(i) == d) return static_cast<int64_t>(0.5 * rate);
    return -1;
}

bool pawDrySide(const LADSPA_Descriptor* d, LADSPA_Handle handle, float* l, float* r, unsigned long n) {
    if (n == 0) return d->run == &runEffect<MultiBand> || d->run == &runEffect<Maximizer> || d->run == &runEffect<Amp>;
    const DrySide* dry = d->run == &runEffect<MultiBand>   ? &static_cast<const MultiBand*>(handle)->mDry
                         : d->run == &runEffect<Maximizer> ? &static_cast<const Maximizer*>(handle)->mDry
                         : d->run == &runEffect<Amp>       ? &static_cast<const Amp*>(handle)->mDry
                                                           : nullptr;
    if (!dry || n > DrySide::kMost) return false;
    std::copy_n(dry->side[0].data(), n, l);
    std::copy_n(dry->side[1].data(), n, r);
    return true;
}
