// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>

#include "Mix.h"
#include "Sampler.h"
#include "Varispeed.h"

// A pad's sound as a record under a finger.
//
// It plays from the bank the pads play from, so nothing is read or copied for
// it, and it is forgotten when the pad's sound leaves the bank. Places are
// frames of what comes out when the record runs by itself: a pad turned up an
// octave runs through its sound twice as fast here too, one that plays
// backwards runs backwards.
//
// A hand comes as steps, 60 to 120 a second. The record follows a line through
// them with a spring that knows how fast the line runs, so it lags by about
// one step and a few ms, doesn't swing past a hand that stops, and turns round without a
// click. A record that stands still is silent, like one under a needle.
//
// Everything here but the two published numbers belongs to the audio callback:
// no locks, no allocation, no waiting.
class ScratchDeck {
public:
    enum What : int32_t { Off = 0, On, Grab, Turn, LetGo, Motor, Cut };
    // index: On, the sound in the bank. a: Turn, frames the hand moved it;
    // Motor and Cut, 1 or 0. b: Turn, the ms it took.
    struct Event {
        int32_t what;
        int32_t index;
        float a, b;
    };

    static constexpr double kRate = 48000.0;
    static constexpr double kSpring = 250.0 / kRate;  // how closely it follows: 4 ms
    static constexpr double kSpare = 0.003;           // s: a step may come so late and is not missed
    static constexpr double kMakeUp = 0.050;          // s
    static constexpr double kFastest = 16.0;          // times its own speed
    static constexpr double kStill = 0.12;            // slower than this it fades out
    static constexpr int kSoft = 96;                  // 2 ms: ends, the cut, on and off
    static constexpr float kStep = 1.0f / kSoft;

    void take(const Event& e, const SampleBank* bank) {
        switch (e.what) {
            case Off: mOn = mNext = false; break;
            case On:
                mOn = mNext = false;
                if (!bank || e.index < 0 || e.index >= static_cast<int>(bank->samples.size())) break;
                mNextSound = bank->samples[e.index].id;
                mNextTrack = bank->samples[e.index].trackId;
                mNext = true;  // when the one before has faded
                if (mGate <= 0.0f) start(bank);
                break;
            case Grab:
                mHeld = true;
                mHand = mAt;
                mLine = 0.0;
                mGoal = mAt;
                break;
            case Turn: {
                if (!mHeld || !std::isfinite(e.a)) break;
                const double n = (std::isfinite(e.b) ? std::clamp<double>(e.b, 2.0, 30.0) : 8.0) * kRate / 1000.0;
                // The hand's own speed, by the screen's clock: when a step gets
                // here says little, bursts being what they are. What the line
                // is too far behind or ahead is made up over a few steps.
                const double pull = e.a / n, spare = kSpare * kRate, behind = mGoal - mHand;
                mGoal = std::clamp(mGoal + e.a, 0.0, mSpan);
                const double way = mGoal - mHand, least = std::fabs(way) / (1.5 * (n + spare));
                mLine = pull + (behind - pull * spare) / (kMakeUp * kRate);
                if (mLine * way <= 0.0 || std::fabs(mLine) < least) mLine = std::copysign(least, way);
                mLine = std::clamp(mLine, -kFastest, kFastest);
                break;
            }
            case LetGo: mHeld = false; break;
            case Motor:
                mMotor = e.a > 0.5f;
                if (mMotor && mAt >= mSpan - 1.0) mAt = 0.0;
                break;
            case Cut: mCut = e.a > 0.5f; break;
            default: break;
        }
        // Silenced by the cut there is no fade left, so nothing renders after Off to say so.
        publish();
    }

    // Keep controls queued until the replacement pad can receive them.
    bool readyForInput(const SampleBank* bank) {
        if (mNext && mGate <= 0.0f) start(bank);
        return !mNext;
    }

    // Something of it may sound or move in the next burst.
    bool active() const { return mOn || mNext || mGate > 0.0f; }
    int track() const { return mNext && mGate <= 0.0f ? mNextTrack : mTrack; }

    // Adds itself to dst, frames of stereo; dst null: it only moves.
    void render(const SampleBank* bank, float* dst, int frames) {
        if (mNext && mGate <= 0.0f) start(bank);
        if (bank != mBank || !bank) find(bank);
        if (mIndex < 0) {
            mOn = false;
            mGate = 0.0f;
            publish();
            return;
        }
        const Sample& s = bank->samples[mIndex];
        const SampleShape& how = s.shape;
        const auto from = static_cast<double>(s.from()), to = static_cast<double>(s.to());
        mSpan = std::max(0.0, (to - from) / how.rate);
        const PanGains level = panGains(how.gain, how.pan);
        const Varispeed& vari = Varispeed::get();
        const float* const sound = s.audio->data();

        for (int i = 0; i < frames; ++i) {
            if (mHeld) {
                double line = mLine;
                if (std::fabs(mGoal - mHand) <= std::fabs(line)) { line = mGoal - mHand; mLine = 0.0; }
                mHand += line;
                mSpeed += kSpring * kSpring * (mHand - mAt) + 2.0 * kSpring * (line - mSpeed);
            } else {
                // The motor takes it along in 60 ms; without it, it runs out in 90.
                mSpeed += ((mMotor ? 1.0 : 0.0) - mSpeed) / (mMotor ? 0.02 * kRate : 0.03 * kRate);
            }
            mSpeed = std::clamp(mSpeed, -kFastest, kFastest);
            mAt += mSpeed;
            if (mAt < 0.0 || mAt > mSpan) {
                mAt = std::clamp(mAt, 0.0, mSpan);
                mSpeed = 0.0;
                if (!mHeld && mAt > 0.0) mMotor = false;  // the end of the record
            }

            const float open = mOn && !mCut ? 1.0f : 0.0f;
            mGate += std::clamp(open - mGate, -kStep, kStep);
            const double pace = std::fabs(mSpeed);
            if (mGate <= 0.0f || pace < 1e-4 || !dst) continue;
            const double slow = std::min(1.0, pace / kStill);
            const double edge = std::min(1.0, std::min(mAt, mSpan - mAt) / kSoft);
            const auto g = static_cast<float>(slow * slow * (3.0 - 2.0 * slow) * edge) * mGate;
            if (g <= 0.0f) continue;
            const double place = mAt * how.rate;
            float l, r;
            vari.read(sound, s.frames, how.reverse ? to - 1.0 - place : from + place, mSpeed * how.rate, l, r);
            dst[2 * i] += l * g * level.l;
            dst[2 * i + 1] += r * g * level.r;
        }
        publish();
    }

    // Any thread. Where the record is, in frames, or -1 when there is none.
    int64_t place() const { return mPlace.load(std::memory_order_relaxed); }
    bool turning() const { return mTurning.load(std::memory_order_relaxed); }

    // With the callback at rest: as if it had never run.
    void rest() {
        mOn = mNext = false;
        mGate = 0.0f;
        mIndex = -1;
        mBank = nullptr;
        publish();
    }

private:
    void start(const SampleBank* bank) {
        mSound = mNextSound;
        mTrack = mNextTrack;
        mAt = mHand = mGoal = mSpeed = mLine = 0.0;
        mHeld = mMotor = mCut = mNext = false;
        find(bank);
        mOn = mIndex >= 0;
        mSpan = 0.0;
        if (mOn) {
            const Sample& s = bank->samples[mIndex];
            mSpan = (s.to() - s.from()) / s.shape.rate;
        }
    }
    void find(const SampleBank* bank) {
        mBank = bank;
        mIndex = -1;
        if (!bank) return;
        for (size_t i = 0; i < bank->samples.size() && mIndex < 0; ++i)
            if (bank->samples[i].id == mSound && bank->samples[i].trackId == mTrack) mIndex = static_cast<int>(i);
    }
    void publish() {
        mPlace.store(mOn ? static_cast<int64_t>(mAt) : -1, std::memory_order_relaxed);
        mTurning.store(mOn && mMotor, std::memory_order_relaxed);
    }

    const SampleBank* mBank = nullptr;  // the one mIndex counts in
    int mIndex = -1;
    uint64_t mSound = 0;
    int mTrack = 0;
    uint64_t mNextSound = 0;
    int mNextTrack = 0;
    bool mNext = false;
    bool mOn = false, mHeld = false, mMotor = false, mCut = false;
    double mSpan = 0.0;               // frames from its start to its end
    double mAt = 0.0, mSpeed = 0.0;   // the record
    double mHand = 0.0, mLine = 0.0;  // where the hand's line is, and its frames a frame
    double mGoal = 0.0;               // where the hand is
    float mGate = 0.0f;
    std::atomic<int64_t> mPlace{-1};
    std::atomic<bool> mTurning{false};
};
