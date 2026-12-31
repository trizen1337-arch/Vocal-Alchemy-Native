#include "AudioEngine.h"

#include <cstdio>
#include <stdexcept>
#include <sstream>
#include <string>
#include <thread>

namespace {
using namespace std::chrono_literals;

void require(bool passed, const char* what) {
    if (!passed) throw std::runtime_error(what);
    std::printf("PASS  %s\n", what);
}

template<class F> bool waitFor(F f) {
    for (int i = 0; i < 1000; ++i) {
        if (f()) return true;
        std::this_thread::sleep_for(2ms);
    }
    return false;
}

int64_t state(AudioEngine& engine, int key) {
    int64_t out[AudioEngine::kStateSlots];
    engine.stateSnapshot(out);
    return out[key];
}

int64_t field(const std::string& report, const char* key) {
    const auto label = std::string("\"") + key + "\":";
    auto at = report.find(label);
    if (at == std::string::npos) throw std::runtime_error("missing diagnostic field " + label);
    return std::stoll(report.substr(at + label.size()));
}
}

int main() try {
    auto& engine = AudioEngine::instance();
    engine.setAudioDiagnostics(true);
    oboe::FakeAir::outputRate = 44100;
    require(engine.openStreams(1, 1, 48000, false).find("Output can't use") != std::string::npos,
            "reject an output rate different from the project");
    oboe::FakeAir::outputRate = 48000;
    oboe::FakeAir::inputRate = 44100;
    require(engine.openStreams(1, 1, 48000, false).find("Microphone can't use") != std::string::npos,
            "reject an input rate different from the project");
    oboe::FakeAir::inputRate = 48000;
    oboe::FakeAir::micRejectsStereo = true;
    require(engine.openStreams(1, 1, 48000, false).empty(), "retry a USB input that only opens mono");
    auto report = engine.audioDiagnostics();
    require(report.find("\"channels\":1,\"requestedChannels\":1") != std::string::npos,
            "report the mono fallback and negotiated format");
    const int before = oboe::FakeAir::bufferSize.load();
    oboe::FakeAir::inputXruns = 7;
    require(waitFor([&] { return field(engine.audioDiagnostics(), "inputXrunsOnStream") == 7; }),
            "count input xruns independently");
    require(oboe::FakeAir::bufferSize == before && field(engine.audioDiagnostics(), "outputXrunsOnStream") == 0,
            "input xruns leave the speaker buffer and output counter alone");
    oboe::FakeAir::xruns = 3;
    require(waitFor([&] { return field(engine.audioDiagnostics(), "outputXrunsOnStream") == 3; }),
            "count output xruns independently");

    engine.closeStreams();
    oboe::FakeAir::micRejectsStereo = false;
    oboe::FakeAir::micChannels = 2;
    oboe::FakeAir::voice = 1.15f;
    require(engine.openStreams(1, 1, 48000, false).empty(), "open stereo USB input after a route change");
    engine.openSong(4);
    engine.setTrackParams(4, 1, 1, 0, false, false, true, AudioEngine::kInputCh1, false);
    require(engine.toggleRecordSession(4, "/tmp", "va_usb_audio_diagnostics", 0) == AudioEngine::kRecToggleStarted,
            "start recording with diagnostics enabled");
    require(waitFor([&] { return state(engine, AudioEngine::kStRecFrames) >= 24000; }),
            "capture a stereo input long enough to cross callback boundaries");
    report = engine.audioDiagnostics();
    require(field(report, "clippedSamples") > 0 && field(report, "samples") >= 24000,
            "measure raw capture levels and clipping without storing sample data");
    oboe::FakeAir::micDisconnected = true;
    require(waitFor([&] { return state(engine, AudioEngine::kStDeviceLost) != 0; }), "detect read-side USB loss");
    require(waitFor([&] { return field(engine.audioDiagnostics(), "recordInterruptions") == 1; }),
            "mark one interruption across repeated disconnected reads");
    require(waitFor([&] { return state(engine, AudioEngine::kStRecResultReady) != 0; }),
            "finalize the captured take after USB loss");
    const auto result = engine.recordResultLongs();
    require(result.size() >= 6 && result[1] == 0 && result[2] == 1 && result[5] >= 24000,
            "preserve the already recorded frames");
    for (const auto& file : engine.recordResultPaths()) std::remove(file.c_str());
    oboe::FakeAir::micDisconnected = false;
    require(engine.openStreams(1, 1, 48000, false).empty(), "reopen after USB input returns");
    require(field(engine.audioDiagnostics(), "successfulStreamOpens") == 3, "count successful route recovery");
    engine.setAudioDiagnostics(false);
    const auto callbacks = field(engine.audioDiagnostics(), "callbacks");
    std::this_thread::sleep_for(30ms);
    require(field(engine.audioDiagnostics(), "callbacks") == callbacks, "stop collecting callback statistics");

    oboe::FakeAir::drift = 400;
    oboe::FakeAir::inBurst = 240;
    oboe::FakeAir::inJitter = 24;
    constexpr int64_t frames = 20 * 48000;
    require(engine.toggleRecordSession(4, "/tmp", "va_usb_skew", 0, frames) == AudioEngine::kRecToggleStarted,
            "start extended capture with uneven input bursts and independent clock skew");
    require(waitFor([&] { return state(engine, AudioEngine::kStRecResultReady) != 0; }),
            "finish the skewed capture at its frame limit");
    const auto skew = engine.recordResultLongs();
    require(skew.size() >= 6 && skew[1] == 0 && skew[2] == 1 && skew[5] == frames,
            "preserve all extended capture frames despite simulated clock skew and jitter");
    for (const auto& file : engine.recordResultPaths()) std::remove(file.c_str());

    AudioDiagnostics diagnostics;
    diagnostics.set(true);
    for (int frames : {64, 256, 128}) { AudioDiagnostics::Callback timing(diagnostics, frames); }
    RingBuffer ring(8);
    const std::array<uint8_t, 6> bytes{};
    require(ring.write(bytes.data(), bytes.size()), "queue a frame-aligned chunk");
    if (!ring.write(bytes.data(), bytes.size())) diagnostics.overflow(3);
    std::ostringstream summary;
    diagnostics.print(summary);
    require(field(summary.str(), "minCallbackFrames") == 64 && field(summary.str(), "maxCallbackFrames") == 256,
            "report variable callback lengths");
    require(field(summary.str(), "recordRingOverflows") == 1 && field(summary.str(), "recordDroppedFrames") == 3,
            "report overflow without claiming those frames were stored");
    engine.closeStreams();
    require(engine.openDemandStreams(0, 1, 48000, false).empty(), "idle Android route opens only output");
    require(state(engine, AudioEngine::kStOutputOpen) && !state(engine, AudioEngine::kStInputOpen),
            "idle has no input capture");
    engine.transportPlayPause();
    require(waitFor([&] { return state(engine, AudioEngine::kStPlayhead) > 10000; }), "output rolls with no microphone");
    const auto beforeInput = state(engine, AudioEngine::kStPlayhead);
    oboe::FakeAir::inputRate = 44100;
    require(!engine.openDemandStreams(1, 1, 48000, false).empty() &&
            !state(engine, AudioEngine::kStInputOpen) && state(engine, AudioEngine::kStTransport),
            "input negotiation failure leaves playback running");
    oboe::FakeAir::inputRate = 48000;
    require(engine.openDemandStreams(1, 1, 48000, false).empty() && state(engine, AudioEngine::kStInputOpen),
            "input starts after explicit demand");
    engine.releaseIdleInput();
    require(!state(engine, AudioEngine::kStInputOpen) && state(engine, AudioEngine::kStTransport) &&
            state(engine, AudioEngine::kStPlayhead) >= beforeInput, "release while playing preserves the transport");
    engine.transportStopAll();
    require(engine.openDemandStreams(1, 1, 48000, false).empty(), "reacquire input for a take");
    engine.seek(12000);
    require(engine.toggleRecordSession(4, "/tmp", "va_demand_take", 0, 24000) == AudioEngine::kRecToggleStarted,
            "start a take with demand-opened input");
    require(!engine.openDemandStreams(0, 1, 48000, false).empty(),
            "input-only route change is refused while a take owns the input");
    engine.releaseIdleInput();
    require(state(engine, AudioEngine::kStInputOpen), "background release keeps an active take");
    require(waitFor([&] { return state(engine, AudioEngine::kStRecResultReady) != 0; }),
            "demand-opened input completes the take");
    const auto demand = engine.recordResultLongs();
    // A microphone opened on its own can have nothing yet at the very first burst (the fake's is 192 frames). The take
    // begins with the next one, says so, and is as long as was asked: what it says is where it is put.
    require(demand.size() >= 6 && (demand[0] == 12000 || demand[0] == 12192) && demand[1] == 0 && demand[2] == 1 && demand[5] == 24000,
            "store the complete take, from where it says it began");
    for (const auto& file : engine.recordResultPaths()) std::remove(file.c_str());
    engine.releaseIdleInput();
    require(!state(engine, AudioEngine::kStInputOpen) && state(engine, AudioEngine::kStOutputOpen),
            "after the take, close input and leave output open");
    engine.closeStreams();
    engine.shutdown();
    return 0;
} catch (const std::exception& e) {
    std::fprintf(stderr, "FAIL  %s\n", e.what());
    return 1;
}
