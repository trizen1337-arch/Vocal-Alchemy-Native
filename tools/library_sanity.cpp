// The effects library, effect by effect: does each one do what it says, in
// numbers. What every effect has to get right is in effect_audit.cpp.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include <complex>
#include <cstring>

#include "fx_kit.h"

namespace {
const double kR = 48000;
using Set = std::vector<std::pair<unsigned long, float>>;

const LADSPA_Descriptor* named(const char* label) {
    for (unsigned long i = 0; i < kPawBuiltinCount; ++i) if (!std::strcmp(pawBuiltinDescriptor(i)->Label, label)) return pawBuiltinDescriptor(i);
    printf("FAIL  there is no %s\n", label);
    std::exit(1);
}
struct Two { V l, r; };
Two through(const char* label, const Set& set, const V& l, const V& r, int64_t song = -1, float* says = nullptr, unsigned long port = 0) {
    Unit u(named(label), 48000);
    for (auto& [p, v] : set) u.v[p] = v;
    u.activate();
    Two out{V(l.size()), V(l.size())};
    u.run(l.data(), r.data(), out.l.data(), out.r.data(), l.size(), 192, song);
    if (says) *says = u.v[port];
    return out;
}
V through(const char* label, const Set& set, const V& in, int64_t song = -1) { return through(label, set, in, in, song).l; }

// How much of one frequency there is between two places, as its amplitude.
double part(const V& v, double hz, size_t a, size_t b) {
    std::complex<double> s = 0; double w = 0;
    for (size_t i = a; i < b; ++i) { const double h = 0.5 - 0.5 * std::cos(2 * M_PI * (i - a) / (b - a)); s += h * v[i] * std::polar(1.0, -2 * M_PI * hz * i / kR); w += h; }
    return 2 * std::abs(s) / w;
}
V sine(double hz, double peakDb, double secs) { V v(static_cast<size_t>(secs * kR)); const double a = std::pow(10, peakDb / 20); for (size_t i = 0; i < v.size(); ++i) v[i] = static_cast<float>(a * std::sin(2 * M_PI * hz * i / kR)); return v; }
// What an effect that stands still does to one frequency, in dB.
double at(const char* label, const Set& set, double hz, double level = -20) { const V x = sine(hz, level, 1.0); return db(part(through(label, set, x), hz, 24000, 48000)) - level; }
double apart(const V& a, const V& b) { double m = 0; for (size_t i = 0; i < a.size(); ++i) m = std::max<double>(m, std::fabs(a[i] - b[i])); return m; }
V click(size_t n, size_t where = 0) { V v(n, 0.0f); v[where] = 1.0f; return v; }

// The energy above 'hz' or below it, by a steep cut there and back.
V band(V x, double lo, double hi) {
    for (int way = 0; way < 2; ++way) {
        for (int kind = 0; kind < 2; ++kind) for (int pass = 0; pass < 3; ++pass) {
            const double hz = kind ? hi : lo;
            if (hz <= 0 || hz >= 0.49 * kR) continue;
            const double w = 2 * M_PI * hz / kR, c = std::cos(w), al = std::sin(w) / (2 * 0.707), a0 = 1 + al, one = kind ? 1 - c : 1 + c;
            const double b0 = one / 2 / a0, b1 = (kind ? one : -one) / a0, a1 = -2 * c / a0, a2 = (1 - al) / a0;
            double z1 = 0, z2 = 0;
            for (float& v : x) { const double o = b0 * v + z1; z1 = b1 * v - a1 * o + z2; z2 = b0 * v - a2 * o; v = static_cast<float>(o); }
        }
        std::reverse(x.begin(), x.end());
    }
    return x;
}
// Seconds for a tail to fall by 60 dB, from the slope between -5 and -30 dB.
double fall(const V& tail) {
    std::vector<double> e(tail.size() + 1, 0.0);
    for (size_t i = tail.size(); i-- > 0;) e[i] = e[i + 1] + double(tail[i]) * tail[i];
    size_t a = 0, b = 0;
    while (a < tail.size() && 10 * std::log10(e[a] / e[0]) > -5) ++a;
    b = a;
    while (b < tail.size() && 10 * std::log10(e[b] / e[0]) > -30) ++b;
    return (b - a) / kR * 60.0 / 25.0;
}
// The note between two places, in Hz: where a wave best matches itself later.
double pitch(const V& v, size_t a, size_t b, double lo = 60, double hi = 900) {
    const int least = static_cast<int>(kR / hi), most = static_cast<int>(kR / lo);
    std::vector<double> c(most + 2);
    double top = 0;
    for (int k = least - 1; k <= most + 1; ++k) {
        double xy = 0, xx = 1e-12, yy = 1e-12;
        for (size_t i = a; i + k < b; ++i) { xy += double(v[i]) * v[i + k]; xx += double(v[i]) * v[i]; yy += double(v[i + k]) * v[i + k]; }
        c[k] = xy / std::sqrt(xx * yy);
        if (k > least && k <= most) top = std::max(top, c[k]);
    }
    for (int k = least; k <= most; ++k) if (c[k] > 0.93 * top && c[k] >= c[k - 1] && c[k] >= c[k + 1]) {
        const double d = 0.5 * (c[k - 1] - c[k + 1]) / (c[k - 1] - 2 * c[k] + c[k + 1]);
        return kR / (k + d);
    }
    return 0;
}
double cents(double a, double b) { return a > 0 && b > 0 ? 1200 * std::log2(a / b) : 1e9; }
// A held vowel on one note.
V vowel(double hz, double secs, double level, double f1 = 700, double f2 = 1220) {
    V v(static_cast<size_t>(secs * kR));
    const double f[3] = {f1, f2, 2600};
    double ph = 0, carry = 0, y1[3] = {}, y2[3] = {};
    for (size_t i = 0; i < v.size(); ++i) {
        ph += hz / kR;
        double x = carry, y = 0;
        carry = 0;
        // Placed between the samples, or the note itself would be rough.
        if (ph >= 1) { ph -= 1; const double late = ph / (hz / kR); x += 1 - late; carry = late; }
        for (int k = 0; k < 3; ++k) {
            const double w = 2 * M_PI * f[k] / kR, r = std::exp(-M_PI * (60 + 30 * k) / kR);
            const double o = x * (1 - r) * 3 + 2 * r * std::cos(w) * y1[k] - r * r * y2[k];
            y2[k] = y1[k]; y1[k] = o; y += o * (k == 0 ? 1 : 0.6);
        }
        v[i] = static_cast<float>(y);
    }
    const double g = std::pow(10, level / 20) / rms(v, 0, v.size());
    for (float& x : v) x = static_cast<float>(x * g);
    return v;
}

// ---- dynamics ---------------------------------------------------------------
void fast() {
    enum { kIn, kOut, kAttack, kRelease, kRatio, kHolding };
    // Level in, level out, against the curve on paper.
    double worst = 0;
    for (float ratio : {2.0f, 4.0f, 12.0f}) for (double level : {-40.0, -26.0, -20.0, -14.0, -8.0, -2.0}) {
        const V y = through("paw_fet", {{kIn, 12}, {kOut, 0}, {kAttack, 0.02f}, {kRelease, 1100}, {kRatio, ratio}}, sine(1000, level, 1.5));
        const double x = level + 12, over = x + 10, k = 1 - 1 / ratio;
        const double want = x - k * (over < -3 ? 0 : over > 3 ? over : (over + 3) * (over + 3) / 12);
        worst = std::max(worst, std::fabs(db(peak(y, 48000, 72000)) - want));
    }
    check(worst < 0.3, "fast compressor: on its curve at 2, 4 and 12:1 within %.2f dB", worst);
    // From quiet to loud: how soon it has two thirds of the way behind it.
    V x = sine(5000, -40, 0.5); const V loud = sine(5000, -2, 0.5); x.insert(x.end(), loud.begin(), loud.end());
    std::string times;
    bool ok = true;
    for (float ms : {0.02f, 0.3f, 2.0f}) {
        const V y = through("paw_fet", {{kIn, 12}, {kOut, 0}, {kAttack, ms}, {kRelease, 300}, {kRatio, 8}}, x);
        const double end = peak(y, 46000, 48000), start = 0.794 * std::pow(10, 12 / 20.0);
        size_t i = 24000; const double line = std::pow(10, (db(start) + (db(end) - db(start)) * 0.632) / 20);
        for (; i < 48000; ++i) { double p = peak(y, i, i + 10); if (p < line) break; }
        const double took = (i - 24000) / 48.0;
        ok = ok && took < ms * 2.0 + 0.35 && took > ms * 0.6 - 0.05;
        times += std::to_string(took).substr(0, 5) + " ";
    }
    check(ok, "fast compressor: catches in %sms, set to 0.02, 0.3 and 2", times.c_str());
    float says = 0;
    const V l = sine(1000, -2, 1);
    through("paw_fet", {{kIn, 12}, {kAttack, 0.02f}, {kRatio, 4}}, l, l, -1, &says, kHolding);
    check(std::fabs(says - 15) < 0.4, "fast compressor: says it holds %.1f dB, and holds 15", says);
    const V soft = voice(48000, 1, -45);
    check(apart(through("paw_fet", {{kIn, 0}, {kOut, 0}}, soft), soft) < 1e-7, "fast compressor: leaves a quiet voice alone");
}

void bands() {
    enum { kF1, kF2, kLow, kMid, kHigh, kGl, kGm, kGh, kRatio };
    const Set rest = {{kF1, 200}, {kF2, 3000}, {kLow, 0}, {kMid, 0}, {kHigh, 0}, {kRatio, 4}};
    double off = 0; for (double hz = 25; hz < 20000; hz *= 1.3) off = std::max(off, std::fabs(at("paw_multiband", rest, hz)));
    check(off < 0.05, "multiband: doing nothing it is flat, %.3f dB at the worst", off);
    // Each band holds its own and leaves the others where they are.
    const double hz[3] = {70, 800, 9000};
    for (int b = 0; b < 3; ++b) {
        Set s = rest; s.push_back({static_cast<unsigned long>(kLow + b), -30});
        std::string said; bool ok = true;
        for (int k = 0; k < 3; ++k) { const double d = at("paw_multiband", s, hz[k], -10); ok = ok && (k == b ? std::fabs(d + 15) < 1.5 : std::fabs(d) < 0.7); said += std::to_string(d).substr(0, 5) + " "; }
        check(ok, "multiband: only band %d held down, 20 dB over at 4:1: %sdB", b + 1, said.c_str());
    }
}

void shape() {
    enum { kAttack, kSustain, kLevel };
    // Hits that start at once and ring for a while, loud ones and soft ones.
    auto hits = [](double level) { V v(96000); for (size_t i = 0; i < v.size(); ++i) { const double t = (i % 24000) / kR; v[i] = static_cast<float>(std::pow(10, level / 20) * std::exp(-t * 9) * std::min(1.0, t * 1000) * std::sin(2 * M_PI * 400 * t)); } return v; };
    auto front = [](const V& v) { double a = 0; for (int h = 1; h < 4; ++h) a += db(rms(v, h * 24000, h * 24000 + 480)) - db(rms(v, h * 24000 + 9600, h * 24000 + 14400)); return a / 3; };
    auto tail = [](const V& v) { double a = 0; for (int h = 1; h < 4; ++h) a += db(rms(v, h * 24000 + 12000, h * 24000 + 20000)); return a / 3; };
    const V x = hits(-6), soft = hits(-30);
    const double more = front(through("paw_shaper", {{kAttack, 100}}, x)) - front(x), less = front(through("paw_shaper", {{kAttack, -100}}, x)) - front(x);
    check(more > 5 && less < -5, "shaper: Attack brings the start of a hit forward by %.1f dB, or back by %.1f", more, -less);
    const double same = front(through("paw_shaper", {{kAttack, 100}}, soft)) - front(soft);
    check(std::fabs(more - same) < 0.5, "shaper: a soft hit as much as a loud one (%.1f and %.1f dB)", same, more);
    const double longer = tail(through("paw_shaper", {{kSustain, 100}}, x)) - tail(x), dry = tail(through("paw_shaper", {{kSustain, -100}}, x)) - tail(x);
    check(longer > 5 && dry < -5, "shaper: Sustain lifts what rings after by %.1f dB, or takes %.1f off", longer, -dry);
    check(apart(through("paw_shaper", {}, x), x) == 0, "shaper: at zero it is not there");
}

// ---- equalizer --------------------------------------------------------------
void picture() {
    enum { kCut, kLowHz, kLowDb, kF1, kG1, kQ1, kF2, kG2, kQ2, kF3, kG3, kQ3, kHighHz, kHighDb, kTop, kLevel };
    const V x = voice(48000, 1, -20);
    check(apart(through("paw_picture_eq", {}, x), x) == 0, "picture EQ: flat, it is not there");
    bool ok = true;
    for (int b = 0; b < 3; ++b) for (float hz : {150.0f, 1000.0f, 6000.0f}) for (float g : {-12.0f, 9.0f})
        ok = ok && std::fabs(at("paw_picture_eq", {{static_cast<unsigned long>(kF1 + 3 * b), hz}, {static_cast<unsigned long>(kG1 + 3 * b), g}, {static_cast<unsigned long>(kQ1 + 3 * b), 2}}, hz) - g) < 0.05;
    check(ok, "picture EQ: every bell has its height where it stands");
    const Set cut = {{kCut, 200}, {kTop, 5000}};
    check(std::fabs(at("paw_picture_eq", cut, 200) + 3) < 0.15 && std::fabs(at("paw_picture_eq", cut, 50) + 24) < 0.7, "picture EQ: low cut 3 dB down at its corner, 12 an octave under it (%.1f, %.1f)", at("paw_picture_eq", cut, 200), at("paw_picture_eq", cut, 50));
    check(std::fabs(at("paw_picture_eq", cut, 5000) + 3) < 0.15, "picture EQ: high cut 3 dB down at its corner (%.1f)", at("paw_picture_eq", cut, 5000));
    check(std::fabs(at("paw_picture_eq", {{kLowHz, 200}, {kLowDb, 6}}, 30) - 6) < 0.2 && std::fabs(at("paw_picture_eq", {{kHighHz, 6000}, {kHighDb, -8}}, 19000) + 8) < 0.3, "picture EQ: the shelves reach their height");
    Unit u(named("paw_picture_eq"), 48000); u.v[kG2] = 6; u.v[kF2] = 1000; u.activate();
    V a(x.size()), b(x.size()), seen(2048);
    u.run(x.data(), x.data(), a.data(), b.data(), x.size(), 192);
    pawScope(u.d, u.h[0], seen.data(), 2048);
    double dif = 0; for (int i = 0; i < 2048; ++i) dif = std::max<double>(dif, std::fabs(seen[i] - a[a.size() - 2048 + i]));
    check(dif < 1e-6, "picture EQ: the picture is of what comes out");
}

void fine() {
    const V x = voice(48000, 1, -20);
    check(apart(through("paw_eq15", {}, x), x) == 0, "fine EQ: flat, it is not there");
    const float hz[15] = {25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 16000};
    double off = 0, next = 0;
    for (unsigned long b = 0; b < 15; ++b) { off = std::max(off, std::fabs(at("paw_eq15", {{b, 6}}, hz[b]) - 6)); if (b) next = std::max(next, at("paw_eq15", {{b, 6}}, hz[b - 1])); }
    check(off < 0.05 && next < 2.5, "fine EQ: every band has its height (%.2f dB off) and leaves the next one at %.1f of 6", off, next);
}

void loudest() {
    enum { kDrive, kCeiling, kClip, kHolding };
    // Quiet, it is the gain it says, a millisecond and a half later.
    const V soft = voice(48000, 1, -40);
    const V y = through("paw_maximizer", {{kDrive, 12}, {kCeiling, -1}, {kClip, 50}}, soft);
    check(std::fabs(db(rms(y, 0, y.size())) + 28) < 0.05, "maximizer: a quiet voice comes out 12 dB up (%.2f)", db(rms(y, 0, y.size())) + 40);
    // Nothing over the ceiling, between the samples either: eight times finer.
    // Noise is held to the standard's own meter, in mastering_sanity.cpp.
    double most = 0;
    for (float clip : {0.0f, 50.0f, 100.0f}) for (int kind = 1; kind < 3; ++kind) {
        const V in = kind == 1 ? voice(48000, 1, -9) : sine(11025.0 / 1.01, 0, 1);
        const V z = through("paw_maximizer", {{kDrive, 12}, {kCeiling, -2}, {kClip, clip}}, in);
        for (size_t i = 2000; i + 32 < z.size(); ++i) for (int p = 0; p < 8; ++p) {
            double v = 0; for (int t = -15; t <= 16; ++t) { const double u = t - p / 8.0; v += z[i + t] * (std::fabs(u) < 1e-9 ? 1 : std::sin(M_PI * u) / (M_PI * u)) * (0.5 + 0.5 * std::cos(M_PI * u / 16.5)); }
            most = std::max(most, std::fabs(v));
        }
    }
    check(db(most) < -2 + 0.15, "maximizer: a voice and a high tone pushed 12 dB stay under -2 dB, at %.2f", db(most));
    // A held bass note is turned down and not bent, and what lies over it stays clean.
    V bass(192000); for (size_t i = 0; i < bass.size(); ++i) bass[i] = static_cast<float>(0.75 * std::sin(2 * M_PI * 50 * i / kR) + 0.06 * std::sin(2 * M_PI * 1510 * i / kR));
    auto dirt = [&](const char* fx, const Set& set) { const V z = through(fx, set, bass); double h = 0, s = 0; for (int k = 2; k < 12; ++k) h += std::pow(part(z, 50 * k, 96000, 192000), 2); for (int k : {50, 100, 150}) for (int w : {-1, 1}) s = std::max(s, part(z, 1510 + w * k, 96000, 192000)); return std::make_pair(db(std::sqrt(h) / part(z, 50, 96000, 192000)), db(s / part(z, 1510, 96000, 192000))); };
    const auto none = dirt("paw_maximizer", {{kDrive, 8}, {kCeiling, -1}, {kClip, 0}}), half = dirt("paw_maximizer", {{kDrive, 8}, {kCeiling, -1}, {kClip, 50}}), old = dirt("paw_tplimiter", {{0, -9}, {1, -1}, {2, 100}});
    check(none.first < -50 && none.second < -50 && half.first < -40, "maximizer: pushed 8 dB a held bass has overtones at %.0f dB, %.0f with Clip at 50 (the clean limiter: %.0f)", none.first, half.first, old.first);
    float says = 0;
    const V loud = sine(1000, -1, 2);
    through("paw_maximizer", {{kDrive, 6}, {kCeiling, -1}, {kClip, 0}}, loud, loud, -1, &says, kHolding);
    check(std::fabs(says - 6) < 0.7, "maximizer: says it holds %.1f dB, and holds 6", says);
}

// ---- reverbs ----------------------------------------------------------------
void tails() {
    enum { kDecay, kPre, kLowCut, kHighCut, kWidth, kMix };
    for (float want : {0.6f, 1.5f, 4.0f, 8.0f}) {
        const Two t = through("paw_plate", {{kDecay, want}, {kPre, 0}, {kLowCut, 20}, {kHighCut, 20000}, {kWidth, 100}, {kMix, 100}}, click(480000), click(480000));
        const double got = fall(band(t.l, 400, 2000));
        check(std::fabs(got / want - 1) < (want < 1 ? 0.25 : 0.15), "plate: %.1f s of decay takes %.2f", want, got);
    }
    // Dense at once: past the first 50 ms there are no holes in it, and it has
    // no tone of its own.
    const Set wet = {{kDecay, 2}, {kPre, 0}, {kLowCut, 20}, {kHighCut, 20000}, {kWidth, 100}, {kMix, 100}};
    const Two t = through("paw_plate", wet, click(96000), click(96000));
    double fourth = 0, second = 0; for (size_t i = 4800; i < 24000; ++i) { const double v = t.l[i] * std::exp((i - 4800) / kR * 6.9 / 2); second += v * v; fourth += v * v * v * v; }
    const double crest = fourth / 19200 / std::pow(second / 19200, 2);
    check(crest < 4.5, "plate: as dense as noise after 0.1 s (%.1f, noise has 3)", crest);
    double both = 0, ll = 0, rr = 0; for (size_t i = 0; i < 48000; ++i) { both += double(t.l[i]) * t.r[i]; ll += double(t.l[i]) * t.l[i]; rr += double(t.r[i]) * t.r[i]; }
    check(std::fabs(both / std::sqrt(ll * rr)) < 0.25, "plate: the two sides differ (%.2f alike)", both / std::sqrt(ll * rr));
    check(std::fabs(10 * std::log10(ll / rr)) < 1, "plate: as loud left as right (%.1f dB)", 10 * std::log10(ll / rr));
    double least = 1e9, most = -1e9;
    for (int k = 0; k < 6; ++k) { const double hz = 125 * std::pow(2, k); const V b = band(t.l, hz / 1.41, hz * 1.41); const double e = db(rms(b, 0, 96000)) - 10 * std::log10(hz); least = std::min(least, e); most = std::max(most, e); }
    check(most - least < 5, "plate: no colour of its own, %.1f dB between octaves", most - least);
    auto first = [](const V& v) { const double p = peak(v, 0, v.size()); size_t i = 0; while (std::fabs(v[i]) < 0.1 * p) ++i; return i / 48.0; };
    Set later = wet; later[1].second = 80;
    const double wait = first(through("paw_plate", later, click(96000))) - first(t.l);
    check(std::fabs(wait - 80) < 1, "plate: 80 ms of pre-delay is %.1f", wait);
    Set thin = wet; thin[2].second = 500; thin[3].second = 3000;
    const V slim = through("paw_plate", thin, click(96000));
    check(db(rms(band(slim, 60, 200), 0, 96000)) - db(rms(band(t.l, 60, 200), 0, 96000)) < -12, "plate: Low cut keeps the lows out");
    check(db(rms(band(slim, 8000, 20000), 0, 96000)) - db(rms(band(t.l, 8000, 20000), 0, 96000)) < -12, "plate: High cut takes the top off");

    // The shimmer: an octave more on top of what was sung, and only with Shine.
    enum { sDecay, sShine, sTone, sMix };
    V note = sine(440, -12, 1.0); note.resize(288000, 0.0f);
    for (size_t i = 0; i < 48000; ++i) note[i] *= static_cast<float>(std::pow(std::sin(M_PI * i / 48000), 2));  // no tick at its end
    auto up = [&](float shine) { const V y = through("paw_shimmer", {{sDecay, 5}, {sShine, shine}, {sTone, 12000}, {sMix, 100}}, note); return db(part(y, 880, 60000, 120000)) - db(part(y, 440, 60000, 120000)); };
    const double with = up(80), without = up(0);
    check(with > -12 && without < -60, "shimmer: the octave above is %.0f dB against the note, %.0f without Shine", with, without);
    for (float shine : {0.0f, 100.0f}) {
        const V y = through("paw_shimmer", {{sDecay, 15}, {sShine, shine}, {sTone, 16000}, {sMix, 100}}, hiss(-10, 960000, 4));
        const double early = db(rms(y, 192000, 288000)), late = db(rms(y, 864000, 960000));
        check(late < early + 3 && late < 0, "shimmer: never runs away, %.1f dB after 5 s and %.1f after 19", early, late);
    }

    // The spring: the highs arrive after the lows on each round, and it dies as long as it says.
    for (float want : {1.0f, 3.0f}) {
        const V y = through("paw_spring", {{0, want}, {1, 8000}, {2, 100}}, click(288000));
        const double got = fall(band(y, 300, 1500));
        check(std::fabs(got / want - 1) < 0.3, "spring: %.1f s of decay takes %.2f", want, got);
    }
    const V s = through("paw_spring", {{0, 2}, {1, 8000}, {2, 100}}, click(48000));
    auto when = [&](double lo, double hi) { const V b = band(s, lo, hi); size_t at = 0; for (size_t i = 0; i < 2300; ++i) if (std::fabs(b[i]) > std::fabs(b[at])) at = i; return at / 48.0; };
    check(when(3500, 5000) > when(400, 700) + 4, "spring: drips, 4 kHz comes %.0f ms after 500 Hz", when(3500, 5000) - when(400, 700));
}

// ---- movement ---------------------------------------------------------------
void moves() {
    // The flanger's comb: standing still, its teeth are where the delay puts them.
    enum { kHz, kDepth, kBack, kMix };
    const V white = hiss(-20, 96000, 6);
    double deep = 0, high = -99; for (double hz = 200; hz < 1500; hz += 4) { const V y = through("paw_flanger", {{kHz, 1}, {kDepth, 0}, {kBack, 0}, {kMix, 100}}, sine(hz, -20, 0.3)); const double g = db(rms(y, 7200, 14400)) + 23; deep = std::min(deep, g); high = std::max(high, g); }
    check(deep < -12 && high < 4, "flanger: teeth %.0f dB deep, peaks %.1f dB high", deep, high);
    for (const char* fx : {"paw_flanger", "paw_moving_filter", "paw_vibrato"}) {
        const unsigned long speed = std::strcmp(fx, "paw_moving_filter") ? 0 : 2;
        const V x = voice(48000, 4, -20);
        const V whole = through(fx, {{speed, 0.7f}}, x, 0);
        const V half(x.begin() + 96000, x.end()), again = through(fx, {{speed, 0.7f}}, half, 96000);
        double dif = 0, all = 0; for (size_t i = 24000; i < again.size(); ++i) { dif += std::pow(again[i] - whole[96000 + i], 2); all += std::pow(whole[96000 + i], 2); }
        check(10 * std::log10(dif / all) < -40, "%s: at the same place in the song it is in the same place (%.0f dB apart)", fx, 10 * std::log10(dif / all));
    }

    // The vibrato bends as far as it says, both ways.
    for (float c : {20.0f, 50.0f, 100.0f}) for (float hz : {0.5f, 5.0f}) {
        const V y = through("paw_vibrato", {{0, hz}, {1, c}}, sine(1000, -12, 5), 0);
        double lo = 1e9, hi = -1e9;
        double last = -1; std::vector<double> period;
        for (size_t i = 24001; i < y.size(); ++i) if (y[i - 1] < 0 && y[i] >= 0) { const double t = i - 1 + y[i - 1] / double(y[i - 1] - y[i]); if (last > 0) period.push_back(t - last); last = t; }
        for (size_t i = 5; i + 5 < period.size(); ++i) { double p = 0; for (int k = -5; k <= 5; ++k) p += period[i + k]; const double k = cents(kR / (p / 11), 1000); lo = std::min(lo, k); hi = std::max(hi, k); }
        check(std::fabs(hi - c) < 0.09 * c + 1 && std::fabs(lo + c) < 0.09 * c + 1, "vibrato: set to %.0f cents at %.1f Hz it goes %+.0f and %+.0f", c, hz, hi, lo);
    }

    // The filter that moves: shut at From, open at To; a wah opens on the voice.
    enum { mFollow, mType, mSpeed, mLow, mHigh, mQ, mSense };
    const Set slow = {{mSpeed, 0.5f}, {mLow, 300}, {mHigh, 6000}, {mQ, 0.71f}};
    const V y = through("paw_moving_filter", slow, sine(3000, -12, 4), 0);
    const double shut = db(peak(y, 95000, 97000)) + 12, open = db(peak(y, 47000, 49000)) + 12;  // the wave starts shut
    check(shut < -35 && open > -1.5, "moving filter: 3 kHz is %.0f dB shut and %.1f open", shut, open);
    auto wah = [&](double level) { return at("paw_moving_filter", {{mFollow, 1}, {mLow, 300}, {mHigh, 6000}, {mQ, 0.71f}, {mSense, 50}}, 2000, level); };
    check(wah(-50) < -25 && wah(-14) > -2, "moving filter: with the voice, %.0f dB on a whisper and %.1f sung out", wah(-50), wah(-14));
}

void beats() {
    const V one(192000, 0.5f);
    // Half a second a step, 40% of it open.
    const V g = through("paw_gater", {{0, 500}, {1, 40}, {2, 100}, {3, 5}}, one, 0);
    size_t open = 0; for (size_t i = 24000; i < 192000; ++i) open += g[i] > 0.25f;
    check(std::fabs(open / 168000.0 - 0.4) < 0.01, "gater: open %.1f%% of the time, set to 40", open / 1680.0);
    size_t rise = 48000 - 500; while (g[rise] < 0.25f) ++rise;
    check(std::fabs((rise - 48000.0) / 48 - 2.5) < 0.3, "gater: opens on the step, its 5 ms edge half way at %.1f ms", (rise - 48000.0) / 48);
    check(peak(g, 24000 + 12000, 24000 + 23000) == 0 && peak(g, 24000 + 480, 24000 + 9000) == 0.5, "gater: shut is shut and open is open");
    const V from = through("paw_gater", {{0, 500}, {1, 40}, {2, 100}, {3, 5}}, one, 1000000);
    size_t next = 1000; while (!(from[next - 1] < 0.25f && from[next] >= 0.25f)) ++next;
    check(std::fabs(std::fmod(1000000.0 + next, 24000) / 48 - 2.5) < 0.3, "gater: started anywhere it keeps the song's step");

    const V p = through("paw_pumper", {{0, 500}, {1, 75}, {2, 60}}, one, 0);
    const double low = db(*std::min_element(p.begin() + 48000, p.begin() + 52000)) + 6.02, back = p[48000 + 24000 * 6 / 10 + 600] / 0.5;
    check(low < -9 && low > -12.1 && back > 0.99, "pumper: 75%% ducks by %.1f dB on the step and is back after 60%% of it (%.2f)", -low, back);

    // Backwards: slice after slice, the wave of the one before, turned round.
    const V x = voice(48000, 4, -20);
    const V r = through("paw_reverser", {{0, 500}, {1, 100}}, x, 0);
    double worst = 0; for (int s = 1; s < 7; ++s) for (int i = 1000; i < 23000; ++i) worst = std::max<double>(worst, std::fabs(r[24000 * s + i] - x[24000 * s - i]));
    check(worst < 1e-6, "reverser: every slice comes back turned round, sample for sample (%.0e)", worst);
}

// ---- grit -------------------------------------------------------------------
void grit() {
    // Bits: what is left over is as loud as rounding makes it.
    for (float bits : {4.0f, 8.0f, 12.0f}) {
        const V x = sine(997, -0.5, 1), y = through("paw_crusher", {{0, bits}, {1, 48000}}, x);
        double e = 0; for (size_t i = 0; i < x.size(); ++i) e += std::pow(y[i] - x[i], 2);
        const double got = 10 * std::log10(e / x.size()), want = db(std::pow(2, 1 - bits) / std::sqrt(12));
        check(std::fabs(got - want) < 1, "crusher: %.0f bits leave noise at %.1f dB, on paper %.1f", bits, got, want);
    }
    const V low = through("paw_crusher", {{0, 16}, {1, 8000}}, sine(1000, -12, 1));
    check(std::fabs(db(part(low, 7000, 4800, 43200)) - db(part(low, 1000, 4800, 43200)) + 16.9) < 1.5, "crusher: at 8 kHz a 1 kHz tone has its image at 7 kHz, %.1f dB under it", db(part(low, 1000, 4800, 43200)) - db(part(low, 7000, 4800, 43200)));
    check(db(part(low, 1234, 4800, 43200)) < -75, "crusher: and nothing between that the machine didn't have (%.0f dB)", db(part(low, 1234, 4800, 43200)));

    // Tape: as loud, whatever the drive; odd overtones that grow with it; a top that wears off.
    const V x = voice(48000, 3, -18);
    double loudest = 0; std::string said;
    for (float d : {0.0f, 3.0f, 6.0f, 10.0f}) { const double g = db(rms(through("paw_tape", {{0, d}, {1, 0}}, x), 0, x.size())) - db(rms(x, 0, x.size())); loudest = std::max(loudest, std::fabs(g)); said += std::to_string(g).substr(0, 5) + " "; }
    check(loudest < 3, "tape: Drive 0, 3, 6, 10 change a voice's level by %sdB", said.c_str());
    auto third = [](float d) { const V y = through("paw_tape", {{0, d}, {1, 0}}, sine(500, -12, 1)); return db(part(y, 1500, 9600, 38400) / part(y, 500, 9600, 38400)); };
    check(third(1) < -30 && third(8) > -20 && third(4) > third(1), "tape: overtones at %.0f, %.0f and %.0f dB for Drive 1, 4 and 8", third(1), third(4), third(8));
    const double bright = at("paw_tape", {{0, 0}, {1, 0}}, 10000, -30), worn = at("paw_tape", {{0, 0}, {1, 100}}, 10000, -30);
    check(bright > -1.5 && worn < -10, "tape: 10 kHz %.1f dB on a new one, %.1f on a worn one", bright, worn);
    const V wob = through("paw_tape", {{0, 1}, {1, 0}, {2, 100}}, sine(1000, -12, 6));
    double lo = 1e9, hi = -1e9; for (size_t i = 48000; i + 4800 < wob.size(); i += 2400) { const double c = cents(pitch(wob, i, i + 2400, 700, 1300), 1000); lo = std::min(lo, c); hi = std::max(hi, c); }
    check(hi - lo > 6 && hi - lo < 60, "tape: Wobble sways the pitch between %+.0f and %+.0f cents", lo, hi);

    // The exciter makes a top out of what has none, and leaves the rest alone.
    enum { kFrom, kAmount, kColour };
    const V dull = band(voice(48000, 3, -18), 0, 5000);
    auto top = [&](const V& v) { return db(rms(band(v, 7000, 16000), 0, v.size())); };
    const V lifted = through("paw_exciter", {{kFrom, 2500}, {kAmount, 60}, {kColour, 60}}, dull);
    check(top(lifted) - top(dull) > 10, "exciter: %.0f dB more over 7 kHz for a voice that had none", top(lifted) - top(dull));
    check(std::fabs(db(rms(band(lifted, 80, 1000), 0, dull.size())) - db(rms(band(dull, 80, 1000), 0, dull.size()))) < 0.1, "exciter: the voice under it as it was");
    V half = dull; for (float& v : half) v *= 0.1f;
    const double soft = top(through("paw_exciter", {{kFrom, 2500}, {kAmount, 60}, {kColour, 60}}, half)) + 20;
    check(std::fabs(soft - top(lifted)) < 1.5, "exciter: as much on a soft voice as on a loud one (%.1f dB apart)", soft - top(lifted));
    check(apart(through("paw_exciter", {{kAmount, 0}}, dull), dull) == 0, "exciter: at 0%% it is not there");

    // The amp's speakers, by what they let through.
    enum { aGain, aBass, aMiddle, aTreble, aSpeaker, aLevel };
    auto speaker = [&](float s, double hz) { return at("paw_amp", {{aGain, 0}, {aBass, 0}, {aMiddle, 0}, {aTreble, 0}, {aSpeaker, s}}, hz, -40) - at("paw_amp", {{aGain, 0}, {aBass, 0}, {aMiddle, 0}, {aTreble, 0}, {aSpeaker, s}}, 1000, -40); };
    check(speaker(3, 150) < -20 && speaker(3, 6000) < -20 && speaker(3, 2000) > -4, "amp: the phone lets through 400 to 3000 Hz (150: %.0f, 2000: %.0f, 6000: %.0f dB)", speaker(3, 150), speaker(3, 2000), speaker(3, 6000));
    check(speaker(1, 12000) < -20 && speaker(2, 12000) < -20 && speaker(0, 12000) > -6, "amp: a guitar speaker has no top (combo %.0f, stack %.0f, none %.0f dB at 12 kHz)", speaker(1, 12000), speaker(2, 12000), speaker(0, 12000));
    double least = 1e9, most = -1e9; for (float gain = 0; gain <= 10; gain += 2.5f) { const double g = db(rms(through("paw_amp", {{aGain, gain}, {aSpeaker, 1}}, x), 0, x.size())) - db(rms(x, 0, x.size())); least = std::min(least, g); most = std::max(most, g); }
    check(most - least < 7 && most < 6, "amp: Gain is grit and not loudness, %+.1f to %+.1f dB", least, most);
    // What a loud high note leaves that is no overtone of it.
    for (const char* fx : {"paw_tape", "paw_amp"}) {
        const V y = through(fx, {{0, 5}, {std::strcmp(fx, "paw_amp") ? 1ul : 4ul, 0}}, sine(4100, -10, 1));
        double folded = 0; for (int h = 2; h < 60; ++h) { const double hz = std::fabs(std::remainder(4100.0 * h, 48000.0)); if (hz < 15000 && std::fabs(std::remainder(hz, 4100.0)) > 1) folded = std::max(folded, part(y, hz, 9600, 38400)); }
        check(db(folded / part(y, 4100, 9600, 38400)) < -45, "%s: a loud 4.1 kHz folds back at %.0f dB", fx, db(folded / part(y, 4100, 9600, 38400)));
    }
}

void wide() {
    enum { kWidth, kFill, kLow };
    const V a = voice(48000, 2, -20), b = hiss(-30, 96000, 8);
    V l(96000), r(96000); for (size_t i = 0; i < l.size(); ++i) { l[i] = a[i] + b[i]; r[i] = a[i] - b[i]; }
    auto side = [&](float w, float f, float low) { const Two t = through("paw_width", {{kWidth, w}, {kFill, f}, {kLow, low}}, l, r); V s(96000), m(96000); for (size_t i = 0; i < s.size(); ++i) { s[i] = 0.5f * (t.l[i] - t.r[i]); m[i] = 0.5f * (t.l[i] + t.r[i]); } return Two{s, m}; };
    check(peak(side(0, 0, 20).l, 0, 96000) == 0, "width: 0%% is mono");
    check(std::fabs(db(rms(side(200, 0, 20).l, 0, 96000)) - db(rms(b, 0, 96000)) - 6.02) < 0.01, "width: 200%% doubles the sides");
    check(apart(side(200, 100, 20).r, a) < 2e-7, "width: whatever it does, through one speaker the voice is what it was");
    const Two mono = through("paw_width", {{kWidth, 100}, {kFill, 100}, {kLow, 200}}, a, a);
    V s(96000); for (size_t i = 0; i < s.size(); ++i) s[i] = 0.5f * (mono.l[i] - mono.r[i]);
    const double much = db(rms(band(s, 400, 8000), 0, 96000)) - db(rms(band(a, 400, 8000), 0, 96000)), low = db(rms(band(s, 30, 80), 0, 96000)) - db(rms(band(a, 30, 80), 0, 96000));
    check(much > -5 && much < 0 && low < -25, "width: Fill makes sides out of one microphone, %.1f dB, and keeps the lows out of them (%.0f)", much, low);
}

// ---- voices -----------------------------------------------------------------
void voices() {
    // Every note from here to there, in tune, and the singer stays the singer.
    double off = 0; std::string said;
    for (double sung : {110.0, 165.0, 247.0, 392.0}) for (float semis : {-12.0f, -5.0f, -2.0f, 3.0f, 7.0f, 12.0f}) {
        const V y = through("paw_voice", {{0, semis}, {1, 0}}, vowel(sung, 1.5, -20));
        const double got = cents(pitch(y, 36000, 60000, 50, 1000), sung * std::pow(2, semis / 12));
        off = std::max(off, std::fabs(got));
    }
    check(off < 6, "voice: 24 shifts from 110 to 392 Hz land within %.1f cents", off);
    // Where the vowel's first two humps are: which harmonics stand out.
    auto hump = [](const V& v, double f0, double lo, double hi) { double m = 0, w = 0; for (int h = 1; h * f0 < 5000; ++h) if (h * f0 >= lo && h * f0 <= hi) { const double p = std::pow(part(v, h * f0, 24000, 60000), 2); m += p * h * f0; w += p; } return m / w; };
    const V in = vowel(110, 1.5, -20);
    const double was = hump(in, 110, 350, 1050);
    const V up = through("paw_voice", {{0, 5}, {1, 0}}, in), small = through("paw_voice", {{0, 0}, {1, 4}}, in), big = through("paw_voice", {{0, 0}, {1, -4}}, in);
    const double f = 110 * std::pow(2, 5 / 12.0), stays = hump(up, f, 350, 1050), goes = hump(small, 110, 450, 1500), down = hump(big, 110, 280, 850);
    check(std::fabs(12 * std::log2(stays / was)) < 2.0, "voice: five semitones up the vowel stays where it was (%.0f Hz, was %.0f)", stays, was);
    check(12 * std::log2(goes / was) > 2.2 && 12 * std::log2(down / was) < -2.2, "voice: a smaller singer's vowel is at %.0f Hz, a bigger one's at %.0f", goes, down);
    check(std::fabs(cents(pitch(small, 36000, 60000), 110)) < 6 && std::fabs(cents(pitch(big, 36000, 60000), 110)) < 6, "voice: another singer, the same note");
    double least = 1e9, most = -1e9; for (float s : {-12.0f, -5.0f, 0.0f, 5.0f, 12.0f}) { const V x = voice(48000, 3, -20); const double g = db(rms(through("paw_voice", {{0, s}}, x), 0, x.size())) + 20; least = std::min(least, g); most = std::max(most, g); }
    check(least > -2.5 && most < 2.5, "voice: as loud wherever it goes, %+.1f to %+.1f dB", least, most);

    // Harmonies: the scale's own thirds, in C major (0, 1 is major): C sings E, D sings F.
    enum { kKey, kScale, kFirst, kSecond, kLevel, kSpread };
    const double c = 130.813;
    struct Case { int sung, steps, want; };
    std::string wrong; int right = 0, all = 0;
    for (const Case& k : {Case{0, 2, 4}, Case{2, 2, 5}, Case{4, 2, 7}, Case{5, 2, 9}, Case{7, 2, 11}, Case{9, 2, 12}, Case{0, 4, 7}, Case{0, -2, -3}, Case{4, -7, -8}, Case{7, 7, 19}}) {
        const double hz = c * std::pow(2, k.sung / 12.0) * std::pow(2, 15 / 1200.0);  // sung a little sharp
        const V in2 = vowel(hz, 1.5, -20), y = through("paw_harmony", {{kKey, 0}, {kScale, 1}, {kFirst, static_cast<float>(k.steps)}, {kSecond, 0}, {kLevel, 6}, {kSpread, 0}}, in2);
        V alone(y.size()); for (size_t i = 0; i < y.size(); ++i) alone[i] = y[i] - in2[i];
        const double got = cents(pitch(alone, 36000, 60000, 50, 900), c * std::pow(2, k.want / 12.0));
        ++all; if (std::fabs(got) < 12) ++right; else wrong += " " + std::to_string(k.sung) + "+" + std::to_string(k.steps) + ":" + std::to_string(static_cast<int>(got));
    }
    check(right == all, "harmony: %d of %d in the key and in tune%s", right, all, wrong.c_str());
    const V x = voice(48000, 2, -20);
    check(apart(through("paw_harmony", {{kFirst, 0}, {kSecond, 0}}, x), x) == 0, "harmony: with no voices it is not there");
    const Two t = through("paw_harmony", {{kScale, 1}, {kFirst, 2}, {kSecond, -3}, {kLevel, 0}, {kSpread, 100}}, x, x);
    V a(x.size()), b(x.size()); for (size_t i = 0; i < x.size(); ++i) { a[i] = t.l[i] - x[i]; b[i] = t.r[i] - x[i]; }
    check(std::fabs(db(rms(a, 0, a.size())) + 20) < 3.5 && std::fabs(db(rms(b, 0, b.size())) + 20) < 3.5, "harmony: at 0 dB each voice is about as loud as the singer (%+.1f and %+.1f dB)", db(rms(a, 0, a.size())) + 20, db(rms(b, 0, b.size())) + 20);
}

// ---- one knob ---------------------------------------------------------------
void knobs() {
    const V x = voice(48000, 4, -20);
    auto gain = [&](const char* fx, float a, double lo, double hi) { return db(rms(band(through(fx, {{0, a}}, x), lo, hi), 0, x.size())) - db(rms(band(x, lo, hi), 0, x.size())); };
    auto range = [&](const V& v) { std::vector<double> r; for (size_t i = 0; i + 4800 < v.size(); i += 2400) { const double d = db(rms(v, i, i + 4800)); if (d > -60) r.push_back(d); } std::sort(r.begin(), r.end()); return r[r.size() * 9 / 10] - r[r.size() / 5]; };
    for (const char* fx : {"paw_brighter", "paw_bassy", "paw_clearer", "paw_punchy", "paw_leveller", "paw_roomy", "paw_dirty", "paw_toasty"}) {
        // Opto is a curve and never quite 1, so a hair is allowed.
        const V y = through(fx, {{0, 0}}, x);
        double e = 0; for (size_t i = 0; i < x.size(); ++i) e += std::pow(y[i] - x[i], 2);
        const double off = 10 * std::log10(e / x.size() + 1e-20) + 20;
        check(off < -55, "%s: at 0%% it is not there (%.0f dB)", fx, off);
        double least = 1e9, most = -1e9;
        for (float a : {25.0f, 50.0f, 75.0f, 100.0f}) { const double g = gain(fx, a, 0, 24000); least = std::min(least, g); most = std::max(most, g); }
        check(least > -3 && most < 3, "%s: turned up it is not just louder, %+.1f to %+.1f dB", fx, least, most);
    }
    check(gain("paw_brighter", 100, 5000, 16000) > 6 && std::fabs(gain("paw_brighter", 100, 80, 250)) < 1.5, "brighter: %.1f dB on the top", gain("paw_brighter", 100, 5000, 16000));
    check(gain("paw_bassy", 100, 60, 180) > 4 && gain("paw_bassy", 100, 5000, 16000) < 1.5, "bassy: %.1f dB on the lows", gain("paw_bassy", 100, 60, 180));
    check(gain("paw_clearer", 100, 2500, 6000) - gain("paw_clearer", 100, 150, 500) > 4, "clearer: the words %.1f dB over the mud", gain("paw_clearer", 100, 2500, 6000) - gain("paw_clearer", 100, 150, 500));
    V uneven = x; for (size_t i = 0; i < x.size(); ++i) if ((i / 24000) % 2) uneven[i] *= 0.25f;
    const double before = range(uneven), after = range(through("paw_leveller", {{0, 100}}, uneven));
    check(before - after > 5, "leveller: words 12 dB apart are %.1f dB closer", before - after);
    V word = vowel(165, 0.5, -20); word.resize(72000, 0.0f);
    const double room = db(rms(through("paw_roomy", {{0, 100}}, word), 24000 + 4800, 24000 + 14400)) + 20;
    check(room > -20 && room < -4, "roomy: a word is followed by its room, %.0f dB under it after 0.1 s", room);
    auto dirt = [](const char* fx, float a) { const V y = through(fx, {{0, a}}, sine(300, -12, 1)); return db(part(y, 900, 9600, 38400) / part(y, 300, 9600, 38400)); };
    check(dirt("paw_dirty", 100) > -14 && dirt("paw_dirty", 100) > dirt("paw_dirty", 30) + 4, "dirty: overtones from %.0f to %.0f dB", dirt("paw_dirty", 30), dirt("paw_dirty", 100));
    check(dirt("paw_toasty", 100) > -26 && dirt("paw_toasty", 100) < -10, "toasty: warm and not broken, overtones at %.0f dB", dirt("paw_toasty", 100));
}
}  // namespace

int main(int argc, char** argv) {
    gVerbose = true;
    const std::vector<std::pair<const char*, void (*)()>> all = {{"fast", fast}, {"bands", bands}, {"shape", shape}, {"picture", picture}, {"fine", fine}, {"loudest", loudest}, {"tails", tails}, {"moves", moves}, {"beats", beats}, {"grit", grit}, {"wide", wide}, {"voices", voices}, {"knobs", knobs}};
    for (auto& [name, test] : all) if (argc < 2 || !std::strcmp(argv[1], name)) test();
    printf("\n%d checks, %d failed\n", gChecks, gFailures);
    return gFailures ? 1 : 0;
}
