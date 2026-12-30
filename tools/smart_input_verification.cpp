#include "AudioEngine.h"

#include <cstdio>
#include <stdexcept>
#include <string>

using namespace std::chrono_literals;

namespace {
int checks = 0;
void require(bool ok, const char* what) {
    if (!ok) throw std::runtime_error(what);
    ++checks;
    std::printf("PASS  %s\n", what);
}
template <class F> bool waitFor(F f, int ms = 6000) {
    for (int i = 0; i < ms / 2; ++i) {
        if (f()) return true;
        std::this_thread::sleep_for(2ms);
    }
    return false;
}
int64_t state(AudioEngine& e, int key) {
    int64_t out[AudioEngine::kStateSlots];
    e.stateSnapshot(out);
    return out[key];
}
int64_t field(const std::string& report, const char* key) {
    const auto label = std::string("\"") + key + "\":";
    const auto at = report.find(label);
    if (at == std::string::npos) throw std::runtime_error("missing field " + label);
    if (report.compare(at + label.size(), 4, "null") == 0) return -1;
    return std::stoll(report.substr(at + label.size()));
}
AudioRouteReport route(int rate, int channels, oboe::AudioFormat f) {
    AudioRouteReport r;
    r.rate = rate; r.channels = channels; r.format = f;
    return r;
}

// Every format and channel count the engine accepts, in bursts that don't
// divide the window: whole, in order, not one byte more.
void windowsAreWhole() {
    using F = oboe::AudioFormat;
    bool whole = true;
    for (int rate : {44100, 48000, 96000}) for (int channels : {1, 2}) for (F f : {F::I16, F::I24, F::I32, F::Float}) {
        const size_t stride = channels * AudioRouteReport::sampleBytes(f);
        InputCalibrationCapture cap;
        cap.begin(route(rate, channels, f));
        uint32_t at = 0;
        std::vector<uint8_t> burst(997 * stride);
        const auto feed = [&](InputCalibrationCapture::Phase until) {
            at = 0;
            for (int i = 0; i < 100000 && cap.state() != until; ++i) {
                for (auto& b : burst) b = static_cast<uint8_t>((at++ * 2654435761u) >> 24);
                cap.offer(burst.data(), 997, stride);
            }
        };
        feed(InputCalibrationCapture::QuietDone);
        cap.quietAccepted();
        cap.offer(burst.data(), 997, stride);  // between the steps nothing is taken
        whole &= cap.state() == InputCalibrationCapture::Ready;
        cap.next();
        feed(InputCalibrationCapture::Complete);
        cap.offer(burst.data(), 997, stride);
        const auto w = cap.take();
        whole &= w.quiet.size() == size_t(rate) * 2 * stride && w.performance.size() == size_t(rate) * 3 * stride;
        for (const auto* v : {&w.quiet, &w.performance})
            for (size_t i = 0; i < v->size(); ++i) whole &= (*v)[i] == static_cast<uint8_t>((static_cast<uint32_t>(i) * 2654435761u) >> 24);
    }
    require(whole, "both windows are whole and in order for 44.1, 48 and 96 kHz, mono and stereo, all four sample formats");
}

// The singer changes their mind at any moment while the callback writes.
void cancelledAnyTime() {
    InputCalibrationCapture cap;
    std::atomic<bool> run{true};
    std::atomic<int64_t> offered{0};
    std::thread callback([&] {
        std::vector<int16_t> burst(192 * 2);
        int16_t n = 0;
        while (run) {
            for (auto& s : burst) s = n++;
            cap.offer(reinterpret_cast<const uint8_t*>(burst.data()), 192, 4);
            ++offered;
        }
    });
    int whole = 0, cut = 0;
    bool clean = true;
    for (int round = 0; round < 400; ++round) {
        cap.begin(route(8000, 2, oboe::AudioFormat::I16));
        if (round % 4) {
            for (int spin = 0; spin < (round * 37) % 2000; ++spin) std::atomic_signal_fence(std::memory_order_seq_cst);
            cap.clear();
            clean &= cap.state() == InputCalibrationCapture::Idle;
            ++cut;
            continue;
        }
        if (!waitFor([&] { return cap.state() == InputCalibrationCapture::QuietDone; })) { clean = false; break; }
        cap.quietAccepted();
        cap.next();
        if (!waitFor([&] { return cap.state() == InputCalibrationCapture::Complete; })) { clean = false; break; }
        const auto w = cap.take();
        for (const auto* v : {&w.quiet, &w.performance}) {
            const auto* s = reinterpret_cast<const int16_t*>(v->data());
            for (size_t i = 1; i < v->size() / 2; ++i) clean &= static_cast<int16_t>(s[i - 1] + 1) == s[i];
        }
        ++whole;
    }
    run = false;
    callback.join();
    require(clean && whole == 100 && cut == 300, "100 windows without a gap and 300 cancels at any moment, against a running callback");
}

std::string calibrate(AudioEngine& e, float quiet, float voice) {
    oboe::FakeAir::voice = quiet;
    if (!e.beginInputCalibration(true).empty() || !waitFor([&] { return e.inputCalibrationStatus() == "quiet ready"; })) return {};
    oboe::FakeAir::voice = voice;
    if (!e.beginInputCalibration(false).empty() || !waitFor([&] { return e.inputCalibrationStatus() == "complete"; })) return {};
    return e.finishInputCalibration(e.inputCalibrationVersion());
}

// One take of exactly [frames], and whether each sample is what the mic gave:
// the left channel, and the right one that the fake delivers upside down.
bool takeIsRaw(AudioEngine& e, const char* name, int64_t frames, float dc, const std::function<void()>& meanwhile = {}) {
    if (e.toggleRecordSession(17, "/tmp", name, 0, frames) != AudioEngine::kRecToggleStarted) return false;
    if (meanwhile) meanwhile();
    if (!waitFor([&] { return state(e, AudioEngine::kStRecResultReady) != 0; }, 30000)) return false;
    const auto longs = e.recordResultLongs();
    const auto paths = e.recordResultPaths();
    if (longs.size() != 6 || longs[1] != 0 || longs[5] != frames || paths.size() != 1) return false;
    WavReader reader;
    std::string error;
    bool raw = reader.open(paths[0], error) && reader.channels() == 2 && reader.frames() == frames;
    std::vector<float> pcm(frames * 2);
    raw = raw && reader.readFrames(0, frames, pcm.data(), 2) == frames;
    const float want = static_cast<float>(std::lround(dc * 32767.0f)) / 32768.0f;
    for (size_t i = 0; raw && i < pcm.size(); ++i) raw = std::abs(pcm[i] - (i % 2 ? -want : want)) < 1e-7f;
    std::remove(paths[0].c_str());
    return raw;
}

InputCalibration::Channel analyzed(oboe::AudioFormat f, const void* data, size_t bytes, int channels = 1) {
    const std::vector<uint8_t> silence(48000 * channels * AudioRouteReport::sampleBytes(f));
    return InputCalibration::analyze(route(48000, channels, f), {silence.data(), silence.size()},
                                     {static_cast<const uint8_t*>(data), bytes}).channels.back();
}
bool advises(const InputCalibration::Channel& c, InputCalibration::Advice a) {
    return std::find(c.recommendations.begin(), c.recommendations.end(), a) != c.recommendations.end();
}
}  // namespace

int main() try {
    windowsAreWhole();
    cancelledAnyTime();

    AudioEngine& e = AudioEngine::instance();
    oboe::FakeAir::micChannels = 2;
    oboe::FakeAir::level = 0;
    require(e.openStreams(1, 1, 48000, false).empty(), "open a stereo USB input");
    e.openSong(17);
    e.setTrackParams(17, 1, 1, 0, false, false, true, AudioEngine::kInputStereo, false);

    // Uneven bursts and a mic clock of its own, as USB has them.
    oboe::FakeAir::inBurst = 240;
    oboe::FakeAir::inJitter = 24;
    oboe::FakeAir::drift = 400;
    int good = 0;
    for (int i = 0; i < 10; ++i) good += calibrate(e, 0, 0.25f).find("Peak: -12.0 dBFS\nRMS: -15.1 dBFS") != std::string::npos;
    require(good == 10, "ten calibrations in a row on uneven bursts and a drifting clock read the same levels");
    oboe::FakeAir::drift = 0;

    // The two counters.
    e.setAudioDiagnostics(true);
    const auto in0 = field(e.audioDiagnostics(), "inputXrunsOnStream"), out0 = field(e.audioDiagnostics(), "outputXrunsOnStream");
    const int buffer = oboe::FakeAir::bufferSize;
    oboe::FakeAir::voice = 0;
    require(e.beginInputCalibration(true).empty(), "measure quiet while the speaker stumbles");
    oboe::FakeAir::xruns += 5;
    require(waitFor([&] { return e.inputCalibrationStatus() != "capturing"; }) && e.inputCalibrationStatus() == "quiet ready",
            "an output xrun doesn't spoil the measurement of the input");
    require(waitFor([&] { return field(e.audioDiagnostics(), "outputXrunsOnStream") == out0 + 5; }) &&
            field(e.audioDiagnostics(), "inputXrunsOnStream") == in0, "five output xruns count as output, none as input");
    require(waitFor([&] { return oboe::FakeAir::bufferSize > buffer; }), "output xruns grow the speaker buffer");
    std::this_thread::sleep_for(50ms);
    const int grown = oboe::FakeAir::bufferSize;
    oboe::FakeAir::inputXruns += 4;
    require(waitFor([&] { return field(e.audioDiagnostics(), "inputXrunsOnStream") == in0 + 4; }) &&
            field(e.audioDiagnostics(), "outputXrunsOnStream") == out0 + 5 && oboe::FakeAir::bufferSize == grown,
            "four input xruns count as input alone and leave the speaker buffer");
    require(e.inputCalibrationStatus() == "quiet ready" && e.beginInputCalibration(false).empty() &&
            waitFor([&] { return e.inputCalibrationStatus() == "complete"; }), "an xrun between the two steps doesn't spoil either");
    require(state(e, AudioEngine::kStXRuns) >= 9, "the dropouts shown in the app are still both together");
    require(e.openStreams(1, 1, 48000, false).empty() && field(e.audioDiagnostics(), "inputXrunsOnStream") == 0 &&
            field(e.audioDiagnostics(), "observedInputXruns") == 4 && field(e.audioDiagnostics(), "observedOutputXruns") == 5,
            "a new route starts its own counts at zero and the session's go on");

    // Takes. The mic is a steady level here, so every sample is known.
    oboe::FakeAir::voice = 0;
    oboe::FakeAir::dcOffset = 0.25f;
    require(!calibrate(e, 0, 0).empty(), "calibrate, then record on the same route");
    e.setInputGain(4);
    require(takeIsRaw(e, "va_si_after", 96000, 0.25f), "a take after a finished calibration is the raw input, sample for sample");
    require(takeIsRaw(e, "va_si_polled", 96000, 0.25f, [&] {
        for (int i = 0; i < 40; ++i) { e.audioDiagnostics(); e.inputCalibrationStatus(); e.beginInputCalibration(true); }
    }), "so is a take while the panel and the report keep asking");
    e.setAudioDiagnostics(false);
    require(takeIsRaw(e, "va_si_off", 96000, 0.25f), "and a take with diagnostics off");
    e.setInputGain(1);
    oboe::FakeAir::dcOffset = 0;

    require(e.beginInputCalibration(true).empty(), "start a calibration before cancelling manually");
    e.cancelInputCalibration();
    oboe::FakeAir::dcOffset = 0.25f;
    require(takeIsRaw(e, "va_si_cancelled", 48000, 0.25f), "every PCM sample stays raw after explicit cancellation");
    require(e.beginInputCalibration(true).empty(), "start a calibration before reopening the stream");
    require(e.openStreams(1, 1, 48000, false).empty(), "reopen the calibrated route");
    require(takeIsRaw(e, "va_si_reopened", 48000, 0.25f), "every PCM sample stays raw after the route is reopened");
    oboe::FakeAir::dcOffset = 0;

    // A worker still analysing when the singer presses Record.
    require(e.beginInputCalibration(true).empty() && waitFor([&] { return e.inputCalibrationStatus() == "quiet ready"; }) &&
            e.beginInputCalibration(false).empty() && waitFor([&] { return e.inputCalibrationStatus() == "complete"; }), "fill both windows");
    std::string report = "not yet";
    std::thread worker([&, v = e.inputCalibrationVersion()] { report = e.finishInputCalibration(v); });
    oboe::FakeAir::dcOffset = 0.25f;
    const bool raw = takeIsRaw(e, "va_si_worker", 48000, 0.25f);
    worker.join();
    oboe::FakeAir::dcOffset = 0;
    require(raw && report != "not yet", "a take started during the analysis is raw as well");

    // --- calibration defect regressions ------------------------------------------------
    using InputCalibration::Advice;
    std::vector<float> clap(48000 * 3, 0.0f);
    for (int i = 0; i < 240; ++i) clap[48000 + i] = static_cast<float>(0.6 * std::sin(6.283185307 * 1000 * i / 48000));
    const auto short_ = analyzed(oboe::AudioFormat::Float, clap.data(), clap.size() * 4);
    std::printf("      a 5 ms sound at 0.6: %.1f dBFS RMS, %.1f dB headroom\n", 20 * std::log10(short_.signal.acRms), short_.signal.headroomDb());
    require(!advises(short_, Advice::RaiseInput), "SI-1 a short loud sound with 4.4 dB of headroom never suggests more gain");

    std::vector<float> flat(48000, 0.0f);
    for (int i = 0; i < 48000; ++i) flat[i] = std::max(0.0f, std::min(32767.0f / 32768.0f, 1.5f * std::sin(6.2831853f * 200 * i / 48000)));
    const auto float16 = analyzed(oboe::AudioFormat::Float, flat.data(), flat.size() * 4);
    std::vector<int16_t> flat16(48000);
    for (int i = 0; i < 48000; ++i) flat16[i] = static_cast<int16_t>(flat[i] * 32768.0f);
    const auto pcm16 = analyzed(oboe::AudioFormat::I16, flat16.data(), flat16.size() * 2);
    std::printf("      the same flattened 16-bit tops: %zu clipped as PCM16, %zu once Android hands them over as float\n",
                pcm16.signal.clippedSamples, float16.signal.clippedSamples);
    require(pcm16.signal.clippedSamples > 0 && float16.signal.clippedSamples == pcm16.signal.clippedSamples,
           "SI-3 float and PCM16 detect the same flattened converter peaks");

    std::vector<int16_t> left(48000 * 2, 0);
    for (int i = 0; i < 48000; ++i) left[2 * i] = static_cast<int16_t>(8000 * std::sin(6.2831853f * 200 * i / 48000));
    const auto unused = analyzed(oboe::AudioFormat::I16, left.data(), left.size() * 2, 2);
    require(!unused.selected && unused.recommendations.empty(), "SI-4 no advice on an unused silent channel");

    require(e.beginInputCalibration(true).empty(), "start before the mic is pulled out");
    const auto before = e.inputCalibrationVersion();
    oboe::FakeAir::micDisconnected = true;
    require(waitFor([&] { return e.inputCalibrationStatus().find("Reconnect the input") != std::string::npos; }), "the engine says to reconnect");
    require(e.inputCalibrationVersion() != before && e.calibrationInputLost(before),
            "SI-2 unplug retains the specific cause for the invalidated calibration");
    oboe::FakeAir::micDisconnected = false;
    require(e.openStreams(1, 1, 48000, false).empty(), "reopen");

    require(e.calibrationInputLost(before), "SI-2 the cause survives automatic input reopen");

    using F = oboe::AudioFormat;
    std::vector<float> quiet(96000), performance(144000);
    for (size_t i = 0; i < quiet.size(); ++i) quiet[i] = .001f * std::sin(6.2831853 * 200 * i / 48000);
    std::copy(quiet.begin(), quiet.end(), performance.begin());
    std::fill(quiet.begin(), quiet.begin() + 480, .1f);
    std::fill(quiet.begin() + 38000, quiet.begin() + 39000, .1f);
    const auto view = [](const auto& samples) { return InputCalibration::PcmView{
        reinterpret_cast<const uint8_t*>(samples.data()), samples.size() * sizeof(float)}; };
    const auto retry = InputCalibration::analyze(route(48000, 1, F::Float), view(quiet), view(performance)).channels.front();
    require(retry.noiseFloorDbfs && std::abs(*retry.noiseFloorDbfs + 63.01) < 0.1,
            "SI-7 button noise and a short later disturbance leave the floor estimate unchanged");
    require(advises(retry, Advice::RetryPerformance) && !advises(retry, Advice::CheckInput),
            "SI-9 a performance at background level gets targeted retry guidance");

    oboe::FakeAir::inputXrunsTrustworthy = false;
    require(e.openStreams(1, 1, 48000, false).empty(), "open a route with a synthetic zero counter");
    e.setAudioDiagnostics(true);
    require(field(e.audioDiagnostics(), "inputXrunsOnStream") == -1 &&
            field(e.audioDiagnostics(), "observedInputXruns") == -1 &&
            field(e.audioDiagnostics(), "outputXrunsOnStream") == 0,
            "SI-6 unmeasured input counts are null while a measured output zero stays zero");

    require(state(e, AudioEngine::kStInputXRunsAvailable) == 0,
            "R-1 the App settings snapshot marks the input count unavailable");
    const auto unchecked = calibrate(e, 0, 0.25f);
    require(unchecked.find("Input gaps could not be checked") != std::string::npos,
            "R-6 a calibration on an uncounted route states that gap checking was unavailable");
    oboe::FakeAir::inputXrunsTrustworthy = true;
    require(e.openStreams(1, 1, 48000, false).empty() &&
            state(e, AudioEngine::kStInputXRunsAvailable) == 1 &&
            field(e.audioDiagnostics(), "inputXrunsOnStream") == 0,
            "R-1 a supported input route reports measured zero distinctly");
    const auto checked = calibrate(e, 0, 0.25f);
    require(!checked.empty() && checked.find("Input gaps could not be checked") == std::string::npos,
            "R-6 a calibration checked in both windows omits the availability warning");

    // Packed 24-bit frames carrying the left-shifted 16-bit converter rails.
    const uint8_t widened[]{0x00, 0xff, 0x7f, 0x00, 0x00, 0x80, 0x00, 0xfe, 0x7f};
    require(analyzed(F::I24, widened, sizeof widened).signal.clippedSamples == 2,
            "R-2 packed 24-bit counts both 16-bit rails and leaves a lower sample alone");

    std::vector<float> steady(96000);
    for (size_t i = 0; i < steady.size(); ++i) steady[i] = .25f * std::sin(6.2831853 * 200 * i / 48000);
    std::vector<float> knock(96000);
    knock[48000] = 1.f;
    const auto quietClip = InputCalibration::analyze(route(48000, 1, F::Float), view(knock), view(steady)).channels.front();
    require(quietClip.quiet.clippedSamples == 1 && advises(quietClip, Advice::QuietClipped) &&
            !advises(quietClip, Advice::LowerInput), "R-3 a clipped quiet transient asks for another quiet sample, not lower performance level");
    const auto loudRoom = InputCalibration::analyze(route(48000, 1, F::Float), view(steady), view(steady)).channels.front();
    require(std::count(loudRoom.recommendations.begin(), loudRoom.recommendations.end(), Advice::ReduceBackground) == 1,
            "R-4 equivalent quiet and performance levels produce one background recommendation");

    // Hear yourself on through a speaker: the quiet step would hear the app itself.
    oboe::FakeAir::level = 0.5f;
    e.setTrackParams(17, 1, 1, 0, false, false, true, AudioEngine::kInputStereo, true);
    require(e.beginInputCalibration(true).find("Turn off Hear yourself") != std::string::npos,
            "SI-5 refuse quiet measurement while software monitoring is enabled");
    e.setTrackParams(17, 1, 1, 0, false, false, true, AudioEngine::kInputStereo, false);
    require(e.beginInputCalibration(true).empty(), "SI-5 quiet measurement can start after monitoring is disabled");
    e.closeStreams();
    e.shutdown();
    std::printf("%d Smart Input verification checks passed\n", checks);
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr, "FAIL  %s\n", error.what());
    return 1;
}
