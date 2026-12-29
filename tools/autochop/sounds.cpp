// What AutoChop is held against: recordings made up here, with the places somebody would cut them known exactly,
// and a few put together from real recordings that come with the app, all of them CC0 (Virtuosity Drums, VSCO 2,
// Karoryfer). Nobody's voice is in it: the voices are a throat of arithmetic.
//   sounds <folder>             writes <name>.wav for each
//   sounds <folder> maps <to> [seed]  and <name>.map, its curves with what is known about it, for the Kotlin side
//   sounds one <file.wav> <to>  the curves of any other file
// tools/autochop/run.sh builds and runs it.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <random>
#include <string>
#include <vector>

#include "SoundMap.h"
#include "WavFile.h"

namespace {
using V = std::vector<float>;
constexpr double kPi = 3.14159265358979;

struct Sound {
    std::string name, made;  // made: "arithmetic" or "recorded"
    int rate = 48000, channels = 1;
    V x;                     // interleaved
    // Pauses somebody hears, seconds, from and until; hits; and where it becomes something else.
    std::vector<std::pair<double, double>> pauses;
    std::vector<double> hits, changes;
    double bpm = 0;
};

std::mt19937 rng(1);
double uniform(double a, double b) { return a + (b - a) * (rng() / 4294967296.0); }
double normal() { return std::sqrt(-2 * std::log(uniform(1e-12, 1))) * std::cos(2 * kPi * uniform(0, 1)); }
double db(double d) { return std::pow(10.0, d / 20); }

void add(Sound& s, double at, const V& y, double gain, double pan = 0) {
    const int64_t from = std::llround(at * s.rate);
    const int64_t need = (from + static_cast<int64_t>(y.size())) * s.channels;
    if (static_cast<int64_t>(s.x.size()) < need) s.x.resize(need, 0.0f);
    for (size_t i = 0; i < y.size(); ++i)
        for (int c = 0; c < s.channels; ++c)
            s.x[(from + i) * s.channels + c] += static_cast<float>(y[i] * gain * (s.channels == 1 ? 1 : 1 + (c ? pan : -pan)));
}
void length(Sound& s, double sec) { s.x.resize(static_cast<size_t>(std::llround(sec * s.rate)) * s.channels, 0.0f); }

// ---- a voice ----

// A buzz through four resonances one after another, with its loudness and pitch over time.
V sung(int rate, double sec, const std::function<double(double)>& hz, const std::function<double(double)>& amp, int vowel) {
    static const double kVowels[6][2] = {{750, 1200}, {300, 2300}, {320, 850}, {560, 1850}, {480, 900}, {620, 1180}};
    const double f[4][2] = {{kVowels[vowel][0], 80}, {kVowels[vowel][1], 110}, {2700, 160}, {3600, 220}};
    V x(static_cast<size_t>(sec * rate));
    double ph = 0, a[128] = {};
    for (size_t i = 0; i < x.size(); ++i) {
        const double t = static_cast<double>(i) / rate, h0 = hz(t);
        ph += h0 / rate;
        const int most = std::min(127, static_cast<int>(std::min(7000.0, 0.45 * rate) / h0));
        double v = 0;
        for (int h = 1; h <= most; ++h) {
            if (i % 64 == 0) {
                double g = 1.0 / h;
                for (auto& m : f) { const double q = h * h0 / m[0]; g /= std::hypot(1 - q * q, q * m[1] / m[0]); }
                a[h] = g;
            }
            v += a[h] * std::sin(2 * kPi * h * ph + h * h * 0.7);
        }
        x[i] = static_cast<float>(0.03 * v * amp(t));
    }
    return x;
}
V hiss(int rate, double sec, double low, double high) {  // noise in a band, two poles each side
    V x(static_cast<size_t>(sec * rate));
    const double a = std::exp(-2 * kPi * std::min(high, rate * 0.45) / rate), b = std::exp(-2 * kPi * low / rate);
    double l = 0, l2 = 0, h = 0, h2 = 0;
    for (float& v : x) {
        l += (1 - a) * (normal() - l); l2 += (1 - a) * (l - l2);
        h += (1 - b) * (l2 - h); const double y = l2 - h; h2 += (1 - b) * (y - h2);
        v = static_cast<float>(y - h2);
    }
    return x;
}
double bell(double t, double sec, double in, double out) { return std::min({1.0, t / in, (sec - t) / out}); }

struct Way { double syllable, gap, pitch, breath; };  // seconds, seconds, Hz, how loud the consonants are
constexpr Way kRap = {0.16, 0.015, 115, 1.0}, kTalk = {0.19, 0.03, 140, 0.8};

// One phrase; returns how long it is.
double phrase(Sound& s, double at, int syllables, double gain, const Way& w) {
    double t = at;
    for (int i = 0; i < syllables; ++i) {
        const double len = w.syllable * uniform(0.75, 1.3), p = w.pitch * uniform(0.9, 1.2);
        const int v = static_cast<int>(rng() % 6);
        if (rng() % 3) {  // a consonant: s, t, k or so
            const double c = uniform(0.025, 0.07);
            V n = hiss(s.rate, c, 2500, 9000);
            for (size_t k = 0; k < n.size(); ++k) n[k] *= static_cast<float>(bell(static_cast<double>(k) / s.rate, c, 0.004, 0.012));
            add(s, t, n, gain * 0.25 * w.breath);
            t += c * 0.7;
        }
        add(s, t, sung(s.rate, len, [=](double x) { return p * (1 - 0.15 * x / len); }, [=](double x) { return bell(x, len, 0.015, 0.05) * (1 - 0.35 * x / len); }, v), gain);
        t += len + (i + 1 < syllables ? w.gap * uniform(0.3, 1.6) : 0);
    }
    return t - at;
}
// Phrases with pauses between them.
void verse(Sound& s, double start, const std::vector<std::pair<int, double>>& lines, const std::vector<double>& levels, const Way& w, double gain = 1) {
    double t = start;
    for (size_t i = 0; i < lines.size(); ++i) {
        const double len = phrase(s, t, lines[i].first, gain * db(levels.empty() ? 0 : levels[i % levels.size()]), w);
        if (i + 1 < lines.size()) s.pauses.push_back({t + len, t + len + lines[i].second});
        t += len + lines[i].second;
    }
}
void room(Sound& s, double level, bool hum = true, double from = 0, double to = 1e9) {
    const int64_t n = static_cast<int64_t>(s.x.size()) / s.channels;
    for (int c = 0; c < s.channels; ++c) {
        double low = 0;
        for (int64_t i = 0; i < n; ++i) {
            const double g = normal();
            low += 0.05 * (g - low);
            const double t = static_cast<double>(i) / s.rate;
            if (t < from || t >= to) continue;
            s.x[i * s.channels + c] += static_cast<float>(level * (0.6 * g + 1.6 * low + (hum ? 0.8 * std::sin(2 * kPi * 50 * t) + 0.3 * std::sin(2 * kPi * 150 * t) : 0)));
        }
    }
}

// ---- drums and strings ----

V kick(int r) { V x(r * 3 / 10); double ph = 0; for (size_t i = 0; i < x.size(); ++i) { const double t = static_cast<double>(i) / r; ph += (45 + 120 * std::exp(-t * 35)) / r; x[i] = static_cast<float>(std::sin(2 * kPi * ph) * std::exp(-t * 14)); } return x; }
V snare(int r) { V x = hiss(r, 0.2, 700, 9000); for (size_t i = 0; i < x.size(); ++i) { const double t = static_cast<double>(i) / r; x[i] = static_cast<float>(2.2 * x[i] * std::exp(-t * 22) + 0.5 * std::sin(2 * kPi * 190 * t) * std::exp(-t * 25)); } return x; }
V hat(int r) { V x = hiss(r, 0.06, 6000, 16000); for (size_t i = 0; i < x.size(); ++i) x[i] *= static_cast<float>(2 * std::exp(-static_cast<double>(i) / r * 60)); return x; }
V plucked(int r, double hz, double sec, double soft = 0.5) {  // Karplus and Strong's string
    const int n = std::max(2, static_cast<int>(r / hz));
    V line(n), x(static_cast<size_t>(sec * r));
    double l = 0;
    for (float& v : line) { l += (1 - soft) * (normal() - l); v = static_cast<float>(l); }
    double last = 0;
    const double keep = std::pow(10.0, -3.0 / (hz * 3.0));  // 60 dB in three seconds
    for (size_t i = 0; i < x.size(); ++i) { const double v = line[i % n]; line[i % n] = static_cast<float>(keep * 0.5 * (v + last)); last = v; x[i] = static_cast<float>(0.5 * v); }
    for (size_t i = 0; i < x.size(); ++i) x[i] *= static_cast<float>(std::min(1.0, (x.size() - i) / (0.02 * r)));
    return x;
}
V file(const std::string& path, int want) {
    WavReader r; std::string err;
    if (!r.open(path, err)) { std::fprintf(stderr, "%s: %s\n", path.c_str(), err.c_str()); std::exit(2); }
    V x(r.frames()); r.readFrames(0, r.frames(), x.data(), 1);
    if (r.sampleRate() == want) return x;
    V y(static_cast<size_t>(static_cast<double>(x.size()) * want / r.sampleRate()));
    for (size_t i = 0; i < y.size(); ++i) { const double at = static_cast<double>(i) * r.sampleRate() / want; const size_t k = static_cast<size_t>(at); y[i] = k + 1 < x.size() ? static_cast<float>(x[k] + (x[k + 1] - x[k]) * (at - k)) : 0; }
    return y;
}
// A recorded note out of the app's SoundFont, by the name it has there.
V note(const std::string& name, double hz, double sec, int rate) {
    static std::vector<char> b = [] { std::ifstream f("app/src/main/assets/starter.sf2", std::ios::binary); return std::vector<char>(std::istreambuf_iterator<char>(f), {}); }();
    auto chunk = [&](const char* id) { for (size_t i = 0; i + 8 < b.size(); ++i) if (!std::memcmp(&b[i], id, 4)) return i; std::fprintf(stderr, "no %s\n", id); std::exit(2); };
    static const size_t smpl = chunk("smpl"), shdr = chunk("shdr");
    auto u32 = [&](size_t i) { uint32_t v; std::memcpy(&v, &b[i], 4); return v; };
    for (size_t r = shdr + 8; r + 46 <= shdr + 8 + u32(shdr + 4); r += 46) {
        if (name != std::string(&b[r], strnlen(&b[r], 20))) continue;
        const uint32_t from = u32(r + 20), to = u32(r + 24), rs = u32(r + 36);
        const double base = 440 * std::pow(2, (static_cast<uint8_t>(b[r + 40]) - 69) / 12.0), step = static_cast<double>(rs) / rate * hz / base;
        V x(static_cast<size_t>(sec * rate));
        for (size_t i = 0; i < x.size(); ++i) {
            const size_t k = static_cast<size_t>(i * step);
            if (from + k + 1 >= to) break;
            int16_t p, q; std::memcpy(&p, &b[smpl + 8 + 2 * (from + k)], 2); std::memcpy(&q, &b[smpl + 8 + 2 * (from + k + 1)], 2);
            x[i] = static_cast<float>((p + (q - p) * (i * step - k)) / 32768 * std::min(1.0, (x.size() - i) / (0.05 * rate)));
        }
        return x;
    }
    std::fprintf(stderr, "no sound called %s\n", name.c_str()); std::exit(2);
}

// A bar of 16 steps: K kick, S snare, h hat, o both kick and hat, x snare and hat.
void drums(Sound& s, const char* bar, int bars, double from, const std::function<V(char)>& hit, double level = 1, double loose = 0) {
    const double step = 60 / s.bpm / 4;
    for (int b = 0; b < bars; ++b) for (int i = 0; i < 16; ++i) {
        const char c = bar[i];
        if (c == '.') continue;
        const double at = from + (b * 16 + i) * step + (loose > 0 ? uniform(0, loose) : 0);
        if (c == 'K' || c == 'o') add(s, at, hit('K'), level * 0.8);
        if (c == 'S' || c == 'x') add(s, at, hit('S'), level * 0.7);
        if (c == 'h' || c == 'o' || c == 'x') add(s, at, hit('h'), level * 0.35, 0.4);
        s.hits.push_back(at);
    }
}

std::vector<Sound> all(uint32_t seed) {
    std::vector<Sound> out;
    const std::vector<std::pair<int, double>> lines = {{7, 0.45}, {9, 0.35}, {6, 0.7}, {10, 0.4}, {8, 0.5}, {5, 0.9}, {9, 0.3}, {7, 0}};
    auto make = [&](const char* name, int rate = 48000, int channels = 1, const char* made = "arithmetic") { rng.seed(static_cast<uint32_t>(out.size() * 7919 + 17 + seed)); Sound s; s.name = name; s.rate = rate; s.channels = channels; s.made = made; return s; };
    { Sound s = make("rap-clean"); verse(s, 0.4, lines, {}, kRap); length(s, s.x.size() / 48000.0 + 0.6); room(s, db(-72)); out.push_back(s); }
    { Sound s = make("rap-noisy"); verse(s, 0.4, lines, {}, kRap); length(s, s.x.size() / 48000.0 + 0.6); room(s, db(-39)); out.push_back(s); }
    { Sound s = make("rap-quiet-and-loud"); verse(s, 0.4, lines, {0, -14, 1, -1, -18, 0, 2, -12}, kRap); length(s, s.x.size() / 48000.0 + 0.6); room(s, db(-66)); out.push_back(s); }
    { Sound s = make("rap-one-soft-line"); verse(s, 0.4, lines, {0, -1, 1, -11, 0, 0, 9, -1}, kRap, 0.5); length(s, s.x.size() / 48000.0 + 0.6); room(s, db(-70)); out.push_back(s); }
    { Sound s = make("rap-far-phone"); verse(s, 0.4, lines, {}, kRap, db(-42)); length(s, s.x.size() / 48000.0 + 0.6); room(s, db(-90)); out.push_back(s); }
    for (int r : {8000, 22050, 44100, 96000}) { Sound s = make(r == 8000 ? "rap-8k" : r == 22050 ? "rap-22k" : r == 44100 ? "rap-44k" : "rap-96k", r); verse(s, 0.4, lines, {}, kRap); length(s, s.x.size() / static_cast<double>(r) + 0.6); room(s, db(-66)); out.push_back(s); }
    { Sound s = make("rap-stereo", 48000, 2); verse(s, 0.4, lines, {}, kRap); length(s, s.x.size() / 96000.0 + 0.6); room(s, db(-66)); out.push_back(s); }
    { Sound s = make("speech"); verse(s, 0.6, {{6, 0.6}, {12, 0.35}, {9, 1.2}, {4, 0.5}, {15, 0.8}, {7, 0}}, {0, -3, -1, 2, -2, 0}, kTalk); length(s, s.x.size() / 48000.0 + 0.8); room(s, db(-58)); out.push_back(s); }
    { Sound s = make("gated-voice"); verse(s, 0.0, lines, {}, kRap); out.push_back(s); }  // between the words nothing at all
    {   // Long notes that run into each other, a breath between the lines.
        Sound s = make("singing");
        double t = 0.5;
        for (int line = 0; line < 4; ++line) {
            const double len = uniform(3.2, 4.6), rest = 0.55;
            const double notes[4] = {220, 247, 294, 262};
            add(s, t, sung(48000, len, [=](double x) { const int k = std::min(3, static_cast<int>(x / len * 4)); const double into = x / len * 4 - k; const double p = k ? notes[k - 1] : notes[0]; return (p + (notes[k] - p) * std::min(1.0, into * 8)) * (1 + 0.008 * std::sin(2 * kPi * 5.5 * x)); }, [=](double x) { return bell(x, len, 0.08, 0.25) * (0.8 + 0.2 * std::sin(x * 2)); }, line), 0.9);
            V b = hiss(48000, 0.25, 800, 5000); for (size_t i = 0; i < b.size(); ++i) b[i] *= static_cast<float>(std::sin(kPi * i / b.size()));
            if (line < 3) { add(s, t + len + rest - 0.27, b, 0.012); s.pauses.push_back({t + len - 0.1, t + len + rest}); }
            t += len + rest;
        }
        length(s, t + 0.2); room(s, db(-68)); out.push_back(s);
    }
    {   // Picked strings that ring over one another, never quite still.
        Sound s = make("guitar", 48000, 2); s.bpm = 96;
        const double chord[4][4] = {{82.4, 123.5, 164.8, 196}, {110, 164.8, 220, 261.6}, {98, 146.8, 196, 246.9}, {130.8, 164.8, 196, 261.6}};
        const double step = 60 / s.bpm / 2;
        for (int i = 0; i < 48; ++i) { const double at = 0.05 + i * step; add(s, at, plucked(48000, chord[(i / 8) % 4][(i * 3) % 4], 1.6), 0.5 * uniform(0.7, 1), uniform(-0.4, 0.4)); s.hits.push_back(at); }
        length(s, 0.05 + 48 * step); room(s, db(-74), false); out.push_back(s);
    }
    {   // Soft for a while, then loud, without a pause.
        Sound s = make("soft-then-loud", 48000, 2); s.bpm = 96;
        const double step = 60 / s.bpm / 2;
        for (int i = 0; i < 64; ++i) { const double at = 0.05 + i * step; const bool loud = i >= 32; add(s, at, plucked(48000, (loud ? 98.0 : 196.0) * std::pow(2, (i * 5 % 12) / 12.0), 1.4, loud ? 0.2 : 0.7), loud ? 0.9 : 0.12); if (loud) add(s, at, plucked(48000, 98.0 * 1.5, 1.2, 0.2), 0.6); s.hits.push_back(at); }
        s.changes.push_back(0.05 + 32 * step);
        length(s, 0.05 + 64 * step); room(s, db(-74), false); out.push_back(s);
    }
    auto drum = [](char c) { return c == 'K' ? kick(48000) : c == 'S' ? snare(48000) : hat(48000); };
    { Sound s = make("drum-loop", 48000, 2); s.bpm = 92; drums(s, "o.h.x.hKh.o.x.h.", 4, 0, drum); length(s, 16 * 60 / 92.0); out.push_back(s); }
    { Sound s = make("drum-loop-fast"); s.bpm = 174; drums(s, "o.h.x.hho.o.x.hh", 8, 0, drum); length(s, 32 * 60 / 174.0); out.push_back(s); }
    for (const char* kit : {"live-1", "studio-1"}) {
        // Real drums, played a little loose.
        Sound s = make(kit[0] == 'l' ? "real-drums-live" : "real-drums-studio", 48000, 2, "recorded"); s.bpm = kit[0] == 'l' ? 88 : 120;
        const std::string dir = std::string("app/src/main/assets/kits/") + kit + "/";
        const V k = file(dir + "00.wav", 48000), n = file(dir + "01.wav", 48000), h = file(dir + "03.wav", 48000);
        drums(s, "o.h.x.hKo.h.x.h.", 4, 0.02, [&](char c) { return c == 'K' ? k : c == 'S' ? n : h; }, 1, 0.012);
        length(s, 0.02 + 16 * 60 / s.bpm); out.push_back(s);
    }
    {   // A real piano and a real double bass.
        Sound s = make("real-piano-and-bass", 48000, 2, "recorded"); s.bpm = 80;
        const double beat = 60 / s.bpm;
        const double roots[4] = {130.8, 110, 87.3, 98};
        for (int i = 0; i < 16; ++i) {
            const double at = 0.03 + i * beat, r = roots[(i / 4) % 4];
            add(s, at, note("Real piano 53", r * (i % 2 ? 2 : 1.5), 1.5, 48000), 0.8, -0.3); add(s, at, note("Real piano 57", r * 2.52, 1.5, 48000), 0.6, 0.3);
            if (i % 2 == 0) add(s, at, note("Double bass 33", r / 2, 1.4, 48000), 0.7);
            s.hits.push_back(at);
        }
        length(s, 0.03 + 16 * beat); out.push_back(s);
    }
    {   // A finished track: drums, bass and chords, and after eight bars the drums leave and it turns dark.
        Sound s = make("instrumental", 48000, 2); s.bpm = 100;
        drums(s, "o.h.x.h.o.hKx.h.", 8, 0, drum, 0.8);
        const double bar = 240 / s.bpm;
        for (int b = 0; b < 16; ++b) {
            const double f = std::vector<double>{55, 65.4, 49, 73.4}[b % 4];
            V x(static_cast<size_t>(bar * 48000)); for (size_t i = 0; i < x.size(); ++i) { const double t = i / 48000.0; double v = 0.6 * std::sin(2 * kPi * f * t); for (int h = 1; h < (b < 8 ? 14 : 5); ++h) v += 0.25 / h * (std::sin(2 * kPi * 4 * f * h * t) + std::sin(2 * kPi * 6 * f * h * 1.002 * t)); x[i] = static_cast<float>(v * bell(t, bar, 0.01, 0.01)); }
            add(s, b * bar, x, b < 8 ? 0.3 : 0.2);
            if (b >= 8) s.hits.push_back(b * bar);
        }
        s.changes.push_back(8 * bar);
        length(s, 16 * bar); out.push_back(s);
    }
    {   // One long chord, nothing to cut.
        Sound s = make("held-pad", 48000, 2); V x(48000 * 14);
        for (size_t i = 0; i < x.size(); ++i) { const double t = i / 48000.0; for (double f : {110.0, 164.8, 220.0, 277.2, 329.6}) x[i] += static_cast<float>(0.1 * std::sin(2 * kPi * f * t + 0.3 * std::sin(2 * kPi * 0.3 * t)) + 0.04 * std::sin(2 * kPi * 2.003 * f * t)); }
        add(s, 0, x, 0.8); out.push_back(s);
    }
    { Sound s = make("only-the-room"); length(s, 12); room(s, db(-50)); out.push_back(s); }
    { Sound s = make("nothing-at-all"); length(s, 6); out.push_back(s); }
    {   // Twenty-two seconds of waiting, then a line.
        Sound s = make("long-silence"); const double len = phrase(s, 22, 9, 1, kRap); s.pauses.push_back({0, 22}); length(s, 22 + len + 4); s.pauses.push_back({22 + len, 26 + len}); room(s, db(-60)); out.push_back(s);
    }
    {   // Halfway the window is opened and the singer steps back from the microphone.
        Sound s = make("another-room");
        const std::vector<std::pair<int, double>> half = {{7, 0.45}, {9, 0.35}, {6, 0.5}, {8, 0.4}, {7, 0.5}};
        verse(s, 0.4, half, {}, kRap); double t = s.x.size() / 48000.0;
        const double turn = t + 0.35;
        s.pauses.push_back({t, t + 0.7});
        Sound far = make("x"); rng.seed(99); verse(far, 0, half, {-7}, kRap);
        double l = 0; for (float& v : far.x) { l += 0.12 * (v - l); v = static_cast<float>(l); }
        for (auto& p : far.pauses) s.pauses.push_back({p.first + t + 0.7, p.second + t + 0.7});
        add(s, t + 0.7, far.x, 1); length(s, s.x.size() / 48000.0 + 0.5);
        room(s, db(-68), true, 0, turn); room(s, db(-46), false, turn); s.changes.push_back(turn); out.push_back(s);
    }
    return out;
}

void curves(const std::string& wav, const std::string& to, const std::string& head) {
    WavReader r; std::string err;
    if (!r.open(wav, err)) { std::fprintf(stderr, "%s: %s\n", wav.c_str(), err.c_str()); std::exit(2); }
    const int hop = r.sampleRate() / 100;
    const auto m = soundMap(wav, 0, hop, 0, 1 << 30);
    std::ofstream f(to, std::ios::binary);
    f << "rate=" << r.sampleRate() << " hop=" << hop << " frames=" << r.frames() << " hops=" << m.size() / kMapValues << head << "\n";
    // Half a decibel is finer than anything that is made of it.
    for (float v : m) f.put(static_cast<char>(static_cast<uint8_t>(std::clamp(std::lround((v + 140) * 255 / 146), 0L, 255L))));
}
}  // namespace

int main(int argc, char** argv) {
    if (argc == 4 && std::string(argv[1]) == "one") { curves(argv[2], argv[3], " made=other"); return 0; }
    if (argc < 2) return 1;
    const std::string dir = argv[1];
    for (const Sound& s : all(argc > 4 ? static_cast<uint32_t>(std::atoi(argv[4])) : 0)) {
        WavWriter w; w.open(dir + "/" + s.name + ".wav", s.rate, WavWriter::Format::I16, s.channels);
        std::vector<int16_t> pcm(s.x.size());
        for (size_t i = 0; i < pcm.size(); ++i) pcm[i] = static_cast<int16_t>(std::lround(std::clamp(s.x[i], -1.0f, 1.0f) * 32767));
        w.writeSamples(reinterpret_cast<const uint8_t*>(pcm.data()), pcm.size() * 2); w.finalize();
        if (argc < 4) continue;
        std::string head = " made=" + s.made + " channels=" + std::to_string(s.channels) + " bpm=" + std::to_string(s.bpm);
        auto list = [&](const char* k, const std::vector<double>& v) { head += std::string(" ") + k + "="; for (size_t i = 0; i < v.size(); ++i) { char b[32]; std::snprintf(b, sizeof b, "%s%.4f", i ? "," : "", v[i]); head += b; } };
        std::vector<double> p; for (auto& q : s.pauses) { p.push_back(q.first); p.push_back(q.second); }
        list("pauses", p); list("hits", s.hits); list("changes", s.changes);
        curves(dir + "/" + s.name + ".wav", std::string(argv[3]) + "/" + s.name + ".map", head);
    }
}
