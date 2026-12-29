// The part of Oboe that AudioEngine uses, over a browser's audio worklet. The
// page opens the sound card and the microphone (engine.js), and the worklet
// calls web_audio_process every 128 frames: what came in is put where the
// engine reads it, and the engine's callback fills what goes out.
#pragma once
#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <memory>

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
inline const char* convertToText(Result r) {
    return r == Result::OK ? "ok" : r == Result::ErrorDisconnected ? "disconnected" : r == Result::ErrorClosed ? "closed" : "unavailable";
}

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

// What the page says about the sound it opened. Written before openStreams.
struct WebSound {
    static inline std::atomic<int> rate{48000};
    static inline std::atomic<int> inChannels{0};       // 0: no microphone
    static inline std::atomic<bool> lost{false};        // the microphone went away
    static inline std::atomic<int> missed{0};           // times the worklet came late
    static inline std::atomic<float> outMs{0.0f};
    static inline std::atomic<float> inMs{0.0f};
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
    static constexpr int kBurst = 128;
    // Input waits here between the worklet and the engine, 24 bits a sample:
    // more than a browser gives, and a quarter less than floats to keep.
    static constexpr int kHeld = 16384;

    Direction dir = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
    int channels = 2;
    int id = 0;

    static inline std::atomic<AudioStream*> speaker{nullptr};
    static inline std::atomic<AudioStream*> microphone{nullptr};
    static inline std::atomic<bool> busy{false};

    ~AudioStream() { stop(); }
    Result requestStart() {
        w = r = 0;
        (dir == Direction::Output ? speaker : microphone).store(this);
        return Result::OK;
    }
    // Once this returns no callback is running and none will.
    Result stop() {
        AudioStream* me = this;
        (dir == Direction::Output ? speaker : microphone).compare_exchange_strong(me, nullptr);
        while (busy.load()) {}
        return Result::OK;
    }
    Result close() { return stop(); }

    // Worklet thread only, like read(): one is called from inside the other.
    void put(const float* const* in, int from, int frames) {
        for (int f = 0; f < frames; ++f) {
            if (w - r >= kHeld) ++r;  // never while the engine reads; then the newest counts
            uint8_t* p = held + (w % kHeld) * 6;
            for (int c = 0; c < channels; ++c) {
                const float x = std::max(-1.0f, std::min(1.0f, in[c < from ? c : 0][f]));
                const int32_t v = static_cast<int32_t>(x * 8388607.0f + (x < 0 ? -0.5f : 0.5f));
                p[3 * c] = static_cast<uint8_t>(v);
                p[3 * c + 1] = static_cast<uint8_t>(v >> 8);
                p[3 * c + 2] = static_cast<uint8_t>(v >> 16);
            }
            ++w;
        }
    }
    ResultWithValue<int32_t> read(void* dst, int32_t frames, int64_t) {
        if (WebSound::lost.load(std::memory_order_relaxed)) return Result::ErrorDisconnected;
        const int n = static_cast<int>(std::min<uint64_t>(static_cast<uint64_t>(frames), w - r));
        auto* to = static_cast<uint8_t*>(dst);
        const int size = 3 * channels;
        for (int i = 0; i < n; ++i, ++r) std::memcpy(to + i * size, held + (r % kHeld) * 6, size);
        return n;
    }

    int getSampleRate() const { return WebSound::rate.load(); }
    int getChannelCount() const { return channels; }
    AudioFormat getFormat() const { return dir == Direction::Input ? AudioFormat::I24 : AudioFormat::Float; }
    int getDeviceId() const { return id; }
    int getBytesPerFrame() const { return channels * getBytesPerSample(); }
    int getBytesPerSample() const { return dir == Direction::Input ? 3 : 4; }
    ResultWithValue<double> calculateLatencyMillis() {
        const float ms = (dir == Direction::Output ? WebSound::outMs : WebSound::inMs).load();
        if (ms <= 0.0f) return Result::ErrorUnavailable;
        return static_cast<double>(ms);
    }
    // The browser sizes its own buffer; this says what it is.
    void setPerformanceHintEnabled(bool) {}
    int32_t getFramesPerBurst() const { return kBurst; }
    int32_t getBufferCapacityInFrames() const { return kBurst * 2; }
    int32_t getBufferSizeInFrames() const { return kBurst * 2; }
    ResultWithValue<int32_t> setBufferSizeInFrames(int32_t) { return kBurst * 2; }
    ResultWithValue<int32_t> getXRunCount() {
        if (dir == Direction::Input) return Result::ErrorUnavailable;
        return WebSound::missed.load(std::memory_order_relaxed);
    }

private:
    uint64_t w = 0, r = 0;
    uint8_t held[kHeld * 6];
};

class AudioStreamBuilder {
    Direction d = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
    int id = 0;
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
    AudioStreamBuilder* setDeviceId(int x) { id = x; return this; }
    AudioStreamBuilder* setInputPreset(InputPreset) { return this; }
    AudioStreamBuilder* setDataCallback(AudioStreamDataCallback* c) { cb = c; return this; }
    AudioStreamBuilder* setErrorCallback(AudioStreamErrorCallback*) { return this; }
    Result openStream(std::shared_ptr<AudioStream>& out) {
        const int inCh = WebSound::inChannels.load();
        if (d == Direction::Input && inCh == 0) return Result::ErrorUnavailable;
        out = std::make_shared<AudioStream>();
        out->dir = d;
        out->cb = cb;
        out->id = id;
        out->channels = d == Direction::Input ? std::min(2, inCh) : 2;
        return Result::OK;
    }
};
}  // namespace oboe
