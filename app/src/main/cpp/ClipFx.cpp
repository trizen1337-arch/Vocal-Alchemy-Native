#include "ClipFx.h"

#include <algorithm>
#include <cmath>
#include <complex>
#include <vector>

#include "BleedRemover.h"
#include "WavFile.h"
#include "effects/signalsmith/signalsmith-stretch.h"

namespace {

using Channel = std::vector<float>;

// --------------------------------------------------------------- noise --
//
// A spectral gate for hiss, hum and room tone. The noise in each band is
// learned from the clip itself: the level that band sits at in its quietest
// moments. Bands near that level are turned down, bands well above it are
// left alone, and the turning down is smoothed over time and neighbouring
// bands, because gates that act on single bins are what makes cleaned audio
// chirp.
constexpr int kFft = 2048;
constexpr int kHop = kFft / 4;
constexpr float kFloorGain = 0.16f;     // about -16 dB, not silence
constexpr float kQuietShare = 0.15f;    // the quietest 15% of moments
constexpr float kPi = 3.14159265358979f;

void cleanNoise(Channel& x) {
    const int64_t n = static_cast<int64_t>(x.size());
    if (n < kFft * 4) return;  // nothing to learn the noise from
    const int bins = kFft / 2 + 1;
    const int64_t frames = (n + kFft) / kHop + 1;

    std::vector<float> window(kFft);
    for (int i = 0; i < kFft; ++i) window[i] = std::sqrt(0.5f - 0.5f * std::cos(2.0f * kPi * i / kFft));
    signalsmith::linear::RealFFT<float> fft(kFft);
    std::vector<float> time(kFft);
    std::vector<std::complex<float>> spec(kFft / 2);

    auto analyse = [&](int64_t f) {
        const int64_t at = f * kHop - kFft;
        for (int i = 0; i < kFft; ++i) {
            const int64_t p = at + i;
            time[i] = p >= 0 && p < n ? x[p] * window[i] : 0.0f;
        }
        fft.fft(time.data(), spec.data());
    };
    // Bin 0 carries the real parts of DC and Nyquist together.
    auto power = [&](int b) {
        if (b == 0) return spec[0].real() * spec[0].real();
        if (b == kFft / 2) return spec[0].imag() * spec[0].imag();
        return std::norm(spec[b]);
    };

    // Pass one: a smoothed level per band and moment, then what the quiet
    // moments have in common. Levels are kept every other hop to bound memory.
    std::vector<float> smooth(bins, 0.0f);
    std::vector<std::vector<float>> history(bins);
    const int64_t whole = (n - kFft) / kHop + 4;  // frames that lie inside the clip
    for (int64_t f = 0; f < frames; ++f) {
        analyse(f);
        for (int b = 0; b < bins; ++b) {
            const float p = power(b);
            smooth[b] = f == 0 ? p : 0.7f * smooth[b] + 0.3f * p;
        }
        if (f >= 8 && f < whole && f % 2 == 0)
            for (int b = 0; b < bins; ++b) history[b].push_back(smooth[b]);
    }
    if (history[0].empty()) return;
    std::vector<float> noise(bins);
    for (int b = 0; b < bins; ++b) {
        auto& h = history[b];
        const size_t k = std::min(h.size() - 1, static_cast<size_t>(h.size() * kQuietShare));
        std::nth_element(h.begin(), h.begin() + k, h.end());
        noise[b] = h[k] * 1.5f + 1e-12f;  // the quiet end reads a little under the mean
    }
    history.clear();

    // Pass two: gate and put back together.
    std::vector<float> gain(bins, 1.0f), raw(bins), out(n, 0.0f);
    std::fill(smooth.begin(), smooth.end(), 0.0f);
    for (int64_t f = 0; f < frames; ++f) {
        analyse(f);
        for (int b = 0; b < bins; ++b) {
            const float p = power(b);
            smooth[b] = f == 0 ? p : 0.5f * smooth[b] + 0.5f * p;
            const float snr = std::max(smooth[b], p) / noise[b];
            // Closed at the noise, open 10 dB above it.
            const float open = std::clamp((10.0f * std::log10(snr + 1e-9f) - 3.0f) / 8.0f, 0.0f, 1.0f);
            raw[b] = kFloorGain + (1.0f - kFloorGain) * open * open * (3.0f - 2.0f * open);
        }
        for (int b = 0; b < bins; ++b) {
            float g = 0.0f, w = 0.0f;
            const int span = 1 + b / 64;
            for (int k = std::max(0, b - span); k <= std::min(bins - 1, b + span); ++k) {
                g += raw[k];
                w += 1.0f;
            }
            g /= w;
            // Opens within a frame so consonants keep their front, closes
            // slowly so word endings are not cut.
            gain[b] = g > gain[b] ? 0.25f * gain[b] + 0.75f * g : 0.82f * gain[b] + 0.18f * g;
        }
        spec[0] = {spec[0].real() * gain[0], spec[0].imag() * gain[bins - 1]};
        for (int b = 1; b < kFft / 2; ++b) spec[b] *= gain[b];
        fft.ifft(spec.data(), time.data());
        const int64_t at = f * kHop - kFft;
        // The root-Hann pair sums to 2 at a quarter-window hop.
        const float scale = 0.5f / kFft;
        for (int i = 0; i < kFft; ++i) {
            const int64_t p = at + i;
            if (p >= 0 && p < n) out[p] += time[i] * window[i] * scale;
        }
    }
    x.swap(out);
}

// ------------------------------------------------------ pitch and length --

bool shift(std::vector<Channel>& ch, int sampleRate, const ClipFx& fx, int64_t outFrames) {
    const int64_t inFrames = static_cast<int64_t>(ch[0].size());
    signalsmith::stretch::SignalsmithStretch<float> s(12345);  // same input, same file
    s.presetDefault(static_cast<int>(ch.size()), static_cast<float>(sampleRate));
    if (fx.semitones != 0.0f) {
        // Above this the highs move less than the pitch, so air and esses
        // don't turn to whistle or mud.
        s.setTransposeSemitones(fx.semitones, 8000.0f / sampleRate);
        if (fx.natural) {
            s.setFormantFactor(1.0f, true);
            s.setFormantBase(160.0f / sampleRate);
        }
    }
    // The stretcher needs more than a block to work on; silence either side
    // gives a short clip that, and comes off again afterwards.
    const int64_t pad = s.blockSamples() + s.intervalSamples();
    const int64_t padOut = std::llround(pad * static_cast<double>(fx.stretch));
    for (auto& c : ch) {
        c.insert(c.begin(), pad, 0.0f);
        c.resize(inFrames + 2 * pad, 0.0f);
    }
    std::vector<Channel> out(ch.size(), Channel(outFrames + 2 * padOut, 0.0f));
    std::vector<float*> ins, outs;
    for (size_t c = 0; c < ch.size(); ++c) {
        ins.push_back(ch[c].data());
        outs.push_back(out[c].data());
    }
    if (!s.exact(ins.data(), static_cast<int>(inFrames + 2 * pad), outs.data(),
                 static_cast<int>(outFrames + 2 * padOut)))
        return false;
    for (size_t c = 0; c < ch.size(); ++c)
        ch[c].assign(out[c].begin() + padOut, out[c].begin() + padOut + outFrames);
    return true;
}

}  // namespace

namespace {

// Takes the playback out of [ch], which is [srcStart, +length) of the
// recording. A short clip is worked on with what is around it: the more there
// is to hear, the better the room is known.
std::string removePlayback(WavReader& reader, const std::string& playedPath, int64_t srcStart, int64_t length,
                           std::vector<Channel>& ch) {
    WavReader played;
    std::string err;
    if (!played.open(playedPath, err) || played.sampleRate() != reader.sampleRate() || played.channels() != 2)
        return "what was playing during this take wasn't kept";
    const int64_t least = 30LL * reader.sampleRate(), more = std::max<int64_t>(0, least - length) / 2 + 1;
    int64_t from = std::max<int64_t>(0, srcStart - more), to = std::min(reader.frames(), srcStart + length + more);
    // At an end of the take, all of the extra comes from the other side.
    to = std::min(reader.frames(), std::max(to, from + least));
    from = std::max<int64_t>(0, std::min(from, to - least));
    const int64_t n = to - from;
    Channel left(n, 0.0f), right(n, 0.0f);
    std::vector<float> block(8192 * 2);
    const int64_t have = std::min(n, played.frames() - from);
    if (have < n - reader.sampleRate()) return "what was playing during this take wasn't kept whole";
    for (int64_t at = 0; at < have;) {
        const int64_t want = std::min<int64_t>(8192, have - at);
        if (played.readFrames(from + at, want, block.data(), 2) != want) return "what was playing can't be read";
        for (int64_t i = 0; i < want; ++i) { left[at + i] = block[2 * i]; right[at + i] = block[2 * i + 1]; }
        at += want;
    }
    bool found = false;
    const int channels = static_cast<int>(ch.size());
    for (int c = 0; c < channels; ++c) {
        Channel whole(n);
        for (int64_t at = 0; at < n;) {
            const int64_t want = std::min<int64_t>(8192, n - at);
            if (reader.readFrames(from + at, want, block.data(), channels) != want) return "the recording is incomplete";
            for (int64_t i = 0; i < want; ++i) whole[at + i] = block[i * channels + c];
            at += want;
        }
        found = removeBleed(whole, left, right, reader.sampleRate()).found || found;
        std::copy_n(whole.begin() + (srcStart - from), length, ch[c].begin());
    }
    return found ? "" : "the beat can't be heard in this take";
}

}  // namespace

std::string renderClipFx(const std::string& inPath, int64_t srcStart, int64_t length,
                         const std::string& outPath, const ClipFx& fx) {
    WavReader reader;
    std::string err;
    if (!reader.open(inPath, err)) return "the recording can't be read";
    if (srcStart < 0 || length <= 0 || srcStart + length > reader.frames()) return "that part is not in the recording";
    if (!(fx.stretch >= 0.25f && fx.stretch <= 4.0f) || !(std::fabs(fx.semitones) <= 24.0f)) return "out of range";
    const int channels = std::clamp(reader.channels(), 1, 2);
    const int64_t outFrames = std::llround(length * static_cast<double>(fx.stretch));
    try {
        std::vector<Channel> ch(channels, Channel(length));
        std::vector<float> block(8192 * channels);
        for (int64_t at = 0; at < length;) {
            const int64_t want = std::min<int64_t>(8192, length - at);
            if (reader.readFrames(srcStart + at, want, block.data(), channels) != want) return "the recording is incomplete";
            for (int64_t i = 0; i < want; ++i)
                for (int c = 0; c < channels; ++c) ch[c][at + i] = block[i * channels + c];
            at += want;
        }
        if (!fx.played.empty())
            if (std::string why = removePlayback(reader, fx.played, srcStart, length, ch); !why.empty()) return why;
        if (fx.cleaned)
            for (auto& c : ch) cleanNoise(c);
        if ((fx.semitones != 0.0f || fx.stretch != 1.0f) && !shift(ch, reader.sampleRate(), fx, outFrames))
            return "the clip is too short";
        if (fx.reversed)
            for (auto& c : ch) std::reverse(c.begin(), c.end());

        WavWriter writer;
        if (!writer.open(outPath, reader.sampleRate(), WavWriter::Format::Float32, channels)) return "storage is full or failing";
        for (int64_t at = 0; at < outFrames;) {
            const int64_t want = std::min<int64_t>(8192, outFrames - at);
            for (int64_t i = 0; i < want; ++i)
                for (int c = 0; c < channels; ++c) {
                    const float v = ch[c][at + i];
                    block[i * channels + c] = std::isfinite(v) ? v : 0.0f;
                }
            writer.writeSamples(reinterpret_cast<const uint8_t*>(block.data()), want * channels * sizeof(float));
            at += want;
        }
        if (!writer.finalize()) return "storage is full or failing";
    } catch (const std::bad_alloc&) {
        return "not enough memory for a clip this long";
    }
    return "";
}

float voiceLevel(const std::string& path, int64_t srcStart, int64_t length) {
    constexpr float kNone = -120.0f;
    WavReader reader;
    std::string err;
    if (!reader.open(path, err) || reader.sampleRate() <= 0) return kNone;
    const int64_t block = reader.sampleRate() / 20;  // 50 ms
    const int channels = std::clamp(reader.channels(), 1, 2);
    std::vector<float> buf(block * channels);
    std::vector<float> levels;
    // A phone in a hand rumbles; two one-pole stages take that out.
    const float c = std::exp(-2.0f * kPi * 100.0f / reader.sampleRate());
    float hp[2] = {}, in[2] = {};
    const int64_t end = std::min(srcStart + length, reader.frames());
    for (int64_t at = std::max<int64_t>(0, srcStart); at + block <= end; at += block) {
        if (reader.readFrames(at, block, buf.data(), channels) != block) break;
        double sum = 0;
        for (int64_t i = 0; i < block; ++i) {
            float x = 0;
            for (int k = 0; k < channels; ++k) x += buf[i * channels + k];
            x /= channels;
            for (int s = 0; s < 2; ++s) {
                hp[s] = c * (hp[s] + x - in[s]);
                in[s] = x;
                x = hp[s];
            }
            sum += double(x) * x;
        }
        levels.push_back(static_cast<float>(10.0 * std::log10(sum / block + 1e-12)));
    }
    if (levels.size() < 6) return kNone;  // a third of a second at least
    std::vector<float> sorted = levels;
    std::sort(sorted.begin(), sorted.end());
    const float loud = sorted[static_cast<size_t>((sorted.size() - 1) * 0.95)];
    const float quiet = sorted[static_cast<size_t>((sorted.size() - 1) * 0.05)];
    // A phone across the table hears a voice near -65; hiss alone is even.
    if (loud < -75.0f || loud - quiet < 4.0f) return kNone;
    double sum = 0;
    int n = 0;
    for (float l : levels)
        if (l > loud - 16.0f) {
            sum += std::pow(10.0, l / 10.0);
            ++n;
        }
    return static_cast<float>(10.0 * std::log10(sum / n));
}

float clipPeak(const std::string& path, int64_t srcStart, int64_t length) {
    WavReader reader;
    std::string err;
    if (!reader.open(path, err)) return 0.0f;
    const int channels = std::clamp(reader.channels(), 1, 2);
    std::vector<float> block(8192 * channels);
    float peak = 0.0f;
    const int64_t end = std::min(srcStart + length, reader.frames());
    for (int64_t at = std::max<int64_t>(0, srcStart); at < end;) {
        const int64_t got = reader.readFrames(at, std::min<int64_t>(8192, end - at), block.data(), channels);
        if (got <= 0) break;
        for (int64_t i = 0; i < got * channels; ++i) peak = std::max(peak, std::fabs(block[i]));
        at += got;
    }
    return peak;
}
