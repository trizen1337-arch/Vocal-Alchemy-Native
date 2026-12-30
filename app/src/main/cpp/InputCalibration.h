#pragma once

#include "AudioDiagnostics.h"

#include <limits>
#include <optional>
#include <vector>

namespace InputCalibration {

// Call from a worker with caller-owned PCM. The analyzer keeps only aggregates.
struct PcmView {
    const uint8_t* data = nullptr;
    size_t bytes = 0;
};

enum class Signal { Unavailable, Silent, Present };
enum class Advice { CheckInput, RetryPerformance, CaptureQuiet, QuietClipped, LowerInput, RaiseInput, ReduceBackground, CheckDc, CheckHum };

inline const char* recommendation(Advice a) {
    switch (a) {
        case Advice::CheckInput: return "Watch the live input meter and retry after the cue. If it still stays flat, check the selected input, microphone permission and connection.";
        case Advice::RetryPerformance: return "Your performance was not clear above the background. Check that the live input meter moves, then retry and wait for the cue to start.";
        case Advice::CaptureQuiet: return "Repeat the quiet step with playback stopped to measure the background.";
        case Advice::QuietClipped: return "A sound clipped during the quiet step. Repeat that step when the room is quiet.";
        case Advice::LowerInput: return "Move back slightly and repeat the loudest passage. If the interface has an input gain control, you can lower it instead.";
        case Advice::RaiseInput: return "Try moving closer, then repeat the loudest passage to check the peaks.";
        case Advice::ReduceBackground: return "Pause fans and playback, move closer to the microphone, and repeat the quiet step.";
        case Advice::CheckDc: return "Reconnect the input or try another cable or interface, then repeat the quiet step.";
        case Advice::CheckHum: return "Try disconnecting the charger or using another cable, then repeat the quiet step.";
    }
    return "";
}

struct Levels {
    size_t validSamples = 0;
    size_t invalidSamples = 0;
    size_t clippedSamples = 0;
    double peak = 0;
    double rms = 0;
    double acRms = 0;
    double dcOffset = 0;

    // Peak above full scale yields negative headroom. Digital silence has infinite headroom.
    double headroomDb() const { return peak > 0 ? -20 * std::log10(peak) : std::numeric_limits<double>::infinity(); }
};

struct Channel {
    bool selected = true;
    Levels quiet;
    Levels signal;
    std::optional<double> noiseFloorDbfs;
    bool humMeasured = false;
    bool possible50Hz = false;
    bool possible60Hz = false;
    Signal availability = Signal::Unavailable;
    std::vector<Advice> recommendations;
};

struct Result {
    enum class Status { Ok, InvalidFormat, InvalidWindow };
    Status status = Status::Ok;
    std::vector<Channel> channels;
};

namespace Detail {
inline double dbfs(double linear) {
    return 20 * std::log10(std::max(1e-6, linear));
}

inline Levels measure(PcmView window, int channel, int channels, int bytes, oboe::AudioFormat format) {
    Levels result;
    double total = 0, square = 0;
    const float clip = AudioRouteReport::clipThreshold(format);
    const bool fp = format == oboe::AudioFormat::Float;
    for (size_t at = static_cast<size_t>(channel * bytes); at < window.bytes; at += channels * bytes) {
        const double value = pcmSampleToFloat(window.data + at, bytes, fp);
        if (!std::isfinite(value)) {
            ++result.invalidSamples;
            continue;
        }
        ++result.validSamples;
        const double magnitude = std::abs(value);
        result.clippedSamples += magnitude >= clip;
        result.peak = std::max(result.peak, magnitude);
        total += value;
        square += value * value;
    }
    if (result.validSamples) {
        result.dcOffset = total / result.validSamples;
        result.rms = std::sqrt(square / result.validSamples);
        result.acRms = std::sqrt(std::max(0.0, square / result.validSamples - result.dcOffset * result.dcOffset));
    }
    return result;
}

// Median of 100 ms quiet blocks, ignoring the initial tap on the full
// two-second capture. Keep the whole-window measurement for short callers.
inline double background(PcmView window, const Levels& total, int rate, int channel,
                         int channels, int bytes, oboe::AudioFormat format) {
    const size_t stride = channels * bytes;
    if (window.bytes / stride < size_t(rate) * 2) return total.acRms;
    const size_t block = (rate / 10) * stride;
    std::vector<double> levels;
    for (size_t at = 3 * block; at + block <= window.bytes; at += block) {
        const auto level = measure({window.data + at, block}, channel, channels, bytes, format);
        if (level.invalidSamples == 0) levels.push_back(level.acRms);
    }
    if (levels.empty()) return total.acRms;
    auto median = levels.begin() + levels.size() / 2;
    std::nth_element(levels.begin(), median, levels.end());
    return *median;
}

inline std::array<double, 2> humPower(PcmView quiet, int rate, int channel, int channels, int bytes,
                                     oboe::AudioFormat format, double mean) {
    constexpr double tau = 6.283185307179586;
    constexpr std::array<int, 6> frequencies{49, 50, 51, 59, 60, 61};
    std::array<double, 6> real{}, imag{};
    const size_t frames = std::min(quiet.bytes / (channels * bytes), static_cast<size_t>(rate) * 2);
    for (size_t frame = 0; frame < frames; ++frame) {
        const size_t at = (frame * channels + channel) * bytes;
        const double value = pcmSampleToFloat(quiet.data + at, bytes, format == oboe::AudioFormat::Float);
        if (!std::isfinite(value)) continue;
        const double weight = 0.5 - 0.5 * std::cos(tau * frame / frames);
        const double time = tau * frame / rate;
        for (size_t i = 0; i < frequencies.size(); ++i) {
            real[i] += (value - mean) * weight * std::cos(time * frequencies[i]);
            imag[i] += (value - mean) * weight * std::sin(time * frequencies[i]);
        }
    }
    std::array<double, 2> power{};
    for (size_t i = 0; i < frequencies.size(); ++i)
        power[i / 3] = std::max(power[i / 3], 8 * (real[i] * real[i] + imag[i] * imag[i]) / (frames * frames));
    return power;
}
}  // namespace Detail

// Supply a quiet window with playback stopped, followed by a representative
// performance window, both from the same route. Up to 10 seconds per window.
inline Result analyze(const AudioRouteReport& route, PcmView quiet, PcmView signal, unsigned selectedChannels = 0) {
    const int bytes = AudioRouteReport::sampleBytes(route.format);
    if (route.rate < 8000 || route.rate > 384000 || route.channels < 1 || route.channels > 2 || !bytes)
        return {Result::Status::InvalidFormat, {}};
    const size_t stride = route.channels * bytes;
    for (const auto window : {quiet, signal})
        if ((window.bytes && !window.data) || window.bytes % stride || window.bytes / stride > static_cast<size_t>(route.rate) * 10)
            return {Result::Status::InvalidWindow, {}};

    Result result;
    for (int c = 0; c < route.channels; ++c) {
        auto& out = result.channels.emplace_back();
        out.quiet = Detail::measure(quiet, c, route.channels, bytes, route.format);
        out.signal = Detail::measure(signal, c, route.channels, bytes, route.format);
        if (out.quiet.validSamples >= static_cast<size_t>(route.rate) / 4)
            out.noiseFloorDbfs = Detail::dbfs(Detail::background(quiet, out.quiet, route.rate, c, route.channels, bytes, route.format));
        if (out.quiet.validSamples >= static_cast<size_t>(route.rate) && !out.quiet.invalidSamples) {
            out.humMeasured = true;
            const auto power = Detail::humPower(quiet, route.rate, c, route.channels, bytes, route.format, out.quiet.dcOffset);
            const double threshold = std::max(1e-6, 0.3 * out.quiet.acRms * out.quiet.acRms);
            out.possible50Hz = power[0] >= threshold;
            out.possible60Hz = power[1] >= threshold;
        }
        const double signalDb = Detail::dbfs(out.signal.acRms);
        if (out.signal.validSamples)
            out.availability = signalDb >= -75 && (!out.noiseFloorDbfs || signalDb >= *out.noiseFloorDbfs + 6)
                ? Signal::Present : Signal::Silent;
    }
    const bool hasSignal = std::any_of(result.channels.begin(), result.channels.end(), [](const Channel& c) {
        return c.availability == Signal::Present;
    });
    for (size_t c = 0; c < result.channels.size(); ++c) {
        auto& out = result.channels[c];
        out.selected = selectedChannels ? (selectedChannels & (1u << c)) != 0
            : !(hasSignal && out.signal.peak == 0 && out.quiet.peak == 0);
        if (!out.selected) continue;
        const double signalDb = Detail::dbfs(out.signal.acRms);
        auto& advice = out.recommendations;
        if (out.availability != Signal::Present)
            advice.push_back(out.quiet.peak > 0 ? Advice::RetryPerformance : Advice::CheckInput);
        if (!out.noiseFloorDbfs) advice.push_back(Advice::CaptureQuiet);
        const bool nearBackground = out.noiseFloorDbfs && signalDb - *out.noiseFloorDbfs < 10;
        bool reduceBackground = out.availability != Signal::Present && signalDb >= -75 && nearBackground;
        const bool performanceTooLoud = out.signal.clippedSamples || out.signal.headroomDb() < 3;
        if (performanceTooLoud) advice.push_back(Advice::LowerInput);
        else if (out.quiet.clippedSamples) advice.push_back(Advice::QuietClipped);
        else if (out.availability == Signal::Present && signalDb < -35 && out.signal.headroomDb() >= 12) {
            if (nearBackground) reduceBackground = true;
            else advice.push_back(Advice::RaiseInput);
        } else if (out.noiseFloorDbfs && *out.noiseFloorDbfs > -45) reduceBackground = true;
        if (reduceBackground) advice.push_back(Advice::ReduceBackground);
        if (std::max(std::abs(out.quiet.dcOffset), std::abs(out.signal.dcOffset)) >= .01)
            advice.push_back(Advice::CheckDc);
        if (out.possible50Hz || out.possible60Hz) advice.push_back(Advice::CheckHum);
    }
    return result;
}
}  // namespace InputCalibration
