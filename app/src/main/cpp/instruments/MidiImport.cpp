// SPDX-License-Identifier: GPL-3.0-or-later
#include "MidiImport.h"
#include <algorithm>
#include <array>
#include <fstream>
#include <stdexcept>
#include <string_view>
namespace va::instruments {
namespace {
constexpr size_t maxBytes=16*1024*1024,maxEvents=250000;
constexpr uint64_t maxFrames=48000ull*60*30,tailFrames=48000ull*2;
struct Bad:std::runtime_error{using std::runtime_error::runtime_error;};
struct Reader {
    const std::vector<uint8_t>& bytes;size_t pos=0,end;
    uint8_t byte(){if(pos==end)throw Bad("Truncated MIDI");return bytes[pos++];}
    unsigned be(int n){unsigned v=0;while(n--)v=(v<<8)|byte();return v;}
    unsigned vlq(){unsigned v=0;for(int i=0;i<4;++i){unsigned b=byte();v=(v<<7)|(b&127);if(!(b&128))return v;}throw Bad("Invalid MIDI variable length");}
    unsigned data(){auto v=byte();if(v>=128)throw Bad("Invalid MIDI data byte");return v;}
    void skip(size_t n){if(n>end-pos)throw Bad("Truncated MIDI chunk");pos+=n;}
    void magic(std::string_view tag){for(char c:tag)if(byte()!=static_cast<uint8_t>(c))throw Bad("Invalid MIDI chunk");}
};
struct Timed {uint64_t tick; unsigned tempo; Event event;};
}
bool readMidi(const std::string& path,MidiImport& out,std::string& error){
    out={};error.clear();
    try{
        std::ifstream f(path,std::ios::binary|std::ios::ate);
        if(!f||f.tellg()<14||f.tellg()>static_cast<std::streamoff>(maxBytes))throw Bad("MIDI missing or larger than 16 MB");
        std::vector<uint8_t> bytes(static_cast<size_t>(f.tellg()));f.seekg(0);
        if(!f.read(reinterpret_cast<char*>(bytes.data()),bytes.size()))throw Bad("Cannot read MIDI");
        Reader r{bytes,0,bytes.size()};r.magic("MThd");
        unsigned h=r.be(4);if(h<6||h>r.end-r.pos)throw Bad("Invalid MIDI header");
        unsigned format=r.be(2),tracks=r.be(2),division=r.be(2);r.skip(h-6);
        if(format>1||tracks==0||tracks>128||(format==0&&tracks!=1)||!division||(division&0x8000))throw Bad("Use a type 0 or 1 PPQ MIDI file");
        std::vector<Timed> timed;uint64_t totalTick=0;
        for(unsigned t=0;t<tracks;++t){
            r.magic("MTrk");unsigned size=r.be(4);if(size>r.end-r.pos)throw Bad("Truncated MIDI track");
            Reader q{bytes,r.pos,r.pos+size};r.skip(size);uint64_t tick=0;unsigned running=0;bool ended=false;
            while(q.pos<q.end){
                tick+=q.vlq();if(tick>1000000000ull)throw Bad("MIDI timeline too long");
                auto status=q.byte();
                if(status<128){if(!running)throw Bad("Missing MIDI running status");--q.pos;status=running;}
                else if(status<240)running=status;
                else running=0;
                if(status==255){
                    unsigned type=q.byte(), n=q.vlq();
                    if(type==47){if(n!=0||q.pos!=q.end)throw Bad("Invalid MIDI end of track");ended=true;break;}
                    if(type==81){if(n!=3)throw Bad("Invalid MIDI tempo");unsigned us=q.be(3);if(!us)throw Bad("Invalid MIDI tempo");timed.push_back({tick,us,{}});}
                    else q.skip(n);
                }else if(status>=240)throw Bad("MIDI system events are not supported in this preview");
                else{
                    unsigned kind=status>>4,ch=status&15,a=q.data(),b=(kind==12||kind==13)?0:q.data();
                    Event e{0,EventType::NoteOn,int(ch),int(a),int(b)};
                    switch(kind){
                        case 8:e.type=EventType::NoteOff;break;
                        case 9:e.type=b?EventType::NoteOn:EventType::NoteOff;break;
                        case 11:
                            if(a==0||a==32){if(tick!=0)throw Bad("Mid-song MIDI bank changes are not supported");continue;}
                            if(a==120){e.type=EventType::AllSoundsOff;break;}
                            if(a==123&&tick==0)continue; // harmless initial all-notes-off
                            if(a!=1&&a!=7&&a!=10&&a!=11&&a!=64)throw Bad("Unsupported MIDI controller "+std::to_string(a));
                            e.type=EventType::Control;break;
                        case 12:if(tick!=0)throw Bad("Mid-song MIDI patch changes are not supported");continue;
                        case 14:e.type=EventType::PitchBend;e.a=int(a|(b<<7));e.b=0;break;
                        default:throw Bad("MIDI aftertouch is not supported in this preview");
                    }
                    timed.push_back({tick,0,e});
                }
                if(timed.size()>maxEvents)throw Bad("Too many MIDI events");
            }
            if(!ended)throw Bad("Missing MIDI end of track");
            totalTick=std::max(totalTick,tick);
        }
        if(r.pos!=r.end)throw Bad("Unexpected data after MIDI tracks");
        std::stable_sort(timed.begin(),timed.end(),[](const Timed& a,const Timed& b){return a.tick<b.tick;});
        uint64_t prev=0;
        // Use integer numerator (microseconds*ticks*48000) with checked
        // multiplication and carry; no cumulative beat/frame rounding.
        uint64_t whole=0,rem=0,denom=uint64_t(division)*1000000ull;
        unsigned tempo=500000;bool audible=false;
        std::array<std::array<bool,128>,16> held{};
        std::array<bool,16> sustain{};
        auto advance=[&](uint64_t tick){
            uint64_t dt=tick-prev;
            // Avoid overflow even for hostile MIDI files.
            uint64_t per=uint64_t(tempo)*48000;
            if(dt&&dt>(UINT64_MAX-rem)/per)throw Bad("MIDI duration exceeds preview limit");
            uint64_t add=dt*per+rem;
            whole+=add/denom;rem=add%denom;prev=tick;
            if(whole>maxFrames-tailFrames)throw Bad("MIDI exceeds 30 minute preview limit");
        };
        unsigned sameTempo=0;uint64_t tempoTick=UINT64_MAX;
        for(auto v:timed){
            advance(v.tick);
            if(v.tempo){
                if(tempoTick==v.tick&&sameTempo!=v.tempo)throw Bad("Conflicting MIDI tempos at one tick");
                tempo=v.tempo;tempoTick=v.tick;sameTempo=v.tempo;continue;
            }
            Event e=v.event;e.frame=whole+(rem>=((denom+1)/2)?1:0);
            auto& notes=held[e.channel];
            if(e.type==EventType::NoteOn){
                if(notes[e.a])throw Bad("Overlapping MIDI notes of the same pitch");
                notes[e.a]=true;audible=true;
            }else if(e.type==EventType::NoteOff){
                if(!notes[e.a])throw Bad("MIDI note-off without a matching note");
                notes[e.a]=false;
            }else if(e.type==EventType::AllSoundsOff){notes={};sustain[e.channel]=false;}
            else if(e.type==EventType::Control&&e.a==64)sustain[e.channel]=e.b>=64;
            out.events.push_back(e);
        }
        advance(totalTick);
        if(!audible)throw Bad("MIDI contains no notes");
        for(int ch=0;ch<16;++ch){
            if(sustain[ch]||std::any_of(held[ch].begin(),held[ch].end(),[](bool b){return b;}))
                throw Bad("MIDI ends with held notes or sustain");
        }
        out.frames=whole+(rem?1:0)+tailFrames;
        if(out.frames>maxFrames)throw Bad("MIDI exceeds 30 minute preview limit");
        return true;
    }catch(const std::exception& e){out={};error=e.what();return false;}
}
}
