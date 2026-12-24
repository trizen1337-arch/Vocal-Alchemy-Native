// The same questions for every effect there is, new or old: does it stay whole
// at every setting, does a knob click when it is turned, does it end when the
// sound ends, does it sound the same every time and in every size of block, at
// every rate, does it ask for memory while it plays, and what does it cost.
// What each effect is meant to do on top of that is in effects_sanity.cpp.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <new>
#include <random>
#include <string>
#include <vector>

#include "EffectHost.h"
#include "fx_kit.h"
#include "effects/tap/VocalTapEffects.h"

static long gNews = 0;
void* operator new(size_t n) { ++gNews; if (void* p = std::malloc(n)) return p; throw std::bad_alloc(); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }

namespace {
V tone(double hz, double level, size_t n, double rate = 48000) { V v(n); const double a = std::pow(10, level / 20) * std::sqrt(2.0); for (size_t i = 0; i < n; ++i) v[i] = static_cast<float>(a * std::sin(2 * M_PI * hz * i / rate)); return v; }

// Everything over 6 kHz: a click is there, a low tone is not.
V topOf(const V& x) {
    V y = x;
    for (int pass = 0; pass < 4; ++pass) {
        const double w = 2 * M_PI * 6000 / 48000, c = std::cos(w), al = std::sin(w) / (2 * 0.707), a0 = 1 + al;
        const double b0 = (1 + c) / 2 / a0, b1 = -(1 + c) / a0, a1 = -2 * c / a0, a2 = (1 - al) / a0;
        double z1 = 0, z2 = 0;
        for (float& v : y) { const double o = b0 * v + z1; z1 = b1 * v - a1 * o + z2; z2 = b0 * v - a2 * o; v = static_cast<float>(o); }
    }
    return y;
}

struct Row { std::string name; double level = 0, lag = 0, cost = 0, click = -200, mono = 0, tilt = 0; std::string clickAt; };

Row audit(const LADSPA_Descriptor* d) {
    Row row;
    row.name = d->Label;
    const char* n = d->Label;
    const auto ctl = controls(d);
    const size_t half = 24000;
    const V sung = voice(48000, 4, -20), loud = voice(48000, 0.5, 0), flood = hiss(0, half, 3);
    V kick(half, 0.0f); kick[100] = 1.0f; for (size_t i = half / 2; i < half; ++i) kick[i] = 0.6f;  // a tick, then an offset
    V l(half), r(half);

    // Every knob at both ends, all at either end, and forty mixtures.
    std::vector<std::vector<float>> settings;
    std::vector<float> base; for (auto& c : ctl) base.push_back(c.def);
    for (size_t k = 0; k < ctl.size(); ++k) for (float x : {ctl[k].lo, ctl[k].hi}) { auto s = base; s[k] = x; settings.push_back(s); }
    { std::vector<float> a, b; for (auto& c : ctl) { a.push_back(c.lo); b.push_back(c.hi); } settings.push_back(a); settings.push_back(b); }
    std::mt19937 rng(17);
    for (int k = 0; k < 40; ++k) {
        std::vector<float> s;
        for (auto& c : ctl) {
            const float t = std::uniform_real_distribution<float>(0, 1)(rng), u = rng() % 4 == 0 ? std::round(t) : t;
            s.push_back(c.log ? c.lo * std::pow(c.hi / c.lo, u) : c.lo + u * (c.hi - c.lo));
            if (c.whole) s.back() = std::round(s.back());
        }
        settings.push_back(s);
    }
    double top = 0; bool whole = true;
    size_t worst = 0;
    for (size_t s = 0; s < settings.size(); ++s) {
        Unit u(d, 48000);
        for (size_t k = 0; k < ctl.size(); ++k) u.v[ctl[k].port] = settings[s][k];
        u.activate();
        for (const V* in : std::initializer_list<const V*>{&loud, &flood, &kick}) {
            u.run(in->data(), in->data(), l.data(), r.data(), half, 192);
            for (size_t i = 0; i < half; ++i) if (!std::isfinite(l[i]) || !std::isfinite(r[i])) whole = false;
            const double p = std::max(peak(l, 0, half), peak(r, 0, half));
            if (p > top) { top = p; worst = s; }
        }
    }
    std::string at; for (size_t k = 0; k < ctl.size(); ++k) at += (k ? " " : "") + std::to_string(settings[worst][k]).substr(0, 7);
    check(whole, "%s: every setting gives a sound and no garbage", n);
    // Full scale noise with every gain at its most: loud, but no runaway.
    check(top < 1000, "%s: at the wildest setting (%s) it peaks at %.1f", n, at.c_str(), top);

    // Ends when the sound ends, to nothing at all, and without slowing down.
    {
        Unit u(d, 48000);
        u.activate();
        const V in = hiss(-12, 48000, 9), quiet(48000, 0.0f);
        V a(48000), b(48000);
        u.run(in.data(), in.data(), a.data(), b.data(), 48000, 192);
        auto time = [&](int secs) { const auto t = std::chrono::steady_clock::now(); for (int s = 0; s < secs; ++s) u.run(quiet.data(), quiet.data(), a.data(), b.data(), 48000, 192); return std::chrono::duration<double>(std::chrono::steady_clock::now() - t).count() / secs; };
        // The best of three: somebody else may have wanted the processor meanwhile.
        const auto best = [&] { double t = 1e9; for (int k = 0; k < 3; ++k) t = std::min(t, time(1)); return t; };
        const double early = best();
        time(40);
        const double late = best(), left = std::max(peak(a, 0, 48000), peak(b, 0, 48000));
        check(left < 1e-9, "%s: silent %.0e after 46 s of silence", n, left);
        check(late < early * 2.5 + 0.0005, "%s: silence costs no more than sound (%.2f and %.2f ms a second)", n, 1000 * early, 1000 * late);
    }

    // The same again after a restart, in other blocks, and in place.
    {
        const size_t len = sung.size();
        V a(len), b(len), c(len), e(len);
        Unit u(d, 48000);
        u.activate(); u.run(sung.data(), sung.data(), a.data(), b.data(), len, 192);
        const long before = gNews;
        u.activate(); u.run(sung.data(), sung.data(), c.data(), e.data(), len, 192);
        const long after = gNews;
        double off = 0; for (size_t i = 0; i < len; ++i) off = std::max<double>(off, std::fabs(a[i] - c[i]) + std::fabs(b[i] - e[i]));
        check(off == 0, "%s: the same every time it starts (%.1e apart)", n, off);
        check(after == before, "%s: asks for no memory while it plays (%ld times)", n, after - before);
        for (size_t block : {32ul, 480ul, 1024ul, 101ul}) {
            Unit w(d, 48000);
            w.activate(); w.run(sung.data(), sung.data(), c.data(), e.data(), len, block);
            double dif = 0; for (size_t i = 0; i < len; ++i) dif += std::pow(double(a[i]) - c[i], 2);
            const double under = db(std::sqrt(dif / len)) - db(rms(a, 0, len));
            check(under < (block == 101 ? -30 : -60), "%s: blocks of %zu sound as blocks of 192 (%.0f dB apart)", n, block, under);
        }
        V x = sung, y = sung;
        Unit w(d, 48000);
        w.activate(); w.run(x.data(), y.data(), x.data(), y.data(), len, 192);
        off = 0; for (size_t i = 0; i < len; ++i) off = std::max<double>(off, std::fabs(a[i] - x[i]) + std::fabs(b[i] - y[i]));
        check(off == 0, "%s: in place is the same (%.1e apart)", n, off);

        row.level = db(std::sqrt((std::pow(rms(a, 0, len), 2) + std::pow(rms(b, 0, len), 2)) / 2)) - db(rms(sung, 0, len));
        row.tilt = db(rms(a, 0, len)) - db(rms(b, 0, len));
        V m(len); for (size_t i = 0; i < len; ++i) m[i] = 0.5f * (a[i] + b[i]);
        row.mono = db(rms(m, 0, len)) - db(std::sqrt((std::pow(rms(a, 0, len), 2) + std::pow(rms(b, 0, len), 2)) / 2));
        check(std::fabs(row.tilt) < 1.5, "%s: leans to no side (%+.1f dB)", n, row.tilt);
        check(row.mono > -3.6, "%s: holds up through one speaker (%.1f dB)", n, row.mono);

        // How late the voice is: the lag at which it looks most like itself.
        double best = -1; const size_t from = 48000, span = 9600;
        for (int lag = 0; lag < 2400; ++lag) {
            double xy = 0, yy = 1e-9; for (size_t i = from; i < from + span; i += 2) { xy += double(m[i + lag]) * sung[i]; yy += double(m[i + lag]) * m[i + lag]; }
            if (xy / std::sqrt(yy) > best * 1.0005) { best = xy / std::sqrt(yy); row.lag = lag / 48.0; }
        }
    }

    // As loud at every rate.
    {
        double least = 1e9, most = -1e9;
        for (unsigned long rate : {44100ul, 48000ul, 96000ul}) {
            const V in = voice(static_cast<double>(rate), 4, -20);
            V a(in.size()), b(in.size());
            Unit u(d, rate);
            u.activate(); u.run(in.data(), in.data(), a.data(), b.data(), in.size(), 192);
            const double v = db(rms(a, 0, a.size())) - db(rms(in, 0, in.size()));
            least = std::min(least, v); most = std::max(most, v);
        }
        check(most - least < 1.0, "%s: as loud at 44.1, 48 and 96 kHz (%.2f dB apart)", n, most - least);
    }

    // The fastest of a few rounds: what it costs, as a share of one core here.
    {
        const V in = voice(48000, 4, -14);
        V a(in.size()), b(in.size());
        Unit u(d, 48000);
        u.activate();
        double best = 1e9;
        for (int k = 0; k < 3; ++k) {
            const auto t = std::chrono::steady_clock::now();
            u.run(in.data(), in.data(), a.data(), b.data(), in.size(), 192);
            best = std::min(best, std::chrono::duration<double>(std::chrono::steady_clock::now() - t).count());
        }
        row.cost = 100 * best / (in.size() / 48000.0);
        check(row.cost < 4, "%s: takes %.2f%% of a core here", n, row.cost);
    }
    return row;
}

// Every knob jumped to both ends under a held low tone, through the app's own
// chain with its smoothing: what comes up over 6 kHz while it moves and wasn't
// there before or after is a click.
void clicks(const LADSPA_Descriptor* d, const std::string& id, Row& row) {
    const auto ctl = controls(d);
    const size_t n = 48000;
    const V in = tone(110, -14, 3 * n);
    std::vector<float> base; for (auto& c : ctl) base.push_back(c.def);
    for (size_t k = 0; k < ctl.size(); ++k) for (int way = 0; way < 2; ++way) {
        auto start = base;
        start[k] = way ? ctl[k].hi : ctl[k].lo;
        std::unique_ptr<EffectChain> ch(EffectHost::instance().buildChain({id}, {start}, {0}, {1.0f}, 48000, 192));
        if (!ch || ch->unitCount() != 1) { check(false, "%s: builds", d->Label); return; }
        V s(2 * in.size()), out(in.size());
        for (size_t i = 0; i < in.size(); ++i) s[2 * i] = s[2 * i + 1] = in[i];
        for (size_t at = 0; at < in.size(); at += 192) {
            // Not on a zero crossing or a round number of anything.
            if (at / 192 == 257) ch->setControl(0, k, way ? ctl[k].lo : ctl[k].hi);
            ch->process(&s[2 * at], static_cast<int>(std::min<size_t>(192, in.size() - at)), static_cast<int64_t>(at));
        }
        for (size_t i = 0; i < in.size(); ++i) out[i] = s[2 * i];
        const V t = topOf(out);
        const size_t move = 257 * 192;
        double before = 0, after = 0, during = 0;
        for (size_t i = move - 24000; i < move; i += 240) before = std::max(before, peak(t, i, i + 240));
        for (size_t i = move; i < move + 24000; i += 240) during = std::max(during, peak(t, i, i + 240));
        for (size_t i = move + 48000; i < move + 72000; i += 240) after = std::max(after, peak(t, i, i + 240));
        const double over = db(during) - std::max({db(before) + 6, db(after) + 6, -200.0});
        const double heard = over > 0 ? db(during) : -200;  // more than twice what is there anyway
        if (heard > row.click) { row.click = heard; row.clickAt = ctl[k].name + (way ? " down" : " up"); }
        check(heard < -50, "%s: turning %s all the way %s clicks at %.0f dBFS", d->Label, ctl[k].name.c_str(), way ? "down" : "up", heard);
    }
}
}  // namespace

int main(int argc, char** argv) {
    std::string only;
    for (int i = 1; i < argc; ++i) if (std::string(argv[i]) == "-v") gVerbose = true; else only = argv[i];
    EffectHost::instance().scan("");
    std::vector<Row> rows;
    auto one = [&](const LADSPA_Descriptor* d) {
        if (!only.empty() && std::string(d->Label).find(only) == std::string::npos) return;
        Row r = audit(d);
        clicks(d, std::string("builtin:") + d->Label, r);
        rows.push_back(r);
    };
    for (unsigned long i = 0; i < kPawBuiltinCount; ++i) one(pawBuiltinDescriptor(i));
    for (unsigned long i = 0; i < kVocalTapCount; ++i) one(vaVocalTapDescriptor(i));
    printf("\n%-18s %8s %8s %8s %8s   %s\n", "effect", "level dB", "late ms", "mono dB", "core %", "loudest click");
    for (const Row& r : rows)
        printf("%-18s %+8.1f %8.1f %8.1f %8.2f   %s\n", r.name.c_str(), r.level, r.lag, r.mono, r.cost,
               r.click > -120 ? (std::to_string(static_cast<int>(r.click)) + " dBFS, " + r.clickAt).c_str() : "none");
    printf("\n%zu effects, %d checks, %d failed\n", rows.size(), gChecks, gFailures);
    return gFailures ? 1 : 0;
}
