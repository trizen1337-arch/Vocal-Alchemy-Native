// SPDX-License-Identifier: GPL-3.0-or-later
#include "Instrument.h"
#include <fluidsynth.h>
#include <algorithm>
#include <array>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <limits>
#include <utility>
namespace va::instruments {
namespace {
constexpr uint64_t kMaxFrames=48000ull*60*60*4; // bounded prototype timeline, 4h @ 48 kHz
constexpr size_t kMaxEvents=250000;
constexpr uintmax_t kMaxFont=1024ull*1024*1024; // only the chosen patch is held in memory
bool in(int n,int lo,int hi){return n>=lo&&n<=hi;}
struct SettingsDelete { void operator()(fluid_settings_t* s)const{if(s)delete_fluid_settings(s);} };
struct SynthDelete { void operator()(fluid_synth_t* s)const{if(s)delete_fluid_synth(s);} };
}
struct Instrument::Impl {
    std::unique_ptr<fluid_settings_t,SettingsDelete> settings;
    std::unique_ptr<fluid_synth_t,SynthDelete> synth;
    int font=-1,q=0,bank=0,program=0;
    std::vector<Patch> patches;
    std::vector<Event> events;
    std::vector<float> block; // allocated once at open, reused
    std::array<std::array<bool,128>,16> held{};
    // A sound whose name starts with "Slide 808" is one voice, the way an 808 is
    // played: a note that starts before the last one has ended isn't struck again,
    // the pitch goes there and takes as long as the two of them overlap.
    static constexpr int kReach=24;      // semitones the wheel can go
    bool slides=false;
    std::vector<int> down;               // keys that are held, the newest last
    int voice=0,struck=0;                // the channel it sounds on, and the key that was struck there
    double at=0,to=0,step=0;             // semitones from there: now, where to, for each block
    size_t next=0;
    uint64_t played=0,rendered=0;
    int used=0;
    bool running=false;
    bool patch(int b,int n)const {
        return std::any_of(patches.begin(),patches.end(),[&](const Patch& x){return x.bank==b&&x.program==n;});
    }
    bool rewind(std::string& err) {
        running=false;
        for(int ch=0;ch<16;++ch)fluid_synth_all_sounds_off(synth.get(),ch);
        if(fluid_synth_system_reset(synth.get())!=FLUID_OK){err="Synth reset failed";return false;}
        for(int ch=0;ch<16;++ch) {
            if(fluid_synth_program_select(synth.get(),ch,font,bank,program)!=FLUID_OK){
                err="Initial patch unavailable";return false;
            }
        }
        slides=std::any_of(patches.begin(),patches.end(),[&](const Patch& x){return x.bank==bank&&x.program==program&&x.name.rfind("Slide 808",0)==0;});
        if(slides)for(int ch=0;ch<2;++ch)fluid_synth_pitch_wheel_sens(synth.get(),ch,kReach);
        down.reserve(128); // keys pressed by hand come from the thread that plays: nothing to fetch there
        down.clear(); voice=0; at=to=step=0;
        held={}; next=0; played=rendered=0; used=q;
        running=true;
        return true;
    }
    void bend(){
        fluid_synth_pitch_bend(synth.get(),voice,std::clamp(static_cast<int>(std::lround(8192+at*8192/kReach)),0,16383));
    }
    void slideTo(int key,uint64_t frames){
        to=std::clamp(key-struck,-kReach,kReach);
        step=(to-at)/std::max<double>(1.0,static_cast<double>(frames)/q);
    }
    bool letGo(int key){
        const auto k=std::find(down.begin(),down.end(),key);
        if(k==down.end())return false;
        down.erase(k);return true;
    }
    bool slide(const Event& e){
        auto* s=synth.get();
        if(e.type==EventType::NoteOn&&e.b>0){
            const int last=down.empty()?-1:down.back();
            letGo(e.a);down.push_back(e.a);
            if(last>=0){
                // Until the key it comes from is let go; played by hand, a moment.
                uint64_t long_=3840;
                for(size_t i=next;i<events.size()&&events[i].frame<e.frame+48000;++i)
                    if(events[i].a==last&&(events[i].type==EventType::NoteOff||(events[i].type==EventType::NoteOn&&events[i].b==0))){long_=events[i].frame-e.frame;break;}
                slideTo(e.a,std::clamp<uint64_t>(long_,480,48000));
                return true;
            }
            // The next strike sounds on the other channel, so that what still rings there keeps its pitch.
            voice=1-voice;struck=e.a;at=to=step=0;bend();
            return fluid_synth_noteon(s,voice,struck,e.b)==FLUID_OK;
        }
        const bool top=!down.empty()&&down.back()==e.a;
        if(!letGo(e.a))return true;
        if(down.empty())(void)fluid_synth_noteoff(s,voice,struck);
        else if(top)slideTo(down.back(),3840);  // back to the one that was held all along
        return true;
    }
    bool apply(const Event& e) {
        if(slides&&(e.type==EventType::NoteOn||e.type==EventType::NoteOff))return slide(e);
        int rc=FLUID_FAILED;
        auto* s=synth.get();
        switch(e.type){
        case EventType::NoteOn:
            if(e.b>0){rc=fluid_synth_noteon(s,e.channel,e.a,e.b);if(rc==FLUID_OK)held[e.channel][e.a]=true;break;}
            [[fallthrough]]; // MIDI note-on velocity 0 = note-off
        case EventType::NoteOff:
            if(!held[e.channel][e.a])return true;
            held[e.channel][e.a]=false;
            // FluidSynth may have stolen the voice in a dense session; an
            // absent note-off is harmless and must not abort rendering.
            (void)fluid_synth_noteoff(s,e.channel,e.a); return true;
        case EventType::Control:
            rc=fluid_synth_cc(s,e.channel,e.a,e.b);break;
        case EventType::PitchBend:
            rc=fluid_synth_pitch_bend(s,e.channel,e.a);break;
        case EventType::Program:
            rc=fluid_synth_program_select(s,e.channel,font,e.a,e.b);break;
        case EventType::AllSoundsOff:
            rc=fluid_synth_all_sounds_off(s,e.channel);held[e.channel]={};if(slides)fluid_synth_all_sounds_off(s,1-voice),fluid_synth_all_sounds_off(s,voice),down.clear();break;
        }
        return rc==FLUID_OK;
    }
    bool nextBlock(std::string& err) {
        // Event frames are rounded up during validation; dispatch at the exact
        // internal block boundary, not at arbitrary caller buffer boundaries.
        while(next<events.size()&&events[next].frame<=rendered)
            if(!apply(events[next++])){err="Instrument event failed";running=false;return false;}
        if(slides&&at!=to){
            at=std::abs(to-at)<=std::abs(step)?to:at+step;
            bend();
        }
        if(fluid_synth_write_float(synth.get(),q,block.data(),0,2,block.data(),1,2)!=FLUID_OK){
            err="Instrument render failed";running=false;return false;
        }
        if(!std::all_of(block.begin(),block.end(),[](float x){return std::isfinite(x);})){
            err="Instrument produced invalid audio";running=false;return false;
        }
        rendered+=q;used=0;return true;
    }
};
Instrument::Instrument():p(std::make_unique<Impl>()){}
Instrument::~Instrument()=default;
bool Instrument::open(const std::string& path,Config c,std::string& err){
    err.clear(); stop(); p=std::make_unique<Impl>();
    if(c.sampleRate!=48000||!in(c.polyphony,8,128)||!std::isfinite(c.gain)||c.gain<0||c.gain>4){err="Unsupported configuration";return false;}
    std::error_code ec; const auto size=std::filesystem::file_size(path,ec);
    if(ec||size<12||size>kMaxFont){err="Missing or oversized SoundFont";return false;}
    std::ifstream f(path,std::ios::binary); char magic[12]{};
    if(!f.read(magic,12)||std::string(magic,4)!="RIFF"||std::string(magic+8,4)!="sfbk"){err="Not an SF2 SoundFont";return false;}
    auto n=std::make_unique<Impl>();
    n->settings.reset(new_fluid_settings());
    auto* st=n->settings.get();
    if(!st){err="Cannot allocate settings";return false;}
    // Built-in room effects off; PAW owns EQ/reverb/master etc. No driver is created.
    if(fluid_settings_setnum(st,"synth.sample-rate",c.sampleRate)!=FLUID_OK||
       fluid_settings_setnum(st,"synth.gain",c.gain)!=FLUID_OK||
       fluid_settings_setint(st,"synth.polyphony",c.polyphony)!=FLUID_OK||
       fluid_settings_setint(st,"synth.midi-channels",16)!=FLUID_OK||
       fluid_settings_setint(st,"synth.reverb.active",0)!=FLUID_OK||
       fluid_settings_setint(st,"synth.chorus.active",0)!=FLUID_OK||
       fluid_settings_setint(st,"synth.dynamic-sample-loading",1)!=FLUID_OK||
       fluid_settings_setint(st,"synth.cpu-cores",1)!=FLUID_OK){err="Cannot configure synth";return false;}
    n->synth.reset(new_fluid_synth(st));
    if(!n->synth){err="Cannot create synth";return false;}
    n->font=fluid_synth_sfload(n->synth.get(),path.c_str(),0);
    if(n->font<0){err="SoundFont could not be loaded";return false;}
    auto* font=fluid_synth_get_sfont_by_id(n->synth.get(),n->font);
    if(!font){err="SoundFont unavailable";return false;}
    fluid_sfont_iteration_start(font);
    while(auto* preset=fluid_sfont_iteration_next(font)){
        if(n->patches.size()>=16384){err="Too many presets";return false;}
        const char* name=fluid_preset_get_name(preset);
        n->patches.push_back({fluid_preset_get_banknum(preset),fluid_preset_get_num(preset),name?name:""});
    }
    if(n->patches.empty()){err="SoundFont has no presets";return false;}
    n->q=fluid_synth_get_internal_bufsize(n->synth.get());
    if(n->q<=0||n->q>4096){err="Unsupported synth quantum";return false;}
    n->block.resize(2*n->q);n->used=n->q;
    p=std::move(n);return true;
}
const std::vector<Patch>& Instrument::patches()const noexcept{return p->patches;}
int Instrument::quantum()const noexcept{return p->q;}
bool Instrument::start(int bank,int program,const std::vector<Event>& src,std::string& err){
    err.clear();stop();
    if(!p->synth||!p->patch(bank,program)||src.size()>kMaxEvents){err="Missing patch or too many events";return false;}
    std::vector<Event> checked; checked.reserve(src.size());
    uint64_t previous=0;
    for(auto e:src){
        if(e.frame<previous||e.frame>kMaxFrames||!in(e.channel,0,15)){err="Invalid event timing or channel";return false;}
        previous=e.frame;
        bool ok=false;
        switch(e.type){
        case EventType::NoteOn:ok=in(e.a,0,127)&&in(e.b,0,127);break;
        case EventType::NoteOff:ok=in(e.a,0,127);break;
        // Explicit small set; program/bank and panic have typed events.
        case EventType::Control:ok=(e.a==1||e.a==7||e.a==10||e.a==11||e.a==64)&&in(e.b,0,127);break;
        case EventType::PitchBend:ok=in(e.a,0,16383);break;
        case EventType::Program:ok=p->patch(e.a,e.b);break;
        case EventType::AllSoundsOff:ok=true;break;
        default:break;
        }
        if(!ok){err="Invalid event or unavailable patch";return false;}
        e.frame=((e.frame+p->q-1)/p->q)*p->q;
        checked.push_back(e);
    }
    p->events=std::move(checked);p->bank=bank;p->program=program;
    return p->rewind(err);
}
bool Instrument::render(float* out,int frames,std::string& err){
    err.clear();
    if(!out||frames<0||frames>48000*4){err="Invalid render buffer";return false;}
    if(!p->running||p->played+static_cast<uint64_t>(frames)>kMaxFrames){std::fill_n(out,2*frames,0.f);err="Not playing or timeline limit";return false;}
    for(int i=0;i<frames;){
        if(p->used==p->q&&!p->nextBlock(err)){std::fill_n(out,2*frames,0.f);return false;}
        const int count=std::min(frames-i,p->q-p->used);
        std::copy_n(p->block.data()+2*p->used,2*count,out+2*i);
        p->used+=count;i+=count;p->played+=count;
    }
    return true;
}
bool Instrument::seek(uint64_t frame,std::string& err,const std::function<bool()>& cancelled){
    err.clear();
    if(!p->running||frame>kMaxFrames){err="Invalid seek";return false;}
    if(!p->rewind(err))return false;
    std::array<float,8192> discard{};
    while(p->played<frame){
        if(cancelled&&cancelled()){stop();err="Seek cancelled";return false;}
        const int n=static_cast<int>(std::min<uint64_t>(frame-p->played,discard.size()/2));
        if(!render(discard.data(),n,err))return false;
    }
    return true;
}
void Instrument::stop()noexcept{
    if(!p)return;
    if(p->synth)for(int c=0;c<16;++c)fluid_synth_all_sounds_off(p->synth.get(),c);
    p->running=false;p->events.clear();p->held={};p->down.clear();p->used=p->q;p->played=p->rendered=0;p->next=0;
}
uint64_t Instrument::position()const noexcept{return p->played;}
uint64_t Instrument::silence()const noexcept{
    if(!p->running||p->used!=p->q||p->played!=p->rendered)return 0;
    if(fluid_synth_get_active_voice_count(p->synth.get())>0)return 0;
    if(p->next>=p->events.size())return UINT64_MAX;
    const uint64_t at=p->events[p->next].frame;
    return at>p->rendered?at-p->rendered:0;
}
void Instrument::skip(uint64_t frames)noexcept{
    const uint64_t can=silence();
    frames=std::min(frames,can)/p->q*p->q;
    p->played+=frames;p->rendered+=frames;
}
bool Instrument::playLive(int bank,int program,std::string& err){
    return start(bank,program,{},err);
}
void Instrument::noteLive(int note,int velocity)noexcept{
    if(!p->running||!in(note,0,127))return;
    (void)p->apply({p->rendered,velocity>0?EventType::NoteOn:EventType::NoteOff,0,note,std::clamp(velocity,0,127)});
}
void Instrument::sustainLive(bool down)noexcept{
    if(p->running)for(int ch=0;ch<(p->slides?2:1);++ch)(void)fluid_synth_cc(p->synth.get(),ch,64,down?127:0);
}
}
