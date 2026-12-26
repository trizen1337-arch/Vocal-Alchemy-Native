// The tuning styles as the app has them (app/src/test/resources/tune_styles.txt,
// kept by TuneStyleTest): on top of the plain tuning none is louder or quieter
// to speak of, none goes over, and the ones with singers have them on the notes
// they should be on.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include "EffectHost.h"
#include "fx_kit.h"

#include <complex>
#include <fstream>
#include <map>
#include <sstream>

namespace {
constexpr int kRate = 48000;
std::vector<std::string> cut(const std::string& s, char at) { std::vector<std::string> v; std::stringstream in(s); for (std::string x; std::getline(in, x, at);) v.push_back(x); return v; }

struct Style { std::string name; std::vector<std::string> ids; std::vector<V> values; };
std::vector<float> play(const Style& s, size_t units, const V& mono, int block) {
    EffectChain* c = EffectHost::instance().buildChain({s.ids.begin(), s.ids.begin() + units}, {s.values.begin(), s.values.begin() + units}, {}, {}, kRate, 4096);
    std::vector<float> b(mono.size() * 2);
    for (size_t i = 0; i < mono.size(); ++i) b[2 * i] = b[2 * i + 1] = mono[i];
    for (size_t at = 0; at < mono.size(); at += block) c->process(b.data() + 2 * at, static_cast<int>(std::min<size_t>(block, mono.size() - at)));
    delete c;
    return b;
}
double level(const std::vector<float>& b) { return db(rms(b, kRate, b.size())); }
// How much of the note hz there is over the whole of b's middle.
double part(const std::vector<float>& b, double hz) {
    std::complex<double> s = 0; const size_t a = kRate, n = b.size() / 2 - a;
    for (size_t i = 0; i < n; ++i) s += double(b[2 * (a + i)] + b[2 * (a + i) + 1]) * (0.5 - 0.5 * std::cos(2 * M_PI * i / n)) * std::polar(1.0, -2 * M_PI * hz * i / kRate);
    return db(2 * std::abs(s) / n);
}
}  // namespace

int main(int argc, char** argv) {
    gVerbose = argc > 2;
    EffectHost::instance().scan("");
    std::ifstream in(argc > 1 ? argv[1] : "app/src/test/resources/tune_styles.txt");
    std::vector<Style> all;
    for (std::string line; std::getline(in, line);) {
        const auto f = cut(line, ';');
        Style s{f[0], {}, {}};
        for (size_t i = 1; i < f.size(); ++i) {
            const size_t at = f[i].rfind(':');
            s.ids.push_back(f[i].substr(0, at));
            V v; for (const auto& x : cut(f[i].substr(at + 1), ',')) v.push_back(std::stof(x));
            s.values.push_back(v);
        }
        all.push_back(s);
    }
    check(all.size() >= 9, "%zu styles", all.size());
    const V sung = voice(kRate, 8, -20);
    // An A of 220 Hz with the overtones of a voice.
    V held(kRate * 4);
    for (size_t i = 0; i < held.size(); ++i) { double x = 0; for (int k = 1; k < 16; ++k) x += std::cos(2 * M_PI * 220 * k * i / kRate) / k; held[i] = static_cast<float>(0.05 * x); }
    const std::map<std::string, std::vector<double>> notes = {{"Third", {261.63}}, {"Fifth", {146.83}}, {"Shadow", {110}}, {"Octaves", {110}}, {"Choir", {261.63, 329.63}}};
    for (const Style& s : all) {
        const double plain = level(play(s, 1, sung, 512));
        const auto out = play(s, s.ids.size(), sung, 512);
        check(std::fabs(level(out) - plain) < 0.3, "%-8s %+.1f dB against the plain tuning", s.name.c_str(), level(out) - plain);
        float top = 0; bool fine = true;
        for (float x : out) { top = std::fmax(top, std::fabs(x)); fine &= std::isfinite(x); }
        check(fine && top < 1.0f, "%-8s peaks at %.1f dBFS", s.name.c_str(), db(top));
        const auto it = notes.find(s.name);
        if (it == notes.end()) continue;
        const auto dry = play(s, 1, held, 512), wet = play(s, s.ids.size(), held, 512);
        for (double hz : it->second) check(part(wet, hz) > part(dry, hz) + 12 && part(wet, hz) > -60, "%-8s sings %.0f Hz, %.0f dB, where there was %.0f", s.name.c_str(), hz, part(wet, hz), part(dry, hz));
        // Playing in the phone's small pieces is the same as exporting.
        const auto small = play(s, s.ids.size(), held, 192);
        double off = 0; for (size_t i = 0; i < small.size(); ++i) off = std::max(off, double(std::fabs(small[i] - wet[i])));
        check(off < 0.05, "%-8s in small pieces is off by %.4f", s.name.c_str(), off);
    }
    printf("%d style checks, %d failed\n", gChecks, gFailures);
    return gFailures ? 1 : 0;
}
