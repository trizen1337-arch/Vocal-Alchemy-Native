// SPDX-License-Identifier: GPL-3.0-or-later
#include "BeatKeyAnalysis.h"
#include "WavFile.h"
#include <algorithm>
#include <cmath>
#include <filesystem>
#include <iostream>
#include <limits>
#include <random>
#include <stdexcept>
#include <string>
#include <vector>
using namespace va::analysis;
namespace {
constexpr double Pi=3.141592653589793;
void check(bool ok,const std::string& why){if(!ok)throw std::runtime_error(why);}
double freq(int midi){return 440*std::pow(2.0,(midi-69)/12.0);}
void fixture(const std::string& path,int sr,double seconds,int channels,
             const std::function<float(int64_t,int)>& sample) {
    WavWriter w;
    check(w.open(path,sr,WavWriter::Format::Float32,channels),"open fixture");
    std::vector<float> buf(4096*channels);
    int64_t frames=std::llround(seconds*sr);
    for(int64_t p=0;p<frames;p+=4096) {
        int n=int(std::min<int64_t>(4096,frames-p));
        for(int i=0;i<n;++i)for(int c=0;c<channels;++c)buf[i*channels+c]=sample(p+i,c);
        w.writeSamples(reinterpret_cast<const uint8_t*>(buf.data()),n*channels*sizeof(float));
    }
    check(w.finalize(),"finish fixture");
}
Result analyze(const std::string& name) {
    auto r=analyzeWav(name);
    std::cout<<std::filesystem::path(name).filename().string()<<": "<<json(r)<<std::endl;
    return r;
}
bool closePulse(double a,double b){return std::abs(a-b)<std::max(1.5,b*0.025);}
}
int main(int argc,char** argv) {
    if(argc!=2){std::cerr<<"usage: va-beat-key-test temporary-directory\n";return 2;}
    try {
        auto dir=std::filesystem::path(argv[1]);std::filesystem::create_directories(dir);
        int count=1;
        auto file=[&](std::string n){return (dir/n).string()+".wav";};
        for(double bpm:{60.,75.,90.,120.,150.,180.,220.}) {
            int sr=(bpm==90)?44100:48000;
            double period=60/bpm;
            auto name=file("click-"+std::to_string(int(bpm)));
            fixture(name,sr,14,1,[=](int64_t frame,int) {
                double time=double(frame)/sr;
                double local=std::fmod(time+period-0.09,period);
                return float(local<.012?0.65*std::exp(-local*420)*std::sin(2*Pi*2600*local):0);
            });
            auto r=analyze(name);
            check(r.error.empty()&&r.tempo.has_value(),"no tempo on periodic clicks");
            check(closePulse(r.tempo->pulseBpm,bpm)||std::any_of(r.tempo->alternatives.begin(),r.tempo->alternatives.end(),[&](double a){return closePulse(a,bpm);}),"wrong pulse or octave candidates");
            check(std::abs(r.tempo->pulseBpm-bpm)<1.0,"pulse fit error above 1 BPM on clean diagnostic");
            if(bpm>=80)check(std::any_of(r.tempo->alternatives.begin(),r.tempo->alternatives.end(),[&](double a){return closePulse(a,bpm/2);}),"half pulse candidate missing");
            if(bpm<=120)check(std::any_of(r.tempo->alternatives.begin(),r.tempo->alternatives.end(),[&](double a){return closePulse(a,bpm*2);}),"double pulse candidate missing");
            check(!r.key.suggest,"clicks falsely identified a key");
            ++count;
        }
        // Isolated simultaneous triad diagnostics, no generated melody or song.
        for(int semitone=0;semitone<12;++semitone) for(bool isMinor:{false,true}) {
            std::vector<int> chord{48+semitone,48+semitone+(isMinor?3:4),55+semitone};
            const int sr=48000;
            auto name=file("isolated-triad-"+std::to_string(chord[0])+(isMinor?"-minor":"-major"));
            fixture(name,sr,8.0,1,[=](int64_t frame,int){
                double t=double(frame)/sr;
                double e=std::min(1.0,std::min(t/.04,(8-t)/.04));
                double y=0;
                for(auto note:chord)y+=(std::sin(2*Pi*freq(note)*t)+0.15*std::sin(4*Pi*freq(note)*t));
                return float(0.20*y*e);
            });
            auto r=analyze(name);
            check(r.error.empty(),"triad analysis failed");
            check(!r.tempo,"steady chord falsely identified tempo");
            check(!r.key.suggest,"isolated chord claimed a song key");
            const int root=chord[0]%12;
            const bool minor=(chord[1]-chord[0])==3;
            check(!r.key.candidates.empty()&&r.key.candidates.front().root==root&&r.key.candidates.front().minor==minor,"expected isolated triad not first-ranked");
            ++count;
        }
        auto silent=file("silence");
        fixture(silent,48000,7,1,[](auto,auto){return 0.f;});
        auto r=analyze(silent);check(r.error.empty()&&!r.tempo&&!r.key.suggest&&r.key.candidates.empty(),"silence guessed");++count;
        auto shortfile=file("short");
        fixture(shortfile,48000,2,1,[](auto,auto){return 0.f;});
        r=analyze(shortfile);check(!r.error.empty()&&!r.tempo&&!r.key.suggest,"short audio guessed");++count;
        auto tone=file("single-tone");
        fixture(tone,48000,8,1,[](int64_t p,int){return float(.5*std::sin(2*Pi*440*p/48000));});
        r=analyze(tone);check(!r.tempo&&!r.key.suggest,"tone guessed");++count;
        auto noise=file("random-noise");
        std::mt19937 rng(1234);std::uniform_real_distribution<float> d(-.25f,.25f);
        fixture(noise,48000,10,1,[&](auto,auto){return d(rng);});
        r=analyze(noise);check(!r.tempo&&!r.key.suggest,"noise guessed");++count;
        auto jitter=file("irregular-pulses");
        std::vector<double> t{.12};for(double i:{.32,.71,.44,1.21,.37,.65,1.08,.25,.54,1.28,.37,.94,.41,.67,.8,.35,.77,.52,.29,.98})t.push_back(t.back()+i);
        fixture(jitter,48000,14,1,[&](int64_t frame,int){
            double at=double(frame)/48000;
            for(auto when:t)if(at>=when&&at-when<.009)return float(.7*std::exp(-(at-when)*450)*std::sin(2*Pi*2000*(at-when)));
            return 0.f;
        });
        r=analyze(jitter);check(!r.tempo,"irregular pulses guessed");++count;
        auto switchRate=file("changing-pulse");
        fixture(switchRate,48000,16,1,[](int64_t frame,int){
            double time=double(frame)/48000;
            double period=time<8?.5:.4;
            double local=std::fmod(time+period-.09,period);
            return float(local<.012?.65*std::exp(-local*420)*std::sin(2*Pi*2600*local):0);
        });
        r=analyze(switchRate);check(!r.tempo,"multiple tempo regimes guessed");++count;
        auto inverted=file("inverted-stereo");
        fixture(inverted,48000,10,2,[](int64_t frame,int c) {
            double local=std::fmod(double(frame)/48000+.41,.5);
            return float((c?-1:1)*(local<.012?.7*std::exp(-local*420)*std::sin(2*Pi*2600*local):0));
        });
        r=analyze(inverted);check(r.tempo&&closePulse(r.tempo->pulseBpm,120),"antiphase stereo pulse lost");++count;
        int cancelCalls=0;
        r=analyzeWav(inverted,[&]{return ++cancelCalls>25;});
        check(r.canceled&&!r.tempo&&r.key.candidates.empty(),"cancel returned stale guess");++count;
        r=analyzeWav(file("missing"));check(!r.error.empty(),"missing file should fail");++count;
        auto bad=file("nonfinite");
        fixture(bad,48000,7,1,[](int64_t p,int){return p==22222?std::numeric_limits<float>::quiet_NaN():0.f;});
        r=analyze(bad);check(!r.error.empty()&&!r.tempo&&!r.key.suggest,"invalid PCM accepted");++count;
        const auto capped=file("bounded-silence");
        fixture(capped,48000,91,1,[](auto,auto){return 0.f;});
        double prev=0;bool monotonic=true;
        r=analyzeWav(capped,{},[&](double p){monotonic=monotonic&&p>=prev&&p<=1;prev=p;});
        check(r.partial&&r.framesAnalyzed==48000LL*90&&r.error.empty()&&!r.tempo&&monotonic&&prev==1,"analysis cap or progress failed");++count;
        std::cout<<"PASS "<<count-1<<" standalone entry-point diagnostic cases"<<std::endl;
        return 0;
    }catch(const std::exception& e){std::cerr<<"FAIL "<<e.what()<<std::endl;return 1;}
}
