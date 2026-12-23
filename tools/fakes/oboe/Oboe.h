#pragma once
// Just enough of Oboe to run AudioEngine on a desktop. The output stream calls
// back from its own thread, faster than real time; what is played comes back
// into the input after FakeAir::delay frames, like a phone on a desk.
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
enum class Result { OK, ErrorDisconnected, ErrorClosed };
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
    static inline int delay = 1000;                 // frames, speaker to mic
    static inline float level = 0.5f;               // what the mic picks up of it
    static inline float voice = 0.0f;               // a 440 Hz singer
    static inline std::vector<float> played;        // mono, everything output
    static inline std::vector<float> stereo;        // the same, as it went out
    static inline std::atomic<int64_t> outFrames{0};
    static inline std::atomic<int> usPerBurst{200};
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
    static constexpr int kBurst = 192;
    ~AudioStream() { stop(); }
    Result requestStart() {
        if (dir == Direction::Input) { readPos = FakeAir::outFrames.load(); return Result::OK; }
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
        const int64_t now = FakeAir::outFrames.load();
        const int n = static_cast<int>(std::min<int64_t>(frames, now - readPos));
        auto* p = static_cast<int16_t*>(dst);
        std::lock_guard<std::mutex> l(FakeAir::lock);
        for (int i = 0; i < n; ++i) {
            // Frame k of the input is captured in the same instant frame k of
            // the output starts, so a sound played at k arrives at k + delay.
            const int64_t k = readPos + i - FakeAir::delay + kBurst;
            float v = FakeAir::voice * std::sin(6.2831853f * 440.0f * static_cast<float>((readPos + i) % 48000) / 48000.0f);
            if (k >= 0 && k < static_cast<int64_t>(FakeAir::played.size())) v += FakeAir::level * FakeAir::played[k];
            p[i] = static_cast<int16_t>(std::lround(std::fmax(-1.0f, std::fmin(1.0f, v)) * 32767.0f));
        }
        readPos += n;
        return n;
    }
    int getSampleRate() const { return 48000; }
    int getChannelCount() const { return dir == Direction::Input ? 1 : 2; }
    AudioFormat getFormat() const { return dir == Direction::Input ? AudioFormat::I16 : AudioFormat::Float; }
    int getDeviceId() const { return 1; }
    int getBytesPerFrame() const { return dir == Direction::Input ? 2 : 8; }
    int getBytesPerSample() const { return dir == Direction::Input ? 2 : 4; }
    ResultWithValue<double> calculateLatencyMillis() { return 10.0; }
};

class AudioStreamBuilder {
    Direction d = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
public:
    AudioStreamBuilder* setDirection(Direction x) { d = x; return this; }
    AudioStreamBuilder* setPerformanceMode(PerformanceMode) { return this; }
    AudioStreamBuilder* setSharingMode(SharingMode) { return this; }
    AudioStreamBuilder* setUsage(Usage) { return this; }
    AudioStreamBuilder* setFormat(AudioFormat) { return this; }
    AudioStreamBuilder* setFormatConversionAllowed(bool) { return this; }
    AudioStreamBuilder* setSampleRate(int) { return this; }
    AudioStreamBuilder* setSampleRateConversionQuality(SampleRateConversionQuality) { return this; }
    AudioStreamBuilder* setChannelCount(int) { return this; }
    AudioStreamBuilder* setDeviceId(int) { return this; }
    AudioStreamBuilder* setInputPreset(InputPreset) { return this; }
    AudioStreamBuilder* setDataCallback(AudioStreamDataCallback* c) { cb = c; return this; }
    AudioStreamBuilder* setErrorCallback(AudioStreamErrorCallback*) { return this; }
    Result openStream(std::shared_ptr<AudioStream>& out) {
        out = std::make_shared<AudioStream>();
        out->dir = d; out->cb = cb;
        return Result::OK;
    }
};
}  // namespace oboe
