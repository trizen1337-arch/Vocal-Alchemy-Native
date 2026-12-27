// A deterministic stereo test signal through the actual WAV exporter and
// the simulated Oboe output. No microphone, device or prepared song needed.
// SPDX-License-Identifier: GPL-3.0-or-later
#include "AudioEngine.h"
#include "EffectHost.h"
#include "Mixdown.h"
#include "fx_kit.h"

#include <chrono>
#include <thread>

namespace {
constexpr int rate = 48000;
constexpr const char* in = "/tmp/va_routing_in.wav";
constexpr const char* out = "/tmp/va_routing_out.wav";

void input() {
    WavWriter file;
    file.open(in, rate, WavWriter::Format::Float32, 2);
    std::vector<float> samples(2 * rate, .25f);
    file.writeSamples(reinterpret_cast<const uint8_t*>(samples.data()), samples.size() * sizeof(float));
    file.finalize();
}

std::vector<float> bounce(const std::vector<MixdownTrack>& tracks) {
    MixdownOptions options;
    options.format = WavWriter::Format::Float32;
    options.exactFrames = rate;
    auto error = renderMixdown(tracks, {}, {}, {}, rate, out, options);
    WavReader file;
    std::vector<float> samples(2 * rate);
    const bool ok = error.empty() && file.open(out, error) && file.frames() == rate;
    check(ok, "export has the requested duration %s", error.c_str());
    if (ok) file.readFrames(0, rate, samples.data(), 2);
    return samples;
}

void clockAndLevels() {
    Routing r;
    r.gain = {{5, 5}, {-1, .2f}, {2, 0}, {5, 1.5f}};
    r.prepare();
    check(r.gain.size() == 2 && r.gain.back().value == 1.5f, "invalid times removed, last edit wins");
    float src[16], dst[16] = {};
    std::fill_n(src, 16, 1.f);
    MixGraph graph;
    graph.add(1, src, std::make_shared<Routing>(r));
    graph.connect();
    graph.paths();
    const MixClock clock{7, 2, 6};
    MixGraph::mix(graph[0], dst, 8, clock.behind(3), 1, 0);
    const float expected[] = {1, 1.5f, 0, .5f, 1, 1.5f, 0, .5f};
    bool match = true;
    for (int i = 0; i < 8; ++i) match &= dst[2 * i] == expected[i] && dst[2 * i + 1] == expected[i];
    check(match, "delayed automation wraps at the exact sample within a callback");
    MixGraph::Latency latency;
    latency.add(false, 192);
    latency.add(true, 512);
    latency.add(false, 64);
    check(latency.total() == 704 && latency.wait(false, 64) == 128 && latency.wait(true, 0) == 512,
          "return and source delays compensated independently");
}

void routed() {
    MixdownTrack t, bus, echo;
    t.id = 1;
    ClipRef clip;
    clip.path = in;
    clip.length = rate;
    t.clips = {clip};
    bus.id = 2;
    bus.routing.bus = true;
    bus.gain = .5f;
    echo = bus;
    echo.id = 3;
    t.routing.output = bus.id;
    t.gain = .5f;
    t.pan = 1;
    t.routing.sends = {{3, .25f, true, {}}};
    auto test = [&](float l, float r, const char* reason) {
        auto audio = bounce({bus, t, echo});
        check(audio[24000] == l && audio[24001] == r, "%s (%.6f, %.6f)", reason, audio[24000], audio[24001]);
    };
    test(.03125f, .09375f, "group replaces direct output, pre tap bypasses volume and pan");
    t.routing.sends.front().pre = false;
    test(0, .078125f, "post tap includes fader and pan");
    t.routing.sends.front().automation = {{6000, 0}, {18000, 1}};
    t.routing.pan = {{0, -1}};
    t.routing.gain = {{0, .5f}};
    test(.046875f, .046875f, "post tap follows source and send automation");
    echo.solo = true;
    test(.015625f, .015625f, "solo return excludes direct and group output");
    t.mute = true;
    test(0, 0, "muting a source silences its sends");
    echo.solo = t.mute = false;
    t.solo = true;
    bus.mute = true;
    test(.015625f, .015625f, "solo source keeps its unmuted return");
    bus.mute = false;
    bus.routing.gain = {{0, .5f}};
    t.routing.gain = {{0, .25f}, {rate, 1.25f}};
    t.routing.sends.front().automation = {{0, 0}, {rate, 1}};
    auto reference = bounce({bus, t, echo});

    auto& engine = AudioEngine::instance();
    const int64_t gen = 120;
    engine.openSong(gen);
    for (auto* strip : {&bus, &t, &echo}) {
        engine.setTrackParams(gen, strip->id, strip->gain, strip->pan, strip->mute, strip->solo, false,
                              AudioEngine::kInputNone, false);
        engine.setRouting(gen, strip->id, strip->routing);
        engine.syncTrackClips(gen, strip->id, strip->clips);
    }
    check(engine.openStreams(1, 1, rate, true).empty(), "fake output opens");
    engine.seek(0);
    std::this_thread::sleep_for(std::chrono::milliseconds(100));
    engine.transportPlayPause();
    for (int i = 0; i < 4000 && engine.playhead() < rate; ++i)
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    engine.transportStopAll();
    engine.closeStreams();
    engine.shutdown();
    const auto& live = oboe::FakeAir::played;
    auto first = std::find_if(live.begin(), live.end(), [](float x) { return x != 0; });
    bool enough = live.end() - first >= rate - 192;
    float diff = 0;
    if (enough) for (int i = 6000; i < rate - 192; ++i)
        diff = std::max(diff, std::fabs(first[i] - reference[2 * i]));
    check(enough && diff < .00002f, "live group and send curves agree with float bounce (max error %.7f)", diff);
}
} // namespace

int main() {
    gVerbose = true;
    EffectHost::instance().scan("");
    input();
    clockAndLevels();
    routed();
    std::remove(in);
    std::remove(out);
    printf("%d routing checks, %d failed\n", gChecks, gFailures);
    return gFailures ? 1 : 0;
}
