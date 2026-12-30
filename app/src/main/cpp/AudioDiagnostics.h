#pragma once

#include <oboe/Oboe.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <ostream>

#include "WavFile.h"

// Only stream capabilities are retained. Device IDs are used solely for a
// boolean route-match check and are never copied into a report.
struct AudioRouteReport {
    int rate = 0, hardwareRate = 0, channels = 0, requestedChannels = 0;
    int burst = 0, buffer = 0, capacity = 0;
    oboe::AudioFormat format = oboe::AudioFormat::Unspecified;
    bool explicitRoute = false, routeMatches = false;

    static int sampleBytes(oboe::AudioFormat f) {
        switch (f) {
            case oboe::AudioFormat::I16: return 2;
            case oboe::AudioFormat::I24: return 3;
            case oboe::AudioFormat::I32:
            case oboe::AudioFormat::Float: return 4;
            default: return 0;
        }
    }
    static float clipThreshold(oboe::AudioFormat f) {
        if (f == oboe::AudioFormat::I16 || f == oboe::AudioFormat::Float || f == oboe::AudioFormat::I32)
            return 32767.f / 32768.f;
        if (f == oboe::AudioFormat::I24) return 8388607.f / 8388608.f;
        return 1.f;
    }
    static const char* name(oboe::AudioFormat f) {
        switch (f) {
            case oboe::AudioFormat::I16: return "PCM16";
            case oboe::AudioFormat::I24: return "packed PCM24";
            case oboe::AudioFormat::I32: return "PCM32";
            case oboe::AudioFormat::Float: return "float32";
            default: return "unavailable";
        }
    }

    template <class Stream> static auto hardware(Stream& s, int) -> decltype(static_cast<int>(s.getHardwareSampleRate())) {
        return static_cast<int>(s.getHardwareSampleRate());
    }
    static int hardware(oboe::AudioStream&, long) { return 0; }

    static AudioRouteReport of(oboe::AudioStream& s, int requestedId, int channels) {
        return {s.getSampleRate(), hardware(s, 0), s.getChannelCount(), channels,
                s.getFramesPerBurst(), s.getBufferSizeInFrames(), s.getBufferCapacityInFrames(),
                s.getFormat(), requestedId != 0, requestedId != 0 && s.getDeviceId() == requestedId};
    }

    void print(std::ostream& out) const {
        if (!rate) { out << "null"; return; }
        out << "{\"streamRateHz\":" << rate << ",\"hardwareRateHz\":";
        if (hardwareRate > 0) out << hardwareRate; else out << "null";
        out << ",\"channels\":" << channels << ",\"requestedChannels\":" << requestedChannels
            << ",\"format\":\"" << name(format) << "\",\"burstFrames\":" << burst
            << ",\"initialBufferFrames\":" << buffer << ",\"bufferCapacityFrames\":" << capacity
            << ",\"requestedRouteMatched\":";
        if (explicitRoute) out << (routeMatches ? "true" : "false"); else out << "null";
        out << '}';
    }
};

// Aggregates only. No sample storage, logging, allocations or locks on the
// callback. Timing and the extra sample scan run only while explicitly enabled.
class AudioDiagnostics {
    using Count = std::atomic<uint64_t>;
    static_assert(Count::is_always_lock_free);
    using Clock = std::chrono::steady_clock;
    static uint64_t micros(Clock::duration d) {
        return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::microseconds>(d).count());
    }
    static void maximum(Count& to, uint64_t value) {
        uint64_t prev = to.load(std::memory_order_relaxed);
        while (value > prev && !to.compare_exchange_weak(prev, value, std::memory_order_relaxed)) {}
    }

    struct Level {
        Count samples{0}, square{0}, peak{0}, clipped{0}, invalid{0};
        void reset() { samples = 0; square = 0; peak = 0; clipped = 0; invalid = 0; }
    };
    static constexpr double scale = 1000000.0;
    std::array<Level, 2> levels;
    std::atomic<bool> enabled{false};
    std::atomic<uint32_t> epoch{0};
    std::atomic<int> lastError{0};
    std::atomic<bool> inputXrunsMeasured{false};
    Count callbacks{0}, minFrames{0}, maxFrames{0}, maxPeriodUs{0}, maxWorkUs{0};
    Count streamErrors{0}, emptyReads{0}, dropped{0}, overflows{0}, interrupts{0}, opens{0};
    Count inputXruns{0}, outputXruns{0}, monitorGaps{0}, monitorSkips{0};
    uint32_t previousEpoch = 0;  // callback-owned
    Clock::time_point previous;  // callback-owned, cleared between streams

public:
    bool active() const { return enabled.load(std::memory_order_relaxed); }
    void set(bool on) {
        enabled.store(false, std::memory_order_release);
        if (!on) return;
        callbacks = 0; minFrames = 0; maxFrames = 0; maxPeriodUs = 0; maxWorkUs = 0;
        streamErrors = 0; emptyReads = 0; dropped = 0; overflows = 0; interrupts = 0; opens = 0;
        inputXruns = 0; outputXruns = 0; monitorGaps = 0; monitorSkips = 0;
        lastError = 0;
        inputXrunsMeasured = false;
        for (auto& level : levels) level.reset();
        epoch.fetch_add(1, std::memory_order_relaxed);
        enabled.store(true, std::memory_order_release);
    }
    void routeOpening() { previous = {}; }  // only with the callback stopped
    void routeOpened() { if (active()) opens.fetch_add(1, std::memory_order_relaxed); }
    void error(oboe::Result r) {
        if (!active()) return;
        lastError.store(static_cast<int>(r), std::memory_order_relaxed);
        streamErrors.fetch_add(1, std::memory_order_relaxed);
    }
    void xruns(int input, int output, bool inputAvailable) {
        if (!active()) return;
        if (inputAvailable) inputXrunsMeasured.store(true, std::memory_order_relaxed);
        if (input) inputXruns.fetch_add(input, std::memory_order_relaxed);
        if (output) outputXruns.fetch_add(output, std::memory_order_relaxed);
    }
    void monitor(int gaps, int skips) {
        if (!active()) return;
        if (gaps) monitorGaps.fetch_add(gaps, std::memory_order_relaxed);
        if (skips) monitorSkips.fetch_add(skips, std::memory_order_relaxed);
    }
    void interrupted() { if (active()) interrupts.fetch_add(1, std::memory_order_relaxed); }
    void emptyRead() { if (active()) emptyReads.fetch_add(1, std::memory_order_relaxed); }
    void overflow(size_t frames) {
        if (!active()) return;
        dropped.fetch_add(frames, std::memory_order_relaxed);
        overflows.fetch_add(1, std::memory_order_relaxed);
    }
    void input(const uint8_t* data, size_t frames, int channels, int bytes, bool fp, oboe::AudioFormat format) {
        const float clip = AudioRouteReport::clipThreshold(format);
        for (int channel = 0; channel < channels; ++channel) {
            double sum = 0, peak = 0;
            uint64_t clipped = 0, invalid = 0;
            for (size_t i = 0; i < frames; ++i) {
                const float value = pcmSampleToFloat(data + (i * channels + channel) * bytes, bytes, fp);
                if (!std::isfinite(value)) { ++invalid; continue; }
                clipped += std::abs(value) >= clip;
                const double magnitude = std::min(8.0, static_cast<double>(std::abs(value)));
                peak = std::max(peak, magnitude);
                sum += magnitude * magnitude;
            }
            auto& l = levels[channel];
            l.samples.fetch_add(frames - invalid, std::memory_order_relaxed);
            l.square.fetch_add(static_cast<uint64_t>(sum * scale + .5), std::memory_order_relaxed);
            l.clipped.fetch_add(clipped, std::memory_order_relaxed);
            l.invalid.fetch_add(invalid, std::memory_order_relaxed);
            maximum(l.peak, static_cast<uint64_t>(peak * scale + .5));
        }
    }

    class Callback {
        AudioDiagnostics& d;
        bool measuring;
        uint32_t generation = 0;
        Clock::time_point start;
    public:
        Callback(AudioDiagnostics& diag, int frames) : d(diag), measuring(d.enabled.load(std::memory_order_acquire)) {
            if (!measuring) return;
            generation = d.epoch.load(std::memory_order_relaxed);
            start = Clock::now();
            if (d.previousEpoch == generation && d.previous != Clock::time_point{})
                maximum(d.maxPeriodUs, micros(start - d.previous));
            d.previousEpoch = generation;
            d.previous = start;
            if (const auto least = d.minFrames.load(std::memory_order_relaxed); least == 0 || static_cast<uint64_t>(frames) < least)
                d.minFrames.store(frames, std::memory_order_relaxed);
            maximum(d.maxFrames, frames);
            d.callbacks.fetch_add(1, std::memory_order_relaxed);
        }
        ~Callback() {
            if (measuring && d.epoch.load(std::memory_order_relaxed) == generation && d.active())
                maximum(d.maxWorkUs, micros(Clock::now() - start));
        }
    };

    void print(std::ostream& out) const {
        out << "\"callbacks\":" << callbacks.load() << ",\"minCallbackFrames\":" << minFrames.load()
            << ",\"maxCallbackFrames\":" << maxFrames.load() << ",\"maxCallbackIntervalUs\":" << maxPeriodUs.load()
            << ",\"maxCallbackWorkUs\":" << maxWorkUs.load() << ",\"emptyRecordingReads\":" << emptyReads.load()
            << ",\"recordRingOverflows\":" << overflows.load() << ",\"recordDroppedFrames\":" << dropped.load()
            << ",\"recordInterruptions\":" << interrupts.load() << ",\"successfulStreamOpens\":" << opens.load()
            << ",\"observedInputXruns\":";
        if (inputXrunsMeasured.load()) out << inputXruns.load(); else out << "null";
        out << ",\"observedOutputXruns\":" << outputXruns.load()
            << ",\"observedMonitorUnderruns\":" << monitorGaps.load() << ",\"observedMonitorSkippedFrames\":" << monitorSkips.load()
            << ",\"streamErrors\":" << streamErrors.load() << ",\"lastOboeError\":" << lastError.load()
            << ",\"inputLevels\":[";
        for (size_t i = 0; i < levels.size(); ++i) {
            const auto& l = levels[i];
            const auto n = l.samples.load();
            if (i) out << ',';
            out << "{\"samples\":" << n << ",\"peak\":" << l.peak.load() / scale << ",\"rms\":";
            if (n) out << std::sqrt(l.square.load() / scale / n); else out << "null";
            out << ",\"clippedSamples\":" << l.clipped.load() << ",\"invalidSamples\":" << l.invalid.load() << '}';
        }
        out << ']';
    }
};
