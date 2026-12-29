#include "SoundMap.h"

#include <algorithm>
#include <cmath>
#include <complex>

#include "WavFile.h"
#include "effects/signalsmith/signalsmith-linear/fft.h"

namespace {

constexpr double kPi = 3.14159265358979;

float db(double power) {
    return power > 1e-14 ? static_cast<float>(10.0 * std::log10(power)) : kMapNothing;
}

// The loudness of both sides together at each frame.
std::vector<float> size(const std::vector<float>& x, int channels) {
    std::vector<float> out(x.size() / channels);
    for (size_t i = 0; i < out.size(); ++i)
        for (int c = 0; c < channels; ++c) out[i] += std::fabs(x[i * channels + c]);
    return out;
}

int64_t quietestIn(const std::vector<float>& x, int64_t from, int64_t to, int64_t near) {
    from = std::max<int64_t>(from, 0);
    to = std::min<int64_t>(to, static_cast<int64_t>(x.size()) - 1);
    int64_t best = std::clamp<int64_t>(near, from, std::max(from, to));
    for (int64_t i = from; i <= to; ++i)
        if (x[i] < x[best] || (x[i] == x[best] && std::llabs(i - near) < std::llabs(best - near))) best = i;
    return best;
}

}  // namespace

std::vector<float> soundMap(const std::string& path, int64_t srcStart, int hopFrames, int64_t firstHop, int hops) {
    std::vector<float> out;
    WavReader reader;
    std::string err;
    if (hopFrames < 16 || hops <= 0 || firstHop < 0 || srcStart < 0 || !reader.open(path, err)) return out;
    const int rate = reader.sampleRate(), channels = std::clamp(reader.channels(), 1, 2);
    if (rate < 4000 || rate > 384000) return out;
    const int64_t start = srcStart + firstHop * hopFrames;
    hops = static_cast<int>(std::min<int64_t>(hops, (reader.frames() - start) / hopFrames));
    if (hops <= 0) return out;

    // About 21 ms, twice a hop, whatever the rate.
    int fftSize = 256;
    while (fftSize < rate / 60 && fftSize < 8192) fftSize *= 2;
    std::vector<float> window(fftSize);
    double windowPower = 0;
    for (int i = 0; i < fftSize; ++i) {
        window[i] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * i / fftSize));
        windowPower += static_cast<double>(window[i]) * window[i];
    }
    int edge[kMapBands + 1];
    for (int b = 0; b <= kMapBands; ++b)
        edge[b] = std::clamp(static_cast<int>(std::ceil(static_cast<double>(kMapEdges[b]) * fftSize / rate)), 1, fftSize / 2);
    // Of a band that reaches past what the file holds there is only a part, and of the next nothing.
    signalsmith::linear::RealFFT<float> fft(fftSize);
    std::vector<std::complex<float>> spec(fftSize / 2);
    std::vector<float> time(fftSize);

    // The sound from half a window ahead of the first hop, a few hops at a time.
    const int64_t lead = (fftSize - hopFrames) / 2;  // may be negative at very long hops
    const int pad = static_cast<int>(std::max<int64_t>(lead, 0));
    constexpr int kAtOnce = 100;
    std::vector<float> buf;
    out.reserve(static_cast<size_t>(hops) * kMapValues);
    for (int done = 0; done < hops; done += kAtOnce) {
        const int n = std::min(kAtOnce, hops - done);
        const int64_t from = start + static_cast<int64_t>(done) * hopFrames - pad;
        const int64_t frames = static_cast<int64_t>(n) * hopFrames + 2 * pad;
        buf.assign(static_cast<size_t>(frames) * channels, 0.0f);
        const int64_t skip = std::max<int64_t>(0, -from);
        // The hops are all in the file; what the window sees past its ends is silence.
        const int64_t want = std::min(frames - skip, reader.frames() - (from + skip));
        if (want > 0 && reader.readFrames(from + skip, want, buf.data() + skip * channels, channels) != want) return {};
        for (int h = 0; h < n; ++h) {
            const float* x = buf.data() + (static_cast<size_t>(pad) + static_cast<size_t>(h) * hopFrames) * channels;
            double power = 0;
            float peak = 0;
            for (int i = 0; i < hopFrames * channels; ++i) {
                const float v = std::isfinite(x[i]) ? x[i] : 0.0f;
                power += static_cast<double>(v) * v;
                peak = std::max(peak, std::fabs(v));
            }
            out.push_back(db(power / (static_cast<double>(hopFrames) * channels)));
            out.push_back(peak > 0 ? std::max(kMapNothing, 20.0f * std::log10(peak)) : kMapNothing);
            double band[kMapBands] = {};
            if (power > 0) {
                const float* w = x + (hopFrames - fftSize) / 2 * channels;
                for (int c = 0; c < channels; ++c) {
                    for (int i = 0; i < fftSize; ++i) {
                        const float v = w[static_cast<int64_t>(i) * channels + c];
                        time[i] = (std::isfinite(v) ? v : 0.0f) * window[i];
                    }
                    fft.fft(time.data(), spec.data());
                    for (int b = 0; b < kMapBands; ++b)
                        for (int k = edge[b]; k < edge[b + 1]; ++k) band[b] += std::norm(spec[k]);
                }
            }
            // Twice, for the half of the spectrum that isn't there; so the bands add up to the RMS.
            for (double b : band) out.push_back(db(2.0 * b / (windowPower * fftSize * channels)));
        }
    }
    return out;
}

std::vector<int64_t> cutSpots(const std::string& path, const std::vector<int64_t>& frames, const std::vector<int32_t>& kinds) {
    std::vector<int64_t> out = frames;
    WavReader reader;
    std::string err;
    if (frames.size() != kinds.size() || !reader.open(path, err) || reader.sampleRate() < 4000) return out;
    const int channels = std::clamp(reader.channels(), 1, 2);
    const int64_t ms = std::max(1, reader.sampleRate() / 1000);
    std::vector<float> buf;
    for (size_t n = 0; n < frames.size(); ++n) {
        const int64_t at = frames[n];
        if (at <= 0 || at >= reader.frames()) continue;
        const int64_t reach = kinds[n] == kCutPause ? 25 * ms : kinds[n] == kCutAttack ? 40 * ms : 3 * ms;
        const int64_t from = std::max<int64_t>(0, at - reach);
        const int64_t want = std::min(reader.frames(), at + reach + 1) - from;
        buf.resize(static_cast<size_t>(want) * channels);
        if (reader.readFrames(from, want, buf.data(), channels) != want) continue;
        const std::vector<float> x = size(buf, channels);
        const int64_t mid = at - from;
        if (kinds[n] == kCutPlain) {
            out[n] = from + quietestIn(x, 0, want - 1, mid);
            continue;
        }
        // One millisecond at a time. For an attack how fast the wave moves counts as well: a hat has little else.
        const int blocks = static_cast<int>(want / ms);
        if (blocks < 8) continue;
        std::vector<double> e(blocks);
        for (int b = 0; b < blocks; ++b)
            for (int64_t i = b * ms; i < (b + 1) * ms; ++i) {
                e[b] += static_cast<double>(x[i]) * x[i];
                if (kinds[n] == kCutAttack && i > 0)
                    for (int c = 0; c < channels; ++c) {
                        const double d = static_cast<double>(buf[i * channels + c]) - buf[(i - 1) * channels + c];
                        e[b] += 4.0 * d * d;
                    }
            }
        if (kinds[n] == kCutPause) {
            int best = 1;
            for (int b = 1; b + 1 < blocks; ++b) {
                const double here = e[b - 1] + e[b] + e[b + 1], there = e[best - 1] + e[best] + e[best + 1];
                if (here < there || (here == there && std::llabs(b * ms - mid) < std::llabs(best * ms - mid))) best = b;
            }
            const int64_t centre = best * ms + ms / 2;
            // All of it as quiet as the rest: then it stays where it was asked for.
            out[n] = from + (e[best] > 0 ? quietestIn(x, centre - ms, centre + ms, centre) : e[mid / ms < blocks ? mid / ms : best] == 0 ? mid : centre);
            continue;
        }
        const double top = *std::max_element(e.begin(), e.end());
        if (top <= 0) continue;
        // The steepest rise over the four milliseconds before, measured above a hundredth of the loudest.
        const double ground = top * 1e-3;
        int hit = -1;
        double most = 2.0;
        for (int b = 4; b < blocks; ++b) {
            const double before = (e[b - 1] + e[b - 2] + e[b - 3] + e[b - 4]) / 4.0;
            // Close to where it was seen, when two would do.
            const double off = std::fabs(static_cast<double>(b * ms - mid)) / static_cast<double>(reach);
            const double rise = (e[b] + ground) / (before + ground) * (1.0 - 0.5 * off);
            if (rise > most) { most = rise; hit = b; }
        }
        if (hit < 0) {
            out[n] = from + quietestIn(x, mid - 3 * ms, mid + 3 * ms, mid);
            continue;
        }
        // Back down the slope it came up, and there to the quietest moment, far enough ahead that the
        // millisecond a bare edge fades in for (Timeline.h, kCutFadeFrames) is over when it is struck.
        while (hit > 1 && e[hit - 1] > ground && e[hit - 1] > 1.6 * e[hit - 2]) --hit;
        const int64_t early = hit * ms - ms * 3 / 2;
        out[n] = from + quietestIn(x, early - 2 * ms, early, early);
    }
    return out;
}
