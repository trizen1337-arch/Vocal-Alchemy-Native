// Moves a voice's pitch and leaves the voice alone.
//
// Copyright (C) 2026 Vocal Alchemy contributors
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include "PitchTune.h"

// A sung vowel is one short wave, again and again: how often it comes is the
// note, what it looks like is the singer. So single waves are cut out, each
// under a soft window two cycles wide, and laid down closer together for a
// higher note or further apart for a lower one. Played a little faster or
// slower themselves, they make a smaller or a bigger singer (Hamon, Moulines
// and Charpentier's PSOLA, run as the voice comes in).
//
// Between the notes, on breath and consonants, the pieces go down exactly as
// they were cut and add up to what came in, lateness() behind it. A moved voice
// wanders around that by half of one of its cycles.
class VoiceGrains : public PitchTune {
public:
    static constexpr int kVoices = 2;

    struct Voice {
        float semis = 0.0f;  // the note, against the one sung
        float size = 0.0f;   // the singer; +12 is half as big
    };

    void start(float rate) {
        init(rate);
        mFollow = 1.0f - std::exp(-1.0f / (0.04f * rate));
        mSettle = 1.0f - std::exp(-1.0f / (0.012f * rate));
        rest();
    }
    void rest() {
        reset();
        mIn = 0.0f;
        for (Player& p : mPlayers) p = Player();
    }

    float hears() const { return mHeard; }  // MIDI number, 0 for none
    int note() const { return mNote; }       // the scale's note next to it
    int hopFrames() const { return mHop; }

    // The note `steps` further on in the scale.
    static int stepped(int note, int steps, int key, int scale) {
        const unsigned mask = scaleMask(scale);
        const int way = steps < 0 ? -1 : 1;
        for (int left = std::abs(steps); left > 0;) {
            note += way;
            if ((mask >> (((note - key) % 12 + 12) % 12)) & 1u) --left;
        }
        return note;
    }

    void take(float l, float r, const Settings& s) {
        listen(l, r, s);
        mIn += mFollow * (l * l + r * r - mIn);
    }
    void next() { ++mWrite; }

    // One voice's next sample. Call between take() and next().
    void sound(int which, const Voice& v, float& l, float& r) {
        Player& p = mPlayers[which];
        const double now = static_cast<double>(mWrite);
        if (p.nextAt < now - 4096.0) p.nextAt = now;  // first of all, or after a gap
        while (p.nextAt <= now) {
            const float cycle = mVoiced ? mPeriod : mRate * 0.006f;
            const float ratio = mVoiced ? std::exp2(std::clamp(v.semis, -24.0f, 24.0f) / 12.0f) : 1.0f;
            const float speed = std::exp2(std::clamp(v.size, -12.0f, 12.0f) / 12.0f);
            const float half = cycle / speed, space = cycle / ratio;
            // As close to being on time as whole cycles on from the last one
            // allow, so that the waves lie on each other, and no fresher than
            // can be read to its end.
            const double newest = p.nextAt - (kTaps / 2 + 2) + std::min(static_cast<double>(cycle), 2.0 * half - cycle);
            const double aim = std::min(newest, p.nextAt + half - lateness(mRate));
            double centre = aim;
            if (mVoiced && p.last > aim - 4096.0 && p.last <= newest) {
                centre = p.last + std::round((aim - p.last) / cycle) * cycle;
                if (centre > newest) centre -= cycle;
            }
            p.last = centre;
            for (Grain& g : p.grains) {
                if (g.on) continue;
                g.on = true;
                g.at = now - p.nextAt;
                g.length = 2.0f * half;
                g.from = centre - cycle;
                g.speed = speed;
                // Closer together they pile up, further apart they thin out.
                g.gain = std::clamp(std::sqrt(space / half), 0.6f, 1.4f);
                break;
            }
            p.nextAt += space;
        }
        l = r = 0.0f;
        for (Grain& g : p.grains) {
            if (!g.on) continue;
            const float w = 0.5f - 0.5f * std::cos(2.0f * kPi * static_cast<float>(g.at) / g.length);
            float a, b;
            readAt(static_cast<float>(now - (g.from + g.at * g.speed)), a, b);
            l += w * g.gain * a;
            r += w * g.gain * b;
            g.at += 1.0;
            if (g.at >= g.length) g.on = false;
        }
        // Some notes fall on the vowel's strong places and some between them.
        // A singer evens that out, and so does this.
        p.out += mFollow * (l * l + r * r - p.out);
        if ((mWrite & 15) == 0) {
            const float moved = std::min(1.0f, 2.0f * (std::fabs(v.semis) + std::fabs(v.size)));
            const float even = mIn > 1e-9f && p.out > 1e-9f ? std::clamp(std::sqrt(mIn / p.out), 0.5f, 2.0f) : 1.0f;
            p.to = 1.0f + moved * (even - 1.0f);
        }
        p.level += mSettle * (p.to - p.level);
        if (std::fabs(p.level - p.to) < 1e-6f) p.level = p.to;
        l *= p.level;
        r *= p.level;
    }

private:
    struct Grain {
        bool on = false;
        double at = 0.0, from = 0.0;
        float length = 0.0f, speed = 1.0f, gain = 1.0f;
    };
    struct Player {
        Grain grains[12];
        double nextAt = -1e18, last = -1e18;
        float out = 0.0f, to = 1.0f, level = 1.0f;
    } mPlayers[kVoices];
    float mIn = 0.0f, mFollow = 0.0f, mSettle = 0.0f;
};
