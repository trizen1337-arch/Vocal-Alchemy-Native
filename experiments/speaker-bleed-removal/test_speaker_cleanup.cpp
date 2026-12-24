// SPDX-License-Identifier: GPL-3.0-or-later
#include "speaker_cleanup.h"
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <vector>

using namespace va::speaker;
using Samples=std::vector<float>;
constexpr double kPi=3.14159265358979323846;
constexpr std::size_t kCal=4*kRate;
constexpr std::size_t kLen=12*kRate;
constexpr int kD=1637;
static int failures=0;
void test(const char* name,bool pass) {
    if(!pass) ++failures;
    std::cout<<(pass?"PASS ":"FAIL ")<<name<<"\n";
}
struct Rng {
    uint32_t s=0xa9283612;
    float next() {s^=s<<13;s^=s>>17;s^=s<<5; return (s/4294967295.f)*2.f-1.f;}
};
double energy(const Samples& x,std::size_t a,std::size_t b) {
    double n=0;
    for(std::size_t i=a;i<b;++i) n+=double(x[i])*x[i];
    return n;
}
double err(const Samples& x,const Samples& y,std::size_t a,std::size_t b) {
    double n=0;
    for(std::size_t i=a;i<b;++i) {double d=x[i]-y[i];n+=d*d;}
    return n;
}
double dot(const Samples& x,const Samples& y,std::size_t a,std::size_t b) {
    double n=0;
    for(std::size_t i=a;i<b;++i) n+=double(x[i])*y[i];
    return n;
}
double db(double a,double b) {return 10*std::log10((a+1e-12)/(b+1e-12));}
struct Fixture {Samples ref,voice,echo,mic;};
Fixture make(bool changing=false,bool stereo=false, bool nonlinear=false, bool lowHeavy=false, bool move=false) {
    Fixture f{Samples(kLen*(stereo?2:1)),Samples(kLen),Samples(kLen),Samples(kLen)};
    Rng rng;
    for(auto& x:f.ref) x=.22f*rng.next(); // deterministic broadband diagnostic probe
    if(lowHeavy) {
        // A low-heavy nonmusical test signal exercises residual bass bleed,
        // not only easy white-noise correlations.
        float low=0;
        for(auto& x:f.ref) {
            low=.92f*low+.08f*x;
            x=.35f*x+3.f*low;
        }
    }
    if(stereo) for(std::size_t n=0;n<kLen;++n) f.ref[n*2+1]*=.75f;
    for(std::size_t n=kCal;n<kLen;++n) {
        // Nonmusical synthetic speech-like diagnostic: variable voiced fundamental,
        // formant-shaped harmonics, bursts of high-frequency noise and breath
        // gaps. Not an artificial performance or melody.
        double t=(n-kCal)/double(kRate);
        double pulse=std::max(0.,sin(2*kPi*3.7*t));
        double phase=2*kPi*(183*t+1.8*sin(2*kPi*.8*t));
        f.voice[n]=float((.12*sin(phase)+.08*sin(3*phase)+.04*sin(7*phase)+.012*rng.next())*pulse);
    }
    for(std::size_t i=0;i<kLen;++i) {
        auto tap=[&](int lag,int ch) { return i>=std::size_t(lag)?f.ref[(i-lag)*(stereo?2:1)+ch]:0.f; };
        float gain=changing&&i>7*kRate?0.48f:1.f;
        int d=kD+(move&&i>7*kRate?31:0);
        float l=.68f*tap(d,0)+.25f*tap(d+83,0)-.18f*tap(d+297,0)+.08f*tap(d+873,0);
        if(stereo) l+=.31f*tap(kD+50,1)-.15f*tap(kD+481,1);
        f.echo[i]=gain*l;
        if(nonlinear) f.echo[i]=0.16f*std::tanh(f.echo[i]/.16f);
        f.mic[i]=f.voice[i]+f.echo[i];
    }
    return f;
}
void run(const char* label,bool changing=false,bool stereo=false,bool nonlinear=false,bool lowHeavy=false,bool move=false,bool speex=false) {
    auto f=make(changing,stereo,nonlinear,lowHeavy,move);
    const auto raw=f.mic,reference=f.ref;
    Samples cleaned(kLen);
    Config c;c.calibrationFrames=kCal;
    if(speex)c.backend=Backend::SpeexAdaptive;
    auto start=std::chrono::steady_clock::now();
    const auto r=clean(f.mic.data(),f.ref.data(),stereo?2:1,kLen,kLen,cleaned.data(),cleaned.size(),c);
    const double wall=std::chrono::duration<double>(std::chrono::steady_clock::now()-start).count();
    double far=energy(f.echo,kCal,kLen), residual=err(cleaned,f.voice,kCal,kLen);
    double voiceGain=dot(cleaned,f.voice,kCal,kLen)/energy(f.voice,kCal,kLen);
    double corr=dot(cleaned,f.voice,kCal,kLen)/std::sqrt(energy(cleaned,kCal,kLen)*energy(f.voice,kCal,kLen));
    std::cout<<label<<" outcome="<<int(r.outcome)<<" reason="<<r.reason
             <<" delay="<<r.measuredDelayFrames<<" correlation="<<r.correlation
             <<" calibration="<<r.calibrationReductionDb<<"dB residual="<<db(far,residual)
             <<"dB voiceGain="<<voiceGain<<" voiceCorr="<<corr<<" wall="<<wall<<"s (12s input)\n";
    test("calibrated preview returned",r.outcome==Outcome::Cleaned);
    test("known delay within 2 frames",std::abs(r.measuredDelayFrames-kD)<=2);
    test("raw and actual playback reference untouched",f.mic==raw&&f.ref==reference);
    test("12s exactly preserved",cleaned.size()==kLen);
    test("reduced residual leakage + distortion during vocal",db(far,residual)>(nonlinear||move||lowHeavy?5:10));
    test("voice gain preserved within 15%",std::abs(voiceGain-1)<.15);
    test("voice waveform correlation > .90",corr>.90);
    test("finite outputs",std::all_of(cleaned.begin(),cleaned.end(),[](float x){return std::isfinite(x);}));
}

int main(){
    run("static mono");
    run("changing speaker level",true);
    run("independent stereo playback",false,true);
    run("nonlinear speaker distortion",false,false,true);
    run("low-heavy diagnostic",false,false,false,true);
    run("moving acoustic path",false,false,false,false,true);
    run("Speex adaptive comparison: static mono",false,false,false,false,false,true);
    run("Speex adaptive comparison: changing gain",true,false,false,false,false,true);
    run("Speex adaptive comparison: stereo",false,true,false,false,false,true);
    run("Speex adaptive comparison: nonlinear",false,false,true,false,false,true);
    auto f=make(); Samples out(kLen);
    Config c;c.calibrationFrames=kCal;
    std::fill(f.ref.begin(),f.ref.end(),0);
    test("zero reference exact dry bypass",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::RawBypass&&out==f.mic);
    f=make(); f.mic[0]=1;
    test("clipped recording exact dry bypass",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::RawBypass&&out==f.mic);
    f=make(); c.strength=0;
    test("zero strength exact dry bypass",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::RawBypass&&out==f.mic);
    c.strength=1; c.calibrationFrames=1;
    test("too short calibration exact dry fallback",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::RawBypass&&out==f.mic);
    c.calibrationFrames=kCal; std::fill(f.mic.begin(),f.mic.begin()+kCal,0);
    test("uncertain delay exact dry fallback",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::RawBypass&&out==f.mic);
    // A continuous periodic diagnostic tone has many equally plausible
    // delay alignments. Avoid a false confidence claim.
    for(std::size_t n=0;n<kLen;++n) f.ref[n]=.2f*std::sin(2*kPi*400*n/kRate);
    for(std::size_t n=0;n<kLen;++n) f.mic[n]=n>=kD?.5f*f.ref[n-kD]:0.f;
    test("ambiguous periodic calibration refuses guessed delay",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::RawBypass&&out==f.mic);
    f=make();
    test("cancelled exact dry fallback",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c,[]{return true;}).outcome==Outcome::Cancelled&&out==f.mic);
    test("mismatched reference rejected",clean(f.mic.data(),f.ref.data(),1,kLen,kLen-1,out.data(),out.size(),c).outcome==Outcome::Invalid);
    test("short output rejected",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size()-1,c).outcome==Outcome::Invalid);
    test("partial alias rejected",clean(f.mic.data(),f.ref.data(),1,kLen-1,kLen-1,f.mic.data()+1,kLen-1,c).outcome==Outcome::Invalid);
    int calls=0;
    test("mid-run cancellation discards processed preview",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c,[&]{return ++calls>250;}).outcome==Outcome::Cancelled&&out==f.mic);
    Samples full(kLen),blended(kLen);
    test("full preview",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,full.data(),full.size(),c).outcome==Outcome::Cleaned);
    c.strength=.25f;
    test("low-strength preview still allowed",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,blended.data(),blended.size(),c).outcome==Outcome::Cleaned);
    double blendError=0;
    for(std::size_t n=0;n<kLen;++n) blendError=std::max(blendError,std::abs(double(blended[n]-(f.mic[n]+.25f*(full[n]-f.mic[n])))));
    test("strength exactly blends echo estimate, not a second process",blendError<1e-6);
    c.strength=1; c.calibrationFrames=2*kRate;
    test("two-second playback-only calibration allowed",clean(f.mic.data(),f.ref.data(),1,kLen-143,kLen-143,out.data(),out.size(),c).outcome==Outcome::Cleaned);
    c.calibrationFrames=0;test("no calibration only unverified preview",clean(f.mic.data(),f.ref.data(),1,kLen,kLen,out.data(),out.size(),c).outcome==Outcome::Unverified);
    if(failures) std::cerr<<failures<<" checks failed\n";
    else std::cout<<"All speaker cleanup checks passed\n";
    return failures?1:0;
}
