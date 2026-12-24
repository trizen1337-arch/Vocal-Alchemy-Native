// SPDX-License-Identifier: GPL-3.0-or-later
#include "MidiImport.h"
#include <filesystem>
#include <fstream>
#include <iostream>
#include <vector>
using namespace va::instruments;
using Bytes=std::vector<unsigned char>;
int main(int argc,char** argv){
    if(argc!=2)return 2;
    int checks=0,failed=0;
    auto ck=[&](bool pass,const char* message){++checks;failed+=!pass;std::cout<<(pass?"PASS ":"FAIL ")<<message<<"\n";};
    auto test=[&](std::vector<Bytes> tracks,unsigned format=0,unsigned division=480){
        std::filesystem::path p=std::filesystem::path(argv[1])/"fixture.mid";
        Bytes data={'M','T','h','d',0,0,0,6,0,(unsigned char)format,0,(unsigned char)tracks.size(),(unsigned char)(division>>8),(unsigned char)division};
        for(auto tr:tracks){data.insert(data.end(),{'M','T','r','k'});unsigned n=tr.size();
            for(int s=24;s>=0;s-=8){data.push_back((n>>s)&255);}
            data.insert(data.end(),tr.begin(),tr.end());}
        std::ofstream f(p,std::ios::binary);f.write(reinterpret_cast<const char*>(data.data()),data.size());f.close();
        MidiImport result;std::string error;bool ok=readMidi(p.string(),result,error);
        std::filesystem::remove(p);return std::pair<bool,MidiImport>{ok,result};
    };
    const Bytes one{0,0x90,60,80,0x83,0x60,60,0,0,0xff,0x2f,0};
    auto [ok,m]=test({one});
    ck(ok&&m.events.size()==2&&m.events[1].frame==24000&&m.frames==120000,"single diagnostic note, running status and default tempo");
    const Bytes tempos{0,0xff,0x51,3,7,0xa1,0x20,0x81,0x70,0xff,0x51,3,0x0f,0x42,0x40,0,0xff,0x2f,0};
    auto [ok1,m1]=test({tempos,one},1);
    ck(ok1&&m1.events[1].frame==36000&&m1.frames==132000,"type 1 tempo track preserves original time");
    ck(!test({one},0,0xe728).first,"SMPTE rejected");
    ck(!test({one},2).first,"format 2 rejected");
    ck(!test({Bytes{0,0x90,60,80,0,0xff,47,0}}).first,"unterminated note rejected");
    ck(!test({Bytes{0,0x90,60,80,0,60,80,0,60,0,0,0xff,47,0}}).first,"overlapping same-pitch note rejected");
    ck(!test({Bytes{0,0x90,60,80,0x83,0x60,60,0}}).first,"missing end track rejected");
    ck(!test({Bytes{0,0xf0,1,0xf7,0,0xff,47,0}}).first,"unsupported sysex rejected");
    ck(!test({Bytes{0,0x90,60,80,1,0xc0,1,0,0x80,60,0,0,0xff,47,0}}).first,"mid-song patch change refused");
    ck(!test({Bytes{0,0x90,60,80,0,0xb0,64,127,1,0x80,60,0,0,0xff,47,0}}).first,"unreleased sustain refused");
    ck(!test({Bytes{0x81,0x80,0x80,0x80,0,0x90,60,80,0,0xff,47,0}}).first,"invalid VLQ refused");
    ck(!test({Bytes{0,0xff,47,0}}).first,"empty note content refused");
    std::cout<<"MIDI parser: "<<checks-failed<<"/"<<checks<<"\n";return failed?1:0;
}
