// Hearing yourself through the app, on the real AudioEngine and a simulated
// device whose microphone finishes its bursts at its own pace, the way a
// phone's does. A 440 Hz voice goes in; what comes out of the speaker must be
// the same unbroken tone. Any cut, gap or repeat shows as a jump that a pure
// sine can't make.
#include "AudioEngine.h"
#include "EffectHost.h"

#include <chrono>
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
bool waitFrames(int64_t n) {
    const int64_t until = oboe::FakeAir::outFrames.load() + n;
    for (int i = 0; i < 20000; ++i) {
        if (oboe::FakeAir::outFrames.load() >= until) return true;
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }
    return false;
}

struct Heard { int jumps = 0; int64_t silentFrames = 0; float peak = 0; };
// Counts every sample a 440 Hz sine could not have reached from the two before
// it. A 64-frame fade moves the residual by ~0.002 at this level, a cut by
// anything up to the full amplitude.
Heard listen(const std::vector<float>& stereo, size_t skip) {
    Heard h;
    const float c = 2.0f * std::cos(6.2831853f * 440.0f / 48000.0f);
    std::vector<float> x;
    for (size_t i = skip; i + 1 < stereo.size(); i += 2) x.push_back(stereo[i]);
    for (size_t i = 2; i < x.size(); ++i) {
        h.peak = std::max(h.peak, std::fabs(x[i]));
        if (std::fabs(x[i] - c * x[i - 1] + x[i - 2]) > 0.02f) ++h.jumps;
    }
    // Runs of silence inside the tone: a gap.
    int run = 0;
    for (float v : x) {
        if (std::fabs(v) < 1e-4f) ++run;
        else { if (run > 8) h.silentFrames += run; run = 0; }
    }
    return h;
}

// Forgets what was played without rewinding the device clock: the input
// stream's position counts from it.
void clearHeard() {
    std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
    oboe::FakeAir::played.clear();
    oboe::FakeAir::stereo.clear();
}

struct Case { const char* name; int burst, phase, jitter; };
}  // namespace

int main() {
    EffectHost::instance().scan("");
    const int64_t gen = 11;
    E.openSong(gen);
    // One armed vocal track, hear-yourself on, nothing on the timeline.
    E.setTrackParams(gen, 1, 1, 0, false, false, true, AudioEngine::kInputCh1, true);
    oboe::FakeAir::level = 0.0f;  // headphones: nothing comes back through the air
    oboe::FakeAir::voice = 0.5f;
    oboe::FakeAir::usPerBurst = 150;

    const Case cases[] = {
            {"input in step with the speaker", 0, 0, 0},
            {"same burst size, mic at its own phase (jitter +/-120)", 192, 96, 120},
            {"mic in 5 ms bursts against a 4 ms speaker", 240, 37, 0},
            {"mic in 2 ms bursts, jittery", 96, 11, 40},
            {"mic in 10 ms bursts (shared, not exclusive)", 480, 200, 30},
    };
    for (const Case& k : cases) {
        oboe::FakeAir::inBurst = k.burst;
        oboe::FakeAir::inPhase = k.phase;
        oboe::FakeAir::inJitter = k.jitter;
        check(E.openStreams(1, 1, 48000, true).empty(), std::string("streams open: ") + k.name);
        E.setInputGain(1.0f);
        waitFrames(48000 / 2);  // drain, prime, settle
        clearHeard();
        waitFrames(48000 * 3);
        std::vector<float> out;
        {
            std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
            out = oboe::FakeAir::stereo;
        }
        const Heard h = listen(out, 2 * 4800);
        std::printf("      %s: %d jumps, %lld frames of gap, peak %.3f",
                    k.name, h.jumps, static_cast<long long>(h.silentFrames), h.peak);
        std::printf(", %lld underruns, %lld skips, cushion %lld, delay %lld frames",
                    (long long)st(AudioEngine::kStMonitorUnderruns), (long long)st(AudioEngine::kStMonitorSkips),
                    (long long)st(AudioEngine::kStMonitorCushion), (long long)st(AudioEngine::kStMonitorFill));
        std::printf("\n");
        check(h.peak > 0.45f, std::string("the voice is heard: ") + k.name);
        check(h.jumps == 0 && h.silentFrames == 0, std::string("and heard unbroken: ") + k.name);
        // The cushion the jitter needs, plus at most one more burst: no
        // monitoring delay creeps in.
        const int64_t delay = st(AudioEngine::kStMonitorFill);
        check(delay <= std::max(k.burst, 192) * 2 + 192, std::string("with a short delay (") + std::to_string(delay) + " frames): " + k.name);
    }

    // A stall: the mic hands over nothing for 30 ms, then all of it at once.
    // That one is allowed to dip, once, and must recover on its own.
    oboe::FakeAir::inBurst = 192;
    oboe::FakeAir::inPhase = 50;
    oboe::FakeAir::inJitter = 0;
    check(E.openStreams(1, 1, 48000, true).empty(), "streams open for the stall");
    waitFrames(48000 / 2);
    const int64_t before = st(AudioEngine::kStMonitorUnderruns);
    oboe::FakeAir::inPhase = 50 - 1440;  // the mic falls 30 ms behind
    waitFrames(48000);
    clearHeard();
    waitFrames(48000 * 2);
    std::vector<float> out;
    {
        std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
        out = oboe::FakeAir::stereo;
    }
    const Heard h = listen(out, 0);
    check(st(AudioEngine::kStMonitorUnderruns) - before <= 2, "a mic stall costs one dip, not a stream of them");
    check(h.jumps == 0 && h.silentFrames == 0, "and the voice comes back unbroken (" + std::to_string(h.jumps) + " jumps)");
    oboe::FakeAir::inPhase = 50;

    // Output buffer: starts at two bursts, grows one burst per reported dropout.
    oboe::FakeAir::inBurst = 0;
    check(E.openStreams(1, 1, 48000, true).empty(), "streams open for the buffer check");
    waitFrames(4800);
    check(st(AudioEngine::kStOutputBuffer) == 2 * 192, "the speaker buffer starts at two bursts (" + std::to_string(st(AudioEngine::kStOutputBuffer)) + ")");
    oboe::FakeAir::xruns = oboe::FakeAir::xruns.load() + 1;
    waitFrames(48000 / 4);
    check(st(AudioEngine::kStOutputBuffer) == 3 * 192, "and grows a burst after a dropout (" + std::to_string(st(AudioEngine::kStOutputBuffer)) + ")");
    check(st(AudioEngine::kStXRuns) == 1, "which is counted (" + std::to_string(st(AudioEngine::kStXRuns)) + ")");

    // What a full vocal rack with live pitch correction costs per speaker
    // burst. Desktop time, so only a floor for the phone: the point is the
    // headroom against the 4 ms a 192-frame burst lasts.
    {
        const std::vector<std::string> rack = {"builtin:paw_filter", "builtin:paw_comp", "builtin:tap_deesser",
                                               "builtin:paw_eq3", "builtin:tap_tubewarmth", "builtin:paw_tune",
                                               "builtin:paw_comp", "builtin:paw_reverb"};
        EffectChain* chain = EffectHost::instance().buildChain(rack, {}, {}, {}, 48000, 8192);
        check(chain && chain->unitCount() == rack.size(), "a full vocal rack with pitch correction builds");
        if (chain) {
            std::vector<float> buf(192 * 2);
            const int blocks = 48000 * 10 / 192;
            const auto t0 = std::chrono::steady_clock::now();
            for (int b = 0; b < blocks; ++b) {
                for (int i = 0; i < 192; ++i)
                    buf[2 * i] = buf[2 * i + 1] = 0.4f * std::sin(6.2831853f * 220.0f * static_cast<float>(b * 192 + i) / 48000.0f);
                chain->process(buf.data(), 192);
            }
            const double us = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - t0).count() / blocks;
            std::printf("      vocal rack: %.1f us per 192-frame burst on this desktop (%.0fx real time)\n", us, 4000.0 / us);
            check(us < 400.0, "and runs in under a tenth of a burst here");
            delete chain;
        }
    }

    E.closeStreams();
    E.shutdown();
    std::printf("%d monitoring checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
