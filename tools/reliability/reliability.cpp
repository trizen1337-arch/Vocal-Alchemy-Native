// Long and unkind recording sessions with the real engine on the bench
// (fakes/oboe/Oboe.h). It only uses what the engine offers the app, so the same
// file checks any branch. One scenario to a process: the engine is one per process.
//
//   reliability <scenario> [name=value ...]
//
// Each result is one line:  RESULT <PASS|FAIL|KNOWN|FIXED|INFO> <scenario> | <what> | <numbers>
// KNOWN is a defect that is already on the list (docs/smart-input/HANDOFF.md) and
// doesn't fail the run; once it is mended the same line says FIXED.
#include "AudioEngine.h"

#include <dirent.h>
#include <malloc.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cctype>
#include <cinttypes>
#include <cstdarg>
#include <cstdio>
#include <map>
#include <string>

using namespace std::chrono_literals;
using oboe::AudioFormat;
using oboe::Bench;

// The disk, as slow as a scenario wants it (the linker sends the app's fwrite here).
static std::atomic<int64_t> gDiskHangsMs{0};
extern "C" size_t __real_fwrite(const void*, size_t, size_t, FILE*);
extern "C" size_t __wrap_fwrite(const void* p, size_t s, size_t n, FILE* f) {
    if (const int64_t ms = gDiskHangsMs.exchange(0); ms > 0) std::this_thread::sleep_for(std::chrono::milliseconds(ms));
    return __real_fwrite(p, s, n, f);
}

namespace {
AudioEngine& E = AudioEngine::instance();
constexpr int64_t kGen = 21;
std::string gScenario, gDir = "/tmp";
std::map<std::string, double> gArgs;
int gFailed = 0;
double arg(const char* name, double otherwise) { const auto it = gArgs.find(name); return it == gArgs.end() ? otherwise : it->second; }

std::string text(const char* f, ...) {
    char b[600]; va_list a; va_start(a, f); vsnprintf(b, sizeof b, f, a); va_end(a); return b;
}
void result(const char* kind, const std::string& what, const std::string& numbers = "") {
    if (!std::strcmp(kind, "FAIL")) ++gFailed;
    std::printf("RESULT %s %s | %s | %s\n", kind, gScenario.c_str(), what.c_str(), numbers.c_str());
    std::fflush(stdout);
}
bool check(bool ok, const std::string& what, const std::string& numbers = "") { result(ok ? "PASS" : "FAIL", what, numbers); return ok; }
void defect(bool there, const char* id, const std::string& what, const std::string& numbers) { result(there ? "KNOWN" : "FIXED", std::string(id) + ": " + what, numbers); }

template <class F> bool waitFor(F f, double seconds = 20) {
    const auto until = std::chrono::steady_clock::now() + std::chrono::duration<double>(seconds);
    while (!f()) { if (std::chrono::steady_clock::now() > until) return false; std::this_thread::sleep_for(1ms); }
    return true;
}
int64_t st(int key) { int64_t s[AudioEngine::kStateSlots]; E.stateSnapshot(s); return s[key]; }
int64_t field(const std::string& report, const char* key) {  // -1: null; -2: not there
    const auto label = std::string("\"") + key + "\":";
    const auto at = report.find(label);
    if (at == std::string::npos) return -2;
    if (report[at + label.size()] != '-' && !std::isdigit(static_cast<unsigned char>(report[at + label.size()]))) return -1;
    return std::stoll(report.substr(at + label.size()));
}
std::string open(bool builtin = false) { return E.openStreams(1, 1, Bench::rate, builtin); }
void track(int id, bool armed, int mode, bool hear = false) { E.setTrackParams(kGen, id, 1, 0, false, false, armed, mode, hear); }

// ---- takes ------------------------------------------------------------------
struct Take { bool came = false, ok = false; int64_t start = -1, dropped = 0, frames = 0; std::string path; };
Take collect(double seconds = 30) {
    Take t;
    if (!waitFor([] { return st(AudioEngine::kStRecResultReady) != 0; }, seconds)) return t;
    const auto l = E.recordResultLongs();
    const auto p = E.recordResultPaths();
    t.came = true;
    if (l.size() < 6 || l[3] < 1 || p.empty()) return t;
    t.start = l[0]; t.dropped = l[1]; t.ok = l[2] == 1; t.frames = l[5]; t.path = p[0];
    return t;
}
struct Proof {
    bool readable = false, headerRight = false;
    int64_t frames = 0, breaks = 0, missing = 0, firstBreakAt = -1, first = 0;
    int channels = 0, bytes = 0;
    bool secondRight = true;
    bool whole() const { return readable && headerRight && frames > 0 && !breaks && secondRight; }
    std::string say() const { return text("%" PRId64 " frames, %d ch, %d bytes a sample, breaks %" PRId64 " (first at %" PRId64 "), missing %" PRId64, frames, channels, bytes, breaks, firstBreakAt, missing); }
};
uint32_t u32(const uint8_t* p) { return p[0] | p[1] << 8 | p[2] << 16 | static_cast<uint32_t>(p[3]) << 24; }
// Reads the file itself, not through the app: every sample has to be the number
// after the one before it, bit for bit as the microphone gave it.
Proof prove(const std::string& path, AudioFormat f) {
    Proof r;
    FILE* file = std::fopen(path.c_str(), "rb");
    if (!file) return r;
    struct stat info{}; fstat(fileno(file), &info);
    uint8_t h[12], c[8];
    int64_t data = -1, size = 0;
    if (std::fread(h, 1, 12, file) == 12 && !std::memcmp(h, "RIFF", 4)) {
        while (std::fread(c, 1, 8, file) == 8) {
            const uint32_t n = u32(c + 4);
            if (!std::memcmp(c, "fmt ", 4)) {
                std::vector<uint8_t> b(n);
                if (std::fread(b.data(), 1, n, file) != n) break;
                r.channels = b[2]; r.bytes = b[14] / 8;
                r.headerRight = u32(b.data() + 4) == static_cast<uint32_t>(Bench::rate) && r.bytes == oboe::bytesOf(f);
            } else if (!std::memcmp(c, "data", 4)) { data = std::ftell(file); size = n; break; }
            else std::fseek(file, n + (n & 1), SEEK_CUR);
        }
    }
    if (data < 0 || !r.channels || !r.bytes) { std::fclose(file); return r; }
    r.readable = true;
    r.headerRight = r.headerRight && data + size <= info.st_size && info.st_size - (data + size) < 4096 && u32(h + 4) + 8 >= data + size;
    const int stride = r.channels * r.bytes;
    r.frames = size / stride;
    // Numbers wrap where a sample has no more bits.
    const int64_t wrap = f == AudioFormat::I16 ? 1LL << 16 : f == AudioFormat::I32 ? 1LL << 32 : 1LL << 24;
    const auto value = [&](const uint8_t* p) -> int64_t {
        if (f == AudioFormat::I16) return p[0] | p[1] << 8;
        if (f == AudioFormat::I24) return p[0] | p[1] << 8 | p[2] << 16;
        if (f == AudioFormat::I32) return u32(p);
        float v; std::memcpy(&v, p, 4);
        return static_cast<int64_t>((static_cast<double>(v) + 1.0) * 8388608.0);
    };
    std::vector<uint8_t> b(static_cast<size_t>(stride) * 65536);
    int64_t before = -1, at = 0;
    while (const size_t n = std::fread(b.data(), stride, 65536, file)) {
        for (size_t i = 0; i < n && at < r.frames; ++i, ++at) {
            const uint8_t* p = b.data() + i * stride;
            const int64_t v = value(p);
            if (before < 0) r.first = v;
            else if (const int64_t step = ((v - before) % wrap + wrap) % wrap; step != 1) {
                if (!r.breaks++) r.firstBreakAt = at;
                r.missing += step - 1;
            }
            before = v;
            if (r.channels == 2) {
                if (Bench::secondSilent) for (int k = 0; k < r.bytes; ++k) r.secondRight &= p[r.bytes + k] == 0;
            }
        }
        if (at >= r.frames) break;
    }
    std::fclose(file);
    return r;
}
void drop(const Take& t) { if (!t.path.empty()) { std::remove(t.path.c_str()); std::remove((t.path + ".rec").c_str()); } }

// ---- this process -------------------------------------------------------------
double megabytes() { long total = 0, held = 0; if (FILE* f = std::fopen("/proc/self/statm", "r")) { (void)!std::fscanf(f, "%ld %ld", &total, &held); std::fclose(f); } return held * sysconf(_SC_PAGESIZE) / 1048576.0; }
double heapMegabytes() { return mallinfo2().uordblks / 1048576.0 + mallinfo2().hblkhd / 1048576.0; }
int entries(const char* dir) { int n = 0; if (DIR* d = opendir(dir)) { while (readdir(d)) ++n; closedir(d); } return n - 2; }
int files() { return entries("/proc/self/fd"); }
int threads() { return entries("/proc/self/task"); }
double microsecondsAt(double share) {
    int64_t all = 0, sum = 0;
    for (auto& t : Bench::took) all += t;
    for (int i = 0; i < 24; ++i) if ((sum += Bench::took[i]) >= share * all) return static_cast<double>(1 << i);
    return 0;
}

// ---- the song -----------------------------------------------------------------
std::string gBeat;
void addBeat(double seconds) {
    gBeat = gDir + "/rel_beat_" + std::to_string(getpid()) + ".wav";
    WavWriter w;
    w.open(gBeat, 48000, WavWriter::Format::I16, 2);
    std::vector<int16_t> bar(96000 * 2);
    for (int i = 0; i < 96000; ++i) bar[2 * i] = bar[2 * i + 1] = static_cast<int16_t>(9000 * std::sin(i * 0.0144) * (1 - (i % 24000) / 24000.0));
    for (double s = 0; s < seconds + 4; s += 2) w.writeSamples(reinterpret_cast<const uint8_t*>(bar.data()), bar.size() * 2);
    w.finalize();
    ClipRef c; c.path = gBeat; c.length = w.framesWritten();
    track(1, false, AudioEngine::kInputNone);
    E.syncTrackClips(kGen, 1, {c});
}
void song() { E.openSong(kGen); track(2, true, AudioEngine::kInputCh1); }

// ================================================================ scenarios ====
// One long take, watched all the way.
void longTake() {
    const double minutes = arg("minutes", 5);
    const bool beat = arg("beat", 0) != 0, hear = arg("hear", 0) != 0, report = arg("report", 1) != 0;
    const int rate = Bench::rate;
    const int64_t want = static_cast<int64_t>(minutes * 60 * rate);
    Bench::speed = arg("speed", 1);
    Bench::driftPpm = static_cast<int>(arg("drift", 0));
    Bench::jitterFrames = static_cast<int>(arg("jitter", 48));
    song();
    if (beat) addBeat(minutes * 60);
    if (!check(open().empty(), "the route opens")) return;
    track(2, true, static_cast<int>(arg("mode", AudioEngine::kInputCh1)), hear);
    E.setAudioDiagnostics(report);
    std::this_thread::sleep_for(300ms);
    Bench::forgetTimes();
    Bench::loudestOut = 0;
    if (!check(E.toggleRecordSession(kGen, gDir, "rel_" + std::to_string(getpid()), 0, want) == AudioEngine::kRecToggleStarted, "the take starts")) return;
    struct Look { double part, mb, heap; };
    std::vector<Look> looks;
    int64_t recA = 0, outA = 0, recB = 0, outB = 0;
    int leastBuffer = 1 << 30, mostBuffer = 0, leastFill = 1 << 30, mostFill = 0, mostCushion = 0;
    const auto began = std::chrono::steady_clock::now();
    const double limit = minutes * 60 / Bench::speed * 3 + 60;
    const bool ended = waitFor([&] {
        int64_t s[AudioEngine::kStateSlots];
        E.stateSnapshot(s);  // as the app does, many times a second
        if (report && looks.size() % 8 == 0) (void)E.audioDiagnostics();
        const double part = static_cast<double>(s[AudioEngine::kStRecFrames]) / want;
        if (part > 0.02 && looks.size() < part * 100) looks.push_back({part, megabytes(), heapMegabytes()});
        if (part > 0.02 && part < 1) {
            recB = s[AudioEngine::kStRecFrames]; outB = Bench::outFrames;
            if (!recA) { recA = recB; outA = outB; }
            leastBuffer = std::min<int>(leastBuffer, s[AudioEngine::kStOutputBuffer]); mostBuffer = std::max<int>(mostBuffer, s[AudioEngine::kStOutputBuffer]);
            leastFill = std::min<int>(leastFill, s[AudioEngine::kStMonitorFill]); mostFill = std::max<int>(mostFill, s[AudioEngine::kStMonitorFill]);
            mostCushion = std::max<int>(mostCushion, s[AudioEngine::kStMonitorCushion]);
        }
        std::this_thread::sleep_for(5ms);
        return s[AudioEngine::kStRecResultReady] != 0;
    }, limit);
    const double took = std::chrono::duration<double>(std::chrono::steady_clock::now() - began).count();
    if (!check(ended, "the take ends by itself at its length", text("%.0f s of this machine's time, %.1f times as fast as life", took, minutes * 60 / took))) return;
    const auto stats = E.audioDiagnostics();
    const int64_t dry = field(stats, "playbackRingStarvationsOnStream"), under = st(AudioEngine::kStMonitorUnderruns), skips = st(AudioEngine::kStMonitorSkips);
    const Take t = collect();
    const Proof p = prove(t.path, Bench::inFormat);
    check(t.ok && t.dropped == 0 && t.frames == want, "every frame is accounted for", text("%" PRId64 " of %" PRId64 ", dropped %" PRId64, t.frames, want, t.dropped));
    check(p.whole() && p.frames == want, "the file is the raw input, sample for sample", p.say());
    check(Bench::inLost == 0, "the input queue never ran over", text("%" PRId64 " frames", Bench::inLost.load()));
    if (beat) { check(dry == 0, "the beat never ran dry", text("%" PRId64 " times", dry)); if (!hear) check(Bench::loudestOut > 0.1, "and was heard", text("loudest %.2f", Bench::loudestOut.load())); }
    if (hear) check(under + skips <= std::max(2.0, minutes * 60 * std::abs(arg("drift", 0)) / 500), "hearing yourself holds", text("%" PRId64 " dips, %" PRId64 " frames skipped, fill %d..%d, cushion up to %d frames", under, skips, leastFill, mostFill, mostCushion));
    check(leastBuffer == mostBuffer, "the speaker buffer stays as it is", text("%d..%d frames", leastBuffer, mostBuffer));
#if defined(__SANITIZE_ADDRESS__) || defined(__SANITIZE_THREAD__)
    looks.clear();  // a sanitizer keeps what was freed, so growth says nothing there
#endif
    if (looks.size() > 20) {
        const size_t tenth = looks.size() / 10;
        double early = 0, late = 0, heapEarly = 0, heapLate = 0;
        for (size_t i = 0; i < tenth; ++i) { early += looks[tenth + i].mb; late += looks[looks.size() - 1 - i].mb; heapEarly += looks[tenth + i].heap; heapLate += looks[looks.size() - 1 - i].heap; }
        early /= tenth; late /= tenth; heapEarly /= tenth; heapLate /= tenth;
        check(late - early < 2.0 && heapLate - heapEarly < 0.25, "memory doesn't grow with the take", text("%.1f to %.1f MB in all, %.2f to %.2f MB asked for", early, late, heapEarly, heapLate));
    }
    const double budget = 1e6 * Bench::burst / rate;
    const double longest = Bench::longestNs / 1000.0;
    check(microsecondsAt(.999) < budget / 2, "the callback has time to spare", text("%" PRId64 " callbacks; half under %.0f us, 99.9%% under %.0f us, longest %.0f us of %.0f us", Bench::callbacks.load(), microsecondsAt(.5), microsecondsAt(.999), longest, budget));
    if (arg("drift", 0) != 0) result("INFO", "a microphone on its own clock moves against the beat", text("%+.1f ms after %.0f min at %.0f ppm", 1000.0 * (static_cast<double>(recB - recA) - static_cast<double>(outB - outA)) / rate, minutes, arg("drift", 0)));
    drop(t);
}

// Every shape of input the engine takes, and every way a track can record it.
void layouts() {
    int tried = 0, right = 0;
    std::string wrong;
    Bench::speed = 8;
    Bench::jitterFrames = 20;
    E.openSong(kGen);
    for (int rate : {44100, 48000}) for (AudioFormat f : {AudioFormat::I16, AudioFormat::I24, AudioFormat::I32, AudioFormat::Float})
        for (int have : {1, 2}) for (int mode : {AudioEngine::kInputCh1, AudioEngine::kInputCh2, AudioEngine::kInputStereo}) for (int burst : {96, 192, 441}) {
            Bench::rate = rate; Bench::inFormat = f; Bench::inChannels = have; Bench::burst = burst; Bench::secondSilent = false;
            track(2, true, mode);
            ++tried;
            const std::string name = text("%d Hz %s %d ch mode %d burst %d", rate, AudioRouteReport::name(f), have, mode, burst);
            if (!open().empty() || E.toggleRecordSession(kGen, gDir, "rel_l" + std::to_string(getpid()), 0, rate * 3) != AudioEngine::kRecToggleStarted) { wrong += name + " didn't start; "; continue; }
            const Take t = collect();
            // Channel 2 numbers with the higher bits: over three seconds of the wider formats it stands still.
            const bool second = mode == AudioEngine::kInputCh2 && have == 2;
            bool ok = t.ok && !t.dropped && t.frames == rate * 3;
            if (!second) { const Proof p = prove(t.path, f); ok = ok && p.whole() && p.channels == (mode == AudioEngine::kInputStereo && have == 2 ? 2 : 1); if (!ok) wrong += name + ": " + p.say() + "; "; }
            else {
                WavReader r; std::string e; std::vector<float> v(rate * 3);
                ok = ok && r.open(t.path, e) && r.channels() == 1 && r.readFrames(0, rate * 3, v.data(), 1) == rate * 3;
                int64_t changes = 0; for (size_t i = 1; ok && i < v.size(); ++i) changes += v[i] != v[i - 1];
                ok = ok && changes <= (f == AudioFormat::I16 ? 3 : 1);
                if (!ok) wrong += name + text(": channel 2 changes %" PRId64 " times; ", changes);
            }
            right += ok;
            drop(t);
        }
    check(right == tried, "each keeps its channel, format, length and every sample", text("%d of %d", right, tried) + (wrong.empty() ? "" : " " + wrong.substr(0, 300)));

    // The Samson as Android shows it: two channels, nothing on the second.
    Bench::rate = 48000; Bench::burst = 96; Bench::inFormat = AudioFormat::Float; Bench::inChannels = 2; Bench::secondSilent = true;
    for (int mode : {AudioEngine::kInputCh1, AudioEngine::kInputStereo, AudioEngine::kInputCh2}) {
        track(2, true, mode); open();
        E.toggleRecordSession(kGen, gDir, "rel_u" + std::to_string(getpid()), 0, 48000);
        const Take t = collect();
        if (mode != AudioEngine::kInputCh2) { const Proof p = prove(t.path, AudioFormat::Float); check(p.whole() && t.frames == 48000, mode == AudioEngine::kInputCh1 ? "one channel of two in use: channel 1 is whole" : "as a stereo take: left is whole, right exactly silent", p.say()); }
        else {
            WavReader r; std::string e; std::vector<float> v(48000); r.open(t.path, e); r.readFrames(0, 48000, v.data(), 1);
            check(std::all_of(v.begin(), v.end(), [](float x) { return x == 0; }), "a track set to the unused channel records exact silence");
        }
        drop(t);
    }
    // A microphone that only opens as mono.
    Bench::rejectStereo = true; track(2, true, AudioEngine::kInputStereo);
    const std::string why = open();
    E.toggleRecordSession(kGen, gDir, "rel_m" + std::to_string(getpid()), 0, 48000);
    const Take t = collect(); const Proof p = prove(t.path, AudioFormat::Float);
    check(why.empty() && p.whole() && p.channels == 1, "a microphone that refuses stereo records in mono", p.say());
    drop(t);
}

// Unplugged and plugged in again, at any moment, over and over.
void unplug() {
    const int rounds = static_cast<int>(arg("rounds", 150));
    Bench::speed = 4;
    song(); addBeat(30);
    open();
    int good = 0, stuck = 0, cut = 0, told = 0, longer = 0;
    int64_t kept = 0;
    std::string wrong;
    uint32_t seed = static_cast<uint32_t>(arg("seed", 7));
    const auto dice = [&](uint32_t n) { seed = seed * 1103515245u + 12345u; return (seed >> 8) % n; };
    double early = 0; int filesEarly = 0, threadsEarly = 0;
    for (int i = 0; i < rounds; ++i) {
        // It comes back as another microphone every now and then.
        Bench::inChannels = dice(4) ? 2 : 1;
        Bench::inFormat = dice(3) ? AudioFormat::Float : AudioFormat::I16;
        if (const auto why = open(); !why.empty()) { wrong += "reopen: " + why + "; "; continue; }
        const AudioFormat f = Bench::inFormat;
        const bool countIn = !dice(5);
        const int way = dice(3);  // the input dies, the output dies, or the app reopens the route
        if (E.toggleRecordSession(kGen, gDir, "rel_d" + std::to_string(getpid()), countIn ? 9600 : 0) != AudioEngine::kRecToggleStarted) { wrong += "didn't start: " + E.lastRecordError() + "; "; continue; }
        std::this_thread::sleep_for(std::chrono::microseconds(dice(4) ? dice(500000) : dice(3000)));
        const int64_t shown = st(AudioEngine::kStRecFrames);
        if (way == 0) Bench::unplugged = true;
        else if (way == 1) Bench::pullOutput = true;
        else open();
        if (way < 2) { ++cut; if (waitFor([] { return st(AudioEngine::kStDeviceLost) != 0; }, 5)) ++told; }
        // The app reopens the route when it hears of the loss.
        Bench::unplugged = false;
        if (way < 2) open();
        const Take t = collect(10);
        if (!t.came) { ++stuck; wrong += text("round %d way %d: no result; ", i, way); break; }
        const Proof p = t.frames ? prove(t.path, f) : Proof{};
        const bool ok = t.frames == 0 || (t.ok && !t.dropped && p.whole() && p.frames == t.frames);
        // Never less than what the singer had already been shown.
        const bool all = t.frames >= shown;
        longer += t.frames > 0; kept += t.frames;
        good += ok && all;
        if ((!ok || !all) && wrong.size() < 400) wrong += text("round %d way %d: shown %" PRId64 ", kept %" PRId64 ", %s; ", i, way, shown, t.frames, p.say().c_str());
        drop(t);
        if (i == rounds / 5) { early = heapMegabytes(); filesEarly = files(); threadsEarly = threads(); }
    }
    check(!stuck && good == rounds, "every cut take is whole up to the cut", text("%d of %d rounds, %d takes with sound, %.0f s kept", good, rounds, longer, kept / 48000.0) + " " + wrong);
    check(told == cut, "each loss is reported to the app", text("%d of %d", told, cut));
    check(files() <= filesEarly + 1 && threads() <= threadsEarly + 1 && heapMegabytes() - early < 1, "nothing piles up", text("files %d to %d, threads %d to %d, heap %.2f to %.2f MB", filesEarly, files(), threadsEarly, threads(), early, heapMegabytes()));
    // Pulled out for good, then a different phone jack: still records.
    Bench::unplugged = true; waitFor([] { return st(AudioEngine::kStDeviceLost) != 0; }, 5);
    Bench::refuseInput = true; Bench::unplugged = false;
    const std::string none = open();
    Bench::refuseInput = false; Bench::inChannels = 2; Bench::inFormat = AudioFormat::Float;
    const std::string back = open();
    E.toggleRecordSession(kGen, gDir, "rel_e" + std::to_string(getpid()), 0, 48000);
    const Take t = collect(); const Proof p = prove(t.path, AudioFormat::Float);
    check(!none.empty() && back.empty() && p.whole(), "after a microphone that won't open, the next one records", none);
    drop(t);
    // In the middle of measuring.
    int ended = 0; const int tries = 20;
    for (int i = 0; i < tries; ++i) {
        open(); if (!E.beginInputCalibration(true).empty()) continue;
        std::this_thread::sleep_for(std::chrono::milliseconds(dice(60)));
        Bench::unplugged = true;
        ended += waitFor([] { const auto s = E.inputCalibrationStatus(); return s != "capturing" && s != "quiet ready"; }, 5);
        Bench::unplugged = false;
    }
    check(ended == tries, "calibration ends when the microphone goes", text("%d of %d", ended, tries));
}

// From a whisper to far too loud.
void levels() {
    Bench::sound = Bench::Tone; Bench::speed = 12; Bench::secondSilent = true;
    song();
    int tried = 0, raw = 0, peaks = 0, clips = 0, clipTried = 0, calibrated = 0, calTried = 0;
    std::string wrong;
    for (AudioFormat f : {AudioFormat::I16, AudioFormat::I24, AudioFormat::I32, AudioFormat::Float}) for (double db : {-80., -60., -40., -20., -12., -6., -1., 0., 3., 12.}) {
        Bench::inFormat = f; Bench::level = std::pow(10, db / 20);
        open(); E.setAudioDiagnostics(true); ++tried;
        E.toggleRecordSession(kGen, gDir, "rel_v" + std::to_string(getpid()), 0, 96000);
        waitFor([] { return st(AudioEngine::kStRecResultReady) != 0; });
        const auto d = E.audioDiagnostics();
        const Take t = collect();
        // The same sum the microphone did, wherever in the tone the take began.
        std::vector<uint8_t> file; if (FILE* in = std::fopen(t.path.c_str(), "rb")) { file.resize(1 << 22); file.resize(std::fread(file.data(), 1, file.size(), in)); std::fclose(in); }
        const int bytes = oboe::bytesOf(f);
        size_t data = 12; while (data + 8 < file.size() && std::memcmp(file.data() + data, "data", 4)) data += 8 + u32(file.data() + data + 4);
        data += 8;
        int64_t expectClipped = 0; double expectPeak = 0;
        std::vector<uint8_t> second(static_cast<size_t>(48000) * bytes);
        for (int i = 0; i < 48000; ++i) oboe::sample(second.data() + i * bytes, f, std::clamp(Bench::level * std::sin(6.283185307179586 * 997.0 * i / 48000), -1.0, 1.0));
        bool same = false;
        if (file.size() >= data + 96000u * bytes) for (int shift = 0; shift < 48000 && !same; ++shift) {
            if (std::memcmp(file.data() + data, second.data() + shift * bytes, std::min(64, 48000 - shift) * bytes)) continue;
            same = true;
            for (int i = 0; i < 96000 && same; ++i) same = !std::memcmp(file.data() + data + i * bytes, second.data() + (shift + i) % 48000 * bytes, bytes);
        }
        raw += same;
        const bool fp = f == AudioFormat::Float;
        for (int i = 0; i < 48000; ++i) { const double v = pcmSampleToFloat(second.data() + i * bytes, bytes, fp); expectPeak = std::max(expectPeak, std::abs(v)); expectClipped += v >= 32767.0 / 32768 || v <= -1.0; }
        const auto at = d.find("\"inputLevels\":[{\"samples\":"); const auto pk = d.find("\"peak\":", at);
        const double shown = std::stod(d.substr(pk + 7));
        const bool peakRight = std::abs(shown - std::min(expectPeak, 8.0)) < 2e-6 + expectPeak * 1e-4;
        peaks += peakRight;
        if (!peakRight) wrong += text("%s %.0f dB: %.6f shown, %.6f true; ", AudioRouteReport::name(f), db, shown, expectPeak);
        const int64_t counted = field(d.substr(at), "clippedSamples");
        ++clipTried;
        // Only what lies flat at the top counts here; a lone peak that just touches it may go either way.
        const bool clearly = db >= 3; const bool never = db <= -1;
        if ((never && counted == 0) || (clearly && counted > expectClipped * 2 * 0.9) || (!never && !clearly)) ++clips;
        else wrong += text("%s %+.0f dB: %" PRId64 " clipped shown, about %" PRId64 " true; ", AudioRouteReport::name(f), db, counted, expectClipped * 2);
        drop(t);
        if (db >= -60) {
            ++calTried;
            Bench::level = 0.0;
            if (E.beginInputCalibration(true).empty() && waitFor([] { return E.inputCalibrationStatus() == "quiet ready"; })) {
                Bench::level = std::pow(10, db / 20);
                std::this_thread::sleep_for(15ms);
                if (E.beginInputCalibration(false).empty() && waitFor([] { return E.inputCalibrationStatus() == "complete"; })) {
                    const auto r = E.finishInputCalibration(E.inputCalibrationVersion());
                    const auto q = r.find("Peak: ");
                    const double saw = q == std::string::npos ? 999 : std::atof(r.c_str() + q + 6);
                    const double real = 20 * std::log10(expectPeak);
                    if (std::abs(saw - real) < 0.11) ++calibrated; else wrong += text("calibration %s %+.0f dB: %.1f shown, %.1f true; ", AudioRouteReport::name(f), db, saw, real);
                }
            }
        }
    }
    check(raw == tried, "takes from -80 dB to 12 dB too loud are the raw input", text("%d of %d", raw, tried));
    check(peaks == tried, "the report has the right peak", text("%d of %d ", peaks, tried) + wrong.substr(0, 200));
    check(clips == clipTried, "clipping is counted when it is there and not when it isn't", text("%d of %d ", clips, clipTried) + wrong.substr(0, 300));
    check(calibrated == calTried, "calibration reads the same peak", text("%d of %d ", calibrated, calTried) + (calibrated == calTried ? "" : wrong.substr(0, 300)));
    // A 16-bit microphone that Android hands over as float: its loudest positive value is 32767/32768.
    std::vector<float> flat(48000 * 3); std::vector<uint8_t> none(48000 * 2 * 4);
    int64_t tops = 0;
    for (size_t i = 0; i < flat.size(); ++i) { flat[i] = std::clamp(static_cast<float>(std::lround(1.6 * std::sin(6.2831853 * 211 * i / 48000) * 32768)) / 32768.0f, -1.0f, 32767.0f / 32768.0f); tops += flat[i] >= 32767.0f / 32768.0f || flat[i] <= -1; }
    AudioRouteReport r; r.rate = 48000; r.channels = 1; r.format = AudioFormat::Float;
    const auto a = InputCalibration::analyze(r, {none.data(), none.size()}, {reinterpret_cast<const uint8_t*>(flat.data()), flat.size() * 4});
    const auto seen = a.channels.empty() ? 0 : static_cast<int64_t>(a.channels[0].signal.clippedSamples);
    defect(seen < tops * 0.9, "SI-3", "a 16-bit microphone handed over as float: clipping at the top isn't counted", text("%" PRId64 " of %" PRId64 " counted", seen, tops));
}

// Callbacks that come late, and what the report makes of it.
void late() {
    song(); addBeat(120); Bench::speed = 2;
    // Late, but within what Android keeps: nothing may be missing.
    open(); E.setAudioDiagnostics(true);
    E.toggleRecordSession(kGen, gDir, "rel_s" + std::to_string(getpid()), 0, 48000 * 30);
    int hits = 0;
    while (!st(AudioEngine::kStRecResultReady)) { Bench::lateBursts = 4 + hits % 24; ++hits; std::this_thread::sleep_for(50ms); }
    Take t = collect(); Proof p = prove(t.path, AudioFormat::Float);
    check(p.whole() && t.frames == 48000 * 30 && !t.dropped && Bench::inLost == 0, "callbacks up to 54 ms late lose nothing", text("%d late, ", hits) + p.say());
    drop(t);
    // Later than that: Android has to throw frames away. Can anybody tell?
    for (const bool counts : {true, false}) {
        Bench::countsInputXruns = counts; Bench::inLost = 0;
        open(); E.setAudioDiagnostics(false); E.setAudioDiagnostics(true);
        E.toggleRecordSession(kGen, gDir, "rel_x" + std::to_string(getpid()), 0, 48000 * 10);
        for (int i = 0; i < 5; ++i) { std::this_thread::sleep_for(400ms); Bench::lateBursts = 60; }
        t = collect(); p = prove(t.path, AudioFormat::Float);
        const auto d = E.audioDiagnostics();
        const int64_t shown = field(d, "inputXrunsOnStream");
        const std::string n = text("%" PRId64 " frames gone at %" PRId64 " places, report: input xruns %s, dropped %" PRId64, p.missing, p.breaks, shown < 0 ? "null" : std::to_string(shown).c_str(), field(d, "recordDroppedFrames"));
        if (counts) check(p.breaks > 0 && shown == p.breaks, "where Android counts them, frames lost to a late callback are reported", n);
        else if (shown == -2) check(false, "the report has a count of input xruns", n);
        else defect(p.breaks > 0 && shown == 0, "SI-6", "where Android doesn't count them, the take has gaps and the report says 0", n);
        drop(t);
    }
    Bench::countsInputXruns = true;
}

// A disk that stops for a while.
void disk() {
    song(); Bench::speed = 1;
    for (const auto& [format, name, seconds] : {std::tuple{AudioFormat::Float, "float, as the Samson", 5.46}, std::tuple{AudioFormat::I16, "16 bit", 10.92}}) {
        Bench::inFormat = format; open(); E.setAudioDiagnostics(true);
        E.toggleRecordSession(kGen, gDir, "rel_k" + std::to_string(getpid()), 0);
        waitFor([] { return st(AudioEngine::kStRecFrames) > 24000; });
        gDiskHangsMs = static_cast<int64_t>((seconds - 1.2) * 1000);
        std::this_thread::sleep_for(std::chrono::duration<double>(seconds + 0.5));
        E.transportStopAll();
        Take t = collect(); Proof p = prove(t.path, format);
        check(p.whole() && !t.dropped, text("%s: the disk stops for %.1f s and nothing is lost", name, seconds - 1.2), p.say());
        drop(t);
        open(); E.setAudioDiagnostics(false); E.setAudioDiagnostics(true);
        E.toggleRecordSession(kGen, gDir, "rel_k" + std::to_string(getpid()), 0);
        waitFor([] { return st(AudioEngine::kStRecFrames) > 24000; });
        gDiskHangsMs = static_cast<int64_t>((seconds + 1.5) * 1000);
        std::this_thread::sleep_for(std::chrono::duration<double>(seconds + 3));
        const int64_t reported = field(E.audioDiagnostics(), "recordDroppedFrames");
        E.transportStopAll();
        t = collect(); p = prove(t.path, format);
        const int64_t wrap = format == AudioFormat::I16 ? 65536 : 1 << 24;
        check(t.dropped > 0 && t.dropped == reported && ((t.dropped - p.missing) % wrap) == 0, text("%s: for %.1f s it loses frames, and says exactly how many", name, seconds + 1.5), text("%" PRId64 " reported, ", reported) + p.say());
        drop(t);
    }
}

// Hear yourself, gain, diagnostics and calibration requests while a take runs.
void fiddling() {
    song(); addBeat(200); Bench::speed = 6; Bench::jitterFrames = 48;
    open();
    E.toggleRecordSession(kGen, gDir, "rel_f" + std::to_string(getpid()), 0, 48000 * 60 * 3);
    int n = 0;
    while (!st(AudioEngine::kStRecResultReady)) {
        track(2, true, AudioEngine::kInputCh1, n % 2);
        E.setInputGain(n % 3 ? 1.0f : 8.0f);
        if (n % 5 == 0) E.setAudioDiagnostics(n % 10 == 0);
        (void)E.audioDiagnostics();
        if (E.beginInputCalibration(true).empty()) { result("FAIL", "calibration is refused during a take"); break; }
        (void)E.inputCalibrationStatus(); (void)E.routeLatencyFrames();
        ++n; std::this_thread::sleep_for(7ms);
    }
    const Take t = collect(); const Proof p = prove(t.path, AudioFormat::Float);
    check(p.whole() && t.frames == 48000 * 180 && !t.dropped, "three minutes with everything switched back and forth are the raw input", text("%d rounds of switching, ", n) + p.say());
    track(2, true, AudioEngine::kInputCh1, false);  // it may refuse while somebody hears themselves
    const auto refused = E.beginInputCalibration(true);
    check(refused.empty(), "and calibration works again afterwards", refused);
    drop(t);
}

// Hundreds of short takes: what is left behind after each.
void many() {
    const int rounds = static_cast<int>(arg("rounds", 400));
    song(); addBeat(20); Bench::speed = 6; open();
    double early = 0, rss = 0; int f0 = 0, t0 = 0, good = 0; std::string wrong;
    for (int i = 0; i < rounds; ++i) {
        const int64_t want = 480 + 97 * (i % 200);
        E.toggleRecordSession(kGen, gDir, "rel_n" + std::to_string(getpid()), 0, i % 3 ? want : 0);
        if (i % 3 == 0) { std::this_thread::sleep_for(std::chrono::microseconds(500 + 37 * (i % 90))); E.transportStopAll(); }
        const Take t = collect(10);
        const Proof p = t.frames ? prove(t.path, AudioFormat::Float) : Proof{};
        const bool ok = t.came && (t.frames == 0 ? i % 3 == 0 : t.ok && p.whole() && p.frames == t.frames && (i % 3 == 0 || t.frames == want));
        good += ok; if (!ok && wrong.size() < 300) wrong += text("take %d: %" PRId64 " frames, %s; ", i, t.frames, p.say().c_str());
        drop(t); E.transportStopAll();
        if (i == rounds / 5) { early = heapMegabytes(); rss = megabytes(); f0 = files(); t0 = threads(); }
    }
    check(good == rounds, "each is whole", text("%d of %d ", good, rounds) + wrong);
    check(files() <= f0 && threads() <= t0 && heapMegabytes() - early < 0.5, "nothing is left behind", text("files %d to %d, threads %d to %d, heap %.2f to %.2f MB, in all %.1f to %.1f MB", f0, files(), t0, threads(), early, heapMegabytes(), rss, megabytes()));
}
}  // namespace

int main(int argc, char** argv) {
    const std::map<std::string, void (*)()> all{{"long", longTake}, {"layouts", layouts}, {"unplug", unplug}, {"levels", levels}, {"late", late}, {"disk", disk}, {"fiddling", fiddling}, {"many", many}};
    if (argc < 2 || !all.count(argv[1])) { std::fprintf(stderr, "scenarios:"); for (auto& [n, f] : all) std::fprintf(stderr, " %s", n.c_str()); std::fprintf(stderr, "\n"); return 2; }
    gScenario = argv[1];
    for (int i = 2; i < argc; ++i) { const std::string a = argv[i]; const auto e = a.find('='); if (e == std::string::npos) continue; if (a.substr(0, e) == "dir") gDir = a.substr(e + 1); else { gArgs[a.substr(0, e)] = std::atof(a.c_str() + e + 1); gScenario += " " + a; } }
    all.at(argv[1])();
    E.closeStreams();
    E.shutdown();
    if (!gBeat.empty()) std::remove(gBeat.c_str());
    return gFailed ? 1 : 0;
}
