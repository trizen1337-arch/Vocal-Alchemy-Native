// A take that is cut short by the app going down under it: what is on the disk
// comes back to the last whole frame, whenever it happens. The real recorder
// on a simulated microphone, in a process of its own that is killed.
#include "AudioEngine.h"
#include "EffectHost.h"
#include "WavFile.h"

#include <chrono>
#include <cmath>
#include <csignal>
#include <cstdio>
#include <cstring>
#include <random>
#include <string>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include <vector>

namespace {
int checks = 0, failures = 0;
void check(bool ok, const std::string& what) {
    ++checks;
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", what.c_str());
}
void rest(int us) { std::this_thread::sleep_for(std::chrono::microseconds(us)); }
int64_t sizeOf(const std::string& p) { struct stat s; return stat(p.c_str(), &s) ? -1 : (int64_t)s.st_size; }
std::vector<uint8_t> bytesOf(const std::string& p) {
    std::vector<uint8_t> b(std::max<int64_t>(0, sizeOf(p)));
    if (FILE* f = std::fopen(p.c_str(), "rb")) { b.resize(std::fread(b.data(), 1, b.size(), f)); std::fclose(f); }
    return b;
}
int64_t dataAt(const std::vector<uint8_t>& b) {  // where the audio begins, as the file itself says
    for (size_t at = 12; at + 8 <= b.size();) {
        uint32_t n; std::memcpy(&n, &b[at + 4], 4);
        if (!std::memcmp(&b[at], "data", 4)) return (int64_t)at + 8;
        at += 8 + n + (n & 1);
    }
    return -1;
}
RecoveredTake back(const std::string& take) {
    std::remove((take + ".back.wav").c_str());
    return recoverTake(take + ".rec", take + ".back.wav");
}
/** Every whole frame of [take] on the disk is in the recovered copy, in order, and nothing else; the original is as it was. */
bool whole(const std::string& take, const std::vector<uint8_t>& was, int bytesPerFrame, RecoveredTake& r) {
    r = back(take);
    const int64_t at = dataAt(was), frames = at < 0 ? -1 : ((int64_t)was.size() - at) / bytesPerFrame;
    if (r.frames != frames || bytesOf(take) != was) return false;
    if (frames == 0) return sizeOf(r.path) < 0;
    const auto b = bytesOf(r.path);
    const int64_t to = dataAt(b);
    WavReader w; std::string err;
    return to > 0 && (int64_t)b.size() - to == frames * bytesPerFrame && !std::memcmp(&b[to], &was[at], frames * bytesPerFrame) &&
           w.open(r.path, err) && w.frames() == frames;
}
}  // namespace

int main() {
    const std::string dir = "/tmp/va_recovery";
    if (std::system(("rm -rf " + dir + " && mkdir -p " + dir).c_str())) return 1;

    // The recorder itself, killed at different moments. Its header is brought up to date every two seconds or so.
    const int moments[] = {900, 2300, 3100, 3800, 5650};
    std::vector<pid_t> kids;
    for (int ms : moments) {
        const pid_t kid = fork();
        if (kid == 0) {
            AudioEngine& e = AudioEngine::instance();
            EffectHost::instance().scan("");
            oboe::FakeAir::voice = 0.4f;
            e.openStreams(1, 1, 48000, true);
            e.openSong(1);
            e.setTrackParams(1, 3, 1, 0, false, false, true, AudioEngine::kInputCh1, false);
            e.seek(96000);
            e.setTakeNote("{\"delay\":480}");
            e.toggleRecordSession(1, dir, "take_" + std::to_string(ms), 0);
            for (;;) pause();
        }
        kids.push_back(kid);
    }
    int gone = 0;
    for (size_t i = 0; i < kids.size(); ++i) {
        rest((moments[i] - gone) * 1000); gone = moments[i];
        kill(kids[i], SIGKILL); waitpid(kids[i], nullptr, 0);
        const std::string take = dir + "/take_" + std::to_string(moments[i]) + "_t3.wav";
        const auto was = bytesOf(take);
        WavReader r; std::string err;
        const int64_t said = r.open(take, err) ? r.frames() : -1;
        const int bpf = was[32];  // block align, from the header
        RecoveredTake b;
        const bool ok = whole(take, was, bpf, b);
        char line[200];
        std::snprintf(line, sizeof line, "killed after %.2f s: %.3f s are on the disk, the old reader stops at %.3f, %.3f come back", moments[i] / 1000.0,
                      (was.size() - dataAt(was)) / (double)bpf / 48000, said / 48000.0, b.frames / 48000.0);
        check(ok && b.frames > (moments[i] - 400) * 48, line);
        check(b.start == 96000 && b.trackId == 3 && b.note == "{\"delay\":480}" && !b.complete, "and it is known where in the song, on which track, and how late it was heard");
        const auto once = bytesOf(b.path);
        check(back(take).frames == b.frames && bytesOf(b.path) == once, "asked again it is the same take, not a longer one");
    }

    // The header being written at that very moment: a recorder that does little else, killed three hundred times.
    auto* landed = static_cast<volatile int64_t*>(mmap(nullptr, 4096, PROT_READ | PROT_WRITE, MAP_SHARED | MAP_ANONYMOUS, -1, 0));
    std::mt19937 dice(7);
    int torn = 0, stale = 0, bad = 0, lost = 0;
    for (int go = 0; go < 300; ++go) {
        const std::string take = dir + "/torn_t1.wav";
        std::remove(take.c_str()); std::remove((take + ".rec").c_str());
        *landed = 0;
        const pid_t kid = fork();
        if (kid == 0) {
            WavWriter w; TakeJournal j;
            w.open(take, 48000, WavWriter::Format::Float32, 1);
            j.open(take, w, 1, 0, 0, "");
            j.start(5000);
            std::vector<float> v(480);
            for (int64_t n = 0;; n += 480) {
                for (int k = 0; k < 480; ++k) v[k] = static_cast<float>(n + k);
                w.writeSamples(reinterpret_cast<const uint8_t*>(v.data()), v.size() * 4);
                w.flushHeader(); j.frames(w.framesWritten());
                *landed = n + 480;
            }
        }
        while (*landed == 0) rest(20);
        rest(200 + static_cast<int>(dice() % 3000));
        kill(kid, SIGKILL); waitpid(kid, nullptr, 0);
        const auto was = bytesOf(take);
        uint32_t riff = 0, fact = 0, data = 0;
        std::memcpy(&riff, &was[4], 4); std::memcpy(&fact, &was[44], 4); std::memcpy(&data, &was[52], 4);
        if (data != fact * 4 || riff != data + 48) ++torn;
        else if (static_cast<int64_t>(data) < (int64_t)was.size() - 56) ++stale;
        RecoveredTake b;
        if (!whole(take, was, 4, b)) ++bad;
        if (b.frames < *landed) ++lost;
        std::vector<float> v(b.frames);
        WavReader r; std::string err;
        if (r.open(b.path, err)) r.readFrames(0, b.frames, v.data(), 1);
        for (int64_t k = 0; k < b.frames; ++k) if (v[k] != static_cast<float>(k)) { ++bad; break; }
    }
    char line[160];
    std::snprintf(line, sizeof line, "killed 300 times: %d in the middle of the header, %d with an old one; %d came back wrong, %d short", torn, stale, bad, lost);
    check(torn > 5 && stale > 5 && !bad && !lost, line);

    // The journal is what tells our own unfinished take from a file somebody brought in.
    {
        const std::string mine = dir + "/import.wav";
        WavWriter w; w.open(mine, 48000, WavWriter::Format::I16, 1);
        std::vector<int16_t> s(48000, 1000); w.writeSamples(reinterpret_cast<const uint8_t*>(s.data()), s.size() * 2); w.finalize();
        FILE* f = std::fopen(mine.c_str(), "ab"); const char list[] = "LIST\x40\0\0\0INFOand a name of the song that is not sound at all, padded to be long"; std::fwrite(list, 1, 72, f); std::fclose(f);
        WavReader r; std::string err;
        check(r.open(mine, err) && r.frames() == 48000, "an import with something after its sound stays as long as its header says");
        check(back(mine).frames == 0 && sizeOf(mine + ".back.wav") < 0, "and without a journal nothing is guessed about it");
    }
    {   // A journal that was cut off itself, or belongs to something else.
        const std::string take = dir + "/odd_t1.wav";
        WavWriter w; w.open(take, 48000, WavWriter::Format::I24Packed, 2);
        std::vector<uint8_t> s(6 * 1000 + 4, 3); w.writeSamples(s.data(), s.size()); w.finalize();
        TakeJournal j; j.open(take, w, 1, 100, 900, "x"); j.start(77); j.close();
        FILE* f = std::fopen((take + ".rec").c_str(), "ab"); std::fputs("start 9", f); std::fclose(f);  // no end of line: never finished
        RecoveredTake b = back(take);
        check(b.frames == 1000 && b.start == 77 && b.loopStart == 100 && b.loopEnd == 900, "a line that was cut off doesn't count, and a frame that was cut off isn't one");
        f = std::fopen((take + ".rec").c_str(), "wb"); std::fputs("something else\n", f); std::fclose(f);
        check(back(take).frames == 0, "a journal that isn't one recovers nothing");
    }
    std::printf("%d checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
