#pragma once
// The bench: Oboe for long and unkind sessions on a desktop. Unlike tools/fakes
// it keeps nothing it plays, so an hour costs no memory, and every input frame
// carries its own number, so a take proves by itself that nothing is missing,
// doubled or out of order. The input is a queue of a fixed size, as Android's
// is: whoever reads too late loses the oldest frames.
//
// It has more of Oboe than the app uses today, so that the same suite builds
// against later branches.
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <time.h>
#include <vector>

namespace oboe {
enum class Direction { Output, Input };
enum class PerformanceMode { None, PowerSaving, LowLatency };
enum class SharingMode { Exclusive, Shared };
enum class Usage { Media, VoiceCommunication, Game };
enum class ContentType { Music, Speech };
enum class AudioApi { Unspecified, OpenSLES, AAudio };
enum class StreamState { Uninitialized, Open, Started, Stopped, Closed, Disconnected };
enum class AudioFormat { Invalid, Unspecified, I16, Float, I24, I32 };
enum class SampleRateConversionQuality { None, Fastest, Low, Medium, High, Best };
enum class InputPreset { Generic, Camcorder, VoiceRecognition, VoiceCommunication, Unprocessed, VoicePerformance };
enum class Result { OK, ErrorInvalidRate, ErrorInvalidFormat, ErrorDisconnected, ErrorClosed, ErrorInvalidState,
                    ErrorTimeout, ErrorUnimplemented, ErrorUnavailable, ErrorNull, ErrorInternal };
enum class DataCallbackResult { Continue, Stop };
inline const char* convertToText(Result) { return "result"; }
template <class T> inline const char* convertToText(T) { return "value"; }
constexpr int kUnspecified = 0;

template <class T> struct ResultWithValue {
    T v; Result e;
    ResultWithValue(T x) : v(x), e(Result::OK) {}
    ResultWithValue(Result r) : v(), e(r) {}
    explicit operator bool() const { return e == Result::OK; }
    bool operator!() const { return e != Result::OK; }
    T value() const { return v; }
    Result error() const { return e; }
};
struct FrameTimestamp { int64_t position = 0, timestamp = 0; };

struct Bench {
    template <class T> using A = std::atomic<T>;
    // The route. The defaults are what a Galaxy S23 Ultra reported for a Samson
    // C01U Pro on 30 December 2026: 48 kHz float, two channels, 96 frames a burst.
    static inline A<int> rate{48000}, burst{96}, inChannels{2}, inCapacity{3072};
    static inline A<AudioFormat> inFormat{AudioFormat::Float};
    static inline A<bool> rejectStereo{false}, refuseInput{false}, countsInputXruns{true};
    // Time. One burst of sound takes burst / rate / speed seconds.
    static inline A<double> speed{1.0};
    static inline A<int> driftPpm{0};      // the input's clock against the output's
    static inline A<int> lateBursts{0};    // the next callback comes this many bursts late, once
    static inline A<int> jitterFrames{0};  // input arrives early or late by up to this
    // What the microphone delivers.
    enum Sound { Numbered, Tone };
    static inline A<int> sound{Numbered};
    static inline A<bool> secondSilent{true};  // as the Samson: channel 2 is exactly 0
    static inline A<double> level{0.25};       // Tone: a 997 Hz sine, clipped at full scale
    // Trouble.
    static inline A<bool> unplugged{false};    // reads fail from now on
    static inline A<bool> pullOutput{false};   // the output stream dies, Oboe tells the app
    // What happened.
    static inline A<int64_t> outFrames{0}, inLost{0}, callbacks{0}, opens{0}, live{0};
    static inline A<int> inXruns{0}, outXruns{0}, bufferSize{0};
    // How long callbacks took: under 1, 2, 4 ... microseconds.
    static inline A<int64_t> took[24]{};
    static inline A<int64_t> longestNs{0};
    static inline A<double> loudestOut{0};
    static void forgetTimes() { for (auto& t : took) t = 0; longestNs = 0; callbacks = 0; }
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
    virtual bool onError(AudioStream*, Result) { return false; }
    virtual void onErrorBeforeClose(AudioStream*, Result) {}
    virtual void onErrorAfterClose(AudioStream*, Result) {}
};
class AudioStreamCallback : public AudioStreamDataCallback, public AudioStreamErrorCallback {};

inline int bytesOf(AudioFormat f) { return f == AudioFormat::I16 ? 2 : f == AudioFormat::I24 ? 3 : 4; }

/** Frame [n] as the microphone numbers it. Channel 1 has the low bits, channel 2 the next ones. */
inline void number(uint8_t* p, AudioFormat f, int64_t n, int channel) {
    if (f == AudioFormat::I16) { const int16_t v = static_cast<int16_t>(channel ? n >> 16 : n); std::memcpy(p, &v, 2); }
    else if (f == AudioFormat::I24) { const uint32_t v = static_cast<uint32_t>(channel ? n >> 24 : n); p[0] = v; p[1] = v >> 8; p[2] = v >> 16; }
    else if (f == AudioFormat::I32) { const int32_t v = static_cast<int32_t>(channel ? n >> 32 : n); std::memcpy(p, &v, 4); }
    else { const float v = static_cast<float>((channel ? n >> 24 : n) & 0xffffff) / 8388608.0f - 1.0f; std::memcpy(p, &v, 4); }
}
inline void sample(uint8_t* p, AudioFormat f, double x) {
    if (f == AudioFormat::Float) { const float v = static_cast<float>(x); std::memcpy(p, &v, 4); return; }
    const double full = f == AudioFormat::I16 ? 32768.0 : f == AudioFormat::I24 ? 8388608.0 : 2147483648.0;
    const int64_t v = std::clamp<int64_t>(std::llround(x * full), -static_cast<int64_t>(full), static_cast<int64_t>(full) - 1);
    if (f == AudioFormat::I16) { const int16_t s = static_cast<int16_t>(v); std::memcpy(p, &s, 2); }
    else if (f == AudioFormat::I24) { p[0] = v; p[1] = v >> 8; p[2] = v >> 16; }
    else { const int32_t s = static_cast<int32_t>(v); std::memcpy(p, &s, 4); }
}

class AudioStream {
public:
    Direction dir = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
    AudioStreamErrorCallback* err = nullptr;
    int channels = 2;
    AudioFormat format = AudioFormat::Float;
    SharingMode sharing = SharingMode::Exclusive;
    std::thread t;
    std::atomic<bool> run{false};
    std::atomic<int64_t> readPos{0};
    int64_t openedAt = 0, had = 0;
    uint32_t seed = 12345;

    AudioStream() { ++Bench::live; }
    ~AudioStream() { stop(); --Bench::live; }

    void loop() {
        using Clock = std::chrono::steady_clock;
        std::vector<float> buf(static_cast<size_t>(8192) * 2);
        auto due = Clock::now();
        while (run) {
            const int n = Bench::burst;
            if (Bench::pullOutput.exchange(false)) {  // as Oboe does it: closed first, then told
                run = false;
                if (err) { std::thread([e = err, self = this] { e->onErrorAfterClose(self, Result::ErrorDisconnected); }).detach(); }
                return;
            }
            // Late: the world went on without this callback.
            if (const int late = Bench::lateBursts.exchange(0); late > 0) { Bench::outFrames += static_cast<int64_t>(late) * n; ++Bench::outXruns; }
            timespec a, b;
            clock_gettime(CLOCK_THREAD_CPUTIME_ID, &a);
            cb->onAudioReady(this, buf.data(), n);
            clock_gettime(CLOCK_THREAD_CPUTIME_ID, &b);
            const int64_t ns = (b.tv_sec - a.tv_sec) * 1000000000LL + b.tv_nsec - a.tv_nsec;
            int slot = 0;
            while (slot < 23 && ns >= (1000LL << slot)) ++slot;
            ++Bench::took[slot];
            if (ns > Bench::longestNs) Bench::longestNs = ns;
            double loud = Bench::loudestOut;
            for (int i = 0; i < 2 * n; ++i) loud = std::max<double>(loud, std::fabs(buf[i]));
            Bench::loudestOut = loud;
            ++Bench::callbacks;
            Bench::outFrames += n;
            due += std::chrono::nanoseconds(static_cast<int64_t>(1e9 * n / Bench::rate / std::max(0.01, Bench::speed.load())));
            const auto now = Clock::now();
            if (due > now) std::this_thread::sleep_until(due);
            else if (now - due > std::chrono::milliseconds(20)) due = now;  // this machine is behind: no rush to catch up
        }
    }
    Result requestStart() {
        if (dir == Direction::Input) { openedAt = Bench::outFrames; had = openedAt; readPos = openedAt; return Result::OK; }
        run = true;
        t = std::thread([this] { loop(); });
        return Result::OK;
    }
    Result start() { return requestStart(); }
    Result requestStop() { return stop(); }
    Result stop() {
        run = false;
        if (t.joinable()) { if (t.get_id() == std::this_thread::get_id()) t.detach(); else t.join(); }
        return Result::OK;
    }
    Result close() { return stop(); }

    ResultWithValue<int32_t> read(void* dst, int32_t frames, int64_t) {
        if (Bench::unplugged) return Result::ErrorDisconnected;
        int64_t now = Bench::outFrames + Bench::burst;
        if (const int ppm = Bench::driftPpm) now += (now - openedAt) * ppm / 1000000;
        if (const int j = Bench::jitterFrames) { seed = seed * 1103515245u + 12345u; now += static_cast<int>((seed >> 8) % (2u * j + 1)) - j; }
        now = std::max(now, had);
        had = now;
        int64_t from = readPos;
        if (const int64_t over = now - from - Bench::inCapacity; over > 0) { from += over; Bench::inLost += over; ++Bench::inXruns; }
        const int n = static_cast<int>(std::clamp<int64_t>(now - from, 0, frames));
        auto* p = static_cast<uint8_t*>(dst);
        const int bytes = bytesOf(format);
        const bool tone = Bench::sound == Bench::Tone, quiet2 = Bench::secondSilent;
        const double level = Bench::level;
        for (int i = 0; i < n; ++i)
            for (int c = 0; c < channels; ++c, p += bytes) {
                if (c && quiet2) std::memset(p, 0, bytes);
                else if (tone) sample(p, format, std::clamp(level * std::sin(6.283185307179586 * 997.0 * static_cast<double>((from + i) % Bench::rate) / Bench::rate), -1.0, 1.0));
                else number(p, format, from + i, c);
            }
        readPos = from + n;
        return n;
    }

    int getSampleRate() const { return Bench::rate; }
    int getHardwareSampleRate() const { return Bench::rate; }
    int getChannelCount() const { return channels; }
    AudioFormat getFormat() const { return format; }
    int getDeviceId() const { return 1; }
    int getBytesPerSample() const { return bytesOf(format); }
    int getBytesPerFrame() const { return bytesOf(format) * channels; }
    ResultWithValue<double> calculateLatencyMillis() { return 13.0; }
    void setPerformanceHintEnabled(bool) {}
    int32_t getFramesPerBurst() const { return Bench::burst; }
    int32_t getBufferCapacityInFrames() const { return dir == Direction::Input ? Bench::inCapacity.load() : 3072; }
    int32_t getBufferSizeInFrames() const { return dir == Direction::Input ? Bench::inCapacity.load() : Bench::bufferSize.load(); }
    ResultWithValue<int32_t> setBufferSizeInFrames(int32_t n) { n = std::clamp(n, Bench::burst.load(), 3072); Bench::bufferSize = n; return n; }
    // Android's older input path answers 0 whatever happened.
    ResultWithValue<int32_t> getXRunCount() { return dir == Direction::Output ? Bench::outXruns.load() : Bench::countsInputXruns ? Bench::inXruns.load() : 0; }
    bool isXRunCountSupported() const { return true; }
    bool reportsInputXruns() const { return Bench::countsInputXruns; }
    SharingMode getSharingMode() const { return sharing; }
    PerformanceMode getPerformanceMode() const { return PerformanceMode::LowLatency; }
    AudioApi getAudioApi() const { return AudioApi::AAudio; }
    bool usesAAudio() const { return true; }
    Direction getDirection() const { return dir; }
    StreamState getState() const { return Bench::unplugged && dir == Direction::Input ? StreamState::Disconnected : StreamState::Started; }
    int64_t getFramesRead() { return dir == Direction::Input ? readPos.load() - openedAt : Bench::outFrames.load(); }
    int64_t getFramesWritten() { return dir == Direction::Input ? had - openedAt : Bench::outFrames.load(); }
    ResultWithValue<int32_t> getAvailableFrames() { return static_cast<int32_t>(had - readPos); }
    static int64_t clock() { return std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
    ResultWithValue<FrameTimestamp> getTimestamp(clockid_t) { return FrameTimestamp{getFramesWritten(), clock()}; }
    Result getTimestamp(clockid_t, int64_t* at, int64_t* ns) { *at = getFramesWritten(); *ns = clock(); return Result::OK; }
};

// The faster path is the one that counts what it lost.
struct OboeExtensions {
    static bool isMMapSupported() { return true; }
    static bool isMMapEnabled() { return true; }
    static bool isMMapUsed(AudioStream* s) { return s->dir == Direction::Output || Bench::countsInputXruns; }
    static int32_t setMMapEnabled(bool) { return 0; }
};

class AudioStreamBuilder {
    Direction d = Direction::Output;
    AudioStreamDataCallback* cb = nullptr;
    AudioStreamErrorCallback* err = nullptr;
    SharingMode sharing = SharingMode::Exclusive;
    int channels = 2;
public:
    AudioStreamBuilder* setDirection(Direction x) { d = x; return this; }
    AudioStreamBuilder* setPerformanceMode(PerformanceMode) { return this; }
    AudioStreamBuilder* setSharingMode(SharingMode s) { sharing = s; return this; }
    AudioStreamBuilder* setUsage(Usage) { return this; }
    AudioStreamBuilder* setContentType(ContentType) { return this; }
    AudioStreamBuilder* setAudioApi(AudioApi) { return this; }
    AudioStreamBuilder* setFormat(AudioFormat) { return this; }
    AudioStreamBuilder* setFormatConversionAllowed(bool) { return this; }
    AudioStreamBuilder* setChannelConversionAllowed(bool) { return this; }
    AudioStreamBuilder* setSampleRate(int) { return this; }
    AudioStreamBuilder* setSampleRateConversionQuality(SampleRateConversionQuality) { return this; }
    AudioStreamBuilder* setChannelCount(int n) { channels = n; return this; }
    AudioStreamBuilder* setDeviceId(int) { return this; }
    AudioStreamBuilder* setFramesPerDataCallback(int) { return this; }
    AudioStreamBuilder* setBufferCapacityInFrames(int) { return this; }
    AudioStreamBuilder* setInputPreset(InputPreset) { return this; }
    AudioStreamBuilder* setDataCallback(AudioStreamDataCallback* c) { cb = c; return this; }
    AudioStreamBuilder* setErrorCallback(AudioStreamErrorCallback* e) { err = e; return this; }
    AudioStreamBuilder* operator->() { return this; }
    Result openStream(std::shared_ptr<AudioStream>& out) {
        if (d == Direction::Input && Bench::refuseInput) return Result::ErrorUnavailable;
        if (d == Direction::Input && channels == 2 && Bench::rejectStereo) return Result::ErrorInvalidFormat;
        out = std::make_shared<AudioStream>();
        out->dir = d; out->cb = cb; out->err = err; out->sharing = sharing;
        if (d == Direction::Input) { out->channels = std::min(channels, Bench::inChannels.load()); out->format = Bench::inFormat; }
        else ++Bench::opens;
        return Result::OK;
    }
};
}  // namespace oboe
