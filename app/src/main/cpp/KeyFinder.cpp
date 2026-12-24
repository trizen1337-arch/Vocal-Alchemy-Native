#include "KeyFinder.h"

#include <algorithm>
#include <cmath>
#include <complex>
#include <vector>

#include "WavFile.h"
#include "effects/signalsmith/signalsmith-linear/fft.h"

namespace {

constexpr double kPi = 3.14159265358979;
constexpr int kFft = 8192;  // at about 11 kHz: three quarters of a second

// How much each note of a key is used, from its root up (Temperley's revision
// of the Krumhansl-Kessler profiles).
constexpr float kMajor[12] = {5.0f, 2.0f, 3.5f, 2.0f, 4.5f, 4.0f, 2.0f, 4.5f, 2.0f, 3.5f, 1.5f, 4.0f};
constexpr float kMinor[12] = {5.0f, 2.0f, 3.5f, 4.5f, 2.0f, 4.0f, 2.0f, 4.5f, 3.5f, 2.0f, 1.5f, 4.0f};
// Beats in minor sit on the flat seventh far more than classical music does.
constexpr float kMinorSeventh = 3.5f, kMinorLeading = 2.0f;

float correlate(const float* chroma, const float* profile, int root) {
    float mx = 0.0f, my = 0.0f;
    for (int i = 0; i < 12; ++i) { mx += chroma[i] / 12.0f; my += profile[i] / 12.0f; }
    float xy = 0.0f, xx = 1e-12f, yy = 1e-12f;
    for (int i = 0; i < 12; ++i) {
        const float x = chroma[(i + root) % 12] - mx, y = profile[i] - my;
        xy += x * y; xx += x * x; yy += y * y;
    }
    return xy / std::sqrt(xx * yy);
}

}  // namespace

KeyGuess findKey(const std::string& path, int64_t srcStart, int64_t length) {
    KeyGuess out;
    WavReader reader;
    std::string err;
    if (!reader.open(path, err) || reader.sampleRate() <= 0) return out;
    const int rate = reader.sampleRate(), channels = std::clamp(reader.channels(), 1, 2);
    int64_t from = std::max<int64_t>(0, srcStart), end = std::min(srcStart + length, reader.frames());
    const int64_t most = 120LL * rate;
    if (end - from > most) { from += (end - from - most) / 2; end = from + most; }

    // Mono at a quarter of the rate, through a windowed-sinc low pass.
    const int dec = std::max(1, static_cast<int>(std::lround(rate / 11500.0)));
    const double low = static_cast<double>(rate) / dec;
    const int taps = 16 * dec + 1;
    std::vector<float> fir(taps);
    double sum = 0.0;
    for (int i = 0; i < taps; ++i) {
        const double x = i - (taps - 1) / 2.0, c = 0.8 / dec;
        fir[i] = static_cast<float>((x == 0.0 ? c : std::sin(kPi * c * x) / (kPi * x)) *
                                    (0.5 - 0.5 * std::cos(2.0 * kPi * (i + 1) / (taps + 1))));
        sum += fir[i];
    }
    for (float& f : fir) f = static_cast<float>(f / sum);
    std::vector<float> x, buf, mono(taps - 1, 0.0f);
    const int64_t block = 4096 * dec;
    buf.resize(block * channels);
    for (int64_t at = from; at < end; at += block) {
        const int64_t n = std::min(block, end - at);
        if (reader.readFrames(at, n, buf.data(), channels) != n) return out;
        for (int64_t i = 0; i < n; ++i)
            mono.push_back(channels == 2 ? 0.5f * (buf[2 * i] + buf[2 * i + 1]) : buf[i]);
        size_t p = 0;
        for (; p + taps <= mono.size(); p += dec) {
            float y = 0.0f;
            for (int t = 0; t < taps; ++t) y += mono[p + t] * fir[t];
            x.push_back(y);
        }
        mono.erase(mono.begin(), mono.begin() + static_cast<int64_t>(p));
    }
    if (x.size() < kFft * 4) return out;

    // The tones in each moment: tops of the spectrum, with where they really
    // are between two bins.
    struct Tone { float note, weight; };
    std::vector<Tone> tones;
    std::vector<float> window(kFft), time(kFft), mag(kFft / 2);
    for (int i = 0; i < kFft; ++i) window[i] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * i / kFft));
    std::vector<std::complex<float>> spec(kFft / 2);
    signalsmith::linear::RealFFT<float> fft(kFft);
    const int first = std::max(2, static_cast<int>(50.0 * kFft / low)), last = static_cast<int>(2200.0 * kFft / low);
    for (size_t at = 0; at + kFft <= x.size(); at += kFft / 2) {
        for (int i = 0; i < kFft; ++i) time[i] = x[at + i] * window[i];
        fft.fft(time.data(), spec.data());
        float top = 0.0f;
        for (int b = first - 1; b <= last + 1; ++b) { mag[b] = std::abs(spec[b]); top = std::max(top, mag[b]); }
        if (top < 0.05f) continue;  // a pause
        const size_t start = tones.size();
        float total = 0.0f;
        for (int b = first; b <= last; ++b) {
            if (mag[b] < mag[b - 1] || mag[b] <= mag[b + 1] || mag[b] < 0.02f * top) continue;
            // A tone is a clean hill three or four bins wide; a drum is not.
            const float around = 0.5f * (mag[std::max(first - 1, b - 4)] + mag[std::min(last + 1, b + 4)]);
            if (around > 0.35f * mag[b]) continue;
            const float l = std::log(mag[b - 1] + 1e-9f), c = std::log(mag[b]), r = std::log(mag[b + 1] + 1e-9f);
            const float d = l - 2.0f * c + r;
            const double hz = (b + (d < 0.0f ? 0.5 * (l - r) / d : 0.0)) * low / kFft;
            const float w = std::sqrt(mag[b] / top) * (hz > 1000.0 ? 0.5f : 1.0f);
            tones.push_back({static_cast<float>(69.0 + 12.0 * std::log2(hz / 440.0)), w});
            total += w;
        }
        for (size_t i = start; i < tones.size(); ++i) tones[i].weight /= total;  // every moment counts the same
    }
    if (tones.size() < 40) return out;

    // How far everything sits from concert pitch, then the notes with that out.
    double re = 0.0, im = 0.0, all = 0.0;
    for (const Tone& t : tones) {
        if (t.note < 48.0f) continue;  // bass notes are read too coarsely
        re += t.weight * std::cos(2.0 * kPi * t.note);
        im += t.weight * std::sin(2.0 * kPi * t.note);
        all += t.weight;
    }
    const double agree = all > 0.0 ? std::sqrt(re * re + im * im) / all : 0.0;
    const double shift = agree > 0.3 ? std::atan2(im, re) / (2.0 * kPi) : 0.0;
    float chroma[12] = {};
    for (const Tone& t : tones) {
        const double n = t.note - shift, whole = std::round(n);
        const double off = std::fabs(n - whole);
        chroma[((static_cast<int>(whole) % 12) + 12) % 12] += static_cast<float>(t.weight * std::max(0.0, 1.0 - 2.0 * off));
    }

    float minorProfile[12];
    std::copy(std::begin(kMinor), std::end(kMinor), minorProfile);
    minorProfile[10] = kMinorSeventh;
    minorProfile[11] = kMinorLeading;
    float score[24], best = -2.0f;
    int pick = 0;
    for (int k = 0; k < 24; ++k) {
        score[k] = correlate(chroma, k < 12 ? kMajor : minorProfile, k % 12);
        if (score[k] > best) { best = score[k]; pick = k; }
    }
    if (best < 0.45f) return out;
    // A major key and its relative minor are the same seven notes, and which
    // of them feels like home is not in the notes. Beats mostly live in minor.
    if (pick < 12 && score[12 + (pick + 9) % 12] > best - 0.15f) { pick = 12 + (pick + 9) % 12; best = score[pick]; }
    out.root = pick % 12;
    out.minor = pick >= 12;
    // Its relative has the same seven notes, so mixing those two up costs a
    // singer nothing; the lead over every other key is what counts.
    const int relative = out.minor ? (out.root + 3) % 12 : 12 + (out.root + 9) % 12;
    float next = -1.0f;
    for (int k = 0; k < 24; ++k) if (k != pick && k != relative) next = std::max(next, score[k]);
    out.clear = std::clamp((best - next) / 0.15f, 0.0f, 1.0f);
    out.a4 = static_cast<float>(440.0 * std::exp2(shift / 12.0));
    if (std::fabs(out.a4 - 440.0f) < 0.8f) out.a4 = 440.0f;
    out.found = true;
    return out;
}
