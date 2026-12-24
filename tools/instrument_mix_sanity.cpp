// SPDX-License-Identifier: GPL-3.0-or-later
#include "FrozenInstrument.h"
#include "EffectHost.h"
#include "Mixdown.h"
#include "Mix.h"
#include "Timeline.h"
#include "WavFile.h"
#ifndef VA_OFFLINE_ONLY
#include "AudioEngine.h"
#include <chrono>
#include <thread>
#include <mutex>
#endif
#include <algorithm>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <iostream>
#include <vector>
using namespace va::instruments;
namespace fs=std::filesystem;
namespace {
int checks=0, fail=0;
void ck(bool ok,const char* s){++checks;if(!ok)++fail;std::cout<<(ok?"PASS ":"FAIL ")<<s<<"\n";}
constexpr int n=48000*3;
double diff(const std::vector<float>& a,const std::vector<float>& b){
 if(a.size()!=b.size())return 1e10;
 double d=0;for(size_t i=0;i<a.size();++i)d=std::max(d,std::fabs(double(a[i])-b[i]));return d;
}
std::vector<float> read(const fs::path& path,int64_t frames){
 WavReader r;std::string e;if(!r.open(path.string(),e)||r.frames()<frames)return {};
 std::vector<float> v(2*frames);if(r.readFrames(0,frames,v.data(),2)!=frames)return{};return v;
}
float rms(const std::vector<float>& x,int start,int end,int ch){
 if(x.size()<size_t(end*2))return -1; double s=0;
 for(int i=start;i<end;++i){auto v=x[2*i+ch];s+=v*v;}return std::sqrt(s/(end-start));
}
bool writeDiagnostic(const fs::path& path){
 // Independent synthetic non-musical calibration noise, not a song or vocal.
 std::vector<float> v(n);uint32_t rng=149;
 for(int i=0;i<n;++i){rng=rng*1664525u+1013904223u;v[i]=0.025f*(float(rng>>8)/8388608.f-1.f);}
 WavWriter w;if(!w.open(path.string(),48000,WavWriter::Format::Float32,1))return false;
 w.writeSamples(reinterpret_cast<const uint8_t*>(v.data()),v.size()*sizeof(float));return w.finalize();
}
}
int main(int argc,char** argv){
 std::cout << std::unitbuf;
 if(argc!=3)return 2;const fs::path dir=argv[2], bank=argv[1];std::string e;
 Instrument s; if(!s.open(bank.string(),{},e)){std::cerr<<e<<"\n";return 1;}
 const std::vector<Event> schedule{{32128,EventType::NoteOn,0,60,90},{100000,EventType::NoteOff,0,60,0}};
 ck(s.start(0,0,schedule,e),"prepare standalone instrument");
 std::vector<float> direct(n*2);
 ck(s.render(direct.data(),n,e),"render independent diagnostic source");
 s.stop();
 const auto asset=dir/"frozen.wav";double p=0;
 bool frozenOk=freeze(bank.string(),{},0,0,schedule,n,asset,e,{},[&](double v){p=v;});
 ck(frozenOk,"freeze atomically to native float WAV"); if(!frozenOk){std::cerr<<"freeze: "<<e<<"\n";return 1;}
 ck(p==1,"freeze progress");
 auto frozen=read(asset,n); if(frozen.size()!=direct.size()){std::cerr<<"frozen read failed\n";return 1;} std::cout<<"Independent render max difference "<<diff(direct,frozen)<<"\n"; ck(diff(direct,frozen)<1e-6,"frozen cache matches independent instrument PCM");
 ck(!freeze(bank.string(),{},0,0,schedule,n,asset,e),"refuse overwriting existing frozen asset");
 ck(diff(frozen,read(asset,n))==0,"refusal preserves previous asset");
 // A target appearing *after* the initial existence guard must never be
 // overwritten. Simulate another writer finishing during the render.
 const auto competing=dir/"competing.wav";
 const std::string marker="independent writer's asset";
 bool markerWritten=false;
 bool collision=freeze(bank.string(),{},0,0,schedule,n,competing,e,{},[&](double fraction){
   if(fraction==1.0){std::ofstream w(competing,std::ios::binary);w<<marker;w.close();markerWritten=bool(w);}
 });
 std::ifstream recovered(competing,std::ios::binary);
 const std::string recoveredMarker((std::istreambuf_iterator<char>(recovered)),{});
 ck(markerWritten&&!collision&&e=="Cache path already exists","race refuses publication over concurrently created asset");
 ck(recoveredMarker==marker,"race preserves competing writer exactly");
 const auto late=dir/"late-cancelled.wav";bool lastBlock=false;
 ck(!freeze(bank.string(),{},0,0,schedule,n,late,e,[&]{return lastBlock;},[&](double fraction){if(fraction==1.0)lastBlock=true;})&&!fs::exists(late),
 "late cancellation leaves destination absent");
 int cancelCalls=0;const auto no=dir/"cancelled.wav";
 ck(!freeze(bank.string(),{},0,0,schedule,n,no,e,[&]{return ++cancelCalls>5;})&&!fs::exists(no),"cancelled freeze publishes nothing");
 bool parts=false;for(auto& d:fs::directory_iterator(dir))if(d.path().filename().string().find(".part-")!=std::string::npos)parts=true;
 ck(!parts,"no incomplete freeze leftovers");
 ClipRef inst{asset.string(),0,n,0,0,0,1.f};
 TimelineRenderer liveSource;std::vector<float> window(n*2);
 ck(liveSource.render({inst},0,n,window.data())&&diff(window,frozen)==0,"existing live timeline renderer reads synth cache unchanged");
 const auto other=dir/"diagnostic.wav";ck(writeDiagnostic(other),"independent reference test track");
 ClipRef source{other.string(),0,n,0,0,0,1.f};
 EffectHost::instance().scan("");
 MixdownTrack t{};t.id=1;t.name="Instrument";t.clips={inst};t.gain=.6f;t.pan=-1.f;
 // Actual existing PAW Gain effect; linear and deterministic for parity.
 t.effectIds={"builtin:paw_gain"};t.effectValues={{-6.f}};t.effectBypasses={0};t.effectMixes={1.f};
 MixdownTrack v{};v.id=2;v.name="Reference";v.clips={source};v.gain=.7f;v.pan=1.f;
 MixdownTrack master{};master.id=-1;
 SampleBank samples;HitList hits;MixdownOptions opt;opt.format=WavWriter::Format::Float32;
 auto mixfile=dir/"mix.wav";
 ck(renderMixdown({t,v},master,samples,hits,48000,mixfile.string(),opt).empty(),"actual PAW mixer/export renders both tracks");
 auto mix=read(mixfile,n);auto ref=read(other,n); if(mix.size()!=size_t(n*2)||ref.size()!=mix.size()){std::cerr<<"mix/ref read failed\n";return 1;}
 std::vector<float> expected(n*2);
 for(int i=0;i<n;++i){expected[2*i]=frozen[2*i]*std::pow(10.f,-6.f/20.f)*.6f;expected[2*i+1]=ref[2*i+1]*.7f;}
 std::cout<<"Mixer max diff "<<diff(mix,expected)<<"\n"; ck(diff(mix,expected)<2e-6,"existing per-track gain/pan/effect applied to instrument plus reference");
 auto measure=measureMixdown({t,v},master,samples,hits,48000);
 ck(measure.error.empty()&&measure.frames>=n,"same mixer measurement completes");
 WavReader whole;ck(whole.open(mixfile.string(),e)&&whole.frames()==measure.frames,"export and analysis duration agree");
 const auto stem=dir/"stem.wav";opt.format=WavWriter::Format::I24Packed;opt.exactFrames=whole.frames();
 ck(renderMixdown({t},master,samples,hits,48000,stem.string(),opt).empty(),"24-bit stem renders aligned with whole mix");
 WavReader sr;ck(sr.open(stem.string(),e)&&sr.frames()==whole.frames(),"stem length matches full mix");
 auto st=read(stem,n);if(st.size()!=expected.size()){std::cerr<<"stem read failed\n";return 1;}std::vector<float> ex=expected;for(int i=0;i<n;++i)ex[2*i+1]=0;
 std::cout<<"Stem max diff "<<diff(st,ex)<<"\n"; ck(diff(st,ex)<3e-7,"stem is expected synth signal with FX; right channel silent");
 v.solo=true;opt.format=WavWriter::Format::Float32;auto solo=dir/"solo.wav";
 ck(renderMixdown({t,v},master,samples,hits,48000,solo.string(),opt).empty(),"solo export");
 auto sl=read(solo,n);ck(rms(sl,35000,50000,0)<1e-8&&rms(sl,35000,50000,1)>.001,"solo excludes instrument");
 v.solo=false;t.mute=true;auto muted=dir/"muted.wav";
 ck(renderMixdown({t,v},master,samples,hits,48000,muted.string(),opt).empty()&&diff(read(muted,n),sl)==0,"mute agrees with solo scope");
 t.mute=false;
 auto missing=t;missing.clips[0].path=(dir/"missing.wav").string();
 ck(!renderMixdown({missing,v},master,samples,hits,48000,(dir/"bad.wav").string(),opt).empty()&&!fs::exists(dir/"bad.wav"),"missing cache blocks export");
#ifndef VA_OFFLINE_ONLY
 // The original AudioEngine, actual disk thread, callback and effect host,
 // driven by the existing simulated Oboe device. Check playback of the same
 // frozen asset on one track; no direct synth on the callback.
 auto& eng=AudioEngine::instance();constexpr int64_t gen=43;
 eng.openSong(gen);
 eng.setTrackParams(gen,1,.6f,-1.f,false,false,false,AudioEngine::kInputNone,false);
 eng.syncTrackClips(gen,1,{inst});
 eng.setTrackChain(gen,1,EffectHost::instance().buildChain(t.effectIds,t.effectValues,t.effectBypasses,t.effectMixes,48000,8192));
 eng.setTrackParams(gen,2,.7f,1.f,false,false,false,AudioEngine::kInputNone,false);
 eng.syncTrackClips(gen,2,{source});
 oboe::FakeAir::usPerBurst=3000;
 ck(eng.openStreams(1,1,48000,true).empty(),"native AudioEngine streams opened on simulated device");
 eng.seek(0);oboe::FakeAir::reset();
 eng.transportPlayPause();
 for(int i=0;i<4000&&eng.playhead()<96000;++i)std::this_thread::sleep_for(std::chrono::milliseconds(1));
 ck(eng.playhead()>=96000,"live transport played through diagnostic event");
 eng.transportStopAll();eng.closeStreams();
 std::vector<float> played;
 {std::lock_guard<std::mutex> l(oboe::FakeAir::lock);played=oboe::FakeAir::stereo;}
 // Find exact alignment by matching the known independent noise sequence
 // on the right, then compare left/right through a steady 8192-frame span.
 // Account for startup silence and native fader smoothing; not a latency test.
 int offset=-1;double best=1e30;const int probe=16000;
 for(int off=0;off<24000&&2*(off+probe+128)<int(played.size());++off){
     double err=0;for(int i=0;i<128;++i){double d=played[2*(off+probe+i)+1]-mix[2*(probe+i)+1];err+=d*d;}
     if(err<best){best=err;offset=off;}if(best<1e-12)break;
 }
 bool aligned=offset>=0&&2*(offset+77000)<int(played.size());
 double maxd=1;
 if(aligned){maxd=0;for(int i=68000;i<76000;++i)for(int c=0;c<2;++c)maxd=std::max(maxd,std::fabs(double(played[2*(offset+i)+c])-mix[2*i+c]));}
 std::cout<<"Simulated AudioEngine aligned offset "<<offset<<", max diff "<<maxd<<"\n";
 ck(aligned&&best<1e-8&&maxd<3e-5,"simulated live playback matches actual offline mixer");
 eng.shutdown();
#endif
 std::cout<<"Mixer qualification "<<checks-fail<<"/"<<checks<<"\n";return fail?1:0;
}
