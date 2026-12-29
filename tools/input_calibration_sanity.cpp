#include "InputCalibration.h"

#include <cassert>
#include <cstdio>

using namespace InputCalibration;
namespace {
constexpr int rate = 48000;
constexpr double tau = 6.283185307179586;

std::vector<float> wave(double amplitude, double hz = 440, double dc = 0) {
    std::vector<float> samples(rate);
    for (size_t i = 0; i < samples.size(); ++i)
        samples[i] = static_cast<float>(dc + amplitude * std::sin(tau * hz * i / rate));
    return samples;
}

PcmView view(const std::vector<float>& samples) {
    return {reinterpret_cast<const uint8_t*>(samples.data()), samples.size() * sizeof(float)};
}

bool advises(const Channel& c, Advice code) {
    return std::find(c.recommendations.begin(), c.recommendations.end(), code) != c.recommendations.end();
}

void near(double actual, double expected, double delta = 1e-5) {
    assert(std::abs(actual - expected) < delta);
}
}

int main() {
    AudioRouteReport route;
    route.rate = rate;
    route.channels = 1;
    route.format = oboe::AudioFormat::Float;
    const auto silence = wave(0);
    auto run = [&](const std::vector<float>& quiet, const std::vector<float>& signal) {
        auto result = analyze(route, view(quiet), view(signal));
        assert(result.status == Result::Status::Ok && result.channels.size() == 1);
        return result.channels.front();
    };

    const auto silent = run(silence, silence);
    assert(silent.availability == Signal::Silent && advises(silent, Advice::CheckInput));
    assert(std::isinf(silent.signal.headroomDb()) && silent.signal.clippedSamples == 0);
    assert(silent.noiseFloorDbfs && *silent.noiseFloorDbfs == -120 && !silent.possible50Hz && !silent.possible60Hz);

    const auto normal = run(wave(.001, 211), wave(.25));
    assert(normal.availability == Signal::Present && normal.recommendations.empty());
    near(normal.signal.peak, .25);
    near(normal.signal.rms, .25 / std::sqrt(2.0));
    near(normal.signal.headroomDb(), 20 * std::log10(4.0));
    near(*normal.noiseFloorDbfs, 20 * std::log10(.001 / std::sqrt(2.0)));

    auto clipped = wave(1.2);
    for (auto& sample : clipped) sample = std::clamp(sample, -1.f, 1.f);
    const auto clipping = run(silence, clipped);
    assert(clipping.signal.clippedSamples > 0 && clipping.signal.peak == 1);
    assert(clipping.signal.headroomDb() == 0 && advises(clipping, Advice::LowerInput));

    const auto low = run(silence, wave(.008));
    assert(low.availability == Signal::Present && advises(low, Advice::RaiseInput));
    assert(advises(run(wave(.007, 211), wave(.008)), Advice::ReduceBackground));

    const auto offset = run(wave(0, 440, .04), wave(.2, 440, .04));
    near(offset.signal.dcOffset, .04);
    near(offset.quiet.acRms, 0);
    assert(advises(offset, Advice::CheckDc) && !offset.possible50Hz && !offset.possible60Hz);

    const auto hum50 = run(wave(.012, 50), wave(.2));
    const auto hum60 = run(wave(.012, 60), wave(.2));
    assert(hum50.humMeasured && hum50.possible50Hz && !hum50.possible60Hz);
    assert(hum60.humMeasured && !hum60.possible50Hz && hum60.possible60Hz && advises(hum60, Advice::CheckHum));
    assert(!normal.possible50Hz && !normal.possible60Hz);
    assert(!run(wave(.02, 75), wave(.2)).possible60Hz);

    const auto missing = analyze(route, {}, {}).channels.front();
    assert(missing.availability == Signal::Unavailable && !missing.noiseFloorDbfs && !missing.humMeasured);
    assert(advises(missing, Advice::CaptureQuiet));
    assert(analyze(route, {nullptr, 4}, {}).status == Result::Status::InvalidWindow);
    assert(analyze(route, {view(silence).data, 3}, {}).status == Result::Status::InvalidWindow);

    // Use exactly the same signed full-scale convention as the recorder diagnostics.
    route.format = oboe::AudioFormat::I16;
    route.channels = 2;
    const int16_t stereo[]{32767, 0, -32768, 0};
    const auto pcm = analyze(route, {}, {reinterpret_cast<const uint8_t*>(stereo), sizeof(stereo)});
    assert(pcm.channels[0].signal.clippedSamples == 2 && pcm.channels[1].availability == Signal::Silent);

    std::puts("8 input calibration scenarios passed");
}
