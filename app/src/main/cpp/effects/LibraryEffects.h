// The effects library: what a vocal producer expects to find beyond the basic
// set in BuiltinEffects.cpp. This file is included there, inside its unnamed
// namespace and after the kit (EffectBase, Smooth, Biquad, tapLine ...), and
// nowhere else.
//
// SPDX-License-Identifier: GPL-3.0-or-later

// ---- controls ------------------------------------------------------------

// One control of an effect: what it is called, where it goes, where it starts.
struct Knob {
    const char* name;
    LADSPA_PortRangeHintDescriptor hint;
    float lo, hi;
};
constexpr LADSPA_PortRangeHintDescriptor kLin = kBounded, kLog = kBoundedLog,
        kInt = kBounded | LADSPA_HINT_INTEGER,
        kAt0 = LADSPA_HINT_DEFAULT_0, kAt1 = LADSPA_HINT_DEFAULT_1, kAt100 = LADSPA_HINT_DEFAULT_100,
        kAtMin = LADSPA_HINT_DEFAULT_MINIMUM, kAtLow = LADSPA_HINT_DEFAULT_LOW, kAtMid = LADSPA_HINT_DEFAULT_MIDDLE,
        kAtHigh = LADSPA_HINT_DEFAULT_HIGH, kAtMax = LADSPA_HINT_DEFAULT_MAXIMUM;
// What the effect says back; see EffectUnit::readouts.
constexpr LADSPA_PortRangeHintDescriptor kSays = 0;

template <class T>
struct KnobTable {
    static constexpr unsigned long N = T::kPortCount;
    LADSPA_PortDescriptor ports[N];
    const char* names[N];
    LADSPA_PortRangeHint hints[N];
    KnobTable() {
        static_assert(std::size(T::kKnobs) == N - 4, "one knob for every control port");
        for (unsigned long i = 0; i < N - 4; ++i) {
            ports[i] = T::kKnobs[i].hint == kSays ? kCtlOut : kCtlIn;
            names[i] = T::kKnobs[i].name;
            hints[i] = {T::kKnobs[i].hint, T::kKnobs[i].lo, T::kKnobs[i].hi};
        }
        const char* const audio[4] = {"Input L", "Input R", "Output L", "Output R"};
        for (unsigned long i = 0; i < 4; ++i) {
            ports[N - 4 + i] = i < 2 ? kAudioIn : kAudioOut;
            names[N - 4 + i] = audio[i];
            hints[N - 4 + i] = {0, 0.0f, 0.0f};
        }
    }
};

template <class T>
LADSPA_Descriptor describeKnobs(unsigned long id, const char* label, const char* name) {
    static const KnobTable<T> table;
    return describe<T>(id, label, name, table.ports, table.names, table.hints);
}

// ---- parts ---------------------------------------------------------------

// A delay line of its own, power of two long.
struct Line {
    std::vector<float> buf;
    unsigned long mask = 0, at = 0;
    void size(float samples) {
        unsigned long n = 16;
        while (n < static_cast<unsigned long>(samples) + 8) n <<= 1;
        buf.assign(n, 0.0f);
        mask = n - 1;
    }
    void clear() { std::fill(buf.begin(), buf.end(), 0.0f); at = 0; }
    void write(float v) { buf[at & mask] = flush(v); ++at; }
    // `d` whole samples ago, 1 being the last one written.
    float back(unsigned long d) const { return buf[(at - d) & mask]; }
    // Between samples, with a curve through four of them: moving reads stay
    // clean on top, where a straight line dulls. d >= 2.
    float read(float d) const {
        const unsigned long k = static_cast<unsigned long>(d);
        const float f = d - static_cast<float>(k);
        const float a = back(k - 1), b = back(k), c = back(k + 1), e = back(k + 2);
        const float c1 = 0.5f * (c - a), c2 = a - 2.5f * b + 2.0f * c - 0.5f * e, c3 = 0.5f * (e - a) + 1.5f * (b - c);
        return ((c3 * f + c2) * f + c1) * f + b;
    }
};

// Two-pole filter whose corner may move every sample (Simper's form).
struct Svf {
    float s1 = 0.0f, s2 = 0.0f, k = 1.0f, a1 = 0.0f, a2 = 0.0f, a3 = 0.0f, low = 0.0f, band = 0.0f, high = 0.0f;
    void set(float hz, float q, float rate) {
        const float g = std::tan(kPi * std::min(hz, 0.48f * rate) / rate);
        k = 1.0f / q;
        a1 = 1.0f / (1.0f + g * (g + k));
        a2 = g * a1;
        a3 = g * a2;
    }
    void run(float x) {
        const float v3 = x - s2;
        band = a1 * s1 + a2 * v3;
        low = s2 + a2 * s1 + a3 * v3;
        s1 = flush(2.0f * band - s1);
        s2 = flush(2.0f * low - s2);
        high = x - k * band - low;
    }
    void reset() { s1 = s2 = low = band = high = 0.0f; }
};

// Splits at one frequency into two sides that add up flat (Linkwitz-Riley).
struct Split {
    Biquad low[2], high[2];
    void set(float hz, float rate) {
        for (auto& b : low) b.setCut(true, hz, rate);
        for (auto& b : high) b.setCut(false, hz, rate);
    }
    void run(int c, float x, float& l, float& h) {
        l = low[1].process(c, low[0].process(c, x));
        h = high[1].process(c, high[0].process(c, x));
    }
    void reset() { for (int i = 0; i < 2; ++i) { low[i].reset(); high[i].reset(); } }
};

inline float peakOf(float l, float r) { return std::fmax(std::fabs(l), std::fabs(r)); }
inline float toDb(float v) { return 20.0f * std::log10(std::fmax(v, 1e-9f)); }

// Where a slice of the song's time begins, for what goes by its beat. While
// the song stands still it counts on by itself.
struct SongGrid {
    int64_t songFrame = -1;
    double pos = 0.0;  // frames into the slice
    void reset() { songFrame = -1; pos = 0.0; }
    void begin(double slice) {
        if (songFrame >= 0) pos = std::fmod(static_cast<double>(songFrame), slice);
        else if (pos >= slice) pos = std::fmod(pos, slice);
        songFrame = -1;
    }
    // True on the frame a slice begins.
    bool step(double slice) {
        const bool first = pos < 1.0;
        pos += 1.0;
        if (pos >= slice) pos -= slice;
        return first;
    }
};

constexpr float kSliceMinMs = 20.0f, kSliceMaxMs = 2000.0f;  // NoteLength has the same

// ---- dynamics ------------------------------------------------------------

// The fast one: the voice is pushed into a threshold that doesn't move, and
// caught within a fraction of a millisecond. More Input is more squeeze.
struct Fet : EffectBase<10> {
    enum Port { kInput, kOutput, kAttackMs, kReleaseMs, kRatio, kHolding, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Input (dB)", kLin | kAtMid, 0.0f, 24.0f}, {"Output (dB)", kLin | kAt0, -24.0f, 24.0f},
            {"Attack (ms)", kLog | kAtMid, 0.02f, 5.0f}, {"Release (ms)", kLog | kAtMid, 50.0f, 1100.0f},
            {"Ratio (:1)", kLog | kAtMid, 2.0f, 20.0f}, {"Holding (dB)", kSays, 0, 0}};
    static constexpr float kThreshDb = -10.0f, kHalfKnee = 3.0f;

    float mHeld = 0.0f;
    Smooth mIn, mOut, mSlope;

    bool init(float rate) {
        initBase(rate);
        for (Smooth* s : {&mIn, &mOut, &mSlope}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() { mHeld = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float in = clampf(ctl(kInput), 0.0f, 24.0f), out = clampf(ctl(kOutput), -24.0f, 24.0f);
        const float slope = 1.0f - 1.0f / clampf(ctl(kRatio), 1.0f, 100.0f);
        const float attack = ballistic(clampf(ctl(kAttackMs), 0.02f, 100.0f)), release = ballistic(clampf(ctl(kReleaseMs), 5.0f, 5000.0f));
        snapAll({{&mIn, in}, {&mOut, out}, {&mSlope, slope}});
        float most = 0.0f;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            Slide pushed = Slide::gain(mIn, in, n), after = Slide::gain(mOut, out, n), ks(mSlope, slope, n);
            for (unsigned long i = done; i < done + n; ++i) {
                const float push = pushed.next(), up = after.next(), k = ks.next();
                const float l = io.inL[i] * push, r = io.inR[i] * push;
                const float p = peakOf(l, r);
                float want = 0.0f;
                if (p > 0.2f) {  // -14 dB, under the knee
                    const float over = toDb(p) - kThreshDb;
                    if (over > -kHalfKnee) want = k * (over >= kHalfKnee ? over : (over + kHalfKnee) * (over + kHalfKnee) / (4.0f * kHalfKnee));
                }
                mHeld = flush(want + (want > mHeld ? attack : release) * (mHeld - want));
                most = std::fmax(most, mHeld);
                const float g = mHeld > 0.0f ? up * dbToGain(-mHeld) : up;
                io.outL[i] = l * g;
                io.outR[i] = r * g;
            }
            done += n;
        }
        if (mPort[kHolding]) *mPort[kHolding] = most;
    }
};

// The sound as it went in, kept for blending it with what comes out: with its
// phase turned as the effect turns it, or the two would cancel where they meet
// half way around.
struct DrySide {
    static constexpr unsigned long kMost = 4096;
    std::vector<float> side[2];
    void size() { for (auto& s : side) s.assign(kMost, 0.0f); }
    void keep(int c, unsigned long i, float v) { if (i < kMost) side[c][i] = v; }
};

// Three compressors, for the lows, the middle and the top, so a boomy word
// doesn't pull the whole voice down. Doing nothing, it adds up flat.
struct MultiBand : EffectBase<14> {
    enum Port { kSplit1, kSplit2, kLowFrom, kMidFrom, kHighFrom, kLowGain, kMidGain, kHighGain, kRatio, kHolding, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Low split (Hz)", kLog | kAtMid, 60.0f, 600.0f}, {"High split (Hz)", kLog | kAtMid, 1000.0f, 10000.0f},
            {"Low from (dB)", kLin | kAtMid, -60.0f, 0.0f}, {"Mid from (dB)", kLin | kAtMid, -60.0f, 0.0f}, {"High from (dB)", kLin | kAtMid, -60.0f, 0.0f},
            {"Low gain (dB)", kLin | kAt0, -12.0f, 12.0f}, {"Mid gain (dB)", kLin | kAt0, -12.0f, 12.0f}, {"High gain (dB)", kLin | kAt0, -12.0f, 12.0f},
            {"Ratio (:1)", kLog | kAtLow, 1.0f, 16.0f}, {"Holding (dB)", kSays, 0, 0}};

    Split mFirst, mSecond, mEven;  // mEven turns the lows' phase as mSecond does the rest's
    float mEnv[3] = {}, mHeld[3] = {}, mSet1 = 0.0f, mSet2 = 0.0f;
    Smooth mF1, mF2, mFrom[3], mGain[3], mSlope;
    DrySide mDry;  // splitting turns the phase right around at each split

    bool init(float rate) {
        initBase(rate);
        mDry.size();
        for (Smooth* s : {&mF1, &mF2, &mSlope}) s->configure(mSmoothCoeff);
        for (int b = 0; b < 3; ++b) { mFrom[b].configure(mSmoothCoeff); mGain[b].configure(mSmoothCoeff); }
        return true;
    }
    void activate() {
        mFirst.reset(); mSecond.reset(); mEven.reset();
        std::fill(std::begin(mEnv), std::end(mEnv), 0.0f);
        std::fill(std::begin(mHeld), std::end(mHeld), 0.0f);
        mSet1 = mSet2 = 0.0f;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float f1 = clampf(ctl(kSplit1), 40.0f, 900.0f), f2 = clampf(ctl(kSplit2), 950.0f, 0.4f * mRate);
        const float slope = 1.0f - 1.0f / clampf(ctl(kRatio), 1.0f, 100.0f);
        float from[3], gain[3];
        for (int b = 0; b < 3; ++b) {
            from[b] = clampf(ctl(kLowFrom + b), -80.0f, 0.0f);
            gain[b] = clampf(ctl(kLowGain + b), -24.0f, 24.0f);
            if (mSnap) { mFrom[b].snap(from[b]); mGain[b].snap(gain[b]); }
        }
        snapAll({{&mF1, f1}, {&mF2, f2}, {&mSlope, slope}});
        const float attack[3] = {ballistic(25.0f), ballistic(12.0f), ballistic(4.0f)};
        const float release[3] = {ballistic(220.0f), ballistic(140.0f), ballistic(80.0f)};
        // The peaks of the wave itself, bridged from one to the next.
        const float bridge[3] = {ballistic(60.0f), ballistic(20.0f), ballistic(8.0f)};
        float most = 0.0f;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float a = mF1.step(f1), b2 = mF2.step(f2);
            if (a != mSet1) { mFirst.set(a, mRate); mSet1 = a; }
            if (b2 != mSet2) { mSecond.set(b2, mRate); mEven.set(b2, mRate); mSet2 = b2; }
            Slide ks(mSlope, slope, n);
            Slide at[3] = {Slide::gain(mFrom[0], from[0], n), Slide::gain(mFrom[1], from[1], n), Slide::gain(mFrom[2], from[2], n)};
            Slide make[3] = {Slide::gain(mGain[0], gain[0], n), Slide::gain(mGain[1], gain[1], n), Slide::gain(mGain[2], gain[2], n)};
            for (unsigned long i = done; i < done + n; ++i) {
                const float x[2] = {io.inL[i], io.inR[i]}, k = ks.next();
                float band[3][2];
                for (int c = 0; c < 2; ++c) {
                    float low, rest, l2, h2;
                    mFirst.run(c, x[c], low, rest);
                    mSecond.run(c, rest, band[1][c], band[2][c]);
                    mEven.run(c, low, l2, h2);
                    band[0][c] = l2 + h2;
                }
                for (int c = 0; c < 2; ++c) mDry.keep(c, i, band[0][c] + band[1][c] + band[2][c]);
                float y[2] = {0.0f, 0.0f};
                for (int b = 0; b < 3; ++b) {
                    const float start = at[b].next();
                    const float p = peakOf(band[b][0], band[b][1]);
                    mEnv[b] = p > mEnv[b] ? p : flush(p + bridge[b] * (mEnv[b] - p));
                    const float want = mEnv[b] > start && k > 0.0f ? k * toDb(mEnv[b] / start) : 0.0f;
                    mHeld[b] = flush(want + (want > mHeld[b] ? attack[b] : release[b]) * (mHeld[b] - want));
                    float g = make[b].next();
                    if (mHeld[b] > 1e-4f) g *= dbToGain(-mHeld[b]);
                    most = std::fmax(most, mHeld[b]);
                    y[0] += band[b][0] * g;
                    y[1] += band[b][1] * g;
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
        if (mPort[kHolding]) *mPort[kHolding] = most;
    }
};

// Works on the shape of a sound and not on its level: Attack brings the start
// of every hit or syllable forward or tucks it in, Sustain what rings after.
struct Shaper : EffectBase<7> {
    enum Port { kAttack, kSustain, kLevelDb, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Attack (%)", kLin | kAt0, -100.0f, 100.0f}, {"Sustain (%)", kLin | kAt0, -100.0f, 100.0f}, {"Level (dB)", kLin | kAt0, -24.0f, 24.0f}};

    float mFast = 0.0f, mSlow = 0.0f, mShort = 0.0f, mLong = 0.0f, mTurn = 0.0f;
    Smooth mA, mS, mLevel;

    bool init(float rate) {
        initBase(rate);
        for (Smooth* s : {&mA, &mS, &mLevel}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() { mFast = mSlow = mShort = mLong = mTurn = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float a = clampf(ctl(kAttack), -100.0f, 100.0f) * 0.01f, s = clampf(ctl(kSustain), -100.0f, 100.0f) * 0.01f, lv = clampf(ctl(kLevelDb), -24.0f, 24.0f);
        snapAll({{&mA, a}, {&mS, s}, {&mLevel, lv}});
        const float up = ballistic(1.0f), upSlow = ballistic(30.0f), hold = ballistic(150.0f), quick = ballistic(40.0f), longer = ballistic(500.0f), glide = ballistic(0.7f);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            Slide attack(mA, a, n), sustain(mS, s, n), db(mLevel, lv, n);
            for (unsigned long i = done; i < done + n; ++i) {
                const float p = peakOf(io.inL[i], io.inR[i]), ka = attack.next(), ks = sustain.next(), level = db.next();
                mFast = flush(p + (p > mFast ? up : hold) * (mFast - p));
                mSlow = flush(p + (p > mSlow ? upSlow : hold) * (mSlow - p));
                mShort = flush(p + (p > mShort ? up : quick) * (mShort - p));
                mLong = flush(p + (p > mLong ? up : longer) * (mLong - p));
                float want = 0.0f;
                if (mLong > 1e-5f) {  // under -100 dB there is no shape
                    want = 1.2f * ka * clampf(toDb(mFast + 1e-5f) - toDb(mSlow + 1e-5f), 0.0f, 12.0f) +
                           0.8f * ks * clampf(toDb(mLong + 1e-5f) - toDb(mShort + 1e-5f), 0.0f, 18.0f);
                }
                mTurn = flush(want + glide * (mTurn - want));
                const float g = mTurn == 0.0f && level == 0.0f ? 1.0f : dbToGain(mTurn + level);
                io.outL[i] = io.inL[i] * g;
                io.outR[i] = io.inR[i] * g;
            }
            done += n;
        }
    }
};

// ---- equalizer -----------------------------------------------------------

// The one with a picture: two cuts, two shelves and three bells, each to be
// put anywhere. It keeps the last moment of what comes out for the screen to
// draw the spectrum from.
struct PictureEq : EffectBase<20> {
    enum Port { kLowCut, kLowHz, kLowDb, kF1, kG1, kQ1, kF2, kG2, kQ2, kF3, kG3, kQ3, kHighHz, kHighDb, kHighCut, kLevelDb, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Low cut (Hz)", kLog | kAtMin, 20.0f, 1000.0f},
            {"Low shelf (Hz)", kLog | kAtMid, 40.0f, 600.0f}, {"Low shelf (dB)", kLin | kAt0, -15.0f, 15.0f},
            {"Bell 1 (Hz)", kLog | kAtLow, 80.0f, 12000.0f}, {"Bell 1 (dB)", kLin | kAt0, -15.0f, 15.0f}, {"Bell 1 width (Q)", kLog | kAt1, 0.3f, 10.0f},
            {"Bell 2 (Hz)", kLog | kAtMid, 80.0f, 12000.0f}, {"Bell 2 (dB)", kLin | kAt0, -15.0f, 15.0f}, {"Bell 2 width (Q)", kLog | kAt1, 0.3f, 10.0f},
            {"Bell 3 (Hz)", kLog | kAtHigh, 80.0f, 12000.0f}, {"Bell 3 (dB)", kLin | kAt0, -15.0f, 15.0f}, {"Bell 3 width (Q)", kLog | kAt1, 0.3f, 10.0f},
            {"High shelf (Hz)", kLog | kAtMid, 2000.0f, 16000.0f}, {"High shelf (dB)", kLin | kAt0, -15.0f, 15.0f},
            {"High cut (Hz)", kLog | kAtMax, 1000.0f, 20000.0f}, {"Level (dB)", kLin | kAt0, -15.0f, 15.0f}};
    static constexpr int kStages = 5;  // the shelves and bells, between the cuts
    static constexpr unsigned kScope = 4096;

    Biquad mStage[kStages];
    Cut mBelow, mAbove;
    Smooth mNow[16];
    float mSet[16];
    std::atomic<float> mScope[kScope];
    std::atomic<unsigned> mAt{0};

    bool init(float rate) {
        initBase(rate);
        for (Smooth& s : mNow) s.configure(mSmoothCoeff);
        activate();
        return true;
    }
    void activate() {
        for (Biquad& b : mStage) b.reset();
        mBelow.reset();
        mAbove.reset();
        std::fill(std::begin(mSet), std::end(mSet), 1e30f);
        for (auto& v : mScope) v.store(0.0f, std::memory_order_relaxed);
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        float to[16];
        // Frequencies move by ratio, so a drag sounds even all the way.
        auto hz = [](unsigned long p) { return p == kLowCut || p == kLowHz || p == kF1 || p == kF2 || p == kF3 || p == kHighHz || p == kHighCut; };
        for (unsigned long p = 0; p < 16; ++p) {
            to[p] = clampf(ctl(p), kKnobs[p].lo, kKnobs[p].hi);
            if (hz(p)) to[p] = std::log2(to[p]);
            if (mSnap) mNow[p].snap(to[p]);
        }
        mSnap = false;
        const bool lowCut = ctl(kLowCut) > 20.5f, highCut = ctl(kHighCut) < 19900.0f;
        mBelow.turn(lowCut, mRate);
        mAbove.turn(highCut, mRate);
        unsigned at = mAt.load(std::memory_order_relaxed);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            float now[16];
            float level = dbToGain(mNow[kLevelDb].value());
            bool moved[16];
            for (unsigned long p = 0; p < 16; ++p) {
                const float v = mNow[p].step(to[p]);
                moved[p] = v != mSet[p];
                mSet[p] = v;
                now[p] = hz(p) ? std::min(std::exp2(v), 0.45f * mRate) : v;
            }
            const float levelInc = (dbToGain(now[kLevelDb]) - level) / n;
            if (moved[kLowCut]) mBelow.f.setCut(false, now[kLowCut], mRate);
            if (moved[kLowHz] || moved[kLowDb]) mStage[0].setLowShelf(now[kLowHz], now[kLowDb], mRate);
            for (int b = 0; b < 3; ++b) {
                const int p = kF1 + 3 * b;
                if (moved[p] || moved[p + 1] || moved[p + 2]) mStage[1 + b].setPeaking(now[p], now[p + 1], now[p + 2], mRate);
            }
            if (moved[kHighHz] || moved[kHighDb]) mStage[4].setHighShelf(now[kHighHz], now[kHighDb], mRate);
            if (moved[kHighCut]) mAbove.f.setCut(true, now[kHighCut], mRate);
            for (unsigned long i = done; i < done + n; ++i) {
                level += levelInc;
                float y[2] = {io.inL[i], io.inR[i]};
                for (int c = 0; c < 2; ++c) {
                    y[c] = mBelow.process(c, y[c]);
                    for (Biquad& s : mStage) y[c] = s.process(c, y[c]);
                    y[c] = mAbove.process(c, y[c]) * level;
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
                mScope[at++ & (kScope - 1)].store(0.5f * (io.outL[i] + io.outR[i]), std::memory_order_relaxed);
            }
            done += n;
        }
        mAt.store(at, std::memory_order_release);
    }

    // The last n frames, from any thread: a picture, so a torn one is no harm.
    void look(float* out, unsigned n) const {
        const unsigned at = mAt.load(std::memory_order_acquire);
        for (unsigned i = 0; i < n; ++i) out[i] = mScope[(at - n + i) & (kScope - 1)].load(std::memory_order_relaxed);
    }
};

// Fifteen fixed bands, two to an octave and a half: fine enough to make one
// song's tone into another's. MixTone.h listens in the same bands.
struct FineEq : EffectBase<20> {
    static constexpr int kBands = 15;
    static constexpr float kHz[kBands] = {25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 16000};
    static constexpr float kQ = 1.9f;
    static constexpr LADSPA_PortRangeHintDescriptor kDb = kLin | kAt0;
    static constexpr Knob kKnobs[] = {
            {"25 Hz (dB)", kDb, -12.0f, 12.0f}, {"40 Hz (dB)", kDb, -12.0f, 12.0f}, {"63 Hz (dB)", kDb, -12.0f, 12.0f}, {"100 Hz (dB)", kDb, -12.0f, 12.0f},
            {"160 Hz (dB)", kDb, -12.0f, 12.0f}, {"250 Hz (dB)", kDb, -12.0f, 12.0f}, {"400 Hz (dB)", kDb, -12.0f, 12.0f}, {"630 Hz (dB)", kDb, -12.0f, 12.0f},
            {"1 kHz (dB)", kDb, -12.0f, 12.0f}, {"1.6 kHz (dB)", kDb, -12.0f, 12.0f}, {"2.5 kHz (dB)", kDb, -12.0f, 12.0f}, {"4 kHz (dB)", kDb, -12.0f, 12.0f},
            {"6.3 kHz (dB)", kDb, -12.0f, 12.0f}, {"10 kHz (dB)", kDb, -12.0f, 12.0f}, {"16 kHz (dB)", kDb, -12.0f, 12.0f}, {"Level (dB)", kDb, -12.0f, 12.0f}};

    Biquad mBand[kBands];
    Smooth mDb[kBands], mLevel;
    float mSet[kBands];

    bool init(float rate) {
        initBase(rate);
        for (Smooth& s : mDb) s.configure(mSmoothCoeff);
        mLevel.configure(mSmoothCoeff);
        activate();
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
        float to[kBands];
        for (int b = 0; b < kBands; ++b) {
            to[b] = clampf(ctl(b), -12.0f, 12.0f);
            if (mSnap) mDb[b].snap(to[b]);
        }
        const float lv = clampf(ctl(kBands), -12.0f, 12.0f);
        snapAll({{&mLevel, lv}});
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            int used[kBands], uses = 0;
            for (int b = 0; b < kBands; ++b) {
                const float db = mDb[b].step(to[b]);
                if (db != mSet[b]) { mBand[b].setPeaking(std::min(kHz[b], 0.45f * mRate), db, kQ, mRate); mSet[b] = db; }
                used[uses] = b;
                // One that stands at nothing, and has landed there, is nothing.
                if (db != 0.0f || mBand[b].mLeft > 0 || mBand[b].mZ1[0] != 0.0f || mBand[b].mZ1[1] != 0.0f || mBand[b].mZ2[0] != 0.0f || mBand[b].mZ2[1] != 0.0f) ++uses;
            }
            Slide level = Slide::gain(mLevel, lv, n);
            for (unsigned long i = done; i < done + n; ++i) {
                float l = io.inL[i], r = io.inR[i];
                for (int u = 0; u < uses; ++u) {
                    l = mBand[used[u]].process(0, l);
                    r = mBand[used[u]].process(1, r);
                }
                const float g = level.next();
                io.outL[i] = l * g;
                io.outR[i] = r * g;
            }
            done += n;
        }
    }
};

// ---- reverbs -------------------------------------------------------------

// The plate after J. Dattorro, "Effect Design, Part 1" (JAES 1997): a smeared
// input into two loops that feed each other. Lengths are his, at 29 761 Hz. The
// smearing on the way out is not: without it a click is heard as grains for
// the first fifth of a second.
struct PlateTank {
    static constexpr int kOuts = 4;
    static constexpr float kOut[2][kOuts] = {{41, 113, 199, 337}, {47, 127, 179, 367}};
    float rate = 48000.0f, scale = 1.0f;
    Line in[4], ap1[2], line1[2], ap2[2], line2[2], out[2][kOuts];
    float damp[2] = {}, cross[2] = {}, inLow = 0.0f;
    double turn = 0.0;

    static constexpr float kIn[4] = {142, 107, 379, 277}, kInGain[4] = {0.75f, 0.75f, 0.625f, 0.625f};
    static constexpr float kAp1[2] = {672, 908}, kLine1[2] = {4453, 4217}, kAp2[2] = {1800, 2656}, kLine2[2] = {3720, 3163};
    static constexpr float kLoopSec = 21589.0f / 29761.0f;

    float len(float at29k) const { return std::round(at29k * scale); }  // whole samples lose no top
    void init(float r) {
        rate = r;
        scale = r / 29761.0f;
        for (int i = 0; i < 4; ++i) in[i].size(len(kIn[i]) + 4);
        for (int s = 0; s < 2; ++s) {
            ap1[s].size(len(kAp1[s]) + 24 * scale);
            line1[s].size(len(kLine1[s]) + 4);
            ap2[s].size(len(kAp2[s]) + 4);
            line2[s].size(len(kLine2[s]) + 4);
            for (int i = 0; i < kOuts; ++i) out[s][i].size(len(kOut[s][i]) + 4);
        }
        clear();
    }
    void clear() {
        for (Line& l : in) l.clear();
        for (auto& side : out) for (Line& l : side) l.clear();
        for (int s = 0; s < 2; ++s) { ap1[s].clear(); line1[s].clear(); ap2[s].clear(); line2[s].clear(); damp[s] = cross[s] = 0.0f; }
        inLow = 0.0f;
        turn = 0.0;
    }
    // What is left after each of a loop's four gains, for a tail of t seconds.
    static float keepFor(float t) { return std::min(0.98f, std::pow(10.0f, -3.0f * kLoopSec / (4.0f * std::max(t, 0.05f)))); }

    // How much louder a held sound gets in it, both sides as one, with all its top.
    static float loudness(float keep) { return 0.45f / std::sqrt(1.0f - keep) + 0.2f; }
    static float allpass(Line& l, float old, float g, float x) {
        const float v = x - g * old;
        l.write(v);
        return old + g * v;
    }
    static float whole(const Line& l, float d) { return l.back(static_cast<unsigned long>(d)); }
    // `bright`: 1 lets everything through, near 0 only the lows.
    void run(float x, float keep, float bright, float& outL, float& outR) {
        inLow = flush(inLow + 0.9995f * (x - inLow));
        float v = inLow;
        for (int i = 0; i < 4; ++i) v = allpass(in[i], whole(in[i], len(kIn[i])), kInGain[i], v);
        turn += 0.9 / rate;
        if (turn >= 1.0) turn -= 1.0;
        const float wave[2] = {static_cast<float>(std::sin(2.0 * 3.14159265358979 * turn)), static_cast<float>(std::cos(2.0 * 3.14159265358979 * turn))};
        const float was[2] = {cross[0], cross[1]};
        for (int s = 0; s < 2; ++s) {
            float y = v + was[1 - s];
            y = allpass(ap1[s], ap1[s].read(len(kAp1[s]) + 8.0f * scale * (1.0f + wave[s])), -0.7f, y);
            const float late = whole(line1[s], len(kLine1[s]));
            line1[s].write(y);
            damp[s] = flush(damp[s] + bright * (late - damp[s]));
            y = allpass(ap2[s], whole(ap2[s], len(kAp2[s])), std::min(0.5f, std::max(0.25f, keep + 0.15f)), damp[s] * keep);
            cross[s] = whole(line2[s], len(kLine2[s])) * keep;
            line2[s].write(y);
        }
        auto tap = [&](Line& l, float d) { return l.back(static_cast<unsigned long>(len(d)) + 1); };
        outL = 0.6f * (tap(line1[1], 266) + tap(line1[1], 2974) - tap(ap2[1], 1913) + tap(line2[1], 1996) - tap(line1[0], 1990) - tap(ap2[0], 187) - tap(line2[0], 1066));
        outR = 0.6f * (tap(line1[0], 353) + tap(line1[0], 3627) - tap(ap2[0], 1228) + tap(line2[0], 2673) - tap(line1[1], 2111) - tap(ap2[1], 335) - tap(line2[1], 121));
        for (int i = 0; i < kOuts; ++i) {
            outL = allpass(out[0][i], whole(out[0][i], len(kOut[0][i])), 0.6f, outL);
            outR = allpass(out[1][i], whole(out[1][i], len(kOut[1][i])), 0.6f, outR);
        }
    }
};

inline float brightFor(float hz, float rate) { return 1.0f - std::exp(-kTwoPi * std::min(hz, 0.45f * rate) / rate); }

// A studio plate for voices: dense at once, no flutter, and its lows and highs
// can be kept out of the way of the words.
struct Plate : EffectBase<10> {
    enum Port { kDecay, kPreMs, kLowCutHz, kHighCutHz, kWidth, kMix, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Decay (s)", kLog | kAtMid, 0.3f, 12.0f}, {"Pre-delay (ms)", kLin | kAtLow, 0.0f, 120.0f}, {"Low cut (Hz)", kLog | kAtMid, 20.0f, 1000.0f},
            {"High cut (Hz)", kLog | kAtMid, 1500.0f, 20000.0f}, {"Width (%)", kLin | kAtMax, 0.0f, 100.0f}, {"Mix (%)", kLin | kAtLow, 0.0f, 100.0f}};

    PlateTank mTank;
    Line mPre;
    Biquad mLow;
    Cut mHigh;
    float mSetLow = -1.0f, mSetHigh = -1.0f;
    Smooth mDecay, mPreS, mLowS, mHighS, mWidth, mMix;

    bool init(float rate) {
        initBase(rate);
        mTank.init(rate);
        mPre.size(0.13f * rate);
        for (Smooth* s : {&mDecay, &mPreS, &mLowS, &mHighS, &mWidth, &mMix}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() { mTank.clear(); mPre.clear(); mLow.reset(); mHigh.reset(); mSetLow = mSetHigh = -1.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float decay = std::log2(clampf(ctl(kDecay), 0.1f, 30.0f)), pre = 2.0f + clampf(ctl(kPreMs), 0.0f, 120.0f) * 0.001f * mRate;
        const float low = std::log2(clampf(ctl(kLowCutHz), 20.0f, 2000.0f)), high = std::log2(clampf(ctl(kHighCutHz), 500.0f, 20000.0f));
        const float width = clampf(ctl(kWidth) * 0.01f, 0.0f, 1.0f), mix = clampf(ctl(kMix) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mDecay, decay}, {&mPreS, pre}, {&mLowS, low}, {&mHighS, high}, {&mWidth, width}, {&mMix, mix}});
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float keep = PlateTank::keepFor(std::exp2(mDecay.step(decay))), top = std::exp2(mHighS.step(high)), bright = brightFor(top, mRate);
            const float cut = std::exp2(mLowS.step(low)), w = mWidth.step(width);
            if (cut != mSetLow) { mLow.setCut(false, cut, mRate); mSetLow = cut; }
            if (top != mSetHigh) { mHigh.set(top < 19500.0f, true, std::min(top, 0.45f * mRate), mRate); mSetHigh = top; }
            float d = mPreS.value(), m = mMix.value();
            const float dInc = (mPreS.step(pre) - d) / n, mInc = (mMix.step(mix) - m) / n;
            for (unsigned long i = done; i < done + n; ++i) {
                d += dInc;
                m += mInc;
                const float l = io.inL[i], r = io.inR[i];
                mPre.write(0.5f * (l + r));
                float wl, wr;
                mTank.run(mHigh.process(0, mLow.process(0, mPre.read(d))), keep, bright, wl, wr);
                const float mid = 0.5f * (wl + wr), side = 0.5f * (wl - wr) * w;
                io.outL[i] = l + (mid + side - l) * m;
                io.outR[i] = r + (mid - side - r) * m;
            }
            done += n;
        }
    }
};

// Reads a line at double speed in two overlapping pieces: an octave up, soft
// at the edges. Good enough for a tail, too blurred for the voice itself.
struct OctaveUp {
    Line line;
    float at = 0.0f, span = 0.0f;
    void init(float rate) { span = 0.09f * rate; line.size(span + 8); }
    void clear() { line.clear(); at = 0.0f; }
    float run(float x) {
        line.write(x);
        at -= 1.0f;
        if (at < 0.0f) at += span;
        const float other = at >= 0.5f * span ? at - 0.5f * span : at + 0.5f * span;
        const float w = 0.5f - 0.5f * std::cos(kTwoPi * at / span);
        return w * line.read(at + 2.0f) + (1.0f - w) * line.read(other + 2.0f);
    }
};

// The plate with its own tail fed back an octave higher each time round.
struct Shimmer : EffectBase<8> {
    enum Port { kDecay, kShine, kToneHz, kMix, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Decay (s)", kLog | kAtHigh, 0.5f, 15.0f}, {"Shine (%)", kLin | kAtMid, 0.0f, 100.0f}, {"High cut (Hz)", kLog | kAtMid, 1500.0f, 16000.0f}, {"Mix (%)", kLin | kAtLow, 0.0f, 100.0f}};

    PlateTank mTank;
    OctaveUp mUp;
    Biquad mLow, mHigh;
    float mBack = 0.0f, mSetTop = -1.0f;
    Smooth mDecay, mShine, mTone, mMix;

    bool init(float rate) {
        initBase(rate);
        mTank.init(rate);
        mUp.init(rate);
        mLow.setCut(false, 180.0f, rate);
        for (Smooth* s : {&mDecay, &mShine, &mTone, &mMix}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() { mTank.clear(); mUp.clear(); mLow.reset(); mHigh.reset(); mBack = 0.0f; mSetTop = -1.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float decay = std::log2(clampf(ctl(kDecay), 0.1f, 30.0f)), shine = clampf(ctl(kShine) * 0.01f, 0.0f, 1.0f);
        const float tone = std::log2(clampf(ctl(kToneHz), 500.0f, 20000.0f)), mix = clampf(ctl(kMix) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mDecay, decay}, {&mShine, shine}, {&mTone, tone}, {&mMix, mix}});
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float keep = PlateTank::keepFor(std::exp2(mDecay.step(decay))), top = std::min(std::exp2(mTone.step(tone)), 0.45f * mRate), bright = brightFor(top, mRate);
            if (top != mSetTop) { mHigh.setCut(true, top, mRate); mSetTop = top; }
            // What goes round again is always less than what came: the longer
            // the tail, the louder the tank by itself.
            const float back = 0.62f * mShine.step(shine) / PlateTank::loudness(keep);
            float m = mMix.value();
            const float mInc = (mMix.step(mix) - m) / n;
            for (unsigned long i = done; i < done + n; ++i) {
                m += mInc;
                const float l = io.inL[i], r = io.inR[i];
                float wl, wr;
                // The cuts are in the loop: an octave over nothing is nothing,
                // and would go round there for ever, and what is too high to
                // go higher would come back down as a false tone.
                const float in = 0.5f * (l + r) + std::tanh(back * mBack);
                mTank.run(mHigh.process(0, mLow.process(0, in)), keep, bright, wl, wr);
                mBack = flush(mUp.run(0.5f * (wl + wr)));
                io.outL[i] = l + (wl - l) * m;
                io.outR[i] = r + (wr - r) * m;
            }
            done += n;
        }
    }
};

// Two springs in a tank: a chain of allpasses makes the highs arrive later
// than the lows, which is the drip, and the coil throws it back again.
struct Spring : EffectBase<7> {
    enum Port { kDecay, kToneHz, kMix, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Decay (s)", kLog | kAtMid, 0.5f, 6.0f}, {"Tone (Hz)", kLog | kAtMid, 1200.0f, 8000.0f}, {"Mix (%)", kLin | kAtLow, 0.0f, 100.0f}};
    static constexpr int kCoil = 90;
    static constexpr float kStiff = 0.62f;
    static constexpr int kMostStep = 32;  // enough for 192 kHz
    static constexpr float kMs[2] = {37.0f, 45.0f};

    std::vector<float> mZ[2];
    int mStep = 1, mPos = 0;
    Line mLoop[2];
    float mTone[2][2] = {};
    Biquad mLow;
    Smooth mDecay, mToneS, mMix;

    bool init(float rate) {
        initBase(rate);
        mStep = std::clamp(static_cast<int>(rate / 8400.0f + 0.5f), 1, kMostStep);  // highs pile up at half of this, about 4 kHz
        for (int s = 0; s < 2; ++s) { mZ[s].assign(static_cast<size_t>(kCoil) * mStep, 0.0f); mLoop[s].size(kMs[s] * 0.001f * rate + 4); }
        mLow.setCut(false, 150.0f, rate);
        for (Smooth* s : {&mDecay, &mToneS, &mMix}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() {
        for (int s = 0; s < 2; ++s) { std::fill(mZ[s].begin(), mZ[s].end(), 0.0f); mLoop[s].clear(); mTone[s][0] = mTone[s][1] = 0.0f; }
        mLow.reset();
        mPos = 0;
        mSnap = true;
    }

    static void wind(float* __restrict z, float* __restrict v, int n) {
        for (int j = 0; j < n; ++j) {
            const float x = v[j], y = kStiff * x + z[j], left = x - kStiff * y;
            z[j] = std::fabs(left) < kTiny ? 0.0f : left;
            v[j] = y;
        }
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float decay = std::log2(clampf(ctl(kDecay), 0.1f, 20.0f)), tone = std::log2(clampf(ctl(kToneHz), 500.0f, 12000.0f)), mix = clampf(ctl(kMix) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mDecay, decay}, {&mToneS, tone}, {&mMix, mix}});
        const float d[2] = {kMs[0] * 0.001f * mRate, kMs[1] * 0.001f * mRate};
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float t = std::exp2(mDecay.step(decay)), bright = brightFor(std::exp2(mToneS.step(tone)), mRate);
            // The coil itself holds the sound for a while on every round: this
            // is for the middle of a voice, at 800 Hz.
            const float turn = std::cos(kTwoPi * 800.0f * mStep / mRate);
            const float coil = kCoil * mStep / mRate * (1.0f - kStiff * kStiff) / (1.0f + kStiff * kStiff + 2.0f * kStiff * turn);
            const float round[2] = {kMs[0] * 0.001f + coil, kMs[1] * 0.001f + coil};
            const float keep[2] = {std::pow(10.0f, -3.0f * round[0] / t), std::pow(10.0f, -3.0f * round[1] / t)};
            float m = mMix.value();
            const float mInc = (mMix.step(mix) - m) / n;
            // A coil of steps `mStep` samples long is that many coils side by
            // side, none hearing the others, so they are run side by side.
            for (unsigned long i = done; i < done + n;) {
                const int now = static_cast<int>(std::min<unsigned long>(mStep - mPos, done + n - i));
                float x[kMostStep], v[2][kMostStep];
                for (int j = 0; j < now; ++j) x[j] = mLow.process(0, 0.5f * (io.inL[i + j] + io.inR[i + j]));
                for (int s = 0; s < 2; ++s) {
                    for (int j = 0; j < now; ++j) v[s][j] = x[j] - keep[s] * mLoop[s].read(d[s] - static_cast<float>(j));
                    for (int k = 0; k < kCoil; ++k) wind(&mZ[s][static_cast<size_t>(k) * mStep + mPos], v[s], now);
                    for (int j = 0; j < now; ++j) {
                        mTone[s][0] = flush(mTone[s][0] + bright * (v[s][j] - mTone[s][0]));
                        mTone[s][1] = flush(mTone[s][1] + bright * (mTone[s][0] - mTone[s][1]));
                        mLoop[s].write(mTone[s][1]);
                        v[s][j] = mTone[s][1];
                    }
                }
                for (int j = 0; j < now; ++j) {
                    m += mInc;
                    const float l = io.inL[i + j], r = io.inR[i + j];
                    io.outL[i + j] = l + (0.8f * v[0][j] + 0.35f * v[1][j] - l) * m;
                    io.outR[i + j] = r + (0.8f * v[1][j] + 0.35f * v[0][j] - r) * m;
                }
                i += now;
                if ((mPos += now) >= mStep) mPos = 0;
            }
            done += n;
        }
    }
};

// ---- movement ------------------------------------------------------------

// A short echo that slides, against the voice itself: a comb whose teeth sweep.
struct Flanger : EffectBase<8> {
    enum Port { kHz, kDepth, kBack, kMix, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Speed (Hz)", kLog | kAtLow, 0.05f, 8.0f}, {"Depth (%)", kLin | kAtHigh, 0.0f, 100.0f}, {"Feedback (%)", kLin | kAtHigh, -90.0f, 90.0f}, {"Mix (%)", kLin | kAtMid, 0.0f, 100.0f}};

    SongWave mWave;
    Line mLine[2];
    Smooth mDepth, mBack, mMix;
    float mAt[2] = {};

    bool init(float rate) {
        initBase(rate);
        for (Line& l : mLine) l.size(0.012f * rate);
        for (Smooth* s : {&mDepth, &mBack, &mMix}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() { mWave.reset(); for (Line& l : mLine) l.clear(); mAt[0] = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float hz = clampf(ctl(kHz), 0.01f, 20.0f), depth = clampf(ctl(kDepth) * 0.01f, 0.0f, 1.0f);
        const float back = clampf(ctl(kBack) * 0.01f, -0.95f, 0.95f), mix = clampf(ctl(kMix) * 0.01f, 0.0f, 1.0f);
        const bool first = mSnap;
        snapAll({{&mDepth, depth}, {&mBack, back}, {&mMix, mix}});
        mWave.begin(hz, mRate, count);
        const float glide = 1.0f - ballistic(4.0f);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float dp = mDepth.step(depth), fb = mBack.step(back);
            float m = mMix.value();
            const float mInc = (mMix.step(mix) - m) / n;
            float to[2];
            for (int c = 0; c < 2; ++c) {
                const float up = 0.5f - 0.5f * static_cast<float>(std::cos(2.0 * 3.14159265358979 * (mWave.phase + 0.25 * c)));
                // By ratio, as the ear hears a comb move: 0.6 to 8 ms.
                to[c] = 0.0006f * mRate * std::exp2(3.74f * (0.5f + dp * (up - 0.5f)));
                if (first && done == 0) mAt[c] = to[c];
            }
            for (unsigned long i = done; i < done + n; ++i) {
                m += mInc;
                const float x[2] = {io.inL[i], io.inR[i]};
                float y[2];
                for (int c = 0; c < 2; ++c) {
                    mAt[c] += glide * (to[c] - mAt[c]);
                    const float w = mLine[c].read(std::max(2.0f, mAt[c]));
                    mLine[c].write(x[c] + fb * w);
                    y[c] = x[c] * (1.0f - 0.5f * m) + w * 0.5f * m * 1.4f;
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            mWave.advance(static_cast<double>(n) * hz / mRate);
            done += n;
        }
    }
};

// Nothing but the pitch, up and down.
struct Vibrato : EffectBase<6> {
    enum Port { kHz, kCents, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {{"Speed (Hz)", kLog | kAtHigh, 0.5f, 10.0f}, {"Depth (cents)", kLin | kAtLow, 0.0f, 100.0f}};
    static constexpr float kMostMs = 19.0f;  // 100 cents at 0.5 Hz

    SongWave mWave;
    Line mLine[2];
    Smooth mHz, mCents;
    float mAt = 0.0f;

    bool init(float rate) {
        initBase(rate);
        for (Line& l : mLine) l.size((2.0f * kMostMs + 2.0f) * 0.001f * rate);
        mHz.configure(mSmoothCoeff);
        mCents.configure(mSmoothCoeff);
        return true;
    }
    void activate() { mWave.reset(); for (Line& l : mLine) l.clear(); mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float hz = clampf(ctl(kHz), 0.5f, 12.0f), cents = clampf(ctl(kCents), 0.0f, 200.0f);
        const bool first = mSnap;
        snapAll({{&mHz, hz}, {&mCents, cents}});
        mWave.begin(hz, mRate, count);
        const float glide = 1.0f - ballistic(3.0f);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            // A delay that swings by A at f bends the pitch by 2 pi f A.
            const float bend = std::exp2(mCents.step(cents) / 1200.0f) - 1.0f;
            const float swing = std::min(bend / (kTwoPi * mHz.step(hz)), kMostMs * 0.001f) * mRate;
            const float to = 2.0f + swing * (1.0f + static_cast<float>(std::sin(2.0 * 3.14159265358979 * mWave.phase)));
            if (first && done == 0) mAt = to;
            for (unsigned long i = done; i < done + n; ++i) {
                mAt += glide * (to - mAt);
                mLine[0].write(io.inL[i]);
                mLine[1].write(io.inR[i]);
                io.outL[i] = mLine[0].read(mAt);
                io.outR[i] = mLine[1].read(mAt);
            }
            mWave.advance(static_cast<double>(n) * hz / mRate);
            done += n;
        }
    }
};

// A filter that moves by itself: on a slow wave, or with the voice (a wah).
struct MovingFilter : EffectBase<11> {
    enum Port { kFollow, kType, kHz, kLowHz, kHighHz, kQ, kSense, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Moves (0=By-itself 1=With-the-voice)", kInt | kAt0, 0.0f, 1.0f}, {"Type (0=Low-pass 1=Band)", kInt | kAt0, 0.0f, 1.0f},
            {"Speed (Hz)", kLog | kAtLow, 0.05f, 12.0f}, {"From (Hz)", kLog | kAtMid, 100.0f, 2000.0f}, {"To (Hz)", kLog | kAtMid, 800.0f, 12000.0f},
            {"Resonance (Q)", kLog | kAtLow, 0.7f, 12.0f}, {"Sense (%)", kLin | kAtMid, 0.0f, 100.0f}};

    SongWave mWave;
    Svf mF[2];
    float mEnv = 0.0f, mAt = 0.0f, mBand = 0.0f;
    Smooth mQs;

    bool init(float rate) { initBase(rate); mQs.configure(mSmoothCoeff); return true; }
    void activate() { mWave.reset(); for (Svf& f : mF) f.reset(); mEnv = mAt = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const bool voice = ctl(kFollow) >= 0.5f, band = ctl(kType) >= 0.5f;
        const float hz = clampf(ctl(kHz), 0.01f, 20.0f), low = std::log2(clampf(ctl(kLowHz), 40.0f, 8000.0f)), high = std::log2(clampf(ctl(kHighHz), 100.0f, 16000.0f));
        const float q = clampf(ctl(kQ), 0.5f, 16.0f);
        // 0% opens on shouting only, 100% on a whisper.
        const float full = -6.0f - 0.36f * clampf(ctl(kSense), 0.0f, 100.0f);
        const bool first = mSnap;
        const float type = band ? 1.0f : 0.0f, turn = 1.0f / (kSmoothSec * mRate);
        if (first) mBand = type;
        snapAll({{&mQs, q}});
        mWave.begin(hz, mRate, count);
        const float up = ballistic(8.0f), down = ballistic(120.0f), glide = 1.0f - std::exp(-8.0f / (0.004f * mRate));
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(8, count - done);  // the corner moves often enough to be smooth
            const float qq = mQs.step(q);
            float open;
            if (voice) open = clampf((toDb(mEnv) - (full - 24.0f)) / 24.0f, 0.0f, 1.0f);
            else open = 0.5f - 0.5f * static_cast<float>(std::cos(2.0 * 3.14159265358979 * mWave.phase));
            const float to = low + open * (high - low);
            mAt = first && done == 0 ? to : mAt + glide * (to - mAt);
            for (Svf& f : mF) f.set(std::exp2(mAt), qq, mRate);
            const float even = 1.0f / std::sqrt(qq);
            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i], r = io.inR[i], p = peakOf(l, r);
                mEnv = flush(p + (p > mEnv ? up : down) * (mEnv - p));
                mF[0].run(l);
                mF[1].run(r);
                mBand += clampf(type - mBand, -turn, turn);
                io.outL[i] = mF[0].low + mBand * (mF[0].band * even - mF[0].low);
                io.outR[i] = mF[1].low + mBand * (mF[1].band * even - mF[1].low);
            }
            mWave.advance(static_cast<double>(n) * hz / mRate);
            done += n;
        }
    }
};

// ---- on the beat ---------------------------------------------------------

// Cuts the voice into steps. Time is the length of one; it can be a note.
struct Gater : EffectBase<8> {
    enum Port { kTimeMs, kOpen, kDepth, kEdgeMs, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Time (ms)", kLog | kAtMid, kSliceMinMs, kSliceMaxMs}, {"Open (%)", kLin | kAtMid, 5.0f, 95.0f}, {"Depth (%)", kLin | kAtMax, 0.0f, 100.0f}, {"Edge (ms)", kLog | kAtLow, 1.0f, 50.0f}};

    SongGrid mGrid;
    float mGain = 1.0f;

    bool init(float rate) { initBase(rate); return true; }
    void activate() { mGrid.reset(); mGain = 1.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const double slice = clampf(ctl(kTimeMs), kSliceMinMs, kSliceMaxMs) * 0.001 * mRate;
        const double open = slice * clampf(ctl(kOpen) * 0.01f, 0.05f, 0.95f);
        const float shut = 1.0f - clampf(ctl(kDepth) * 0.01f, 0.0f, 1.0f);
        // An edge is a straight ramp and takes the time it says.
        const float ramp = 1.0f / std::max(1.0f, clampf(ctl(kEdgeMs), 0.5f, 100.0f) * 0.001f * mRate);
        mGrid.begin(slice);
        for (unsigned long i = 0; i < count; ++i) {
            const float to = mGrid.pos < open ? 1.0f : 0.0f;
            mGrid.step(slice);
            if (mSnap) { mGain = to; mSnap = false; }
            mGain += clampf(to - mGain, -ramp, ramp);
            const float x = mGain * mGain * (3.0f - 2.0f * mGain), g = shut + (1.0f - shut) * x;
            io.outL[i] = io.inL[i] * g;
            io.outR[i] = io.inR[i] * g;
        }
    }
};

// Ducks on every beat and comes back, as if a kick pushed the voice down.
struct Pumper : EffectBase<7> {
    enum Port { kTimeMs, kDepth, kBack, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Time (ms)", kLog | kAtMid, kSliceMinMs, kSliceMaxMs}, {"Depth (%)", kLin | kAtMid, 0.0f, 100.0f}, {"Comes back (%)", kLin | kAtMid, 10.0f, 100.0f}};

    SongGrid mGrid;
    float mGain = 1.0f;
    Smooth mDepth;

    bool init(float rate) { initBase(rate); mDepth.configure(mSmoothCoeff); return true; }
    void activate() { mGrid.reset(); mSnap = true; mGain = 1.0f; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const double slice = clampf(ctl(kTimeMs), kSliceMinMs, kSliceMaxMs) * 0.001 * mRate;
        const float depth = clampf(ctl(kDepth) * 0.01f, 0.0f, 1.0f), back = clampf(ctl(kBack) * 0.01f, 0.05f, 1.0f);
        const bool first = mSnap;
        snapAll({{&mDepth, depth}});
        const float glide = 1.0f - ballistic(2.5f);
        mGrid.begin(slice);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float d = mDepth.step(depth);
            for (unsigned long i = done; i < done + n; ++i) {
                const float t = std::min(1.0f, static_cast<float>(mGrid.pos / slice) / back);
                mGrid.step(slice);
                const float to = 1.0f - d * (1.0f - t) * (1.0f - t);
                mGain = first && i == 0 ? to : mGain + glide * (to - mGain);
                io.outL[i] = io.inL[i] * mGain;
                io.outR[i] = io.inR[i] * mGain;
            }
            done += n;
        }
    }
};

// Steps back for the voice: a wide dip where words are understood, only in the
// middle of the picture, and only while somebody sings. What it listens to is
// the voices as they were recorded; the host hands them in. With nobody there
// the sound passes to the bit.
struct MakeRoom : EffectBase<8> {
    enum Port { kAmount, kCenter, kFrom, kHolding, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Amount (dB)", kLin | kAtMid, 0.0f, 12.0f}, {"Center (Hz)", kLog | kAtMid, 500.0f, 8000.0f},
            {"Hears from (dB)", kLin | kAtMid, -70.0f, 0.0f}, {"Holding (dB)", kSays, 0, 0}};
    static constexpr float kQ = 0.6f, kFullOver = 8.0f;  // dB over the threshold where it is all the way back

    const float* mVoices = nullptr;  // of the next run
    float mPower = 0.0f, mHeld = 0.0f;
    Svf mBell;
    Smooth mHz;

    bool init(float rate) { initBase(rate); mHz.configure(mSmoothCoeff); return true; }
    void activate() { mVoices = nullptr; mPower = mHeld = 0.0f; mBell.reset(); mSnap = true; }

    void run(unsigned long count) {
        const float* const voices = mVoices;
        mVoices = nullptr;
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float most = clampf(ctl(kAmount), 0.0f, 12.0f), hz = clampf(ctl(kCenter), 300.0f, 8000.0f), from = clampf(ctl(kFrom), -90.0f, 0.0f);
        snapAll({{&mHz, hz}});
        // The level of the voice: up with the first consonant, down over the gap between two words.
        const float rise = ballistic(4.0f), fall = ballistic(120.0f);
        float deepest = 0.0f;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            for (unsigned long i = done; i < done + n; ++i) {
                const float v = voices ? voices[i] : 0.0f, p = v * v;
                mPower = flush(p + (p > mPower ? rise : fall) * (mPower - p));
            }
            const float want = most * clampf((10.0f * std::log10(std::fmax(mPower, 1e-12f)) - from) / kFullOver, 0.0f, 1.0f);
            const float glide = std::exp(-1000.0f * static_cast<float>(n) / ((want > mHeld ? 25.0f : 260.0f) * mRate));
            mHeld = want + glide * (mHeld - want);
            if (want == 0.0f && mHeld < 0.01f) mHeld = 0.0f;
            deepest = std::fmax(deepest, mHeld);

            const float a = std::pow(10.0f, -mHeld / 40.0f);
            mBell.set(mHz.step(hz), kQ * a, mRate);
            const float take = mBell.k * (a * a - 1.0f);
            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i], r = io.inR[i];
                mBell.run(0.5f * (l + r));
                const float d = take * mBell.band;
                io.outL[i] = l + d;
                io.outR[i] = r + d;
            }
            done += n;
        }
        if (mPort[kHolding]) *mPort[kHolding] = deepest;
    }
};

// Plays each slice backwards, a slice late, with soft joints.
struct Reverser : EffectBase<6> {
    enum Port { kTimeMs, kMix, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {{"Time (ms)", kLog | kAtMid, kSliceMinMs, kSliceMaxMs}, {"Mix (%)", kLin | kAtMax, 0.0f, 100.0f}};

    SongGrid mGrid;
    std::vector<float> mBuf[2];
    unsigned long mMask = 0, mWrite = 0;
    struct Head { unsigned long from = 0; double gone = 0.0, length = 0.0, joint = 1.0; bool on = false; } mHead[4];
    double mSlice = 0.0;
    Smooth mMix;

    bool init(float rate) {
        initBase(rate);
        unsigned long n = 1024;
        while (n < static_cast<unsigned long>(4.3f * rate)) n <<= 1;  // read back over two slices and a joint
        for (auto& b : mBuf) b.assign(n, 0.0f);
        mMask = n - 1;
        mMix.configure(mSmoothCoeff);
        return true;
    }
    void activate() {
        for (auto& b : mBuf) std::fill(b.begin(), b.end(), 0.0f);
        for (Head& h : mHead) h = Head();
        mWrite = 0;
        mSlice = 0.0;
        mGrid.reset();
        mSnap = true;
    }

    // Starts to read back from here for `length`, while what still plays ends.
    void turn(double length, double joint) {
        Head* next = nullptr;
        for (Head& h : mHead) {
            if (!h.on) { if (!next) next = &h; continue; }
            // No sooner than it would by itself.
            if (h.length - h.gone > h.joint) h.length = h.gone + h.joint;
        }
        if (next) *next = {mWrite, 0.0, length + joint, joint, true};
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const double slice = clampf(ctl(kTimeMs), kSliceMinMs, kSliceMaxMs) * 0.001 * mRate;
        const double joint = std::min(0.25 * slice, 0.012 * mRate);
        const float mix = clampf(ctl(kMix) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mMix, mix}});
        mGrid.begin(slice);
        // Another length in the middle of a slice: the rest of it starts now.
        bool changed = mSlice > 0.0 && std::fabs(slice - mSlice) > 0.5 && mGrid.pos >= 1.0;
        mSlice = slice;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            float m = mMix.value();
            const float mInc = (mMix.step(mix) - m) / n;
            for (unsigned long i = done; i < done + n; ++i) {
                m += mInc;
                const float l = io.inL[i], r = io.inR[i];
                mBuf[0][mWrite & mMask] = flush(l);
                mBuf[1][mWrite & mMask] = flush(r);
                const double left0 = slice - mGrid.pos;
                if (mGrid.step(slice)) turn(slice, joint);  // the slice just heard, from its end
                else if (changed && left0 > joint) turn(left0, joint);
                changed = false;
                float w[2] = {0.0f, 0.0f};
                for (Head& h : mHead) {
                    if (!h.on) continue;
                    const double left = h.length - h.gone;
                    const float in = static_cast<float>(std::min(1.0, h.gone / h.joint)), out = static_cast<float>(std::min(1.0, left / h.joint));
                    const float g = std::sin(0.5f * kPi * in) * std::sin(0.5f * kPi * out);
                    const unsigned long at = h.from - static_cast<unsigned long>(h.gone);
                    w[0] += g * mBuf[0][at & mMask];
                    w[1] += g * mBuf[1][at & mMask];
                    h.gone += 1.0;
                    if (h.gone >= h.length) h.on = false;
                }
                ++mWrite;
                io.outL[i] = l + (w[0] - l) * m;
                io.outR[i] = r + (w[1] - r) * m;
            }
            done += n;
        }
    }
};

// ---- grit ----------------------------------------------------------------

// tanh with its slope taken between the samples; see Drive.
struct Bend {
    double was = 0.0, area = 0.0;
    TopUp top;
    void rest() { was = 0.0; area = 0.0; top.last = 0.0f; }
    float run(double u) {
        const double a = Drive::area(u), step = u - was;
        const double y = std::fabs(step) > 1e-5 ? (a - area) / step : std::tanh(0.5 * (u + was));
        was = u;
        area = a;
        return static_cast<float>(y);
    }
    // With the top it had.
    float full(double u) { return top.run(run(u)); }
};

// Runs what is bent hard at twice the rate, where its overtones have room
// before they fold back. Two chains of allpasses, 66 dB; the voice is 0.08 ms
// late there and back.
struct Twice {
    static constexpr float kPath[2][4] = {{0.0358328f, 0.2720401f, 0.5720572f, 0.8271248f}, {0.1340901f, 0.4243249f, 0.7062921f, 0.9415031f}};
    float up[2][4] = {}, down[2][4] = {};
    void rest() { *this = Twice(); }
    static float path(const float (&c)[4], float (&z)[4], float x) {
        for (int i = 0; i < 4; ++i) { const float y = c[i] * x + z[i]; z[i] = flush(x - c[i] * y); x = y; }
        return x;
    }
    template <class F>
    float run(float x, F bend) {
        const float a = bend(path(kPath[0], up[0], x)), b = bend(path(kPath[1], up[1], x));
        return 0.5f * (path(kPath[0], down[0], b) + path(kPath[1], down[1], a));
    }
};

// The last stage of a loud song, in three steps that each do what they are
// good at. A passage that is loud all through is turned down slowly, which
// nobody hears. What still sticks out, a drum mostly, is rounded off at twice
// the rate, faster than any gain could move. What is left after that is caught
// by the limiter that looks ahead. Clip is how much of a drum is rounded.
struct Maximizer : EffectBase<8> {
    enum Port { kDrive, kCeilingDb, kClip, kHolding, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Drive (dB)", kLin | kAtLow, 0.0f, 18.0f}, {"Ceiling (dB)", kLin | kAtMax, -12.0f, 0.0f}, {"Clip (%)", kLin | kAtMid, 0.0f, 100.0f}, {"Holding (dB)", kSays, 0, 0}};
    static constexpr float kMostClipDb = 5.0f, kKneeDb = 0.5f;

    PeakGuard mGuard;
    Twice mTwice[2], mBeside[2];
    DrySide mDry;
    static constexpr int kWait = 128;  // power of two, above PeakGuard::kDelay
    float mWait[2][kWait] = {};
    uint32_t mAt = 0;
    float mPeak = 0.0f, mSlow = 0.0f;
    Smooth mDrive, mCeiling, mClip;

    bool init(float rate) {
        initBase(rate);
        for (Smooth* s : {&mDrive, &mCeiling, &mClip}) s->configure(mSmoothCoeff);
        mDry.size();
        mGuard.init();
        return true;
    }
    void activate() {
        mGuard.rest();
        for (int c = 0; c < 2; ++c) { mTwice[c].rest(); mBeside[c].rest(); std::fill(std::begin(mWait[c]), std::end(mWait[c]), 0.0f); }
        mPeak = mSlow = 0.0f;
        mSnap = true;
    }

    // The part `clip` of what is over 1, in dB, with a soft start.
    static float round(float x, float clip) {
        const float a = std::fabs(x);
        if (a < 0.6f || clip <= 0.0f) return x;
        const float knee = kKneeDb * std::log1p(std::exp(toDb(a) / kKneeDb));
        return x * dbToGain(-kMostClipDb * (1.0f - std::exp(-clip * knee / kMostClipDb)));
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float drive = clampf(ctl(kDrive), 0.0f, 24.0f), top = clampf(ctl(kCeilingDb), -24.0f, 0.0f), clip = clampf(ctl(kClip) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mDrive, drive}, {&mCeiling, top}, {&mClip, clip}});
        const float release = ballistic(30.0f), bridge = ballistic(60.0f), settle = ballistic(400.0f), lift = ballistic(300.0f);
        float most = 0.0f;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            Slide into = Slide::gain(mDrive, drive, n), ceiling = Slide::gain(mCeiling, top, n), share(mClip, clip, n);
            for (unsigned long i = done; i < done + n; ++i) {
                const float c = ceiling.next(), g = into.next() / c, k = share.next();
                float x[2] = {io.inL[i] * g, io.inR[i] * g};
                for (float& v : x) if (!std::isfinite(v)) v = 0.0f;
                for (int s = 0; s < 2; ++s) {
                    mWait[s][mAt & (kWait - 1)] = mBeside[s].run(s ? io.inR[i] : io.inL[i], [](float v) { return v; });
                    mDry.keep(s, i, mWait[s][(mAt - PeakGuard::kDelay) & (kWait - 1)]);
                }
                ++mAt;
                const float p = peakOf(x[0], x[1]);
                mPeak = p > mPeak ? p : flush(p + bridge * (mPeak - p));
                const float over = mPeak > 1.0f ? toDb(mPeak) : 0.0f;
                mSlow = flush(over + (over > mSlow ? settle : lift) * (mSlow - over));
                const float down = mSlow > 1e-4f ? dbToGain(-mSlow) : 1.0f;
                float y[2], l, r;
                for (int s = 0; s < 2; ++s) y[s] = mTwice[s].run(x[s] * down, [k](float v) { return round(v, k); });
                const float held = mGuard.step(y[0], y[1], release, l, r);
                most = std::fmax(most, mSlow - 20.0f * std::log10(held));
                io.outL[i] = l * held * c;
                io.outR[i] = r * held * c;
            }
            done += n;
        }
        if (mPort[kHolding]) *mPort[kHolding] = most;
    }
};

// An old sampler: fewer steps in level and in time. The steps are the sound,
// so nothing is smoothed over; the rate change is placed between the samples
// so that it whistles no more than the machine did.
struct Crusher : EffectBase<6> {
    enum Port { kBits, kRateHz, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {{"Bits", kLin | kAtMid, 2.0f, 16.0f}, {"Sample rate (Hz)", kLog | kAtMid, 1000.0f, 48000.0f}};

    float mHold[2] = {}, mWas[2] = {};
    double mPhase = 0.0;
    Smooth mBits, mHz;

    bool init(float rate) { initBase(rate); mBits.configure(mSmoothCoeff); mHz.configure(mSmoothCoeff); return true; }
    void activate() { for (int c = 0; c < 2; ++c) mHold[c] = mWas[c] = 0.0f; mPhase = 0.0; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float bits = clampf(ctl(kBits), 1.0f, 24.0f), hz = std::log2(clampf(ctl(kRateHz), 200.0f, 48000.0f));
        snapAll({{&mBits, bits}, {&mHz, hz}});
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float steps = std::exp2(mBits.step(bits) - 1.0f);
            const double move = std::min(1.0, static_cast<double>(std::exp2(mHz.step(hz))) / mRate);
            for (unsigned long i = done; i < done + n; ++i) {
                const float x[2] = {io.inL[i], io.inR[i]};
                float y[2];
                mPhase += move;
                const bool take = mPhase >= 1.0;
                if (take) mPhase -= 1.0;
                for (int c = 0; c < 2; ++c) {
                    if (take) {
                        // Where between the two samples the clock ticked.
                        const float back = move >= 1.0 ? 0.0f : static_cast<float>(mPhase / move);
                        const float v = x[c] + (mWas[c] - x[c]) * back;
                        const float next = std::round(clampf(v, -1.0f, 1.0f) * steps) / steps;
                        // The step fell `back` of a sample ago: that much of
                        // this sample is the new level.
                        y[c] = move >= 1.0 ? next : mHold[c] + (next - mHold[c]) * back;
                        mHold[c] = next;
                    } else {
                        y[c] = mHold[c];
                    }
                    mWas[c] = x[c];
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
    }
};

// Tape: tops rounded off, a little weight below, highs that wear away and a
// machine that doesn't run quite straight.
struct Tape : EffectBase<8> {
    enum Port { kDrive, kAge, kWobble, kLevelDb, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Drive", kLin | kAtLow, 0.0f, 10.0f}, {"Age (%)", kLin | kAtLow, 0.0f, 100.0f}, {"Wobble (%)", kLin | kAt0, 0.0f, 100.0f}, {"Level (dB)", kLin | kAt0, -24.0f, 24.0f}};

    Bend mBend[2];
    Biquad mBump, mTop, mEmph, mDe;
    Line mLine[2];
    float mSetAge = -1.0f, mAt = 2.0f, mNoise = 0.0f;
    double mWow = 0.0, mFlutter = 0.0;
    uint32_t mSeed = 1;
    Smooth mDrive, mAgeS, mWob, mLevel;

    bool init(float rate) {
        initBase(rate);
        for (Line& l : mLine) l.size(0.01f * rate);
        // Highs hit the tape harder, and are brought back after it.
        mEmph.setHighShelf(4000.0f, 5.0f, rate);
        mDe.setHighShelf(4000.0f, -5.0f, rate);
        for (Smooth* s : {&mDrive, &mAgeS, &mWob, &mLevel}) s->configure(mSmoothCoeff);
        return true;
    }
    void activate() {
        for (int c = 0; c < 2; ++c) { mBend[c].rest(); mLine[c].clear(); }
        for (Biquad* b : {&mBump, &mTop, &mEmph, &mDe}) b->reset();
        mSetAge = -1.0f;
        mWow = mFlutter = 0.0;
        mNoise = 0.0f;
        mAt = 2.0f;
        mSeed = 1;
        mSnap = true;
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float drive = clampf(ctl(kDrive), 0.0f, 10.0f), age = clampf(ctl(kAge) * 0.01f, 0.0f, 1.0f), wob = clampf(ctl(kWobble) * 0.01f, 0.0f, 1.0f), lv = clampf(ctl(kLevelDb), -24.0f, 24.0f);
        snapAll({{&mDrive, drive}, {&mAgeS, age}, {&mWob, wob}, {&mLevel, lv}});
        const float glide = 1.0f - ballistic(6.0f);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float into0 = dbToGain(2.2f * mDrive.value()), into1 = dbToGain(2.2f * mDrive.step(drive));
            // As loud as it came in, for a voice at a usual level.
            auto even = [](float g) { return 0.25f / std::tanh(0.25f * g); };
            float g = into0, out = even(into0) * dbToGain(mLevel.value());
            const float gInc = (into1 - g) / n, outInc = (even(into1) * dbToGain(mLevel.step(lv)) - out) / n;
            const float a = mAgeS.step(age);
            if (a != mSetAge) {
                mBump.setPeaking(90.0f, 1.0f + 2.5f * a, 0.9f, mRate);
                mTop.setCut(true, std::min(20000.0f * std::exp2(-2.4f * a), 0.45f * mRate), mRate);
                mSetAge = a;
            }
            mSeed = mSeed * 1664525u + 1013904223u;
            mNoise = flush(mNoise + 0.02f * (static_cast<float>(mSeed >> 8) / 8388608.0f - 1.0f - mNoise));
            const float sway = 0.6f * static_cast<float>(std::sin(2.0 * 3.14159265358979 * mWow)) + 0.12f * static_cast<float>(std::sin(2.0 * 3.14159265358979 * mFlutter)) + 1.2f * mNoise;
            const float w = mWob.step(wob), to = 2.0f + 0.0016f * mRate * w * (1.0f + clampf(sway, -1.0f, 1.0f));
            mWow += 0.7 * n / mRate;
            mFlutter += 6.3 * n / mRate;
            if (mWow > 1.0) mWow -= 1.0;
            if (mFlutter > 1.0) mFlutter -= 1.0;
            for (unsigned long i = done; i < done + n; ++i) {
                g += gInc;
                out += outInc;
                mAt += glide * (to - mAt);
                const float x[2] = {io.inL[i], io.inR[i]};
                float y[2];
                for (int c = 0; c < 2; ++c) {
                    float v = mBend[c].full(static_cast<double>(mEmph.process(c, x[c])) * g) * out;
                    v = mTop.process(c, mBump.process(c, mDe.process(c, v)));
                    mLine[c].write(v);
                    y[c] = w > 1e-4f ? mLine[c].read(std::max(2.0f, mAt)) : mLine[c].back(1);
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
    }
};

// Air: overtones made from the top of the voice and laid over it, for takes
// that have none left to turn up.
struct Exciter : EffectBase<7> {
    enum Port { kFromHz, kAmount, kColour, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"From (Hz)", kLog | kAtMid, 1500.0f, 8000.0f}, {"Amount (%)", kLin | kAtLow, 0.0f, 100.0f}, {"Colour (%)", kLin | kAtMid, 0.0f, 100.0f}};

    Biquad mPick[2], mAfter;
    Bend mBend[2];
    float mSet = 0.0f, mEnv = 0.0f;
    Smooth mHz, mAmount, mColour;

    bool init(float rate) { initBase(rate); for (Smooth* s : {&mHz, &mAmount, &mColour}) s->configure(mSmoothCoeff); return true; }
    void activate() { mPick[0].reset(); mPick[1].reset(); mAfter.reset(); mBend[0].rest(); mBend[1].rest(); mSet = mEnv = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float hz = std::log2(clampf(ctl(kFromHz), 500.0f, 10000.0f)), amount = clampf(ctl(kAmount) * 0.01f, 0.0f, 1.0f), colour = clampf(ctl(kColour) * 0.01f, 0.0f, 1.0f);
        snapAll({{&mHz, hz}, {&mAmount, amount}, {&mColour, colour}});
        const float up = ballistic(2.0f), down = ballistic(60.0f);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float f = mHz.step(hz);
            if (f != mSet) {
                for (Biquad& b : mPick) b.setCut(false, std::exp2(f), mRate);
                mAfter.setCut(false, std::exp2(f), mRate);
                mSet = f;
            }
            const float a = mAmount.step(amount), col = mColour.step(colour);
            for (unsigned long i = done; i < done + n; ++i) {
                const float x[2] = {io.inL[i], io.inR[i]};
                float h[2];
                for (int c = 0; c < 2; ++c) h[c] = mPick[1].process(c, mPick[0].process(c, x[c]));
                // Driven to the same depth whether sung loud or soft.
                const float p = peakOf(h[0], h[1]);
                mEnv = flush(p + (p > mEnv ? up : down) * (mEnv - p));
                const float level = std::max(mEnv, 1e-4f), g = (0.5f + 3.0f * col) / level;
                float y[2];
                for (int c = 0; c < 2; ++c) {
                    // Off centre, so that both odd and even overtones appear.
                    const float bent = mBend[c].full(static_cast<double>(h[c]) * g + 0.4 * col * (level > 1.01e-4f ? 1.0 : 0.0));
                    y[c] = x[c] + 1.2f * a * mAfter.process(c, bent) * level;
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
    }
};

// A guitar amplifier's three knobs and a choice of what stands in front of the
// microphone. Phone and Radio are what a rapper reaches for.
struct Amp : EffectBase<10> {
    enum Port { kGain, kBass, kMiddle, kTreble, kSpeaker, kLevelDb, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Gain", kLin | kAtLow, 0.0f, 10.0f}, {"Bass (dB)", kLin | kAt0, -12.0f, 12.0f}, {"Middle (dB)", kLin | kAt0, -12.0f, 12.0f}, {"Treble (dB)", kLin | kAt0, -12.0f, 12.0f},
            {"Speaker (0=None 1=Combo 2=Stack 3=Phone 4=Radio)", kInt | kAt1, 0.0f, 4.0f}, {"Level (dB)", kLin | kAt0, -24.0f, 24.0f}};

    Bend mFirst[2], mSecond[2];
    Twice mTwice[2], mBeside[2];
    DrySide mDry;
    Biquad mTight, mBetween, mAfter, mTone[3], mBox[6];
    float mSet[3] = {1e9f, 1e9f, 1e9f};
    int mWas = -1, mStages = 0;
    float mFade = 1.0f;
    Smooth mGain, mLevel, mEq[3];

    bool init(float rate) {
        initBase(rate);
        mDry.size();
        mTight.setCut(false, 110.0f, 2.0f * rate);
        mBetween.setCut(false, 25.0f, 2.0f * rate);
        mAfter.setCut(false, 25.0f, 2.0f * rate);
        mGain.configure(mSmoothCoeff);
        mLevel.configure(mSmoothCoeff);
        for (Smooth& s : mEq) s.configure(mSmoothCoeff);
        return true;
    }
    void activate() {
        for (int c = 0; c < 2; ++c) { mFirst[c].rest(); mSecond[c].rest(); mTwice[c].rest(); mBeside[c].rest(); }
        mTight.reset(); mBetween.reset(); mAfter.reset();
        for (Biquad& b : mTone) b.reset();
        for (Biquad& b : mBox) b.reset();
        std::fill(std::begin(mSet), std::end(mSet), 1e9f);
        mWas = -1;
        mFade = 1.0f;
        mSnap = true;
    }
    void box(int kind) {
        for (Biquad& b : mBox) b.reset();
        auto cut = [&](int i, bool high, float hz) { mBox[i].setCut(high, std::min(hz, 0.45f * mRate), mRate); };
        switch (kind) {
            case 1: cut(0, false, 90); mBox[1].setPeaking(180, 3, 1.2f, mRate); mBox[2].setPeaking(2800, 4, 1.1f, mRate); cut(3, true, 5200); cut(4, true, 6500); mStages = 5; break;
            case 2: cut(0, false, 75); mBox[1].setPeaking(120, 5, 1.4f, mRate); mBox[2].setPeaking(450, -3.5f, 0.9f, mRate); mBox[3].setPeaking(3400, 5, 1.3f, mRate); cut(4, true, 4600); cut(5, true, 5200); mStages = 6; break;
            case 3: cut(0, false, 400); cut(1, false, 380); mBox[2].setPeaking(1700, 6, 1.0f, mRate); cut(3, true, 3000); cut(4, true, 3200); mStages = 5; break;
            case 4: cut(0, false, 220); cut(1, false, 200); mBox[2].setPeaking(1100, 4, 0.8f, mRate); cut(3, true, 4500); cut(4, true, 5000); mStages = 5; break;
            default: mStages = 0;
        }
    }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float gain = clampf(ctl(kGain), 0.0f, 10.0f), lv = clampf(ctl(kLevelDb), -24.0f, 24.0f);
        const float eq[3] = {clampf(ctl(kBass), -12.0f, 12.0f), clampf(ctl(kMiddle), -12.0f, 12.0f), clampf(ctl(kTreble), -12.0f, 12.0f)};
        const int kind = static_cast<int>(clampf(ctl(kSpeaker), 0.0f, 4.0f) + 0.5f);
        for (int b = 0; b < 3; ++b) if (mSnap) mEq[b].snap(eq[b]);
        snapAll({{&mGain, gain}, {&mLevel, lv}});
        if (mWas < 0) { box(kind); mWas = kind; }
        const float fade = 1.0f / (0.006f * mRate);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float lead0 = 1.0f - 0.1f * mGain.value(), lead1 = 1.0f - 0.1f * mGain.step(gain);
            auto into = [](float left) { return dbToGain(38.0f * (1.0f - left * left)); };
            auto even = [](float g) { return 0.25f / std::tanh(0.25f * g); };
            float g = into(lead0), out = even(g) * dbToGain(mLevel.value());
            const float g1 = into(lead1), gInc = (g1 - g) / n, outInc = (even(g1) * dbToGain(mLevel.step(lv)) - out) / n;
            for (int b = 0; b < 3; ++b) {
                const float v = mEq[b].step(eq[b]);
                if (v == mSet[b]) continue;
                mSet[b] = v;
                if (b == 0) mTone[0].setLowShelf(180.0f, v, mRate);
                if (b == 1) mTone[1].setPeaking(700.0f, v, 0.7f, mRate);
                if (b == 2) mTone[2].setHighShelf(2600.0f, v, mRate);
            }
            for (unsigned long i = done; i < done + n; ++i) {
                g += gInc;
                out += outInc;
                // Another speaker is carried in while the sound is down.
                if (kind != mWas) { mFade -= fade; if (mFade <= 0.0f) { mFade = 0.0f; box(kind); mWas = kind; } }
                else if (mFade < 1.0f) mFade = std::min(1.0f, mFade + fade);
                const float x[2] = {io.inL[i], io.inR[i]};
                float y[2];
                for (int c = 0; c < 2; ++c) mDry.keep(c, i, mBeside[c].run(x[c], [](float v) { return v; }));
                for (int c = 0; c < 2; ++c) {
                    float v = mTwice[c].run(x[c], [&](float u) {
                        u = mFirst[c].run(static_cast<double>(mTight.process(c, u)) * g);
                        u = mBetween.process(c, u);
                        u = mSecond[c].run(1.5 * u + 0.12 * std::fabs(static_cast<double>(u)));
                        return mAfter.process(c, u);
                    }) * out * 0.72f;
                    for (Biquad& b : mTone) v = b.process(c, v);
                    for (int s = 0; s < mStages; ++s) v = mBox[s].process(c, v);
                    y[c] = v * mFade;
                }
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
    }
};

// ---- width ---------------------------------------------------------------

// Width turns the difference between the sides up or down. A voice recorded
// with one microphone has none: Fill makes some out of it, in a way that is
// gone again when a phone plays both sides through one speaker.
struct Width : EffectBase<7> {
    enum Port { kWidth, kFill, kLowHz, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Width (%)", kLin | kAt100, 0.0f, 200.0f}, {"Fill (%)", kLin | kAtMid, 0.0f, 100.0f}, {"Lows in the middle (Hz)", kLog | kAtMid, 20.0f, 500.0f}};

    Line mLate;
    Cut mLow[2];
    float mSet = 0.0f;
    Smooth mW, mF, mL;

    bool init(float rate) { initBase(rate); mLate.size(0.014f * rate); for (Smooth* s : {&mW, &mF, &mL}) s->configure(mSmoothCoeff); return true; }
    void activate() { mLate.clear(); mLow[0].reset(); mLow[1].reset(); mSet = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float w = clampf(ctl(kWidth) * 0.01f, 0.0f, 2.0f), f = clampf(ctl(kFill) * 0.01f, 0.0f, 1.0f), low = std::log2(clampf(ctl(kLowHz), 20.0f, 1000.0f));
        snapAll({{&mW, w}, {&mF, f}, {&mL, low}});
        const unsigned long late = static_cast<unsigned long>(0.0113f * mRate);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float hz = mL.step(low);
            if (hz != mSet) { for (Cut& b : mLow) b.f.setCut(false, std::exp2(hz), mRate); mSet = hz; }
            for (Cut& b : mLow) b.turn(hz > 4.4f, mRate);  // over 21 Hz
            float ww = mW.value(), ff = mF.value();
            const float wInc = (mW.step(w) - ww) / n, fInc = (mF.step(f) - ff) / n;
            for (unsigned long i = done; i < done + n; ++i) {
                ww += wInc;
                ff += fInc;
                const float mid = 0.5f * (io.inL[i] + io.inR[i]);
                float side = 0.5f * (io.inL[i] - io.inR[i]) * ww;
                mLate.write(mid);
                side += 0.7f * ff * mLate.back(late);
                side = mLow[1].process(0, mLow[0].process(0, side));
                io.outL[i] = mid + side;
                io.outR[i] = mid - side;
            }
            done += n;
        }
    }
};

// ---- pitch ---------------------------------------------------------------

// Another note, another singer, or both. For one voice at a time.
struct VoiceShift : EffectBase<6> {
    enum Port { kPitch, kSize, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {{"Pitch (semitones)", kLin | kAt0, -12.0f, 12.0f}, {"Singer (semitones)", kLin | kAt0, -12.0f, 12.0f}};

    VoiceGrains mVoice;
    Smooth mPitch, mSize;

    bool init(float rate) { initBase(rate); mVoice.start(rate); mPitch.configure(mSmoothCoeff); mSize.configure(mSmoothCoeff); return true; }
    void activate() { mVoice.rest(); mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        const float pitch = clampf(ctl(kPitch), -24.0f, 24.0f), size = clampf(ctl(kSize), -12.0f, 12.0f);
        snapAll({{&mPitch, pitch}, {&mSize, size}});
        PitchTune::Settings s;
        s.amount = 0.0f;
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const VoiceGrains::Voice v{mPitch.step(pitch), mSize.step(size)};
            for (unsigned long i = done; i < done + n; ++i) {
                mVoice.take(io.inL[i], io.inR[i], s);
                float l, r;
                mVoice.sound(0, v, l, r);
                mVoice.next();
                io.outL[i] = flush(l);
                io.outR[i] = flush(r);
            }
            done += n;
        }
    }
};

// One or two more singers, on other notes of the song's key: a third up is a
// big or a small one, whichever belongs. They sing in tune, whoever leads.
struct Harmony : EffectBase<10> {
    enum Port { kKey, kScale, kFirst, kSecond, kLevelDb, kSpread, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {
            {"Key", kInt | kAt0, 0.0f, 11.0f}, {"Scale", kInt | kAt1, 0.0f, 6.0f}, {"First voice", kInt | kAt0, -12.0f, 12.0f}, {"Second voice", kInt | kAt0, -12.0f, 12.0f},
            {"Voices (dB)", kLin | kAt0, -24.0f, 6.0f}, {"Spread (%)", kLin | kAtMid, 0.0f, 100.0f}};

    VoiceGrains mVoice;
    float mShift[2] = {}, mOn[2] = {};
    Smooth mLevel, mSpread;

    bool init(float rate) { initBase(rate); mVoice.start(rate); mLevel.configure(mSmoothCoeff); mSpread.configure(mSmoothCoeff); return true; }
    void activate() { mVoice.rest(); mShift[0] = mShift[1] = mOn[0] = mOn[1] = 0.0f; mSnap = true; }

    void run(unsigned long count) {
        const AudioPorts io = ports();
        if (!io.connected()) return;
        auto whole = [&](int p, float lo, float hi) { return static_cast<int>(std::lround(clampf(ctl(p), lo, hi))); };
        PitchTune::Settings s;
        s.key = whole(kKey, 0, 11);
        s.scale = whole(kScale, 0, PitchTune::kScales - 1.0f);
        s.amount = 0.0f;
        const int steps[2] = {whole(kFirst, -12, 12), whole(kSecond, -12, 12)};
        const float lv = clampf(ctl(kLevelDb), -60.0f, 12.0f), spread = clampf(ctl(kSpread) * 0.01f, 0.0f, 1.0f);
        const bool first = mSnap;
        snapAll({{&mLevel, lv}, {&mSpread, spread}});
        if (first) for (int v = 0; v < 2; ++v) mOn[v] = steps[v] ? 1.0f : 0.0f;
        const float glide = 1.0f - std::exp(-static_cast<float>(kChunk) / (0.018f * mRate)), fade = 1.0f / (0.02f * mRate);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(kChunk, count - done);
            const float heard = mVoice.hears();
            const int note = mVoice.note();
            VoiceGrains::Voice voice[2];
            for (int v = 0; v < 2; ++v) {
                if (heard > 0.0f && note >= 0 && steps[v]) {
                    const float to = static_cast<float>(VoiceGrains::stepped(note, steps[v], s.key, s.scale)) - heard;
                    // A new note is a new note; within one they follow gently.
                    mShift[v] = std::fabs(to - mShift[v]) > 0.8f ? to : mShift[v] + glide * (to - mShift[v]);
                }
                voice[v].semis = mShift[v];
                // Not quite the same throat, or it would be a machine.
                voice[v].size = v == 0 ? 0.35f : -0.45f;
            }
            const float level = dbToGain(mLevel.step(lv)), sp = mSpread.step(spread);
            const float nearer = level * std::sqrt(0.5f + 0.5f * sp), further = level * std::sqrt(0.5f - 0.5f * sp);
            for (unsigned long i = done; i < done + n; ++i) {
                const float l = io.inL[i], r = io.inR[i], mid = 0.5f * (l + r);
                mVoice.take(mid, 0.0f, s);
                float y[2] = {l, r};
                for (int v = 0; v < 2; ++v) {
                    mOn[v] += clampf((steps[v] ? 1.0f : 0.0f) - mOn[v], -fade, fade);
                    if (mOn[v] <= 0.0f) continue;
                    float a, unused;
                    mVoice.sound(v, voice[v], a, unused);
                    a = flush(a) * mOn[v];
                    y[v] += nearer * a;
                    y[1 - v] += further * a;
                }
                mVoice.next();
                io.outL[i] = y[0];
                io.outR[i] = y[1];
            }
            done += n;
        }
    }
};

// ---- one knob ------------------------------------------------------------

// Several effects set up to be turned as one. 0% is what came in.
template <class T>
struct Part {
    T fx;
    float v[T::kPortCount] = {};
    bool init(float rate) {
        for (unsigned long p = 0; p < T::kFirstAudioPort; ++p) fx.mPort[p] = &v[p];
        return fx.init(rate);
    }
    void run(float* l, float* r, unsigned long n) {
        const unsigned long a = T::kFirstAudioPort;
        fx.mPort[a] = fx.mPort[a + 2] = l;
        fx.mPort[a + 1] = fx.mPort[a + 3] = r;
        fx.run(n);
    }
};

struct OneKnob : EffectBase<5> {
    enum Port { kAmount, kInL, kInR, kOutL, kOutR };
    static constexpr Knob kKnobs[] = {{"Amount (%)", kLin | kAtMid, 0.0f, 100.0f}};
    // Copies the input over and says how far the knob is turned, 0 to 1.
    bool begin(unsigned long count, AudioPorts& io, float& a) {
        io = ports();
        if (!io.connected()) return false;
        if (io.outL != io.inL) std::memcpy(io.outL, io.inL, count * sizeof(float));
        if (io.outR != io.inR) std::memcpy(io.outR, io.inR, count * sizeof(float));
        a = clampf(ctl(kAmount) * 0.01f, 0.0f, 1.0f);
        return true;
    }
};

struct Brighter : OneKnob {
    Part<Eq3> eq; Part<Exciter> air;
    bool init(float rate) { initBase(rate); return eq.init(rate) && air.init(rate); }
    void activate() { eq.fx.activate(); air.fx.activate(); }
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        eq.v[Eq3::kMidHz] = 420.0f; eq.v[Eq3::kMidDb] = -2.0f * a; eq.v[Eq3::kHighDb] = 7.0f * a;
        air.v[Exciter::kFromHz] = 4500.0f; air.v[Exciter::kAmount] = 35.0f * a; air.v[Exciter::kColour] = 40.0f;
        eq.run(io.outL, io.outR, n);
        air.run(io.outL, io.outR, n);
    }
};

struct Punchy : OneKnob {
    Part<Fet> squeeze; Part<Shaper> hit;
    bool init(float rate) { initBase(rate); return squeeze.init(rate) && hit.init(rate); }
    void activate() { squeeze.fx.activate(); hit.fx.activate(); }
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        // Slow enough to let the start of a word through, quick to let go.
        squeeze.v[Fet::kInput] = 12.0f * a; squeeze.v[Fet::kOutput] = -8.0f * a; squeeze.v[Fet::kAttackMs] = 5.0f; squeeze.v[Fet::kReleaseMs] = 90.0f; squeeze.v[Fet::kRatio] = 1.0f + 4.0f * a;
        hit.v[Shaper::kAttack] = 55.0f * a; hit.v[Shaper::kSustain] = 0.0f; hit.v[Shaper::kLevelDb] = -1.0f * a;
        squeeze.run(io.outL, io.outR, n);
        hit.run(io.outL, io.outR, n);
    }
};

struct Leveller : OneKnob {
    Part<Opto> hold; Part<Fet> peaks;
    bool init(float rate) { initBase(rate); return hold.init(rate) && peaks.init(rate); }
    void activate() { hold.fx.activate(); peaks.fx.activate(); }
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        hold.v[Opto::kSqueeze] = 68.0f * a; hold.v[Opto::kGain] = 50.0f + 27.0f * a; hold.v[Opto::kMode] = 0.0f;
        peaks.v[Fet::kInput] = 4.0f * a; peaks.v[Fet::kOutput] = (6.0f * a - 5.2f) * a; peaks.v[Fet::kAttackMs] = 0.8f; peaks.v[Fet::kReleaseMs] = 120.0f; peaks.v[Fet::kRatio] = 1.0f + 3.0f * a;
        hold.run(io.outL, io.outR, n);
        peaks.run(io.outL, io.outR, n);
    }
};

struct Roomy : OneKnob {
    Part<Plate> plate;
    bool init(float rate) { initBase(rate); return plate.init(rate); }
    void activate() { plate.fx.activate(); }
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        plate.v[Plate::kDecay] = 0.5f + 1.3f * a; plate.v[Plate::kPreMs] = 12.0f; plate.v[Plate::kLowCutHz] = 260.0f; plate.v[Plate::kHighCutHz] = 7500.0f; plate.v[Plate::kWidth] = 100.0f; plate.v[Plate::kMix] = 42.0f * a;
        plate.run(io.outL, io.outR, n);
    }
};

struct Clearer : OneKnob {
    Part<GraphicEq> eq; Part<Exciter> air;
    bool init(float rate) { initBase(rate); return eq.init(rate) && air.init(rate); }
    void activate() { eq.fx.activate(); air.fx.activate(); }
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        const float db[8] = {-4.0f, -2.0f, -3.0f, 0.0f, 1.0f, 3.5f, 2.0f, 3.0f};
        for (int b = 0; b < 8; ++b) eq.v[b] = db[b] * a;
        eq.v[GraphicEq::kLevelDb] = 0.5f * a;
        air.v[Exciter::kFromHz] = 5000.0f; air.v[Exciter::kAmount] = 22.0f * a; air.v[Exciter::kColour] = 30.0f;
        eq.run(io.outL, io.outR, n);
        air.run(io.outL, io.outR, n);
    }
};

// Grit fades in over the clean voice at the start of the knob and is driven
// harder from there.
template <class T>
struct Gritty : OneKnob {
    Part<T> grit;
    std::vector<float> dry[2];
    float mix = 0.0f;
    bool init(float rate) { initBase(rate); for (auto& d : dry) d.assign(256, 0.0f); return grit.init(rate); }
    void activate() { grit.fx.activate(); mix = 0.0f; mSnap = true; }
    void go(const AudioPorts& io, unsigned long count, float a) {
        const float to = std::min(1.0f, 4.0f * a);
        if (mSnap) { mix = to; mSnap = false; }
        const float glide = 1.0f - ballistic(8.0f);
        for (unsigned long done = 0; done < count;) {
            const unsigned long n = std::min<unsigned long>(256, count - done);
            std::memcpy(dry[0].data(), io.outL + done, n * sizeof(float));
            std::memcpy(dry[1].data(), io.outR + done, n * sizeof(float));
            grit.run(io.outL + done, io.outR + done, n);
            for (unsigned long i = 0; i < n; ++i) {
                mix += glide * (to - mix);
                if (std::fabs(to - mix) < 1e-6f) mix = to;
                io.outL[done + i] = dry[0][i] + mix * (io.outL[done + i] - dry[0][i]);
                io.outR[done + i] = dry[1][i] + mix * (io.outR[done + i] - dry[1][i]);
            }
            done += n;
        }
    }
};
struct Dirty : Gritty<Drive> {
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        grit.v[Drive::kDrive] = 1.0f + 6.5f * a; grit.v[Drive::kToneHz] = 7000.0f - 2500.0f * a; grit.v[Drive::kLevelDb] = -a - 4.3f * (2.0f - a) * a;
        go(io, n, a);
    }
};
struct Toasty : Gritty<Tape> {
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        grit.v[Tape::kDrive] = 6.0f * a; grit.v[Tape::kAge] = 45.0f * a; grit.v[Tape::kWobble] = 0.0f; grit.v[Tape::kLevelDb] = 0.0f;
        go(io, n, a);
    }
};
struct Bassy : Gritty<Tape> {
    Part<Eq3> eq;
    bool init(float rate) { return Gritty<Tape>::init(rate) && eq.init(rate); }
    void activate() { Gritty<Tape>::activate(); eq.fx.activate(); }
    void run(unsigned long n) {
        AudioPorts io; float a;
        if (!begin(n, io, a)) return;
        eq.v[Eq3::kLowDb] = 7.0f * a; eq.v[Eq3::kMidHz] = 330.0f; eq.v[Eq3::kMidDb] = -2.5f * a;
        eq.run(io.outL, io.outR, n);
        grit.v[Tape::kDrive] = 2.0f * a; grit.v[Tape::kAge] = 0.0f; grit.v[Tape::kWobble] = 0.0f; grit.v[Tape::kLevelDb] = 0.0f;
        go(io, n, a);
    }
};
