// Pitch correction and the key finder, measured on made-up voices and beats.
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <functional>
#include <random>
#include <vector>

#include "KeyFinder.h"
#include "TempoFinder.h"
#include "WavFile.h"
#include "effects/PitchTune.h"

namespace {
int failures = 0;
void check(bool ok, const char* what, double got) {
    std::printf("%s  %s (%.2f)\n", ok ? "PASS" : "FAIL", what, got);
    if (!ok) ++failures;
}
using V = std::vector<float>;
using Midi = std::function<double(double)>;
double hz(double midi) { return 440.0 * std::pow(2.0, (midi - 69.0) / 12.0); }

// The first two resonances of ah, ee, oo, eh, oh and uh, in Hz.
constexpr double kVowels[6][2] = {{750, 1200}, {300, 2300}, {320, 850}, {560, 1850}, {480, 900}, {620, 1180}};

V voice(int rate, double sec, const Midi& midi, double breath = 0.0, int vowel = 5) {
    V x(static_cast<size_t>(sec * rate));
    std::mt19937 g(1);
    std::normal_distribution<float> noise;
    // The usual model: a source falling 6 dB an octave at the lips, through
    // resonances one after another.
    const double formants[4][2] = {{kVowels[vowel][0], 80}, {kVowels[vowel][1], 110}, {2700, 160}, {3600, 220}};
    double amp[200] = {}, ph = 0;
    for (size_t i = 0; i < x.size(); ++i) {
        const double f = hz(midi(static_cast<double>(i) / rate));
        ph += f / rate;
        double v = 0;
        for (int h = 1; h * f < 0.38 * rate && h < 200; ++h) {
            if (i % 32 == 0) {
                double a = 1.0 / h;
                for (auto& m : formants) {
                    const double q = h * f / m[0];
                    a /= std::hypot(1 - q * q, q * m[1] / m[0]);
                }
                amp[h] = a;
            }
            v += amp[h] * std::sin(2 * M_PI * h * ph + h * h * 0.7);
        }
        x[i] = static_cast<float>(0.04 * v + breath * noise(g));
    }
    return x;
}

V tune(int rate, const V& x, const PitchTune::Settings& s, int burst = 96) {
    PitchTune t;
    t.init(static_cast<float>(rate));
    V l = x, r = x;
    for (size_t i = 0; i < x.size(); i += burst) {
        const int n = static_cast<int>(std::min<size_t>(burst, x.size() - i));
        t.process(&l[i], &r[i], &l[i], &r[i], n, s);
    }
    for (size_t i = 0; i < l.size(); ++i) if (l[i] != r[i] || !std::isfinite(l[i])) { ++failures; std::puts("FAIL  sides differ"); break; }
    return l;
}

// The pitch at a place, measured without anything the corrector uses.
double pitchAt(int rate, const V& x, size_t at, double near, int window) {
    const double T = rate / hz(near);
    const int k = std::max(1, static_cast<int>(rate * 0.0125 / T));
    auto c = [&](int lag) {
        double a = 0, b = 0, d = 0;
        for (int i = 0; i < window; ++i) { a += x[at + i] * x[at + i + lag]; b += x[at + i] * x[at + i]; d += x[at + i + lag] * x[at + i + lag]; }
        return a / std::sqrt(b * d + 1e-20);
    };
    double best = -2;
    int lag = 2;
    for (int L = static_cast<int>(k * T * 0.92); L < k * T * 1.08; ++L) if (const double v = c(L); v > best) { best = v; lag = L; }
    const double a = c(lag - 1), d = c(lag + 1);
    return 69 + 12 * std::log2(rate / ((lag + 0.5 * (a - d) / (a - 2 * best + d)) / k) / 440.0);
}

void correction(int rate) {
    std::printf("-- %d Hz\n", rate);
    PitchTune::Settings s;
    s.scale = 1;
    s.speedMs = 4;
    double worst = 0;
    const double in[] = {41.4, 45.3, 50.4, 55.38, 60.35, 64.6, 69.42, 74.3, 79.45}, want[] = {41, 45, 50, 55, 60, 65, 69, 74, 79};
    for (int k = 0; k < 9; ++k) {
        const V y = tune(rate, voice(rate, 1.2, [&](double) { return in[k]; }), s);
        worst = std::max(worst, 100 * std::fabs(pitchAt(rate, y, rate * 7 / 10, want[k], rate / 20) - want[k]));
    }
    check(worst < 2, "nine notes from F2 to G5 land on the key, cents off at most", worst);

    // Every vowel on every note a rapper or a singer uses, clean and with breath.
    int wrong = 0, lost = 0, heard = 0;
    if (rate == 48000) for (int v = 0; v < 6; ++v) for (double m = 40.3; m < 82; m += 1) for (double br : {0.0005, 0.004}) {
        const V x = voice(rate, 0.4, [&](double t) { return m + 0.2 * std::sin(30 * t); }, br, v);
        PitchTune t;
        t.init(static_cast<float>(rate));
        V l = x, r = x;
        for (int i = 0; i + 96 <= static_cast<int>(x.size()); i += 96) {
            t.process(&l[i], &r[i], &l[i], &r[i], 96, s);
            if (i < rate / 10) continue;
            ++heard;
            if (t.heard() == 0.0f) ++lost;
            else if (std::fabs(t.heard() - m) > 1) ++wrong;
        }
    }
    if (heard) {
        check(wrong < 0.002 * heard, "percent of moments heard as another note", 100.0 * wrong / heard);
        check(lost < 0.02 * heard, "percent of moments not heard", 100.0 * lost / heard);
    }

    const auto swing = [&](float speed) {
        s.speedMs = speed;
        const V y = tune(rate, voice(rate, 2, [](double t) { return 60.1 + 0.5 * std::sin(2 * M_PI * 5.5 * t); }), s);
        double lo = 1e9, hi = -1e9;
        for (int a = rate / 2; a < rate * 9 / 5; a += rate / 150) {
            const double p = pitchAt(rate, y, a, 60, rate / 50);
            lo = std::min(lo, p); hi = std::max(hi, p);
        }
        return 50 * (hi - lo);
    };
    check(swing(4) < 15, "hardest setting flattens a 50 cent vibrato, cents left", swing(4));
    check(swing(40) > 30, "the ordinary setting keeps it, cents left", swing(40));

    // The hole in the key: everything between two notes goes to one of them.
    s.speedMs = 4;
    const V glide = tune(rate, voice(rate, 5, [](double t) { return 57 + 2 * t; }), s);
    int on = 0, all = 0;
    for (size_t a = rate / 5; a + rate / 10 < glide.size(); a += rate / 100) {
        const double p = pitchAt(rate, glide, a, 57 + 2.0 * (a + rate * 0.015) / rate, rate / 50);
        double gap = 9;
        for (int n = 40; n < 90; ++n) if ((PitchTune::scaleMask(1) >> (n % 12)) & 1) gap = std::min(gap, std::fabs(n - p));
        ++all;
        on += gap < 0.15;
    }
    check(on > 0.93 * all, "a slide becomes steps, share on a note", static_cast<double>(on) / all);

    s.amount = 0.5f;
    const V half = tune(rate, voice(rate, 1.2, [](double) { return 60.4; }), s);
    check(std::fabs(pitchAt(rate, half, rate / 2, 60.2, rate / 20) - 60.2) < 0.02, "half the amount goes half the way", pitchAt(rate, half, rate / 2, 60.2, rate / 20));
    s.amount = 1.0f;
    s.a4 = 432.0f;
    const V low = tune(rate, voice(rate, 1.2, [](double) { return 60.0; }), s);
    const double c432 = 60 + 12 * std::log2(432.0 / 440.0);
    check(std::fabs(pitchAt(rate, low, rate / 2, c432, rate / 20) - c432) < 0.02, "a beat tuned to 432 is followed", pitchAt(rate, low, rate / 2, c432, rate / 20));
    s.a4 = 440.0f;

    // Breath and consonants pass as they are.
    std::mt19937 g(2);
    std::normal_distribution<float> noise;
    V hiss(rate);
    for (float& v : hiss) v = 0.1f * noise(g);
    const V out = tune(rate, hiss, s);
    double top = 0;
    int delay = 0;
    for (int d = 0; d < rate / 50; ++d) {
        double c = 0;
        for (int i = rate / 2; i < rate / 2 + 6000; ++i) c += hiss[i - d] * out[i];
        if (c > top) { top = c; delay = d; }
    }
    double e = 0, diff = 0;
    for (int i = rate / 2; i < rate - 10; ++i) { e += hiss[i] * hiss[i]; diff += std::pow(out[i] - hiss[i - delay], 2); }
    check(10 * std::log10(diff / e + 1e-20) < -100, "noise comes through untouched, dB of difference", 10 * std::log10(diff / e + 1e-20));
    check(delay == PitchTune::lateness(rate), "as late as it says it is, ms", delay * 1000.0 / rate);
    // A sung phrase leaves it a little early or late; the pause after it
    // brings it back.
    for (double note : {45.3, 57.4, 69.2}) {
        V sung = voice(rate, 1.0, [&](double) { return note; });
        sung.resize(rate + rate / 10, 0.0f);
        sung.insert(sung.end(), hiss.begin(), hiss.end());
        const V back = tune(rate, sung, s);
        double err = 0;
        for (int i = rate + rate / 10 + 400; i < rate + rate / 2; ++i) err += std::pow(back[i] - sung[i - delay], 2);
        check(err < 1e-6, "back on time after a phrase and a pause", err);
    }
    const V none = tune(rate, V(rate, 0.0f), s);
    check(*std::max_element(none.begin(), none.end()) == 0.0f, "silence stays silent", 0);

    // Bursts are the phone's business and must not be heard.
    const V x = voice(rate, 1, [](double t) { return 55.3 + t; });
    const V a = tune(rate, x, s, 96), b = tune(rate, x, s, 1), c = tune(rate, x, s, 1024);
    check(a == b && a == c, "the same at every burst size", 0);

    const V longer = voice(rate, 10, [](double t) { return 55 + 3 * std::sin(t); });
    const auto start = std::chrono::steady_clock::now();
    tune(rate, longer, s);
    const double load = std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count() * 10;
    check(load < 10, "percent of one desktop core", load);
}

int tempoRight = 0;

// A small beat: bass, chords, a line on top, drums. Every note [cents] off.
KeyGuess beat(int root, bool minor, const int (&chords)[4], double cents) {
    const int rate = 44100, n = 12 * rate;
    const int mn[7] = {0, 2, 3, 5, 7, 8, 10}, mj[7] = {0, 2, 4, 5, 7, 9, 11};
    V x(n);
    std::mt19937 g(4);
    std::normal_distribution<float> noise;
    auto deg = [&](int k) { return (minor ? mn : mj)[k % 7] + 12 * (k / 7); };
    auto play = [&](double at, double sec, double midi, double level, bool bass) {
        const double f = hz(midi + cents / 100);
        for (int i = static_cast<int>(at * rate); i < (at + sec) * rate && i < n; ++i) {
            const double t = static_cast<double>(i) / rate - at;
            double v = 0;
            for (int h = 1; h <= (bass ? 3 : 8); ++h) v += std::sin(2 * M_PI * f * h * t + h) / std::pow(h, bass ? 2 : 1.3);
            x[i] += static_cast<float>(level * std::min(1.0, t / 0.005) * std::exp(-t * (bass ? 1.2 : 2.5)) * v);
        }
    };
    for (int b = 0; b < 6; ++b) {
        const double t = b * 2.0;
        const int d = chords[b % 4];
        for (int rep = 0; rep < 2; ++rep) for (int k : {0, 2, 4}) play(t + rep, 1, 60 + root + deg(d + k), 0.06, false);
        play(t, 1.8, 24 + root + deg(d) + (root < 6 ? 12 : 0), 0.25, true);
        for (int k = 0; k < 8; ++k) play(t + k * 0.25, 0.25, 72 + root + deg(d + (k * 3) % 5), 0.02, false);
        for (int k = 0; k < 4; ++k) for (int i = 0; i < rate / 8; ++i) {
            const size_t p = static_cast<size_t>((t + k * 0.5) * rate) + i;
            const double q = static_cast<double>(i) / rate;
            if (p < x.size()) x[p] += static_cast<float>(k % 2 ? 0.15 * noise(g) * std::exp(-q * 40) : 0.5 * std::sin(2 * M_PI * 45 * q) * std::exp(-q * 14));
        }
    }
    WavWriter w;
    const char* path = "/tmp/va_key.wav";
    w.open(path, rate, WavWriter::Format::Float32, 1);
    w.writeSamples(reinterpret_cast<const uint8_t*>(x.data()), x.size() * 4);
    w.finalize();
    const TempoGuess t = findTempo(path, 0, n);
    tempoRight += t.found && std::fabs(t.bpm - 120) < 0.05;
    return findKey(path, 0, n);
}
}  // namespace

int main() {
    correction(48000);
    correction(44100);
    correction(96000);

    const int chords[4][4] = {{0, 5, 2, 6}, {0, 3, 4, 0}, {0, 4, 5, 3}, {0, 3, 4, 0}};
    int right = 0, all = 0;
    double off = 0;
    for (int root = 0; root < 12; ++root) for (int p = root % 2; p < 4; p += 2) {
        const bool minor = p < 2;
        const double cents = (root * 7 % 9 - 4) * 8;
        const KeyGuess k = beat(root, minor, chords[p], cents);
        const int same = minor ? (root + 3) % 12 : root, got = k.minor ? (k.root + 3) % 12 : k.root;
        ++all;
        right += k.found && same == got;
        off = std::max(off, std::fabs(1200 * std::log2(k.a4 / 440.0) - cents));
    }
    check(right >= all - 1, "beats with the right seven notes, of 24", right);
    check(tempoRight == all, "and the right tempo", tempoRight);
    check(off < 3, "their tuning, cents off at most", off);
    V hiss(44100 * 8);
    std::mt19937 g(2);
    std::normal_distribution<float> noise;
    for (float& v : hiss) v = 0.1f * noise(g);
    WavWriter w;
    w.open("/tmp/va_key.wav", 44100, WavWriter::Format::Float32, 1);
    w.writeSamples(reinterpret_cast<const uint8_t*>(hiss.data()), hiss.size() * 4);
    w.finalize();
    check(!findKey("/tmp/va_key.wav", 0, 44100 * 8).found, "noise has no key", 0);
    check(!findTempo("/tmp/va_key.wav", 0, 44100 * 8).found, "and no tempo", 0);
    check(!findKey("/tmp/nowhere.wav", 0, 1000).found, "a missing file has none either", 0);
    std::printf(failures ? "%d FAILED\n" : "all passed\n", failures);
    return failures ? 1 : 0;
}
