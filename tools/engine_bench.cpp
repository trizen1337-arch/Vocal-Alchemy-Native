// How much of one processor the sound takes: every effect alone, the vocal
// racks, and the mixer, in bursts as long as a phone asks for. For comparing
// two versions of the engine on one machine; it checks nothing.
//   tools/engine_bench.sh [other source folder]
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <memory>
#include <string>
#include <vector>

#include "EffectHost.h"
#include "MixGraph.h"

constexpr int kRate = 48000, kBurst = 192, kSeconds = 6;

struct Fx { std::string id; std::vector<float> values; float mix = 1; };

static std::vector<float> voice() {
    std::vector<float> x(2 * kRate * kSeconds);
    unsigned seed = 1;
    for (int i = 0; i < kRate * kSeconds; ++i) {
        const double t = i / double(kRate), s = std::fmod(t, 0.25) / 0.25;
        const double on = std::fmod(t, 2.0) < 1.7 ? std::min(1.0, s / 0.06) * std::exp(-2 * s) : 0;
        seed = seed * 1103515245u + 12345u;
        const double hiss = ((seed >> 16) / 65536.0 - 0.5) * 0.02;
        double v = 0;
        for (int h = 1; h < 12; ++h) v += std::sin(2 * M_PI * 130 * h * t + h * h) / h;
        x[2 * i] = x[2 * i + 1] = static_cast<float>(on * (0.2 * v + hiss));
    }
    return x;
}

// Percent of one processor, the best of a few goes.
template<class F>
static double load(F burst) {
    double best = 1e9;
    for (int go = 0; go < 4; ++go) {
        const auto a = std::chrono::steady_clock::now();
        for (int at = 0; at + kBurst <= kRate * kSeconds; at += kBurst) burst(at);
        best = std::min(best, std::chrono::duration<double>(std::chrono::steady_clock::now() - a).count());
    }
    return 100 * best / kSeconds;
}

static double chainLoad(const std::vector<Fx>& fx, const std::vector<float>& in) {
    std::vector<std::string> ids;
    std::vector<std::vector<float>> values;
    std::vector<float> mixes;
    for (const auto& f : fx) { ids.push_back(f.id); values.push_back(f.values); mixes.push_back(f.mix); }
    std::unique_ptr<EffectChain> chain(EffectHost::instance().buildChain(ids, values, {}, mixes, kRate, 4096));
    std::vector<float> buf(2 * kBurst);
    return load([&](int at) {
        std::copy_n(in.data() + 2 * at, 2 * kBurst, buf.data());
        chain->process(buf.data(), kBurst, at);
    });
}

int main() {
    auto& host = EffectHost::instance();
    host.scan("");
    const auto in = voice();
    const std::string all = host.catalogJson();
    std::vector<std::pair<double, std::string>> each;
    for (size_t at = 0; (at = all.find("\"id\":\"", at)) != std::string::npos;) {
        at += 6;
        const std::string id = all.substr(at, all.find('"', at) - at);
        each.push_back({chainLoad({{id, {}}}, in), id});
    }
    std::sort(each.rbegin(), each.rend());
    for (const auto& [cost, id] : each) printf("BENCH %-28s %7.3f\n", id.c_str(), cost);

    const std::vector<std::pair<const char*, std::vector<Fx>>> racks = {
        {"Clean lead", {{"builtin:paw_filter", {1, 72, .707f}}, {"builtin:paw_mud", {320, 3}}, {"builtin:paw_comp", {-17, 1.5f, 30, 500, 0}}, {"builtin:tap_deesser", {-30, 6300, 0, 0}, .4f},
            {"builtin:paw_comp", {-18, 2.5f, 6, 90, 0}}, {"builtin:paw_eq3", {0, 1.5f, 3000, 0}}, {"builtin:tap_tubewarmth", {1.2f, 2}, .07f}, {"builtin:paw_reverb", {28, 55, 22, 100}, .07f}, {"builtin:paw_gain", {2}}}},
        {"Ad-libs", {{"builtin:paw_filter", {1, 110, .707f}}, {"builtin:paw_filter", {0, 11000, .707f}}, {"builtin:paw_mud", {320, 3}}, {"builtin:paw_comp", {-17, 1.7f, 30, 500, 0}}, {"builtin:tap_deesser", {-30, 6300, 0, 0}, .5f},
            {"builtin:paw_comp", {-18, 2.7f, 6, 90, 0}}, {"builtin:paw_eq3", {0, 1, 1800, 0}}, {"builtin:tap_tubewarmth", {1.8f, 2}, .1f}, {"builtin:paw_delay", {250, 28, 100}, .18f}, {"builtin:paw_reverb", {60, 55, 30, 100}, .22f}, {"builtin:paw_gain", {2}}}},
    };
    for (const auto& [name, fx] : racks) printf("BENCH rack %-23s %7.3f\n", name, chainLoad(fx, in));

    // Twenty-one faders into the master.
    std::vector<std::vector<float>> bufs(21, std::vector<float>(2 * kBurst));
    std::vector<float> master(2 * kBurst);
    std::vector<MixGraph::Fader> faders(21);
    MixGraph graph;
    for (int t = 0; t < 21; ++t) graph.add(t + 1, bufs[t].data(), std::make_shared<Routing>());
    graph.connect();
    graph.paths();
    printf("BENCH %-28s %7.3f\n", "21 faders", load([&](int at) {
        std::fill(master.begin(), master.end(), 0.0f);
        for (int t = 0; t < 21; ++t) {
            std::copy_n(in.data() + 2 * at, 2 * kBurst, bufs[t].data());
            MixGraph::mix(graph[t], master.data(), kBurst, {at}, .5f, t / 10.0f - 1, &faders[t], .002f);
        }
    }));
}
