// SPDX-License-Identifier: GPL-3.0-or-later
#include "Instrument.h"
#include <fluidsynth.h>
#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <fstream>
#include <chrono>
#include <numeric>
#include <vector>
using namespace va::instruments;
namespace {
int nchecks=0, failures=0;
void check(bool b,const char* name){++nchecks;std::cout<<(b?"PASS ":"FAIL ")<<name<<"\n";if(!b)++failures;}
double rms(const std::vector<float>& x,int start,int end,int ch=0){
 double s=0;for(int i=start;i<end;i++){double v=x[2*i+ch];s+=v*v;}return std::sqrt(s/(end-start));
}
double maxdiff(const std::vector<float>& a,const std::vector<float>& b){
 if(a.size()!=b.size())return 1e9;
 double m=0;for(size_t i=0;i<a.size();i++)m=std::max(m,std::fabs(double(a[i])-b[i]));return m;
}
double freq(const std::vector<float>& x,int start,int end){
 int n=0;double first=0,last=0;for(int i=start+1;i<end;i++){double a=x[2*(i-1)],b=x[2*i];if(a<0&&b>=0){double t=i-1-a/(b-a);if(n++==0)first=t;last=t;}}
 return n>1?(n-1)*48000.0/(last-first):0;
}
bool renderChunks(Instrument& s,std::vector<float>& out,int frames,const std::vector<int>& chunks,std::string& err){
 out.assign(2*frames,0);int p=0,i=0;
 while(p<frames){auto n=std::min(chunks[i++%chunks.size()],frames-p);if(!s.render(out.data()+2*p,n,err)){std::cerr<<err<<"\n";return false;}p+=n;}
 return true;
}
}
int main(int argc,char** argv){
 if(argc!=2)return 2;
 std::string e;Instrument a,b;
 std::cout<<"FluidSynth runtime "<<fluid_version_str()<<"\n";
 check(!a.open("/no/diagnostic-font",{},e)&&!e.empty(),"missing font refused");
 check(!a.open(argv[1],{44100,64,.2f},e),"unsupported project rate refused");
 check(!a.open(argv[1],{48000,1024,.2f},e),"polyphony bounded");
 if(!a.open(argv[1],{},e)){std::cerr<<e<<"\n";return 1;}
 check(a.patches().size()==2,"exact diagnostic patch catalog");
 check(a.patches()[0].bank==0&&a.patches()[0].program==0,"patch ID");
 std::cout<<"Internal quantum "<<a.quantum()<<" frames\n";
 check(a.quantum()==64,"internal quantum 64 on this library");
 check(!a.start(99,3,{},e),"unavailable patch rejected");
 const Event on{1001,EventType::NoteOn,0,60,100};
 const Event off{16000,EventType::NoteOff,0,60,0};
 check(!a.start(0,0,{off,on},e),"unsorted events refused");
 check(!a.start(0,0,{{0,EventType::NoteOn,16,60,100}},e),"bad channel refused");
 check(!a.start(0,0,{{0,EventType::NoteOn,0,128,100}},e),"bad note refused");
 check(!a.start(0,0,{{0,EventType::Program,0,0,127}},e),"missing program event refused");
 check(!a.start(0,0,{{0,EventType::Control,0,123,0}},e),"unsupported control refused");
 std::vector<float> x,y;
 check(a.start(0,0,{on,off},e),"start validated isolated note fixture");
 check(renderChunks(a,x,48000,{4096},e),"render in large calls");
 check(a.position()==48000,"render position");
 check(std::all_of(x.begin(),x.end(),[](float v){return std::isfinite(v);}),"all samples finite");
 const uint64_t q=a.quantum(), rounded=((on.frame+q-1)/q)*q;
 check(rms(x,0,rounded)==0,"silence until scheduled boundary");
 check(rms(x,rounded+2048,12000)>.001,"note sounds after boundary");
 check(rms(x,36000,48000)<.0001,"note-off releases to silence");
 auto f=freq(x,4000,14000);std::cout<<"Diagnostic frequency "<<f<<" Hz\n";
 check(std::abs(f-262.5)<1,"expected isolated fundamental");
 check(b.open(argv[1],{},e)&&b.start(0,0,{on,off},e),"second independent synth");
 check(renderChunks(b,y,48000,{1,17,127,513,2048},e),"render irregular UI buffer sizes");
 auto d=maxdiff(x,y);std::cout<<"Chunk max difference "<<d<<"\n";
 check(d<1e-6,"chunk invariance");
 check(a.seek(6789,e),"seek rebuilds from start");
 std::vector<float> segment;
 check(renderChunks(a,segment,10500,{173,1024},e),"render after seek");
 check(maxdiff(segment,std::vector<float>(x.begin()+2*6789,x.begin()+2*(6789+10500)))<1e-6,"seek output matches linear render");
 a.stop();float buf[10];std::fill_n(buf,10,1);
 check(!a.render(buf,5,e)&&std::all_of(buf,buf+10,[](float v){return v==0;}),"stop silences render and clears schedule");
 check(a.start(0,1,{{0,EventType::NoteOn,0,72,100},{16000,EventType::NoteOn,0,72,0}},e),"second patch, velocity-zero note-off");
 check(renderChunks(a,y,48000,{64},e),"second note rendered");
 std::cout<<"Octave frequency "<<freq(y,4000,14000)<<" Hz\n"; check(std::abs(freq(y,4000,14000)-2*f)<1,"octave pitch ratio");
 check(rms(y,36000,48000)<.0001,"velocity-zero note-off releases");
 check(a.start(0,0,{{0,EventType::Control,0,10,0},{0,EventType::NoteOn,0,60,100},{16000,EventType::AllSoundsOff,0,0,0}},e),"pan and panic schedule");
 check(renderChunks(a,y,48000,{371},e),"pan and panic render");
 check(rms(y,4000,13000,0)>5*rms(y,4000,13000,1),"channel pan preserved");
 check(rms(y,20000,48000)<.00001,"all-sounds-off kills signal");
 check(a.start(0,0,{{0,EventType::NoteOn,0,60,100},{0,EventType::NoteOn,1,72,100},{16000,EventType::AllSoundsOff,0,0,0},{24000,EventType::AllSoundsOff,1,0,0}},e),"independent channel note diagnostics");
 check(renderChunks(a,y,48000,{1024},e),"channel combination rendered");
 check(rms(y,18000,22000)>.001&&rms(y,30000,48000)<.00001,"channel panic does not kill other channels");
 check(a.start(0,0,{{0,EventType::NoteOn,0,60,100},{0,EventType::Control,0,64,127},{8000,EventType::NoteOff,0,60,0},{24000,EventType::Control,0,64,0}},e),"sustain schedule");
 check(renderChunks(a,y,48000,{127},e),"sustain rendered");
 check(rms(y,10000,20000)>.001&&rms(y,39000,48000)<.0001,"sustain release");
 check(a.start(0,0,{{0,EventType::Program,0,0,1},{0,EventType::PitchBend,0,8192},{0,EventType::NoteOn,0,60,90},{12000,EventType::PitchBend,0,16383},{30000,EventType::NoteOff,0,60,0}},e),"live patch and pitch bend diagnostic");
 check(renderChunks(a,y,48000,{513},e),"pitch bend rendered");
 check(std::abs(freq(y,4000,10000)-262.5)<1 && std::abs(freq(y,17000,28000)-262.5*std::pow(2.0,2.0/12.0))<1,"pitch bend follows MIDI range");
 // A simultaneous diagnostic polyphony stress, not a musical sequence.
 std::vector<Event> stress;for(int i=0;i<64;++i)stress.push_back({0,EventType::NoteOn,i/16,32+i,64});
 for(int i=0;i<4;++i)stress.push_back({240000,EventType::AllSoundsOff,i,0,0});
 check(a.start(0,0,stress,e),"64 simultaneous diagnostic voices");
 auto t=std::chrono::steady_clock::now();
 check(renderChunks(a,y,288000,{511,4096},e),"render six seconds under polyphony stress");
 const auto dt=std::chrono::duration<double>(std::chrono::steady_clock::now()-t).count();
 std::cout<<"Host 64-voice render (6s) "<<dt<<" s\n";
 check(std::all_of(y.begin(),y.end(),[](float v){return std::isfinite(v);})&&rms(y,265000,288000)<.00001,"stress render finite and panic ends all voices");
 check(a.start(0,0,{on,off},e),"restart for cancelled seek");
 int ticks=0;
 check(!a.seek(100000,e,[&]{return ++ticks>4;})&&e=="Seek cancelled","seek cancellation");
 check(!a.render(buf,5,e),"cancelled seek disarms");
 check(!a.open("/no/diagnostic-font",{},e)&&a.patches().empty(),"failed replacement clears prior font");
 check(!a.start(0,0,{},e),"no silent fallback to previous font");
 std::cout<<"Checks "<<nchecks-failures<<"/"<<nchecks<<"\n";
 return failures?1:0;
}
