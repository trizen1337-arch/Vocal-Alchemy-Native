#include "MixTone.h"

#include <algorithm>
#include <cmath>
#include <complex>
#include <memory>

#include "MasteringMeter.h"
#include "WavFile.h"
#include "effects/signalsmith/signalsmith-linear/fft.h"

namespace {
constexpr int kFft = 16384;  // 3 Hz a step at 48 kHz: four of them in the lowest band
constexpr double kPi = 3.14159265358979;
float db(double power) { return power > 1e-12 ? static_cast<float>(10.0 * std::log10(power)) : MixTone::kNone; }

struct Ebu {  // libebur128's state; its table is shared, see MasteringMeter.cpp
    ebur128_state* s = nullptr;
    explicit Ebu(int rate) {
        std::lock_guard<std::mutex> lock(ebur128Mutex());
        s = ebur128_init(2, static_cast<unsigned long>(rate), EBUR128_MODE_I | EBUR128_MODE_S | EBUR128_MODE_HISTOGRAM);
    }
    ~Ebu() { std::lock_guard<std::mutex> lock(ebur128Mutex()); if (s) ebur128_destroy(&s); }
};
}  // namespace

MixTone listenTo(const std::string& path, const std::function<bool()>& cancelled) {
    MixTone out;
    WavReader reader;
    if (!reader.open(path, out.error)) { if (out.error.empty()) out.error = "could not open the audio"; return out; }
    const int rate = reader.sampleRate(), channels = std::clamp(reader.channels(), 1, 2);
    out.sampleRate = rate;
    out.frames = reader.frames();
    if (rate < 8000 || rate > 192000) { out.error = "unsupported sample rate"; return out; }
    Ebu meter(rate);
    if (!meter.s) { out.error = "could not start the meter"; return out; }

    std::vector<float> window(kFft), time(kFft), in, stereo;
    for (int i = 0; i < kFft; ++i) window[i] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * i / kFft));
    std::vector<std::complex<float>> spec(kFft / 2);
    signalsmith::linear::RealFFT<float> fft(kFft);
    int edge[MixTone::kBands + 1];
    for (int b = 0; b <= MixTone::kBands; ++b) {  // half way between neighbours, two thirds of an octave apart
        const double hz = MixTone::kHz[std::min(b, MixTone::kBands - 1)] * std::pow(2.0, b == MixTone::kBands ? 1 / 3.0 : -1 / 3.0);
        edge[b] = std::clamp(static_cast<int>(std::lround(hz * kFft / rate)), 1, kFft / 2);
    }
    const int over200 = static_cast<int>(200.0 * kFft / rate);
    struct Moment { std::array<float, MixTone::kBands> band; double all, mid, side; };
    std::vector<Moment> moments;

    const int64_t hop = kFft / 2;
    std::vector<float> mid(kFft, 0.0f), side(kFft, 0.0f);
    std::vector<float> perFrame(static_cast<size_t>(hop) * channels), two(static_cast<size_t>(hop) * 2);
    const int64_t stretch = 3LL * rate;
    int64_t inStretch = 0;
    double loudPeak = 0.0, peak = 0.0;
    auto endStretch = [&](double share) {
        double l = 0.0;
        if (ebur128_loudness_shortterm(meter.s, &l) != EBUR128_SUCCESS || !std::isfinite(l)) l = MixTone::kNone;
        // The meter looks back three seconds; a shorter last one is mostly what came before.
        if (share >= 0.99) out.stretches.push_back({static_cast<float>(std::max(l, -120.0)), db(loudPeak * loudPeak)});
        loudPeak = 0.0;
        inStretch = 0;
    };
    for (int64_t at = 0; at < reader.frames(); at += hop) {
        if (cancelled && cancelled()) { out.error = "cancelled"; return out; }
        const int64_t n = std::min(hop, reader.frames() - at);
        if (reader.readFrames(at, n, perFrame.data(), channels) != n) { out.error = "could not read the audio"; return out; }
        std::move(mid.begin() + hop, mid.end(), mid.begin());
        std::move(side.begin() + hop, side.end(), side.begin());
        for (int64_t i = 0; i < hop; ++i) {
            const float l = i < n ? perFrame[i * channels] : 0.0f, r = i < n ? perFrame[i * channels + channels - 1] : 0.0f;
            if (!std::isfinite(l) || !std::isfinite(r)) { out.error = "damaged audio"; return out; }
            two[2 * i] = l;
            two[2 * i + 1] = r;
            mid[hop + i] = 0.5f * (l + r);
            side[hop + i] = 0.5f * (l - r);
        }
        for (int64_t i = 0; i < n;) {
            const int64_t k = std::min(n - i, stretch - inStretch);
            for (int64_t j = i; j < i + k; ++j) loudPeak = std::max<double>(loudPeak, std::max(std::fabs(two[2 * j]), std::fabs(two[2 * j + 1])));
            peak = std::max(peak, loudPeak);
            ebur128_add_frames_float(meter.s, two.data() + 2 * i, static_cast<size_t>(k));
            i += k;
            if ((inStretch += k) >= stretch) endStretch(1.0);
        }
        if (at == 0) continue;  // the first half of the first window
        Moment m{};
        for (int part = 0; part < 2; ++part) {
            const auto& x = part ? side : mid;
            for (int i = 0; i < kFft; ++i) time[i] = x[i] * window[i];
            fft.fft(time.data(), spec.data());
            for (int b = 0; b < MixTone::kBands; ++b)
                for (int k = edge[b]; k < edge[b + 1]; ++k) m.band[b] += std::norm(spec[k]);
            for (int k = over200; k < kFft / 2; ++k) (part ? m.side : m.mid) += std::norm(spec[k]);
        }
        for (float v : m.band) m.all += v;
        moments.push_back(m);
    }
    double lufs = 0.0;
    if (ebur128_loudness_global(meter.s, &lufs) == EBUR128_SUCCESS && std::isfinite(lufs)) out.lufs = static_cast<float>(lufs);
    out.peakDb = db(peak * peak);
    if (moments.empty() || out.lufs <= -70.0f) { out.error = "too quiet or too short to go by"; return out; }

    // An intro with nothing but a pad says little about how the song sounds:
    // moments 20 dB under the usual are left out.
    double all = 0.0;
    for (const Moment& m : moments) all += m.all;
    const double floor = all / moments.size() * 0.01;
    double band[MixTone::kBands] = {}, middle = 0.0, sides = 0.0;
    int count = 0;
    for (const Moment& m : moments) {
        if (m.all < floor) continue;
        ++count;
        for (int b = 0; b < MixTone::kBands; ++b) band[b] += m.band[b];
        middle += m.mid;
        sides += m.side;
    }
    const double scale = 1.0 / (count * static_cast<double>(kFft) * kFft * 0.1875);  // a sine of 1 reads -3 dB
    for (int b = 0; b < MixTone::kBands; ++b) out.bandDb[b] = db(band[b] * scale);
    out.sideDb = middle > 0.0 ? std::max(db(sides / middle), -60.0f) : MixTone::kNone;
    return out;
}
