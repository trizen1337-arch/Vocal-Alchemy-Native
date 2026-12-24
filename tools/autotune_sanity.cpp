// Pitch correction (fat1 port) through the real EffectHost, on synthetic
// sung vowels. Measures pitch accuracy, scale snapping, how much vibrato and
// slide survive at each Retune setting, latency, level, clicks and CPU.
// Pass a folder as argv[1] to also write before/after WAVs for listening.
#include "EffectHost.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <functional>
#include <memory>
#include <string>
#include <vector>

namespace {
constexpr int rate = 48000;
constexpr double pi = 3.14159265358979323846;
constexpr const char* kId = "builtin:va_autotune";
int failed = 0;
const char* outDir = nullptr;

void check(bool ok, const char* msg) {
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", msg);
    if (!ok) ++failed;
}

// Port order: Key, Scale, Retune, Amount, Hold, Fast, Tuning.
struct Params {
    float key = 0, scale = 0, retune = 0.1f, amount = 1, hold = 0.5f, fast = 0, tuning = 440;
    std::vector<float> v() const { return {key, scale, retune, amount, hold, fast, tuning}; }
};

// Additive "ah" vowel: harmonics to 5 kHz, shaped by three formants, with a
// pitch curve f(t), a phrase envelope and a little breath noise.
std::vector<float> vowel(double seconds, const std::function<double(double)>& hz,
                         double attack = 0.03, double release = 0.05, uint32_t seed = 1) {
    const int n = static_cast<int>(seconds * rate);
    std::vector<float> out(n);
    const double F[3] = {700, 1220, 2600}, B[3] = {110, 120, 160}, G[3] = {1.0, 0.5, 0.25};
    std::vector<double> phase(64, 0.0);
    double ph = 0;
    for (int i = 0; i < n; ++i) {
        const double t = static_cast<double>(i) / rate;
        const double f0 = hz(t);
        ph += f0 / rate;
        ph -= std::floor(ph);
        double s = 0;
        for (int k = 1; k < 64 && k * f0 < 5000; ++k) {
            const double fk = k * f0;
            double g = 0;
            for (int j = 0; j < 3; ++j) g += G[j] / (1 + std::pow((fk - F[j]) / B[j], 2));
            s += (g + 0.02) / k * std::sin(2 * pi * k * ph);
        }
        seed = seed * 1664525u + 1013904223u;
        const double noise = (static_cast<double>(seed >> 8) / 16777216.0 - 0.5) * 0.004;
        double env = std::min({1.0, t / attack, (seconds - t) / release});
        out[i] = static_cast<float>(std::max(0.0, env) * (0.35 * s + noise));
    }
    return out;
}

std::vector<float> toStereo(const std::vector<float>& m) {
    std::vector<float> s(m.size() * 2);
    for (size_t i = 0; i < m.size(); ++i) s[2 * i] = s[2 * i + 1] = m[i];
    return s;
}

std::vector<float> left(const std::vector<float>& s) {
    std::vector<float> m(s.size() / 2);
    for (size_t i = 0; i < m.size(); ++i) m[i] = s[2 * i];
    return m;
}

double secondsInProcess = 0;
long framesProcessed = 0;

std::vector<float> run(const std::vector<float>& mono, const Params& p, int block = 192) {
    auto& host = EffectHost::instance();
    std::unique_ptr<EffectChain> chain(host.buildChain({kId}, {p.v()}, {0}, {1.0f}, rate, 1024));
    if (!chain || chain->unitCount() != 1) { check(false, "chain builds"); return mono; }
    auto buf = toStereo(mono);
    const int frames = static_cast<int>(mono.size());
    auto t0 = std::chrono::steady_clock::now();
    for (int off = 0; off < frames; off += block) {
        const int n = std::min(block, frames - off);
        chain->process(buf.data() + 2 * off, n);
    }
    secondsInProcess += std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    framesProcessed += frames;
    return left(buf);
}

// YIN pitch estimate of a window starting at `start`; 0 when unvoiced.
double yin(const std::vector<float>& x, int start, int w = 1600) {
    const int tmin = rate / 1000, tmax = rate / 70;
    if (start < 0 || start + w + tmax >= static_cast<int>(x.size())) return 0;
    double energy = 0;
    for (int i = 0; i < w; ++i) energy += x[start + i] * x[start + i];
    if (energy / w < 1e-5) return 0;
    std::vector<double> d(tmax + 2, 0.0);
    for (int tau = 1; tau <= tmax + 1; ++tau) {
        double s = 0;
        for (int i = 0; i < w; ++i) {
            const double e = x[start + i] - x[start + i + tau];
            s += e * e;
        }
        d[tau] = s;
    }
    double run = 0;
    std::vector<double> c(tmax + 2, 1.0);
    for (int tau = 1; tau <= tmax + 1; ++tau) {
        run += d[tau];
        c[tau] = d[tau] * tau / (run > 0 ? run : 1);
    }
    int best = -1;
    for (int tau = tmin; tau <= tmax; ++tau) {
        if (c[tau] < 0.12) {
            while (tau + 1 <= tmax && c[tau + 1] < c[tau]) ++tau;
            best = tau;
            break;
        }
    }
    if (best < 0) return 0;
    const double a = c[best - 1], b = c[best], cc = c[best + 1];
    const double den = a - 2 * b + cc;
    const double shift = std::fabs(den) > 1e-12 ? 0.5 * (a - cc) / den : 0;
    return rate / (best + shift);
}

double cents(double hz, double ref) { return 1200 * std::log2(hz / ref); }
double noteHz(int midi) { return 440 * std::pow(2.0, (midi - 69) / 12.0); }
// Distance in cents to the nearest equal-tempered note.
double offGrid(double hz) {
    const double m = 69 + 12 * std::log2(hz / 440);
    return 100 * (m - std::round(m));
}

// Pitch track every 5 ms between t0 and t1 seconds.
std::vector<double> track(const std::vector<float>& x, double t0, double t1) {
    std::vector<double> f;
    for (double t = t0; t < t1; t += 0.005) f.push_back(yin(x, static_cast<int>(t * rate)));
    return f;
}

// Delay of y relative to x by cross-correlation over [0, maxLag].
int delayOf(const std::vector<float>& x, const std::vector<float>& y, int maxLag) {
    int best = 0;
    double bestv = -1e30;
    const int n = static_cast<int>(std::min(x.size(), y.size())) - maxLag;
    for (int lag = 0; lag <= maxLag; ++lag) {
        double s = 0;
        for (int i = rate / 4; i < n; i += 2) s += x[i] * y[i + lag];
        if (s > bestv) { bestv = s; best = lag; }
    }
    return best;
}

double rmsRange(const std::vector<float>& x, int a, int b) {
    double s = 0;
    for (int i = a; i < b; ++i) s += x[i] * x[i];
    return std::sqrt(s / std::max(1, b - a));
}

// Largest second difference: a click shows up as a spike far above the
// signal's own curvature.
double maxD2(const std::vector<float>& x, int a, int b) {
    double m = 0;
    for (int i = std::max(a, 2); i < b; ++i) m = std::max(m, std::fabs(x[i] - 2.0 * x[i - 1] + x[i - 2]));
    return m;
}

void writeWav(const std::string& name, const std::vector<float>& x) {
    if (!outDir) return;
    const std::string path = std::string(outDir) + "/" + name + ".wav";
    FILE* f = std::fopen(path.c_str(), "wb");
    if (!f) return;
    auto u32 = [&](uint32_t v) { std::fwrite(&v, 4, 1, f); };
    auto u16 = [&](uint16_t v) { std::fwrite(&v, 2, 1, f); };
    const uint32_t bytes = static_cast<uint32_t>(x.size() * 2);
    std::fwrite("RIFF", 1, 4, f); u32(36 + bytes); std::fwrite("WAVEfmt ", 1, 8, f);
    u32(16); u16(1); u16(1); u32(rate); u32(rate * 2); u16(2); u16(16);
    std::fwrite("data", 1, 4, f); u32(bytes);
    for (float v : x) {
        const int16_t s = static_cast<int16_t>(std::lround(std::max(-1.0f, std::min(1.0f, v)) * 32767));
        std::fwrite(&s, 2, 1, f);
    }
    std::fclose(f);
}

double median(std::vector<double> v) {
    if (v.empty()) return 0;
    std::sort(v.begin(), v.end());
    return v[v.size() / 2];
}
}  // namespace

int main(int argc, char** argv) {
    if (argc > 1) outDir = argv[1];
    auto& host = EffectHost::instance();
    host.scan("");
    const EffectInfo* info = host.find(kId);
    check(info && !info->stereo && info->controls.size() == 7, "pitch correct registered as a mono effect with 7 controls");
    if (!info) return 1;
    for (const auto& c : info->controls)
        std::printf("      control %-16s def %.3f [%g, %g]%s%s\n", c.name.c_str(), c.def, c.min, c.max,
                    c.integer ? " int" : "", c.toggled ? " toggle" : "");

    // 1. Latency, from a vowel with correction off, normal and low-latency.
    const auto ref = vowel(3.0, [](double t) { return noteHz(57) * (1 + 0.004 * std::sin(2 * pi * 5.5 * t)); });
    Params off; off.amount = 0;
    const int lat = delayOf(ref, run(ref, off), 3000);
    Params offFast = off; offFast.fast = 1;
    const int latFast = delayOf(ref, run(ref, offFast), 3000);
    std::printf("      latency: normal %d samples (%.1f ms), low-latency %d samples (%.1f ms) at 48 kHz\n",
                lat, lat * 1000.0 / rate, latFast, latFast * 1000.0 / rate);
    check(lat > 900 && lat < 1200, "normal mode delay matches fat1's reported 1056 samples");
    check(latFast < 400, "low-latency mode delay is under 400 samples");

    // 2. Sustained detuned notes, chromatic: does output land on the note?
    std::printf("      sustained notes, chromatic, Retune 0.1 s (cents off the nearest note, median of last 2 s):\n");
    double worst = 0, worstFast = 0;
    for (double det : {-45.0, -30.0, -15.0, 20.0, 35.0, 45.0}) {
        for (int midi : {50, 57, 64, 69}) {
            const double hz = noteHz(midi) * std::pow(2.0, det / 1200);
            const auto in = vowel(3.0, [hz](double) { return hz; });
            const auto outN = run(in, Params{});
            Params pf; pf.fast = 1;
            const auto outF = run(in, pf);
            std::vector<double> e, ef;
            for (double f : track(outN, 1.0, 2.8)) if (f > 0) e.push_back(std::fabs(cents(f, noteHz(midi))));
            for (double f : track(outF, 1.0, 2.8)) if (f > 0) ef.push_back(std::fabs(cents(f, noteHz(midi))));
            worst = std::max(worst, median(e));
            worstFast = std::max(worstFast, median(ef));
            if (midi == 57) {
                std::printf("        A3 %+5.0f c in -> %.2f c out (low-latency %.2f c)\n", det, median(e), median(ef));
                if (det == 35.0) { writeWav("01_A3_sharp35_dry", in); writeWav("01_A3_sharp35_tuned", outN); }
            }
        }
    }
    std::printf("      worst median error over D3, A3, E4, A4 x 6 detunings: %.2f c (low-latency %.2f c)\n", worst, worstFast);
    check(worst < 5.0, "every detuned note lands within 5 cents of the nearest note");
    check(worstFast < 5.0, "low-latency mode lands within 5 cents too");

    // 3. How fast a note is pulled in after its onset.
    {
        const double hz = noteHz(57) * std::pow(2.0, 40.0 / 1200);
        const auto in = vowel(1.5, [hz](double) { return hz; }, 0.01);
        auto settleMs = [&](const std::vector<float>& out, int delay) {
            const auto tr = track(out, delay / double(rate), 1.2);
            for (size_t i = 0; i + 3 < tr.size(); ++i) {
                bool ok = true;
                for (size_t j = i; j < i + 4; ++j) ok = ok && tr[j] > 0 && std::fabs(cents(tr[j], noteHz(57))) < 5;
                if (ok) return i * 5.0;
            }
            return -1.0;
        };
        Params pf; pf.fast = 1;
        const double settle = settleMs(run(in, Params{}), lat);
        const double settleFast = settleMs(run(in, pf), latFast);
        std::printf("      onset of A3 +40 c: within 5 c of A3 %.0f ms after the delayed onset (low-latency %.0f ms)\n",
                    settle, settleFast);
        check(settle >= 0 && settle < 120, "a fresh note is corrected within 120 ms of its onset");
        check(settleFast >= 0 && settleFast < 120, "low-latency mode corrects a fresh note within 120 ms");
    }

    // 4. Vibrato survival vs Retune: 5.5 Hz, +/-40 c around A3.
    {
        const auto in = vowel(4.0, [](double t) { return noteHz(57) * std::pow(2.0, 40.0 / 1200 * std::sin(2 * pi * 5.5 * t)); });
        auto depth = [](const std::vector<double>& tr) {
            std::vector<double> c;
            for (double f : tr) if (f > 0) c.push_back(cents(f, noteHz(57)));
            if (c.empty()) return 0.0;
            std::sort(c.begin(), c.end());
            return (c[c.size() * 95 / 100] - c[c.size() * 5 / 100]) / 2;
        };
        const double inDepth = depth(track(in, 1.0, 3.8));
        std::printf("      vibrato +/-40 c at 5.5 Hz, input measures +/-%.1f c; output by Retune:\n", inDepth);
        writeWav("02_vibrato_dry", in);
        double hard = 0, soft = 0;
        for (float r : {0.02f, 0.05f, 0.1f, 0.2f, 0.5f}) {
            Params p; p.retune = r;
            const auto out = run(in, p);
            const double d = depth(track(out, 1.0 + lat / double(rate), 3.8));
            if (r == 0.02f) { hard = d; writeWav("02_vibrato_retune_0.02s", out); }
            if (r == 0.5f) { soft = d; writeWav("02_vibrato_retune_0.5s", out); }
            std::printf("        Retune %.2f s -> +/-%.1f c\n", r, d);
        }
        check(hard < soft, "faster Retune flattens more vibrato than slower Retune");
    }

    // 5. Slide A3 -> C4 over 1.5 s: chromatic should step note to note.
    {
        const auto in = vowel(3.0, [](double t) {
            const double a = std::clamp((t - 0.6) / 1.5, 0.0, 1.0);
            return noteHz(57) * std::pow(2.0, 3 * a / 12);
        });
        Params hard; hard.retune = 0.02f;
        const auto out = run(in, hard);
        auto onGrid = [](const std::vector<double>& tr) {
            int n = 0, k = 0;
            for (double f : tr) if (f > 0) { ++n; if (std::fabs(offGrid(f)) < 10) ++k; }
            return n ? 100.0 * k / n : 0.0;
        };
        const double gi = onGrid(track(in, 0.6, 2.1));
        const double go = onGrid(track(out, 0.6 + lat / double(rate), 2.1 + lat / double(rate)));
        std::printf("      slide A3->C4: time within 10 c of a note, input %.0f%%, output (Retune 0.02 s) %.0f%%\n", gi, go);
        writeWav("03_slide_dry", in);
        writeWav("03_slide_hard", out);
        check(go > 75 && go > gi + 30, "a slide is snapped to steps");
    }

    // 6. Scale: C major. 190 Hz (F#3 +46 c) must go to G3, not F#3.
    {
        Params cmaj; cmaj.scale = 1;
        const auto in = vowel(3.0, [](double) { return 190.0; });
        const auto out = run(in, cmaj);
        const double f = median(track(out, 1.0, 2.8));
        std::printf("      C major, 190 Hz in -> %.2f Hz out (G3 = %.2f Hz, F#3 = %.2f Hz)\n", f, noteHz(55), noteHz(54));
        check(std::fabs(cents(f, noteHz(55))) < 5, "C major snaps F#3 +46 c to G3");
        Params dmin; dmin.scale = 2; dmin.key = 2;  // D natural minor: no F#, no C#
        const auto in2 = vowel(3.0, [](double) { return noteHz(61) * std::pow(2.0, 20.0 / 1200); });  // C#4 +20 c
        const double f2 = median(track(run(in2, dmin), 1.0, 2.8));
        std::printf("      D minor, C#4 +20 c in -> %.2f Hz out (D4 = %.2f, C4 = %.2f)\n", f2, noteHz(62), noteHz(60));
        check(std::fabs(cents(f2, noteHz(62))) < 5, "D minor snaps C#4 +20 c to D4");
    }

    // 7. Level and clicks on a phrase with gaps and a pitch wobble.
    {
        std::vector<float> in;
        const double notes[] = {noteHz(57) * 1.012, noteHz(60) * 0.985, noteHz(64) * 1.02, noteHz(62) * 0.99};
        for (double hz : notes) {
            auto v = vowel(0.7, [hz](double t) { return hz * (1 + 0.006 * std::sin(2 * pi * 4.8 * t)); });
            in.insert(in.end(), v.begin(), v.end());
            in.insert(in.end(), rate / 6, 0.0f);
        }
        in.insert(in.end(), rate, 0.0f);
        Params p;
        const auto out = run(in, p);
        const int n = static_cast<int>(in.size()) - rate;
        const double rIn = rmsRange(in, 0, n), rOut = rmsRange(out, lat, n + lat);
        const double d2In = maxD2(in, 0, n), d2Out = maxD2(out, lat, n + lat);
        std::printf("      phrase: level change %+.2f dB, largest 2nd difference in %.4f / out %.4f\n",
                    20 * std::log10(rOut / rIn), d2In, d2Out);
        writeWav("04_phrase_dry", in);
        writeWav("04_phrase_tuned", out);
        check(std::fabs(20 * std::log10(rOut / rIn)) < 1.0, "level stays within 1 dB");
        check(d2Out < 3 * d2In, "no click spikes beyond 3x the input's own curvature");
        bool finite = true;
        for (float v : out) finite = finite && std::isfinite(v) && std::fabs(v) < 4;
        check(finite, "output finite and bounded");
        double tail = 0;
        for (size_t i = out.size() - rate / 4; i < out.size(); ++i) tail = std::max(tail, double(std::fabs(out[i])));
        check(tail < 1e-4, "silence after the phrase is silent");
    }

    // 8. Bypass bit-exact, through the host.
    {
        const auto in = toStereo(vowel(1.0, [](double) { return 221.0; }));
        auto buf = in;
        std::unique_ptr<EffectChain> chain(host.buildChain({kId}, {Params{}.v()}, {1}, {1.0f}, rate, 512));
        for (int off = 0; off < static_cast<int>(buf.size() / 2); off += 256)
            chain->process(buf.data() + 2 * off, std::min(256, static_cast<int>(buf.size() / 2) - off));
        check(buf == in, "bypassed pitch correct is bit-exact dry");
    }

    // 9. CPU: stereo pair (two mono instances), 192-frame bursts.
    {
        secondsInProcess = 0; framesProcessed = 0;
        const auto in = vowel(30.0, [](double t) { return 200 + 60 * std::sin(2 * pi * 0.3 * t); });
        run(in, Params{});
        const double perBlock = secondsInProcess / (framesProcessed / 192.0) * 1e6;
        const double rt = (framesProcessed / double(rate)) / secondsInProcess;
        std::printf("      CPU (this desktop, stereo pair): %.1f us per 192-frame block (4 ms), %.0fx real time\n", perBlock, rt);
        check(rt > 20, "runs at least 20x faster than real time on the desktop");
    }

    std::printf("%s\n", failed ? "autotune_sanity: FAILED" : "autotune_sanity: all passed");
    return failed ? 1 : 0;
}
