// A pad's sound under a finger: ScratchDeck by itself, fed the way a screen
// feeds it. From the repo root:
//   g++ -std=c++17 -O2 -Wall -Wextra -Iapp/src/main/cpp tools/scratch_sanity.cpp
//       app/src/main/cpp/{WavFile,Sampler}.cpp -o /tmp/scratch_sanity
//
// SPDX-License-Identifier: GPL-3.0-or-later
#include <chrono>
#include <cstdio>
#include <random>
#include <string>

#include "ScratchDeck.h"

namespace {
int failures = 0;
void check(bool ok, const std::string& what) {
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", what.c_str());
}
constexpr int kBurst = 96;
constexpr double kSr = 48000.0, kPi = 3.14159265358979323846;
using D = ScratchDeck;

Sample tone(double hz, double seconds, int track = 7) {
    std::vector<float> s(static_cast<size_t>(seconds * kSr) * 2);
    for (size_t i = 0; i < s.size() / 2; ++i) s[2 * i] = s[2 * i + 1] = static_cast<float>(0.5 * std::sin(2 * kPi * hz * i / kSr));
    Sample out;
    out.trackId = track;
    out.own(std::move(s));
    return out;
}
struct Bench {
    D deck;
    SampleBank bank;
    std::vector<float> out;  // left
    void send(int what, float a = 0, float b = 0, int index = 0) { deck.take({what, index, a, b}, &bank); }
    void run(int frames) {
        for (int done = 0; done < frames; done += kBurst) {
            float buf[kBurst * 2] = {};
            deck.render(&bank, buf, kBurst);
            for (int i = 0; i < kBurst; ++i) out.push_back(buf[2 * i]);
        }
    }
    // A hand on the record: where(t) in frames, looked at every ms ms, each
    // look up to late ms late; the time between looks is what the screen says.
    template <typename F> void hand(F where, double seconds, double ms, double late = 0) {
        std::mt19937 dice(5);
        std::uniform_real_distribution<double> d(0, late);
        double was = where(0), next = ms;
        for (double t = 0; t < seconds * 1000; t += kBurst / 48.0) {
            for (; next + (late > 0 ? d(dice) : 0) <= t; next += ms) { const double now = where(next / 1000); send(D::Turn, float(now - was), float(ms)); was = now; }
            run(kBurst);
        }
    }
};
double loudest(const std::vector<float>& v, size_t from, size_t to) { double m = 0; for (size_t i = from; i < std::min(to, v.size()); ++i) m = std::max<double>(m, std::fabs(v[i])); return m; }
double steepest(const std::vector<float>& v, size_t from = 1) { double m = 0; for (size_t i = std::max<size_t>(1, from); i < v.size(); ++i) m = std::max<double>(m, std::fabs(v[i] - v[i - 1])); return m; }
// Hz between the first and the last way up through nought.
double pitch(const std::vector<float>& v, size_t from, size_t to) {
    double first = -1, last = -1; int n = 0;
    for (size_t i = from + 1; i < to; ++i) if (v[i - 1] < 0 && v[i] >= 0) { const double at = i - v[i] / (v[i] - v[i - 1]); if (first < 0) first = at; else ++n; last = at; }
    return n ? n * kSr / (last - first) : 0;
}
std::string num(double x) { char b[32]; std::snprintf(b, sizeof b, "%.4g", x); return b; }
}  // namespace

int main() {
    {   // By itself
        Bench b; b.bank.samples = {tone(440, 2)};
        b.send(D::On); b.run(4800);
        check(loudest(b.out, 0, b.out.size()) == 0 && b.deck.place() == 0, "put on, it stands at its start and is silent");
        b.send(D::Motor, 1); b.run(48000);
        const double hz = pitch(b.out, 24000, 52000);
        check(std::fabs(hz - 440) < 0.5, "running by itself it has its own pitch: " + num(hz) + " Hz of 440");
        check(std::fabs(loudest(b.out, 24000, 52000) - 0.5) < 0.01, "and its own level");
        b.run(96000);
        check(!b.deck.turning() && b.deck.place() >= 95990 && loudest(b.out, b.out.size() - 4800, b.out.size()) < 1e-5, "at its end it stops and is silent");
        b.send(D::Motor, 1); b.run(9600);
        check(b.deck.turning() && b.deck.place() < 9600, "started again it begins at the start");
        check(steepest(b.out) < 0.5 * 2 * kPi * 440 / kSr * 1.1, "nothing in all that clicks: " + num(steepest(b.out)));
    }
    for (double ms : {16.67, 8.33}) {  // An even pull, as steps
        Bench b; b.bank.samples = {tone(440, 4)};
        b.send(D::On); b.run(480); b.send(D::Grab);
        b.hand([](double t) { return t * kSr; }, 2, ms);
        const double hz = pitch(b.out, 24000, 90000);
        double low = 1e9, high = 0;
        for (size_t i = 24000; i + 1200 < 90000; i += 1200) { const double p = pitch(b.out, i, i + 1200); low = std::min(low, p); high = std::max(high, p); }
        check(std::fabs(hz - 440) < 1, "pulled evenly in steps of " + num(ms) + " ms it has its pitch: " + num(hz));
        check(high - low < 12.9, "and warbles by less than a quarter tone: " + num(low) + " to " + num(high) + " Hz");
        const double behind = (2 * kSr - b.deck.place()) / 48.0;
        check(behind < 2 * ms + 6, "the record is " + num(behind) + " ms behind the hand");
    }
    {   // Steps that come late now and then
        Bench b; b.bank.samples = {tone(440, 4)};
        b.send(D::On); b.run(480); b.send(D::Grab);
        b.hand([](double t) { return t * kSr; }, 2, 8.33, 5);
        double low = 1e9, high = 0;
        for (size_t i = 24000; i + 2400 < 90000; i += 2400) { const double p = pitch(b.out, i, i + 2400); low = std::min(low, p); high = std::max(high, p); }
        check(low > 440 * 0.8 && high < 440 * 1.25, "steps up to 5 ms late: between " + num(low) + " and " + num(high) + " Hz");
    }
    {   // Back and forth, four times a second, half a beat wide
        Bench b; b.bank.samples = {tone(200, 2)};
        b.send(D::On); b.run(480); b.send(D::Grab);
        auto where = [](double t) { return 24000 - 9600 * std::cos(2 * kPi * 4 * t) - 14400; };
        b.hand(where, 2, 8.33);
        const double top = 9600 * 2 * kPi * 4 / kSr;  // times its own speed
        check(loudest(b.out, 9600, b.out.size()) > 0.4, "a baby scratch is as loud as the sound");
        check(steepest(b.out) < 0.5 * 2 * kPi * 200 / kSr * top * 1.25, "and turns round without a click: " + num(steepest(b.out)) + " a frame at most");
        // The hand stops
        const auto at = b.out.size(); const auto place = b.deck.place();
        b.run(9600);
        check(loudest(b.out, at + 4800, b.out.size()) < 1e-4, "a hand that stops holds it silent, on whatever wave it stands");
        check(std::llabs(b.deck.place() - place) < 2400, "and it stays there");
        b.send(D::LetGo); b.run(9600);
        check(loudest(b.out, at + 4800, b.out.size()) < 1e-4, "let go with the motor off, it stays silent");
    }
    {   // Held while it runs, let go again
        Bench b; b.bank.samples = {tone(300, 4)};
        b.send(D::On); b.send(D::Motor, 1); b.run(480);
        check(b.deck.turning() && b.deck.place() > 0, "Spin in the same burst as selecting a pad starts playback");
        b.run(24000);
        b.send(D::Grab); b.run(9600);
        const auto held = b.deck.place(); b.run(4800);
        check(std::llabs(b.deck.place() - held) < 5, "a finger holds a running record");
        b.send(D::LetGo); b.run(24000);
        check(std::fabs(pitch(b.out, b.out.size() - 9600, b.out.size()) - 300) < 1, "and it runs on when let go");
        const auto at = b.out.size();
        b.send(D::Cut, 1); b.run(480);
        check(loudest(b.out, at + 200, b.out.size()) == 0, "cut, it is silent in 2 ms");
        const auto moved = b.deck.place(); b.run(4800);
        check(b.deck.place() - moved > 4700, "and runs on under the cut");
        b.send(D::Cut, 0); b.run(4800);
        check(loudest(b.out, b.out.size() - 2400, b.out.size()) > 0.45, "and comes back");
        check(steepest(b.out) < 0.5 * 2 * kPi * 300 / kSr * 1.4, "none of it clicks: " + num(steepest(b.out)));
    }
    {   // The pad's own knobs and its trims
        Bench b; Sample s = tone(200, 2); s.shape.rate = 2; s.shape.gain = 0.5f; s.shape.from = 24000; s.shape.to = 72000; s.shape.reverse = true;
        b.bank.samples = {s};
        b.send(D::On); b.run(96); b.send(D::Motor, 1); b.run(12000);
        check(std::fabs(pitch(b.out, 6000, 12000) - 400) < 1.5 && std::fabs(loudest(b.out, 6000, 12000) - 0.25) < 0.01, "a pad turned up an octave and down 6 dB is both here");
        b.run(24000);
        check(!b.deck.turning() && std::llabs(b.deck.place() - 24000) < 2, "and ends where its handles are");
    }
    {   // Pulled beyond both ends, and nonsense
        Bench b; b.bank.samples = {tone(200, 1)};
        b.send(D::On); b.run(96); b.send(D::Grab);
        b.send(D::Turn, -90000, 8); b.run(4800); check(b.deck.place() == 0, "it can't be pulled before its start");
        b.send(D::Turn, 1e9f, 8); b.run(48000); check(b.deck.place() <= 48000, "nor past its end");
        b.send(D::Turn, NAN, NAN); b.send(99); b.run(4800);
        bool fine = true; for (float x : b.out) fine = fine && std::isfinite(x) && std::fabs(x) <= 0.6f;
        check(fine, "whatever comes, what comes out is sound");
    }
    {   // Taken off with the cut down: already silent, there is no last fade to wait for
        Bench b; b.bank.samples = {tone(200, 2, 7)};
        b.send(D::On); b.run(96); b.send(D::Motor, 1); b.run(9600);
        b.send(D::Cut, 1); b.run(960);
        check(b.deck.place() > 0 && b.deck.turning(), "it runs on under the cut");
        b.send(D::Off);
        if (b.deck.active()) b.run(960);  // as the engine does: an empty deck isn't rendered
        check(!b.deck.active() && b.deck.place() == -1 && !b.deck.turning(), "taken off under the cut, the deck says it is empty");
    }
    {   // Banks
        Bench b; b.bank.samples = {tone(200, 2, 7), tone(500, 2, 8)};
        b.send(D::On, 0, 0, 1); b.run(96); b.send(D::Motor, 1); b.run(9600);
        SampleBank other; other.samples = {b.bank.samples[1]};
        const auto at = b.deck.place();
        float buf[kBurst * 2] = {};
        b.deck.render(&other, buf, kBurst);
        check(b.deck.place() > at, "a knob on a pad, a new bank, and it plays on");
        const auto from = b.out.size();
        b.run(960);
        b.send(D::On, 0, 0, 0);
        check(!b.deck.readyForInput(&b.bank) && b.deck.track() == 8, "the old track keeps its fade before controls reach the replacement");
        b.run(kBurst);
        check(b.deck.readyForInput(&b.bank) && b.deck.track() == 7, "the replacement is routed before its first burst");
        b.send(D::Motor, 1);
        b.run(9600);
        check(std::fabs(pitch(b.out, b.out.size() - 4800, b.out.size()) - 200) < 2, "another pad takes its place");
        check(steepest(b.out, from + 200) < 0.5 * 2 * kPi * 500 / kSr * 1.2, "without a click");
        SampleBank none;
        b.deck.render(&none, buf, kBurst);
        check(b.deck.place() == -1 && !b.deck.active(), "its pad gone, the deck is empty");
        b.deck.render(nullptr, buf, kBurst); check(b.deck.place() == -1, "with no song too");
    }
    {   // What the fastest pull costs
        Bench b; Sample s = tone(200, 30); s.shape.rate = 4; b.bank.samples = {s};
        b.send(D::On); b.run(96); b.send(D::Grab);
        const auto t0 = std::chrono::steady_clock::now();
        for (int k = 0; k < 500; ++k) { b.send(D::Turn, (k / 50) % 2 ? -6000.f : 6000.f, 8); b.run(384); }
        const double took = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count(), sound = 500 * 384 / kSr;
        check(took < sound * 0.25, "at full tilt it takes " + num(100 * took / sound) + "% of the time there is");
    }
    std::printf("%s\n", failures ? "FAILED" : "ALL OK");
    return failures != 0;
}
