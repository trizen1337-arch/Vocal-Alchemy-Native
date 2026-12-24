// SPDX-License-Identifier: GPL-3.0-or-later
#include "speaker_cleanup.h"
#include "calibrated_fir.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <vector>
#include "speex/speex_echo.h"

namespace va::speaker {
namespace {
constexpr int kFrame = kRate / 100;  // 10 ms
constexpr int kDecimate = 16;
constexpr float kPcmScale = 30000.f;
constexpr float kMinCorr = .2f;
constexpr float kMinReductionDb = 3.f;
constexpr std::size_t kMinCalibration = 2*kRate;
constexpr std::size_t kMaxCalibration = 8*kRate;
constexpr int kReferenceGuard = kRate/100; // leave early/reflection paths causal
constexpr int kCheckEvery = 16;

struct Corr {
    double sum=0, xsum=0, ysum=0, x2=0, y2=0;
    std::size_t n=0;
    void add(double x, double y) {
        sum+=x*y; xsum+=x; ysum+=y; x2+=x*x; y2+=y*y; ++n;
    }
    float score() const {
        if(n<2) return 0;
        const double vx = x2-xsum*xsum/n, vy = y2-ysum*ysum/n;
        if(vx<=1e-9 || vy<=1e-9) return 0;
        return static_cast<float>(std::clamp(std::abs(sum-xsum*ysum/n)/std::sqrt(vx*vy),0.,1.));
    }
};
struct Delay { int frames = -1; float corr = 0; bool cancelled = false; };

// Coarse boxcar decimation makes the delay search wide-band rather than
// relying on exact sample matches at multiples of the stride; then refine
// to one sample, using full-band, de-meaned correlation.
Delay estimate(const float* mic, const float* ref, int channels,
               std::size_t count, int maxDelay, const Cancel& cancel) {
    const auto blocks=count/kDecimate;
    const auto maxBlocks=static_cast<std::size_t>(maxDelay/kDecimate);
    std::vector<float> m(blocks), r(blocks*channels);
    for(std::size_t b=0;b<blocks;++b) {
        for(int i=0;i<kDecimate;++i) {
            m[b]+=mic[b*kDecimate+i]/kDecimate;
            for(int c=0;c<channels;++c) r[b*channels+c]+=ref[(b*kDecimate+i)*channels+c]/kDecimate;
        }
    }
    if(blocks<=maxBlocks+2) return {};
    Delay coarse;
    std::vector<float> scores(maxBlocks+1);
    for(std::size_t lag=0;lag<=maxBlocks;++lag) {
        if(lag%kCheckEvery==0 && cancel && cancel()) return {-1,0,true};
        for(int c=0;c<channels;++c) {
            Corr v;
            for(std::size_t b=maxBlocks;b<blocks;++b) v.add(m[b],r[(b-lag)*channels+c]);
            auto s=v.score();
            scores[lag]=std::max(scores[lag],s);
            if(s>coarse.corr) coarse={static_cast<int>(lag*kDecimate),s,false};
        }
    }
    if(coarse.frames<0) return {};
    // Repeating/tonal playback may produce an equally plausible coarse
    // alignment far away. Refuse ambiguous delay instead of guessing.
    for(std::size_t lag=0;lag<scores.size();++lag) {
        if(std::abs(static_cast<int>(lag*kDecimate)-coarse.frames)>kRate/100 &&
           scores[lag]>.96f*coarse.corr) return {};
    }
    Delay fine;
    const auto lo=std::max(0,coarse.frames-2*kDecimate);
    const auto hi=std::min(maxDelay,coarse.frames+2*kDecimate);
    for(int lag=lo;lag<=hi;++lag) {
        if(cancel && cancel()) return {-1,0,true};
        for(int c=0;c<channels;++c) {
            Corr v;
            for(std::size_t n=static_cast<std::size_t>(maxDelay);n<count;n+=2)
                v.add(mic[n],ref[(n-lag)*channels+c]);
            auto s=v.score();
            if(s>fine.corr) fine={lag,s,false};
        }
    }
    return fine;
}
spx_int16_t toPcm(float x) { return static_cast<spx_int16_t>(std::lround(x*kPcmScale)); }
// AEC internally high-passes capture at 48 kHz, which changes the singer's
// bass tone even when nothing needs removal. Recompute *its* filtered capture,
// subtract only the estimated echo (filtered capture - AEC residual) from raw.
// The two-state DC notch equations are derived from SpeexDSP mdf.c
// filter_dc_notch16 (Jean-Marc Valin, 2003-2008; BSD notice bundled).
struct CaptureNotch {
    float a=0,b=0;
    float filter(spx_int16_t sample) {
        constexpr float radius=.992f;
        constexpr float den2=radius*radius+.7f*(1-radius)*(1-radius);
        const float x=sample;
        const float y=a+x;
        a=b+2*(-x+radius*y);
        b=x-den2*y;
        return radius*y/kPcmScale;
    }
};
bool validConfig(std::size_t frames,int channels,const Config& c) {
    return frames>0 && frames <= std::numeric_limits<std::size_t>::max()/(2*sizeof(float)) &&
        (channels==1 || channels==2) && c.maxDelayFrames>=0 && c.maxDelayFrames<=kRate &&
        c.tailMs>=40 && c.tailMs<=400 && c.calibrationFrames<=frames && c.calibrationFrames<=kMaxCalibration &&
        std::isfinite(c.strength) && c.strength>=0 && c.strength<=1;
}
// An output alias can silently overwrite captured samples during processing.
// Compare integer addresses and lengths, without computing potentially overflowing ends.
bool overlaps(const float* a,std::size_t an,const float* b,std::size_t bn) {
    const auto x=reinterpret_cast<std::uintptr_t>(a), y=reinterpret_cast<std::uintptr_t>(b);
    return x<=y ? y-x<an*sizeof(float) : x-y<bn*sizeof(float);
}
}

Result clean(const float* mic, const float* reference, int channels, std::size_t frames, std::size_t referenceFrames,
             float* output, std::size_t outputCapacity, const Config& c, const Cancel& cancel) {
    if(!mic || !reference || !output || referenceFrames!=frames || outputCapacity<frames ||
       !validConfig(frames,channels,c) || overlaps(output,frames,mic,frames) ||
       overlaps(output,frames,reference,frames*channels))
        return {Outcome::Invalid,-1,0,0,"invalid buffers or configuration"};
    // Callers must pass distinct, non-overlapping buffers. On failure always
    // return exact raw samples; the input scan refuses PCM already hard clipped.
    Result result;
    auto bypass=[&](Outcome status,const char* reason) {
        std::copy_n(mic,frames,output);
        result.outcome=status; result.reason=reason; return result;
    };
    if(c.strength==0) return bypass(Outcome::RawBypass,"strength is zero");
    double refEnergy=0;
    std::size_t clipped=0;
    for(std::size_t n=0;n<frames;++n) {
        if(n%kRate==0 && cancel && cancel()) return bypass(Outcome::Cancelled,"cancelled");
        if(!std::isfinite(mic[n]) || std::abs(mic[n])>1.f)
            return bypass(Outcome::Invalid,"invalid capture PCM");
        if(std::abs(mic[n])>=.9995f) ++clipped;
        for(int ch=0;ch<channels;++ch) {
            const float r=reference[n*channels+ch];
            if(!std::isfinite(r) || std::abs(r)>1.f)
                return bypass(Outcome::Invalid,"invalid playback PCM");
            refEnergy+=static_cast<double>(r)*r;
        }
    }
    if(clipped>0) return bypass(Outcome::RawBypass,"capture clipped; cannot undo speaker/mic saturation");
    if(refEnergy / frames / channels < 1e-10) return bypass(Outcome::RawBypass,"no audible reference");
    int shift=0;
    const bool calibrated=c.calibrationFrames>=kMinCalibration;
    if(c.calibrationFrames && !calibrated)
        return bypass(Outcome::RawBypass,"need at least two seconds of known playback-only calibration");
    try {
        if(calibrated) {
        const auto maxDelay=static_cast<int>(std::min<std::size_t>(c.maxDelayFrames,c.calibrationFrames/3));
        const auto d=estimate(mic,reference,channels,c.calibrationFrames,maxDelay,cancel);
        if(d.cancelled) return bypass(Outcome::Cancelled,"cancelled");
        result.measuredDelayFrames=d.frames; result.correlation=d.corr;
        if(d.frames<0 || d.corr<kMinCorr)
            return bypass(Outcome::RawBypass,"reference alignment is uncertain");
        shift=std::max(0,d.frames-kReferenceGuard);
    }
    using Echo = std::unique_ptr<SpeexEchoState,decltype(&speex_echo_state_destroy)>;
    if(calibrated && c.backend==Backend::CalibratedReference) {
        double before=0,after=0;
        bool interrupted=false;
        auto checkCancel=[&]{ return interrupted=interrupted||(cancel&&cancel()); };
        if(!detail::predictAndRemove(mic,reference,channels,frames,shift,c,output,before,after,checkCancel))
            return bypass(interrupted?Outcome::Cancelled:Outcome::RawBypass,
                          "calibrated model failed; retained raw capture");
        result.calibrationReductionDb=static_cast<float>(10*std::log10((before+1e-12)/(after+1e-12)));
        if(result.calibrationReductionDb<kMinReductionDb)
            return bypass(Outcome::RawBypass,"calibration did not reduce leakage");
        result.outcome=Outcome::Cleaned;
        result.reason="calibrated raw reference preview";
        return result;
    }
    const int filter=(kRate*c.tailMs)/1000;
        Echo echo(speex_echo_state_init_mc(kFrame,filter,1,channels), &speex_echo_state_destroy);
        if(!echo) return bypass(Outcome::RawBypass,"could not allocate echo canceller");
        int rate=kRate;
        if(speex_echo_ctl(echo.get(),SPEEX_ECHO_SET_SAMPLING_RATE,&rate)!=0)
            return bypass(Outcome::RawBypass,"could not configure echo canceller");
        std::array<spx_int16_t,kFrame> near{}, cleanBlock{};
        std::array<spx_int16_t,kFrame*2> far{};
        double before=0,after=0;
        CaptureNotch notch;
        for(std::size_t n=0;n<frames;n+=kFrame) {
            if(cancel && cancel()) return bypass(Outcome::Cancelled,"cancelled");
            const auto f=std::min<std::size_t>(kFrame,frames-n);
            near.fill(0); far.fill(0);
            for(std::size_t i=0;i<f;++i) {
                near[i]=toPcm(mic[n+i]);
                if(n+i>=static_cast<std::size_t>(shift)) {
                    const auto at=(n+i-shift)*channels;
                    for(int ch=0;ch<channels;++ch) far[i*channels+ch]=toPcm(reference[at+ch]);
                }
            }
            speex_echo_cancellation(echo.get(),near.data(),far.data(),cleanBlock.data());
            for(std::size_t i=0;i<f;++i) {
                const float dry=mic[n+i], wet=cleanBlock[i]/kPcmScale;
                const float estimatedLeak=notch.filter(near[i])-wet;
                const float full=dry-estimatedLeak;
                output[n+i]=dry-c.strength*estimatedLeak;
                if(!std::isfinite(output[n+i]) || std::abs(output[n+i])>2.f)
                    return bypass(Outcome::RawBypass,"unstable estimate; retained raw capture");
                if(calibrated && n+i<c.calibrationFrames && n+i>=c.calibrationFrames-kRate/2) {
                    before+=static_cast<double>(dry)*dry;
                    after+=static_cast<double>(full)*full;
                }
            }
        }
        if(calibrated) {
            result.calibrationReductionDb=static_cast<float>(10*std::log10((before+1e-12)/(after+1e-12)));
            if(result.calibrationReductionDb<kMinReductionDb)
                return bypass(Outcome::RawBypass,"calibration did not reduce leakage");
        }
    } catch(const std::bad_alloc&) {
        return bypass(Outcome::RawBypass,"not enough memory");
    }
    result.outcome=calibrated?Outcome::Cleaned:Outcome::Unverified;
    result.reason=calibrated?"calibrated preview":"uncalibrated preview: do not automatically apply";
    return result;
}
} // namespace va::speaker
