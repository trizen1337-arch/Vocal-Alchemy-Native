// What the checks of the effects share: one effect with its ports wired up, a
// make-believe voice, and rulers for level and pitch.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <random>
#include <string>
#include <vector>

#include "effects/BuiltinEffects.h"

namespace {
using V = std::vector<float>;
int gFailures = 0, gChecks = 0;
bool gVerbose = false;

__attribute__((format(printf, 2, 3))) bool check(bool ok, const char* fmt, ...) {
    ++gChecks;
    if (!ok) ++gFailures;
    if (!ok || gVerbose) {
        va_list ap;
        va_start(ap, fmt);
        printf("%s  ", ok ? "PASS" : "FAIL");
        vprintf(fmt, ap);
        printf("\n");
        va_end(ap);
    }
    return ok;
}
[[maybe_unused]] double db(double v) { return 20 * std::log10(v + 1e-12); }
double rms(const V& v, size_t a, size_t b) { double s = 0; for (size_t i = a; i < b; ++i) s += double(v[i]) * v[i]; return std::sqrt(s / std::max<size_t>(1, b - a)); }
[[maybe_unused]] double peak(const V& v, size_t a, size_t b) { float p = 0; for (size_t i = a; i < b; ++i) p = std::fmax(p, std::fabs(v[i])); return p; }

struct Ctl { unsigned long port; std::string name; float lo, hi, def; bool log, whole; };
std::vector<Ctl> controls(const LADSPA_Descriptor* d) {
    std::vector<Ctl> out;
    for (unsigned long p = 0; p < d->PortCount; ++p) {
        if (!LADSPA_IS_PORT_CONTROL(d->PortDescriptors[p]) || !LADSPA_IS_PORT_INPUT(d->PortDescriptors[p])) continue;
        const auto& h = d->PortRangeHints[p];
        const int hd = h.HintDescriptor;
        Ctl c{p, d->PortNames[p], h.LowerBound, h.UpperBound, 0, bool(LADSPA_IS_HINT_LOGARITHMIC(hd)), bool(LADSPA_IS_HINT_INTEGER(hd))};
        auto mix = [&](float t) { return c.log ? c.lo * std::pow(c.hi / c.lo, t) : c.lo + t * (c.hi - c.lo); };
        c.def = LADSPA_IS_HINT_DEFAULT_MINIMUM(hd) ? c.lo : LADSPA_IS_HINT_DEFAULT_LOW(hd) ? mix(.25f) : LADSPA_IS_HINT_DEFAULT_MIDDLE(hd) ? mix(.5f)
              : LADSPA_IS_HINT_DEFAULT_HIGH(hd) ? mix(.75f) : LADSPA_IS_HINT_DEFAULT_MAXIMUM(hd) ? c.hi : LADSPA_IS_HINT_DEFAULT_1(hd) ? 1.f
              : LADSPA_IS_HINT_DEFAULT_100(hd) ? 100.f : LADSPA_IS_HINT_DEFAULT_440(hd) ? 440.f : 0.f;
        if (c.whole) c.def = std::round(c.def);
        out.push_back(c);
    }
    return out;
}

// One effect with its ports wired up, stereo or a pair of mono ones.
struct Unit {
    const LADSPA_Descriptor* d;
    LADSPA_Handle h[2] = {};
    std::vector<LADSPA_Data> v;
    unsigned long in[2] = {}, out[2] = {};
    bool stereo;
    Unit(const LADSPA_Descriptor* desc, unsigned long rate) : d(desc), v(desc->PortCount, 0.0f) {
        int i = 0, o = 0;
        for (unsigned long p = 0; p < d->PortCount; ++p)
            if (LADSPA_IS_PORT_AUDIO(d->PortDescriptors[p])) (LADSPA_IS_PORT_INPUT(d->PortDescriptors[p]) ? in[i++ & 1] : out[o++ & 1]) = p;
        stereo = i == 2;
        for (int c = 0; c < (stereo ? 1 : 2); ++c) {
            h[c] = d->instantiate(d, rate);
            for (unsigned long p = 0; p < d->PortCount; ++p) if (LADSPA_IS_PORT_CONTROL(d->PortDescriptors[p])) d->connect_port(h[c], p, &v[p]);
        }
        for (const Ctl& c : controls(d)) v[c.port] = c.def;
    }
    ~Unit() { for (auto x : h) if (x) d->cleanup(x); }
    void activate() { for (auto x : h) if (x && d->activate) d->activate(x); }
    void run(const float* l, const float* r, float* ol, float* orr, size_t n, size_t block, int64_t song = -1) {
        for (size_t at = 0; at < n; at += block) {
            const size_t k = std::min(block, n - at);
            if (stereo) {
                d->connect_port(h[0], in[0], const_cast<float*>(l + at)); d->connect_port(h[0], in[1], const_cast<float*>(r + at));
                d->connect_port(h[0], out[0], ol + at); d->connect_port(h[0], out[1], orr + at);
                if (song >= 0 && pawFollowsSong(d)) pawSongPosition(d, h[0], song + static_cast<int64_t>(at));
                d->run(h[0], k);
            } else for (int c = 0; c < 2; ++c) {
                d->connect_port(h[c], in[0], const_cast<float*>((c ? r : l) + at)); d->connect_port(h[c], out[0], (c ? orr : ol) + at);
                d->run(h[c], k);
            }
        }
    }
};

// Something like a voice: a glottal buzz that glides through three vowels,
// hisses between them, and a breath of silence.
V voice(double rate, double seconds, double level) {
    std::mt19937 rng(5);
    std::normal_distribution<double> noise(0, 1);
    const double f[3][3] = {{700, 1220, 2600}, {300, 2300, 3000}, {450, 900, 2500}};
    V v(static_cast<size_t>(rate * seconds));
    double ph = 0, y1[3] = {}, y2[3] = {}, last = 0;
    for (size_t i = 0; i < v.size(); ++i) {
        const double t = i / rate, beat = std::fmod(t, 0.5) / 0.5;
        const int vowel = static_cast<int>(t / 0.5) % 3;
        const double hz = 130 * std::pow(2, (4 * std::sin(2 * M_PI * 0.4 * t) + 0.3 * std::sin(2 * M_PI * 5.2 * t)) / 12);
        ph += hz / rate;
        double pulse = 0;
        if (ph >= 1) { ph -= 1; pulse = 1; }
        double x = beat < 0.62 ? pulse * 8 : 0, y = 0;
        for (int k = 0; k < 3; ++k) {
            const double w = 2 * M_PI * f[vowel][k] / rate, r = std::exp(-M_PI * (60 + 30 * k) / rate);
            const double o = x * (1 - r) * 3 + 2 * r * std::cos(w) * y1[k] - r * r * y2[k];
            y2[k] = y1[k]; y1[k] = o; y += o * (k == 0 ? 1 : 0.6);
        }
        const double s = noise(rng), hiss = (s - last) * (beat > 0.66 && beat < 0.86 ? 0.12 : 0);
        last = s;
        v[i] = static_cast<float>(y + hiss);
    }
    const double k = std::pow(10, level / 20) / rms(v, 0, v.size());
    for (float& x : v) x = static_cast<float>(x * k);
    return v;
}
V hiss(double level, size_t n, int seed) { std::mt19937 g(seed); std::normal_distribution<float> d(0, static_cast<float>(std::pow(10, level / 20))); V v(n); for (float& x : v) x = d(g); return v; }
}  // namespace
