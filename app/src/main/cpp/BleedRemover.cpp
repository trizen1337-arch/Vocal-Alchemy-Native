#include "BleedRemover.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <complex>
#include <thread>

#include "effects/signalsmith/signalsmith-linear/fft.h"

namespace {

using C = std::complex<float>;
using CD = std::complex<double>;
constexpr double kPi = 3.14159265358979;
constexpr int kFft = 2048, kHop = kFft / 4, kBins = kFft / 2 + 1;
constexpr int kPasses = 3;
constexpr double kRoomSec = 0.20;     // how long the room is listened to
constexpr double kEarlySec = 0.012;   // kept ahead of the loudest arrival
constexpr double kMaxDelaySec = 0.5;
constexpr double kBlockSec = 40.0;    // worked on at a time, to bound memory
constexpr double kPieceSec = 1.0;     // a hand moves: every piece has a room of its own,
constexpr double kMemory = 0.3;      // learnt from itself and, less and less, from its neighbours
constexpr float kFloor = 0.25f;       // what is left of the beat goes down by 12 dB at most

struct Spectrum {
    int frames = 0;
    std::vector<C> v;  // bin after bin, so that one bin's frames lie together
    C& at(int bin, int frame) { return v[static_cast<size_t>(bin) * frames + frame]; }
    const C& at(int bin, int frame) const { return v[static_cast<size_t>(bin) * frames + frame]; }
};

const std::vector<float>& window() {
    static const std::vector<float> w = [] {
        std::vector<float> x(kFft);
        for (int i = 0; i < kFft; ++i) x[i] = static_cast<float>(std::sqrt(0.5 - 0.5 * std::cos(2.0 * kPi * i / kFft)));
        return x;
    }();
    return w;
}

// Frame f covers samples (f - 3) * hop on, so every sample is under four.
Spectrum analyse(const float* x, int64_t n) {
    Spectrum s;
    s.frames = static_cast<int>(n / kHop) + 4;
    s.v.resize(static_cast<size_t>(s.frames) * kBins);
    signalsmith::linear::RealFFT<float> fft(kFft);
    std::vector<float> time(kFft);
    std::vector<C> spec(kFft / 2);
    for (int f = 0; f < s.frames; ++f) {
        const int64_t at = static_cast<int64_t>(f - 3) * kHop;
        for (int i = 0; i < kFft; ++i) time[i] = at + i >= 0 && at + i < n ? x[at + i] * window()[i] : 0.0f;
        fft.fft(time.data(), spec.data());
        s.at(0, f) = spec[0].real();
        s.at(kBins - 1, f) = spec[0].imag();
        for (int b = 1; b < kBins - 1; ++b) s.at(b, f) = spec[b];
    }
    return s;
}

std::vector<float> synthesise(const Spectrum& s, int64_t n) {
    std::vector<float> out(n, 0.0f), time(kFft);
    std::vector<C> spec(kFft / 2);
    signalsmith::linear::RealFFT<float> fft(kFft);
    const float scale = 0.5f / kFft;  // squared root-Hann, four deep, sums to 2
    for (int f = 0; f < s.frames; ++f) {
        spec[0] = {s.at(0, f).real(), s.at(kBins - 1, f).real()};
        for (int b = 1; b < kBins - 1; ++b) spec[b] = s.at(b, f);
        fft.ifft(spec.data(), time.data());
        const int64_t at = static_cast<int64_t>(f - 3) * kHop;
        for (int i = 0; i < kFft; ++i)
            if (at + i >= 0 && at + i < n) out[at + i] += time[i] * window()[i] * scale;
    }
    return out;
}

// How late the playback arrives, in samples; -1 when nothing of it is heard.
// The phases of the whole take agree at the true delay and nowhere else.
int64_t findDelay(const std::vector<float>& mic, const std::vector<float>& ref, int rate) {
    const int most = static_cast<int>(kMaxDelaySec * rate);
    int size = 1;
    while (size < most * 4) size <<= 1;
    signalsmith::linear::RealFFT<float> fft(size);
    std::vector<float> a(size), b(size);
    std::vector<C> sa(size / 2), sb(size / 2);
    std::vector<CD> cross(size / 2);
    std::vector<double> pa(size / 2, 0.0), pb(size / 2, 0.0);
    const int64_t n = static_cast<int64_t>(mic.size()), step = size - most;
    for (int64_t at = 0; at < n; at += step) {
        // The microphone's piece starts [most] later than the playback's, so
        // that any delay up to that still finds its partner.
        for (int i = 0; i < size; ++i) {
            b[i] = at + i < n ? ref[at + i] : 0.0f;
            a[i] = i >= most && at + i < n ? mic[at + i] : 0.0f;
        }
        fft.fft(a.data(), sa.data());
        fft.fft(b.data(), sb.data());
        for (int k = 1; k < size / 2; ++k) {
            // Loud moments of the voice must not outvote the rest.
            const double level = std::sqrt(static_cast<double>(std::norm(sa[k])) * std::norm(sb[k])) + 1e-20;
            const double loud = std::sqrt(static_cast<double>(std::norm(sb[k])));
            cross[k] += CD(sa[k]) * std::conj(CD(sb[k])) / level * loud;
            pa[k] += loud;
        }
    }
    const double hz = static_cast<double>(rate) / size;
    for (int k = 0; k < size / 2; ++k) {
        const double f = k * hz;
        const double pass = f < 200 || f > 8000 ? 0.0 : 1.0;
        sa[k] = pa[k] > 0.0 ? C(cross[k] / pa[k] * pass) : C(0.0f);
    }
    fft.ifft(sa.data(), a.data());
    int top = 0;
    for (int d = 0; d < most; ++d) if (std::fabs(a[d]) > std::fabs(a[top])) top = d;
    double rms = 0;
    for (int d = 0; d < most; ++d) rms += static_cast<double>(a[d]) * a[d];
    rms = std::sqrt(rms / most);
    return std::fabs(a[top]) > 8.0 * rms ? top : -1;
}

// Solves the Hermitian system (R + load) h = p in place by Cholesky.
bool solve(std::vector<CD>& r, std::vector<CD>& p, int n) {
    for (int j = 0; j < n; ++j) {
        double d = r[j * n + j].real();
        for (int k = 0; k < j; ++k) d -= std::norm(r[j * n + k]);
        if (!(d > 0.0)) return false;
        const double root = std::sqrt(d);
        r[j * n + j] = root;
        for (int i = j + 1; i < n; ++i) {
            CD s = r[i * n + j];
            for (int k = 0; k < j; ++k) s -= r[i * n + k] * std::conj(r[j * n + k]);
            r[i * n + j] = s / root;
        }
    }
    for (int i = 0; i < n; ++i) {
        CD s = p[i];
        for (int k = 0; k < i; ++k) s -= r[i * n + k] * p[k];
        p[i] = s / r[i * n + i].real();
    }
    for (int i = n - 1; i >= 0; --i) {
        CD s = p[i];
        for (int k = i + 1; k < n; ++k) s -= std::conj(r[k * n + i]) * p[k];
        p[i] = s / r[i * n + i].real();
    }
    return true;
}

// Runs [work] for every bin, on a few cores.
template <class Work>
void everyBin(const Work& work) {
    std::atomic<int> next{1};
    auto run = [&] {
        auto mine = work();
        for (int b; (b = next.fetch_add(1)) < kBins - 1;) mine(b);
    };
    std::vector<std::thread> others;
    const int cores = std::clamp(static_cast<int>(std::thread::hardware_concurrency()) / 2, 1, 4);
    for (int i = 1; i < cores; ++i) others.emplace_back(run);
    run();
    for (auto& t : others) t.join();
}

// One stretch over which the room is taken to stay the same. Returns the beat
// as it was predicted; [mic] keeps the rest.
Spectrum subtract(Spectrum& mic, const std::vector<Spectrum>& ref, int rate) {
    const int frames = mic.frames, sides = static_cast<int>(ref.size());
    const int longest = static_cast<int>(std::ceil(kRoomSec * rate / kHop)) + 1;
    Spectrum beat;
    beat.frames = frames;
    beat.v.assign(mic.v.size(), C(0.0f));
    const int piece = static_cast<int>(kPieceSec * rate / kHop), pieces = std::max(1, frames / piece);
    everyBin([&] {
    const size_t most = static_cast<size_t>(longest) * sides;
    return [&, weight = std::vector<float>(frames), r = std::vector<CD>(most * most), p = std::vector<CD>(most),
            xr = std::vector<float>(most * frames), xi = std::vector<float>(most * frames), wr = std::vector<float>(frames),
            wi = std::vector<float>(frames), rest = std::vector<C>(frames),
            rs = std::vector<C>(most * most * pieces), ps = std::vector<C>(most * pieces), back = std::vector<C>(most * most * pieces),
            near = std::vector<int>(frames), part = std::vector<float>(frames)](int b) mutable {
        // A room lets go of the highs sooner than of the lows.
        const float hz = static_cast<float>(b) * rate / kFft;
        const int taps = hz < 2000.0f ? longest : std::max(4, longest * (hz < 6000.0f ? 6 : 4) / 10), n = taps * sides;
        double loud = 0.0, played = 0.0;
        for (int f = 0; f < frames; ++f) loud += std::norm(mic.at(b, f));
        for (int s = 0; s < sides; ++s) for (int t = 0; t < taps; ++t) {
            float* re = &xr[static_cast<size_t>(s * taps + t) * frames];
            float* im = &xi[static_cast<size_t>(s * taps + t) * frames];
            for (int f = 0; f < frames; ++f) {
                const C v = f >= t ? ref[s].at(b, f - t) : C(0.0f);
                re[f] = v.real();
                im[f] = v.imag();
            }
        }
        for (int f = 0; f < frames; ++f) played += std::norm(ref[0].at(b, f));
        loud /= frames;
        played /= frames;
        if (played < 1e-9 || loud < 1e-12) return;
        for (int f = 0; f < frames; ++f) rest[f] = mic.at(b, f);
        for (int pass = 0; pass < kPasses; ++pass) {
            // The quieter what is left, the more that moment knows.
            for (int f = 0; f < frames; ++f) {
                float e = std::norm(rest[f]) * 2.0f;
                if (f > 0) e += std::norm(rest[f - 1]);
                if (f + 1 < frames) e += std::norm(rest[f + 1]);
                weight[f] = 1.0f / (0.25f * e + static_cast<float>(loud) * 1e-4f);
            }
            for (int i = 0; i < n; ++i) {
                const float* ar = &xr[static_cast<size_t>(i) * frames];
                const float* ai = &xi[static_cast<size_t>(i) * frames];
                for (int f = 0; f < frames; ++f) { wr[f] = ar[f] * weight[f]; wi[f] = ai[f] * weight[f]; }
                for (int s = 0; s < pieces; ++s) {
                    const int f0 = s * piece, f1 = s + 1 == pieces ? frames : f0 + piece;
                    float pr = 0, pi = 0;
                    for (int f = f0; f < f1; ++f) {
                        const C m = mic.at(b, f);
                        pr += wr[f] * m.real() + wi[f] * m.imag();
                        pi += wr[f] * m.imag() - wi[f] * m.real();
                    }
                    ps[static_cast<size_t>(s) * n + i] = {pr, pi};
                    for (int j = 0; j <= i; ++j) {
                        const float* br = &xr[static_cast<size_t>(j) * frames];
                        const float* bi = &xi[static_cast<size_t>(j) * frames];
                        float re = 0, im = 0;
                        for (int f = f0; f < f1; ++f) {
                            re += wr[f] * br[f] + wi[f] * bi[f];
                            im += wr[f] * bi[f] - wi[f] * br[f];
                        }
                        rs[static_cast<size_t>(s) * n * n + static_cast<size_t>(i) * n + j] = {re, im};
                    }
                }
            }
            // Every piece hears its neighbours on both sides, fading with distance.
            const auto spread = [&](std::vector<C>& v, size_t each) {
                std::copy_n(v.begin(), each * pieces, back.begin());
                for (int s = 1; s < pieces; ++s) for (size_t k = 0; k < each; ++k)
                    v[s * each + k] += static_cast<float>(kMemory) * v[(s - 1) * each + k];
                for (int s = pieces - 2; s >= 0; --s) for (size_t k = 0; k < each; ++k)
                    back[s * each + k] += static_cast<float>(kMemory) * back[(s + 1) * each + k];
                for (int s = 0; s + 1 < pieces; ++s) for (size_t k = 0; k < each; ++k)
                    v[s * each + k] += static_cast<float>(kMemory) * back[(s + 1) * each + k];
            };
            spread(rs, static_cast<size_t>(n) * n);
            spread(ps, n);
            bool solved = true;
            for (int s = 0; s < pieces && solved; ++s) {
                double trace = 0.0;
                for (int i = 0; i < n; ++i) {
                    for (int j = 0; j <= i; ++j) r[static_cast<size_t>(i) * n + j] = rs[static_cast<size_t>(s) * n * n + static_cast<size_t>(i) * n + j];
                    p[i] = ps[static_cast<size_t>(s) * n + i];
                    trace += r[static_cast<size_t>(i) * n + i].real();
                }
                for (int i = 0; i < n; ++i) r[static_cast<size_t>(i) * n + i] += trace / n * 1e-3 + 1e-20;
                solved = solve(r, p, n);
                for (int i = 0; i < n; ++i) ps[static_cast<size_t>(s) * n + i] = C(p[i]);
            }
            if (!solved) break;
            // From the middle of one piece to the middle of the next, one room
            // passes into the other.
            for (int f = 0; f < frames; ++f) rest[f] = 0.0f;
            for (int f = 0; f < frames; ++f) {
                const float where = (f + 0.5f) / piece - 0.5f;
                near[f] = std::clamp(static_cast<int>(std::floor(where)), 0, std::max(0, pieces - 2));
                part[f] = pieces < 2 ? 0.0f : std::clamp(where - near[f], 0.0f, 1.0f);
            }
            for (int i = 0; i < n; ++i) {
                const float* ar = &xr[static_cast<size_t>(i) * frames];
                const float* ai = &xi[static_cast<size_t>(i) * frames];
                for (int f = 0; f < frames; ++f) {
                    const C h0 = ps[static_cast<size_t>(near[f]) * n + i];
                    const C h1 = pieces < 2 ? h0 : ps[static_cast<size_t>(near[f] + 1) * n + i];
                    const float hr = h0.real() + (h1.real() - h0.real()) * part[f], hi = h0.imag() + (h1.imag() - h0.imag()) * part[f];
                    rest[f] += C(ar[f] * hr - ai[f] * hi, ar[f] * hi + ai[f] * hr);
                }
            }
            for (int f = 0; f < frames; ++f) {
                beat.at(b, f) = rest[f];
                rest[f] = mic.at(b, f) - rest[f];
            }
        }
        for (int f = 0; f < frames; ++f) mic.at(b, f) = rest[f];
    };
    });
    return beat;
}

// What stays behind follows the beat in level if not in shape. How much of it
// there is shows in the quietest moments of each band.
void quieten(Spectrum& voice, const Spectrum& beat) {
    const int frames = voice.frames;
    constexpr int kWide = 3;
    std::vector<float> e(frames), y(frames), share, gain(frames);
    std::vector<std::vector<float>> all(kBins, std::vector<float>(frames, 1.0f));
    for (int b = 1; b < kBins - 1; ++b) {
        std::fill(e.begin(), e.end(), 1e-14f);
        std::fill(y.begin(), y.end(), 0.0f);
        const int lo = std::max(1, b - kWide), hi = std::min(kBins - 2, b + kWide);
        for (int k = lo; k <= hi; ++k) for (int f = 0; f < frames; ++f) {
            e[f] += std::norm(voice.at(k, f)) / (hi - lo + 1);
            y[f] += std::norm(beat.at(k, f)) / (hi - lo + 1);
        }
        double mean = 0;
        for (float v : y) mean += v / frames;
        if (mean < 1e-14) continue;
        share.clear();
        for (int f = 0; f < frames; ++f) if (y[f] > 0.3f * mean) share.push_back(e[f] / y[f]);
        if (share.size() < 12) continue;
        std::nth_element(share.begin(), share.begin() + share.size() / 6, share.end());
        const float left = std::min(share[share.size() / 6] * 1.6f, 0.5f);
        for (int f = 0; f < frames; ++f) all[b][f] = std::clamp(1.0f - 1.5f * left * y[f] / e[f], kFloor, 1.0f);
    }
    for (int b = 1; b < kBins - 1; ++b) {
        // Opens at once and closes over a few frames, together with its
        // neighbours: single bins that flicker are what chirps.
        const int lo = std::max(1, b - 2), hi = std::min(kBins - 2, b + 2);
        float g = 1.0f;
        for (int f = 0; f < frames; ++f) {
            float want = 0.0f;
            for (int k = lo; k <= hi; ++k) want += all[k][f] / (hi - lo + 1);
            g = want > g ? want : 0.6f * g + 0.4f * want;
            gain[f] = g;
        }
        for (int f = 0; f < frames; ++f) voice.at(b, f) *= gain[f];
    }
}

}  // namespace

BleedResult removeBleed(std::vector<float>& mic, std::vector<float> left, std::vector<float> right, int rate) {
    BleedResult out;
    const int64_t n = static_cast<int64_t>(mic.size());
    if (n < 4LL * rate || static_cast<int64_t>(left.size()) != n || static_cast<int64_t>(right.size()) != n) return out;
    // Middle and sides: a mono beat then needs one path worked out, not two
    // that can't be told apart.
    std::vector<float>&mid = left, &side = right;
    double pm = 0, ps = 0;
    for (int64_t i = 0; i < n; ++i) {
        const float l = left[i], r = right[i];
        mid[i] = 0.5f * (l + r);
        side[i] = 0.5f * (l - r);
        pm += static_cast<double>(mid[i]) * mid[i];
        ps += static_cast<double>(side[i]) * side[i];
    }
    if (pm / n < 1e-8) return out;
    const int64_t delay = findDelay(mic, mid, rate);
    if (delay < 0) return out;
    const int64_t shift = std::max<int64_t>(0, delay - static_cast<int64_t>(kEarlySec * rate));
    const auto late = [&](std::vector<float>& x) {
        x.insert(x.begin(), shift, 0.0f);
        x.resize(n);
    };
    late(mid);
    late(side);
    const bool stereo = ps > pm * 1e-3;

    std::vector<float> result(n, 0.0f);
    const int64_t block = static_cast<int64_t>(kBlockSec * rate), blend = rate;
    double before = 0, after = 0;
    for (int64_t at = 0; at < n;) {
        // A short last piece goes with the one before it.
        const int64_t end = n - at < block * 3 / 2 ? n : at + block;
        const int64_t from = std::max<int64_t>(0, at - blend), len = end - from;
        Spectrum m = analyse(&mic[from], len);
        std::vector<Spectrum> ref;
        ref.push_back(analyse(&mid[from], len));
        if (stereo) ref.push_back(analyse(&side[from], len));
        const Spectrum raw = m;
        const Spectrum beat = subtract(m, ref, rate);
        quieten(m, beat);
        // How far the beat went down where the recording was mostly beat.
        for (int k = 4; k < kBins - 1; ++k) for (int f = 3; f < m.frames - 3; ++f) {
            const float all = std::norm(raw.at(k, f));
            if (std::norm(beat.at(k, f)) < 0.5f * all) continue;
            before += all;
            after += std::norm(m.at(k, f));
        }
        const std::vector<float> y = synthesise(m, len);
        for (int64_t i = from; i < end; ++i) {
            const float w = from == at || i >= at ? 1.0f : static_cast<float>(i - from) / blend;
            result[i] = result[i] * (1.0f - w) + y[i - from] * w;
        }
        at = end;
    }
    out.delayMs = 1000.0f * delay / rate;
    out.reducedDb = static_cast<float>(10.0 * std::log10((before + 1e-12) / (after + 1e-12)));
    if (!(out.reducedDb >= 3.0f)) return out;
    out.found = true;
    mic.swap(result);
    return out;
}
