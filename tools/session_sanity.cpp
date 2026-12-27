// The real AudioEngine, its threads and files, on a simulated audio device
// whose speaker reaches its microphone. Proves what the timeline arithmetic
// rests on: where captured sound lands against what was played.
#include "AudioEngine.h"
#include "EffectHost.h"

#include <cmath>
#include <cstdio>
#include <functional>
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
AudioEngine& E = AudioEngine::instance();
int64_t st(int i) { int64_t s[AudioEngine::kStateSlots]; E.stateSnapshot(s); return s[i]; }
bool waitFor(const std::function<bool()>& f, int ms = 4000) {
    for (int i = 0; i < ms; ++i) { if (f()) return true; std::this_thread::sleep_for(std::chrono::milliseconds(1)); }
    return false;
}
constexpr int64_t kSong = 48000 * 8;
const std::string kBeat = "/tmp/va_session_beat.wav";

// One click a second-ish at prime spacing, so a match has only one meaning.
int64_t clickAt(int k) { return 5003 + 12007LL * k; }
void writeBeat() {
    std::vector<int16_t> s(kSong, 0);
    for (int k = 0; clickAt(k) + 40 < kSong; ++k)
        for (int i = 0; i < 40; ++i) s[clickAt(k) + i] = static_cast<int16_t>(20000 - 400 * i - 40 * (k % 50));
    WavWriter w;
    w.open(kBeat, 48000, WavWriter::Format::I16, 1);
    w.writeSamples(reinterpret_cast<const uint8_t*>(s.data()), s.size() * 2);
    w.finalize();
}
std::vector<float> readAll(const std::string& p) {
    WavReader r; std::string e;
    if (!r.open(p, e)) return {};
    std::vector<float> v(r.frames());
    r.readFrames(0, r.frames(), v.data(), 1);
    return v;
}
// Every onset in a take, as frame numbers.
std::vector<int64_t> onsets(const std::vector<float>& v) {
    std::vector<int64_t> out;
    int64_t last = -1000;
    for (int64_t i = 0; i < (int64_t)v.size(); ++i)
        if (v[i] > 0.12f) { if (i - last > 500) out.push_back(i); last = i; }
    return out;
}
struct Take { int64_t start = -1, frames = 0, ls = -1, le = -1; std::string path; bool ok = false; };
Take collect() {
    Take t;
    if (!waitFor([] { return st(AudioEngine::kStRecResultReady) != 0; })) return t;
    const auto l = E.recordResultLongs();
    const auto p = E.recordResultPaths();
    const auto loop = E.recordResultLoop();
    if (l[3] < 1) return t;
    t = {l[0], l[5], loop[0], loop[1], p[0], true};
    return t;
}
}  // namespace

int main() {
    EffectHost::instance().scan("");
    writeBeat();
    oboe::FakeAir::delay = 1500;
    const int64_t gen = 7;
    E.openSong(gen);
    E.setTrackParams(gen, 1, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    ClipRef beat; beat.path = kBeat; beat.length = kSong;
    E.syncTrackClips(gen, 1, {beat});
    E.setTrackParams(gen, 2, 1, 0, false, false, true, AudioEngine::kInputCh1, false);
    check(E.openStreams(1, 1, 48000, true).empty(), "streams open");
    E.setInputGain(6.3f);

    // Playback.
    E.transportPlayPause();
    check(waitFor([] { return E.playhead() > 30000; }), "playback rolls");
    E.transportStopAll();

    // A take started right after a seek, the way Retake does it.
    int offBy = 0, matched = 0;
    E.setPlayedDir("/tmp/va_played");
    (void)!system("mkdir -p /tmp/va_played");
    int inStep = 0;
    for (int64_t from : {0LL, 70000LL, 150001LL}) {
        E.seek(from);
        check(E.toggleRecordSession(gen, "/tmp", "va_session_lin", 0) == AudioEngine::kRecToggleStarted, "take starts");
        check(waitFor([&] { return E.playhead() > from + 60000; }), "and rolls");
        E.transportStopAll();
        const Take t = collect();
        check(t.ok && t.start == from && t.ls == -1, "it begins exactly where the seek went (" + std::to_string(t.start) + ")");
        const auto heard = onsets(readAll(t.path)), played = onsets(readAll("/tmp/va_played/va_session_lin.wav"));
        for (size_t i = 0; i < std::min(heard.size(), played.size()); ++i)
            inStep += std::llabs(heard[i] - played[i] - oboe::FakeAir::delay) <= 2;
        check(!played.empty() && played.size() - heard.size() <= 1, "what was played is kept beside it");
        for (int64_t at : onsets(readAll(t.path))) {
            // Sound of timeline frame p is in the take at p - start + delay.
            const int64_t p = at + t.start - oboe::FakeAir::delay;
            const int64_t off = p - clickAt((int)std::llround((p - 5003) / 12007.0));
            ++matched;
            if (std::llabs(off) > 2) ++offBy;
        }
        std::remove(t.path.c_str());
    }
    check(matched >= 10 && offBy == 0, "every click is in the takes where the timeline says (" + std::to_string(matched) + ")");

    check(inStep == matched, "and in step with it: every click is heard one air delay after it was played (" + std::to_string(inStep) + ")");
    E.setPlayedDir("");
    std::remove("/tmp/va_played/va_session_lin.wav");

    // Around a loop: one file; each frame belongs to the pass it was sung in.
    const int64_t ls = 48000, le = 98000, L = le - ls;
    E.setLoop(gen, true, ls, le);
    E.seek(40000);
    E.toggleRecordSession(gen, "/tmp", "va_session_cyc", 0);
    waitFor([] { return st(AudioEngine::kStRecFrames) > 250000; });
    E.setLoop(gen, true, 0, 60000);  // refused while the take is live
    E.transportStopAll();
    const Take c = collect();
    check(c.ok && c.start == 40000 && c.ls == ls && c.le == le, "a take over the loop reports its region");
    offBy = matched = 0;
    for (int64_t at : onsets(readAll(c.path))) {
        const int64_t i = at - oboe::FakeAir::delay;
        const int64_t p = i < le - c.start ? c.start + i : ls + (i - (le - c.start)) % L;
        const int64_t off = p - clickAt((int)std::llround((p - 5003) / 12007.0));
        ++matched;
        if (std::llabs(off) > 2) ++offBy;
    }
    check(matched >= 16 && offBy == 0, "every click of every pass is where the cut puts it (" + std::to_string(matched) + ", " + std::to_string(offBy) + " off)");
    std::remove(c.path.c_str());

    // Five hands-free passes including input/output latency. Neither the
    // lead-in nor rounding the final buffer should add a sixth clip.
    E.seek(ls);
    const int64_t budget = 5 * L + oboe::FakeAir::delay;
    check(E.toggleRecordSession(gen, "/tmp", "va_session_five", 24000, budget) ==
          AudioEngine::kRecToggleStarted, "finite loop starts");
    const Take five = collect();
    check(five.ok && five.start == ls && five.frames == budget && five.le == le &&
          st(AudioEngine::kStTransport) == AudioEngine::kTransportStopped,
          "five passes stop on the requested input frame, without a UI tick");
    std::remove(five.path.c_str());
    E.setLoop(gen, false, 0, 0);

    // Across a route change: headphones plugged in mid-take reopen the streams,
    // and a lost device closes them. Either way the take ends as a route
    // change, not as a stop, and the next take picks up where the playhead
    // stood, with every click of both where the timeline says.
    for (int lost = 0; lost < 2; ++lost) {
        const std::string what = lost ? "a lost device" : "a reopened route";
        E.seek(20000);
        check(E.toggleRecordSession(gen, "/tmp", "va_session_route1", 0) == AudioEngine::kRecToggleStarted, "take starts before " + what);
        // The seek lands on the next burst, so wait on the take, not the playhead.
        check(waitFor([&] { return st(AudioEngine::kStRecFrames) > 60000; }), "and rolls");
        if (lost) E.onErrorAfterClose(nullptr, oboe::Result::ErrorDisconnected);
        else E.openStreams(1, 1, 48000, true);
        const Take a = collect();
        check(a.ok && st(AudioEngine::kStRecEndReason) == AudioEngine::kRecEndRoute, what + " ends the take as a route change");
        const int64_t stoppedAt = E.playhead();
        if (lost) check(E.openStreams(1, 1, 48000, true).empty(), "streams reopen after " + what);
        check(E.playhead() == stoppedAt && std::llabs(stoppedAt - (a.start + a.frames)) <= 192,
              "the playhead waits where the take stopped (" + std::to_string(stoppedAt - a.start - a.frames) + ")");
        check(E.toggleRecordSession(gen, "/tmp", "va_session_route2", 0) == AudioEngine::kRecToggleStarted, "the next take starts at once");
        check(waitFor([&] { return E.playhead() > stoppedAt + 60000; }), "and rolls");
        E.transportStopAll();
        const Take b = collect();
        check(b.ok && st(AudioEngine::kStRecEndReason) == AudioEngine::kRecEndAsked, "a stop is a stop");
        check(std::llabs(b.start - stoppedAt) <= 192, "the second take begins where the first ended (" + std::to_string(b.start - stoppedAt) + ")");
        int n = 0, off = 0;
        for (const Take* t : {&a, &b})
            for (int64_t at : onsets(readAll(t->path))) {
                const int64_t p = at + t->start - oboe::FakeAir::delay;
                ++n;
                if (std::llabs(p - clickAt((int)std::llround((p - 5003) / 12007.0))) > 2) ++off;
            }
        check(n >= 8 && off == 0, "every click of both takes is in time after " + what + " (" + std::to_string(n) + ", " + std::to_string(off) + " off)");
        std::remove(a.path.c_str());
        std::remove(b.path.c_str());
    }

    // The mic boost is heard, never written.
    oboe::FakeAir::level = 0;
    oboe::FakeAir::voice = 0.4f;
    E.seek(0);
    E.toggleRecordSession(gen, "/tmp", "va_session_raw", 0);
    waitFor([] { return st(AudioEngine::kStRecFrames) > 20000; });
    E.transportStopAll();
    const Take r = collect();
    float peak = 0;
    for (float v : readAll(r.path)) peak = std::max(peak, std::fabs(v));
    check(std::fabs(peak - 0.4f) < 0.01f, "a loud voice lands unclipped under +16 dB of boost (peak " + std::to_string(peak) + ")");

    // The old take on the track is silent while a new one is made over it.
    ClipRef old; old.path = r.path; old.length = r.frames;
    E.syncTrackClips(gen, 1, {});
    E.syncTrackClips(gen, 2, {old});
    oboe::FakeAir::voice = 0;
    auto loudest = [&](bool record) {
        E.seek(0);
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
        oboe::FakeAir::reset();
        if (record) E.toggleRecordSession(gen, "/tmp", "va_session_over", 0);
        else E.transportPlayPause();
        waitFor([] { return E.playhead() > 15000; });
        E.transportStopAll();
        if (record) std::remove(collect().path.c_str());
        std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
        float m = 0;
        for (size_t i = 6000; i < oboe::FakeAir::played.size(); ++i) m = std::max(m, std::fabs(oboe::FakeAir::played[i]));
        return m;
    };
    check(loudest(false) > 0.3f, "the old take plays");
    check(loudest(true) < 0.001f, "and is silent while recording over it");
    check(loudest(false) > 0.3f, "and plays again after");
    std::remove(r.path.c_str());

    // Wherever in a burst Record is pressed, no take runs before its count-in.
    int early = 0;
    for (int i = 0; i < 200; ++i) {
        E.seek(0);
        if (E.toggleRecordSession(gen, "/tmp", "va_session_count", 48000 * 60) != AudioEngine::kRecToggleStarted) { early = -1; break; }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
        if (st(AudioEngine::kStRecStartFrame) >= 0 || E.playhead() != 0) ++early;
        E.transportStopAll();
        collect();
    }
    check(early == 0, "of 200 takes, begun before the count-in was over: " + std::to_string(early));

    // A pattern that is played in: it counts in with clicks, then goes round.
    oboe::FakeAir::level = 0.0f;
    E.syncTrackClips(gen, 1, {});
    E.syncTrackClips(gen, 2, {});
    E.setTrackParams(gen, 5, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    {
        auto bank = std::make_unique<SampleBank>();
        Sample pad;
        pad.trackId = 5;
        pad.own(std::vector<float>(2 * 100, 0.9f));
        bank->samples = {pad};
        E.setSamples(gen, std::move(bank));
        std::this_thread::sleep_for(std::chrono::milliseconds(50));
        for (bool along : {false, true}) {
            const size_t mark = [] { std::lock_guard<std::mutex> l(oboe::FakeAir::lock); return oboe::FakeAir::played.size(); }();
            auto go = [&](std::vector<SampleHit> hits) {
                auto list = std::make_unique<HitList>();
                list->hits = std::move(hits);
                list->loopFrames = 20000;
                list->lead = 10000;
                list->clickFrames = 5000;
                list->clicksPerBar = 2;
                list->clickAlong = along;
                E.setPreview(gen, std::move(list));
            };
            const size_t clicksFrom = mark;
            go({{3000, 0, 1.0f}});
            check(waitFor([] { return st(AudioEngine::kStPreviewPos) < -1; }), "it counts in");
            check(waitFor([] { return st(AudioEngine::kStPreviewPos) >= 12000; }), "and begins");
            go({{3000, 0, 1.0f}, {15000, 0, 1.0f}});  // one more, while it runs
            const size_t need = mark + 10000 + 4 * 20000;
            waitFor([&] { std::lock_guard<std::mutex> l(oboe::FakeAir::lock); return oboe::FakeAir::played.size() > need; });
            E.setPreview(gen, nullptr);
            check(waitFor([] { return st(AudioEngine::kStPreviewPos) == -1; }), "and stops");
            std::vector<float> out;
            { std::lock_guard<std::mutex> l(oboe::FakeAir::lock); out.assign(oboe::FakeAir::played.begin() + static_cast<std::ptrdiff_t>(clicksFrom), oboe::FakeAir::played.begin() + static_cast<std::ptrdiff_t>(need)); }
            int64_t begin = -1;
            for (int64_t i = 0; i < (int64_t)out.size() && begin < 0; ++i) if (std::fabs(out[i]) > 0.02f) begin = i - 1;
            int hits = 0, clicks = 0, wrong = 0;
            int64_t last = -1000;
            for (int64_t i = begin; i < (int64_t)out.size(); ++i) {
                if (std::fabs(out[i]) < 0.02f) continue;
                if (i - last > 300) {
                    const int64_t at = i - begin - 10000, in = ((at % 20000) + 20000) % 20000;
                    if (out[i] > 0.8f) { ++hits; if (at < 0 || (std::llabs(in - 3000) > 1 && std::llabs(in - 15000) > 1)) ++wrong; }
                    else { ++clicks; if ((in + 2) % 5000 > 4 || (at > 10 && !along)) ++wrong; }
                }
                last = i;
            }
            // 15000 falls onto a click, which its hit hides.
            check(wrong == 0 && hits >= 7 && clicks >= (along ? 10 : 2) && (along || clicks == 2),
                  std::string("every hit and click in its place, ") + (along ? "with" : "without") + " the click along (" + std::to_string(hits) + " hits, " + std::to_string(clicks) + " clicks, " + std::to_string(wrong) + " wrong)");
            std::this_thread::sleep_for(std::chrono::milliseconds(20));
        }
    }

    // The latency test finds the same delay the takes had.
    E.syncTrackClips(gen, 2, {});
    oboe::FakeAir::level = 0.3f;
    E.setInputGain(1.0f);
    std::this_thread::sleep_for(std::chrono::milliseconds(50));
    check(E.latencyTestStart(), "latency test starts");
    check(waitFor([] { return E.latencyTestState() == 2; }, 8000), "and finishes");
    const int lat = E.latencyTestResult();
    check(std::abs(lat - oboe::FakeAir::delay) <= 2, "and measures the takes' own delay (" + std::to_string(lat) + ")");

    E.closeStreams();
    E.shutdown();
    std::remove(kBeat.c_str());
    std::printf("%d session checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
