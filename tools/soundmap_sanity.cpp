// The curves AutoChop goes by, and where exactly it cuts, on sounds made up here.
//   g++ -std=c++17 -O2 -Wall -Wextra -Iapp/src/main/cpp -Iapp/src/main/cpp/effects/signalsmith tools/soundmap_sanity.cpp
//     app/src/main/cpp/{SoundMap,WavFile}.cpp -o /tmp/soundmap_sanity && /tmp/soundmap_sanity
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <random>
#include <string>
#include <vector>

#include "SoundMap.h"
#include "WavFile.h"

namespace {
int failures = 0;
void check(bool ok, const char* what, double got) {
    std::printf("%s  %s (%.3f)\n", ok ? "PASS" : "FAIL", what, got);
    if (!ok) ++failures;
}
using V = std::vector<float>;

std::string write(const char* name, const V& x, int rate, int channels = 1, WavWriter::Format f = WavWriter::Format::Float32) {
    const std::string path = std::string("/tmp/soundmap_") + name + ".wav";
    WavWriter w;
    w.open(path, rate, f, channels);
    if (f == WavWriter::Format::Float32) w.writeSamples(reinterpret_cast<const uint8_t*>(x.data()), x.size() * 4);
    else {
        std::vector<int16_t> s(x.size());
        for (size_t i = 0; i < x.size(); ++i) s[i] = static_cast<int16_t>(std::lround(std::clamp(x[i], -1.0f, 1.0f) * 32767));
        w.writeSamples(reinterpret_cast<const uint8_t*>(s.data()), s.size() * 2);
    }
    w.finalize();
    return path;
}
V tone(double hz, double amp, double sec, int rate) {
    V x(static_cast<size_t>(sec * rate));
    for (size_t i = 0; i < x.size(); ++i) x[i] = static_cast<float>(amp * std::sin(2 * M_PI * hz * i / rate));
    return x;
}
float at(const V& m, int hop, int what) { return m[static_cast<size_t>(hop) * kMapValues + what]; }
}  // namespace

int main() {
    // Levels, at every rate a file may have.
    for (int rate : {8000, 16000, 22050, 44100, 48000, 96000}) {
        const auto m = soundMap(write("tone", tone(700, 0.5, 2, rate), rate), 0, rate / 100, 0, 100000);
        const int hops = static_cast<int>(m.size() / kMapValues);
        check(hops == 200, ("two seconds are 200 hops at " + std::to_string(rate)).c_str(), hops);
        check(std::fabs(at(m, 100, 0) + 9.03f) < 0.4f, "a sine of 0.5 is at -9 dB", at(m, 100, 0));
        check(std::fabs(at(m, 100, 1) + 6.02f) < 0.1f, "with its peak at -6", at(m, 100, 1));
        double sum = 0;
        for (int b = 0; b < kMapBands; ++b) sum += std::pow(10.0, at(m, 100, 2 + b) / 10.0);
        check(std::fabs(10 * std::log10(sum) + 9.03) < 0.4, "the bands add up to it", 10 * std::log10(sum));
        check(at(m, 100, 5) > at(m, 100, 4) + 15 && at(m, 100, 5) > at(m, 100, 7) + 25, "and it is in its octave", at(m, 100, 5) - at(m, 100, 4));
    }
    {
        V x = tone(700, 0.5, 1, 8000);
        const auto m = soundMap(write("slow", x, 8000), 0, 80, 0, 100);
        check(at(m, 50, 2 + 7) == kMapNothing, "a band the file can't hold has nothing in it", at(m, 50, 9));
    }
    {   // Sides out of step, and formats.
        const V one = tone(440, 0.25, 2, 48000);
        V two(one.size() * 2);
        for (size_t i = 0; i < one.size(); ++i) { two[2 * i] = one[i]; two[2 * i + 1] = -one[i]; }
        const auto a = soundMap(write("one", one, 48000), 0, 480, 0, 200), b = soundMap(write("two", two, 48000, 2), 0, 480, 0, 200);
        check(std::fabs(at(a, 90, 0) - at(b, 90, 0)) < 0.01f && std::fabs(at(a, 90, 4) - at(b, 90, 4)) < 0.01f, "sides out of step are as loud as one", at(b, 90, 0));
        const auto c = soundMap(write("short", one, 48000, 1, WavWriter::Format::I16), 0, 480, 0, 200);
        check(std::fabs(at(a, 90, 0) - at(c, 90, 0)) < 0.01f, "16 bits say the same", at(c, 90, 0));
    }
    {   // In stretches it is the same, to the bit.
        std::mt19937 g(3);
        std::normal_distribution<float> n(0, 0.1f);
        V x(48000 * 5 + 333);
        for (float& v : x) v = n(g);
        const std::string p = write("noise", x, 48000);
        const V all = soundMap(p, 1000, 480, 0, 100000);
        V parts;
        for (int64_t h = 0; h < 600; h += 37) { const V s = soundMap(p, 1000, 480, h, 37); parts.insert(parts.end(), s.begin(), s.end()); }
        check(all == parts && all.size() == static_cast<size_t>((x.size() - 1000) / 480) * kMapValues, "in stretches it comes out the same, to the bit", static_cast<double>(parts.size()));
        check(soundMap(p, 1000, 480, 5000, 10).empty(), "past the end there is nothing", 0);
        check(soundMap("/tmp/no such file.wav", 0, 480, 0, 10).empty(), "nor in a file that isn't there", 0);
        x[70000] = NAN;
        const V holed = soundMap(write("holed", x, 48000), 0, 480, 0, 500);
        check(std::all_of(holed.begin(), holed.end(), [](float v) { return std::isfinite(v); }) && holed.size() == 500 * kMapValues, "a broken sample breaks nothing", static_cast<double>(holed.size()));
    }
    // Where to cut. A soft and a hard attack, over noise, a little early and a little late.
    for (int channels : {1, 2}) for (double attackMs : {0.0, 3.0, 12.0}) for (double noise : {0.0, 0.003}) {
        std::mt19937 g(5);
        std::normal_distribution<float> n(0, static_cast<float>(noise));
        V x(48000 * channels);
        const int hit = 24000;
        for (int i = 0; i < 48000; ++i) {
            const double t = (i - hit) / 48000.0;
            const double v = t < 0 ? 0 : 0.6 * std::min(1.0, attackMs > 0 ? t * 1000 / attackMs : 1.0) * std::exp(-t * 12) * std::sin(2 * M_PI * 180 * t + 0.7);
            for (int c = 0; c < channels; ++c) x[i * channels + c] = static_cast<float>(v) + n(g);
        }
        const std::string p = write("hit", x, 48000, channels);
        int64_t worst = 0;
        for (int64_t off : {-960, -480, 0, 480, 960}) {
            const auto cut = cutSpots(p, {hit + off}, {kCutAttack});
            const int64_t far = hit - cut[0];  // ahead of it is right
            worst = std::max<int64_t>(worst, far < 0 ? -far * 10 : far);
        }
        char what[90];
        std::snprintf(what, sizeof what, "%s, attack %.0f ms, noise %.3f: cut right before it, in frames", channels == 2 ? "stereo" : "mono", attackMs, noise);
        check(worst <= 48 * 5, what, static_cast<double>(worst));
    }
    {   // A pause between two words, not quite silent; and one that is.
        V x = tone(200, 0.4, 1, 48000);
        std::mt19937 g(5);
        std::normal_distribution<float> n(0, 0.002f);
        for (int i = 0; i < 48000; ++i) { const double d = std::fabs(i - 24000.0) / 1440.0; x[i] = static_cast<float>(x[i] * std::min(1.0, std::pow(d, 3))) + n(g); }
        const auto cut = cutSpots(write("pause", x, 48000), {23500, 24600}, {kCutPause, kCutPause});
        check(std::llabs(cut[0] - 24000) < 500 && std::llabs(cut[1] - 24000) < 500, "in the quietest moment of a pause", static_cast<double>(cut[0]));
        const auto same = cutSpots(write("silent", V(48000, 0.0f), 48000), {1234, 20000}, {kCutPause, kCutAttack});
        check(same[0] == 1234 && same[1] == 20000, "in silence it stays where it was asked for", static_cast<double>(same[0]));
        const V loud = tone(100, 0.8, 1, 48000);
        const auto rest = cutSpots(write("loud", loud, 48000), {24100}, {kCutPlain});
        check(std::fabs(loud[rest[0]]) < 0.02 && std::llabs(rest[0] - 24100) <= 144, "in the middle of a note: where the wave is at rest", loud[rest[0]]);
        const auto odd = cutSpots(write("loud", loud, 48000), {0, 48000, 90000, -5}, {0, 1, 2, 0});
        check(odd == std::vector<int64_t>({0, 48000, 90000, -5}), "the ends and what lies outside stay as they are", 0);
    }
    {   // Ten minutes in stereo.
        V x(48000 * 60 * 2);
        std::mt19937 g(9);
        std::normal_distribution<float> n(0, 0.1f);
        for (float& v : x) v = n(g);
        const std::string p = write("long", x, 48000, 2);
        const auto t0 = std::chrono::steady_clock::now();
        const V m = soundMap(p, 0, 480, 0, 6000);
        const double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("      a stereo minute takes %.0f ms and %.0f KB\n", s * 1000, m.size() * 4 / 1024.0);
        check(m.size() == 6000 * kMapValues && s < 10, "a minute is read in one go", s);
        std::vector<int64_t> f; std::vector<int32_t> k;
        for (int i = 1; i < 500; ++i) { f.push_back(i * 5700); k.push_back(i % 3); }
        const auto t1 = std::chrono::steady_clock::now();
        cutSpots(p, f, k);
        std::printf("      500 cuts take %.0f ms\n", std::chrono::duration<double>(std::chrono::steady_clock::now() - t1).count() * 1000);
    }
    std::printf(failures ? "%d FAILED\n" : "ALL PASS\n", failures);
    return failures ? 1 : 0;
}
