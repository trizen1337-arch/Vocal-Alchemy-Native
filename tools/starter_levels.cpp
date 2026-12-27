// Plays every starter sound through the synth and says what it hears: level,
// tuning, whether a held note's loop has a seam. "json" writes the levels
// tools/starter_sounds.py takes back.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <iterator>
#include <map>
#include <string>
#include <vector>
#include "instruments/Instrument.h"
using namespace va::instruments;
namespace {
std::vector<float> play(Instrument& s, int program, int note, int velocity, int hold, int total) {
    std::string e;
    std::vector<float> x(2 * total);
    s.start(0, program, {{0, EventType::NoteOn, 0, note, velocity}, {static_cast<uint64_t>(hold), EventType::NoteOff, 0, note, 0}}, e);
    s.render(x.data(), total, e);
    return x;
}
// The ear's weighting, roughly: lows and extreme highs count for less.
double loud(const std::vector<float>& x, int from, int to) {
    double hp = 0, in = 0, lp = 0, s = 0;
    for (int i = from; i < to; ++i) {
        const double v = 0.5 * (x[2 * i] + x[2 * i + 1]);
        hp = 0.985 * (hp + v - in); in = v; lp += 0.5 * (hp - lp);
        s += lp * lp;
    }
    return 10 * std::log10(s / (to - from) + 1e-20);
}
double pitch(const std::vector<float>& x, int from, double expect) {
    const int n = 9600; const double T = 48000 / expect; const int k = 2 * std::clamp(static_cast<int>(1200 / T), 1, 4);  // even: bells ring at half steps of the period too
    auto c = [&](int lag) { double a = 0, b = 0, d = 0; for (int i = 0; i < n; ++i) { const double u = x[2 * (from + i)] + x[2 * (from + i) + 1], w = x[2 * (from + i + lag)] + x[2 * (from + i + lag) + 1]; a += u * w; b += u * u; d += w * w; } return a / std::sqrt(b * d + 1e-20); };
    double best = -2; int at = 2;
    for (int L = static_cast<int>(k * T * 0.955); L <= k * T * 1.045; ++L) if (double v = c(L); v > best) { best = v; at = L; }
    const double a = c(at - 1), d = c(at + 1), L = at + 0.5 * (a - d) / (a - 2 * best + d);
    return 1200 * std::log2(48000.0 / (L / k) / expect);
}
// Bells and wood ring with tones that fit nothing, and short ones are over before the other one listens:
// where the strongest tone around the note is, in cents.
double tone(const std::vector<float>& x, int from, int n, double expect) {
    double best = -1, at = 0;
    for (double c = -60; c <= 60; c += 2) {
        const double w = 2 * M_PI * expect * std::pow(2, c / 1200) / 48000; double re = 0, im = 0;
        for (int i = 0; i < n; i += 4) { const double v = (x[2 * (from + i)] + x[2 * (from + i) + 1]) * (0.5 - 0.5 * std::cos(2 * M_PI * i / n)); re += v * std::cos(w * i); im += v * std::sin(w * i); }
        if (const double p = re * re + im * im; p > best) { best = p; at = c; }
    }
    return at;
}
const char* const kStruck[] = {"Grand piano", "Felt piano", "Vibraphone", "Night bells", "Thumb piano", "Spiccato", "Plucked strings", "Brass hits", "Ocarina", "Analog pluck"};
}
int main(int argc, char** argv) {
    if (argc < 2) return 2;
    const bool json = argc > 2;
    Instrument s; std::string e;
    if (!s.open(argv[1], {48000, 64, 1.0f}, e)) { std::fprintf(stderr, "%s\n", e.c_str()); return 1; }
    int bad = 0; std::string out = "{";
    std::map<std::string, double> level;
    for (const Patch& p : s.patches()) {
        const bool bass = p.name.find("808") != std::string::npos || p.name.find("bass") != std::string::npos;
        const int middle = bass ? 36 : 60;
        const auto x = play(s, p.program, middle, 100, 48000, 96000);
        const double l = loud(x, 0, 28800);
        level[p.name] = l;
        double off = 0, seam = 0, spread = 0, peak = 0;
        const bool struck = std::any_of(std::begin(kStruck), std::end(kStruck), [&](const char* s) { return p.name == s; });
        for (int n = bass ? 24 : 42; n <= (bass ? 55 : 90); n += 3) {
            const auto y = play(s, p.program, n, 100, 120000, 144000);
            const double f = 440 * std::pow(2, (n - 69) / 12.0);
            // Vibrato and ensembles swing around the note; only the plain ones are held to a cent or two.
            if (n < 80 && p.name != "Vinyl") off = std::max(off, std::fabs(struck ? tone(y, 1200, 16000, f) : pitch(y, 14400, f)));
            spread = std::max(spread, std::fabs(loud(y, 0, 28800) - l));
            for (float v : y) peak = std::max<double>(peak, std::fabs(v));
            // A seam is a jump that the sound around it doesn't make.
            for (int at = 24064; at + 1024 < 110000; at += 512) {
                double usual = 0, most = 0;
                for (int i = at; i < at + 1024; ++i) { const double d = std::fabs(y[2 * i] - 2.0 * y[2 * i - 2] + y[2 * i - 4]); usual += d * d / 1024; most = std::max(most, d); }
                if (usual > 1e-13) seam = std::max(seam, most / std::sqrt(usual));
            }
        }
        const auto soft = play(s, p.program, middle, 40, 48000, 96000);
        if (!json) std::printf("%-13s %6.1f dB, soft %5.1f lower, keys within %4.1f dB, %4.1f cents off, corner %5.1f, peak %.2f, ends at %6.1f dB\n", p.name.c_str(), l, l - loud(soft, 0, 28800), spread, off, seam, peak, loud(x, 90000, 96000));
        if (off > (struck ? 30 : 9) || spread > 14) ++bad;  // a room, three players and a wooden key are no tuning fork
    }
    // An 808 that slides: struck once, on its way while the two notes overlap, there when they don't, and
    // two notes that don't touch are two notes.
    for (const Patch& p : s.patches()) if (p.name.rfind("Slide 808", 0) == 0) {
        auto line = [&](uint64_t off) { std::vector<float> x(2 * 96000); s.start(0, p.program, {{0, EventType::NoteOn, 0, 31, 110}, {24000, EventType::NoteOn, 0, 38, 110}, {off, EventType::NoteOff, 0, 31, 0}, {90000, EventType::NoteOff, 0, 38, 0}}, e); s.render(x.data(), 96000, e); return x; };
        const auto one = line(30000);
        const double before = std::fabs(pitch(one, 12000, 440 * std::pow(2, -38 / 12.0))), after = std::fabs(pitch(one, 40000, 440 * std::pow(2, -31 / 12.0))), half = tone(one, 26000, 2000, 440 * std::pow(2, -34.5 / 12.0));
        auto edge = [&](const std::vector<float>& x, int at) { double most = 0; for (int i = at; i < at + 600; ++i) most = std::max(most, static_cast<double>(std::fabs(x[2 * i] - x[2 * i - 2]))); return most; };
        std::vector<float> two(2 * 96000); s.start(0, p.program, {{0, EventType::NoteOn, 0, 31, 110}, {24000, EventType::NoteOff, 0, 31, 0}, {24000, EventType::NoteOn, 0, 38, 110}, {90000, EventType::NoteOff, 0, 38, 0}}, e); s.render(two.data(), 96000, e);
        const bool ok = before < 9 && after < 9 && std::fabs(half) < 60 && edge(two, 24000) > 1.5 * edge(one, 24000);
        if (!json) std::printf("%s: %.1f cents off before the slide, %.1f after, halfway %.0f; struck again %.1f times as hard without one\n", p.name.c_str(), before, after, half, edge(two, 24000) / edge(one, 24000));
        if (!ok) ++bad;
    }
    if (json) {
        // Next to a sound nothing is taken off.
        const double low = level["Pluck"];
        bool first = true;
        for (auto& [n, l] : level) { char b[96]; std::snprintf(b, sizeof b, "%s\"%s\": %d", first ? "" : ", ", n.c_str(), std::max(0, static_cast<int>(std::lround((l - low) * 10 / 0.4)))); out += b; first = false; }
        std::printf("%s}\n", out.c_str());
    }
    return bad;
}
