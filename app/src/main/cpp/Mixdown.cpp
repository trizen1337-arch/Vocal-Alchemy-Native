#include "Mixdown.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <memory>
#include <functional>
#include <set>
#include <limits>

#include "EffectHost.h"
#include "Mix.h"
#include "WavFile.h"

namespace {

constexpr int kChunk = 4096;

// Same law the callback's fader stage uses (Mix.h), minus the smoothing: an
// offline render has no zipper noise to avoid, and static faders are what the
// smoother converges to.
void applyGainPan(float* stereo, int frames, float gain, float pan) {
    const PanGains g = panGains(gain, pan);
    for (int i = 0; i < frames; ++i) {
        stereo[2 * i] *= g.l;
        stereo[2 * i + 1] *= g.r;
    }
}

// Shared float render traversal. The writer and meter are just sinks.
std::string renderFloatMix(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                          const SampleBank& bank, const HitList& hits, int sampleRate,
                          const std::function<bool(const float*, int)>& sink, bool strict,
                           const std::function<bool()>& cancelled = {}) {
    if (cancelled && cancelled()) return "analysis cancelled";
    if (sampleRate < 8000 || sampleRate > 192000) return "invalid mixdown sample rate";
    int64_t endFrame = 0;
    auto addEnd = [&](int64_t start, int64_t length) {
        if (start < 0 || length < 0 || start > std::numeric_limits<int64_t>::max() - length - sampleRate)
            return false;
        endFrame = std::max(endFrame, start + length);
        return true;
    };
    for (const MixdownTrack& t : tracks)
        for (const ClipRef& c : t.clips)
            if (!addEnd(c.timelineStart, c.length)) return "invalid clip duration";
    for (const SampleHit& h : hits.hits)
        if (h.sample >= 0 && h.sample < static_cast<int>(bank.samples.size()))
            if (!addEnd(h.frame, bank.samples[h.sample].frames)) return "invalid sample duration";
    if (endFrame == 0) return "nothing to render";
    endFrame += sampleRate;  // effect tail

    const bool anySolo =
            std::any_of(tracks.begin(), tracks.end(), [](const MixdownTrack& t) { return t.solo; });

    // Analysis refuses incomplete inputs instead of mistaking missing data for quiet audio.
    if (strict) {
        for (const MixdownTrack& t : tracks) {
            if (t.mute || (anySolo && !t.solo)) continue;
            for (const ClipRef& c : t.clips) {
                if (cancelled && cancelled()) return "analysis cancelled";
                WavReader reader;
                std::string error;
                if (!reader.open(c.path, error) || reader.sampleRate() != sampleRate ||
                    c.srcStart < 0 || c.length < 0 || c.srcStart > reader.frames() ||
                    c.length > reader.frames() - c.srcStart)
                    return "a take is missing, truncated or has the wrong sample rate";
            }
        }
        for (const SampleHit& h : hits.hits) {
            if (h.sample < 0 || h.sample >= static_cast<int>(bank.samples.size()))
                return "a beat sample is missing";
            const auto& sample = bank.samples[h.sample];
            auto t = std::find_if(tracks.begin(), tracks.end(), [&](const MixdownTrack& track) { return track.id == sample.trackId; });
            if (t != tracks.end() && !t->mute && (!anySolo || t->solo) && sample.frames <= 0)
                return "a beat sample is missing";
        }
    }

    // Fresh effect instances per render; live chains keep their state.
    struct TrackState {
        const MixdownTrack* model;
        TimelineRenderer renderer;
        std::unique_ptr<EffectChain> chain;
        std::vector<float> buf;
    };
    std::vector<TrackState> states;
    states.reserve(tracks.size());
    for (const MixdownTrack& t : tracks) {
        TrackState st;
        st.model = &t;
        st.buf.assign(kChunk * 2, 0.0f);
        if (!t.effectIds.empty())
            st.chain.reset(EffectHost::instance().buildChain(t.effectIds, t.effectValues,
                                                             t.effectBypasses, t.effectMixes,
                                                             sampleRate, kChunk));
        if (strict && !t.mute && (!anySolo || t.solo) && !t.effectIds.empty() &&
            (!st.chain || st.chain->unitCount() != t.effectIds.size())) return "a track effect is unavailable";
        states.push_back(std::move(st));
    }
    std::unique_ptr<EffectChain> masterChain;
    if (!master.effectIds.empty())
        masterChain.reset(EffectHost::instance().buildChain(master.effectIds, master.effectValues,
                                                            master.effectBypasses,
                                                            master.effectMixes,
                                                            sampleRate, kChunk));

    if (strict && !master.effectIds.empty() && (!masterChain || masterChain->unitCount() != master.effectIds.size()))
        return "a master effect is unavailable";

    std::vector<float> mixBuf(kChunk * 2);
    VoicePool voices;
    voices.adopt(&bank);

    for (int64_t pos = 0; pos < endFrame; pos += kChunk) {
        if (cancelled && cancelled()) return "analysis cancelled";
        const int frames = static_cast<int>(std::min<int64_t>(kChunk, endFrame - pos));
        std::memset(mixBuf.data(), 0, sizeof(float) * 2 * frames);

        // Clips first, then the voices on top, then chains and faders: the
        // order the callback mixes in.
        for (TrackState& st : states) {
            const bool complete = st.renderer.render(st.model->clips, pos, frames, st.buf.data());
            if (strict && !complete && !st.model->mute && (!anySolo || st.model->solo))
                return "a take became unavailable during analysis";
        }
        voices.startHits(hits, pos, frames, 0);
        voices.render(frames, [&states](int trackId) -> float* {
            for (TrackState& st : states)
                if (st.model->id == trackId) return st.buf.data();
            return nullptr;
        });

        for (TrackState& st : states) {
            const MixdownTrack& t = *st.model;
            if (t.mute || (anySolo && !t.solo)) continue;
            if (st.chain) st.chain->process(st.buf.data(), frames);
            applyGainPan(st.buf.data(), frames, t.gain, t.pan);
            for (int i = 0; i < frames * 2; ++i) mixBuf[i] += st.buf[i];
        }

        if (masterChain) masterChain->process(mixBuf.data(), frames);
        applyGainPan(mixBuf.data(), frames, master.gain, master.pan);

        // Master mute is applied here, on the samples, and nowhere else, so
        // there is only ever one mute rule.
        if (master.mute) std::fill_n(mixBuf.data(), frames * 2, 0.0f);
        if (!sink(mixBuf.data(), frames)) return "mixdown sink failed";
    }
    return "";
}
} // namespace

std::string renderMixdown(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                          const SampleBank& bank, const HitList& hits, int sampleRate,
                          const std::string& outPath) {
    WavWriter writer;
    bool opened = false;
    std::vector<int16_t> pcm(kChunk * 2);
    const auto err = renderFloatMix(tracks, master, bank, hits, sampleRate,
        [&](const float* buf, int frames) {
            if (!opened) {
                opened = writer.open(outPath, sampleRate, WavWriter::Format::I16, 2);
                if (!opened) return false;
            }
            for (int i=0;i<frames*2;++i) {
                const float v = std::isfinite(buf[i]) ? std::clamp(buf[i],-1.0f,1.0f) : 0.0f;
                pcm[i] = static_cast<int16_t>(std::lround(v * 32767.0f));
            }
            writer.writeSamples(reinterpret_cast<const uint8_t*>(pcm.data()),static_cast<size_t>(frames)*4);
            return true;
        }, false);
    if (!err.empty()) return err == "mixdown sink failed" && !opened ? "cannot create " + outPath : err;
    return writer.finalize() ? "" : "failed writing " + outPath;
}

MasteringMeasurement measureMixdown(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                                     const SampleBank& bank, const HitList& hits, int sampleRate,
                                     const std::function<bool()>& cancelled) {
    MasteringMeter meter(sampleRate);
    const auto err = renderFloatMix(tracks, master, bank, hits, sampleRate,
        [&](const float* buf, int frames) { return meter.add(buf, frames); }, true, cancelled);
    auto out = meter.finish();
    if (!err.empty() && (out.error.empty() || err != "mixdown sink failed")) out.error = err;
    return out;
}
