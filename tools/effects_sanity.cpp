// Host-side sanity check for the built-in LADSPA effects. No Android, no Oboe.
//
//   g++ -O2 -std=c++17 -Wall -Wextra -Iapp/src/main/cpp tools/effects_sanity.cpp
//       app/src/main/cpp/effects/BuiltinEffects.cpp -o /tmp/fx_sanity && /tmp/fx_sanity
//
// (one line; wrapped here for readability)
//
// Exits nonzero if any check fails.

#include <array>
#include <cmath>
#include <iterator>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <random>
#include <vector>

#include "effects/BuiltinEffects.h"

namespace {

int gFailures = 0;

__attribute__((format(printf, 2, 3)))
void check(bool ok, const char* fmt, ...) {
    char msg[256];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(msg, sizeof msg, fmt, ap);
    va_end(ap);
    printf("%s  %s\n", ok ? "PASS" : "FAIL", msg);
    if (!ok) ++gFailures;
}

// The LADSPA v1.1 default rules, exactly as the header specifies them. The
// app's parameter UI has to do the same thing, so exercising it here keeps the
// descriptors honest.
float defaultOf(const LADSPA_PortRangeHint& h, unsigned long rate) {
    const LADSPA_PortRangeHintDescriptor hd = h.HintDescriptor;
    float lo = h.LowerBound;
    float hi = h.UpperBound;
    if (LADSPA_IS_HINT_SAMPLE_RATE(hd)) {
        lo *= static_cast<float>(rate);
        hi *= static_cast<float>(rate);
    }
    const bool log = LADSPA_IS_HINT_LOGARITHMIC(hd) && lo > 0.0f && hi > 0.0f;
    auto blend = [&](float a, float b) {
        return log ? std::exp(std::log(lo) * a + std::log(hi) * b) : lo * a + hi * b;
    };

    float v = 0.0f;
    if (LADSPA_IS_HINT_DEFAULT_MINIMUM(hd)) v = lo;
    else if (LADSPA_IS_HINT_DEFAULT_LOW(hd)) v = blend(0.75f, 0.25f);
    else if (LADSPA_IS_HINT_DEFAULT_MIDDLE(hd)) v = blend(0.5f, 0.5f);
    else if (LADSPA_IS_HINT_DEFAULT_HIGH(hd)) v = blend(0.25f, 0.75f);
    else if (LADSPA_IS_HINT_DEFAULT_MAXIMUM(hd)) v = hi;
    else if (LADSPA_IS_HINT_DEFAULT_0(hd)) v = 0.0f;
    else if (LADSPA_IS_HINT_DEFAULT_1(hd)) v = 1.0f;
    else if (LADSPA_IS_HINT_DEFAULT_100(hd)) v = 100.0f;
    else if (LADSPA_IS_HINT_DEFAULT_440(hd)) v = 440.0f;
    if (LADSPA_IS_HINT_INTEGER(hd)) v = std::round(v);
    return v;
}

bool isControlIn(const LADSPA_Descriptor* d, unsigned long p) {
    return LADSPA_IS_PORT_CONTROL(d->PortDescriptors[p]) &&
           LADSPA_IS_PORT_INPUT(d->PortDescriptors[p]);
}

// Instantiates one plugin, holds its control values, and drives audio through
// it in host-sized blocks (re-connecting the audio ports per block, which the
// LADSPA contract allows).
class Fx {
public:
    Fx(const LADSPA_Descriptor* d, unsigned long rate) : mDesc(d), mCtl(d->PortCount, 0.0f) {
        mHandle = d->instantiate(d, rate);
        if (!mHandle) return;
        for (unsigned long p = 0; p < d->PortCount; ++p) {
            if (isControlIn(d, p)) {
                mCtl[p] = defaultOf(d->PortRangeHints[p], rate);
                d->connect_port(mHandle, p, &mCtl[p]);
            } else if (LADSPA_IS_PORT_AUDIO(d->PortDescriptors[p])) {
                (LADSPA_IS_PORT_INPUT(d->PortDescriptors[p]) ? mAudioIn : mAudioOut)
                        .push_back(p);
            }
        }
    }

    ~Fx() {
        if (!mHandle) return;
        if (mDesc->deactivate) mDesc->deactivate(mHandle);
        mDesc->cleanup(mHandle);
    }

    Fx(const Fx&) = delete;
    Fx& operator=(const Fx&) = delete;

    bool valid() const { return mHandle != nullptr && mAudioIn.size() == 2 && mAudioOut.size() == 2; }
    void set(unsigned long port, float v) { mCtl[port] = v; }

    void activate() {
        if (mDesc->activate) mDesc->activate(mHandle);
    }

    void process(const float* inL, const float* inR, float* outL, float* outR,
                 size_t frames, size_t block) {
        for (size_t off = 0; off < frames; off += block) {
            const size_t n = std::min(block, frames - off);
            mDesc->connect_port(mHandle, mAudioIn[0], const_cast<float*>(inL) + off);
            mDesc->connect_port(mHandle, mAudioIn[1], const_cast<float*>(inR) + off);
            mDesc->connect_port(mHandle, mAudioOut[0], outL + off);
            mDesc->connect_port(mHandle, mAudioOut[1], outR + off);
            mDesc->run(mHandle, n);
        }
    }

private:
    const LADSPA_Descriptor* mDesc;
    LADSPA_Handle mHandle = nullptr;
    std::vector<float> mCtl;
    std::vector<unsigned long> mAudioIn, mAudioOut;
};

std::vector<float> sine(size_t frames, float hz, float rate, float amp) {
    std::vector<float> v(frames);
    for (size_t i = 0; i < frames; ++i)
        v[i] = amp * std::sin(2.0f * 3.14159265f * hz * static_cast<float>(i) / rate);
    return v;
}

float rms(const std::vector<float>& v, size_t from, size_t to) {
    double acc = 0.0;
    for (size_t i = from; i < to; ++i) acc += static_cast<double>(v[i]) * v[i];
    return static_cast<float>(std::sqrt(acc / static_cast<double>(to - from)));
}

float peak(const std::vector<float>& v, size_t from, size_t to) {
    float p = 0.0f;
    for (size_t i = from; i < to; ++i) p = std::fmax(p, std::fabs(v[i]));
    return p;
}

bool allFinite(const std::vector<float>& v) {
    for (float x : v)
        if (!std::isfinite(x)) return false;
    return true;
}

float maxDiff(const std::vector<float>& a, const std::vector<float>& b) {
    float m = 0.0f;
    for (size_t i = 0; i < a.size(); ++i) m = std::fmax(m, std::fabs(a[i] - b[i]));
    return m;
}

// Largest sample-to-sample jump. A gain that steps instead of ramping shows up
// here as a discontinuity the input never had.
float maxStep(const std::vector<float>& v, size_t from, size_t to) {
    float m = 0.0f;
    for (size_t i = from + 1; i < to; ++i) m = std::fmax(m, std::fabs(v[i] - v[i - 1]));
    return m;
}

// White noise normalised to an exact peak amplitude, so tests that care about a
// signal sitting just under a threshold can rely on it.
std::vector<float> noiseBuf(size_t frames, float amp, unsigned seed) {
    std::vector<float> v(frames);
    std::mt19937 rng(seed);
    std::normal_distribution<float> d(0.0f, 1.0f);
    for (auto& x : v) x = d(rng);
    const float p = peak(v, 0, frames);
    for (auto& x : v) x *= amp / p;
    return v;
}

// dB gain of a steady tone measured over the tail, after the filter settles.
float toneGainDb(const LADSPA_Descriptor* d, unsigned long rate,
                 const std::vector<std::pair<unsigned long, float>>& params, float hz) {
    const size_t frames = rate / 2;
    const std::vector<float> in = sine(frames, hz, static_cast<float>(rate), 0.25f);
    std::vector<float> outL(frames, 0.0f), outR(frames, 0.0f);
    Fx fx(d, rate);
    for (const auto& p : params) fx.set(p.first, p.second);
    fx.activate();
    fx.process(in.data(), in.data(), outL.data(), outR.data(), frames, 128);
    const size_t from = frames / 2;
    const float ref = rms(in, from, frames);
    const float got = rms(outL, from, frames);
    return 20.0f * std::log10(std::fmax(got, 1e-12f) / ref);
}

void printPortTable() {
    for (unsigned long i = 0; i < kPawBuiltinCount; ++i) {
        const LADSPA_Descriptor* d = pawBuiltinDescriptor(i);
        printf("\n%s  [%s]  id=0x%lX  ports=%lu\n", d->Name, d->Label, d->UniqueID,
               d->PortCount);
        for (unsigned long p = 0; p < d->PortCount; ++p) {
            const LADSPA_PortDescriptor pd = d->PortDescriptors[p];
            const LADSPA_PortRangeHint& h = d->PortRangeHints[p];
            const char* kind = LADSPA_IS_PORT_CONTROL(pd)
                                       ? "control in"
                                       : (LADSPA_IS_PORT_INPUT(pd) ? "audio in   " : "audio out  ");
            if (isControlIn(d, p)) {
                printf("  [%lu] %-15s %s  %9.2f .. %9.2f  default %8.2f%s\n", p,
                       d->PortNames[p], kind, h.LowerBound, h.UpperBound,
                       defaultOf(h, 48000), LADSPA_IS_HINT_LOGARITHMIC(h.HintDescriptor)
                                                    ? "  (log)" : "");
            } else {
                printf("  [%lu] %-15s %s\n", p, d->PortNames[p], kind);
            }
        }
    }
    printf("\n");
}

void testDescriptors() {
    check(pawBuiltinDescriptor(kPawBuiltinCount) == nullptr,
          "descriptor index %lu returns nullptr", kPawBuiltinCount);
    check(pawBuiltinDescriptor(99) == nullptr, "descriptor index 99 returns nullptr");

    for (unsigned long i = 0; i < kPawBuiltinCount; ++i) {
        const LADSPA_Descriptor* d = pawBuiltinDescriptor(i);
        if (!d) {
            check(false, "descriptor %lu is non-null", i);
            continue;
        }
        unsigned ain = 0, aout = 0, cin = 0;
        bool hintsOk = true;
        for (unsigned long p = 0; p < d->PortCount; ++p) {
            const LADSPA_PortDescriptor pd = d->PortDescriptors[p];
            if (LADSPA_IS_PORT_AUDIO(pd)) {
                LADSPA_IS_PORT_INPUT(pd) ? ++ain : ++aout;
            } else if (isControlIn(d, p)) {
                ++cin;
                const LADSPA_PortRangeHint& h = d->PortRangeHints[p];
                const float def = defaultOf(h, 48000);
                if (!LADSPA_IS_HINT_BOUNDED_BELOW(h.HintDescriptor) ||
                    !LADSPA_IS_HINT_BOUNDED_ABOVE(h.HintDescriptor) ||
                    !LADSPA_IS_HINT_HAS_DEFAULT(h.HintDescriptor) ||
                    def < h.LowerBound || def > h.UpperBound || !d->PortNames[p][0]) {
                    hintsOk = false;
                }
            }
        }
        check(ain == 2 && aout == 2, "%s: 2 audio in / 2 audio out (got %u/%u)", d->Label,
              ain, aout);
        check(hintsOk, "%s: all %u control ports bounded, named and defaulted", d->Label,
              cin);
        check(LADSPA_IS_HARD_RT_CAPABLE(d->Properties) &&
                      !LADSPA_IS_INPLACE_BROKEN(d->Properties),
              "%s: hard-RT capable, in-place supported", d->Label);
        check(d->instantiate && d->connect_port && d->run && d->cleanup,
              "%s: mandatory entry points present", d->Label);
    }
}

void testRobustness() {
    std::mt19937 rng(7);
    std::normal_distribution<float> noise(0.0f, 0.3f);

    for (unsigned long rate : {32000u, 44100u, 48000u, 96000u}) {
        const size_t frames = rate / 4;
        std::vector<float> nL(frames), nR(frames), silence(frames, 0.0f);
        for (size_t i = 0; i < frames; ++i) {
            nL[i] = noise(rng);
            nR[i] = noise(rng);
        }

        for (unsigned long i = 0; i < kPawBuiltinCount; ++i) {
            const LADSPA_Descriptor* d = pawBuiltinDescriptor(i);
            bool ok = true;
            for (size_t block : {1u, 37u, 64u, 1024u}) {
                std::vector<float> outL(frames, 0.0f), outR(frames, 0.0f);
                Fx fx(d, rate);
                if (!fx.valid()) {
                    ok = false;
                    break;
                }
                fx.activate();
                fx.process(nL.data(), nR.data(), outL.data(), outR.data(), frames, block);
                ok = ok && allFinite(outL) && allFinite(outR);
                // Silence straight after loud noise: must decay clean, no NaN
                // and no denormal-fed garbage.
                fx.process(silence.data(), silence.data(), outL.data(), outR.data(), frames,
                           block);
                ok = ok && allFinite(outL) && allFinite(outR);
            }
            check(ok, "%s @ %lu Hz: noise + silence finite at blocks 1/37/64/1024", d->Label,
                  rate);
        }
    }
}

void testEq() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(0);
    enum { kLowDb, kMidDb, kMidHz, kHighDb };

    const float lowBoost100 = toneGainDb(d, 48000, {{kLowDb, 12.0f}}, 100.0f);
    const float lowBoost8k = toneGainDb(d, 48000, {{kLowDb, 12.0f}}, 8000.0f);
    check(lowBoost100 > 9.0f, "EQ +12 dB low shelf: 100 Hz gain %+.2f dB (> +9)", lowBoost100);
    check(std::fabs(lowBoost8k) < 0.5f, "EQ +12 dB low shelf: 8 kHz gain %+.2f dB (|.| < 0.5)",
          lowBoost8k);

    const float highBoost8k = toneGainDb(d, 48000, {{kHighDb, 12.0f}}, 8000.0f);
    const float highBoost100 = toneGainDb(d, 48000, {{kHighDb, 12.0f}}, 100.0f);
    check(highBoost8k > 9.0f, "EQ +12 dB high shelf: 8 kHz gain %+.2f dB (> +9)", highBoost8k);
    check(std::fabs(highBoost100) < 0.5f,
          "EQ +12 dB high shelf: 100 Hz gain %+.2f dB (|.| < 0.5)", highBoost100);

    const float cut100 = toneGainDb(d, 48000, {{kLowDb, -12.0f}}, 100.0f);
    check(cut100 < -9.0f, "EQ -12 dB low shelf: 100 Hz gain %+.2f dB (< -9)", cut100);

    const float midOn = toneGainDb(d, 48000, {{kMidDb, 12.0f}, {kMidHz, 1000.0f}}, 1000.0f);
    const float midOff = toneGainDb(d, 48000, {{kMidDb, 12.0f}, {kMidHz, 1000.0f}}, 100.0f);
    check(std::fabs(midOn - 12.0f) < 0.5f, "EQ +12 dB mid @1 kHz: 1 kHz gain %+.2f dB", midOn);
    check(std::fabs(midOff) < 1.0f, "EQ +12 dB mid @1 kHz: 100 Hz gain %+.2f dB", midOff);

    // Flat EQ must be transparent: identical coefficients top and bottom.
    const size_t frames = 8192;
    std::mt19937 rng(11);
    std::normal_distribution<float> noise(0.0f, 0.3f);
    std::vector<float> in(frames), outL(frames, 0.0f), outR(frames, 0.0f);
    for (auto& v : in) v = noise(rng);
    Fx fx(d, 48000);
    fx.set(kLowDb, 0.0f);
    fx.set(kMidDb, 0.0f);
    fx.set(kHighDb, 0.0f);
    fx.activate();
    fx.process(in.data(), in.data(), outL.data(), outR.data(), frames, 128);
    const float diff = maxDiff(in, outL);
    check(diff <= 1e-7f, "EQ flat at 0 dB is unity (max diff %.3g)", static_cast<double>(diff));
}

void testCompressor() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(1);
    enum { kThreshDb, kRatio, kAttackMs, kReleaseMs, kMakeupDb };
    const unsigned long rate = 48000;

    // 300 ms loud, then 800 ms quiet well under the threshold, long enough for
    // a 200 ms release to run all the way back to unity.
    const size_t loud = rate * 300 / 1000;
    const size_t quiet = rate * 800 / 1000;
    std::vector<float> in = sine(loud, 1000.0f, rate, 0.9f);
    const std::vector<float> tail = sine(quiet, 1000.0f, rate, 0.05f);
    in.insert(in.end(), tail.begin(), tail.end());
    std::vector<float> outL(in.size(), 0.0f), outR(in.size(), 0.0f);

    Fx fx(d, rate);
    fx.set(kThreshDb, -20.0f);
    fx.set(kRatio, 8.0f);
    fx.set(kAttackMs, 5.0f);
    fx.set(kReleaseMs, 200.0f);
    fx.set(kMakeupDb, 0.0f);
    fx.activate();
    fx.process(in.data(), in.data(), outL.data(), outR.data(), in.size(), 64);

    const float burstPeak = peak(outL, loud - rate / 10, loud);
    check(burstPeak < 0.45f && burstPeak > 0.02f,
          "comp: 0.9 burst squashed to %.3f peak (thr -20 dB, 8:1)",
          static_cast<double>(burstPeak));

    const float justAfter = peak(outL, loud, loud + rate / 100);          // first 10 ms
    const float recovered = peak(outL, in.size() - rate / 10, in.size()); // last 100 ms
    check(recovered > 2.0f * justAfter,
          "comp: releases after burst (%.4f -> %.4f over 800 ms)",
          static_cast<double>(justAfter), static_cast<double>(recovered));
    check(std::fabs(recovered - 0.05f) < 0.005f,
          "comp: recovers to unity below threshold (%.4f vs 0.05)",
          static_cast<double>(recovered));
    check(allFinite(outL) && allFinite(outR), "comp: output finite");

    // Ratio 1:1 at 0 dB threshold with no makeup is a straight wire.
    std::mt19937 rng(13);
    std::normal_distribution<float> noise(0.0f, 0.2f);
    const size_t frames = 8192;
    std::vector<float> dry(frames), dL(frames, 0.0f), dR(frames, 0.0f);
    for (auto& v : dry) v = noise(rng);
    Fx unity(d, rate);
    unity.set(kThreshDb, 0.0f);
    unity.set(kRatio, 1.0f);
    unity.set(kMakeupDb, 0.0f);
    unity.activate();
    unity.process(dry.data(), dry.data(), dL.data(), dR.data(), frames, 128);
    const float diff = maxDiff(dry, dL);
    check(diff <= 1e-7f, "comp: 1:1 ratio, 0 dB makeup is unity (max diff %.3g)",
          static_cast<double>(diff));
}

void testDelay() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(2);
    enum { kTimeMs, kFeedbackPct, kMixPct };
    const unsigned long rate = 48000;
    const float timeMs = 100.0f;
    const float feedback = 0.5f;

    const size_t frames = rate * 350 / 1000;
    std::vector<float> in(frames, 0.0f), outL(frames, 0.0f), outR(frames, 0.0f);
    in[0] = 1.0f;

    Fx fx(d, rate);
    fx.set(kTimeMs, timeMs);
    fx.set(kFeedbackPct, feedback * 100.0f);
    fx.set(kMixPct, 100.0f);
    fx.activate();
    fx.process(in.data(), in.data(), outL.data(), outR.data(), frames, 64);

    const size_t expect = static_cast<size_t>(timeMs * 0.001f * rate);
    const size_t tolerance = rate / 1000;  // 1 ms
    bool ok = true;
    for (int echo = 1; echo <= 3; ++echo) {
        const size_t centre = expect * static_cast<size_t>(echo);
        const size_t from = centre - 2 * tolerance;
        const size_t to = std::min(frames, centre + 2 * tolerance);
        size_t at = from;
        float best = 0.0f;
        for (size_t i = from; i < to; ++i) {
            if (std::fabs(outL[i]) > best) {
                best = std::fabs(outL[i]);
                at = i;
            }
        }
        const float want = std::pow(feedback, static_cast<float>(echo - 1));
        const bool hit = at >= centre - tolerance && at <= centre + tolerance &&
                         std::fabs(best - want) < 0.02f * want + 1e-4f;
        check(hit, "delay: echo %d at %.2f ms amp %.4f (want %.2f ms, %.4f)", echo,
              1000.0 * static_cast<double>(at) / rate, static_cast<double>(best),
              static_cast<double>(timeMs * echo), static_cast<double>(want));
        ok = ok && hit;
    }
    check(peak(outL, 0, tolerance) < 1e-6f, "delay: 100%% wet passes no dry signal");

    // Mix at 0 % is a straight wire.
    std::mt19937 rng(17);
    std::normal_distribution<float> noise(0.0f, 0.25f);
    const size_t n = 8192;
    std::vector<float> dry(n), dL(n, 0.0f), dR(n, 0.0f);
    for (auto& v : dry) v = noise(rng);
    Fx unity(d, rate);
    unity.set(kTimeMs, 250.0f);
    unity.set(kFeedbackPct, 60.0f);
    unity.set(kMixPct, 0.0f);
    unity.activate();
    unity.process(dry.data(), dry.data(), dL.data(), dR.data(), n, 128);
    const float diff = maxDiff(dry, dL);
    check(diff <= 1e-7f, "delay: 0 %% mix is unity (max diff %.3g)", static_cast<double>(diff));

    // A long tail at high feedback must stay bounded and decay away.
    std::vector<float> impulse(rate * 3, 0.0f), tL(rate * 3, 0.0f), tR(rate * 3, 0.0f);
    impulse[0] = 1.0f;
    Fx tail(d, rate);
    tail.set(kTimeMs, 2000.0f);
    tail.set(kFeedbackPct, 95.0f);
    tail.set(kMixPct, 100.0f);
    tail.activate();
    tail.process(impulse.data(), impulse.data(), tL.data(), tR.data(), impulse.size(), 256);
    check(allFinite(tL) && peak(tL, 0, tL.size()) <= 1.0f,
          "delay: 2000 ms / 95 %% feedback tail bounded (peak %.3f)",
          static_cast<double>(peak(tL, 0, tL.size())));
}

void testReverb() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(3);
    enum { kSizePct, kDampPct, kPredelayMs, kMixPct };
    const unsigned long rate = 48000;

    // An impulse into a 100 % wet tank: energy has to build, then decay away.
    const size_t frames = rate * 3;
    std::vector<float> impulse(frames, 0.0f), outL(frames, 0.0f), outR(frames, 0.0f);
    impulse[0] = 1.0f;
    Fx fx(d, rate);
    fx.set(kSizePct, 70.0f);
    fx.set(kDampPct, 30.0f);
    fx.set(kPredelayMs, 0.0f);
    fx.set(kMixPct, 100.0f);
    fx.activate();
    fx.process(impulse.data(), impulse.data(), outL.data(), outR.data(), frames, 128);

    const float early = rms(outL, rate / 20, rate * 3 / 20);         // 50..150 ms
    const float mid = rms(outL, rate / 2, rate * 6 / 10);            // 500..600 ms
    const float late = rms(outL, rate * 24 / 10, rate * 25 / 10);    // 2.4..2.5 s
    check(early > 1e-4f, "reverb: impulse builds a tail (early rms %.5f)",
          static_cast<double>(early));
    check(mid < early && late < mid && late < 0.2f * early,
          "reverb: tail decays (%.5f -> %.5f -> %.5f over 50 ms / 550 ms / 2.45 s)",
          static_cast<double>(early), static_cast<double>(mid),
          static_cast<double>(late));
    check(allFinite(outL) && allFinite(outR), "reverb: tail finite");

    // Left and right run different line lengths, so the tank decorrelates.
    check(maxDiff(outL, outR) > 1e-3f, "reverb: left and right tails differ (%.4f)",
          static_cast<double>(maxDiff(outL, outR)));

    // Pre-delay holds the whole wet signal off for its duration.
    const size_t preFrames = rate / 2;
    std::vector<float> pIn(preFrames, 0.0f), pL(preFrames, 0.0f), pR(preFrames, 0.0f);
    pIn[0] = 1.0f;
    Fx pre(d, rate);
    pre.set(kSizePct, 70.0f);
    pre.set(kDampPct, 30.0f);
    pre.set(kPredelayMs, 50.0f);
    pre.set(kMixPct, 100.0f);
    pre.activate();
    pre.process(pIn.data(), pIn.data(), pL.data(), pR.data(), preFrames, 128);
    const size_t preAt = rate * 50 / 1000;
    check(peak(pL, 0, preAt - rate / 500) < 1e-6f &&
                  peak(pL, preAt, preFrames) > 1e-4f,
          "reverb: 50 ms pre-delay silent before, wet after (%.3g / %.3g)",
          static_cast<double>(peak(pL, 0, preAt - rate / 500)),
          static_cast<double>(peak(pL, preAt, preFrames)));

    // Mix at 0 % is a straight wire.
    const std::vector<float> dry = noiseBuf(8192, 0.5f, 29);
    std::vector<float> dL(dry.size(), 0.0f), dR(dry.size(), 0.0f);
    Fx unity(d, rate);
    unity.set(kSizePct, 80.0f);
    unity.set(kDampPct, 20.0f);
    unity.set(kPredelayMs, 30.0f);
    unity.set(kMixPct, 0.0f);
    unity.activate();
    unity.process(dry.data(), dry.data(), dL.data(), dR.data(), dry.size(), 128);
    check(maxDiff(dry, dL) <= 1e-7f, "reverb: 0 %% mix is unity (max diff %.3g)",
          static_cast<double>(maxDiff(dry, dL)));

    // Longest tail, no damping, fully wet: 1 s of loud noise then silence.
    // Must stay bounded, and 95 % feedback still has to run down to nothing
    // (RT60 is about 5 s at this setting, so 10 s of silence is the honest
    // window to ask that in).
    const size_t loud = rate, quiet = rate * 10;
    std::vector<float> hot = noiseBuf(loud, 0.9f, 31);
    hot.resize(loud + quiet, 0.0f);
    std::vector<float> xL(hot.size(), 0.0f), xR(hot.size(), 0.0f);
    Fx big(d, rate);
    big.set(kSizePct, 100.0f);
    big.set(kDampPct, 0.0f);
    big.set(kPredelayMs, 200.0f);
    big.set(kMixPct, 100.0f);
    big.activate();
    big.process(hot.data(), hot.data(), xL.data(), xR.data(), hot.size(), 256);
    const float hotPeak = peak(xL, 0, xL.size());
    const float hotTail = rms(xL, hot.size() - rate / 2, hot.size());
    check(allFinite(xL) && allFinite(xR) && hotPeak < 4.0f,
          "reverb: size 100 %%, no damping stays bounded (peak %.3f)",
          static_cast<double>(hotPeak));
    const float hotMid = rms(xL, loud + rate, loud + rate + rate / 2);
    check(hotTail < 1e-4f && hotTail < 0.01f * hotMid,
          "reverb: extreme tail decays into silence (%.3g -> %.3g)",
          static_cast<double>(hotMid), static_cast<double>(hotTail));
}

void testChorus() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(4);
    enum { kRateHz, kDepthPct, kMixPct };
    const unsigned long rate = 48000;

    // Half wet, sweeping: the comb notch walks across the tone, so the level
    // has to move. A chorus that isn't modulating gives a flat envelope.
    const size_t frames = rate * 2;
    const std::vector<float> tone = sine(frames, 1000.0f, rate, 0.5f);
    std::vector<float> outL(frames, 0.0f), outR(frames, 0.0f);
    Fx fx(d, rate);
    fx.set(kRateHz, 2.0f);
    fx.set(kDepthPct, 100.0f);
    fx.set(kMixPct, 50.0f);
    fx.activate();
    fx.process(tone.data(), tone.data(), outL.data(), outR.data(), frames, 128);

    const size_t win = rate / 50;  // 20 ms
    float lo = 1e9f, hi = 0.0f;
    for (size_t off = frames / 2; off + win <= frames; off += win) {
        const float w = rms(outL, off, off + win);
        lo = std::fmin(lo, w);
        hi = std::fmax(hi, w);
    }
    check(hi > 1.5f * lo, "chorus: 2 Hz sweep modulates level (%.4f .. %.4f rms)",
          static_cast<double>(lo), static_cast<double>(hi));
    check(allFinite(outL) && allFinite(outR), "chorus: output finite");

    // Depth 0 is a plain 12 ms delay: fully wet, the impulse lands there.
    const size_t n = rate / 10;
    std::vector<float> impulse(n, 0.0f), iL(n, 0.0f), iR(n, 0.0f);
    impulse[0] = 1.0f;
    Fx flat(d, rate);
    flat.set(kRateHz, 1.0f);
    flat.set(kDepthPct, 0.0f);
    flat.set(kMixPct, 100.0f);
    flat.activate();
    flat.process(impulse.data(), impulse.data(), iL.data(), iR.data(), n, 128);
    size_t at = 0;
    float best = 0.0f;
    for (size_t i = 0; i < n; ++i) {
        if (std::fabs(iL[i]) > best) {
            best = std::fabs(iL[i]);
            at = i;
        }
    }
    const size_t want = rate * 12 / 1000;
    check(at + 2 >= want && at <= want + 2 && best > 0.99f,
          "chorus: depth 0 is a flat 12 ms tap (%.2f ms, amp %.4f)",
          1000.0 * static_cast<double>(at) / rate, static_cast<double>(best));

    // The LFO runs a quarter cycle apart per channel, so identical inputs come
    // out decorrelated, which is the whole point of the stereo spread.
    std::vector<float> sL(frames, 0.0f), sR(frames, 0.0f);
    Fx wide(d, rate);
    wide.set(kRateHz, 2.0f);
    wide.set(kDepthPct, 100.0f);
    wide.set(kMixPct, 100.0f);
    wide.activate();
    wide.process(tone.data(), tone.data(), sL.data(), sR.data(), frames, 128);
    check(maxDiff(sL, sR) > 0.05f, "chorus: stereo spread decorrelates L/R (%.3f)",
          static_cast<double>(maxDiff(sL, sR)));

    // Mix at 0 % is a straight wire.
    const std::vector<float> dry = noiseBuf(8192, 0.5f, 37);
    std::vector<float> dL(dry.size(), 0.0f), dR(dry.size(), 0.0f);
    Fx unity(d, rate);
    unity.set(kRateHz, 5.0f);
    unity.set(kDepthPct, 100.0f);
    unity.set(kMixPct, 0.0f);
    unity.activate();
    unity.process(dry.data(), dry.data(), dL.data(), dR.data(), dry.size(), 128);
    check(maxDiff(dry, dL) <= 1e-7f, "chorus: 0 %% mix is unity (max diff %.3g)",
          static_cast<double>(maxDiff(dry, dL)));
}

void testGate() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(5);
    enum { kThreshDb, kAttackMs, kHoldMs, kReleaseMs };
    const unsigned long rate = 48000;

    // 300 ms well over the threshold, then 900 ms well under it.
    const size_t loud = rate * 300 / 1000;
    const size_t quiet = rate * 900 / 1000;
    std::vector<float> in = sine(loud, 1000.0f, rate, 0.5f);
    const std::vector<float> tail = sine(quiet, 1000.0f, rate, 0.002f);
    in.insert(in.end(), tail.begin(), tail.end());
    std::vector<float> outL(in.size(), 0.0f), outR(in.size(), 0.0f);

    Fx fx(d, rate);
    fx.set(kThreshDb, -40.0f);
    fx.set(kAttackMs, 1.0f);
    fx.set(kHoldMs, 10.0f);
    fx.set(kReleaseMs, 50.0f);
    fx.activate();
    fx.process(in.data(), in.data(), outL.data(), outR.data(), in.size(), 64);

    const float openRatio = rms(outL, loud - rate / 10, loud) / rms(in, loud - rate / 10, loud);
    check(openRatio > 0.995f && openRatio < 1.001f,
          "gate: -6 dBFS tone passes at unity (ratio %.4f)",
          static_cast<double>(openRatio));

    const size_t from = in.size() - rate * 3 / 10;
    const float closedDb = 20.0f * std::log10(std::fmax(rms(outL, from, in.size()), 1e-12f) /
                                              rms(in, from, in.size()));
    check(closedDb < -40.0f, "gate: -54 dBFS tone gated %+.1f dB (< -40)",
          static_cast<double>(closedDb));

    // The gain envelope has to glide. If it stepped, the close would put a
    // discontinuity in the output that the input never had.
    check(maxStep(outL, 0, outL.size()) <= 1.2f * maxStep(in, 0, in.size()),
          "gate: no click at open/close (max step %.5f vs input %.5f)",
          static_cast<double>(maxStep(outL, 0, outL.size())),
          static_cast<double>(maxStep(in, 0, in.size())));

    // Fastest ballistics, threshold hard against the top, noise that just
    // reaches it: the gate chatters open and shut and must stay finite, and it
    // must never add gain.
    const std::vector<float> noise = noiseBuf(rate, 1.0f, 41);
    std::vector<float> nL(noise.size(), 0.0f), nR(noise.size(), 0.0f);
    Fx hot(d, rate);
    hot.set(kThreshDb, 0.0f);
    hot.set(kAttackMs, 0.1f);
    hot.set(kHoldMs, 0.0f);
    hot.set(kReleaseMs, 10.0f);
    hot.activate();
    hot.process(noise.data(), noise.data(), nL.data(), nR.data(), noise.size(), 64);
    check(allFinite(nL) && allFinite(nR) &&
                  peak(nL, 0, nL.size()) <= peak(noise, 0, noise.size()),
          "gate: extreme settings finite and never boost (peak %.4f <= %.4f)",
          static_cast<double>(peak(nL, 0, nL.size())),
          static_cast<double>(peak(noise, 0, noise.size())));
}

void testLimiter() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(6);
    enum { kThreshDb, kCeilingDb, kReleaseMs };
    const unsigned long rate = 48000;

    // Threshold and ceiling together: no makeup, just a wall at -6 dBFS.
    const size_t frames = rate / 2;
    const std::vector<float> hotTone = sine(frames, 1000.0f, rate, 0.9f);
    std::vector<float> outL(frames, 0.0f), outR(frames, 0.0f);
    Fx fx(d, rate);
    fx.set(kThreshDb, -6.0f);
    fx.set(kCeilingDb, -6.0f);
    fx.set(kReleaseMs, 50.0f);
    fx.activate();
    fx.process(hotTone.data(), hotTone.data(), outL.data(), outR.data(), frames, 64);
    const float ceiling = std::pow(10.0f, -6.0f / 20.0f);
    const float capped = peak(outL, frames / 2, frames);
    check(capped <= ceiling * 1.0001f && capped > ceiling * 0.99f,
          "limiter: 0.9 tone capped at %.4f (ceiling %.4f)", static_cast<double>(capped),
          static_cast<double>(ceiling));

    // Threshold below the ceiling is makeup: -12 dB threshold into a 0 dB
    // ceiling lifts anything under the threshold by exactly 12 dB.
    const std::vector<float> soft = sine(frames, 1000.0f, rate, 0.05f);
    std::vector<float> mL(frames, 0.0f), mR(frames, 0.0f);
    Fx makeup(d, rate);
    makeup.set(kThreshDb, -12.0f);
    makeup.set(kCeilingDb, 0.0f);
    makeup.set(kReleaseMs, 50.0f);
    makeup.activate();
    makeup.process(soft.data(), soft.data(), mL.data(), mR.data(), frames, 64);
    const float lifted = peak(mL, frames / 2, frames);
    const float wantLift = 0.05f * std::pow(10.0f, 12.0f / 20.0f);
    check(std::fabs(lifted - wantLift) < 0.01f * wantLift,
          "limiter: below threshold is +12 dB makeup (%.4f vs %.4f)",
          static_cast<double>(lifted), static_cast<double>(wantLift));

    // 0 dB threshold, 0 dB ceiling, nothing over full scale: straight wire.
    const std::vector<float> dry = noiseBuf(8192, 0.5f, 43);
    std::vector<float> dL(dry.size(), 0.0f), dR(dry.size(), 0.0f);
    Fx unity(d, rate);
    unity.set(kThreshDb, 0.0f);
    unity.set(kCeilingDb, 0.0f);
    unity.set(kReleaseMs, 50.0f);
    unity.activate();
    unity.process(dry.data(), dry.data(), dL.data(), dR.data(), dry.size(), 128);
    check(maxDiff(dry, dL) <= 1e-7f, "limiter: 0 dB threshold/ceiling is unity (max diff %.3g)",
          static_cast<double>(maxDiff(dry, dL)));

    // Deepest threshold, fastest release, full-scale noise: +24 dB of drive
    // must still come out under 0 dBFS, on every sample.
    const std::vector<float> hot = noiseBuf(rate, 1.0f, 47);
    std::vector<float> hL(hot.size(), 0.0f), hR(hot.size(), 0.0f);
    Fx brick(d, rate);
    brick.set(kThreshDb, -24.0f);
    brick.set(kCeilingDb, 0.0f);
    brick.set(kReleaseMs, 1.0f);
    brick.activate();
    brick.process(hot.data(), hot.data(), hL.data(), hR.data(), hot.size(), 64);
    const float brickPeak = std::fmax(peak(hL, 0, hL.size()), peak(hR, 0, hR.size()));
    check(allFinite(hL) && allFinite(hR) && brickPeak <= 1.0f && brickPeak > 0.9f,
          "limiter: +24 dB of drive still peaks at %.6f (<= 1.0)",
          static_cast<double>(brickPeak));
}

void testFilter() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(7);
    enum { kMode, kCutoffHz, kResonance };
    const unsigned long rate = 48000;
    const float lp = 0.0f, hp = 1.0f;

    const float lpPass = toneGainDb(d, rate, {{kMode, lp}, {kCutoffHz, 1000.0f}}, 200.0f);
    const float lpStop = toneGainDb(d, rate, {{kMode, lp}, {kCutoffHz, 1000.0f}}, 8000.0f);
    check(std::fabs(lpPass) < 1.0f, "filter: LP 1 kHz passes 200 Hz at %+.2f dB", lpPass);
    check(lpStop < -30.0f, "filter: LP 1 kHz stops 8 kHz at %+.2f dB (< -30)", lpStop);

    const float hpPass = toneGainDb(d, rate, {{kMode, hp}, {kCutoffHz, 1000.0f}}, 8000.0f);
    const float hpStop = toneGainDb(d, rate, {{kMode, hp}, {kCutoffHz, 1000.0f}}, 100.0f);
    check(std::fabs(hpPass) < 1.0f, "filter: HP 1 kHz passes 8 kHz at %+.2f dB", hpPass);
    check(hpStop < -30.0f, "filter: HP 1 kHz stops 100 Hz at %+.2f dB (< -30)", hpStop);

    const float flat = toneGainDb(
            d, rate, {{kMode, lp}, {kCutoffHz, 1000.0f}, {kResonance, 0.707f}}, 1000.0f);
    const float peaky = toneGainDb(
            d, rate, {{kMode, lp}, {kCutoffHz, 1000.0f}, {kResonance, 8.0f}}, 1000.0f);
    check(std::fabs(flat + 3.0f) < 1.0f, "filter: Q 0.707 is -3 dB at cutoff (%+.2f dB)",
          flat);
    check(peaky > 12.0f, "filter: Q 8 resonates %+.2f dB at cutoff (> +12)", peaky);

    // Sweep the cutoff across the whole range, at maximum resonance, while
    // full-scale noise runs through. A filter that recomputes coefficients
    // badly blows up here.
    const size_t frames = rate;
    const std::vector<float> noise = noiseBuf(frames, 1.0f, 53);
    std::vector<float> outL(frames, 0.0f), outR(frames, 0.0f);
    Fx fx(d, rate);
    fx.set(kResonance, 16.0f);
    fx.activate();
    const size_t block = 256;
    for (size_t off = 0; off < frames; off += block) {
        const float t = static_cast<float>(off) / static_cast<float>(frames);
        fx.set(kMode, (off / block) % 8 < 4 ? lp : hp);
        fx.set(kCutoffHz, 20.0f * std::pow(1000.0f, t));  // 20 Hz .. 20 kHz
        const size_t n = std::min(block, frames - off);
        fx.process(noise.data() + off, noise.data() + off, outL.data() + off,
                   outR.data() + off, n, n);
    }
    const float sweptPeak = peak(outL, 0, frames);
    check(allFinite(outL) && allFinite(outR) && sweptPeak < 32.0f,
          "filter: 20 Hz..20 kHz sweep at Q 16 stays bounded (peak %.3f)",
          static_cast<double>(sweptPeak));
}

// Every effect snaps its filter and delay state to zero once it stops
// mattering (flush()). testRobustness only proves the output stays finite;
// this proves the state reaches zero rather than idling on denormals, which
// costs hundreds of cycles a sample on some ARM cores.
void testDenormalFlush() {
    const unsigned long rate = 48000;
    const size_t burst = rate / 10;
    for (unsigned long i = 0; i < kPawBuiltinCount; ++i) {
        const LADSPA_Descriptor* d = pawBuiltinDescriptor(i);
        // The library's long tails take a while: 6 s for every 60 dB, and
        // nothing is 400 dB down.
        const bool lingers = !std::strcmp(d->Label, "paw_shimmer") || !std::strcmp(d->Label, "paw_plate");
        const size_t silence = rate * (lingers ? 60 : 12);
        std::vector<float> in = noiseBuf(burst, 0.5f, 59);
        in.resize(burst + silence, 0.0f);
        std::vector<float> outL(in.size(), 0.0f), outR(in.size(), 0.0f);
        Fx fx(d, rate);  // default control values
        fx.activate();
        fx.process(in.data(), in.data(), outL.data(), outR.data(), in.size(), 128);
        const size_t from = in.size() - rate / 100;  // last 10 ms
        check(peak(outL, from, in.size()) == 0.0f && peak(outR, from, in.size()) == 0.0f,
              "%s: state flushes to exact zero after silence", d->Label);
    }
}

// Hosts hand us the same buffer for input and output; the result must not
// change.
void testGraphicEq() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(10);
    const float hz[8] = {100, 200, 400, 800, 1600, 3200, 6400, 12800};
    for (int b = 0; b < 8; ++b) {
        const float on = toneGainDb(d, 48000, {{static_cast<unsigned long>(b), 6.0f}}, hz[b]);
        const float two = toneGainDb(d, 48000, {{static_cast<unsigned long>(b), 6.0f}}, b < 6 ? hz[b + 2] : hz[b - 2]);
        check(std::fabs(on - 6.0f) < 0.3f && std::fabs(two) < 0.9f,
              "EQ8 %s +6: %+.2f dB there, %+.2f dB two bands away", d->PortNames[b], on, two);
    }
    const float flat = toneGainDb(d, 48000, {}, 1000.0f);
    check(flat == 0.0f, "EQ8 flat is a straight wire (%+.4f dB)", flat);
    const float level = toneGainDb(d, 48000, {{8, 1.7f}}, 1000.0f);
    check(std::fabs(level - 1.7f) < 0.01f, "EQ8 level +1.7: %+.3f dB", level);
}

// A buzz of harmonics with a resonance at `boxHz` that is `box` strong.
std::vector<float> voiceLike(float amp, float box, float boxHz) {
    std::vector<float> v(48000 * 2);
    float top = 0;
    for (size_t i = 0; i < v.size(); ++i) {
        const double t = i / 48000.0;
        double x = 0;
        for (int h = 1; h * 140 < 8000; ++h) {
            const double f = h * 140.0;
            const double e = std::exp(-std::pow((f - 650) / 400, 2)) + 0.6 * std::exp(-std::pow((f - 2300) / 600, 2)) + 0.05 +
                             box * std::exp(-std::pow((f - boxHz) / 90, 2));
            x += e * std::sin(2 * 3.14159265358979 * f * t + h * h);
        }
        v[i] = static_cast<float>(x);
        top = std::fmax(top, std::fabs(v[i]));
    }
    for (float& x : v) x *= amp / top;
    return v;
}

void testMudGuard() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(11);
    auto change = [&](const std::vector<float>& in, float hz) {
        std::vector<float> l(in.size()), r(in.size());
        Fx fx(d, 48000);
        fx.set(0, 320.0f);
        fx.set(1, 6.0f);
        fx.activate();
        fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
        double a = 0, b = 0, c = 0, e = 0;
        for (size_t i = in.size() / 2; i < in.size(); ++i) {
            const double w = 2 * 3.14159265358979 * hz * i / 48000;
            a += in[i] * std::cos(w); b += in[i] * std::sin(w);
            c += l[i] * std::cos(w); e += l[i] * std::sin(w);
        }
        return 20 * std::log10(std::hypot(c, e) / std::hypot(a, b));
    };
    const double plain = change(voiceLike(0.3f, 0.0f, 300), 280);
    const double boxy = change(voiceLike(0.3f, 4.0f, 300), 280);
    const double quiet = change(voiceLike(0.01f, 4.0f, 300), 280);
    const double high = change(voiceLike(0.3f, 4.0f, 300), 2240);
    check(plain > -0.7, "mud: an even voice keeps its low mids (%.2f dB)", plain);
    check(boxy < -3.5 && boxy > -6.2, "mud: a boxy one is turned down there (%.2f dB, at most 6)", boxy);
    check(std::fabs(quiet - boxy) < 0.3, "mud: the same for a quiet line (%.2f dB)", quiet);
    check(std::fabs(high) < 0.3, "mud: and nowhere else (%.2f dB at 2.2 kHz)", high);
}

void testInPlace() {
    const size_t frames = 12000;
    std::mt19937 rng(23);
    std::normal_distribution<float> noise(0.0f, 0.4f);
    std::vector<float> inL(frames), inR(frames);
    for (size_t i = 0; i < frames; ++i) {
        inL[i] = noise(rng);
        inR[i] = noise(rng);
    }

    // Non-default settings so every code path is doing something.
    std::vector<std::vector<std::pair<unsigned long, float>>> params = {
            {{0, 9.0f}, {1, -6.0f}, {2, 2500.0f}, {3, 6.0f}},
            {{0, -24.0f}, {1, 6.0f}, {2, 3.0f}, {3, 150.0f}, {4, 6.0f}},
            {{0, 123.0f}, {1, 55.0f}, {2, 40.0f}, {3, 277.0f}, {4, 1500.0f}, {5, 80.0f}},
            {{0, 70.0f}, {1, 35.0f}, {2, 27.0f}, {3, 65.0f}},
            {{0, 1.3f}, {1, 80.0f}, {2, 60.0f}},
            {{0, -30.0f}, {1, 2.0f}, {2, 50.0f}, {3, 120.0f}},
            {{0, -12.0f}, {1, -3.0f}, {2, 60.0f}},
            {{0, 1.0f}, {1, 900.0f}, {2, 4.0f}},
            {{0, 7.0f}},
            {{0, -9.0f}, {1, -1.0f}, {2, 80.0f}},
            {{0, 5.0f}, {1, -4.0f}, {4, 3.0f}, {7, -6.0f}, {8, 1.7f}},
            {{0, 300.0f}, {1, 9.0f}},
            {{0, 2.0f}, {1, 1.0f}, {2, 5.0f}, {4, 443.0f}},
            {{0, 62.0f}, {1, 55.0f}, {2, 1.0f}},
            {{0, 3.0f}, {1, 120.0f}, {2, 80.0f}},
            {{0, 4.0f}, {1, 3261.0f}, {2, -3.0f}},
            {{0, 60.0f}, {1, 70.0f}},
            {{0, 2.0f}, {1, 1.0f}}};
    // The library's: somewhere in the middle of every control, off its default.
    while (params.size() < kPawBuiltinCount) {
        const LADSPA_Descriptor* d = pawBuiltinDescriptor(params.size());
        params.emplace_back();
        for (unsigned long p = 0; p < d->PortCount; ++p) {
            if (!isControlIn(d, p)) continue;
            const LADSPA_PortRangeHint& h = d->PortRangeHints[p];
            const float t = std::uniform_real_distribution<float>(0.3f, 0.7f)(rng), v = h.LowerBound + t * (h.UpperBound - h.LowerBound);
            params.back().push_back({p, LADSPA_IS_HINT_INTEGER(h.HintDescriptor) ? std::round(v) : v});
        }
    }

    for (unsigned long i = 0; i < kPawBuiltinCount; ++i) {
        const LADSPA_Descriptor* d = pawBuiltinDescriptor(i);
        std::vector<float> refL(frames, 0.0f), refR(frames, 0.0f);
        Fx a(d, 48000);
        for (const auto& p : params[i]) a.set(p.first, p.second);
        a.activate();
        a.process(inL.data(), inR.data(), refL.data(), refR.data(), frames, 96);

        std::vector<float> ipL = inL, ipR = inR;
        Fx b(d, 48000);
        for (const auto& p : params[i]) b.set(p.first, p.second);
        b.activate();
        b.process(ipL.data(), ipR.data(), ipL.data(), ipR.data(), frames, 96);

        const float diff = std::fmax(maxDiff(refL, ipL), maxDiff(refR, ipR));
        check(diff == 0.0f, "%s: in-place matches out-of-place (max diff %.3g)", d->Label,
              static_cast<double>(diff));
    }
}

// The compressor against its own settings: level, ratio and timing.
void testCompressorIsExact() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(1);
    const float rate = 48000.0f;
    float worst = 0.0f;
    for (const float ratio : {2.0f, 4.0f, 8.0f, 16.0f})
        for (const float level : {-36.0f, -24.0f, -12.0f, -3.0f}) {
            const auto in = sine(96000, 1000.0f, rate, std::pow(10.0f, level / 20.0f));
            std::vector<float> l(in.size()), r(in.size());
            Fx fx(d, 48000);
            fx.set(0, -30.0f); fx.set(1, ratio); fx.set(2, 5.0f); fx.set(3, 200.0f); fx.set(4, 0.0f);
            fx.activate();
            fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
            const float got = 20.0f * std::log10(rms(l, 72000, 96000) * std::sqrt(2.0f));
            const float want = level <= -30.0f ? level : -30.0f + (level + 30.0f) / ratio;
            worst = std::fmax(worst, std::fabs(got - want));
        }
    check(worst < 0.5f, "comp: 2:1 to 16:1 land within %.2f dB of the textbook curve", worst);
    for (const float attack : {6.0f, 30.0f}) {
        auto in = sine(144000, 2000.0f, rate, 1.0f);
        for (size_t i = 0; i < in.size(); ++i) in[i] *= i < 48000 ? 0.01f : 0.3162f;
        std::vector<float> l(in.size()), r(in.size());
        Fx fx(d, 48000);
        fx.set(0, -30.0f); fx.set(1, 8.0f); fx.set(2, attack); fx.set(3, 250.0f); fx.set(4, 0.0f);
        fx.activate();
        fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
        auto held = [&](size_t at) { return 20.0f * std::log10(peak(l, at, at + 24) / peak(in, at, at + 24)); };
        const float whole = held(140000);
        size_t at = 48000;
        while (at < 140000 && held(at) > 0.63f * whole) at += 12;
        const float ms = static_cast<float>(at - 48000) / 48.0f;
        check(std::fabs(ms - attack) < 0.25f * attack, "comp: a %.0f ms attack takes %.1f ms", attack, ms);
    }
}

// The echo's cuts and its spread.
void testDelayColour() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(2);
    auto run = [&](const std::vector<float>& in, float low, float high, float spread, std::vector<float>* right) {
        std::vector<float> l(in.size()), r(in.size());
        Fx fx(d, 48000);
        fx.set(0, 145.0f); fx.set(1, 45.0f); fx.set(2, 100.0f);
        fx.set(3, low); fx.set(4, high); fx.set(5, spread);
        fx.activate();
        fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
        if (right) *right = r;
        return l;
    };
    auto through = [&](float hz, float low, float high) {
        const auto in = sine(96000, hz, 48000, 0.3f);
        return 20.0f * std::log10(rms(run(in, low, high, 0, nullptr), 48000, 96000) / rms(run(in, 20, 20000, 0, nullptr), 48000, 96000));
    };
    check(std::fabs(through(277, 277, 20000) + 3) < 0.3f && std::fabs(through(1500, 20, 1500) + 3) < 0.3f,
          "delay: the cuts are 3 dB down where they stand (%.2f and %.2f dB)", through(277, 277, 20000), through(1500, 20, 1500));
    check(through(69, 277, 20000) < -22 && through(6000, 20, 1500) < -22 && std::fabs(through(640, 277, 1500)) < 0.6f,
          "delay: and 12 dB an octave from there (%.1f, %.1f and %.2f dB between)",
          through(69, 277, 20000), through(6000, 20, 1500), through(640, 277, 1500));
    const auto in = noiseBuf(96000, 0.2f, 5);
    std::vector<float> r;
    const auto plain = run(in, 20, 20000, 0, nullptr);
    const auto l = run(in, 20, 20000, 80, &r);
    const float a = rms(l, 24000, 96000), b = rms(r, 24000, 96000), c = rms(plain, 24000, 96000);
    check(std::fabs(20 * std::log10(a / b)) < 0.5f && std::fabs(20 * std::log10(a / c)) < 0.5f,
          "delay: spread leans to no side (%+.2f dB) and is as loud (%+.2f dB)", 20 * std::log10(a / b), 20 * std::log10(a / c));
    float worst = 0;
    const float even = 1.0f / std::sqrt(1.64f);
    for (size_t i = 0; i < l.size(); ++i) worst = std::fmax(worst, std::fabs(0.5f * (l[i] + r[i]) - even * plain[i]));
    check(worst < 1e-5f, "delay: in mono the spread is gone (%.1e)", worst);
}

// Left, right, left, each a feedback quieter, and as far out as Spread says.
void testBounce() {
    std::vector<float> in(48000, 0.0f), l(in.size()), r(in.size());
    in[0] = 1.0f;
    auto run = [&](float spread) {
        Fx fx(pawBuiltinDescriptor(2), 48000);
        fx.set(0, 100.0f); fx.set(1, 50.0f); fx.set(2, 100.0f); fx.set(5, spread); fx.set(6, 1.0f);
        fx.activate();
        fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
    };
    auto at = [](const std::vector<float>& v, int n) { return peak(v, 4800 * n - 48, 4800 * n + 48); };
    run(100.0f);
    const float one = at(l, 1);
    check(one > 1.3f && at(r, 1) == 0.0f && at(l, 2) == 0.0f && std::fabs(at(r, 2) / one - 0.5f) < 0.01f &&
          std::fabs(at(l, 3) / one - 0.25f) < 0.01f && at(r, 3) == 0.0f,
          "delay: bounces left %.2f, right %.2f, left %.2f", at(l, 1), at(r, 2), at(l, 3));
    run(0.0f);
    check(std::fabs(at(l, 1) - at(r, 1)) < 1e-6f && std::fabs(at(l, 1) - 1.0f) < 0.01f, "delay: with no spread it stays in the middle");
}

void testPhaserAndDoubler() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(17);
    check(pawFollowsSong(d), "phaser: follows the song");
    // Where its deepest notch is, in white noise around `at` frames.
    const auto noise = noiseBuf(48000 * 5, 0.2f, 11);
    std::vector<float> l(noise.size()), r(noise.size());
    Fx fx(d, 48000);
    fx.set(0, 0.25f); fx.set(1, 0.0f);
    fx.activate();
    fx.process(noise.data(), noise.data(), l.data(), r.data(), noise.size(), 192);
    auto notch = [&](size_t at) {
        double least = 1e9, where = 0;
        for (double hz = 80; hz < 4000; hz *= 1.06) {
            double a = 0, b = 0;
            for (int k = -4; k <= 4; ++k) {  // nine bins around it
                double c = 0, q = 0, ci = 0, qi = 0;
                for (size_t i = at; i < at + 9600; ++i) {
                    const double w = 2 * 3.14159265358979 * (hz + 5 * k) * i / 48000;
                    c += l[i] * std::cos(w); q += l[i] * std::sin(w); ci += noise[i] * std::cos(w); qi += noise[i] * std::sin(w);
                }
                a += c * c + q * q; b += ci * ci + qi * qi;
            }
            if (a / b < least) { least = a / b; where = hz; }
        }
        return std::pair<double, double>(where, 10 * std::log10(least));
    };
    const auto low = notch(0), high = notch(96000 - 4800);
    // Four allpasses with their corner at f cancel the voice at 0.414 f and
    // 2.414 f: 603 Hz at the bottom of the sweep, 1160 Hz at the top.
    check(std::fabs(low.first / 603 - 1) < 0.08 && std::fabs(high.first / 1160 - 1) < 0.08 && low.second < -9 && high.second < -9,
          "phaser: notches at %.0f Hz (%.0f dB), and at %.0f Hz (%.0f dB) two seconds on", low.first, low.second, high.first, high.second);
    check(peak(l, 0, l.size()) < 1.5f, "phaser: stays bounded (%.2f)", peak(l, 0, l.size()));

    const LADSPA_Descriptor* two = pawBuiltinDescriptor(16);
    std::vector<float> tick(48000, 0.0f), tl(48000), tr(48000);
    tick[0] = 1.0f;
    auto run = [&](float depth, float spread) {
        Fx f(two, 48000);
        f.set(0, depth); f.set(1, spread);
        f.activate();
        f.process(tick.data(), tick.data(), tl.data(), tr.data(), tick.size(), 192);
    };
    run(0, 100);
    check(tl[0] == 1.0f && tr[0] == 1.0f && std::fabs(tl[816] - 0.6f) < 0.01f && std::fabs(tr[1248] - 0.6f) < 0.01f &&
          tr[816] == 0.0f && tl[1248] == 0.0f, "doubler: the voice in the middle, a copy at 17 ms left (%.2f) and 26 ms right (%.2f)", tl[816], tr[1248]);
    run(0, 0);
    check(std::fabs(tl[816] - tr[816]) < 1e-6f && std::fabs(tl[816] - 0.424f) < 0.01f, "doubler: with no spread the copies stand in the middle too");
    // How far a copy strays: zero crossings of a held 1 kHz against the input.
    const auto held = sine(48000 * 10, 1000.0f, 48000, 0.3f);
    std::vector<float> hl(held.size()), hr(held.size());
    Fx f(two, 48000);
    f.set(0, 100.0f); f.set(1, 100.0f);
    f.activate();
    f.process(held.data(), held.data(), hl.data(), hr.data(), held.size(), 192);
    double most = 0;
    for (size_t i = 4800; i + 4800 < held.size(); i += 2400) {
        auto angle = [&](size_t at) {
            double c = 0, q = 0;
            for (size_t k = at; k < at + 480; ++k) { const double w = 2 * 3.14159265358979 * k / 48; const double v = hl[k] - held[k]; c += v * std::cos(w); q += v * std::sin(w); }
            return std::atan2(c, q);
        };
        const double turned = std::remainder(angle(i + 960) - angle(i), 2 * 3.14159265358979) / (2 * 3.14159265358979);
        most = std::fmax(most, std::fabs(1200 * std::log2(1 + turned / 20)));  // cycles over the 20 of 960 frames
    }
    check(most > 6 && most < 16, "doubler: at full Depth a copy strays %.0f cents at most", most);
}

void testDrive() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(15);
    auto run = [&](const std::vector<float>& in, float drive, float tone) {
        std::vector<float> l(in.size()), r(in.size());
        Fx fx(d, 48000);
        fx.set(0, drive); fx.set(1, tone); fx.set(2, 0.0f);
        fx.activate();
        fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
        return l;
    };
    auto part = [](const std::vector<float>& v, double hz) {
        double c = 0, q = 0;
        for (size_t i = 48000; i < 96000; ++i) { const double w = 2 * 3.14159265358979 * hz * i / 48000; c += v[i] * std::cos(w); q += v[i] * std::sin(w); }
        return std::hypot(c, q) / 24000;
    };
    auto dirt = [&](float drive) {
        const auto o = run(sine(96000, 220.0f, 48000, 0.25f), drive, 20000.0f);
        double sum = 0;
        for (int h = 2; h < 40; ++h) sum += std::pow(part(o, 220.0 * h), 2);
        return 100 * std::sqrt(sum) / part(o, 220);
    };
    const double none = dirt(0), some = dirt(1.8f), lots = dirt(5), all = dirt(10);
    check(none < 3 && some > 4 && lots > some && all > 30, "drive: 0 is %.1f%% harmonics, 1.8 %.0f%%, 5 %.0f%%, 10 %.0f%%", none, some, lots, all);
    float loudest = -99, softest = 99;
    for (const float drive : {0.0f, 2.0f, 5.0f, 10.0f}) {
        const float db = 20 * std::log10(rms(run(sine(96000, 220.0f, 48000, 0.25f), drive, 20000.0f), 48000, 96000) / rms(sine(96000, 220.0f, 48000, 0.25f), 48000, 96000));
        loudest = std::fmax(loudest, db); softest = std::fmin(softest, db);
    }
    check(softest > -1.5f && loudest < 4.0f, "drive: from 0 to 10 the level stays within %+.1f and %+.1f dB", softest, loudest);
    // 4999 Hz, loud: what folds back must stay far under the tone.
    auto folded = [&](float drive) {
        const auto high = run(sine(96000, 4999.0f, 48000, 0.25f), drive, 20000.0f);
        double most = 0;
        for (int h = 5; h < 30; ++h) {
            const double f = std::fabs(std::remainder(4999.0 * h, 48000.0));
            if (f < 15000 && std::fabs(std::remainder(f, 4999.0)) > 1) most = std::fmax(most, part(high, f));
        }
        return 20 * std::log10(most / part(high, 4999));
    };
    const double usual = folded(1.8f), hard = folded(6.0f);
    check(usual < -45 && hard < -25, "drive: false tones under a loud 5 kHz: %.0f dB at 1.8, %.0f dB at 6", usual, hard);
    double dc = 0;
    const auto o = run(sine(96000, 220.0f, 48000, 0.25f), 5.0f, 20000.0f);
    for (size_t i = 48000; i < 96000; ++i) dc += o[i];
    check(std::fabs(dc / 48000) < 1e-3, "drive: leaves no offset (%.1e)", dc / 48000);
    const auto dull = run(noiseBuf(96000, 0.1f, 3), 2.0f, 1000.0f), bright = run(noiseBuf(96000, 0.1f, 3), 2.0f, 20000.0f);
    check(20 * std::log10(rms(dull, 48000, 96000) / rms(bright, 48000, 96000)) < -6, "drive: Tone takes the top off");
}

void testTremolo() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(14);
    check(pawFollowsSong(d) && !pawFollowsSong(pawBuiltinDescriptor(2)), "tremolo: the one that follows the song");
    const std::vector<float> flat(48000 * 8, 0.5f);
    std::vector<float> l(flat.size()), r(flat.size());
    Fx fx(d, 48000);
    fx.set(0, 0.25f); fx.set(1, 180.0f); fx.set(2, 89.0f);
    fx.activate();
    fx.process(flat.data(), flat.data(), l.data(), r.data(), flat.size(), 192);
    // A quarter wave in, the voice is all the way left; at three, right.
    check(std::fabs(l[48000] / 0.5f - 1.0f) < 0.01f && std::fabs(r[48000] / 0.5f - 0.11f) < 0.01f &&
          std::fabs(r[144000] / 0.5f - 1.0f) < 0.01f && std::fabs(l[144000] / 0.5f - 0.11f) < 0.01f,
          "tremolo: at 0.25 Hz it is left at 1 s (%.2f/%.2f) and right at 3 s (%.2f/%.2f)",
          l[48000] / 0.5f, r[48000] / 0.5f, l[144000] / 0.5f, r[144000] / 0.5f);
    float least = 9, most = 0, jump = 0;
    for (size_t i = 0; i < l.size(); ++i) {
        const float p = l[i] * l[i] + r[i] * r[i];
        least = std::fmin(least, p); most = std::fmax(most, p);
        if (i) jump = std::fmax(jump, std::fabs(l[i] - l[i - 1]));
    }
    check(10 * std::log10(most / least) < 0.1f, "tremolo: as loud in the middle as at the sides (%.3f dB)", 10 * std::log10(most / least));
    check(jump < 1e-3f, "tremolo: no steps (%.1e)", jump);

    // Started anywhere in the song, it is where the export has it.
    auto from = [&](int64_t frame, unsigned long block) {
        LADSPA_Handle h = d->instantiate(d, 48000);
        LADSPA_Data hz = 0.25f, apart = 180, depth = 89;
        std::vector<float> a(48000), b(48000);
        d->connect_port(h, 0, &hz); d->connect_port(h, 1, &apart); d->connect_port(h, 2, &depth);
        d->activate(h);
        for (size_t at = 0; at < a.size(); at += block) {
            const unsigned long n = std::min<unsigned long>(block, a.size() - at);
            d->connect_port(h, 3, const_cast<float*>(flat.data()) + at); d->connect_port(h, 4, const_cast<float*>(flat.data()) + at);
            d->connect_port(h, 5, a.data() + at); d->connect_port(h, 6, b.data() + at);
            pawSongPosition(d, h, frame + static_cast<int64_t>(at));
            d->run(h, n);
        }
        d->cleanup(h);
        return a;
    };
    const auto there = from(48000 * 5 + 1234, 192), again = from(48000 * 5 + 1234, 1024);
    float off = 0;
    for (size_t i = 0; i < there.size(); ++i)
        off = std::fmax(off, std::fmax(std::fabs(there[i] - again[i]), std::fabs(there[i] - l[48000 * 5 + 1234 + i])));
    check(off < 0.002f, "tremolo: played from 0:05 it is where the whole song has it (%.4f apart)", off);

    const auto any = noiseBuf(48000, 0.4f, 7);
    std::vector<float> w(any.size()), w2(any.size());
    Fx none(d, 48000);
    none.set(0, 5.0f); none.set(1, 0.0f); none.set(2, 0.0f);
    none.activate();
    none.process(any.data(), any.data(), w.data(), w2.data(), any.size(), 192);
    check(maxDiff(any, w) == 0.0f, "tremolo: no depth is a straight wire");
}

// The opto against what is known of the classic: the curve, 10 ms to take
// hold, half of it let go in some 60 ms and the rest in 0.5 to 5 s.
void testOpto() {
    const LADSPA_Descriptor* d = pawBuiltinDescriptor(13);
    const float rate = 48000.0f;
    enum { kGain, kSqueeze, kMode };
    auto run = [&](const std::vector<float>& in, float gain, float squeeze, float mode) {
        std::vector<float> l(in.size()), r(in.size());
        Fx fx(d, 48000);
        fx.set(kGain, gain); fx.set(kSqueeze, squeeze); fx.set(kMode, mode);
        fx.activate();
        fx.process(in.data(), in.data(), l.data(), r.data(), in.size(), 192);
        return l;
    };
    const std::vector<float> any = noiseBuf(48000, 0.4f, 7);
    check(maxDiff(any, run(any, 50.0f, 0.0f, 0.0f)) == 0.0f, "opto: Gain 50 and Squeeze 0 are a straight wire");
    check(maxDiff(any, run(any, 50.0f, 0.0f, 1.0f)) == 0.0f, "opto: in Limit too");
    const float up = rms(run(any, 56.0f, 0.0f, 0.0f), 24000, 48000) / rms(any, 24000, 48000);
    check(std::fabs(20.0f * std::log10(up) - 2.4f) < 0.01f, "opto: Gain 56 is %+.2f dB", 20.0f * std::log10(up));

    // Squeeze 40 puts the threshold at -20 dB.
    float worst = 0.0f;
    for (const float mode : {0.0f, 1.0f})
        for (const float level : {-40.0f, -30.0f, -20.0f, -10.0f, -3.0f}) {
            const auto in = sine(240000, 1000.0f, rate, std::pow(10.0f, level / 20.0f));
            const float got = 20.0f * std::log10(rms(run(in, 50.0f, 40.0f, mode), 216000, 240000) * std::sqrt(2.0f));
            const float over = level + 20.0f, slope = mode > 0.5f ? 0.99f : 2.0f / 3.0f;
            const float want = level - slope * (over <= -5.0f ? 0.0f : over >= 5.0f ? over : (over + 5.0f) * (over + 5.0f) / 20.0f);
            worst = std::fmax(worst, std::fabs(got - want));
        }
    check(worst < 0.4f, "opto: 3:1 and limit land within %.2f dB of the curve", worst);

    // Quiet, loud for `loudMs`, quiet again; the gain read off the quiet tone.
    auto letGo = [&](int loudMs, float* attackMs) {
        const size_t on = 48000, off = on + 48 * loudMs;
        auto in = sine(off + 48000 * 8, 2000.0f, rate, 1.0f);
        for (size_t i = 0; i < in.size(); ++i) in[i] *= i >= on && i < off ? 0.5f : 0.003f;
        const auto l = run(in, 50.0f, 60.0f, 0.0f);
        auto held = [&](size_t at) { return -20.0f * std::log10(peak(l, at, at + 24) / peak(in, at, at + 24)); };
        const float whole = held(off - 48);
        size_t at = on;
        while (at < off && held(at) < 0.63f * whole) at += 12;
        *attackMs = static_cast<float>(at - on) / 48.0f;
        size_t halfAt = off + 48, rest = off + 48;
        while (held(halfAt) > 0.5f * whole) halfAt += 24;
        while (rest < l.size() - 24 && held(rest) > 0.05f * whole) rest += 48;
        return std::array<float, 3>{whole, static_cast<float>(halfAt - off) / 48.0f, static_cast<float>(rest - off) / 48000.0f};
    };
    float a1, a2;
    const auto brief = letGo(150, &a1), lasting = letGo(6000, &a2);
    check(std::fabs(a2 - 10.0f) < 2.5f, "opto: takes hold in %.1f ms", a2);
    check(brief[1] > 35.0f && brief[1] < 110.0f && lasting[1] > 35.0f && lasting[1] < 130.0f,
          "opto: half let go in %.0f ms after a word, %.0f ms after a held note", brief[1], lasting[1]);
    check(brief[2] > 0.35f && brief[2] < 1.5f && lasting[2] > 2.0f && lasting[2] < 5.5f,
          "opto: the rest in %.1f s after a word, %.1f s after a held note (%.1f and %.1f dB held)",
          brief[2], lasting[2], brief[0], lasting[0]);

    // Held on a low note it must not chew the wave: harmonics stay down.
    const auto low = run(sine(240000, 100.0f, rate, 0.5f), 50.0f, 50.0f, 0.0f);
    auto part = [&](double hz) {
        double c = 0, q = 0;
        for (size_t i = 192000; i < 240000; ++i) { const double w = 2 * 3.14159265358979 * hz * i / 48000; c += low[i] * std::cos(w); q += low[i] * std::sin(w); }
        return std::hypot(c, q);
    };
    const double thd = 100 * std::hypot(part(200), part(300), part(500)) / part(100);
    check(thd < 1.5, "opto: %.2f%% harmonics on a held 100 Hz", thd);
}

}  // namespace

int main() {
    testDelayColour();
    testBounce();
    testPhaserAndDoubler();
    testDrive();
    testTremolo();
    testOpto();
    testCompressorIsExact();
    printPortTable();
    testDescriptors();
    testRobustness();
    testEq();
    testCompressor();
    testDelay();
    testReverb();
    testChorus();
    testGate();
    testLimiter();
    testFilter();
    testGraphicEq();
    testMudGuard();
    testDenormalFlush();
    testInPlace();

    if (gFailures) {
        printf("\n== %d FAILURE(S) ==\n", gFailures);
        return 1;
    }
    printf("\n== ALL PASS ==\n");
    return 0;
}
