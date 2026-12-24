// Clip edits, measured: that they do what they say, land where they should,
// and leave alone what they should. Synthetic signals only; how a voice sounds
// through them is for ears.
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <random>
#include <string>
#include <vector>

#include "ClipFx.h"
#include "WavFile.h"

namespace {
constexpr int SR = 48000;
constexpr double kPi = 3.14159265358979323846;
int failures = 0;

void check(bool ok, const std::string& what) {
    std::printf("%s %s\n", ok ? "PASS" : "FAIL", what.c_str());
    if (!ok) ++failures;
}
std::string num(double v) {
    char b[32];
    std::snprintf(b, sizeof b, "%.2f", v);
    return b;
}

void write(const std::string& path, const std::vector<float>& x, int ch) {
    WavWriter w;
    w.open(path, SR, WavWriter::Format::Float32, ch);
    w.writeSamples(reinterpret_cast<const uint8_t*>(x.data()), x.size() * 4);
    w.finalize();
}
std::vector<float> read(const std::string& path, int ch) {
    WavReader r;
    std::string err;
    if (!r.open(path, err)) return {};
    std::vector<float> x(r.frames() * ch);
    r.readFrames(0, r.frames(), x.data(), ch);
    return x;
}
double rms(const std::vector<float>& x, int64_t a, int64_t b) {
    double s = 0;
    for (int64_t i = a; i < b; ++i) s += x[i] * x[i];
    return std::sqrt(s / (b - a));
}
double db(double r) { return 20 * std::log10(r + 1e-12); }
// Level of one frequency over a range.
double tone(const std::vector<float>& x, int64_t a, int64_t b, double hz) {
    double re = 0, im = 0, wsum = 0;
    for (int64_t i = a; i < b; ++i) {
        const double w = 0.5 - 0.5 * std::cos(2 * kPi * (i - a) / (b - a));
        re += w * x[i] * std::cos(2 * kPi * hz * i / SR);
        im += w * x[i] * std::sin(2 * kPi * hz * i / SR);
        wsum += w;
    }
    return 2 * std::hypot(re, im) / wsum;
}
double peakHz(const std::vector<float>& x, int64_t a, int64_t b, double lo, double hi) {
    double best = 0, at = 0;
    for (double f = lo; f <= hi; f += 1.0) {
        const double v = tone(x, a, b, f);
        if (v > best) { best = v; at = f; }
    }
    return at;
}
// A voice-like buzz: harmonics under two broad resonances.
float buzz(double t, double f0) {
    double v = 0;
    for (int h = 1; h * f0 < 9000; ++h) {
        const double f = h * f0;
        const double e = std::exp(-std::pow((f - 600) / 350, 2)) + 0.5 * std::exp(-std::pow((f - 2200) / 500, 2)) + 0.02;
        v += e * std::sin(2 * kPi * f * t + h * h);
    }
    return static_cast<float>(0.12 * v);
}
}  // namespace

int main() {
    const std::string in = "/tmp/va_clipfx_in.wav", out = "/tmp/va_clipfx_out.wav";
    // Reverse, stereo, part of a file.
    std::vector<float> st(2 * SR);
    for (int i = 0; i < SR; ++i) { st[2 * i] = i / float(SR); st[2 * i + 1] = -i / float(SR); }
    write(in, st, 2);
    ClipFx fx;
    fx.reversed = true;
    check(renderClipFx(in, 1000, 20000, out, fx).empty(), "reverse runs");
    auto r = read(out, 2);
    bool exact = r.size() == 40000;
    for (int i = 0; exact && i < 20000; ++i)
        exact = r[2 * i] == st[2 * (20999 - i)] && r[2 * i + 1] == st[2 * (20999 - i) + 1];
    check(exact, "reversed frames are the same frames, backwards");
    check(std::fabs(clipPeak(in, 1000, 20000) - 20999 / float(SR)) < 1e-6, "peak of a part is that part's peak");
    check(!renderClipFx(in, SR - 100, 200, out, fx).empty(), "a range past the end is refused");
    check(!renderClipFx("/tmp/none.wav", 0, 10, out, fx).empty(), "a missing recording is refused");

    // Pitch and length: a steady tone, and clicks to see where time went.
    std::vector<float> t(4 * SR);
    for (size_t i = 0; i < t.size(); ++i) t[i] = 0.4f * std::sin(2 * kPi * 440 * i / SR);
    write(in, t, 1);
    for (float semis : {-7.0f, -3.0f, 5.0f, 12.0f}) {
        fx = {};
        fx.semitones = semis;
        check(renderClipFx(in, 0, t.size(), out, fx).empty(), "transpose " + num(semis) + " runs");
        r = read(out, 1);
        const double want = 440 * std::pow(2, semis / 12);
        const double got = peakHz(r, SR, 3 * SR, want * 0.94, want * 1.06);
        check(r.size() == t.size(), "same length");
        check(std::fabs(got - want) <= 1.5, "pitch " + num(got) + " Hz, wanted " + num(want));
        check(std::fabs(db(rms(r, SR, 3 * SR) / rms(t, SR, 3 * SR))) < 1.0,
              "level moved " + num(db(rms(r, SR, 3 * SR) / rms(t, SR, 3 * SR))) + " dB");
    }
    for (float k : {0.5f, 0.8f, 1.25f, 2.0f}) {
        fx = {};
        fx.stretch = k;
        write(in, t, 1);
        check(renderClipFx(in, 0, t.size(), out, fx).empty(), "stretch " + num(k) + " runs");
        r = read(out, 1);
        check(static_cast<int64_t>(r.size()) == std::llround(t.size() * double(k)), "length is exact");
        const double got = peakHz(r, r.size() / 4, r.size() * 3 / 4, 420, 460);
        check(std::fabs(got - 440) <= 1.5, "pitch stays, " + num(got) + " Hz");
        // Noise bursts every half second.
        std::mt19937 rng(7);
        std::normal_distribution<float> g;
        std::vector<float> c(4 * SR, 0.0f);
        for (int n = 0; n < 8; ++n)
            for (int i = 0; i < 4800; ++i) c[n * SR / 2 + 6000 + i] = 0.3f * g(rng) * std::exp(-i / 900.0f);
        write(in, c, 1);
        renderClipFx(in, 0, c.size(), out, fx);
        r = read(out, 1);
        double worst = 0;
        for (int n = 0; n < 8; ++n) {
            const int64_t want = std::llround((n * SR / 2 + 6000) * double(k));
            const int64_t a = std::max<int64_t>(0, want - 5000);
            double top = 0;
            for (int64_t i = a; i < want + 5000 && i < int64_t(r.size()); ++i) top = std::max(top, double(std::fabs(r[i])));
            int64_t at = a;
            while (std::fabs(r[at]) < 0.35 * top) ++at;
            worst = std::max(worst, std::fabs(double(at - want)) / SR * 1000);
        }
        check(worst < 25, "onsets within " + num(worst) + " ms of where they belong");
    }
    // The voice's resonance stays put with "natural", and moves without.
    std::vector<float> v(3 * SR);
    for (size_t i = 0; i < v.size(); ++i) v[i] = buzz(i / double(SR), 140);
    write(in, v, 1);
    auto centre = [&](const std::vector<float>& x) {
        double num_ = 0, den = 0;
        for (double f = 100; f < 1500; f += 4) {
            const double p = std::pow(tone(x, SR, 2 * SR, f), 2);
            num_ += f * p;
            den += p;
        }
        return num_ / den;
    };
    const double was = centre(v);
    fx = {};
    fx.semitones = 7;
    renderClipFx(in, 0, v.size(), out, fx);
    const double moved = centre(read(out, 1));
    fx.natural = true;
    renderClipFx(in, 0, v.size(), out, fx);
    const double kept = centre(read(out, 1));
    check(moved > was * 1.3, "plain transpose moves the voice's colour, " + num(was) + " to " + num(moved) + " Hz");
    check(std::fabs(kept - was) < 0.4 * (moved - was), "natural keeps it, " + num(kept) + " Hz");

    // A very short clip.
    fx = {};
    fx.semitones = 3;
    fx.stretch = 1.5f;
    check(renderClipFx(in, 0, 2400, out, fx).empty() && read(out, 1).size() == 3600, "a 50 ms clip works");

    // Noise: phrases of buzz over steady hiss and hum.
    std::mt19937 rng(3);
    std::normal_distribution<float> g;
    const int N = 10 * SR;
    std::vector<float> dry(N, 0.0f), wet(N);
    for (int i = 0; i < N; ++i) {
        const double s = i / double(SR);
        const double inPhrase = std::fmod(s, 2.0);
        double env = inPhrase < 1.2 ? std::min(1.0, std::min(inPhrase / 0.02, (1.2 - inPhrase) / 0.05)) : 0;
        dry[i] = static_cast<float>(env * buzz(s, 150));
        wet[i] = dry[i] + 0.004f * g(rng) + 0.003f * std::sin(2 * kPi * 60 * s);
    }
    write(in, wet, 1);
    fx = {};
    fx.cleaned = true;
    check(renderClipFx(in, 0, N, out, fx).empty(), "clean runs");
    r = read(out, 1);
    double gapBefore = 0, gapAfter = 0, err = 0, sig = 0;
    for (int n = 1; n < 4; ++n) {
        const int64_t a = int64_t((2 * n + 1.5) * SR), b = int64_t((2 * n + 1.95) * SR);
        gapBefore += rms(wet, a, b) / 3;
        gapAfter += rms(r, a, b) / 3;
        for (int64_t i = int64_t((2 * n + 0.1) * SR); i < int64_t((2 * n + 1.1) * SR); ++i) {
            err += (r[i] - dry[i]) * (r[i] - dry[i]);
            sig += dry[i] * dry[i];
        }
    }
    check(db(gapAfter / gapBefore) < -10, "noise between phrases down " + num(-db(gapAfter / gapBefore)) + " dB");
    check(10 * std::log10(err / sig) < -22, "the voice is within " + num(10 * std::log10(err / sig)) + " dB of the clean one");
    // Already clean audio, as good as untouched.
    write(in, dry, 1);
    renderClipFx(in, 0, N, out, fx);
    r = read(out, 1);
    err = sig = 0;
    for (int i = SR; i < N - SR; ++i) { err += (r[i] - dry[i]) * (r[i] - dry[i]); sig += dry[i] * dry[i]; }
    check(10 * std::log10(err / sig) < -30, "clean audio changes by " + num(10 * std::log10(err / sig)) + " dB");

    // How loud a voice is while it sounds, however much silence is around it.
    {
        auto levelOf = [&](const std::vector<float>& x) { write(in, x, 1); return double(voiceLevel(in, 0, x.size())); };
        std::vector<float> steady(4 * SR), gappy(12 * SR, 0.0f);
        for (int i = 0; i < 4 * SR; ++i) steady[i] = (std::fmod(i / double(SR), 0.5) < 0.42) ? buzz(i / double(SR), 150) : 0.0f;
        for (int i = 0; i < 4 * SR; ++i) gappy[5 * SR + i] = steady[i];
        const double a = levelOf(steady), b = levelOf(gappy);
        check(std::fabs(a - b) < 0.7, "silence around it doesn't count, " + num(a) + " and " + num(b) + " dB");
        for (float& x : gappy) x *= 0.1f;
        check(std::fabs(levelOf(gappy) - (b - 20)) < 0.1, "20 dB quieter reads 20 dB lower");
        // Near -68 dBFS, a dozen steps of 16 bits: arm's length from a phone.
        const float far = static_cast<float>(std::pow(10.0, (-68 - (b - 20)) / 20));
        for (float& x : gappy) x *= far;
        const double heard = levelOf(gappy);
        check(std::fabs(heard + 68) < 0.5, "a voice at arm's length from a phone is still one, " + num(heard) + " dB");
        for (float& x : gappy) x /= far;
        for (int i = 0; i < 12 * SR; ++i) gappy[i] = gappy[i] * 10 + 0.05f * std::sin(2 * kPi * 25 * i / SR);
        check(std::fabs(levelOf(gappy) - b) < 0.7, "handling rumble is not a voice");
        std::vector<float> hiss(4 * SR);
        for (float& x : hiss) x = 0.05f * g(rng);
        check(levelOf(hiss) == -120, "steady noise is not a voice");
        check(levelOf(std::vector<float>(4 * SR, 0.0f)) == -120, "nor is silence");
    }

    // A take over the phone's speaker: a buzzing voice in syllables, and noisy
    // drums that reach it 40 ms late, coloured, with a little room.
    {
        const int n = 34 * SR;
        std::vector<float> voice(n, 0.0f), drums(2 * n, 0.0f), heard(n, 0.0f);
        double ph = 0;
        for (int i = 0; i < n; ++i) {
            const double t = i / double(SR), f = 120 + 25 * std::sin(1.7 * t);
            ph += f / SR;
            const double word = std::fmod(t, 0.31) / 0.31, line = std::fmod(t, 3.1);
            if (line > 2.2 || word > 0.8) continue;
            for (int h = 1; h < 25; ++h) voice[i] += static_cast<float>(0.12 * std::sin(2 * kPi * h * ph + h * h) / h * std::sin(kPi * word / 0.8));
        }
        float low = 0;
        for (int i = 0; i < n; ++i) {
            const double t = i / double(SR), hit = std::fmod(t, 0.37), hat = std::fmod(t, 0.185);
            low += 0.02f * (g(rng) - low);
            const float a = static_cast<float>(1.5 * low * std::exp(-hit * 9) + 0.12 * g(rng) * std::exp(-hat * 40) + 0.1 * std::sin(2 * kPi * 220 * t) * (std::fmod(t, 1.48) < 0.7));
            drums[2 * i] = a;
            drums[2 * i + 1] = 0.7f * a + 0.05f * g(rng) * static_cast<float>(std::exp(-hat * 20));
        }
        std::vector<std::pair<int, float>> room = {{1920, 0.5f}, {1975, -0.2f}, {2120, 0.16f}, {2801, 0.1f}, {4100, -0.05f}, {6900, 0.02f}};
        for (int i = 0; i < n; ++i) for (auto [d, k] : room) if (i >= d) heard[i] += k * (drums[2 * (i - d)] + 0.8f * drums[2 * (i - d) + 1]);
        std::vector<float> take(n);
        for (int i = 0; i < n; ++i) take[i] = voice[i] + heard[i] + 3e-5f * g(rng);
        const std::string played = "/tmp/va_clipfx_played.wav";
        write(in, take, 1);
        write(played, drums, 2);
        const auto against = [&](const std::vector<float>& x, int from) {
            double v = 0, o = 0;
            for (size_t i = 0; i < x.size(); ++i) { v += std::pow(voice[from + i], 2); o += std::pow(x[i] - voice[from + i], 2); }
            return 10 * std::log10(v / o);
        };
        fx = {};
        fx.played = played;
        check(renderClipFx(in, 0, n, out, fx).empty(), "the beat is found in the take");
        const auto whole = read(out, 1);
        check(static_cast<int>(whole.size()) == n && against(take, 0) < 14 && against(whole, 0) > against(take, 0) + 18,
              "and goes: voice over beat from " + num(against(take, 0)) + " to " + num(against(whole, 0)) + " dB");
        // Three seconds out of the middle learn from what is around them.
        check(renderClipFx(in, 14 * SR, 3 * SR, out, fx).empty(), "a short clip runs");
        const auto part = read(out, 1);
        check(static_cast<int>(part.size()) == 3 * SR && against(part, 14 * SR) > 28, "and is as clean, " + num(against(part, 14 * SR)) + " dB");
        write(in, voice, 1);
        check(!renderClipFx(in, 0, n, out, fx).empty(), "a take with no beat in it says so");
        fx.played = "/tmp/none.wav";
        check(!renderClipFx(in, 0, n, out, fx).empty(), "so does one whose playback is gone");
        std::remove(played.c_str());
    }

    // How long a verse takes.
    std::vector<float> verse(60 * SR);
    for (size_t i = 0; i < verse.size(); ++i) verse[i] = 0.1f * g(rng);
    write(in, verse, 1);
    fx = {};
    fx.semitones = 2;
    fx.cleaned = true;
    const auto t0 = std::chrono::steady_clock::now();
    renderClipFx(in, 0, verse.size(), out, fx);
    std::printf("a minute of mono, pitched and cleaned: %.1f s here\n",
                std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count());
    std::remove(in.c_str());
    std::remove(out.c_str());
    std::printf(failures ? "%d FAILED\n" : "all clip edit checks passed\n", failures);
    return failures != 0;
}
