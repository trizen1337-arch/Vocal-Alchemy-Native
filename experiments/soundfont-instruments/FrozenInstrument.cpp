// SPDX-License-Identifier: GPL-3.0-or-later
#include "FrozenInstrument.h"
#include "WavFile.h"
#include <algorithm>
#include <array>
#include <cerrno>
#include <filesystem>
#include <fcntl.h>
#include <unistd.h>
#include <vector>

namespace va::instruments {
bool freeze(const std::string& soundFont,Config config,int bank,int program,const std::vector<Event>& events,
            uint64_t frames,const std::filesystem::path& out,std::string& err,
            const std::function<bool()>& cancel,const std::function<void(double)>& progress) {
    err.clear();
    // Float stereo RIFF limited; 30 minutes is a qualification cap, not a DAW project limit.
    if(!frames||frames>48000ull*60*30||out.empty()){
        err="Invalid freeze duration or path";return false;
    }
    for(const auto& e:events)if(e.frame>=frames){err="Event outside freeze duration";return false;}
    if(cancel&&cancel()){err="Freeze cancelled";return false;}
    std::error_code ec;
    if(std::filesystem::exists(out,ec)||ec){err="Choose a new cache path";return false;}
    // Reserve a private, recognizable file in the same directory. mkstemp
    // avoids colliding with another job, and link() publication is atomic
    // no-overwrite. Use app-private internal storage (same filesystem); if
    // linking is unavailable, report failure rather than weaken this gate.
    const auto pattern=out.string()+".part-XXXXXX";
    std::vector<char> name(pattern.begin(),pattern.end());name.push_back('\0');
    const int fd=::mkstemp(name.data());
    if(fd<0){err="Cannot create freeze file";return false;}
    ::close(fd);
    const std::string part(name.data());
    struct Cleanup {std::string p;~Cleanup(){std::error_code ignored;std::filesystem::remove(p,ignored);}} cleanup{part};
    Instrument synth;
    if(!synth.open(soundFont,config,err)||!synth.start(bank,program,events,err))return false;
    struct Stop {Instrument& s;~Stop(){s.stop();}} stop{synth};
    WavWriter writer;
    if(!writer.open(part,48000,WavWriter::Format::Float32,2)){err="Cannot write freeze file";return false;}
    std::array<float,8192> buf{};
    uint64_t pos=0;
    while(pos<frames){
        if(cancel&&cancel()){err="Freeze cancelled";return false;}
        const int n=static_cast<int>(std::min<uint64_t>(frames-pos,buf.size()/2));
        if(!synth.render(buf.data(),n,err))return false;
        writer.writeSamples(reinterpret_cast<const uint8_t*>(buf.data()),n*2*sizeof(float));
        pos+=n;
        if(progress)progress(static_cast<double>(pos)/frames);
    }
    if(!writer.finalize()){err="Freeze storage write failed";return false;}
    WavReader verify; std::string why;
    if(!verify.open(part,why)||verify.frames()!=static_cast<int64_t>(frames)||
       verify.channels()!=2||verify.sampleRate()!=48000){err="Freeze output failed validation";return false;}
    verify.close();
    if(cancel&&cancel()){err="Freeze cancelled";return false;}
    // Flush file contents before linking. The app's eventual project
    // transaction separately journals the asset and manifest.
    const int file=::open(part.c_str(),O_RDONLY);
    if(file<0){err="Freeze cannot be reopened";return false;}
    const int synced=::fsync(file);::close(file);
    if(synced!=0){err="Freeze could not be synced";return false;}
    if(::link(part.c_str(),out.c_str())!=0){
        err=errno==EEXIST?"Cache path already exists":"Freeze publication failed";return false;
    }
    return true;
}
}
