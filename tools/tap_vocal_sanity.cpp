// Real integration tests through the same host used by Android and mixdown.
#include "EffectHost.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <memory>
#include <vector>

namespace {
constexpr int rate = 48000;
constexpr float pi = 3.14159265358979323846f;
int failed = 0;
void check(bool ok, const char* msg) {
    std::printf("%s  %s\n", ok ? "PASS" : "FAIL", msg);
    if (!ok) ++failed;
}
std::vector<float> tone(float hz, float amp, bool leftOnly = false) {
    std::vector<float> out(rate * 2);
    for (int i = 0; i < rate; ++i) {
        float v = amp * std::sin(2 * pi * hz * i / rate);
        out[2*i] = v;
        out[2*i+1] = leftOnly ? 0.0f : v;
    }
    return out;
}
float rms(const std::vector<float>& v, int channel) {
    double sum = 0;
    for (int i = rate/2; i < rate; ++i) sum += v[2*i+channel] * v[2*i+channel];
    return static_cast<float>(std::sqrt(sum / (rate/2)));
}
bool bounded(const std::vector<float>& v) {
    for (float x : v) if (!std::isfinite(x) || std::fabs(x) > 16.0f) return false;
    return true;
}
bool process(EffectHost& host, const char* id, std::vector<float>& buf,
             const std::vector<float>& params, bool bypass = false) {
    std::unique_ptr<EffectChain> chain(host.buildChain({id}, {params}, {static_cast<unsigned char>(bypass ? 1 : 0)}, {1.0f}, rate, 512));
    if (!chain || chain->unitCount() != 1) return false;
    for (int off=0; off<static_cast<int>(buf.size()/2); off+=137) {
        int n=std::min(137, static_cast<int>(buf.size()/2)-off);
        chain->process(buf.data()+2*off,n);
    }
    return true;
}
}

int main() {
    auto& host = EffectHost::instance();
    host.scan("");
    const auto* d = host.find("builtin:tap_deesser");
    const auto* w = host.find("builtin:tap_tubewarmth");
    check(d && !d->stereo && d->controls.size() == 4, "TAP DeEsser registered through actual host");
    check(w && !w->stereo && w->controls.size() == 2, "TAP TubeWarmth registered through actual host");
    if (!d || !w) return 1;
    const std::vector<float> deess = {-25.0f, 6000.0f, 0.0f, 0.0f};
    const std::vector<float> warmth = {2.0f, 0.0f};

    auto low=tone(300,0.45f), high=tone(9000,0.45f,true);
    float lowBefore=rms(low,0), highBefore=rms(high,0);
    check(process(host, "builtin:tap_deesser",low,deess) && bounded(low), "de-esser low tone finite");
    check(process(host, "builtin:tap_deesser",high,deess) && bounded(high), "de-esser sibilance tone finite");
    float lowRatio=rms(low,0)/lowBefore, highRatio=rms(high,0)/highBefore;
    std::printf("de-esser low ratio %.3f high ratio %.3f\n",lowRatio,highRatio);
    check(lowRatio > .9f && highRatio < .8f, "de-esser targets high frequencies and preserves low tone");
    // 2:1 over a threshold that is a level: this much over, half of it off.
    for (float over : {-6.0f, 4.0f, 8.0f, 16.0f}) {
        auto s = tone(10000, std::pow(10.0f, (-30.0f + over) / 20.0f));
        const float before = rms(s, 0);
        process(host, "builtin:tap_deesser", s, {-30.0f, 6300.0f, 0.0f, 0.0f});
        const float off = -20.0f * std::log10(rms(s, 0) / before), want = std::max(0.0f, over / 2);
        std::printf("de-esser %+.0f dB over: %.1f dB off\n", over, off);
        check(std::fabs(off - want) < 1.0f, "de-esser takes off half of what is over");
    }
    // What the screen shows is what is done.
    {
        std::unique_ptr<EffectChain> chain(host.buildChain({"builtin:paw_comp", "builtin:tap_deesser"},
            {{-30.0f, 4.0f, 5.0f, 100.0f, 0.0f}, {-30.0f, 6300.0f, 0.0f, 0.0f}}, {0, 0}, {1.0f, 1.0f}, rate, 512));
        auto s = tone(440, 0.1f);
        for (int off = 0; off < rate / 2; off += 128) chain->process(s.data() + 2 * off, 128);
        std::printf("holding: comp %.2f, de-esser %.2f\n", chain->readout(0, 0), chain->readout(1, 0));
        check(std::fabs(chain->readout(0, 0) - 7.5f) < 0.6f, "the compressor says how far it turns down");
        check(chain->readout(1, 0) < 0.05f, "the de-esser says it is leaving a low note alone");
        auto quiet = tone(440, 0.001f);
        for (int off = 0; off < rate; off += 128) chain->process(quiet.data() + 2 * (off % (rate - 128)), 128);
        check(chain->readout(0, 0) < 0.05f, "and nothing for a quiet one");
    }
    check(rms(high,1) < 1e-6f, "dual mono de-esser preserves silent right channel");

    auto dry=tone(440,.45f,true), wet=dry;
    check(process(host,"builtin:tap_tubewarmth",wet,warmth)&&bounded(wet),"tube warmth finite on full host");
    float diff=0;
    for(size_t i=0;i<wet.size();++i) diff=std::max(diff,std::fabs(wet[i]-dry[i]));
    check(diff>.005f,"tube warmth changes the signal");
    check(rms(wet,1)<1e-5f,"dual mono tube warmth preserves silent right channel");
    auto bypassed=dry;
    check(process(host,"builtin:tap_tubewarmth",bypassed,warmth,true)&&bypassed==dry,"bypassed warmth is bit-exact dry");
    bypassed=dry;
    check(process(host,"builtin:tap_deesser",bypassed,deess,true)&&bypassed==dry,"bypassed de-esser is bit-exact dry");

    for (const char* id : {"builtin:tap_deesser","builtin:tap_tubewarmth"}) {
        std::vector<float> burst = tone(1234,1.0f);
        std::fill(burst.begin()+rate/2,burst.end(),0.0f);
        bool ok = process(host,id,burst,id==std::string("builtin:tap_deesser")?deess:warmth);
        check(ok&&bounded(burst),"burst followed by silence remains finite and bounded");
    }
    std::printf("TAP vocal host tests: %s\n",failed ? "FAILED" : "ALL PASS");
    return failed ? 1 : 0;
}
