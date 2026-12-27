// A short last word through a delay: every repeat that can be heard is in the
// export, however long it is quiet between two of them. Held against the same
// song rendered to the longest tail there is.
#include "EffectHost.h"
#include "Mixdown.h"

#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

namespace {
int checks = 0, failures = 0;
void check(bool ok, const std::string& what) {
    ++checks;
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", what.c_str());
}
constexpr int kRate = 48000;
constexpr int64_t kSong = kRate, kMost = 12 * kRate;
constexpr float kHeard = 0.0002f;  // what an export calls silence, Mixdown.cpp
const std::string kTake = "/tmp/va_tail_take.wav", kOut = "/tmp/va_tail_out.wav", kRef = "/tmp/va_tail_ref.wav";
std::vector<float> readBack(const std::string& p) {
    WavReader r; std::string e; if (!r.open(p, e)) return {};
    std::vector<float> v(r.frames() * 2); r.readFrames(0, r.frames(), v.data(), 2); return v;
}
enum Where { Insert, Send, Master };
struct Song { std::vector<MixdownTrack> tracks; MixdownTrack master; };
Song song(Where w, const std::string& id, const std::vector<float>& values, bool bypass = false) {
    Song s;
    MixdownTrack t; t.id = 1; t.clips = {{kTake, 0, kSong, 0, 0, 0, 1.0f}};
    auto fx = [&](MixdownTrack& on) { on.effectIds = {id}; on.effectValues = {values}; on.effectBypasses = {static_cast<uint8_t>(bypass)}; on.effectMixes = {1.0f}; };
    if (w == Insert) fx(t);
    if (w == Send) {
        MixdownTrack bus; bus.id = 2; bus.routing.bus = true; fx(bus);
        t.routing.sends.push_back({2, 1.0f, false, {}});
        s.tracks = {t, bus};
    } else s.tracks = {t};
    if (w == Master) fx(s.master);
    return s;
}
std::string render(const Song& s, const std::string& to, int64_t exact = 0) {
    MixdownOptions o; o.format = WavWriter::Format::Float32; o.exactFrames = exact;
    return renderMixdown(s.tracks, s.master, {}, {}, kRate, to, o);
}
/** How many repeats the export lost, and how long it is. */
int lost(const Song& s, int64_t* length, int delay) {
    const std::string e = render(s, kOut), f = render(s, kRef, kSong + kMost);
    if (!e.empty() || !f.empty()) { std::printf("%s %s\n", e.c_str(), f.c_str()); return -1; }
    const auto a = readBack(kOut), b = readBack(kRef);
    *length = static_cast<int64_t>(a.size() / 2);
    for (size_t i = 0; i < std::min(a.size(), b.size()); ++i) if (a[i] != b[i]) return -2;
    int n = 0;
    for (size_t i = a.size(); i < b.size();) { if (std::fabs(b[i]) > kHeard) { ++n; i += 2 * (delay * kRate / 1000 * 3 / 4); } else ++i; }
    return n;
}
}  // namespace

int main() {
    EffectHost::instance().scan("");
    {   // Silence, and ten milliseconds of a word at the very end.
        std::vector<int16_t> v(kSong, 0);
        for (int i = 0; i < 480; ++i) v[kSong - 480 + i] = static_cast<int16_t>(14000 * std::sin(i * 0.13) * std::sin(M_PI * i / 480));
        WavWriter w; w.open(kTake, kRate, WavWriter::Format::I16, 1); w.writeSamples(reinterpret_cast<const uint8_t*>(v.data()), v.size() * 2); w.finalize();
    }
    const EffectInfo* delay = EffectHost::instance().find("builtin:paw_delay");
    std::vector<float> plain;
    int timeAt = -1, backAt = -1;
    for (size_t i = 0; i < delay->controls.size(); ++i) {
        plain.push_back(delay->controls[i].def);
        if (delay->controls[i].name == "Time (ms)") timeAt = static_cast<int>(i);
        if (delay->controls[i].name == "Feedback (%)") backAt = static_cast<int>(i);
    }
    check(timeAt >= 0 && backAt >= 0, "the delay has a time and a feedback");
    const char* names[] = {"on a track", "on a send", "on the master"};
    for (Where w : {Insert, Send, Master})
        for (float back : {0.0f, 25.0f, 65.0f, 95.0f}) {
            std::string gone; int64_t longest = 0; int bad = 0;
            for (int ms : {20, 100, 250, 400, 499, 501, 600, 700, 900, 1100, 1500, 1999, 2000}) {
                auto v = plain; v[timeAt] = static_cast<float>(ms); v[backAt] = back;
                int64_t length = 0;
                const int n = lost(song(w, "builtin:paw_delay", v), &length, ms);
                longest = std::max(longest, length);
                if (n) { ++bad; gone += " " + std::to_string(ms) + " ms: " + std::to_string(n); }
            }
            char line[400]; std::snprintf(line, sizeof line, "%s with %.0f%% feedback%s%s", names[w], back, bad ? ", repeats lost at" : ": every repeat is there", gone.c_str());
            check(!bad, line);
            check(longest <= kSong + kMost, "and no longer than the longest tail");
        }
    for (const char* port : {"Bounce", "Spread"}) {
        auto v = plain; v[timeAt] = 2000; v[backAt] = 65;
        for (size_t i = 0; i < delay->controls.size(); ++i) if (delay->controls[i].name.rfind(port, 0) == 0) v[i] = delay->controls[i].max;
        int64_t length = 0;
        check(v != plain && lost(song(Insert, "builtin:paw_delay", v), &length, 2000) == 0, std::string("two seconds with ") + port + " all the way up");
    }
    {   // Everything else that keeps sound for later, and what doesn't gets no longer for it.
        for (const char* id : {"builtin:paw_reverser", "builtin:paw_plate", "builtin:paw_reverb", "builtin:paw_shimmer", "builtin:paw_spring", "builtin:paw_tape", "builtin:paw_gater", "builtin:paw_harmony"}) {
            const EffectInfo* e = EffectHost::instance().find(id);
            std::vector<float> v; for (const auto& c : e->controls) v.push_back(c.name == "Time (ms)" ? c.max : c.def);
            int64_t length = 0;
            const int n = lost(song(Insert, id, v), &length, 100);
            char line[160]; std::snprintf(line, sizeof line, "%s: nothing lost (%d), %.2f s", id, n, length / (double)kRate);
            check(n == 0, line);
        }
        int64_t length = 0;
        auto v = plain; v[timeAt] = 2000; v[backAt] = 95;
        check(lost(song(Insert, "builtin:paw_delay", v, true), &length, 2000) == 0 && length == 2 * kSong, "a delay that is switched off makes nothing longer");
        auto s = song(Insert, "builtin:paw_delay", v); s.tracks[0].mute = true;
        MixdownTrack other; other.id = 5; other.clips = {{kTake, 0, kSong, 0, 0, 0, 1.0f}}; s.tracks.push_back(other);
        check(lost(s, &length, 2000) == 0 && length == 2 * kSong, "nor does one on a muted track");
        v[backAt] = 0; v[timeAt] = 600;
        check(lost(song(Insert, "builtin:paw_delay", v), &length, 600) == 0 && length < kSong + kRate * 2, "one repeat, and the file ends soon after it");
    }
    {   // Stems are as long as the song is measured to be: the same rule.
        auto v = plain; v[timeAt] = 1500; v[backAt] = 50;
        const Song s = song(Send, "builtin:paw_delay", v);
        const auto m = measureMixdown(s.tracks, s.master, {}, {}, kRate);
        int64_t length = 0; lost(s, &length, 1500);
        check(m.error.empty() && static_cast<int64_t>(m.frames) == length, "measuring before mastering and for stems ends where the export does");
    }
    std::printf("%d checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
