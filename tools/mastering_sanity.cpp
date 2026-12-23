// Exercise the actual stereo effect host with the strongest Punch and Warm
// chains, including overloads, asymmetric channels and silence.
#include "EffectHost.h"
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
    bool distinct=!punch.empty()&&!warm.empty()&&punch!=warm;
    std::printf("%s mastering profiles produce distinct samples\n",distinct?"PASS":"FAIL");
    return failures||!distinct ? 1:0;
}
