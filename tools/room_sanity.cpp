// "Make room" steps back for a voice on another track. This holds that it does
// so by as much as it says, only in the middle and only while there is a voice,
// that a muted voice is none, and that the song played and the song exported
// have the same dip.
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include "AudioEngine.h"
#include "EffectHost.h"
#include "Mixdown.h"
#include "fx_kit.h"

#include <chrono>
#include <complex>
#include <functional>
#include <thread>

namespace {
constexpr int kRate = 48000;
const char* const kBeat = "/tmp/va_room_beat.wav";
const char* const kVoice = "/tmp/va_room_voice.wav";
const char* const kOut = "/tmp/va_room_out.wav";
using Voice = MixdownTrack::Voice;

void save(const char* path, const V& l, const V& r) {
    WavWriter w;
    w.open(path, kRate, WavWriter::Format::Float32, 2);
    std::vector<float> b(l.size() * 2);
    for (size_t i = 0; i < l.size(); ++i) { b[2 * i] = l[i]; b[2 * i + 1] = r[i]; }
    w.writeSamples(reinterpret_cast<const uint8_t*>(b.data()), b.size() * 4);
    w.finalize();
}
struct Two { V l, r; };
Two load(const char* path) {
    WavReader f; std::string e;
    f.open(path, e);
    std::vector<float> b(static_cast<size_t>(f.frames()) * 2);
    f.readFrames(0, f.frames(), b.data(), 2);
    Two t{V(f.frames()), V(f.frames())};
    for (size_t i = 0; i < t.l.size(); ++i) { t.l[i] = b[2 * i]; t.r[i] = b[2 * i + 1]; }
    return t;
}
double part(const V& v, double hz, size_t a, size_t n) {
    std::complex<double> s = 0; double w = 0;
    for (size_t i = 0; i < n; ++i) { const double h = 0.5 - 0.5 * std::cos(2 * M_PI * i / n); s += h * v[a + i] * std::polar(1.0, -2 * M_PI * hz * (a + i) / kRate); w += h; }
    return db(2 * std::abs(s) / w);
}
ClipRef clip(const char* path, int64_t frames, int64_t at = 0) { ClipRef c; c.path = path; c.length = frames; c.timelineStart = at; return c; }

// Six seconds of beat: 2 kHz in the middle, 2.6 kHz on the sides, 90 Hz under
// it. From 2 to 4 s a voice, a 300 Hz tone of -20 dB.
constexpr int64_t kSong = kRate * 6, kIn = kRate * 2, kOutOf = kRate * 4;
const std::vector<float> kSetting = {6, 2000, -34, 0};

void setUp() {
    V l(kSong), r(kSong), v(kOutOf - kIn);
    for (size_t i = 0; i < l.size(); ++i) {
        const double t = double(i) / kRate, mid = 0.1 * std::sin(2 * M_PI * 2000 * t) + 0.2 * std::sin(2 * M_PI * 90 * t), side = 0.05 * std::sin(2 * M_PI * 2600 * t);
        l[i] = static_cast<float>(mid + side); r[i] = static_cast<float>(mid - side);
    }
    for (size_t i = 0; i < v.size(); ++i) v[i] = static_cast<float>(0.1414 * std::sin(2 * M_PI * 300 * i / kRate));
    save(kBeat, l, r);
    save(kVoice, v, v);
}
std::vector<MixdownTrack> song(Voice voice, bool mute = false) {
    MixdownTrack b, v;
    b.id = 1; b.clips = {clip(kBeat, kSong)}; b.effectIds = {"builtin:paw_make_room"}; b.effectValues = {kSetting}; b.name = "Beat";
    v.id = 2; v.clips = {clip(kVoice, kOutOf - kIn, kIn)}; v.voice = voice; v.mute = mute; v.name = "Voice";
    return {b, v};
}
Two mix(const std::vector<MixdownTrack>& t) {
    MixdownOptions o; o.format = WavWriter::Format::Float32;
    const std::string e = renderMixdown(t, MixdownTrack{}, SampleBank{}, HitList{}, kRate, kOut, o);
    check(e.empty(), "it renders %s", e.c_str());
    return load(kOut);
}
V half(const Two& t, float sign) { V v(t.l.size()); for (size_t i = 0; i < v.size(); ++i) v[i] = 0.5f * (t.l[i] + sign * t.r[i]); return v; }

void exported() {
    const Two on = mix(song(Voice::Yes));
    const V mid = half(on, 1), side = half(on, -1);
    const size_t s = 9600;
    const double before = part(mid, 2000, kIn - 2 * s, s), during = part(mid, 2000, kIn + kRate, s), after = part(mid, 2000, kOutOf + 2 * kRate - 2 * s, s);
    check(std::fabs(before + 20) < 0.01 && std::fabs(after + 20) < 0.05, "without a voice nothing moves (%.2f, %.2f dB)", before, after);
    check(std::fabs(during + 26) < 0.3, "while it is there the middle is %.1f dB down, of 6", before - during);
    check(std::fabs(part(side, 2600, kIn + kRate, s) - part(side, 2600, s, s)) < 0.01, "the sides stay as they are");
    check(std::fabs(part(mid, 90, kIn + kRate, 2 * s) - part(mid, 90, s, 2 * s)) < 0.2, "and so do the lows");
    check(std::fabs(part(mid, 300, kIn + kRate, s) + 17) < 0.2, "the voice itself is as loud as it was (%.1f dB)", part(mid, 300, kIn + kRate, s));
    double down = 0;
    for (size_t at = kIn; at < static_cast<size_t>(kOutOf); at += 480) if (part(mid, 2000, at, 960) < -25) { down = double(at - kIn + 480) / 48; break; }
    check(down > 5 && down < 90, "all the way down after %.0f ms", down);

    const Two bare = load(kBeat), none = mix(song(Voice::No)), muted = mix(song(Voice::Yes, true));
    double off = 0, offMuted = 0;
    for (size_t i = 0; i < static_cast<size_t>(kIn); ++i) off = std::max(off, double(std::fabs(none.l[i] - bare.l[i])));
    for (size_t i = 0; i < static_cast<size_t>(kSong); ++i) offMuted = std::max(offMuted, double(std::fabs(muted.l[i] - bare.l[i])));
    check(off == 0 && offMuted == 0, "with nobody there, or a muted voice, the beat passes to the bit (%.1e, %.1e)", off, offMuted);
    check(std::fabs(part(none.l, 2000, kIn + kRate, s) + 20) < 0.05, "a track that is no voice moves nothing");

    // The beat's own stem, as the mix has it.
    const Two stem = mix(song(Voice::Heard));
    double far = 0;
    for (size_t i = 0; i < static_cast<size_t>(kSong); ++i) {
        const double t = double(i) - kIn, sung = i >= static_cast<size_t>(kIn) && i < static_cast<size_t>(kOutOf) ? 0.1414 * std::sin(2 * M_PI * 300 * t / kRate) : 0;
        far = std::max(far, std::fabs(stem.l[i] + sung - on.l[i]));
    }
    check(far < 1e-5, "beat stem and voice add up to the mix (%.1e)", far);
}

size_t soFar() { std::lock_guard<std::mutex> l(oboe::FakeAir::lock); return oboe::FakeAir::played.size(); }
bool waitFor(const std::function<bool()>& f) { for (int i = 0; i < 9000; ++i) { if (f()) return true; std::this_thread::sleep_for(std::chrono::milliseconds(1)); } return false; }

void played() {
    AudioEngine& E = AudioEngine::instance();
    const int64_t gen = 31;
    E.openSong(gen);
    for (int id : {1, 2}) E.setTrackParams(gen, id, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    E.setTrackVoice(gen, 2, true);
    E.syncTrackClips(gen, 1, {clip(kBeat, kSong)});
    E.syncTrackClips(gen, 2, {clip(kVoice, kOutOf - kIn, kIn)});
    E.setTrackChain(gen, 1, EffectHost::instance().buildChain({"builtin:paw_make_room"}, {kSetting}, {}, {}, kRate, 8192));
    check(E.openStreams(1, 1, kRate, true).empty(), "streams open");
    auto dip = [&] {
        E.transportStopAll();
        E.seek(0);
        std::this_thread::sleep_for(std::chrono::milliseconds(80));
        const size_t mark = soFar();
        E.transportPlayPause();
        waitFor([&] { return E.playhead() >= kIn + kRate + 20000; });
        const float says = E.chainReadout(1, 0, 0);
        E.transportStopAll();
        std::lock_guard<std::mutex> l(oboe::FakeAir::lock);
        const V heard(oboe::FakeAir::played.begin() + static_cast<std::ptrdiff_t>(mark), oboe::FakeAir::played.end());
        return std::pair<double, float>(part(heard, 2000, kRate, 9600) - part(heard, 2000, kIn + kRate, 9600), says);
    };
    const auto on = dip();
    check(std::fabs(on.first - 6) < 0.4 && std::fabs(on.second - 6) < 0.2, "played, it steps back as far: %.1f dB, and says %.1f", on.first, on.second);
    E.setTrackParams(gen, 2, 1, 0, true, false, false, AudioEngine::kInputNone, false);
    const auto off = dip();
    check(std::fabs(off.first) < 0.05 && off.second == 0, "not for a muted voice (%.2f dB)", off.first);
    E.closeStreams();
    E.shutdown();
}
}  // namespace

int main() {
    gVerbose = true;
    EffectHost::instance().scan("");
    setUp();
    exported();
    played();
    for (const char* f : {kBeat, kVoice, kOut}) std::remove(f);
    printf("%d room checks, %d failed\n", gChecks, gFailures);
    return gFailures ? 1 : 0;
}
