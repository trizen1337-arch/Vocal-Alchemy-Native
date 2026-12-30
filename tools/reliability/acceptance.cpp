// The nine Smart Input fixes (SI-1 to SI-9), looked at from outside with sounds
// of this file's own making. For branches that have the fixes: it uses what they
// added. Simulated hardware (fakes/oboe/Oboe.h). RESULT lines as in reliability.cpp;
// OPEN is something the fixes left, for a person to weigh.
#include "AudioEngine.h"

#include <cinttypes>
#include <cstdarg>
#include <cstdio>
#include <random>

using namespace std::chrono_literals;
using namespace InputCalibration;
using F = oboe::AudioFormat;
using oboe::Bench;

namespace {
AudioEngine& E = AudioEngine::instance();
constexpr int64_t kGen = 31;
constexpr double kTau = 6.283185307179586;
int gFailed = 0;
std::string text(const char* f, ...) { char b[700]; va_list a; va_start(a, f); vsnprintf(b, sizeof b, f, a); va_end(a); return b; }
void result(const char* kind, const char* id, const std::string& what, const std::string& numbers = "") {
    gFailed += !std::strcmp(kind, "FAIL");
    std::printf("RESULT %s %s | %s | %s\n", kind, id, what.c_str(), numbers.c_str());
}
void check(bool ok, const char* id, const std::string& what, const std::string& numbers = "") { result(ok ? "PASS" : "FAIL", id, what, numbers); }
void open_(bool there, const char* id, const std::string& what, const std::string& numbers = "") { result(there ? "OPEN" : "PASS", id, what, numbers); }
template <class T> bool waitFor(T f, double s = 15) { const auto end = std::chrono::steady_clock::now() + std::chrono::duration<double>(s); while (!f()) { if (std::chrono::steady_clock::now() > end) return false; std::this_thread::sleep_for(1ms); } return true; }

using Sound = std::vector<double>;
std::mt19937 dice(5);
Sound noise(double seconds, double db) { std::normal_distribution<double> n(0, std::pow(10, db / 20)); Sound s(static_cast<size_t>(seconds * 48000)); for (auto& x : s) x = n(dice); return s; }
/** Something like a voice: bursts of a 140 Hz buzz with pauses, so that its peak is well over its level. */
Sound voice(double seconds, double peakDb, double crest) {
    Sound s(static_cast<size_t>(seconds * 48000));
    double top = 0;
    for (size_t i = 0; i < s.size(); ++i) {
        const double t = i / 48000.0, turn = std::fmod(t * 140, 1), say = std::fmod(t * 2.5, 1) < 0.7 ? 1 : 0;
        s[i] = say * std::exp(-turn * crest) * std::sin(kTau * 900 * t);
        top = std::max(top, std::abs(s[i]));
    }
    for (auto& x : s) x *= std::pow(10, peakDb / 20) / top;
    return s;
}
Sound mix(Sound a, const Sound& b) { for (size_t i = 0; i < a.size(); ++i) a[i] += b[i % b.size()]; return a; }
struct Bytes { std::vector<uint8_t> b; PcmView view() const { return {b.data(), b.size()}; } };
Bytes pcm(const Sound& one, F f, const Sound* two = nullptr, int channels = 1) {
    const int n = oboe::bytesOf(f); Bytes o; o.b.resize(one.size() * n * channels);
    for (size_t i = 0; i < one.size(); ++i) { oboe::sample(&o.b[i * n * channels], f, std::clamp(one[i], -1., 1.)); if (channels == 2) oboe::sample(&o.b[(i * channels + 1) * n], f, two ? (*two)[i] : 0); }
    return o;
}
AudioRouteReport route(F f, int channels = 1) { AudioRouteReport r; r.rate = 48000; r.channels = channels; r.format = f; return r; }
bool says(const Channel& c, Advice a) { return std::find(c.recommendations.begin(), c.recommendations.end(), a) != c.recommendations.end(); }
Channel look(const Sound& quiet, const Sound& loud, F f = F::Float) { return analyze(route(f), pcm(quiet, f).view(), pcm(loud, f).view()).channels.front(); }
double db(double x) { return x > 0 ? 20 * std::log10(x) : -999; }
std::string all(const Channel& c) { std::string s; for (auto a : c.recommendations) s += std::string(s.empty() ? "" : " / ") + recommendation(a); return s.empty() ? "no advice" : s; }

void advice() {
    // SI-1. Every level, every kind of peak, several rooms: what may never be said together.
    int cases = 0, wrongRaise = 0, both = 0, missedLow = 0, wrongLow = 0, missedRaise = 0, raised = 0;
    for (double floor : {-90., -78., -60., -48.}) for (double peak = -60; peak <= 6; peak += 3) for (double crest : {2., 8., 25., 80.}) {
        const Channel c = look(noise(2, floor), mix(voice(3, peak, crest), noise(3, floor)));
        const double head = c.signal.headroomDb(), rms = db(c.signal.acRms);
        const bool raise = says(c, Advice::RaiseInput), low = says(c, Advice::LowerInput);
        ++cases; raised += raise;
        wrongRaise += raise && (head < 12 || c.signal.clippedSamples);
        both += raise && low;
        missedLow += !low && (head < 3 || c.signal.clippedSamples > 0);
        wrongLow += low && head >= 3 && !c.signal.clippedSamples;
        missedRaise += !raise && rms < -36 && head > 13 && rms > c.noiseFloorDbfs.value() + 11 && rms > -74;
    }
    check(!wrongRaise && !both, "SI-1", "more level is never advised with less than 12 dB of room or with clipping", text("%d sounds, advised %d times, wrongly %d", cases, raised, wrongRaise));
    check(!missedLow && !wrongLow && !missedRaise, "SI-1", "too loud, too quiet and fine are told apart", text("missed too loud %d, false too loud %d, missed too quiet %d", missedLow, wrongLow, missedRaise));
    Sound clap(144000, 0); for (int i = 0; i < 240; ++i) clap[48000 + i] = 0.6 * std::sin(kTau * 1000 * i / 48000);
    check(!says(look(noise(2, -80), mix(clap, noise(3, -80))), Advice::RaiseInput), "SI-1", "one clap in a silent take doesn't ask for more level");
    // What the phone measured on 30 December: floor -78.3, level -37.3, peak -25.8 dBFS.
    Sound mine = voice(3, -25.8, 4); double sum = 0; for (double x : mine) sum += x * x;
    const Channel c = look(noise(2, -78.3), mine);
    result("INFO", "SI-1", "a voice like the owner's second run", text("floor %.1f, level %.1f, peak %.1f: %s", *c.noiseFloorDbfs, db(c.signal.acRms), db(c.signal.peak), all(c).c_str()));
}
void clipping() {
    // SI-3. A 16-bit converter driven too hard, handed over in every format Android has.
    Sound s(144000); int64_t tops = 0;
    for (size_t i = 0; i < s.size(); ++i) { s[i] = std::clamp(std::round(1.5 * std::sin(kTau * 211 * i / 48000) * 32768) / 32768, -1., 32767. / 32768); tops += s[i] >= 32767. / 32768 || s[i] <= -1; }
    for (F f : {F::I16, F::I32, F::Float, F::I24}) {
        const auto n = static_cast<int64_t>(look(noise(2, -80), s, f).signal.clippedSamples);
        const auto numbers = text("%" PRId64 " of %" PRId64 " counted", n, tops);
        if (f == F::I24) open_(n != tops, "SI-3", "a 16-bit converter handed over as packed 24 bit", numbers);
        else check(n == tops, "SI-3", std::string("a 16-bit converter driven too hard, as ") + AudioRouteReport::name(f), numbers);
    }
    int false_ = 0; for (F f : {F::I16, F::I24, F::I32, F::Float}) for (double top : {-0.1, -1., -6.}) false_ += look(noise(2, -80), voice(3, top, 3), f).signal.clippedSamples != 0;
    check(!false_, "SI-3", "loud but clean sound isn't called clipped, up to 0.1 dB under full scale", text("%d of 12 wrong", false_));
}
void room() {
    // SI-7. The floor against the true level of the noise.
    double worst = 0; for (F f : {F::I16, F::I24, F::I32, F::Float}) for (double level : {-75., -65., -55., -45., -35.}) worst = std::max(worst, std::abs(*look(noise(2, level), noise(3, -20), f).noiseFloorDbfs - level));
    check(worst < 0.5, "SI-7", "a steady room is measured right in every format", text("at most %.2f dB off from -75 to -35 dBFS", worst));
    const auto with = [](std::vector<std::pair<double, double>> parts, double loud) { Sound s = noise(2, -70); for (auto [from, to] : parts) { const Sound n = noise(to - from, loud); for (size_t i = 0; i < n.size(); ++i) s[static_cast<size_t>(from * 48000) + i] += n[i]; } return *look(s, noise(3, -20)).noiseFloorDbfs + 70; };
    const double tap = with({{0, 0.12}}, -15), bark = with({{0.6, 0.85}, {1.3, 1.55}}, -20), half = with({{0.5, 1.5}}, -20);
    check(std::abs(tap) < 0.6 && std::abs(bark) < 0.6, "SI-7", "a tap on the screen and two barks don't move it", text("tap %+.1f dB, barks %+.1f dB", tap, bark));
    result("INFO", "SI-7", "noise for half of the quiet step does move it", text("%+.1f dB", half));
    double lo = 1e9, hi = -1e9; for (int i = 0; i < 20; ++i) { Sound s = noise(2, -78); const size_t at = dice() % 90000; for (size_t k = 0; k < 4000; ++k) s[at + k] += 0.05 * std::sin(k * 0.3); const double v = *look(s, noise(3, -30)).noiseFloorDbfs; lo = std::min(lo, v); hi = std::max(hi, v); }
    check(hi - lo < 3, "SI-7", "twenty measurements of a room with a bump somewhere agree within 3 dB", text("%.2f dB apart", hi - lo));
    Sound knock = noise(2, -75); for (int i = 0; i < 200; ++i) knock[2400 + i] = i % 2 ? 1 : -1;
    const Channel c = look(knock, voice(3, -12, 4));
    open_(says(c, Advice::LowerInput), "SI-7", "a loud knock at the start of the quiet step, voice with 12 dB of room: told to move back all the same", text("clipped quiet %zu, performance %zu: ", c.quiet.clippedSamples, c.signal.clippedSamples) + all(c));
}
void missed() {
    // SI-9. A performance that wasn't heard.
    const Channel none = look(noise(2, -84), noise(3, -84)), dead = look(Sound(96000, 0), Sound(144000, 0));
    check(none.availability == Signal::Silent && says(none, Advice::RetryPerformance) && !says(none, Advice::CheckInput) && !says(none, Advice::RaiseInput), "SI-9", "only the room in the performance: asked to try again, not to check the cable", all(none));
    check(says(dead, Advice::CheckInput) && !says(dead, Advice::RetryPerformance), "SI-9", "a dead input is still told to check microphone and connection", all(dead));
    const Channel early = look(voice(2, -20, 4), voice(3, -20, 4));
    check(says(early, Advice::RetryPerformance), "SI-9", "singing through the quiet step is noticed", all(early));
    open_(std::count(early.recommendations.begin(), early.recommendations.end(), Advice::ReduceBackground) > 1, "SI-9", "and then the same advice is given twice in a row");
    const Channel soft = look(noise(2, -50), mix(noise(3, -50), noise(3, -46.5)));
    result("INFO", "SI-9", "a voice 5 dB over a noisy room", std::string(soft.availability == Signal::Present ? "present: " : "called silent or below detection: ") + all(soft));
}

std::string calibrate(double quiet, double loud) {
    Bench::level = quiet;
    if (const auto e = E.beginInputCalibration(true); !e.empty()) return e;
    if (!waitFor([] { return E.inputCalibrationStatus() == "quiet ready"; })) return E.inputCalibrationStatus();
    Bench::level = loud;
    if (const auto e = E.beginInputCalibration(false); !e.empty()) return e;
    if (!waitFor([] { return E.inputCalibrationStatus() == "complete"; })) return E.inputCalibrationStatus();
    return E.finishInputCalibration(E.inputCalibrationVersion());
}
std::string part(const std::string& r, int channel) { const auto a = r.find(text("Channel %d", channel)); if (a == std::string::npos) return ""; return r.substr(a, r.find("\n\n", a) - a); }
void arm(int mode, bool armed = true, bool hear = false) { E.setTrackParams(kGen, 2, 1, 0, false, false, armed, mode, hear); }
int64_t field(const std::string& r, const char* key) { const auto a = r.find(std::string("\"") + key + "\":"); if (a == std::string::npos) return -2; const char* v = r.c_str() + a + std::strlen(key) + 3; return *v == 'n' ? -1 : std::atoll(v); }

void engine() {
    Bench::sound = Bench::Tone; Bench::secondSilent = true; Bench::speed = 6;
    E.openSong(kGen); arm(AudioEngine::kInputCh1); E.openStreams(1, 1, 48000, false);
    // SI-4. The Samson: two channels, nothing on the second.
    std::string r = calibrate(0.0001, 0.2);
    check(part(r, 2).find("cable") == std::string::npos && part(r, 2).find("check") == std::string::npos && part(r, 2).find("not selected") != std::string::npos && part(r, 1).find("Signal: present") != std::string::npos, "SI-4", "track on channel 1: nothing is asked about channel 2");
    arm(AudioEngine::kInputCh1, false); r = calibrate(0.0001, 0.2);
    check(part(r, 2).find("connection") == std::string::npos, "SI-4", "no track armed: nothing is asked about channel 2 either");
    arm(AudioEngine::kInputCh2); r = calibrate(0.0001, 0.2);
    check(part(r, 2).find("connection") != std::string::npos && part(r, 1).find("not selected") != std::string::npos, "SI-4", "track on the empty channel: the warning is there, and on that channel");
    arm(AudioEngine::kInputStereo); r = calibrate(0.0001, 0.2);
    result("INFO", "SI-4", "a stereo track on a microphone with one live channel", part(r, 2).find("connection") != std::string::npos ? "channel 2 is told to check the connection" : "nothing said");
    arm(AudioEngine::kInputCh1);

    // SI-9. The window is the time after the cue: sound up to it, and from it on.
    Bench::speed = 1; Bench::level = 0.0;
    E.beginInputCalibration(true); waitFor([] { return E.inputCalibrationStatus() == "quiet ready"; });
    Bench::level = 0.5; std::this_thread::sleep_for(300ms); Bench::level = 0; std::this_thread::sleep_for(20ms);
    E.beginInputCalibration(false); const auto began = std::chrono::steady_clock::now();
    waitFor([] { return E.inputCalibrationStatus() == "complete"; });
    const double lasted = std::chrono::duration<double>(std::chrono::steady_clock::now() - began).count();
    r = E.finishInputCalibration(E.inputCalibrationVersion());
    check(part(r, 1).find("Peak: digital silence") != std::string::npos && std::abs(lasted - 3) < 0.15, "SI-9", "what is sung before the cue isn't in the measurement, and it lasts three seconds", text("%.2f s", lasted));
    // The meter moves with the voice, and with the microphone alone.
    Bench::level = 0; std::this_thread::sleep_for(30ms); const float still = E.inputCalibrationPeak(); Bench::level = 0.25; std::this_thread::sleep_for(30ms); const float moved = E.inputCalibrationPeak();
    check(still == 0 && moved > 0.2 && moved < 0.26, "SI-9", "the live level follows the microphone", text("%.3f, then %.3f", still, moved));
    E.setInputGain(4); std::this_thread::sleep_for(200ms); const float boosted = E.inputCalibrationPeak(); E.setInputGain(1);
    open_(boosted > 0.5, "SI-9", "with the phone microphone's boost on, the live level isn't the one that is measured", text("boost +12 dB: live %.1f dBFS, measured %.1f dBFS", db(boosted), db(0.25)));
    // It is asked ten times a second for the loudest sample of the last burst alone, 2 of every 100 ms.
    std::vector<double> under; int seen = 0;
    const Sound v = voice(20, -12, 8);
    for (int look = 1; look < 190; ++look) { double burst = 0, tenth = 0; for (int i = 0; i < 4800; ++i) { const double x = std::abs(v[look * 4800 - 4800 + i + 137 * look % 96]); tenth = std::max(tenth, x); if (i >= 4704) burst = std::max(burst, x); } if (tenth > 0.05) { under.push_back(db(tenth) - std::max(-80., db(burst))); ++seen; } }
    std::sort(under.begin(), under.end());
    result("INFO", "SI-9", "the live level jumps about with a voice: it is the last burst, not the loudest since the last look", text("worked out for a voice-like sound and 96-frame bursts: half of %d looks read more than %.0f dB under the loudest of that tenth, one in ten more than %.0f dB", seen, under[under.size() / 2], under[under.size() * 9 / 10]));

    // SI-5.
    Bench::speed = 4; Bench::level = 0.001;
    arm(AudioEngine::kInputCh1, true, true); const auto no = E.beginInputCalibration(true);
    arm(AudioEngine::kInputCh1); const auto yes = E.beginInputCalibration(true);
    check(no.find("Hear yourself") != std::string::npos && yes.empty(), "SI-5", "it doesn't start with Hear yourself on, and does once it is off", no);
    std::this_thread::sleep_for(50ms); arm(AudioEngine::kInputCh1, true, true);
    waitFor([] { return E.inputCalibrationStatus() != "capturing"; });
    check(E.inputCalibrationStatus().find("Hear yourself") != std::string::npos, "SI-5", "switched on in the middle, the measurement is thrown away", E.inputCalibrationStatus());
    arm(AudioEngine::kInputCh1); E.cancelInputCalibration();

    // SI-2. Pulled out at any moment, with the route opened again before anybody looks.
    int right = 0; const int rounds = 40;
    for (int i = 0; i < rounds; ++i) {
        E.openStreams(1, 1, 48000, false); E.beginInputCalibration(true);
        if (i % 2) { waitFor([] { return E.inputCalibrationStatus() == "quiet ready"; }); E.beginInputCalibration(false); }
        const auto mine = E.inputCalibrationVersion();
        std::this_thread::sleep_for(std::chrono::milliseconds(i % 17));
        Bench::unplugged = true; waitFor([&] { return E.inputCalibrationVersion() != mine; }); Bench::unplugged = false;
        E.openStreams(1, 1, 48000, false);
        right += E.calibrationInputLost(mine) && !E.calibrationInputLost(E.inputCalibrationVersion());
    }
    E.beginInputCalibration(true); const auto mine = E.inputCalibrationVersion(); E.openStreams(1, 1, 48000, false);
    check(right == rounds && !E.calibrationInputLost(mine), "SI-2", "the unplugging is remembered through the reopening, and a mere reopening isn't called one", text("%d of %d", right, rounds));

    // SI-6. Where Android doesn't count what the input lost.
    int64_t counted[AudioEngine::kStateSlots], uncounted[AudioEngine::kStateSlots];
    std::string report[2];
    for (const bool counts : {true, false}) {
        Bench::countsInputXruns = counts; E.openStreams(1, 1, 48000, false); E.setAudioDiagnostics(false); E.setAudioDiagnostics(true);
        std::this_thread::sleep_for(150ms); report[!counts] = E.audioDiagnostics(); E.stateSnapshot(counts ? counted : uncounted);
    }
    check(field(report[0], "inputXrunsOnStream") == 0 && field(report[0], "observedInputXruns") == 0 && field(report[1], "inputXrunsOnStream") == -1 && field(report[1], "observedInputXruns") == -1 && field(report[1], "outputXrunsOnStream") >= 0, "SI-6", "the copied report says 0 only where it is counted, and null where it isn't");
    open_(counted[AudioEngine::kStXRuns] == uncounted[AudioEngine::kStXRuns], "SI-6", "App settings > Audio > Dropouts gets the same number either way", text("counted input: %" PRId64 ", uncounted input: %" PRId64 " since connected", counted[AudioEngine::kStXRuns], uncounted[AudioEngine::kStXRuns]));
    Bench::level = 0.001; r = calibrate(0.001, 0.2);
    open_(r.find("ropout") == std::string::npos && r.find("continu") == std::string::npos, "SI-6", "the calibration result doesn't say that gaps couldn't be looked for");
    Bench::countsInputXruns = true;
}
}  // namespace

int main() {
    advice(); clipping(); room(); missed(); engine();
    E.closeStreams(); E.shutdown();
    std::printf("%d failed\n", gFailed);
    return gFailed ? 1 : 0;
}
