#pragma once
// Just enough of Oboe to run AudioEngine on a desktop. The output stream calls
// back from its own thread, faster than real time; what is played comes back
// into the input after FakeAir::delay frames, like a phone on a desk.
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <functional>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

namespace oboe {
enum class Direction { Output, Input };
enum class PerformanceMode { LowLatency };
enum class SharingMode { Exclusive, Shared };
enum class Usage { Media };
enum class AudioFormat { Invalid, Unspecified, I16, Float, I24, I32 };
enum class SampleRateConversionQuality { Medium };
enum class InputPreset { Camcorder, Unprocessed };
enum class Result { OK, ErrorInvalidRate, ErrorInvalidFormat, ErrorDisconnected, ErrorClosed, ErrorUnavailable };
enum class DataCallbackResult { Continue, Stop };
inline const char* convertToText(Result) { return "result"; }

template <class T>
struct ResultWithValue {
    T v; Result e;
    ResultWithValue(T x) : v(x), e(Result::OK) {}
    ResultWithValue(Result r) : v(), e(r) {}
    explicit operator bool() const { return e == Result::OK; }
    bool operator!() const { return e != Result::OK; }
    T value() const { return v; }
    Result error() const { return e; }
};

struct FakeAir {
    static inline std::atomic<int> delay{1000};     // frames, speaker to mic
    static inline std::atomic<float> level{0.5f};   // what the mic picks up of it
    static inline std::atomic<float> dcOffset{0.0f};
    static inline std::atomic<float> voice{0.0f};   // a 440 Hz singer
    static inline std::vector<float> played;        // mono, everything output
    static inline std::vector<float> stereo;        // the same, as it went out
    static inline std::atomic<int64_t> outFrames{0};
    static inline std::atomic<int> usPerBurst{200};
    // How the input hands frames over. 0: exactly in step with the output, a
    // burst per burst. Otherwise the mic finishes bursts of inBurst frames at
    // its own phase, landing up to inJitter frames early or late, the way a
    // phone's capture path does.
    static inline std::atomic<int> inBurst{0};
    static inline std::atomic<int> inPhase{0};
    static inline std::atomic<int> inJitter{0};
    // How much faster the input's clock runs than the output's, in millionths:
    // a USB microphone beside the phone's own headphones.
    static inline std::atomic<int> drift{0};
    // What the input delivers in the first 150 ms after it opens: the plug
    // going in, dying away.
    static inline std::atomic<float> thump{0.0f};
    // Output dropouts the "hardware" reports, and the buffer size asked for.
    static inline std::atomic<int> inputRate{48000}, outputRate{48000};
    static inline std::atomic<int> micChannels{1};
    static inline std::atomic<bool> micRejectsStereo{false}, micDisconnected{false};
    static inline std::atomic<int> inputXruns{0};
    static inline std::atomic<bool> inputXrunsTrustworthy{true};
    static inline std::atomic<int> xruns{0};
    static inline std::atomic<int> bufferSize{0};
    static inline std::mutex lock;
    static void reset() {
        std::lock_guard<std::mutex> l(lock);
        played.clear(); stereo.clear(); outFrames = 0;
    }
};

class AudioStream;
class AudioStreamDataCallback {
public:
    virtual ~AudioStreamDataCallback() = default;
    virtual DataCallbackResult onAudioReady(AudioStream*, void*, int32_t) = 0;
};
class AudioStreamErrorCallback {
public:
    virtual ~AudioStreamErrorCallback() = default;
    virtual void onErrorAfterClose(AudioStream*, Result) {}
};

class AudioStream {
public:
    Direction dir = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
    std::thread t;
    std::atomic<bool> run{false};
    int64_t readPos = 0;
    int64_t openedAt = 0;
    int64_t avail = 0;      // input: frames the fake mic has finished
    uint32_t jitterSeed = 12345;
    static constexpr int kBurst = 192;
    ~AudioStream() { stop(); }
    Result requestStart() {
        if (dir == Direction::Input) { readPos = avail = openedAt = FakeAir::outFrames.load(); return Result::OK; }
        run = true;
        t = std::thread([this] {
            std::vector<float> buf(kBurst * 2);
            while (run) {
                cb->onAudioReady(this, buf.data(), kBurst);
                {
                    std::lock_guard<std::mutex> l(FakeAir::lock);
                    for (int i = 0; i < kBurst; ++i) FakeAir::played.push_back(buf[2 * i]);
                    FakeAir::stereo.insert(FakeAir::stereo.end(), buf.begin(), buf.end());
                }
                FakeAir::outFrames += kBurst;
                std::this_thread::sleep_for(std::chrono::microseconds(FakeAir::usPerBurst.load()));
            }
        });
        return Result::OK;
    }
    Result stop() { run = false; if (t.joinable() && t.get_id() != std::this_thread::get_id()) t.join(); return Result::OK; }
    Result close() { return stop(); }
    // Input: mono 16-bit, as a phone mic delivers it.
    ResultWithValue<int32_t> read(void* dst, int32_t frames, int64_t) {
        if (FakeAir::micDisconnected.load()) return Result::ErrorDisconnected;
        int64_t now = FakeAir::outFrames.load();
        if (const int ppm = FakeAir::drift.load()) now += (now - openedAt) * ppm / 1000000;
        if (const int b = FakeAir::inBurst.load(); b > 0) {
            int j = 0;
            if (const int J = FakeAir::inJitter.load(); J > 0) {
                jitterSeed = jitterSeed * 1103515245u + 12345u;
                j = static_cast<int>((jitterSeed >> 8) % static_cast<uint32_t>(2 * J + 1)) - J;
            }
            const int64_t t = now + FakeAir::inPhase.load() + j;
            now = std::max<int64_t>(avail, (t / b) * b);
        }
        // FakeAir::reset() rewinds the clock: follow it back.
        if (now < readPos) readPos = now;
        avail = now;
        const int n = static_cast<int>(std::max<int64_t>(0, std::min<int64_t>(frames, now - readPos)));
        auto* p = static_cast<int16_t*>(dst);
        std::lock_guard<std::mutex> l(FakeAir::lock);
        for (int i = 0; i < n; ++i) {
            // Frame k of the input is captured in the same instant frame k of
            // the output starts, so a sound played at k arrives at k + delay.
            const int64_t k = readPos + i - FakeAir::delay + kBurst;
            float v = FakeAir::dcOffset + FakeAir::voice * std::sin(6.2831853f * 440.0f * static_cast<float>((readPos + i) % 48000) / 48000.0f);
            if (k >= 0 && k < static_cast<int64_t>(FakeAir::played.size())) v += FakeAir::level * FakeAir::played[k];
            const int64_t open = readPos + i - openedAt;
            if (open < 7200) v += FakeAir::thump * std::exp(-static_cast<float>(open) / 1500.0f) * std::cos(0.02f * static_cast<float>(open));
            const auto sample = static_cast<int16_t>(std::lround(std::fmax(-1.0f, std::fmin(1.0f, v)) * 32767.0f));
            p[i * channels] = sample;
            if (channels == 2) p[i * channels + 1] = -sample;
        }
        readPos += n;
        return n;
    }
    int channels = 1;
    int getSampleRate() const { return dir == Direction::Input ? FakeAir::inputRate.load() : FakeAir::outputRate.load(); }
    int getChannelCount() const { return dir == Direction::Input ? channels : 2; }
    AudioFormat getFormat() const { return dir == Direction::Input ? AudioFormat::I16 : AudioFormat::Float; }
    int getDeviceId() const { return 1; }
    SharingMode getSharingMode() const { return SharingMode::Exclusive; }
    PerformanceMode getPerformanceMode() const { return PerformanceMode::LowLatency; }
    int getBytesPerFrame() const { return dir == Direction::Input ? channels * 2 : 8; }
    int getBytesPerSample() const { return dir == Direction::Input ? 2 : 4; }
    ResultWithValue<double> calculateLatencyMillis() { return 10.0; }
    void setPerformanceHintEnabled(bool) {}
    int32_t getFramesPerBurst() const { return kBurst; }
    int32_t getBufferCapacityInFrames() const { return kBurst * 8; }
    int32_t getBufferSizeInFrames() const { return FakeAir::bufferSize.load(); }
    ResultWithValue<int32_t> setBufferSizeInFrames(int32_t n) {
        n = std::max(kBurst, std::min(n, kBurst * 8));
        FakeAir::bufferSize = n;
        return n;
    }
    bool reportsInputXruns() const { return FakeAir::inputXrunsTrustworthy.load(); }
    ResultWithValue<int32_t> getXRunCount() { return dir == Direction::Output ? FakeAir::xruns.load() : FakeAir::inputXruns.load(); }
};

class AudioStreamBuilder {
    Direction d = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
    int channels = 2;
public:
    AudioStreamBuilder* setDirection(Direction x) { d = x; return this; }
    AudioStreamBuilder* setPerformanceMode(PerformanceMode) { return this; }
    AudioStreamBuilder* setSharingMode(SharingMode) { return this; }
    AudioStreamBuilder* setUsage(Usage) { return this; }
    AudioStreamBuilder* setFormat(AudioFormat) { return this; }
    AudioStreamBuilder* setFormatConversionAllowed(bool) { return this; }
    AudioStreamBuilder* setSampleRate(int) { return this; }
    AudioStreamBuilder* setSampleRateConversionQuality(SampleRateConversionQuality) { return this; }
    AudioStreamBuilder* setChannelCount(int n) { channels = n; return this; }
    AudioStreamBuilder* setDeviceId(int) { return this; }
    AudioStreamBuilder* setInputPreset(InputPreset) { return this; }
    AudioStreamBuilder* setDataCallback(AudioStreamDataCallback* c) { cb = c; return this; }
    AudioStreamBuilder* setErrorCallback(AudioStreamErrorCallback*) { return this; }
    Result openStream(std::shared_ptr<AudioStream>& out) {
        if (d == Direction::Input && channels == 2 && FakeAir::micRejectsStereo.load())
            return Result::ErrorInvalidFormat;
        out = std::make_shared<AudioStream>();
        out->dir = d; out->cb = cb;
        out->channels = std::min(channels, FakeAir::micChannels.load());
        return Result::OK;
    }
};
}  // namespace oboe
