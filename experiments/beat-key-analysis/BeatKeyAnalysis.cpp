// SPDX-License-Identifier: GPL-3.0-or-later
#include "BeatKeyAnalysis.h"
#include "WavFile.h"
#include <aubio.h>
#include <keyfinder.h>
#include <toneprofiles.h>
#include <algorithm>
#include <array>
#include <cmath>
#include <iomanip>
#include <memory>
#include <mutex>
#include <numeric>
#include <sstream>

namespace va::analysis {
namespace {
constexpr int hop = 512;
constexpr int chunk = 16384;
constexpr int maxSeconds = 90;
constexpr double minSeconds = 6.0;
constexpr double silenceRms = 1e-4;
constexpr double pi = 3.141592653589793;
std::mutex analysisMutex; // upstream FFTW uses global planner state; no concurrent instances
double median(std::vector<double> x) {
    if (x.empty()) return 0;
    std::sort(x.begin(), x.end());
    const auto n = x.size();
    return (x[(n-1)/2]+x[n/2])/2;
}
double relative(double a, double b) {return std::abs(a-b)/std::max(a,b);}
bool range(double bpm) { return bpm>=40 && bpm<=240 && std::isfinite(bpm); }
std::vector<double> intervalList(const std::vector<double>& t) {
    std::vector<double> out;
    for (size_t i=1;i<t.size();++i) {
        double d=t[i]-t[i-1];
        if (d>0.06 && d<2.1) out.push_back(d);
    }
    return out;
}
std::optional<Tempo> estimateTempo(const std::vector<double>& onsets, const std::vector<double>& beats,
                                  const std::vector<double>& trackBpms) {
    if(onsets.size()<5) return {};
    auto d=intervalList(onsets);
    if(d.size()<4) return {};
    const double m=median(d);
    const double bpm=60/m;
    // Strong, regular detected onset pulses provide a less biased pulse rate than
    // the library's preferred metrical octave. It still cannot identify downbeats.
    int agree=0;
    for(auto dt:d) if(relative(dt,m)<0.07) ++agree;
    double ratio=double(agree)/d.size();
    double primary=0, conf=0;
    std::string evidence;
    const double duration=onsets.back()-onsets.front();
    if(range(bpm) && ratio>=0.75 && duration>=4.0) {
        primary=bpm; conf=std::min(0.90, ratio*0.92);
        // Fit across the whole observed pulse train, not one quantized hop
        // interval. Only refine when all observed gaps fit an integer count.
        double sumX=0,sumY=0,sumXX=0,sumXY=0,idx=0;
        bool fits=true;
        for(size_t i=0;i<onsets.size();++i) {
            if(i) {
                const double gap=onsets[i]-onsets[i-1];
                const double steps=std::round(gap/m);
                if(steps<1 || steps>4 || relative(gap,steps*m)>0.085) {fits=false;break;}
                idx+=steps;
            }
            const double y=onsets[i]-onsets.front();
            sumX+=idx;sumY+=y;sumXX+=idx*idx;sumXY+=idx*y;
        }
        const double n=onsets.size(), denom=n*sumXX-sumX*sumX;
        if(fits&&denom>0) {
            const double slope=(n*sumXY-sumX*sumY)/denom;
            if(slope>0 && range(60/slope) && relative(slope,m)<0.06) primary=60/slope;
        }
        evidence="regular aubio onset pulse";
    } else if(trackBpms.size()>=6 && beats.size()>=6) {
        const double tracked=median(trackBpms);
        int matches=0;
        for(auto v:trackBpms) if(relative(v,tracked)<0.06) ++matches;
        double stable=double(matches)/trackBpms.size();
        // Suppress a numerically stable tracker hallucination if aubio's
        // actual detected onsets have no consistent phase on its beat grid.
        const double period=60/tracked;
        double re=0,im=0;
        for(auto t:onsets) { re+=std::cos(2*pi*t/period); im+=std::sin(2*pi*t/period); }
        double phase=std::hypot(re,im)/onsets.size();
        // The onset histogram may include even subdivisions; permit them but
        // still require a stable pulse, not just tracker state.
        double re2=0,im2=0;
        for(auto t:onsets) { re2+=std::cos(4*pi*t/period); im2+=std::sin(4*pi*t/period); }
        double subdivision=std::hypot(re2,im2)/onsets.size();
        if(range(tracked) && stable>=0.8 && std::max(phase,subdivision)>=0.60 && duration>=4.5) {
            primary=tracked;
            conf=std::min(0.80,0.5*stable+0.35*std::max(phase,subdivision));
            evidence="stable aubio tempo and recurring onset phase";
        }
    }
    if(!range(primary)||!std::isfinite(conf)) return {};
    Tempo out{primary,conf,{},std::nullopt,evidence};
    for(double alt:{primary/2,primary*2})
        if(alt>=39.9 && alt<=240.1)out.alternatives.push_back(std::clamp(alt,40.0,240.0));
    // Circular concentration of observed onsets; not a metrical downbeat.
    const double period=60/primary;
    double re=0,im=0;
    for(auto t:onsets) {re+=std::cos(2*pi*t/period);im+=std::sin(2*pi*t/period);}
    if(std::hypot(re,im)/onsets.size()>=0.75) {
        double angle=std::atan2(im,re);
        if(angle<0) angle+=2*pi;
        out.pulseOffsetSec=angle/(2*pi)*period;
    }
    return out;
}
Key estimateKey(KeyFinder::KeyFinder& finder, KeyFinder::Workspace& ws) {
    Key result;
    if(!ws.chromagram || ws.chromagram->getHops()<3) return result;
    auto chroma=ws.chromagram->collapseToOneHop();
    if(chroma.size()!=72) return result;
    std::array<double,12> pitch{};
    double energy=0;
    for(size_t i=0;i<chroma.size();++i) {
        if(!std::isfinite(chroma[i])) return result;
        pitch[i%12]+=std::max(0.0,chroma[i]); energy+=std::max(0.0,chroma[i]);
    }
    if(energy<=1e-12) return result;
    std::sort(pitch.begin(),pitch.end(),std::greater<double>());
    double concentration=(pitch[0]+pitch[1]+pitch[2])/energy;
    // Flat percussion/noise and one-/two-note sustained tones do not support a key.
    if(concentration<0.32 || pitch[2]<pitch[0]*0.10) return result;
    KeyFinder::ToneProfile major(KeyFinder::toneProfileMajor());
    KeyFinder::ToneProfile minor(KeyFinder::toneProfileMinor());
    for(int i=0;i<12;++i) {
        result.candidates.push_back({(i+9)%12,false,major.cosineSimilarity(chroma,i)});
        result.candidates.push_back({(i+9)%12,true,minor.cosineSimilarity(chroma,i)});
    }
    if(std::any_of(result.candidates.begin(),result.candidates.end(),[](auto c){return !std::isfinite(c.score);}))return {};
    std::sort(result.candidates.begin(),result.candidates.end(),[](auto a,auto b){return a.score>b.score;});
    auto a=result.candidates[0],b=result.candidates[1];
    auto margin=std::max(0.0,a.score-b.score);
    // KeyFinder profiles were tuned for music, not diagnostics. Agreement
    // across chroma windows and runner-up margin gate the suggestion.
    int votes=0, valid=0;
    size_t n=ws.chromagram->getHops();
    for(size_t start=0;start<n;start+=8) {
        std::vector<double> c(72,0);
        for(size_t h=start;h<std::min(n,start+8);++h)
            for(size_t k=0;k<72;++k)c[k]+=ws.chromagram->getMagnitude(h,k);
        if(std::accumulate(c.begin(),c.end(),0.0)<=1e-12)continue;
        auto v=finder.keyOfChromaVector(c,KeyFinder::toneProfileMajor(),KeyFinder::toneProfileMinor());
        if(v==KeyFinder::SILENCE)continue;
        ++valid;
        if(((int(v)/2+9)%12)==a.root && bool(int(v)%2)==a.minor)++votes;
    }
    double consistency=valid?double(votes)/valid:0;
    // An isolated chord is not proof of a song's key. Require the tonal
    // profile to vary over time instead of asserting the static chord's key.
    std::array<double,12> reference{};
    bool haveReference=false;
    double variation=0;
    for(size_t h=0;h<n;h+=4) {
        std::array<double,12> local{};
        double sum=0;
        for(size_t j=h;j<std::min(n,h+4);++j)
            for(size_t b=0;b<72;++b) {double m=std::max(0.0,ws.chromagram->getMagnitude(j,b));local[b%12]+=m;sum+=m;}
        if(sum<=1e-12)continue;
        for(auto& v:local)v/=sum;
        if(!haveReference){reference=local;haveReference=true;continue;}
        double diff=0;for(size_t k=0;k<12;++k)diff+=std::abs(local[k]-reference[k]);
        variation=std::max(variation,diff*0.5);
    }
    result.confidence=std::clamp(0.45*std::min(1.0,margin/0.12)+0.35*consistency+0.20*a.score,0.0,1.0);
    result.suggest=a.score>=0.58 && margin>=0.04 && consistency>=0.75 && variation>=0.12;
    result.candidates.resize(3);
    return result;
}
std::string quote(const std::string& s) {
    std::ostringstream o;o<<'"';
    for(unsigned char c:s) {
        if(c=='"' || c=='\\')o<<'\\'<<c;
        else if(c<32)o<<"\\u00"<<std::hex<<std::setw(2)<<std::setfill('0')<<int(c)<<std::dec;
        else o<<c;
    }o<<'"';return o.str();
}
}
Result analyzeWav(const std::string& path,const std::function<bool()>& canceled,const std::function<void(double)>& progress) {
    Result result;
    auto stop=[&]{return canceled && canceled();};
    std::lock_guard<std::mutex> guard(analysisMutex);
    if(stop()){result.canceled=true;return result;}
    try {
        WavReader reader;
        if(!reader.open(path,result.error)) {if(result.error.empty())result.error="unreadable WAV";return result;}
        const int rate=reader.sampleRate(), channels=reader.channels();
        result.sampleRate=rate;
        if(rate<32000||rate>96000||(channels!=1&&channels!=2)){result.error="unsupported format; import as 32-96 kHz mono/stereo WAV";return result;}
        const int64_t cap=std::min<int64_t>(reader.frames(),int64_t(rate)*maxSeconds);
        result.partial=cap<reader.frames();
        if(cap<minSeconds*rate) {result.error="not enough audio; at least six seconds required";return result;}
        // Choose one side only if ordinary stereo mono fold would almost null
        // out a deliberately phase-inverted stereo source. No per-block swap.
        int side=-1;
        if(channels==2) {
            std::vector<float> stereo(chunk*2);
            double l=0,r=0,m=0;
            for(int64_t at=0;at<std::min<int64_t>(cap,4LL*rate);at+=chunk) {
                if(stop()){result.canceled=true;return result;}
                auto want=std::min<int64_t>(chunk,std::min<int64_t>(cap,4LL*rate)-at);
                auto got=reader.readFrames(at,want,stereo.data(),2);
                if(got!=want){result.error="incomplete WAV";return result;}
                for(int64_t i=0;i<got;i++) {
                    const double a=stereo[2*i],b=stereo[2*i+1];l+=a*a;r+=b*b;m+=(a+b)*(a+b)*0.25;
                }
            }
            if(std::max(l,r)>0 && m<0.01*std::max(l,r))side=l>=r?0:1;
        }
        using ATempo=std::unique_ptr<aubio_tempo_t,decltype(&del_aubio_tempo)>;
        using AOnset=std::unique_ptr<aubio_onset_t,decltype(&del_aubio_onset)>;
        using AVec=std::unique_ptr<fvec_t,decltype(&del_fvec)>;
        ATempo tempo(new_aubio_tempo("default",2048,hop,rate),del_aubio_tempo);
        AOnset onset(new_aubio_onset("specflux",2048,hop,rate),del_aubio_onset);
        AVec in(new_fvec(hop),del_fvec),out(new_fvec(1),del_fvec);
        if(!tempo||!onset||!in||!out){result.error="could not allocate detectors";return result;}
        aubio_onset_set_silence(onset.get(),-70);
        aubio_tempo_set_silence(tempo.get(),-70);
        KeyFinder::KeyFinder finder;
        KeyFinder::Workspace workspace;
        std::vector<double> onsets,beats,bpms,flux;
        std::vector<float> samples(chunk*(side<0?1:2)),mono(chunk);
        double square=0;int activeHops=0,totalHops=0;
        for(int64_t at=0;at<cap;at+=chunk) {
            if(stop()){result.canceled=true;return result;}
            int want=int(std::min<int64_t>(chunk,cap-at));
            if(reader.readFrames(at,want,samples.data(),side<0?1:2)!=want){result.error="incomplete WAV";return result;}
            KeyFinder::AudioData audio;audio.setChannels(1);audio.setFrameRate(rate);audio.addToSampleCount(want);
            for(int i=0;i<want;++i) {
                float v=side<0?samples[i]:samples[2*i+side];
                if(!std::isfinite(v)){result.error="non-finite audio sample";return result;}
                mono[i]=std::clamp(v,-1.0f,1.0f);
                square+=double(mono[i])*mono[i];
                audio.setSample(i,mono[i]);
            }
            for(int offset=0;offset<want;offset+=hop) {
                if(stop()){result.canceled=true;return result;}
                double hopPower=0;
                for(int j=0;j<hop;++j) {in->data[j]=(offset+j<want)?mono[offset+j]:0;hopPower+=in->data[j]*in->data[j];}
                ++totalHops;
                if(hopPower/hop>1e-7)++activeHops;
                aubio_onset_do(onset.get(),in.get(),out.get());
                flux.push_back(aubio_onset_get_descriptor(onset.get()));
                if(out->data[0]>0) {
                    double t=aubio_onset_get_last_s(onset.get());
                    if(std::isfinite(t)&&t>=0&&t<double(cap)/rate&&(onsets.empty()||t>onsets.back()+.05))onsets.push_back(t);
                }
                aubio_tempo_do(tempo.get(),in.get(),out.get());
                if(out->data[0]>0) {
                    double t=aubio_tempo_get_last_s(tempo.get()),b=aubio_tempo_get_bpm(tempo.get());
                    if(t>=0&&t<double(cap)/rate&&(beats.empty()||t>beats.back()+.05)) beats.push_back(t);
                    if(range(b)&&aubio_tempo_get_confidence(tempo.get())>0) bpms.push_back(b);
                }
            }
            // Upstream progressive chromagram limits input block memory.
            finder.progressiveChromagram(audio,workspace);
            result.framesAnalyzed=at+want;
            if(progress)progress(0.98*double(result.framesAnalyzed)/cap);
        }
        if(stop()){result.canceled=true;return result;}
        if(std::sqrt(square/cap)<silenceRms){if(progress)progress(1);return result;}
        finder.finalChromagram(workspace);
        // Aubio's final onset marker is intentionally silence-gated on the
        // current hop. Short transients can be gone by the time its peak
        // picker fires. Derive local peaks from aubio's own spectral-flux
        // descriptor when those markers are too sparse.
        bool spectralFallback=false;
        if (onsets.size()<5 && flux.size()>3) {
            spectralFallback=true;
            auto sorted=flux;
            std::sort(sorted.begin(),sorted.end());
            double baseline=median(sorted);
            std::vector<double> deviations;deviations.reserve(flux.size());
            for(double v:flux)deviations.push_back(std::abs(v-baseline));
            const double threshold=std::max({1e-9, baseline+3.5*median(deviations),
                0.18*sorted[size_t((sorted.size()-1)*0.98)]});
            double lastStrength=0;
            onsets.clear();
            for(size_t i=1;i+1<flux.size();++i) {
                if(flux[i]<=threshold||flux[i]<flux[i-1]||flux[i]<=flux[i+1])continue;
                // Approximate hop time, not sample-exact file offset. Later
                // UI must give manual alignment control.
                double t=double(i*hop)/rate;
                if(onsets.empty()||t-onsets.back()>=0.10) {
                    onsets.push_back(t);lastStrength=flux[i];
                } else if(flux[i]>lastStrength) {onsets.back()=t;lastStrength=flux[i];}
            }
        }
        result.tempo=estimateTempo(onsets,beats,bpms);
        if(spectralFallback&&result.tempo)result.tempo->evidence+=" (spectral-flux peak fallback)";
        if(activeHops>=0.15*totalHops)result.key=estimateKey(finder,workspace);
        if(progress)progress(1);
    } catch(const std::exception& e) {result.tempo.reset();result.key={};result.error=e.what();}
      catch(...) {result.tempo.reset();result.key={};result.error="analysis failed";}
    return result;
}
std::string json(const Result& r) {
    std::ostringstream o;o<<std::setprecision(7);
    o<<"{\"sampleRate\":"<<r.sampleRate<<",\"framesAnalyzed\":"<<r.framesAnalyzed
      <<",\"partial\":"<<(r.partial?"true":"false")<<",\"canceled\":"<<(r.canceled?"true":"false")
      <<",\"error\":"<<quote(r.error)<<",\"tempo\":";
    if(!r.tempo)o<<"null";
    else {auto t=*r.tempo;o<<"{\"pulseBpm\":"<<t.pulseBpm<<",\"confidence\":"<<t.confidence<<",\"alternatives\":[";
        for(size_t i=0;i<t.alternatives.size();++i){if(i)o<<',';o<<t.alternatives[i];}
        o<<"],\"pulseOffsetSec\":";if(t.pulseOffsetSec)o<<*t.pulseOffsetSec;else o<<"null";o<<",\"evidence\":"<<quote(t.evidence)<<'}';}
    o<<",\"key\":{\"suggest\":"<<(r.key.suggest?"true":"false")<<",\"confidence\":"<<r.key.confidence<<",\"candidates\":[";
    for(size_t i=0;i<r.key.candidates.size();++i){auto c=r.key.candidates[i];if(i)o<<',';o<<"{\"root\":"<<c.root<<",\"minor\":"<<(c.minor?"true":"false")<<",\"score\":"<<c.score<<'}';}
    o<<"]}}";return o.str();
}
}
