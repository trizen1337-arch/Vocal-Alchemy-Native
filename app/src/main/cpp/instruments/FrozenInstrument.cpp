// SPDX-License-Identifier: GPL-3.0-or-later
#include "FrozenInstrument.h"
#include "WavFile.h"
#include <algorithm>
#include <array>
#include <cerrno>
#include <cstring>
#if defined(__linux__)
#include <sys/syscall.h>
#endif
#include <filesystem>
#include <fcntl.h>
#include <unistd.h>
#include <vector>

namespace va::instruments {
namespace {
// Android SELinux may prohibit hard links even within a private directory.
// Use Linux's atomic no-replace rename when available. Never use a separate
// exists()/rename() sequence: a competing writer could create the target.
int publishNoReplace(const char* part,const char* out) {
#if defined(__linux__) && defined(SYS_renameat2)
    constexpr unsigned noReplace=1u; // Linux RENAME_NOREPLACE
    if(::syscall(SYS_renameat2,AT_FDCWD,part,AT_FDCWD,out,noReplace)==0)return 0;
    const int cause=errno;
    if(cause!=ENOSYS&&cause!=EINVAL&&cause!=EOPNOTSUPP)return cause;
#endif
    // Some filesystems lack renameat2's flag. A hard link has equivalent
    // no-overwrite semantics.
    if(::link(part,out)==0){::unlink(part);return 0;}
    if(errno==EEXIST)return EEXIST;
    // Android's shared storage, where songs live, has neither. Claim the name
    // with an exclusive create, which fails if anyone has it, and then rename
    // over the empty file that is ours.
    const int claim=::open(out,O_CREAT|O_EXCL|O_WRONLY|O_CLOEXEC,0660);
    if(claim<0)return errno;
    ::close(claim);
    if(::rename(part,out)==0)return 0;
    const int cause2=errno;
    ::unlink(out);
    return cause2;
}
}
bool freeze(const std::string& soundFont,Config config,int bank,int program,const std::vector<Event>& events,
            uint64_t frames,const std::filesystem::path& out,std::string& err,
            const std::function<bool()>& cancel,const std::function<void(double)>& progress,std::vector<Span>* spans) {
    err.clear();
    if(spans)spans->clear();
    // Float stereo RIFF limited; 30 minutes is a qualification cap, not a DAW project limit.
    if(!frames||frames>48000ull*60*30||out.empty()){
        err="Invalid freeze duration or path";return false;
    }
    for(const auto& e:events)if(e.frame>=frames){err="Event outside freeze duration";return false;}
    if(cancel&&cancel()){err="Freeze cancelled";return false;}
    std::error_code ec;
    if(std::filesystem::exists(out,ec)||ec){err="Choose a new cache path";return false;}
    // Reserve a private, recognizable file in the same directory. mkstemp
    // avoids colliding with another job. Atomic no-replace publication
    // uses a same-directory rename, an atomic hard link, or a name claimed
    // first: whichever the filesystem has. None touches a file that is there.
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
    uint64_t pos=0,written=0;
    while(pos<frames){
        if(cancel&&cancel()){err="Freeze cancelled";return false;}
        // A quarter of a second of nothing is worth leaving out.
        if(spans)if(const uint64_t quiet=synth.silence();quiet>=12000){
            if(quiet>=frames-pos)break;
            synth.skip(quiet);pos=synth.position();
            continue;
        }
        const int n=static_cast<int>(std::min<uint64_t>(frames-pos,buf.size()/2));
        if(!synth.render(buf.data(),n,err))return false;
        writer.writeSamples(reinterpret_cast<const uint8_t*>(buf.data()),n*2*sizeof(float));
        if(spans){
            if(spans->empty()||spans->back().at+spans->back().frames!=pos)spans->push_back({written,pos,0});
            spans->back().frames+=n;
        }
        pos+=n;written+=n;
        if(progress)progress(static_cast<double>(pos)/frames);
    }
    if(!writer.finalize()){err="Freeze storage write failed";return false;}
    if(!written)return true;  // nothing sounds: nothing to keep
    WavReader verify; std::string why;
    if(!verify.open(part,why)||verify.frames()!=static_cast<int64_t>(written)||
       verify.channels()!=2||verify.sampleRate()!=48000){err="Freeze output failed validation";return false;}
    verify.close();
    if(cancel&&cancel()){err="Freeze cancelled";return false;}
    // Flush file contents before publication. The app's eventual project
    // transaction separately journals the asset and manifest.
    const int file=::open(part.c_str(),O_RDONLY);
    if(file<0){err="Freeze cannot be reopened";return false;}
    const int synced=::fsync(file);::close(file);
    if(synced!=0){err="Freeze could not be synced";return false;}
    if(cancel&&cancel()){err="Freeze cancelled";return false;}
    const int publication=publishNoReplace(part.c_str(),out.c_str());
    if(publication){
        err=publication==EEXIST?"Cache path already exists":
            std::string("Freeze publication failed: ")+std::strerror(publication)+" ("+std::to_string(publication)+")";
        return false;
    }
    return true;
}
}
