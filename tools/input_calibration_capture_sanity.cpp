#include "AudioEngine.h"

#include <cstdio>
#include <stdexcept>

using namespace std::chrono_literals;

namespace {
void require(bool ok, const char* what) {
    if (!ok) throw std::runtime_error(what);
    std::printf("PASS %s\n", what);
}

template<class F> bool waitFor(F f) {
    for (int i = 0; i < 1500; ++i) {
        if (f()) return true;
        std::this_thread::sleep_for(2ms);
    }
    return false;
}

bool arrived(AudioEngine& engine, const char* status) {
    return waitFor([&] { return engine.inputCalibrationStatus() == status; });
}
}

int main() try {
    AudioEngine& engine = AudioEngine::instance();
    require(!engine.beginInputCalibration(true).empty(), "missing microphone is unavailable");
    oboe::FakeAir::micChannels = 2;
    oboe::FakeAir::level = 0;
    require(engine.openStreams(1, 1, 48000, false).empty(), "open negotiated stereo input");
    engine.openSong(17);
    engine.setTrackParams(17, 1, 1, 0, false, false, true, AudioEngine::kInputStereo, false);

    require(!engine.beginInputCalibration(false).empty(), "performance requires the explicit quiet stage");
    require(engine.beginInputCalibration(true).empty() && arrived(engine, "quiet ready"), "collect quiet through existing microphone callbacks");
    const auto version = engine.inputCalibrationVersion();
    oboe::FakeAir::voice = 0.25f;
    require(engine.beginInputCalibration(false).empty() && arrived(engine, "complete"), "collect performance only after an explicit start");
    const auto result = engine.finishInputCalibration(version);
    require(result.find("48000 Hz, 2 channel(s)") != std::string::npos &&
            result.find("Channel 2\nSignal: present") != std::string::npos &&
            result.find("Noise floor: -120.0 dBFS") != std::string::npos,
            "return negotiated format and per-channel quiet and performance measurements");
    require(engine.inputCalibrationStatus() == "idle" && engine.finishInputCalibration(version).empty(), "consume and discard the PCM windows");

    require(engine.beginInputCalibration(true).empty(), "start a cancellable quiet stage");
    const auto cancelled = engine.inputCalibrationVersion();
    engine.cancelInputCalibration();
    require(engine.inputCalibrationStatus() == "idle" && engine.finishInputCalibration(cancelled).empty() &&
            engine.inputCalibrationVersion() != cancelled, "cancel discards partial capture and invalidates its token");

    require(engine.beginInputCalibration(true).empty(), "start a stage on the current route");
    const auto stale = engine.inputCalibrationVersion();
    oboe::FakeAir::micChannels = 1;
    require(engine.openStreams(1, 1, 48000, false).empty() && engine.inputCalibrationVersion() != stale &&
            engine.finishInputCalibration(stale).empty(), "negotiated route change clears capture");
    oboe::FakeAir::micChannels = 2;
    require(engine.openStreams(1, 1, 48000, false).empty() && engine.beginInputCalibration(true).empty(), "start before simulated device loss");
    oboe::FakeAir::micDisconnected = true;
    require(arrived(engine, "Microphone capture was interrupted. Reconnect the input and retry."), "disconnect is a capture interruption");
    oboe::FakeAir::micDisconnected = false;
    require(engine.openStreams(1, 1, 48000, false).empty() && engine.beginInputCalibration(true).empty(), "restart after reconnecting");
    oboe::FakeAir::inputXruns += 1;
    require(arrived(engine, "The microphone reported a capture discontinuity. Repeat calibration."), "input xrun is a capture discontinuity");

    InputCalibrationCapture handoff;
    AudioRouteReport route;
    route.rate = 48000; route.channels = 1; route.format = oboe::AudioFormat::I16;
    handoff.begin(route);
    const uint8_t invalidFrame[]{0};
    handoff.offer(invalidFrame, 1, 1);
    require(handoff.failure() == InputCalibrationCapture::Failure::AnalysisGap, "transport format loss is classified separately from capture loss");

    oboe::FakeAir::voice = 0;
    oboe::FakeAir::dcOffset = .25f;
    engine.setInputGain(2);
    require(engine.beginInputCalibration(true).empty(), "start before the artist presses Record");
    const auto replaced = engine.inputCalibrationVersion();
    require(engine.toggleRecordSession(17, "/tmp", "va_calibration_pcm", 0, 48000) == AudioEngine::kRecToggleStarted,
            "recording takes priority over calibration");
    require(engine.inputCalibrationVersion() != replaced && !engine.beginInputCalibration(true).empty(),
            "calibration is invalidated and blocked during recording");
    require(waitFor([&] {
        int64_t state[AudioEngine::kStateSlots];
        engine.stateSnapshot(state);
        return state[AudioEngine::kStRecResultReady] != 0;
    }), "finish the normal take");
    const auto record = engine.recordResultLongs();
    const auto paths = engine.recordResultPaths();
    require(record.size() == 6 && record[1] == 0 && record[2] == 1 && record[5] == 48000 && paths.size() == 1,
            "recording preserves all frames after cancelling calibration");
    WavReader reader;
    std::string error;
    require(reader.open(paths[0], error) && reader.channels() == 2 && reader.frames() == 48000,
            "recorded stream retains its stereo format");
    std::vector<float> pcm(96000);
    require(reader.readFrames(0, 48000, pcm.data(), 2) == 48000, "read the whole stereo recording");
    bool unchanged = true;
    for (size_t i = 0; i < pcm.size(); ++i) unchanged &= pcm[i] == (i % 2 ? -.25f : .25f);
    require(unchanged, "every recorded sample equals the raw input despite monitor gain and prior calibration");
    std::remove(paths[0].c_str());
    engine.closeStreams();
    engine.shutdown();
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr, "FAIL %s\n", error.what());
    return 1;
}
