#include "TempoFinder.h"

#include <algorithm>
#include <cmath>
#include <complex>
#include <vector>

#include "WavFile.h"
#include "effects/signalsmith/signalsmith-linear/fft.h"

namespace {

constexpr double kPi = 3.14159265358979;
constexpr int kFft = 1024;
constexpr double kSlowest = 60.0, kFastest = 200.0, kStep = 0.1;

// How much starts at each moment, 200 moments a second: the rise in level in
// four parts of the spectrum, so that a hat counts beside a kick.
std::vector<float> onsets(WavReader& reader, int64_t from, int64_t end, double& perSecond) {
    const int rate = reader.sampleRate(), channels = std::clamp(reader.channels(), 1, 2), hop = rate / 200;
    perSecond = static_cast<double>(rate) / hop;
    const int64_t moments = (end - from - kFft) / hop;
    std::vector<float> out(std::max<int64_t>(moments, 0), 0.0f);
    if (moments < 2) return out;
    constexpr double kEdges[5] = {20, 180, 900, 4000, 14000};
    int edge[5];
    for (int i = 0; i < 5; ++i) edge[i] = std::clamp(static_cast<int>(std::ceil(kEdges[i] * kFft / rate)), 1, kFft / 2);
    std::vector<float> band[4], buf(static_cast<size_t>(hop) * channels), x(kFft, 0.0f), time(kFft), last(kFft / 2, 0.0f);
    for (auto& b : band) b.assign(moments, 0.0f);
    std::vector<std::complex<float>> spec(kFft / 2);
    signalsmith::linear::RealFFT<float> fft(kFft);
    int64_t at = from;
    int have = 0;
    for (int64_t m = 0; m < moments; ++m) {
        while (have < kFft) {
            const int n = std::min(hop, kFft - have);
            if (reader.readFrames(at, n, buf.data(), channels) != n) return {};
            for (int i = 0; i < n; ++i) x[have + i] = channels == 2 ? 0.5f * (buf[2 * i] + buf[2 * i + 1]) : buf[i];
            have += n;
            at += n;
        }
        for (int i = 0; i < kFft; ++i) time[i] = x[i] * static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * i / kFft));
        fft.fft(time.data(), spec.data());
        for (int b = 0; b < 4; ++b) {
            float rise = 0.0f;
            for (int k = edge[b]; k < edge[b + 1]; ++k) {
                const float level = std::log1p(200.0f / kFft * std::abs(spec[k]));
                if (m > 0) rise += std::max(0.0f, level - last[k]);
                last[k] = level;
            }
            band[b][m] = rise / std::max(1, edge[b + 1] - edge[b]);
        }
        std::copy(x.begin() + hop, x.end(), x.begin());
        have -= hop;
    }
    for (const auto& b : band) {
        double sum = 0, sq = 0;
        for (float v : b) { sum += v; sq += static_cast<double>(v) * v; }
        const double sd = std::sqrt(std::max(0.0, sq / moments - sum / moments * sum / moments));
        if (sd > 1e-4) for (int64_t m = 0; m < moments; ++m) out[m] += static_cast<float>(b[m] / sd);
    }
    // Only what stands out from its surroundings.
    const int64_t half = static_cast<int64_t>(0.2 * perSecond);
    std::vector<double> total(moments + 1, 0.0);
    for (int64_t m = 0; m < moments; ++m) total[m + 1] = total[m] + out[m];
    for (int64_t m = 0; m < moments; ++m) {
        const int64_t a = std::max<int64_t>(0, m - half), b = std::min(moments, m + half + 1);
        out[m] = std::max(0.0f, out[m] - static_cast<float>((total[b] - total[a]) / (2 * half + 1)));
    }
    return out;
}

}  // namespace

TempoGuess findTempo(const std::string& path, int64_t srcStart, int64_t length) {
    TempoGuess out;
    WavReader reader;
    std::string err;
    if (!reader.open(path, err) || reader.sampleRate() < 8000) return out;
    const int64_t from = std::max<int64_t>(0, srcStart);
    const int64_t end = std::min<int64_t>({srcStart + length, reader.frames(), from + 120LL * reader.sampleRate()});
    if (end - from < 8LL * reader.sampleRate()) return out;
    double fps = 200.0;
    std::vector<float> e = onsets(reader, from, end, fps);
    const int n = static_cast<int>(e.size());
    double mean = 0;
    for (float v : e) mean += v / n;
    double power = 0;
    for (float& v : e) { v -= static_cast<float>(mean); power += static_cast<double>(v) * v; }
    if (n < 100 || power < 1e-6 * n) return out;

    // How alike the music is to itself a while later, for every while up to
    // two bars of four at the slowest tempo.
    const int most = std::min(static_cast<int>(8 * 60.0 / kSlowest * fps) + 2, static_cast<int>(n * 0.6));
    std::vector<float> like(most + 1);
    for (int lag = 0; lag <= most; ++lag) {
        double s = 0;
        for (int i = 0; i + lag < n; ++i) s += e[i] * e[i + lag];
        like[lag] = static_cast<float>(s / (n - lag) / (power / n));
    }
    const auto alike = [&](double lag) {
        lag = std::min(lag, most - 1.0);
        const int i = static_cast<int>(lag);
        return like[i] + (like[i + 1] - like[i]) * (lag - i);
    };
    // A tempo is right when its beat, its half bar, its bar and two bars all
    // come round again, not just the hats.
    constexpr double kAfter[6][2] = {{0.25, 0.25}, {0.5, 0.5}, {1, 1}, {2, 1}, {4, 1.5}, {8, 1.5}};
    const int count = static_cast<int>((kFastest - kSlowest) / kStep);
    std::vector<double> score(count);
    int best = 0;
    for (int i = 0; i < count; ++i) {
        const double bpm = kSlowest + i * kStep, beat = 60.0 / bpm * fps, off = std::log2(bpm / 110.0) / 0.8;
        for (const auto& [beats, weight] : kAfter) score[i] += weight * alike(beats * beat);
        score[i] *= std::exp(-0.5 * off * off);
        if (score[i] > score[best]) best = i;
    }
    if (score[best] < 0.6) return out;  // out of about five

    // The whole length at once tells the tempo to a few hundredths.
    const double near = kSlowest + best * kStep;
    double top = -1.0, bpm = near;
    for (double b = near - 0.6; b <= near + 0.6; b += 0.01) {
        double s = 0;
        for (int h : {1, 2, 4}) {
            const std::complex<double> turn = std::polar(1.0, -2.0 * kPi * h * b / 60.0 / fps);
            std::complex<double> w = 1.0, sum = 0.0;
            for (int i = 0; i < n; ++i) { sum += w * static_cast<double>(e[i]); w *= turn; }
            s += std::abs(sum);
        }
        if (s > top) { top = s; bpm = b; }
    }
    double rest = 0;
    for (int i = 0; i < count; ++i) {
        const double off = std::fabs(std::log2((kSlowest + i * kStep) / near));
        if (off > 0.05 && std::fabs(off - 1.0) > 0.03) rest = std::max(rest, score[i]);
    }
    out.clear = static_cast<float>(std::clamp((score[best] - rest) / score[best] / 0.4, 0.0, 1.0));
    // Beats are made at round tempos.
    const double half = std::round(bpm * 2.0) / 2.0;
    out.bpm = static_cast<float>(std::fabs(bpm - half) < 0.06 ? half : std::round(bpm * 100.0) / 100.0);
    out.found = true;
    return out;
}
