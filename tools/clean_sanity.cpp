// Clicks and fuzz. The real AudioEngine plays a held note on the simulated
// device while things are done to it that a singer does all day: play, stop,
// jump, loop, cut a clip, change the effects, switch hearing yourself on. A
// held note is the hardest case: it is in full swing wherever it is cut.
//
// How hard a cut is, is read as the largest bend between three samples in a
// row. For the note itself that is 0.0004; a cut in the middle of it is 0.1 to
// 1, and is heard as a click from about 0.02.
#include "AudioEngine.h"
#include "EffectHost.h"
#include "Mixdown.h"

#include <cmath>
#include <cstdio>
#include <functional>
#include <string>
#include <thread>
#include <vector>

namespace {
int checks = 0, failures = 0;
void check(bool ok, const std::string& what) {
    ++checks;
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", what.c_str());
}
AudioEngine& E = AudioEngine::instance();
int64_t st(int i) { int64_t s[AudioEngine::kStateSlots]; E.stateSnapshot(s); return s[i]; }
bool waitFor(const std::function<bool()>& f, int ms = 4000) {
    for (int i = 0; i < ms; ++i) { if (f()) return true; std::this_thread::sleep_for(std::chrono::milliseconds(1)); }
    return false;
}
using Air = oboe::FakeAir;
constexpr double kHz = 200.0, kTau = 6.283185307179586;
constexpr int64_t kLong = 48000 * 20;
constexpr float kSmooth = 0.02f;  // a bend nobody hears as a click

void write(const std::string& path, float level, int64_t frames = kLong) {
    std::vector<int16_t> s(frames);
    for (int64_t i = 0; i < frames; ++i)
        s[i] = static_cast<int16_t>(std::lround(32767.0 * level * std::sin(kTau * kHz * i / 48000.0)));
    WavWriter w;
    w.open(path, 48000, WavWriter::Format::I16, 1);
    w.writeSamples(reinterpret_cast<const uint8_t*>(s.data()), s.size() * 2);
    w.finalize();
}
float bend(const std::vector<float>& v, size_t* where = nullptr) {
    float most = 0;
    for (size_t i = 2; i < v.size(); ++i) {
        const float b = std::fabs(v[i] - 2 * v[i - 1] + v[i - 2]);
        if (b > most) { most = b; if (where) *where = i; }
    }
    return most;
}
float peak(const std::vector<float>& v) {
    float p = 0;
    for (float x : v) p = std::max(p, std::fabs(x));
    return p;
}
std::vector<float> heard() { std::lock_guard<std::mutex> l(Air::lock); return Air::played; }
void settle(int frames = 9600) {
    const int64_t from = Air::outFrames;
    waitFor([&] { return Air::outFrames - from >= frames || Air::outFrames < from; });
}
// What the speaker did from just before [act] until a fifth of a second later.
std::vector<float> during(const std::function<void()>& act, int frames = 14400) {
    settle(960);
    size_t from;
    { std::lock_guard<std::mutex> l(Air::lock); from = Air::played.size(); }
    settle(1440);
    act();
    settle(frames);
    const auto all = heard();
    return {all.begin() + static_cast<std::ptrdiff_t>(from), all.end()};
}
std::string num(double x) { char b[32]; std::snprintf(b, sizeof b, "%.4f", x); return b; }
void smooth(const std::string& what, const std::vector<float>& v, float most = kSmooth) {
    const float b = bend(v);
    check(b < most, what + " (" + num(b) + ")");
}
// How much of [v] is not the note: everything but 200 Hz, against the note, in dB.
double dirt(const std::vector<float>& v, size_t from, size_t n) {
    double s = 0, c = 0, all = 0;
    for (size_t i = 0; i < n; ++i) {
        const double t = kTau * kHz * static_cast<double>(i) / 48000.0, x = v[from + i];
        s += x * std::sin(t); c += x * std::cos(t); all += x * x;
    }
    const double tone = 2.0 * (s * s + c * c) / static_cast<double>(n);
    return 10 * std::log10(std::max(1e-12, all - tone) / tone);
}
ClipRef clip(const std::string& path, int64_t src, int64_t len, int64_t at, float gain = 1) {
    ClipRef c; c.path = path; c.srcStart = src; c.length = len; c.timelineStart = at; c.gain = gain;
    return c;
}
EffectChain* chain(const std::vector<std::string>& ids) {
    return EffectHost::instance().buildChain(ids, {}, {}, {}, 48000, 8192);
}
}  // namespace

int main() {
    const std::string note = "/tmp/va_clean_note.wav";
    write(note, 0.5f);
    EffectHost::instance().scan("");
    Air::level = 0;
    const int64_t gen = 9;
    E.openSong(gen);
    E.setTrackParams(gen, 1, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    E.syncTrackClips(gen, 1, {clip(note, 0, kLong, 0)});
    check(E.openStreams(1, 1, 48000, true).empty(), "streams open");
    settle();
    auto roll = [&](int64_t from) {
        E.transportStopAll();
        E.seek(from);
        E.transportPlayPause();
        waitFor([&] { return E.playhead() > from + 4800; });
    };

    // 60 frames into a turn of 240: the top of the note.
    std::puts("      --- the transport");
    E.seek(48060); settle();
    smooth("play starts in the middle of a note without a click", during([] { E.transportPlayPause(); }));
    smooth("the note itself", during([] {}));
    smooth("stop", during([] { E.transportStopAll(); }));
    roll(24060);
    smooth("a jump while it plays", during([] { E.seek(96130); }, 24000));
    smooth("stop and play again at once", during([] { E.transportStopAll(); E.transportPlayPause(); }, 24000));

    std::puts("      --- around a loop");
    E.transportStopAll();
    E.setLoop(gen, true, 48000, 48000 + 12060);  // the end meets the start a quarter turn off
    E.seek(48000);
    E.transportPlayPause();
    waitFor([] { return E.playhead() > 52000; });
    smooth("four times around", during([] {}, 4 * 12060));
    E.transportStopAll();
    E.setLoop(gen, false, 0, 0);

    std::puts("      --- the edges of clips");
    auto edges = [&](const char* what, std::vector<ClipRef> clips) {
        joinRuns(clips);
        E.transportStopAll();
        E.syncTrackClips(gen, 1, clips);
        E.seek(0);
        smooth(what, during([] { E.transportPlayPause(); }, 48000));
    };
    edges("a clip cut out of the middle of a note", {clip(note, 5060, 12000, 9000)});
    edges("two pieces side by side that never belonged together", {clip(note, 5060, 12000, 9000), clip(note, 30190, 12000, 21000)});
    edges("a take over another", {clip(note, 0, 40000, 0), clip(note, 30190, 12000, 9000)});

    std::puts("      --- changes while it plays");
    E.transportStopAll();
    E.syncTrackClips(gen, 1, {clip(note, 0, kLong, 0)});
    roll(24000);
    smooth("a clip is turned down", during([&] { E.syncTrackClips(gen, 1, {clip(note, 0, kLong, 0, 0.5f)}); }, 24000));
    E.syncTrackClips(gen, 1, {clip(note, 0, kLong, 0)});
    settle();
    const std::vector<std::pair<const char*, std::vector<std::string>>> racks = {
        {"an effect goes in", {"builtin:paw_eq3"}},
        {"another rack", {"builtin:paw_comp", "builtin:paw_reverb"}},
        {"tuning goes in", {"builtin:paw_tune", "builtin:paw_comp"}},
        {"the rack comes out", {}}};
    for (const auto& [what, ids] : racks) {
        auto* next = chain(ids);
        check(next->unitCount() == ids.size(), std::string(what) + ": its effects are there");
        smooth(what, during([&] { E.setTrackChain(gen, 1, next); }, 24000));
    }
    smooth("the song gets a rack of its own", during([&] { E.setTrackChain(gen, -1, chain({"builtin:paw_eq3", "builtin:paw_limiter"})); }, 24000));
    smooth("and loses it", during([&] { E.setTrackChain(gen, -1, chain({})); }, 24000));
    smooth("the track is muted", during([&] { E.setTrackParams(gen, 1, 1, 0, true, false, false, AudioEngine::kInputNone, false); }));
    smooth("and heard again", during([&] { E.setTrackParams(gen, 1, 1, 0, false, false, false, AudioEngine::kInputNone, false); }));
    smooth("the track is deleted", during([&] { E.removeTrack(gen, 1); }, 24000));

    std::puts("      --- a microphone is plugged in");
    E.setTrackParams(gen, 1, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    E.syncTrackClips(gen, 1, {clip(note, 0, kLong, 0)});
    roll(24060);
    smooth("while a note plays", during([] { E.openStreams(2, 2, 48000, false); }, 24000));
    roll(24060);
    smooth("and pulled out again", during([] { E.openStreams(1, 1, 48000, true); }, 24000));
    roll(24060);
    smooth("the song is closed while it plays", during([] { E.closeStreams(); E.openStreams(1, 1, 48000, true); }));
    E.transportStopAll();
    // The first moment of a microphone: the plug's own thump, and a converter
    // that has to find its middle.
    Air::level = 0;
    E.setTrackParams(gen, 2, 1, 0, false, false, true, AudioEngine::kInputCh1, true);
    Air::thump = 0.9f;
    auto plug = during([] { E.openStreams(2, 2, 48000, false); }, 24000);
    check(peak(plug) < 0.02f, "its thump isn't heard by who hears themselves (" + num(peak(plug)) + ")");
    check(E.toggleRecordSession(gen, "/tmp", "va_clean_take", 0) == AudioEngine::kRecToggleStarted, "a take starts");
    settle(48000);
    E.transportStopAll();
    waitFor([] { return st(AudioEngine::kStRecResultReady) != 0; });
    (void)E.recordResultLongs();
    E.openStreams(2, 2, 48000, false);
    E.toggleRecordSession(gen, "/tmp", "va_clean_take", 0);  // at once
    settle(48000);
    E.transportStopAll();
    waitFor([] { return st(AudioEngine::kStRecResultReady) != 0; });
    const auto got = E.recordResultLongs();
    {
        WavReader r; std::string e;
        const bool there = got[3] == 1 && r.open(E.recordResultPaths()[0], e);
        std::vector<float> t(there ? r.frames() : 0);
        if (there) r.readFrames(0, r.frames(), t.data(), 1);
        check(there && t.size() > 24000 && peak(t) < 0.02f, "nor is it in a take that is started at once (" + num(peak(t)) + ")");
        check(there && got[0] == E.playhead() - static_cast<int64_t>(t.size()), "which begins with the song (" + std::to_string(got[0]) + ")");
    }
    std::remove("/tmp/va_clean_take_t2.wav");
    Air::thump = 0;

    // How long the phone may be late before it is heard, and what it learns.
    std::puts("      --- room for a busy phone");
    auto buffer = [] { return st(AudioEngine::kStOutputBuffer); };
    E.setTrackParams(gen, 2, 1, 0, false, false, true, AudioEngine::kInputCh1, false);
    settle(19200);
    check(buffer() == 768 && st(AudioEngine::kStOutputExtra) == 384, "16 ms while nobody hears themselves (" + std::to_string(buffer()) + ")");
    E.setTrackParams(gen, 2, 1, 0, false, false, true, AudioEngine::kInputCh1, true);
    settle(19200);
    check(buffer() == 384 && st(AudioEngine::kStOutputExtra) == 0, "short while somebody does (" + std::to_string(buffer()) + ")");
    Air::xruns = Air::xruns + 1;
    settle(19200);
    check(buffer() == 576, "a burst more after a dropout (" + std::to_string(buffer()) + ")");
    E.openStreams(2, 2, 48000, false); settle(19200);
    check(buffer() == 576, "still there when the same device is opened again");
    E.openStreams(1, 1, 48000, true); settle(19200);
    check(buffer() == 384, "and not held against another");

    std::puts("      --- hearing yourself");
    E.transportStopAll();
    Air::voice = 0.4f;
    E.setTrackParams(gen, 2, 1, 0, false, false, true, AudioEngine::kInputCh1, false);
    settle();
    auto monitor = [&](bool on) { E.setTrackParams(gen, 2, 1, 0, false, false, true, AudioEngine::kInputCh1, on); };
    smooth("switched on in the middle of a note", during([&] { monitor(true); }));
    smooth("switched off", during([&] { monitor(false); }));
    monitor(true); settle();
    smooth("the boost is turned up", during([&] { E.setInputGain(2.0f); }));

    // The phone's microphone is quiet, so a take is made 16 dB louder. Somebody
    // who raps right into it is then far over what a speaker or a file can hold.
    std::puts("      --- too loud");
    E.setInputGain(6.31f); settle();
    auto v = during([] {}, 48000);
    check(peak(v) <= 1.0f, "a loud voice in the headphones stays under full scale (" + num(peak(v)) + ")");
    for (float& x : v) x = std::max(-1.0f, std::min(1.0f, x));  // what the hardware does
    double d = -200;
    {
        // The fake singer is 440 Hz: its own measure, over whole turns.
        double s = 0, c = 0, all = 0; const size_t n = 24000, from = v.size() - n;
        for (size_t i = 0; i < n; ++i) { const double t = kTau * 440 * i / 48000.0, x = v[from + i]; s += x * std::sin(t); c += x * std::cos(t); all += x * x; }
        const double tone = 2 * (s * s + c * c) / n;
        d = 10 * std::log10(std::max(1e-12, all - tone) / tone);
    }
    check(d < -40, "and is not fuzzy (" + num(d) + " dB of what isn't the voice)");
    monitor(false); Air::voice = 0; E.setInputGain(1);

    E.setTrackParams(gen, 1, 1, 0, false, false, false, AudioEngine::kInputNone, false);
    E.syncTrackClips(gen, 1, {clip(note, 0, kLong, 0, 6.31f)});
    roll(0);
    v = during([] {}, 48000);
    check(peak(v) <= 1.0f, "a loud take played back (" + num(peak(v)) + ")");
    for (float& x : v) x = std::max(-1.0f, std::min(1.0f, x));
    d = dirt(v, v.size() - 24000, 24000);
    check(d < -40, "is not fuzzy (" + num(d) + " dB)");
    E.transportStopAll();

    for (const auto format : {WavWriter::Format::I16, WavWriter::Format::I24Packed}) {
        MixdownTrack t, master;
        t.id = 1; master.id = -1;
        t.clips = {clip(note, 0, 96000, 0, 6.31f)};
        MixdownOptions o; o.format = format;
        check(renderMixdown({t}, master, {}, {}, 48000, "/tmp/va_clean_mix.wav", o).empty(), "it is exported");
        WavReader r; std::string e;
        r.open("/tmp/va_clean_mix.wav", e);
        std::vector<float> m(r.frames());
        r.readFrames(0, r.frames(), m.data(), 1);
        d = dirt(m, 24000, 24000);
        check(d < -40, "and the file is not fuzzy (" + num(d) + " dB)");
    }
    std::remove("/tmp/va_clean_mix.wav");
    std::remove(note.c_str());
    E.shutdown();
    std::printf("%d clean sound checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
