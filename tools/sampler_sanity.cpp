// Host-side checks for the sampler: slice loading and the voice pool. Build
// and run:
//
//   g++ -O2 -std=c++17 -Wall -Wextra -Iapp/src/main/cpp tools/sampler_sanity.cpp
//       app/src/main/cpp/{WavFile,Sampler}.cpp -o /tmp/sampler_sanity
//       && /tmp/sampler_sanity   (one line)
//
// Exits nonzero on any failure. Temp files land in /tmp.

#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>

#include "Sampler.h"
#include "WavFile.h"

static int gFailures = 0;

#define CHECK(cond)                                                    \
    do {                                                               \
        if (!(cond)) {                                                 \
            std::fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); \
            ++gFailures;                                               \
        }                                                              \
    } while (0)

static bool near(float a, float b) { return std::fabs(a - b) < 1e-4f; }

// A mono 16-bit take whose frame i holds the value i / 32768.
static std::string writeRampTake(int frames) {
    const std::string path = "/tmp/paw_sampler_ramp.wav";
    WavWriter w;
    w.open(path, 48000, WavWriter::Format::I16, 1);
    std::vector<int16_t> pcm(frames);
    for (int i = 0; i < frames; ++i) pcm[i] = static_cast<int16_t>(i);
    w.writeSamples(reinterpret_cast<const uint8_t*>(pcm.data()), pcm.size() * 2);
    w.finalize();
    return path;
}

// One sample of constant value v, frames long, on trackId.
static Sample constant(int trackId, float v, int frames) {
    Sample s;
    s.trackId = trackId;
    s.own(std::vector<float>(static_cast<size_t>(frames) * 2, v));
    return s;
}

static void testSliceLoad() {
    const std::string path = writeRampTake(1000);
    Sample s;
    std::string err;
    CHECK(loadSampleSlice(path, 100, 50, s, err));
    CHECK(s.frames == 50);
    CHECK(near((*s.audio)[0], 100 / 32768.0f));  // mono lands on both sides
    CHECK(near((*s.audio)[1], 100 / 32768.0f));
    CHECK(near((*s.audio)[98], 149 / 32768.0f));

    // A slice running past the end is cut at the end of the take.
    Sample tail;
    CHECK(loadSampleSlice(path, 990, 50, tail, err));
    CHECK(tail.frames == 10);

    Sample none;
    CHECK(!loadSampleSlice(path, 2000, 50, none, err));
    CHECK(!loadSampleSlice("/tmp/paw_no_such_take.wav", 0, 50, none, err));
}

static void testPlayAndRoute() {
    SampleBank bank;
    bank.samples.push_back(constant(7, 0.5f, 100));
    bank.samples.push_back(constant(9, 0.25f, 100));
    VoicePool pool;
    pool.adopt(&bank);
    pool.start(0, 1.0f);
    pool.start(1, 0.5f);
    pool.start(5, 1.0f);  // out of range: ignored
    CHECK(pool.sounding() == 2);

    std::vector<float> t7(128, 0.0f), t9(128, 0.0f);
    auto bufferFor = [&](int id) -> float* {
        return id == 7 ? t7.data() : id == 9 ? t9.data() : nullptr;
    };
    pool.render(64, bufferFor);
    CHECK(near(t7[0], 0.5f) && near(t7[127], 0.5f));
    CHECK(near(t9[0], 0.125f));  // velocity scales

    // 36 frames left of 100; the rest of the buffer stays untouched.
    std::fill(t7.begin(), t7.end(), 0.0f);
    std::fill(t9.begin(), t9.end(), 0.0f);
    pool.render(64, bufferFor);
    CHECK(near(t7[2 * 35], 0.5f));
    CHECK(near(t7[2 * 36], 0.0f));
    CHECK(pool.sounding() == 0);
}

static void testRetriggerOverlaps() {
    SampleBank bank;
    bank.samples.push_back(constant(1, 0.1f, 1000));
    VoicePool pool;
    pool.adopt(&bank);
    pool.start(0, 1.0f);
    pool.start(0, 1.0f);  // a second hit rings on top of the first
    std::vector<float> buf(64, 0.0f);
    pool.render(32, [&](int) { return buf.data(); });
    CHECK(near(buf[0], 0.2f));
}

static void testStealFades() {
    SampleBank bank;
    bank.samples.push_back(constant(1, 1.0f, 10000));
    VoicePool pool;
    pool.adopt(&bank);
    for (int i = 0; i < VoicePool::kMaxSounding; ++i) pool.start(0, 1.0f);
    CHECK(pool.sounding() == VoicePool::kMaxSounding);
    pool.start(0, 1.0f);  // the oldest starts fading; the new one sounds
    CHECK(pool.sounding() == VoicePool::kMaxSounding);

    // First frame: 32 full voices plus the fading one at gain 1. Last frame of
    // the fade: 32 plus 1/96. After it, exactly 32.
    std::vector<float> buf(2 * 200, 0.0f);
    pool.render(200, [&](int) { return buf.data(); });
    CHECK(near(buf[0], 33.0f));
    CHECK(near(buf[2 * 95], 32.0f + 1.0f / VoicePool::kStealFrames));
    CHECK(near(buf[2 * 96], 32.0f));

    // Hammering past every spare slot never crashes and never exceeds the cap.
    for (int i = 0; i < 500; ++i) pool.start(0, 1.0f);
    CHECK(pool.sounding() <= VoicePool::kMaxSounding);
}

static void testNewBankSilencesOld() {
    SampleBank a, b;
    a.samples.push_back(constant(1, 1.0f, 1000));
    b.samples.push_back(constant(1, 1.0f, 1000));
    VoicePool pool;
    pool.adopt(&a);
    pool.start(0, 1.0f);
    pool.adopt(&a);  // same bank: voices keep going
    CHECK(pool.sounding() == 1);
    pool.adopt(&b);
    CHECK(pool.sounding() == 0);
    pool.adopt(nullptr);
    pool.start(0, 1.0f);  // no bank: ignored
    CHECK(pool.sounding() == 0);
}

static void testDelayedStartsAndHitLists() {
    SampleBank bank;
    bank.samples.push_back(constant(1, 1.0f, 10));
    VoicePool pool;
    pool.adopt(&bank);

    // A hit 70 frames into a 64 frame render sounds 6 frames into the next.
    HitList list;
    list.hits = {{70, 0, 1.0f}, {200, 0, 1.0f}};
    pool.startHits(list, 0, 128, 0);  // only the first is in range
    CHECK(pool.sounding() == 1);
    std::vector<float> buf(2 * 64, 0.0f);
    pool.render(64, [&](int) { return buf.data(); });
    CHECK(near(buf[2 * 63], 0.0f));
    std::fill(buf.begin(), buf.end(), 0.0f);
    pool.render(64, [&](int) { return buf.data(); });
    CHECK(near(buf[2 * 5], 0.0f));
    CHECK(near(buf[2 * 6], 1.0f) && near(buf[2 * 15], 1.0f));
    CHECK(near(buf[2 * 16], 0.0f));

    // burstOffset shifts every start: a window starting at frame 190 placed
    // 20 frames into the burst puts the hit at 200 on burst frame 30.
    std::fill(buf.begin(), buf.end(), 0.0f);
    pool.startHits(list, 190, 20, 20);
    pool.render(64, [&](int) { return buf.data(); });
    CHECK(near(buf[2 * 29], 0.0f) && near(buf[2 * 30], 1.0f));
}

// ------------------------------------------------ how a pad is played --

static Sample tone(int trackId, double hz, int frames, float level = 0.5f) {
    std::vector<float> x(static_cast<size_t>(frames) * 2);
    for (int i = 0; i < frames; ++i) x[2 * i] = x[2 * i + 1] = level * static_cast<float>(std::sin(2 * M_PI * hz * i / 48000));
    Sample s;
    s.trackId = trackId;
    s.own(std::move(x));
    return s;
}

// The left side of what one pool plays, in bursts of the given size.
static std::vector<float> play(VoicePool& pool, int frames, int burst = 192) {
    std::vector<float> out(static_cast<size_t>(frames) * 2, 0.0f);
    for (int at = 0; at < frames; at += burst)
        pool.render(std::min(burst, frames - at), [&](int) { return out.data() + 2 * at; });
    std::vector<float> l(frames);
    for (int i = 0; i < frames; ++i) l[i] = out[2 * i];
    return l;
}

// The part of x that is a sine of hz, and what is left without it, in dB of x.
static void fit(const std::vector<float>& x, int from, int to, double hz, double& level, double& rest) {
    double sc = 0, ss = 0, cc = 0, xs = 0, xc = 0, e = 0;
    for (int i = from; i < to; ++i) {
        const double a = 2 * M_PI * hz * i / 48000, s = std::sin(a), c = std::cos(a);
        ss += s * s; cc += c * c; sc += s * c; xs += x[i] * s; xc += x[i] * c; e += double(x[i]) * x[i];
    }
    const double d = ss * cc - sc * sc, a = (xs * cc - xc * sc) / d, b = (xc * ss - xs * sc) / d;
    double r = 0;
    for (int i = from; i < to; ++i) {
        const double t = 2 * M_PI * hz * i / 48000, v = x[i] - a * std::sin(t) - b * std::cos(t);
        r += v * v;
    }
    level = std::hypot(a, b);
    rest = 10 * std::log10(r / e + 1e-20);
}

static void testPitch() {
    for (double semis : {-24.0, -12.0, -5.0, -0.3, 0.3, 3.0, 7.0, 12.0, 24.0}) {
        const double rate = std::pow(2.0, semis / 12);
        SampleBank bank;
        bank.samples.push_back(tone(1, 1000, 48000));
        bank.samples[0].shape.rate = rate;
        VoicePool pool;
        pool.adopt(&bank);
        pool.start(0, 1.0f);
        const auto x = play(pool, 60000);
        double level, rest;
        fit(x, 2000, 9000, 1000 * rate, level, rest);
        CHECK(std::fabs(level - 0.5) < 0.005);
        CHECK(rest < -75);
        if (!(rest < -75)) std::fprintf(stderr, "  %+.1f semitones: %.1f dB beside the tone\n", semis, rest);
        // It lasts as long as it says.
        int last = 0;
        for (int i = 0; i < 60000; ++i) if (std::fabs(x[i]) > 1e-3f) last = i;
        const auto lasts = std::min<int64_t>(60000, bank.samples[0].lasts());
        CHECK(std::llabs(last - lasts) < 30);
    }
    // Two octaves up, a tone of 9 kHz has no place left and must not come
    // back as another one.
    SampleBank bank;
    bank.samples.push_back(tone(1, 9000, 48000));
    bank.samples[0].shape.rate = 4;
    VoicePool pool;
    pool.adopt(&bank);
    pool.start(0, 1.0f);
    float most = 0;
    const auto x = play(pool, 11000);
    for (int i = 200; i < 11000; ++i) most = std::max(most, std::fabs(x[i]));
    CHECK(most < 0.5f * 0.001f);
    if (most >= 0.5f * 0.001f) std::fprintf(stderr, "  folded back at %.5f\n", most);
}

static void testTrimReverseAndFades() {
    const std::string path = writeRampTake(10000);
    std::string err;
    Sample s;
    CHECK(loadSampleSlice(path, 0, 10000, s, err));
    s.trackId = 1;
    s.shape.from = 2000;
    s.shape.to = 6000;
    SampleBank bank;
    bank.samples = {s, s, s};
    bank.samples[1].shape.reverse = true;
    bank.samples[2].shape.fadeIn = 1000;
    bank.samples[2].shape.fadeOut = 2000;
    CHECK(bank.samples[0].lasts() == 4000);
    VoicePool pool;
    pool.adopt(&bank);
    pool.start(0, 1.0f);
    auto x = play(pool, 5000);
    CHECK(near(x[0], 0.0f));  // begins softly, being cut out of the middle
    CHECK(near(x[100], 2100 / 32768.0f) && near(x[3000], 5000 / 32768.0f));
    CHECK(std::fabs(x[3999]) < 0.001f && x[4000] == 0.0f);
    pool.start(1, 1.0f);
    x = play(pool, 5000);
    CHECK(near(x[100], (5999 - 100) / 32768.0f) && near(x[3000], (5999 - 3000) / 32768.0f) && x[4000] == 0.0f);
    pool.start(2, 1.0f);
    x = play(pool, 5000);
    CHECK(near(x[500], 0.5f * 2500 / 32768.0f));
    CHECK(near(x[1500], 3500 / 32768.0f));
    CHECK(near(x[3000], 0.25f * 5000 / 32768.0f));  // half way through the end, a quarter of the level
}

static void testPadsThatEndEachOther() {
    SampleBank bank;
    for (int i = 0; i < 4; ++i) bank.samples.push_back(constant(i == 3 ? 2 : 1, 1.0f, 40000));
    bank.samples[0].shape.group = bank.samples[1].shape.group = bank.samples[3].shape.group = 1;
    bank.samples[2].shape.cutsItself = true;
    // An open hat ends exactly where the closed one lands, in bursts of any size.
    for (int burst : {64, 192, 4096}) {
        VoicePool pool;
        pool.adopt(&bank);
        HitList list;
        list.hits = {{100, 0, 1.0f}, {5000, 1, 0.0f}};
        std::vector<float> x(static_cast<size_t>(8192) * 2, 0.0f);
        for (int at = 0; at < 8192; at += burst) {
            pool.startHits(list, at, burst, 0);
            pool.render(burst, [&](int) { return x.data() + 2 * at; });
        }
        CHECK(near(x[2 * 99], 0.0f) && near(x[2 * 100], 1.0f) && near(x[2 * 4999], 1.0f) && near(x[2 * 5000], 1.0f));
        CHECK(near(x[2 * 5120], 0.5f) && near(x[2 * 5240], 0.0f));
    }
    VoicePool pool;
    pool.adopt(&bank);
    pool.start(0, 1.0f);
    pool.start(3, 1.0f);  // the same group on another track
    CHECK(pool.sounding() == 2);
    play(pool, 192);
    pool.start(2, 1.0f);
    play(pool, 192);
    pool.start(2, 1.0f);  // itself again
    auto x = play(pool, 1000);
    CHECK(near(x[999], 3.0f));
    // Struck together, the later one wins and the other is never heard.
    VoicePool both;
    both.adopt(&bank);
    both.start(0, 0.5f, 10);
    both.start(1, 0.25f, 10);
    x = play(both, 400);
    CHECK(near(x[10], 0.25f) && near(x[300], 0.25f));
}

static void testHold() {
    SampleBank bank;
    bank.samples.push_back(constant(1, 1.0f, 40000));
    bank.samples[0].shape.hold = true;
    bank.samples[0].shape.fadeOut = 480;
    VoicePool pool;
    pool.adopt(&bank);
    // By hand: until it is let go.
    pool.start(0, 1.0f, 0, true);
    auto x = play(pool, 1920);
    CHECK(near(x[1919], 1.0f));
    pool.release(0);
    x = play(pool, 1920);
    CHECK(near(x[0], 1.0f) && near(x[240], 0.5f) && near(x[480], 0.0f));
    CHECK(pool.sounding() == 0);
    // By the song: as long as the hit is.
    pool.start(0, 1.0f, 50, false, 1000);
    pool.release(0);  // which a finger has no say in
    x = play(pool, 1920);
    CHECK(near(x[49], 0.0f) && near(x[50], 1.0f) && near(x[1049], 1.0f) && near(x[1290], 0.5f) && near(x[1530], 0.0f));
    // A tap that is over before the first burst is heard all the same.
    pool.start(0, 1.0f, 0, true);
    pool.release(0);
    x = play(pool, 1920);
    CHECK(near(x[100], 1.0f) && near(x[1000], 0.0f));
}

static void testKnobsWhileItSounds() {
    SampleBank a;
    a.samples.push_back(constant(1, 0.1f, 100));
    a.samples.push_back(tone(1, 500, 48000));
    SampleBank b;  // the first pad is gone, the other turned down and up
    b.samples.push_back(a.samples[1]);
    b.samples[0].shape.gain = 0.5f;
    b.samples[0].shape.rate = 2;
    VoicePool pool;
    pool.adopt(&a);
    pool.start(1, 1.0f);
    auto x = play(pool, 4800);
    pool.adopt(&b);
    const auto y = play(pool, 9600);
    x.insert(x.end(), y.begin(), y.end());
    float jump = 0;
    for (size_t i = 1; i < x.size(); ++i) jump = std::max(jump, std::fabs(x[i] - x[i - 1]));
    CHECK(jump < 0.5f * 2 * M_PI * 1000 / 48000 * 1.05f);  // no click
    double level, rest;
    fit(x, 6000, 14000, 1000, level, rest);
    CHECK(std::fabs(level - 0.25) < 0.005 && rest < -70);
    // Shapes that make no sense do no harm.
    b.samples[0].shape.from = 60000;
    VoicePool odd;
    odd.adopt(&b);
    odd.start(0, 1.0f);
    play(odd, 500);
    CHECK(odd.sounding() == 0);
}

int main() {
    testPitch();
    testTrimReverseAndFades();
    testPadsThatEndEachOther();
    testHold();
    testKnobsWhileItSounds();
    testDelayedStartsAndHitLists();
    testSliceLoad();
    testPlayAndRoute();
    testRetriggerOverlaps();
    testStealFades();
    testNewBankSilencesOld();
    if (gFailures) {
        std::fprintf(stderr, "%d failure(s)\n", gFailures);
        return 1;
    }
    std::printf("sampler_sanity: all checks passed\n");
    return 0;
}
