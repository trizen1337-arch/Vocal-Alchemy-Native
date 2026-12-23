// Deterministic audio fixtures, no third-party audio media.
// 1 kHz stereo -23 dBFS is the EBU Tech 3341 reference signal.
#include "MasteringMeter.h"
#include "Mixdown.h"
#include "WavFile.h"
#include "EffectHost.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <limits>
#include <vector>
#include <string>
namespace {
constexpr int rate = 48000;
constexpr double pi=3.14159265358979323846;
int fail=0, checks=0;
void test(bool pass, const char* name) {
    ++checks; if(!pass) ++fail; std::printf("%s %s\n",pass?"PASS":"FAIL",name);
}
bool near(double a,double b,double tol) { return std::isfinite(a) && std::abs(a-b)<=tol; }
std::vector<float> sine(int frames,double hz,double amplitude,double phase=0,bool leftOnly=false) {
    std::vector<float> out(frames*2);
    for(int i=0;i<frames;++i) {
        float value=amplitude*std::sin(2*pi*hz*i/rate+phase);
        out[i*2]=value; out[i*2+1]=leftOnly?0:value;
    }
    return out;
}
MasteringMeasurement measure(const std::vector<float>& data,size_t n=4096) {
    MasteringMeter meter(rate);
    for(size_t pos=0;pos<data.size()/2;pos+=n)
        if(!meter.add(data.data()+2*pos,std::min(n,data.size()/2-pos))) break;
    return meter.finish();
}
}
int main(){
    const auto tone=sine(rate*20,1000,std::pow(10.,-23./20.));
    auto a=measure(tone), b=measure(tone,257);
    std::printf("Reference tone: %.3f LUFS %.3f dBFS %.3f dBTP\n",a.integratedLufs,a.samplePeakDbfs,a.truePeakDbtp);
    test(a.error.empty()&&near(a.integratedLufs,-23,.15),"EBU 1 kHz stereo -23 dBFS measures -23 LUFS");
    test(near(a.samplePeakDbfs,-23,.01)&&near(a.truePeakDbtp,-23,.20),"reference sample and true peak");
    test(near(a.integratedLufs,b.integratedLufs,.001)&&near(a.truePeakDbtp,b.truePeakDbtp,.001),"chunk-boundary invariance");
    auto quiet=measure(sine(rate*20,1000,0.5*std::pow(10.,-23./20.)));
    test(near(quiet.integratedLufs-a.integratedLufs,-6.0206,.15),"halving gain changes integrated loudness by -6 dB");
    auto left=measure(sine(rate*20,1000,std::pow(10.,-23./20.),0,true));
    test(near(left.integratedLufs-a.integratedLufs,-3.0103,.15),"single active channel is -3 LU relative to stereo");
    auto gated=tone;
    auto silence=std::vector<float>(rate*20*2,0);
    gated.insert(gated.end(),silence.begin(),silence.end());
    auto gate=measure(gated);
    test(near(gate.integratedLufs,a.integratedLufs,.15),"silence is excluded by integrated gate");
    auto silent=measure(silence);
    test(silent.error.empty()&&!std::isfinite(silent.integratedLufs)&&!std::isfinite(silent.truePeakDbtp),"silent mix uses undefined loudness and peak");
    test(silent.toJson().find("\"lufs\":null")!=std::string::npos,"silence serializes as JSON null");
    auto below=measure(sine(rate*4,1000,std::pow(10.,-90./20.)));
    test(!std::isfinite(below.integratedLufs)&&near(below.samplePeakDbfs,-90,.01),"below absolute gate retains sample peak");
    // Quarter sample-rate phase-offset tone has hidden intersample peaks.
    auto interTone=sine(rate*3,12000,1.0,pi/4);
    // Fade the edges to isolate intersample peak rather than discontinuity ringing.
    for(int i=0;i<rate*3;++i) {
        float envelope=std::min(1.f,std::min(i,rate*3-1-i)/960.f);
        interTone[i*2]*=envelope; interTone[i*2+1]*=envelope;
    }
    auto inter=measure(interTone);
    std::printf("Intersample tone: %.3f dBFS %.3f dBTP\n",inter.samplePeakDbfs,inter.truePeakDbtp);
    test(near(inter.samplePeakDbfs,-3.0103,.02)&&inter.truePeakDbtp>inter.samplePeakDbfs+2.0&&near(inter.truePeakDbtp,0,.4),"4x FIR detects intersample peaks");
    auto bad=tone; bad[55]=std::numeric_limits<float>::quiet_NaN();
    test(!measure(bad).error.empty(),"nonfinite signal fails instead of bogus metrics");
    auto over=measure(sine(rate*4,1000,1.2));
    test(over.clippedSamples>0&&over.samplePeakDbfs>0,"pre-PCM overload measured and counted");
    MasteringMeter empty(rate);
    test(!empty.finish().error.empty(),"empty analysis refused");
    MasteringMeter ended(rate);
    ended.add(tone.data(),rate);
    auto once=ended.finish(); auto twice=ended.finish();
    test(once.frames==twice.frames&&near(once.truePeakDbtp,twice.truePeakDbtp,.00001)&&!ended.add(tone.data(),1),"finish idempotent and cannot append after finish");

    // Real mixdown path: create an independent float take, compare analysis
    // with its actual written WAV for a nonclipping output and check clipping
    // is still visible to analysis before PCM quantization.
    const std::string path="/tmp/va-loudness-fixture.wav", out="/tmp/va-loudness-bounce.wav";
    WavWriter w; bool ok=w.open(path,rate,WavWriter::Format::Float32,2);
    if(ok){w.writeSamples(reinterpret_cast<const uint8_t*>(tone.data()),tone.size()*sizeof(float));ok=w.finalize();}
    test(ok,"float fixture written");
    MixdownTrack track; track.id=1; track.clips.push_back({path,0,rate*20,0,0,0});
    MixdownTrack master; master.id=-1;
    EffectHost::instance().scan("");
    auto full=measureMixdown({track},master,{}, {},rate);
    test(full.error.empty()&&near(full.integratedLufs,a.integratedLufs,.15)&&full.frames==rate*21,"shared render measures entire timeline plus effect tail");
    test(renderMixdown({track},master,{}, {},rate,out).empty(),"shared render exports WAV");
    WavReader reader; std::string err;
    bool opened=reader.open(out,err);
    MasteringMeter bounce(rate);
    std::vector<float> buf(8192);
    if(opened) for(int64_t pos=0;pos<reader.frames();pos+=4096) {
        auto n=reader.readFrames(pos,4096,buf.data(),2); if(n>0) bounce.add(buf.data(),n);
    }
    auto measuredBounce=bounce.finish();
    test(opened&&near(measuredBounce.integratedLufs,full.integratedLufs,.15)&&near(measuredBounce.samplePeakDbfs,full.samplePeakDbfs,.03),"analysis agrees with actual unclipped WAV export");
    auto half=master;half.gain=.5f;
    auto turned=measureMixdown({track},half,{}, {},rate);
    test(turned.error.empty()&&near(turned.integratedLufs-full.integratedLufs,-6.0206,.15),"analysis includes master fader");
    auto muted=master;muted.mute=true;
    auto muteMeasure=measureMixdown({track},muted,{}, {},rate);
    test(muteMeasure.error.empty()&&!std::isfinite(muteMeasure.integratedLufs),"analysis honors master mute");
    auto excessive=master; excessive.gain=20;
    auto clip=measureMixdown({track},excessive,{}, {},rate);
    test(clip.error.empty()&&clip.samplePeakDbfs>0&&clip.clippedSamples>0,"mixdown measurement sees overload before WAV clamp");
    auto invalid=track;invalid.clips.front().path="/tmp/va-does-not-exist.wav";
    test(!measureMixdown({invalid},master,{}, {},rate).error.empty(),"missing take cannot masquerade as quiet audio");
    auto unavailable=master;unavailable.effectIds={"builtin:invalid"};
    test(!measureMixdown({track},unavailable,{}, {},rate).error.empty(),"missing plugin cannot masquerade as valid audio");
    auto limiter=master;
    limiter.effectIds={"builtin:paw_limiter"};
    limiter.effectValues={{-6.f,-1.5f,100.f}};
    limiter.effectBypasses={0}; limiter.effectMixes={1};
    auto limited=measureMixdown({track},limiter,{}, {},rate);
    test(limited.error.empty()&&limited.integratedLufs>full.integratedLufs+3.f,"actual master effect is included in measurement");
    auto solo=track;solo.solo=true;
    auto other=track;other.id=2;
    auto soloMeasure=measureMixdown({solo,other},master,{}, {},rate);
    test(soloMeasure.error.empty()&&near(soloMeasure.integratedLufs,full.integratedLufs,.001),"analysis honors solo");
    int callbacks=0;
    auto cancelled=measureMixdown({track},master,{}, {},rate,[&](){return ++callbacks>=5;});
    test(cancelled.error=="analysis cancelled"&&cancelled.frames<rate*21,"cancellation aborts during the render without a fake result");
    std::remove(path.c_str());std::remove(out.c_str());
    std::printf("%d loudness checks: %d passed, %d failed\n",checks,checks-fail,fail);
    return fail?1:0;
}
