// Exercise the actual stereo effect host with the strongest Punch and Warm
// chains, including overloads, asymmetric channels and silence.
#include "EffectHost.h"
#include "MasteringMeter.h"
#include "MixTone.h"
#include "WavFile.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <memory>
#include <vector>
int main() {
    auto& host = EffectHost::instance();
    host.scan("");
    constexpr float cap = 0.8413952f; // -1.5 dB sample-peak
    constexpr int rate=48000, frames=rate*2;
    int failures=0;
    std::vector<float> input(frames*2);
    for (int i=0;i<frames/2;++i) {
        float pulse=(i%2400 < 20) ? 1.4f : 0.0f;
        input[2*i]=0.6f*std::sin(6.2831853f*70*i/rate)+0.3f*std::sin(6.2831853f*1500*i/rate)+pulse;
        input[2*i+1]=0.3f*std::sin(6.2831853f*120*i/rate)-0.4f*pulse;
    }
    std::vector<float> punch, warm;
    for (bool isWarm:{false,true}) {
        std::vector<std::string> ids={"builtin:paw_eq3","builtin:paw_comp"};
        std::vector<std::vector<float>> params=isWarm
            ? std::vector<std::vector<float>>{{.7f*1.4f,.4f*1.4f,450,-.9f*1.4f},{-15,1+.8f*1.4f,18,160,0}}
            : std::vector<std::vector<float>>{{1.2f*1.4f,-.6f*1.4f,250,.8f*1.4f},{-16,1+1.4f,28,160,0}};
        std::vector<float> mixes={1,1};
        if(isWarm) { ids.push_back("builtin:tap_tubewarmth");params.push_back({1.1f,1.5f});mixes.push_back(.12f*1.4f); }
        ids.push_back("builtin:paw_limiter");params.push_back({-1.5f-(isWarm?3.5f:5.f)*1.4f,-1.5f,100});mixes.push_back(1);
        std::unique_ptr<EffectChain> chain(host.buildChain(ids,params,std::vector<unsigned char>(ids.size(),0),mixes,rate,512));
        if(!chain||chain->unitCount()!=ids.size()) { ++failures; continue; }
        auto out=input;
        for(int pos=0;pos<frames;pos+=257) chain->process(out.data()+pos*2,std::min(257,frames-pos));
        float peak=0; bool ok=true;
        for(float x:out) { if(!std::isfinite(x)) ok=false; peak=std::max(peak,std::fabs(x)); }
        ok=ok && peak<=cap+0.0001f && peak>0.1f;
        std::printf("%s %s strong master: peak %.6f <= %.6f\n",ok?"PASS":"FAIL",isWarm?"Warm":"Punch",peak,cap);
        if(!ok) ++failures;
        (isWarm?warm:punch)=out;
    }
    // The mastering limiter: the waveform between samples holds the ceiling,
    // even on a tone whose samples miss every peak and on noise bursts.
    {
        std::unique_ptr<EffectChain> chain(host.buildChain({"builtin:paw_tplimiter"},{{-13.f,-1.f,100.f}},{0},{1.f},rate,512));
        std::vector<float> hard(frames*2);
        unsigned seed=1;
        for(int i=0;i<frames;++i) {
            seed=seed*1664525u+1013904223u;
            const float noise=(static_cast<int>(seed>>16)-32768)/32768.f;
            const float tone=std::sin(6.2831853f*12000*i/rate+.785398f);
            hard[2*i]=(i/4800)%2 ? .9f*noise : .8f*tone;
            hard[2*i+1]=.5f*tone;
        }
        for(float clip:{0.f,50.f,100.f}) {
            std::unique_ptr<EffectChain> louder(host.buildChain({"builtin:paw_maximizer"},{{12.f,-1.f,clip}},{0},{1.f},rate,512));
            auto out=hard;
            for(int pos=0;pos<frames;pos+=257) louder->process(out.data()+pos*2,std::min(257,frames-pos));
            MasteringMeter meter(rate); meter.add(out.data(),frames);
            const auto m=meter.finish();
            const bool ok=m.truePeakDbtp<=-0.8 && m.truePeakDbtp>-1.6;
            std::printf("%s maximizer, clip %.0f: %.2f dBTP at a -1.0 ceiling\n",ok?"PASS":"FAIL",clip,m.truePeakDbtp);
            if(!ok) ++failures;
        }
        for(int pos=0;pos<frames;pos+=257) chain->process(hard.data()+pos*2,std::min(257,frames-pos));
        MasteringMeter meter(rate); meter.add(hard.data(),frames);
        const auto m=meter.finish();
        const bool ok=m.truePeakDbtp<=-0.8 && m.truePeakDbtp>-1.6;
        std::printf("%s true peak limiter: %.2f dBTP at a -1.0 ceiling (sample peak %.2f)\n",ok?"PASS":"FAIL",m.truePeakDbtp,m.samplePeakDbfs);
        if(!ok) ++failures;
        // Untouched below the threshold: a pure delay.
        std::unique_ptr<EffectChain> idle(host.buildChain({"builtin:paw_tplimiter"},{{0.f,0.f,100.f}},{0},{1.f},rate,512));
        std::vector<float> soft(4096), was; for(int i=0;i<2048;++i) soft[2*i]=soft[2*i+1]=.4f*std::sin(.05f*i);
        was=soft; for(int pos=0;pos<2048;pos+=256) idle->process(soft.data()+pos*2,256);
        float diff=0; for(int i=70;i<2048;++i) diff=std::max(diff,std::fabs(soft[2*i]-was[2*(i-70)]));
        std::printf("%s quiet audio passes unchanged (max diff %.2g)\n",diff<1e-6f?"PASS":"FAIL",diff);
        if(diff>=1e-6f) ++failures;
    }
    // What listenTo hears in a song, against one whose every number is known:
    // pink noise, a tenth of it apart on the two sides, 6 dB louder half way.
    {
        const std::string path="/tmp/va_tone.wav";
        const int n=rate*30;
        std::vector<float> song(n*2);
        unsigned seed=7;
        auto noise=[&]{ seed=seed*1664525u+1013904223u; return (static_cast<int>(seed>>16)-32768)/32768.; };
        double b[2][7]={};
        for(int i=0;i<n;++i) {
            double p[2];
            for(int c=0;c<2;++c) {  // Kellet's filter, within 0.05 dB of pink
                const double w=noise(); double* z=b[c];
                z[0]=.99886*z[0]+w*.0555179; z[1]=.99332*z[1]+w*.0750759; z[2]=.96900*z[2]+w*.1538520; z[3]=.86650*z[3]+w*.3104856; z[4]=.55000*z[4]+w*.5329522; z[5]=-.7616*z[5]-w*.0168980;
                p[c]=z[0]+z[1]+z[2]+z[3]+z[4]+z[5]+z[6]+w*.5362; z[6]=w*.115926;
            }
            const double g=i<n/2?.02:.04;
            song[2*i]=static_cast<float>(g*(p[0]+.1*p[1])); song[2*i+1]=static_cast<float>(g*(p[0]-.1*p[1]));
        }
        WavWriter w; w.open(path,rate,WavWriter::Format::Float32,2); w.writeSamples(reinterpret_cast<const uint8_t*>(song.data()),song.size()*4); w.finalize();
        const MixTone t=listenTo(path);
        MasteringMeter meter(rate); meter.add(song.data(),n);
        const auto m=meter.finish();
        double lo=1e9,hi=-1e9; for(int k=1;k<MixTone::kBands-1;++k) { lo=std::min<double>(lo,t.bandDb[k]); hi=std::max<double>(hi,t.bandDb[k]); }
        auto say=[&](bool ok,const char* what,double a,double c) { std::printf("%s ",ok?"PASS":"FAIL"); std::printf(what,a,c); std::printf("\n"); if(!ok) ++failures; };
        say(t.error.empty()&&std::fabs(t.lufs-m.integratedLufs)<.05,"a song's loudness is the meter's: %.2f and %.2f LUFS",t.lufs,m.integratedLufs);
        say(hi-lo<1.0,"pink noise has as much in every band: from %.1f to %.1f dB",lo,hi);
        say(std::fabs(t.sideDb+20)<.4,"sides a tenth of the middle read %.1f dB",t.sideDb,0);
        say(t.stretches.size()==10&&std::fabs(t.stretches[8].lufs-t.stretches[2].lufs-6.02)<.3,"%.0f stretches of three seconds, the later ones %.1f dB louder",t.stretches.size(),t.stretches[8].lufs-t.stretches[2].lufs);
        std::fill(song.begin(),song.end(),0.f);
        WavWriter q; q.open(path,rate,WavWriter::Format::Float32,2); q.writeSamples(reinterpret_cast<const uint8_t*>(song.data()),song.size()*4); q.finalize();
        say(!listenTo(path).error.empty(),"silence is nothing to go by",0,0);
        std::remove(path.c_str());
    }
    bool distinct=!punch.empty()&&!warm.empty()&&punch!=warm;
    std::printf("%s mastering profiles produce distinct samples\n",distinct?"PASS":"FAIL");
    return failures||!distinct ? 1:0;
}
