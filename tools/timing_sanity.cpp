// Nothing in a song may drift apart because of the effects on it. Some need a
// moment before they give the sound back; this holds that every one says how
// long, that blending and bypassing one doesn't hollow out the sound, and that
// tracks, drums, the click, exports and new recordings all stay together, in
// the real engine on a simulated audio device.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include "AudioEngine.h"
#include "EffectHost.h"
#include "HoldBack.h"
#include "Mixdown.h"
#include "effects/PitchTune.h"
#include "effects/tap/VocalTapEffects.h"
#include "fx_kit.h"

#include <chrono>
#include <complex>
#include <functional>
#include <map>
#include <thread>

namespace {
constexpr int kRate = 48000;
AudioEngine& E = AudioEngine::instance();
int64_t st(int i) { int64_t s[AudioEngine::kStateSlots]; E.stateSnapshot(s); return s[i]; }
bool waitFor(const std::function<bool()>& f, int ms = 6000) {
    for (int i = 0; i < ms; ++i) { if (f()) return true; std::this_thread::sleep_for(std::chrono::milliseconds(1)); }
    return false;
}
using Ids = std::vector<std::string>;
EffectChain* chainOf(const Ids& ids, const std::vector<std::vector<float>>& values = {}, const std::vector<uint8_t>& off = {}, const std::vector<float>& mix = {}) {
    return EffectHost::instance().buildChain(ids, values, off, mix, kRate, 8192);
}
// Mono in, left side out, in bursts.
V through(EffectChain& c, const V& x, int burst = 192, const std::function<void(size_t)>& each = {}) {
    V out(x.size()), b(static_cast<size_t>(burst) * 2);
    for (size_t at = 0; at < x.size(); at += burst) {
        const size_t n = std::min<size_t>(burst, x.size() - at);
        if (each) each(at);
        for (size_t i = 0; i < n; ++i) b[2 * i] = b[2 * i + 1] = x[at + i];
        c.process(b.data(), static_cast<int>(n), static_cast<int64_t>(at));
        for (size_t i = 0; i < n; ++i) out[at + i] = b[2 * i];
    }
    return out;
}
// Where y lies closest over x, and how close.
std::pair<int, double> lagOf(const V& x, const V& y, int from, int to, int most = 1200) {
    double best = 0; int at = 0; double xx = 0, yy = 0;
    for (int i = from; i < to; ++i) { xx += double(x[i]) * x[i]; yy += double(y[i]) * y[i]; }
    for (int k = 0; k <= most; ++k) {
        double c = 0;
        for (int i = from; i < to; ++i) c += double(x[i - k]) * y[i];
        if (c > best) best = c, at = k;
    }
    return {at, best / std::sqrt(xx * yy + 1e-20)};
}
// How strong y is against x at a frequency, in dB, from noise.
double heightAt(const V& x, const V& y, double hz) {
    const int n = 4096;
    double a = 0, b = 0;
    for (size_t s = kRate / 2; s + n < x.size(); s += n / 2) {
        std::complex<double> X = 0, Y = 0;
        for (int k = 0; k < n; ++k) {
            const auto e = std::polar(0.5 - 0.5 * std::cos(2 * M_PI * k / n), -2 * M_PI * hz * k / kRate);
            X += e * double(x[s + k]); Y += e * double(y[s + k]);
        }
        a += std::norm(Y); b += std::norm(X);
    }
    return 10 * std::log10(a / b);
}
V soft(double level, size_t n) {  // noise with less top, like music
    V v = hiss(level, n, 3);
    float lp = 0;
    for (float& x : v) { lp += 0.35f * (x - lp); x = lp; }
    return v;
}
void save(const std::string& path, const V& x) {
    std::vector<int16_t> s(x.size());
    for (size_t i = 0; i < x.size(); ++i) s[i] = static_cast<int16_t>(std::lround(x[i] * 32767));
    WavWriter w;
    w.open(path, kRate, WavWriter::Format::I16, 1);
    w.writeSamples(reinterpret_cast<const uint8_t*>(s.data()), s.size() * 2);
    w.finalize();
}
V left(const std::string& path) {
    WavReader r; std::string e;
    if (!r.open(path, e)) return {};
    V v(r.frames() * r.channels()), out(r.frames());
    r.readFrames(0, r.frames(), v.data(), r.channels());
    for (size_t i = 0; i < out.size(); ++i) out[i] = v[i * r.channels()];
    return out;
}

void holdBack() {
    const V x = soft(-12, 48000);
    V s(x.size() * 2);
    for (size_t i = 0; i < x.size(); ++i) s[2 * i] = s[2 * i + 1] = x[i];
    auto run = [&](int burst, const std::function<int(size_t)>& want) {
        HoldBack h; h.prepare();
        V y = s;
        for (size_t at = 0; at < x.size(); at += burst) h.run(y.data() + 2 * at, static_cast<int>(std::min<size_t>(burst, x.size() - at)), want(at));
        return y;
    };
    check(run(192, [](size_t) { return 0; }) == s, "held back by nothing, every sample is as it came");
    const V late = run(192, [](size_t) { return 333; });
    bool exact = true;
    for (size_t i = 2000; i < x.size(); ++i) exact = exact && late[2 * i] == x[i - 333];
    check(exact, "held back by 333 it is 333 later and otherwise the same");
    const auto changing = [](size_t at) { return at < 9600 ? 0 : at < 28800 ? 144 : 70; };
    const V a = run(192, changing);
    V tone(s.size());
    for (size_t i = 0; i < x.size(); ++i) tone[2 * i] = tone[2 * i + 1] = 0.5f * std::sin(2 * float(M_PI) * 220 * i / kRate);
    HoldBack h; h.prepare();
    V y = tone;
    for (size_t at = 0; at < x.size(); at += 192) h.run(y.data() + 2 * at, 192, changing(at));
    double step = 0;
    for (size_t i = 1; i < x.size(); ++i) step = std::max(step, double(std::fabs(y[2 * i] - y[2 * i - 2])));
    check(step < 0.5 * 2 * M_PI * 220 / kRate * 1.3, "moving to another place makes no click (%.4f)", step);
    exact = true;
    for (size_t i = 20000; i < 28000; ++i) exact = exact && a[2 * i] == x[i - 144];
    for (size_t i = 30000; i < 40000; ++i) exact = exact && a[2 * i] == x[i - 70];
    check(exact, "and it ends up exactly there");
}

// What an effect says about its delay is so.
void everyEffect() {
    const V noise = soft(-20, kRate * 3), sung = voice(kRate, 3, -20);
    std::vector<const LADSPA_Descriptor*> all;
    for (unsigned long i = 0; const LADSPA_Descriptor* d = pawBuiltinDescriptor(i); ++i) all.push_back(d);
    for (unsigned long i = 0; i < kVocalTapCount; ++i) all.push_back(vaVocalTapDescriptor(i));
    // Chorused, turned around or cut up: there is no one moment to compare.
    const std::map<std::string, const char*> moving = {{"paw_reverser", ""}, {"paw_vibrato", ""}, {"paw_doubler", ""}, {"paw_multiband", ""}, {"paw_phaser", ""}, {"paw_moving_filter", ""}};
    for (const LADSPA_Descriptor* d : all) {
        const int says = pawLateness(d, kRate);
        std::unique_ptr<EffectChain> c(chainOf({std::string("builtin:") + d->Label}));
        check(c->lateness() == says, "%s: its chain is as late as it is", d->Label);
        if (moving.count(d->Label)) { check(says == 0, "%s: changes the time by itself", d->Label); continue; }
        const auto [at, close] = lagOf(noise, through(*c, noise), kRate, kRate * 2);
        check(std::abs(at - says) <= 4 && close > 0.45, "%s: says %d frames, noise comes %d later (%.2f alike)", d->Label, says, at, close);
    }
    // The pitch movers wander while somebody sings; in the middle they are
    // where they say, give or take half a cycle. By the flutter of a note, too fast for the evening-out
    // of the level to follow.
    struct { const char* id; std::vector<float> set; const char* what; } sing[] = {
            {"paw_tune", {0, 1, 10, 100, 440}, "tuned"}, {"paw_voice", {4, 0}, "a third up"}, {"paw_voice", {-5, 0}, "a fourth down"},
            {"paw_voice", {0, 3}, "a smaller singer"}, {"paw_voice", {-3, -4}, "down and bigger"}};
    for (double hz : {110.0, 173.0, 260.0}) {
        V sung(kRate * 6);
        double ph = 0;
        for (size_t i = 0; i < sung.size(); ++i) {
            const double t = double(i) / kRate;
            ph += hz * std::pow(2, 0.4 / 12 * std::sin(2 * M_PI * 0.6 * t)) / kRate;
            double s = 0;
            for (int k = 1; k <= 12; ++k) s += std::sin(2 * M_PI * k * ph + k * k) / k;
            sung[i] = static_cast<float>(0.1 * s * (1 + 0.5 * std::sin(2 * M_PI * 23 * t)));
        }
        auto flutter = [](const V& v) { std::complex<double> a = 0; for (int i = kRate; i < kRate * 6; ++i) a += double(v[i]) * v[i] * std::polar(1.0, -2 * M_PI * 23 * i / kRate); return a; };
        for (const auto& s : sing) {
            std::unique_ptr<EffectChain> c(chainOf({std::string("builtin:") + s.id}, {s.set}));
            const double at = -std::arg(flutter(through(*c, sung)) * std::conj(flutter(sung))) / (2 * M_PI * 23) * kRate;
            check(std::fabs(at - c->lateness()) <= std::max(100.0, 0.5 * kRate / hz), "%s, %s, at %.0f Hz: the voice comes %.0f frames later, it says %d", s.id, s.what, hz, at, c->lateness());
        }
    }
}

// Half effect, half untouched: nothing may go missing between the two.
void blends() {
    const V x = soft(-30, kRate * 3);
    struct { const char* id; std::vector<float> set; double most; } fx[] = {
            {"paw_tplimiter", {0, 0, 32}, 0.2}, {"paw_maximizer", {0, 0, 50}, 0.4}, {"paw_multiband", {190, 3162, 0, 0, 0, 0, 0, 0, 2}, 0.3},
            {"paw_multiband", {130, 3800, 0, 0, 0, 0, 0, 0, 2}, 0.3}, {"paw_tune", {0, 1, 40, 100, 440}, 0.3}, {"paw_voice", {0, 0}, 0.3}};
    for (const auto& f : fx) for (float mix : {0.25f, 0.5f, 0.75f}) {
        std::unique_ptr<EffectChain> c(chainOf({std::string("builtin:") + f.id}, {f.set}, {}, {mix}));
        const V y = through(*c, x);
        double lo = 99, hi = -99, where = 0;
        for (double hz = 60; hz < 15000; hz *= 1.09) { const double h = heightAt(x, y, hz); if (h < lo) lo = h, where = hz; hi = std::max(hi, h); }
        check(lo > -f.most && hi < f.most, "%s at %.0f %%: %.2f to %.2f dB (lowest at %.0f Hz)", f.id, 100 * mix, lo, hi, where);
    }
    // An amp has a sound of its own, but no holes in it.
    for (float mix : {0.3f, 0.5f}) {
        std::unique_ptr<EffectChain> c(chainOf({"builtin:paw_amp"}, {{0, 0, 0, 0, 0, 0}}, {}, {mix}));
        const V y = through(*c, x);
        double lo = 99;
        for (double hz = 200; hz < 15000; hz *= 1.12) lo = std::min(lo, heightAt(x, y, hz));
        check(lo > -2, "paw_amp at %.0f %%: %.2f dB at the least", 100 * mix, lo);
    }
    // Bypassed it is as late as switched on, and the sound itself untouched.
    for (const char* id : {"paw_tplimiter", "paw_maximizer", "paw_amp", "paw_tune", "paw_voice"}) {
        std::unique_ptr<EffectChain> c(chainOf({std::string("builtin:") + id}, {}, {1}));
        const int late = c->lateness();
        bool same = true;
        for (int burst : {64, 192, 511}) {
            std::unique_ptr<EffectChain> k(chainOf({std::string("builtin:") + id}, {}, {1}));
            const V y = through(*k, x, burst);
            for (size_t i = kRate / 10; i < x.size(); ++i) same = same && y[i] == x[i - late];
        }
        check(late > 0 && same, "%s bypassed: the same sound %d frames later", id, late);
    }
    // On and off while a note plays, without a click.
    V tone(kRate * 2);
    for (size_t i = 0; i < tone.size(); ++i) tone[i] = 0.25f * std::sin(2 * float(M_PI) * 190 * i / kRate);
    for (const char* id : {"paw_tplimiter", "paw_maximizer", "paw_multiband", "paw_voice"}) {
        std::unique_ptr<EffectChain> c(chainOf({std::string("builtin:") + id}, {id == std::string("paw_maximizer") ? std::vector<float>{0, 0, 50} : std::vector<float>{}}));
        bool off = false;
        const V y = through(*c, tone, 192, [&](size_t at) { if (at % 24000 == 0) { c->setUnitState(0, off, 1.0f); off = !off; } });
        double jump = 0;
        for (size_t i = 9602; i < y.size(); ++i) jump = std::max(jump, double(std::fabs(y[i] - 2 * y[i - 1] + y[i - 2])));
        check(jump < 0.0016, "%s switched off and on over a low note: no click (%.5f)", id, jump);
    }
}

const std::string kClip = "/tmp/va_timing_a.wav", kDrum = "/tmp/va_timing_d.wav", kOut = "/tmp/va_timing_out.wav";
MixdownTrack track(int id, const Ids& fx, const V& x, float pan = 0) {
    MixdownTrack t;
    t.id = id; t.pan = pan; t.name = "T" + std::to_string(id);
    ClipRef c; c.path = kClip; c.length = static_cast<int64_t>(x.size()); c.timelineStart = 0;
    t.clips = {c};
    t.effectIds = fx; t.effectValues.resize(fx.size()); t.effectBypasses.assign(fx.size(), 0); t.effectMixes.assign(fx.size(), 1.0f);
    return t;
}

void exports() {
    const V x = soft(-24, kRate * 2);
    save(kClip, x);
    const V quiet = left(kClip);
    MixdownOptions wide; wide.format = WavWriter::Format::Float32;
    MixdownTrack plain; plain.id = -1;
    auto render = [&](const std::vector<MixdownTrack>& t, const MixdownTrack& m, const SampleBank& bank = {}, const HitList& hits = {}) {
        const std::string e = renderMixdown(t, m, bank, hits, kRate, kOut, wide);
        check(e.empty(), "renders: %s", e.c_str());
        return left(kOut);
    };
    const V dry = render({track(1, {}, x)}, plain);
    MixdownTrack master = plain;
    master.effectIds = {"builtin:paw_maximizer"}; master.effectValues = {{0, 0, 50}}; master.effectBypasses = {0}; master.effectMixes = {1};
    // The same take on two tracks, one of them through the slow effects.
    const Ids slow = {"builtin:paw_tplimiter", "builtin:paw_voice", "builtin:paw_tplimiter"};
    const V both = render({track(1, {}, x), track(2, slow, x)}, plain), finished = render({track(1, {}, x), track(2, slow, x)}, master);
    check(both.size() == dry.size() && finished.size() == dry.size(), "the file is as long as without effects (%zu, %zu, %zu)", dry.size(), both.size(), finished.size());
    double e = 0, d = 0;
    for (size_t i = kRate / 10; i < quiet.size(); ++i) { e += std::pow(2 * dry[i], 2); d += std::pow(both[i] - 2 * dry[i], 2); }
    check(10 * std::log10(d / e) < -90, "a take doubled with itself through three slow effects adds up (%.0f dB)", 10 * std::log10(d / e + 1e-20));
    const auto [at, close] = lagOf(dry, finished, kRate / 2, kRate);
    check(at <= 1 && close > 0.8, "and a finished song begins where the song begins (%d, %.4f alike)", at, close);
    const double first = db(rms(finished, 0, 200) / rms(both, 0, 200));
    check(std::fabs(first) < 1, "from its very first moment (%.2f dB)", first);
    // Drums, too.
    V hit(200); for (size_t i = 0; i < hit.size(); ++i) hit[i] = 0.5f * (1 - i / 200.0f);
    SampleBank bank; Sample s; s.trackId = 3; s.frames = 200; s.stereo.resize(400);
    for (size_t i = 0; i < 200; ++i) s.stereo[2 * i] = s.stereo[2 * i + 1] = hit[i];
    bank.samples = {s};
    HitList hits; hits.hits = {{9000, 0, 1.0f}, {40000, 0, 1.0f}};
    MixdownTrack kit; kit.id = 3; kit.name = "Kit";
    MixdownTrack empty = track(2, slow, x); empty.gain = 0;
    const V drums = render({kit, empty}, master, bank, hits);
    const size_t top = std::max_element(drums.begin(), drums.begin() + 20000) - drums.begin();
    check(std::llabs(static_cast<long long>(top) - 9000) <= 2, "a drum hit is where it was put (%zu)", top);
}

// Clicks at prime spacing, so a match has only one meaning.
int64_t clickAt(int k) { return 5003 + 12007LL * k; }
std::vector<int64_t> onsets(const V& v, float over) {
    std::vector<int64_t> out;
    int64_t last = -1000;
    for (int64_t i = 0; i < static_cast<int64_t>(v.size()); ++i) if (v[i] > over) { if (i - last > 300) out.push_back(i); last = i; }
    return out;
}

// Everything the speaker got, and what of it came after a moment.
size_t soFar() { std::lock_guard<std::mutex> l(oboe::FakeAir::lock); return oboe::FakeAir::played.size(); }
V since(size_t mark) {
    std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
    return V(oboe::FakeAir::played.begin() + static_cast<std::ptrdiff_t>(mark), oboe::FakeAir::played.end());
}

void live() {
    const int64_t gen = 21, song = kRate * 6;
    V clicks(song, 0.0f);
    for (int k = 0; clickAt(k) + 40 < song; ++k) for (int i = 0; i < 40; ++i) clicks[clickAt(k) + i] = 0.5f - 0.0125f * i;
    save(kClip, clicks);
    oboe::FakeAir::delay = 1500;
    oboe::FakeAir::level = 0.0f;
    E.openSong(gen);
    ClipRef c; c.path = kClip; c.length = song;
    for (int id : {1, 2}) {
        E.setTrackParams(gen, id, id == 1 ? 0.4f : 0.5f, 0, false, false, false, AudioEngine::kInputNone, false);
        E.syncTrackClips(gen, id, {c});
    }
    check(E.openStreams(1, 1, kRate, true).empty(), "streams open");
    E.setInputGain(1.0f);
    // What the speaker gets from the start of the song on.
    auto heard = [&](int64_t frames, int64_t from = 0) {
        E.transportStopAll();
        E.seek(from);
        waitFor([&] { return E.playhead() == from; });
        std::this_thread::sleep_for(std::chrono::milliseconds(60));
        const size_t mark = soFar();
        E.transportPlayPause();
        waitFor([&] { return E.playhead() >= frames; });
        E.transportStopAll();
        return since(mark);
    };
    check(E.songLateFrames() == 0, "nothing on the tracks: the song is on time");
    const auto before = onsets(heard(60000), 0.2f);
    check(before.size() >= 4 && before[1] - before[0] == 12007, "two tracks, one click (%zu)", before.size());

    // One of them gets a limiter, a tuner and an amp; the other waits for it.
    E.setTrackChain(gen, 2, chainOf({"builtin:paw_tplimiter", "builtin:paw_tune", "builtin:paw_amp"}, {{}, {}, {0, 0, 0, 0, 0, 0}}));
    E.setTrackChain(gen, -1, chainOf({"builtin:paw_maximizer"}, {{0, 0, 0}}));
    const int late = E.songLateFrames();
    check(late == 70 + PitchTune::lateness(kRate) + 4 + 73, "now the song is %d frames late", late);
    E.setTrackParams(gen, 2, 0.0f, 0, false, false, false, AudioEngine::kInputNone, false);
    const auto one = onsets(heard(60000), 0.1f);
    E.setTrackParams(gen, 2, 0.5f, 0, false, false, false, AudioEngine::kInputNone, false);
    E.setTrackParams(gen, 1, 0.0f, 0, false, false, false, AudioEngine::kInputNone, false);
    const auto two = onsets(heard(60000), 0.1f);
    E.setTrackParams(gen, 1, 0.4f, 0, false, false, false, AudioEngine::kInputNone, false);
    // Playback starts on a burst of its own; what counts is the distance to
    // the click, which goes by the playhead.
    E.setMetronome(gen, true, 48000.0f * 60 / 12007, 1);
    E.setTrackParams(gen, 1, 0.0f, 0, false, false, false, AudioEngine::kInputNone, false);
    E.setTrackParams(gen, 2, 0.0f, 0, false, false, false, AudioEngine::kInputNone, false);
    const auto beat = onsets(heard(60000), 0.02f);
    E.setTrackParams(gen, 1, 0.4f, 0, false, false, false, AudioEngine::kInputNone, false);
    const V withClick = heard(60000);
    E.setMetronome(gen, false, 120, 1);
    E.setTrackParams(gen, 2, 0.5f, 0, false, false, false, AudioEngine::kInputNone, false);
    check(one.size() >= 4 && two.size() >= 4 && beat.size() >= 4, "all are heard (%zu, %zu, %zu)", one.size(), two.size(), beat.size());
    if (one.size() >= 4 && two.size() >= 4)
        check(std::llabs((one[1] - one[0]) - 12007) == 0 && std::llabs((two[1] - two[0]) - 12007) <= 2, "each keeps time");
    {
        // The metronome's first beat is frame 0, the song's first click 5003.
        const auto all = onsets(withClick, 0.02f);
        bool right = all.size() >= 6;
        for (size_t i = 1; i + 1 < all.size() && i < 6; ++i) { const int64_t gap = all[i + 1] - all[i]; right = right && (std::llabs(gap - 5003) <= 40 || std::llabs(gap - 7004) <= 40); }
        check(right, "the metronome is as late as the song it counts (%lld, %lld)", all.size() > 3 ? (long long)(all[2] - all[1]) : -1, all.size() > 3 ? (long long)(all[3] - all[2]) : -1);
    }

    // Both together are one click, as sharp as either.
    const V sum = heard(60000);
    const auto joined = onsets(sum, 0.1f);
    check(joined.size() >= 4, "both together (%zu)", joined.size());
    if (joined.size() >= 3) {
        double most = 0;
        for (int64_t i = joined[1]; i < joined[1] + 40; ++i) most = std::max(most, double(sum[i]));
        check(most > 0.8 * 0.45, "and they fall on each other (%.2f of 0.45)", most);
    }

    // A take sung to that song: what the engine reports is where it belongs.
    oboe::FakeAir::level = 0.5f;
    E.setTrackParams(gen, 3, 1, 0, false, false, true, AudioEngine::kInputCh1, false);
    E.setInputGain(4.0f);
    E.seek(30000);
    check(E.toggleRecordSession(gen, "/tmp", "va_timing_take", 0) == AudioEngine::kRecToggleStarted, "a take starts");
    waitFor([] { return E.playhead() > 120000; });
    E.transportStopAll();
    waitFor([] { return st(AudioEngine::kStRecResultReady) != 0; });
    const auto l = E.recordResultLongs();
    const auto p = E.recordResultPaths();
    int good = 0, bad = 0;
    if (l.size() > 3 && l[3] >= 1) {
        for (int64_t at : onsets(left(p[0]), 0.1f)) {
            const int64_t sung = at + l[0] - oboe::FakeAir::delay - E.songLateFrames();
            const int64_t off = sung - clickAt(static_cast<int>(std::llround((sung - 5003) / 12007.0)));
            (std::llabs(off) <= 3 ? good : bad)++;
        }
        std::remove(p[0].c_str());
    }
    check(good >= 5 && bad == 0, "every click in the take is where the song has it (%d, %d off)", good, bad);
    oboe::FakeAir::level = 0.0f;

    // Around a loop nothing slips.
    E.setTrackParams(gen, 3, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    E.setLoop(gen, true, 4000, 4000 + 3 * 12007);
    E.transportStopAll();
    E.seek(4000);
    std::this_thread::sleep_for(std::chrono::milliseconds(60));
    const size_t mark = soFar();
    E.transportPlayPause();
    waitFor([&] { return soFar() > mark + 200000; });
    E.transportStopAll();
    const V looped = since(mark);
    const auto round = onsets(looped, 0.1f);
    int steady = 0;
    for (size_t i = 1; i < round.size(); ++i) steady += std::llabs(round[i] - round[i - 1] - 12007) <= 2;
    check(round.size() >= 12 && steady + 1 == static_cast<int>(round.size()), "around a loop every click keeps its distance (%d of %zu)", steady, round.size() - 1);
    E.setLoop(gen, false, 0, 0);

    // A singer who hears herself waits for nobody: no effects on her track, and
    // the slow ones elsewhere don't hold her back. A mic burst per burst.
    oboe::FakeAir::voice = 0.5f;
    for (int id : {1, 2}) E.setTrackParams(gen, id, 0, 0, false, false, false, AudioEngine::kInputNone, false);
    E.setTrackChain(gen, -1, nullptr);
    E.setInputGain(1.0f);
    E.setTrackParams(gen, 3, 1, 0, false, false, true, AudioEngine::kInputCh1, true);
    auto phase = [&] {
        std::this_thread::sleep_for(std::chrono::milliseconds(120));
        const size_t from = soFar();
        waitFor([&] { return soFar() > from + 48000; });
        double peak = 0;
        for (float v : since(from)) peak = std::max(peak, double(std::fabs(v)));
        return peak;
    };
    const double hears = phase();
    const int64_t cushion = st(AudioEngine::kStMonitorFill);
    E.setTrackChain(gen, 2, nullptr);
    const double same = phase();
    check(hears > 0.45 && std::fabs(hears - same) < 0.02 && cushion == st(AudioEngine::kStMonitorFill), "hearing herself is as quick as without them (%.2f, %.2f)", hears, same);
    E.closeStreams();
    E.shutdown();
}
}  // namespace

int main(int argc, char** argv) {
    gVerbose = true;
    EffectHost::instance().scan("");
    const std::string only = argc > 1 ? argv[1] : "";
    if (only.empty() || only == "hold") holdBack();
    if (only.empty() || only == "fx") everyEffect();
    if (only.empty() || only == "blend") blends();
    if (only.empty() || only == "export") exports();
    if (only.empty() || only == "live") live();
    for (const std::string& f : {kClip, kDrum, kOut}) std::remove(f.c_str());
    printf("%d timing checks, %d failed\n", gChecks, gFailures);
    return gFailures ? 1 : 0;
}
