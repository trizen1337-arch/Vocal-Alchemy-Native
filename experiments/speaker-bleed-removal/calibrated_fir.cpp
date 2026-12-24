// SPDX-License-Identifier: GPL-3.0-or-later
#include "calibrated_fir.h"
#include "smallft.h"
#include <algorithm>
#include <cmath>
#include <complex>
#include <cstdint>
#include <vector>

namespace va::speaker::detail {
namespace {
using C=std::complex<double>;
constexpr double kPi=3.14159265358979323846;
struct Fft {
    drft_lookup lookup{};
    explicit Fft(int n) {spx_drft_init(&lookup,n);}
    ~Fft() {spx_drft_clear(&lookup);}
    Fft(const Fft&)=delete;
    Fft& operator=(const Fft&)=delete;
    void forward(std::vector<float>& x) {spx_drft_forward(&lookup,x.data());}
    void inverse(std::vector<float>& x) {
        spx_drft_backward(&lookup,x.data());
        for(auto& v:x) v/=lookup.n;
    }
};
C bin(const std::vector<float>& x,int k,int n) {
    if(k==0) return {x[0],0};
    if(k==n/2) return {x[n-1],0};
    return {x[k*2-1],x[k*2]};
}
void put(std::vector<float>& x,int k,int n,C v) {
    if(k==0) x[0]=static_cast<float>(v.real());
    else if(k==n/2) x[n-1]=static_cast<float>(v.real());
    else {x[2*k-1]=static_cast<float>(v.real());x[2*k]=static_cast<float>(v.imag());}
}
float get(const float* ref,std::size_t frames,int channels,int channel,std::int64_t i) {
    return i>=0 && static_cast<std::uint64_t>(i)<frames ? ref[i*channels+channel] : 0.f;
}
struct Cov {
    double a=0,d=0;
    C c{},q0{},q1{};
};
struct Fit {
    double xy=0,x2=0,y2=0;
    void add(float x,float y) {xy+=double(x)*y;x2+=double(x)*x;y2+=double(y)*y;}
    float corr()const {return static_cast<float>(xy/std::sqrt((x2+1e-10)*(y2+1e-10)));}
    float gain()const {return static_cast<float>(std::clamp(xy/(x2+1e-10),0.,1.75));}
};
}

bool predictAndRemove(const float* mic,const float* ref,int channels,std::size_t frames,
                      int shift,const Config& cfg,float* output,double& before,double& after,
                      const Cancel& cancel) {
    const int filter=kRate*cfg.tailMs/1000;
    int nfft=1;
    while(nfft<2*filter) nfft*=2;
    const int bins=nfft/2+1;
    Fft fft(nfft);
    std::vector<float> x(nfft), y(nfft), z(nfft), h0(nfft), h1(nfft), window(nfft);
    std::vector<Cov> cov(bins);
    for(int i=0;i<nfft;++i) window[i]=static_cast<float>(.5-.5*std::cos(2*kPi*i/nfft));
    // Last half second is held out; evaluate on data not used to fit.
    const auto train=cfg.calibrationFrames-kRate/2;
    int windows=0;
    for(std::size_t at=0;at+static_cast<std::size_t>(nfft)<=train;at+=nfft/2) {
        if(cancel&&cancel()) return false;
        for(int i=0;i<nfft;++i) {
            auto pos=static_cast<std::int64_t>(at)+i-shift;
            x[i]=get(ref,frames,channels,0,pos)*window[i];
            if(channels==2) z[i]=get(ref,frames,channels,1,pos)*window[i];
            y[i]=mic[at+i]*window[i];
        }
        fft.forward(x); fft.forward(y); if(channels==2) fft.forward(z);
        for(int k=0;k<bins;++k) {
            const C a=bin(x,k,nfft), b=channels==2?bin(z,k,nfft):C{}, m=bin(y,k,nfft);
            auto& v=cov[k];
            v.a+=std::norm(a);v.d+=std::norm(b);v.c+=std::conj(a)*b;
            v.q0+=std::conj(a)*m;v.q1+=std::conj(b)*m;
        }
        ++windows;
    }
    if(windows<2) return false;
    double maxPower=0;
    for(auto& v:cov) maxPower=std::max(maxPower,v.a+v.d);
    if(maxPower<1e-8) return false;
    // Regularized cross-spectral least squares: two independent stereo
    // channels are modelled jointly; identical channels cannot cause
    // a singular solve. No model of the near-end voice is fitted.
    const double floor=maxPower*1e-6+1e-10;
    for(int k=0;k<bins;++k) {
        const auto& v=cov[k];
        const double a=v.a+floor,d=v.d+floor;
        C left=v.q0/a,right{};
        if(channels==2) {
            const auto det=std::max(floor*floor,a*d-std::norm(v.c));
            left=(d*v.q0-v.c*v.q1)/det;
            right=(a*v.q1-std::conj(v.c)*v.q0)/det;
        }
        auto clamp=[](C h) { const double p=std::abs(h);return std::isfinite(p)?h*std::min(1.,4./std::max(p,1e-10)):C{}; };
        put(h0,k,nfft,clamp(left));put(h1,k,nfft,clamp(right));
    }
    // Finite, causal response with a tapered last few milliseconds.
    // Transform H to time-domain, trim, transform back for overlap-save.
    auto causal=[&](std::vector<float>& h) {
        fft.inverse(h);
        const int taper=std::min(filter/10,kRate/100);
        for(int i=filter-taper;i<filter;++i) h[i]*=static_cast<float>(filter-i)/taper;
        std::fill(h.begin()+filter,h.end(),0);
        fft.forward(h);
    };
    causal(h0);if(channels==2) causal(h1);
    const int block=nfft-filter+1;
    // output is scratch prediction until all blocks have been fitted. Raw
    // mic/ref remain untouched. Only bounded FFT buffers are allocated.
    for(std::size_t at=0;at<frames;at+=block) {
        if(cancel&&cancel()) return false;
        for(int j=0;j<nfft;++j) {
            const auto pos=static_cast<std::int64_t>(at)-filter+1+j-shift;
            x[j]=get(ref,frames,channels,0,pos);
            if(channels==2) z[j]=get(ref,frames,channels,1,pos);
        }
        fft.forward(x);if(channels==2)fft.forward(z);
        for(int k=0;k<bins;++k) {
            C p=bin(x,k,nfft)*bin(h0,k,nfft);
            if(channels==2)p+=bin(z,k,nfft)*bin(h1,k,nfft);
            put(y,k,nfft,p);
        }
        fft.inverse(y);
        const auto take=std::min<std::size_t>(block,frames-at);
        std::copy_n(y.data()+filter-1,take,output+at);
    }
    // Preserve one guard of not-yet-subtracted prediction so movement fits
    // can read both sides of each block. Workspace bounded by configured filter length, independent
    // of project length. Never shift the vocal itself.
    constexpr int search=96;             // +/- 2 ms movement
    constexpr int hop=kRate/10;          // 100 ms local coherence fit
    constexpr int fade=kRate/200;        // 5 ms transition
    std::vector<float> local(hop+2*search), past(search,0.f);
    int prevLag=0;
    float prevGain=1;
    std::size_t at=0;
    while(at<frames) {
        if(cancel&&cancel())return false;
        // Do not let the gain/shift estimator see the held-out calibration.
        const auto boundary=at<cfg.calibrationFrames?cfg.calibrationFrames:frames;
        const int take=static_cast<int>(std::min<std::size_t>(hop,boundary-at));
        std::copy(past.begin(),past.end(),local.begin());
        for(int i=0;i<take+search;++i) local[search+i]=at+i<frames?output[at+i]:0.f;
        auto prediction=[&](int i,int lag){return local[search+i-lag];};
        if(take>=search) std::copy_n(local.data()+take,search,past.data());
        else {
            std::move(past.begin()+take,past.end(),past.begin());
            std::copy_n(local.data()+search,take,past.end()-take);
        }
        int lag=0;
        float gain=1;
        if(at>=cfg.calibrationFrames) {
            auto fit=[&](int l) {
                Fit f;
                for(int i=0;i<take;i+=3)f.add(prediction(i,l),mic[at+i]);
                return f;
            };
            lag=prevLag;
            auto best=fit(lag);
            const float original=best.corr();
            // Only change lag for a clear positive correlation improvement;
            // a sung note correlated with a beat isn't enough to infer motion.
            if(original<.92f) {
                int candidate=lag;Fit b=best;
                for(int l=-search;l<=search;++l) {
                    const Fit v=fit(l);
                    if(v.corr()>b.corr()) {b=v;candidate=l;}
                }
                if(b.corr()>=.30f && b.corr()>original+.12f) {lag=candidate;best=b;}
            }
            // One nonnegative gain coefficient. Weak evidence means less
            // cancellation, never injecting an uncorrelated predicted sound.
            gain=best.corr()>.12f?best.gain():0.f;
        }
        for(int i=0;i<take;++i) {
            const float alpha=std::min(1.f,static_cast<float>(i+1)/fade);
            const float p=prevGain*prediction(i,prevLag)*(1-alpha)+gain*prediction(i,lag)*alpha;
            const float dry=mic[at+i],full=dry-p;
            output[at+i]=dry-cfg.strength*p;
            if(!std::isfinite(output[at+i]) || std::abs(output[at+i])>2.f)return false;
            if(at+i<cfg.calibrationFrames && at+i>=cfg.calibrationFrames-kRate/2) {
                before+=double(dry)*dry;after+=double(full)*full;
            }
        }
        prevLag=lag;prevGain=gain;at+=take;
    }
    return true;
}
} // namespace va::speaker::detail
