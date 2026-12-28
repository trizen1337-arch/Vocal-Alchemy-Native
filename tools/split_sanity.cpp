// Cutting a clip in two must not be heard: not through the take under it, not
// inside a fade, and not anywhere the song is played or exported. Every sample
// is held against the clip that was never cut.
#include "AudioEngine.h"
#include "EffectHost.h"
#include "Mixdown.h"
#include "Timeline.h"

#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <functional>
#include <random>
#include <string>
#include <thread>
#include <vector>

namespace {
int checks = 0, failures = 0;
void check(bool ok, const std::string& what) {
    ++checks;
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", what.c_str());
}
const std::string kLow = "/tmp/va_split_low.wav", kTop = "/tmp/va_split_top.wav";
constexpr int64_t kLen = 48000 * 3;
void write(const std::string& p, int seed) {
    std::mt19937 r(seed); std::vector<int16_t> s(kLen + 4000);
    for (auto& v : s) v = static_cast<int16_t>(static_cast<int>(r() % 24000) - 12000);
    WavWriter w; w.open(p, 48000, WavWriter::Format::I16, 1);
    w.writeSamples(reinterpret_cast<const uint8_t*>(s.data()), s.size() * 2); w.finalize();
}
using Clips = std::vector<ClipRef>;
/** As SongController.splitClip does it. */
Clips cut(Clips c, size_t k, int64_t at) {
    ClipRef l = c[k], r = c[k];
    l.length = at; l.fadeOut = 0;
    r.srcStart += at; r.timelineStart += at; r.length -= at; r.fadeIn = 0;
#ifdef BEFORE
    l.fadeIn = std::min(l.fadeIn, l.length); r.fadeOut = std::min(r.fadeOut, r.length);
#endif
    c[k] = l; c.insert(c.begin() + k + 1, r);
#ifndef BEFORE
    joinRuns(c);
#endif
    return c;
}
Clips ready(Clips c) {
#ifndef BEFORE
    joinRuns(c);
#endif
    return c;
}
std::vector<float> render(const Clips& c, int block = 512) {
    TimelineRenderer r; std::vector<float> out((kLen + 20000) * 2), b(block * 2);
    for (int64_t at = 0; at + block <= kLen + 20000; at += block) { r.render(c, at, block, b.data()); std::copy(b.begin(), b.end(), out.begin() + at * 2); }
    return out;
}
int64_t differ(const std::vector<float>& a, const std::vector<float>& b) {
    if (a.size() != b.size() || a.empty()) return -1;
    int64_t n = 0;
    for (size_t i = 0; i < a.size(); i += 2) n += a[i] != b[i] || a[i + 1] != b[i + 1];
    return n;
}
std::vector<float> readBack(const std::string& p) {
    WavReader r; std::string e; if (!r.open(p, e)) return {};
    std::vector<float> v(r.frames() * 2); r.readFrames(0, r.frames(), v.data(), 2); return v;
}
AudioEngine& E = AudioEngine::instance();
/** The song through the real engine, soloed or not, as it leaves the speaker. */
std::vector<float> played(const Clips& c, bool solo) {
    static int64_t gen = 10;
    ++gen;
    E.openSong(gen);
    E.setTrackParams(gen, 1, 0.8f, 0.2f, false, solo, false, AudioEngine::kInputNone, false);
    E.setTrackParams(gen, 2, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    E.syncTrackClips(gen, 1, c);
    if (solo) E.syncTrackClips(gen, 2, ready({{kLow, 0, kLen, 0, 0, 0, 1.0f}}));
    E.seek(0);
    std::this_thread::sleep_for(std::chrono::milliseconds(300));
    oboe::FakeAir::reset();
    E.transportPlayAfter(0);
    for (int i = 0; i < 20000 && E.playhead() < kLen + 4000; ++i) std::this_thread::sleep_for(std::chrono::milliseconds(1));
    E.transportStopAll();
    std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
    const auto& s = oboe::FakeAir::stereo;
    size_t a = 0; while (a + 1 < s.size() && s[a] == 0 && s[a + 1] == 0) a += 2;
    std::vector<float> v(s.begin() + a, s.end()); v.resize((kLen - 2000) * 2);
    double loud = 0; for (float x : v) loud += x * x;
    if (loud < 1000) { std::printf("the engine was silent\n"); v.clear(); }
    return v;
}
}  // namespace

int main() {
    write(kLow, 1); write(kTop, 2);
    EffectHost::instance().scan("");
    const ClipRef low{kLow, 100, kLen, 0, 0, 0, 1.0f};
    struct Case { const char* name; int64_t in, out; bool under; float gain; };
    const Case cases[] = {{"over another take", 0, 0, true, 1.0f}, {"with nothing under it", 0, 0, false, 1.0f},
                          {"over another take, with fades", 30000, 40000, true, 1.7f}, {"with fades and nothing under it", 30000, 40000, false, 0.6f}};
    std::mt19937 dice(5);
    for (const Case& k : cases) {
        const ClipRef top{kTop, 500, 100000, 9000, k.in, k.out, k.gain};
        const Clips whole = ready(k.under ? Clips{low, top} : Clips{top});
        const auto was = render(whole);
        int64_t worst = 0; int bad = 0;
        for (int go = 0; go < 100; ++go) {
            const int64_t at = 480 + dice() % (top.length - 960);
            const int64_t d = differ(render(cut(whole, whole.size() - 1, at)), was);
            worst = std::max(worst, d); bad += d != 0;
        }
        char line[160]; std::snprintf(line, sizeof line, "cut %s: %d of 100 cuts are heard, up to %lld samples", k.name, bad, static_cast<long long>(worst));
        check(bad == 0, line);
        // Cut into many pieces, in any order.
        Clips many = whole;
        for (int go = 0; go < 24; ++go) {
            const size_t i = (k.under ? 1 : 0) + dice() % (many.size() - (k.under ? 1 : 0));
            if (many[i].length > 1200) many = cut(many, i, 480 + dice() % (many[i].length - 960));
        }
        std::snprintf(line, sizeof line, "and cut into %zu pieces it is still the same", many.size() - (k.under ? 1 : 0));
        check(differ(render(many, 192), was) == 0, line);
    }

    {   // The WAV and the stems, and the measuring before mastering.
        const ClipRef top{kTop, 500, 100000, 9000, 30000, 40000, 1.3f};
        const Clips whole = ready({low, top}), parts = cut(cut(whole, 1, 12000), 2, 70000);
        auto wav = [&](const Clips& c, bool other, const std::string& to) {
            MixdownTrack t, b, m; t.id = 1; t.clips = c; t.gain = 0.7f; b.id = 2; b.clips = ready({{kLow, 0, kLen, 0, 0, 0, 0.5f}});
            MixdownOptions o; o.format = WavWriter::Format::Float32;
            std::vector<MixdownTrack> all{t}; if (other) all.push_back(b);
            const std::string e = renderMixdown(all, m, {}, {}, 48000, to, o);
            if (!e.empty()) std::printf("%s\n", e.c_str());
            return readBack(to);
        };
        check(differ(wav(parts, true, "/tmp/va_split_a.wav"), wav(whole, true, "/tmp/va_split_b.wav")) == 0, "the WAV of the song is the same to the last sample");
        check(differ(wav(parts, false, "/tmp/va_split_a.wav"), wav(whole, false, "/tmp/va_split_b.wav")) == 0, "and so is the stem");

        oboe::FakeAir::usPerBurst = 900;
        std::string err = E.openStreams(1, 1, 48000, true);
        check(err.empty(), "streams open");
        for (bool solo : {false, true}) {
            const auto a = played(whole, solo), again = played(whole, solo), b = played(parts, solo);
            check(differ(a, again) == 0, "the engine plays a song the same way twice");
            char line[120]; std::snprintf(line, sizeof line, "%s: %lld samples of the cut clip sound different", solo ? "soloed" : "played", static_cast<long long>(differ(a, b)));
            check(differ(a, b) == 0, line);
        }
    }

    {   // What has to stay: a real change of takes is still a crossfade, and a half that was touched gets its edges back.
        const ClipRef a{kTop, 0, 40000, 9000, 0, 0, 1.0f};
        auto edge = [&](const Clips& c, int64_t at) { // the difference to a hard switch in the 240 frames after [at]
            const auto v = render(ready(c)); TimelineRenderer r; std::vector<float> t(480);
            Clips only{c.back()}; only[0].fadeIn = only[0].fadeOut = 0; r.render(ready(only), at, 240, t.data());
            int n = 0; for (int i = 1; i < 239; ++i) n += v[(at + i) * 2] != t[i * 2]; return n;
        };
        ClipRef other = a; other.srcStart = 60000; other.timelineStart = 49000;  // another part of the same recording
        check(edge({low, a, other}, 49000) > 200, "another part of the take behind it is a switch, and crossfades");
        ClipRef next = a; next.srcStart = 40000; next.timelineStart = 49000;
        const auto on = render(ready({low, a, next})); const auto uncut = render(ready({low, {kTop, 0, 80000, 9000, 0, 0, 1.0f}}));
        int n = 0; for (int i = -240; i < 240; ++i) n += on[(49000 + i) * 2] != uncut[(49000 + i) * 2];
        check(n == 0, "the same recording going on is none");
        ClipRef louder = next; louder.gain = 1.5f;
        check(edge({low, a, louder}, 49000) > 200, "going on at another level it is one again");
        ClipRef moved = next; moved.timelineStart += 3;
        check(edge({low, a, moved}, 49003) > 200, "moved by three frames it has its own edge");
        ClipRef trimmed = next; trimmed.srcStart += 480; trimmed.timelineStart += 480; trimmed.length -= 480;
        check(edge({low, a, trimmed}, 49480) > 200, "and trimmed too");
        ClipRef faded = next; faded.fadeIn = 1000;
        check(edge({low, a, faded}, 49000) > 200, "a fade somebody put there stays");
        ClipRef between{kLow, 3000, 5000, 47000, 0, 0, 1.0f};
        check(edge({low, a, between, next}, 49000) > 200, "a take that comes in between is a real switch");
        // A half that lost the other: its fade is as long as it can be, and reaches full level.
        ClipRef half = a; half.fadeIn = 60000;
        const auto v = render(ready({half})); TimelineRenderer r; std::vector<float> t(2);
        ClipRef plain = a; r.render(ready({plain}), 9000 + 39999, 1, t.data());
        check(std::fabs(v[(9000 + 39999) * 2] - t[0]) < 1e-3f, "half a fade left alone fits its clip");
    }
    std::printf("%d checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
