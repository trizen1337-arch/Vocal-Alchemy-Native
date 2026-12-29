// What a chopped clip sounds like, through the renderer that plays and exports a song: the same as before, to the bit,
// and without a click where a piece was taken out, turned up or moved. All sound is made up here.
//   g++ -std=c++17 -O2 -Wall -Wextra -Iapp/src/main/cpp -Iapp/src/main/cpp/effects/signalsmith tools/autochop_sanity.cpp
//     app/src/main/cpp/{SoundMap,Timeline,WavFile}.cpp -o /tmp/autochop_sanity
// The lists of clips are the ones model/AutoChop.kt makes; AutoChopTest.kt holds it to them.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <random>
#include <string>
#include <vector>

#include "SoundMap.h"
#include "Timeline.h"
#include "WavFile.h"

namespace {
int failures = 0;
void check(bool ok, const char* what, double got) {
    std::printf("%s  %s (%.5f)\n", ok ? "PASS" : "FAIL", what, got);
    if (!ok) ++failures;
}
using V = std::vector<float>;
constexpr int kRate = 48000;

std::string write(const char* name, const V& x, int channels = 1) {
    const std::string path = std::string("/tmp/autochop_") + name + ".wav";
    WavWriter w;
    w.open(path, kRate, WavWriter::Format::Float32, channels);
    w.writeSamples(reinterpret_cast<const uint8_t*>(x.data()), x.size() * 4);
    w.finalize();
    return path;
}
V play(std::vector<ClipRef> clips, int64_t frames, int burst = 4096) {
    joinRuns(clips);
    TimelineRenderer r;
    V out(static_cast<size_t>(frames) * 2);
    for (int64_t at = 0; at < frames; at += burst) r.render(clips, at, static_cast<int>(std::min<int64_t>(burst, frames - at)), &out[at * 2]);
    return out;
}
ClipRef clip(const std::string& p, int64_t src, int64_t len, int64_t start, float gain = 1, int64_t in = 0, int64_t out = 0) {
    ClipRef c; c.path = p; c.srcStart = src; c.length = len; c.timelineStart = start; c.gain = gain; c.fadeIn = in; c.fadeOut = out; return c;
}
// The largest step of the second difference: a click has one far over anything the sound itself has.
double jolt(const V& x, int64_t from, int64_t to) {
    double m = 0;
    for (int64_t i = std::max<int64_t>(2, from); i < std::min<int64_t>(to, x.size() / 2); ++i) m = std::max(m, std::fabs(x[2 * i] - 2.0 * x[2 * i - 2] + x[2 * i - 4]));
    return m;
}
double loudest(const V& x, int64_t from, int64_t to) { double m = 0; for (int64_t i = from; i < std::min<int64_t>(to, x.size() / 2); ++i) m = std::max({m, std::fabs(static_cast<double>(x[2 * i])), std::fabs(static_cast<double>(x[2 * i + 1]))}); return m; }

// Words of 0.3 s with 0.2 s between them, over a little room noise.
V words(double hz, double room, double shift = 0) {
    V x(kRate * 6);
    std::mt19937 g(7);
    std::normal_distribution<float> n(0, static_cast<float>(room));
    for (size_t i = 0; i < x.size(); ++i) {
        const double t = static_cast<double>(i) / kRate + shift, w = std::fmod(t, 0.5);
        const double amp = w < 0.3 ? std::min({1.0, w / 0.02, (0.3 - w) / 0.05}) : 0;
        x[i] = static_cast<float>(0.4 * amp * std::sin(2 * M_PI * hz * t)) + n(g);
    }
    return x;
}
}  // namespace

int main() {
    const V voice = words(210, 0.0005), other = words(330, 0.0005, 0.25);
    const std::string a = write("a", voice), b = write("b", other);
    const int64_t all = kRate * 6;
    // As AutoChop goes about it: near the pauses, then the exact place from the file.
    std::vector<int64_t> near;
    for (int i = 0; i < 11; ++i) near.push_back(static_cast<int64_t>((0.4 + 0.5 * i) * kRate));
    const std::vector<int64_t> cuts = cutSpots(a, near, std::vector<int32_t>(near.size(), kCutPause));

    {   // Only cut, over an older take, with fades and a level: nobody hears it.
        const auto whole = std::vector<ClipRef>{clip(b, 0, all, 0), clip(a, 1000, all - 1000, 1000, 1.7f, 30000, 50000)};
        std::vector<ClipRef> cut = {clip(b, 0, all, 0)}, both;
        int64_t from = 1000;
        for (size_t i = 0; i <= cuts.size(); ++i) {
            const int64_t to = i < cuts.size() ? cuts[i] : all;
            cut.push_back(clip(a, from, to - from, from, 1.7f, i == 0 ? 30000 : 0, i == cuts.size() ? 50000 : 0));
            both.push_back(clip(b, i == 0 ? 0 : from, to - (i == 0 ? 0 : from), i == 0 ? 0 : from));
            from = to;
        }
        const V was = play(whole, all);
        check(was == play(cut, all), "a clip cut in twelve is the same sound, to the bit", static_cast<double>(cuts.size()));
        check(was == play(cut, all, 333), "however it is asked for", 0);
        both.insert(both.end(), cut.begin() + 1, cut.end());
        check(was == play(both, all), "and with the take under it cut along", static_cast<double>(both.size()));
    }
    const double own = jolt(play({clip(a, 0, all, 0)}, all), 0, all);
    {   // The pauses taken out: 60 ms are left beside every word, faded over 10.
        std::vector<ClipRef> list;
        double left = 0;
        for (int i = 0; i < 12; ++i) {
            const int64_t from = std::max<int64_t>(0, static_cast<int64_t>((0.5 * i - 0.06) * kRate)), to = static_cast<int64_t>((0.5 * i + 0.36) * kRate);
            const auto e = cutSpots(a, {from, to}, {kCutPause, kCutPause});
            list.push_back(clip(a, e[0], e[1] - e[0], e[0], 1, i ? 480 : 0, 480));
            if (i) left = std::max(left, 0.0);
        }
        const V x = play(list, all);
        for (int i = 0; i < 12; ++i) left = std::max(left, loudest(x, static_cast<int64_t>((0.5 * i + 0.39) * kRate), static_cast<int64_t>((0.5 * i + 0.41) * kRate)));
        check(left == 0, "where the pauses were there is nothing", left);
        check(jolt(x, 0, all) <= own * 1.02, "and no click beside it", jolt(x, 0, all) / own);
        double off = 0;
        for (int i = 0; i < 12; ++i) for (int64_t k = static_cast<int64_t>((0.5 * i + 0.01) * kRate); k < static_cast<int64_t>((0.5 * i + 0.3) * kRate); ++k) off = std::max(off, std::fabs(static_cast<double>(x[2 * k]) - voice[k]));
        check(off == 0, "the words are what they were, where they were", off);
    }
    {   // The same over an older take that sings right through the pauses: silent pieces, and an edge in the older one.
        std::vector<ClipRef> under, over;
        std::vector<int64_t> e = {0};
        for (int i = 0; i < 12; ++i) { e.push_back(static_cast<int64_t>((0.5 * i + 0.36) * kRate)); if (i < 11) e.push_back(static_cast<int64_t>((0.5 * i + 0.44) * kRate)); }
        e.push_back(all);
        for (size_t i = 0; i + 1 < e.size(); ++i) { under.push_back(clip(b, e[i], e[i + 1] - e[i], e[i])); over.push_back(clip(a, e[i], e[i + 1] - e[i], e[i], i % 2 ? 0.0f : 1.0f)); }
        std::vector<ClipRef> list = under;
        list.insert(list.end(), over.begin(), over.end());
        const V x = play(list, all);
        double leak = 0;
        for (size_t i = 1; i + 1 < e.size(); i += 2) leak = std::max(leak, loudest(x, e[i] - 200, e[i + 1] + 200));
        check(leak < 0.004, "the older take keeps quiet in the pauses", leak);
        check(jolt(x, 0, all) <= own * 1.02, "without a click", jolt(x, 0, all) / own);
        // Without the edge in it a few milliseconds of it would be heard: that is what it is for.
        std::vector<ClipRef> bare = {clip(b, 0, all, 0)};
        bare.insert(bare.end(), over.begin(), over.end());
        const V y = play(bare, all);
        double would = 0;
        for (size_t i = 1; i + 1 < e.size(); i += 2) would = std::max(would, loudest(y, e[i] - 200, e[i + 1] + 200));
        check(would > leak * 5, "it would have been heard there otherwise", would);
    }
    {   // One word up by 6 dB, the next down by 6, over an older take cut along.
        std::vector<ClipRef> list;
        std::vector<int64_t> e = {0};
        e.insert(e.end(), cuts.begin(), cuts.end()); e.push_back(all);
        const float g[3] = {1.0f, 1.9953f, 0.5012f};
        for (int layer = 0; layer < 2; ++layer) for (size_t i = 0; i + 1 < e.size(); ++i) list.push_back(clip(layer ? a : b, e[i], e[i + 1] - e[i], e[i], layer ? g[i % 3] : 1.0f));
        const V x = play(list, all);
        check(jolt(x, 0, all) <= own * 2.05, "pieces at other levels don't click", jolt(x, 0, all) / own);
        double off = 0;
        for (size_t i = 0; i + 1 < e.size(); ++i) for (int64_t k = e[i] + 300; k < e[i + 1] - 300; ++k) off = std::max(off, std::fabs(x[2 * k] - static_cast<double>(voice[k]) * g[i % 3]));
        check(off < 1e-6, "and are as loud as they should be", off);
    }
    {   // Cut in the middle of a held note, on the beat, and pulled apart: the engine's own millisecond.
        V note(all);
        for (int64_t i = 0; i < all; ++i) note[i] = static_cast<float>(0.4 * std::sin(2 * M_PI * 210.0 * i / kRate));
        const std::string n = write("note", note);
        std::vector<ClipRef> list;
        for (int i = 0; i < 8; ++i) list.push_back(clip(n, i * 24000, 24000, i * 30000));
        const V x = play(list, all);
        const double held = jolt(play({clip(n, 0, all, 0)}, all), 100, all);
        double worst = 0;
        for (int i = 0; i < 8; ++i) worst = std::max({worst, jolt(x, i * 30000 - 100, i * 30000 + 100), jolt(x, i * 30000 + 23900, i * 30000 + 24100)});
        check(worst < 0.4 / 64 * 1.5 + held, "slices of a held note pulled apart fade instead of clicking", worst);
    }
    {   // A drum cut right before it is struck keeps its whole attack when it is moved.
        V x(kRate * 4);
        for (int k = 0; k < 8; ++k) for (int i = 0; i < 12000; ++i) x[k * 24000 + 500 + i] += static_cast<float>(0.8 * std::sin(2 * M_PI * 90 * i / kRate + 0.9) * std::exp(-i / 2000.0));
        const std::string d = write("drum", x);
        std::vector<int64_t> at;
        for (int k = 1; k < 8; ++k) at.push_back(k * 24000 + 500 + (k % 3 - 1) * 480);
        const auto spot = cutSpots(d, at, std::vector<int32_t>(at.size(), kCutAttack));
        double lost = 1;
        for (int k = 1; k < 7; ++k) {
            const V y = play({clip(d, spot[k - 1], spot[k] - spot[k - 1], 4000)}, 40000);
            const int64_t shift = k * 24000 + 500 - spot[k - 1] + 4000;
            double e = 0, f = 0;
            for (int i = 0; i < 480; ++i) { e += y[2 * (shift + i)] * y[2 * (shift + i)]; f += x[k * 24000 + 500 + i] * x[k * 24000 + 500 + i]; }
            lost = std::min(lost, e / f);
        }
        check(lost > 0.93, "a drum keeps its attack when its slice is moved", lost);
    }
    std::printf(failures ? "%d FAILED\n" : "ALL PASS\n", failures);
    return failures ? 1 : 0;
}
