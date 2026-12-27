// The keyboard's sound, with a stand-in for the audio callback and in the real
// engine on its simulated device; and freezes that leave silence out.
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <filesystem>
#include <thread>
#include <vector>

#include "AudioEngine.h"
#include "WavFile.h"
#include "instruments/FrozenInstrument.h"
#include "instruments/LiveKeys.h"

using namespace va::instruments;
using Clock = std::chrono::steady_clock;
namespace {
int failures = 0;
void check(bool ok, const char* what, double got = 0) {
    std::printf("%s  %s (%.3f)\n", ok ? "PASS" : "FAIL", what, got);
    if (!ok) ++failures;
}
void nap(int ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); }
std::vector<float> readAll(const std::string& path) {
    WavReader r;
    std::string e;
    if (!r.open(path, e)) return {};
    std::vector<float> v(2 * r.frames());
    r.readFrames(0, r.frames(), v.data(), 2);
    return v;
}

// 96 frames every 2 ms, as a phone asks for them.
struct Callback {
    LiveKeys& keys;
    std::atomic<bool> quit{false};
    std::vector<float> heard = std::vector<float>(2 * 48000 * 40, 0.0f);
    std::atomic<int64_t> frames{0};
    std::thread t{[this] {
        auto next = Clock::now();
        while (!quit) {
            const int64_t at = frames;
            if (keys.active()) keys.mixInto(&heard[2 * at], 96);
            frames = at + 96;
            next += std::chrono::microseconds(2000);
            std::this_thread::sleep_until(next);
        }
    }};
    ~Callback() { quit = true; t.join(); }
    double loud(int64_t from, int64_t to) const {
        double s = 0;
        for (int64_t i = from; i < to; ++i) s = std::max<double>(s, std::fabs(heard[2 * i]));
        return s;
    }
};
}  // namespace

int main(int argc, char** argv) {
    if (argc < 2) return 2;
    const std::string font = argv[1], dir = argc > 2 ? argv[2] : "/tmp";
    const std::string wholeFile = dir + "/va_whole.wav", shortFile = dir + "/va_short.wav", noneFile = dir + "/va_none.wav";

    // Freezing: a note at the start, one eight seconds on, nothing between.
    {
        const std::vector<Event> notes = {{0, EventType::NoteOn, 0, 60, 100}, {24000, EventType::NoteOff, 0, 60, 0},
                                          {400000, EventType::NoteOn, 0, 67, 90}, {430000, EventType::NoteOff, 0, 67, 0}};
        std::string e;
        std::vector<Span> spans;
        for (const auto& p : {wholeFile, shortFile, noneFile}) std::remove(p.c_str());
        check(freeze(font, {}, 0, 0, notes, 600000, wholeFile, e), "freeze whole");
        check(freeze(font, {}, 0, 0, notes, 600000, shortFile, e, {}, {}, &spans), "freeze without the silence");
        const auto whole = readAll(wholeFile), part = readAll(shortFile);
        std::vector<float> back(whole.size(), 0.0f);
        for (const Span& s : spans) std::copy_n(part.begin() + 2 * s.inFile, 2 * s.frames, back.begin() + 2 * s.at);
        check(spans.size() == 2 && spans[1].at <= 400000 && spans[1].at > 390000, "two pieces, the second at its note", spans.size() > 1 ? double(spans[1].at) : 0);
        check(back == whole, "put together they are the whole, to the bit");
        check(part.size() < whole.size() / 5, "and take a fraction of the room", double(part.size()) / whole.size());
        check(freeze(font, {}, 0, 0, {}, 48000, noneFile, e, {}, {}, &spans) && spans.empty() && !std::filesystem::exists(noneFile),
              "no notes, no file, no error");
    }

    // Keys, on their own.
    {
        LiveKeys keys;
        Callback cb{keys};
        keys.note(60, 100);
        nap(30);
        check(cb.loud(0, cb.frames) == 0, "no sound chosen, no sound");
        keys.select(font, 0, 0, 0.5f);
        for (int i = 0; i < 300 && !keys.ready(); ++i) nap(5);
        check(keys.ready() && keys.error().empty(), "a sound loads");
        nap(40);
        check(!keys.active(), "it rests until a key goes down");
        double worst = 0, sum = 0;
        for (int i = 0; i < 20; ++i) {
            const int64_t before = cb.frames;
            keys.note(48 + i, 100);
            int64_t at = -1;
            for (int k = 0; k < 400 && at < 0; ++k) {
                nap(1);
                for (int64_t f = before; f < cb.frames; ++f) if (std::fabs(cb.heard[2 * f]) > 1e-6f) { at = f; break; }
            }
            const double ms = at < 0 ? 1e3 : (at - before) / 48.0;
            worst = std::max(worst, ms);
            sum += ms / 20;
            keys.note(48 + i, 0);
            nap(i % 4 == 3 ? 700 : 30);  // from rest, and while others ring
        }
        check(worst < 25, "a key is heard within, ms at worst on this shared machine", worst);
        check(sum < 9, "and on average, ms", sum);
        nap(900);
        check(!keys.active(), "it rests again once all is quiet");
        keys.sustain(true);
        // The quietest of three tries: other programs share this processor.
        int64_t dry = 1 << 20;
        double loud = 0;
        for (int k = 0; k < 3 && dry > 0; ++k) {
            const int64_t late = keys.late();
            for (int n = 40; n < 80; ++n) keys.note(n, 90);
            nap(1500);
            dry = std::min(dry, keys.late() - late);
            loud = cb.loud(cb.frames - 24000, cb.frames);
        }
        check(loud > 0.05, "forty held notes sound", loud);
        check(dry <= 4, "without the callback running dry, times", double(dry));
        keys.allOff();
        nap(1500);
        check(!keys.active(), "all off ends them, pedal and all");
        keys.select(font, 0, 1, 0.5f);
        for (int i = 0; i < 300 && !keys.ready(); ++i) nap(5);
        check(keys.ready(), "another patch of the same font");
        keys.select("/tmp/none.sf2", 0, 0, 0.5f);
        nap(60);
        check(!keys.ready() && !keys.error().empty(), "a font that isn't there says so");
        keys.select(font, 9, 9, 0.5f);
        nap(200);
        check(!keys.ready() && !keys.error().empty(), "so does a patch that isn't");
    }

    // In the engine: through its track's fader, with a count-in.
    {
        static LiveKeys keys;
        AudioEngine& e = AudioEngine::instance();
        e.openSong(5);
        e.setLiveSource(&keys);
        e.setTrackParams(5, 3, 0.5f, -1.0f, false, false, false, AudioEngine::kInputNone, false);
        e.setLiveTrack(3);
        oboe::FakeAir::reset();
        check(e.openStreams(1, 1, 48000, true).empty(), "streams open");
        keys.select(font, 0, 0, 0.5f);
        for (int i = 0; i < 300 && !keys.ready(); ++i) nap(5);
        // The fader glides from the middle to where the track has it; on a slow machine that isn't over yet.
        nap(150);
        oboe::FakeAir::reset();
        keys.note(60, 100);
        nap(400);
        auto side = [](int c) {
            std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
            float top = 0;
            for (size_t i = c; i < oboe::FakeAir::stereo.size(); i += 2) top = std::max(top, std::fabs(oboe::FakeAir::stereo[i]));
            return top;
        };
        check(side(0) > 0.01f && side(1) < 1e-4f, "played keys go through their track's pan", side(0));
        keys.note(60, 0);
        e.setMetronome(5, false, 120, 4);
        check(e.transportPlayAfter(24000), "plays after a count-in");
        nap(3);
        check(e.playhead() == 0, "the playhead waits for it", double(e.playhead()));
        for (int i = 0; i < 4000 && e.playhead() < 4800; ++i) nap(1);
        check(e.playhead() >= 4800, "and then runs", double(e.playhead()));
        check(!e.transportPlayAfter(0), "only from stopped");
        e.transportStopAll();
        // Whenever in a burst the start falls, nothing plays before the count.
        int early = 0;
        int64_t state[AudioEngine::kStateSlots];
        for (int i = 0; i < 400; ++i) {
            e.seek(0);
            nap(1);
            e.transportPlayAfter(2400000);
            nap(1);
            e.stateSnapshot(state);
            if (e.playhead() != 0) ++early;
            e.transportStopAll();
        }
        check(early == 0, "of 400 starts, ran before the count-in", early);
        e.shutdown();
    }
    std::printf(failures ? "%d FAILED\n" : "all keyboard checks passed\n", failures);
    return failures != 0;
}
