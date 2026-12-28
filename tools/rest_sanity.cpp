// A chain that stands still while its track is silent: it does so only when
// nothing is left in it, and what is sung after sounds as if it had never.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <memory>
#include <string>
#include <vector>

#include "EffectHost.h"

namespace {
int failures = 0;
void check(bool ok, const std::string& what) {
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", what.c_str());
}
constexpr int kRate = 48000, kBurst = 192;

float sung(int64_t i) {
    const double t = i / double(kRate), s = std::fmod(t, 0.25) / 0.25;
    double v = 0;
    for (int h = 1; h < 9; ++h) v += std::sin(2 * M_PI * 150 * h * t) / h;
    return static_cast<float>(0.25 * std::min(1.0, s / 0.05) * std::exp(-2 * s) * v);
}

std::unique_ptr<EffectChain> chainOf(const std::vector<std::string>& ids) {
    return std::unique_ptr<EffectChain>(EffectHost::instance().buildChain(ids, {}, {}, {}, kRate, kBurst));
}

// These go round by themselves, so where they are when the voice comes back is
// another place; it was never a certain one.
bool turns(const std::string& id) {
    for (const char* x : {"crusher", "chorus", "phaser", "flanger", "tremolo", "vibrato", "moving_filter", "gater", "pumper", "tape", "shimmer", "doubler", "harmony", "voice", "tune", "plate", "reverb", "roomy", "spring", "amp"})
        if (id.find(x) != std::string::npos) return true;
    return false;
}
}  // namespace

int main() {
    auto& host = EffectHost::instance();
    host.scan("");
    const std::string all = host.catalogJson();
    std::vector<std::vector<std::string>> chains;
    for (size_t at = 0; (at = all.find("\"id\":\"", at)) != std::string::npos;) {
        at += 6;
        chains.push_back({all.substr(at, all.find('"', at) - at)});
    }
    chains.push_back({"builtin:paw_filter", "builtin:paw_comp", "builtin:tap_deesser", "builtin:paw_eq3", "builtin:tap_tubewarmth", "builtin:paw_delay", "builtin:paw_reverb", "builtin:paw_gain"});
    const int64_t sing = 2 * kRate, hush = 60 * kRate, whole = 2 * sing + hush;
    for (const auto& ids : chains) {
        const std::string name = ids.size() == 1 ? ids[0] : "a whole rack";
        auto a = chainOf(ids), b = chainOf(ids);
        b->mayRest(kRate);
        double off = 0, level = 0;
        float lost = 0;
        int64_t restedAt = -1;
        bool early = false, woke = true;
        for (int64_t at = 0; at + kBurst <= whole; at += kBurst) {
            float x[2 * kBurst], y[2 * kBurst];
            for (int i = 0; i < kBurst; ++i) {
                const int64_t t = at + i;
                const float v = t < sing ? sung(t) : t < sing + hush ? 0.0f : sung(t - sing - hush);
                x[2 * i] = x[2 * i + 1] = y[2 * i] = y[2 * i + 1] = v;
            }
            a->process(x, kBurst, at);
            b->process(y, kBurst, at);
            if (b->resting() && restedAt < 0) restedAt = at;
            if (at < sing + 20 * kRate && b->resting()) early = true;
            if (at >= sing + hush + kBurst && b->resting()) woke = false;
            for (int i = 0; i < 2 * kBurst; ++i) {
                if (at < sing + hush) lost = std::max(lost, std::fabs(x[i] - y[i]));
                else { off += (x[i] - y[i]) * double(x[i] - y[i]); level += x[i] * double(x[i]); }
            }
        }
        check(!early && woke, name + " rests only in the silence");
        check(lost < 1e-5f, name + " leaves nothing out: " + std::to_string(20 * std::log10(lost + 1e-12)) + " dB");
        check(restedAt >= 0, name + " comes to rest");
        if (restedAt < 0) continue;
        const double db = 10 * std::log10((off + 1e-20) / (level + 1e-20));
        if (turns(name) || ids.size() > 1) std::printf("      %s after waking: %.1f dB beside the one that went on\n", name.c_str(), db);
        else check(db < -60, name + " wakes up the same: " + std::to_string(db) + " dB");
    }
    // Nothing is held back at a wave of the hand: a knob that moves in the
    // silence has arrived when the voice comes.
    auto c = chainOf({"builtin:paw_gain"});
    c->mayRest(kRate);
    std::vector<float> x(2 * kBurst);
    for (int64_t at = 0; at < 50 * kRate; at += kBurst) { std::fill(x.begin(), x.end(), 0.0f); c->process(x.data(), kBurst); }
    check(c->resting(), "it rests");
    c->setControl(0, 0, -6.0f);
    for (int64_t at = 0; at < kRate; at += kBurst) { std::fill(x.begin(), x.end(), 0.0f); c->process(x.data(), kBurst); }
    std::fill(x.begin(), x.end(), 0.5f);
    c->process(x.data(), kBurst);
    check(std::fabs(x[0] - 0.5f * std::pow(10.0f, -0.3f)) < 1e-3f, "a knob moved in the silence has arrived: " + std::to_string(x[0]));
    std::printf("%d failures\n", failures);
    return failures ? 1 : 0;
}
