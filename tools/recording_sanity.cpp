// The parts of recording that can be proven without a phone: clip gain, takes
// on a full disk, the latency measurement, and what an export refuses.
#include "EffectHost.h"
#include "LatencyProbe.h"
#include "Mixdown.h"
#include "Timeline.h"
#include "WavFile.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <memory>
#include <random>
#include <string>
#include <vector>
#include <unistd.h>

namespace {
int checks = 0, failures = 0;
void check(bool ok, const char* name) {
    ++checks;
    if (!ok) ++failures;
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", name);
}
constexpr int kRate = 48000;

bool writeTake(const std::string& path, const std::vector<int16_t>& mono) {
    WavWriter w;
    if (!w.open(path, kRate, WavWriter::Format::I16, 1)) return false;
    w.writeSamples(reinterpret_cast<const uint8_t*>(mono.data()), mono.size() * 2);
    return w.finalize();
}
bool exists(const std::string& p) {
    if (FILE* f = std::fopen(p.c_str(), "rb")) { std::fclose(f); return true; }
    return false;
}
ClipRef clip(const std::string& path, int64_t src, int64_t len, int64_t at) {
    ClipRef c;
    c.path = path; c.srcStart = src; c.length = len; c.timelineStart = at;
    return c;
}

// The room between speaker and mic: delay, loss, an echo louder than the
// direct sound, and noise.
int roundTrip(int delay, float gain, float echo, float noise, int in, int out) {
    LatencyProbe probe;
    if (!probe.start(kRate, 10)) return -2;
    std::vector<float> air(kRate * 8, 0.0f);
    std::mt19937 rng(3);
    std::normal_distribution<float> n(0, 1);
    std::vector<float> o(out * 2), i(in * 2);
    int op = 0, ip = 0;
    while (probe.state() == LatencyProbe::kRunning && op + out + 2000 < (int)air.size()) {
        std::fill(o.begin(), o.end(), 0.0f);
        // The input of a burst was heard before its output is played.
        for (int f = 0; f < in; ++f) {
            float v = noise * n(rng);
            if (ip + f >= delay) v += gain * air[ip + f - delay];
            if (ip + f >= delay + 700) v += echo * air[ip + f - delay - 700];
            i[2 * f] = i[2 * f + 1] = v;
        }
        ip += in;
        probe.process(o.data(), out, i.data(), in);
        for (int f = 0; f < out; ++f) air[op + f] = o[2 * f];
        op += out;
    }
    return probe.analyze();
}
}  // namespace

int main() {
    const std::string take = "/tmp/va_rec_take.wav", out = "/tmp/va_rec_out.wav";
    std::vector<int16_t> samples(kRate * 2);
    for (size_t k = 0; k < samples.size(); ++k)
        samples[k] = static_cast<int16_t>(9000 * std::sin(2 * M_PI * 220 * k / kRate));
    check(writeTake(take, samples), "take written");

    {   // Clip gain scales what plays and nothing else.
        TimelineRenderer r;
        std::vector<float> a(2000), b(2000);
        ClipRef c = clip(take, 100, 48000, 0);
        r.render({c}, 0, 1000, a.data());
        c.gain = 6.3095734f;
        r.render({c}, 0, 1000, b.data());
        bool ok = true;
        float peak = 0;
        for (size_t k = 0; k < a.size(); ++k) {
            ok = ok && std::fabs(b[k] - a[k] * c.gain) < 1e-6f;
            peak = std::max(peak, std::fabs(b[k]));
        }
        check(ok && peak > 1.0f, "+16 dB on a clip stays linear above full scale instead of clipping");
        c.fadeIn = 480;
        r.render({c}, 0, 1000, b.data());
        check(b[0] == 0.0f && std::fabs(b[1998] - a[1998] * c.gain) < 1e-6f, "gain works with fades");
    }

    {   // Cycle recording: one continuous file, passes are windows into it.
        // Loop [1 s, 1.5 s), started at 0.75 s.
        std::vector<int16_t> ramp(kRate * 2);
        for (size_t k = 0; k < ramp.size(); ++k) ramp[k] = static_cast<int16_t>(k % 30000);
        const std::string cyc = "/tmp/va_rec_cycle.wav";
        writeTake(cyc, ramp);
        TimelineRenderer r;
        std::vector<float> buf(20);
        const int64_t s0 = 36000, ls = 48000, le = 72000, L = le - ls;
        const int64_t first = le - s0;
        std::vector<ClipRef> passes = {clip(cyc, 0, first, s0), clip(cyc, first, L, ls),
                                       clip(cyc, first + L, 12000, ls)};
        const int64_t in = TimelineRenderer::kCutFadeFrames;
        r.render({passes[1]}, ls + in, 10, buf.data());
        check(std::fabs(buf[0] * 32768 - ramp[first + in]) < 1, "second pass starts where the first wrapped");
        std::remove(cyc.c_str());
    }

    {   // Disk full.
        WavWriter w;
        const bool opened = w.open("/dev/full", kRate, WavWriter::Format::I16, 1);
        if (opened) w.writeSamples(reinterpret_cast<const uint8_t*>(samples.data()), samples.size() * 2);
        check(opened && !w.finalize(), "a full disk is reported when the take is finalized");
        // A file cut short reads as exactly as long as it is.
        const std::string cut = "/tmp/va_rec_cut.wav";
        writeTake(cut, samples);
        check(truncate(cut.c_str(), 44 + 2 * 1000) == 0, "take cut to 1000 frames");
        WavReader r;
        std::string err;
        check(r.open(cut, err) && r.frames() == 1000, "a cut take measures its real length");
        std::remove(cut.c_str());
    }

    {   // Latency.
        check(std::abs(roundTrip(480, 0.3f, 0, 0.001f, 192, 192) - 480) <= 1, "10 ms round trip");
        check(std::abs(roundTrip(1733, 0.05f, 0, 0.004f, 96, 96) - 1733) <= 2, "36 ms, quiet and noisy");
        check(std::abs(roundTrip(1200, 0.2f, 0.22f, 0.002f, 192, 192) - 1200) <= 2, "louder echo does not win");
        check(std::abs(roundTrip(12000, 0.2f, 0, 0.002f, 240, 240) - 12000) <= 2, "250 ms, a Bluetooth route");
        check(roundTrip(480, 0.0f, 0, 0.01f, 192, 192) == -1, "nothing heard gives no number");
        LatencyProbe p;
        p.beginBurst(5);
        check(p.start(kRate, 5), "test starts");
        check(!p.start(kRate, 5), "a running test is not restarted");
        p.cancel();
        check(p.state() == LatencyProbe::kIdle && !p.start(kRate, 6), "buffers rest after a cancel");
        check(p.start(kRate, 9), "and are free two bursts later");
    }

    EffectHost::instance().scan("");
    MixdownTrack master;
    master.id = -1;
    MixdownTrack t;
    t.id = 1;
    t.name = "Lead";
    t.clips = {clip(take, 0, 48000, 0)};
    auto render = [&](const MixdownTrack& track, const MixdownOptions& o = {}) {
        std::remove(out.c_str());
        return renderMixdown({track}, master, {}, {}, kRate, out, o);
    };
    {   // Exports refuse holes and never leave a half file.
        check(render(t).empty() && exists(out), "a whole song exports");
        MixdownTrack bad = t;
        bad.clips.push_back(clip("/tmp/va_gone.wav", 0, 100, 0));
        check(render(bad) == "A recording is missing on Lead" && !exists(out), "a missing take stops the export and names the track");
        bad.mute = true;
        check(renderMixdown({t, bad}, master, {}, {}, kRate, out).empty(), "a missing take on a muted track does not");
        bad = t;
        bad.clips[0].length = 48000 * 9;
        check(!render(bad).empty() && !exists(out), "a clip past its recording stops the export");
        bad = t;
        bad.effectIds = {"builtin:nope"};
        bad.effectValues = {{}};
        bad.effectBypasses = {0};
        bad.effectMixes = {1};
        check(render(bad) == "An effect is missing on Lead", "a missing effect stops the export");
        MixdownOptions stop;
        int calls = 0;
        stop.cancelled = [&] { return ++calls > 6; };
        check(render(t, stop) == kMixdownCancelled && !exists(out) && !exists(out + ".part"), "cancel leaves nothing behind");
        MixdownOptions wide;
        float last = 0;
        bool rising = true;
        wide.format = WavWriter::Format::I24Packed;
        wide.progress = [&](float f) { rising = rising && f >= last; last = f; };
        check(render(t, wide).empty() && rising && last == 1.0f, "progress rises to the end");
        WavReader a;
        std::string err;
        std::vector<float> x(2 * 1000), y(2 * 1000);
        TimelineRenderer r;
        r.render(t.clips, 5000, 1000, x.data());
        check(a.open(out, err) && a.readFrames(5000, 1000, y.data(), 2) == 1000, "24-bit export opens");
        float diff = 0;
        for (size_t k = 0; k < x.size(); ++k) diff = std::max(diff, std::fabs(x[k] - y[k]));
        check(diff < 3e-7f, "24-bit export holds the mix to the last bit");
    }
    {   // Tails.
        check(render(t).empty(), "dry");
        WavReader a;
        std::string err;
        a.open(out, err);
        check(a.frames() == 48000 + kRate, "a dry song keeps the one second tail");
        MixdownTrack echo = t;
        echo.effectIds = {"builtin:paw_delay"};
        echo.effectValues = {{700.0f, 70.0f, 60.0f}};
        echo.effectBypasses = {0};
        echo.effectMixes = {1};
        check(render(echo).empty(), "echo");
        WavReader b;
        b.open(out, err);
        std::vector<float> end(2 * 2400);
        b.readFrames(b.frames() - 2400, 2400, end.data(), 2);
        float peak = 0;
        for (float v : end) peak = std::max(peak, std::fabs(v));
        std::printf("      echo tail: %.1f s, ends at %.5f\n", double(b.frames() - 48000) / kRate, peak);
        check(b.frames() > 48000 + 3 * kRate && b.frames() <= 48000 + 12 * kRate && peak < 0.001f, "an echo rings out instead of being cut at one second");
        // A stem of the dry track beside the echo's: as long, and the same sound.
        MixdownOptions same;
        same.exactFrames = b.frames();
        std::vector<float> dry(2 * 48000), stem(2 * 48000);
        a.close();
        render(t);
        a.open(out, err);
        a.readFrames(0, 48000, dry.data(), 2);
        check(render(t, same).empty(), "a stem of a fixed length");
        WavReader d;
        d.open(out, err);
        d.readFrames(0, 48000, stem.data(), 2);
        d.readFrames(d.frames() - 2400, 2400, end.data(), 2);
        check(d.frames() == same.exactFrames && dry == stem &&
              std::all_of(end.begin(), end.end(), [](float v) { return v == 0.0f; }), "is exactly that long, unchanged, silent to the end");
        same.exactFrames = 20000;
        check(!render(t, same).empty(), "a length that would cut the song is refused");
    }
    {   // Gain effect.
        std::unique_ptr<EffectChain> c(EffectHost::instance().buildChain({"builtin:paw_gain"}, {{6.0206f}}, {0}, {1}, kRate, 512));
        std::vector<float> b(1024, 0.25f);
        c->process(b.data(), 512);
        check(std::fabs(b[1000] - 0.5f) < 1e-4f, "+6 dB gain doubles");
    }
    std::remove(take.c_str());
    std::remove(out.c_str());
    std::printf("%d recording checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
