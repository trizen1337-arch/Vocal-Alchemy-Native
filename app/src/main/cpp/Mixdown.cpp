#ifdef __EMSCRIPTEN__
#include "DesktopFx.h"
#endif
#include "Mixdown.h"

#include <algorithm>
#include <cstdio>
#include <cmath>
#include <cstring>
#include <memory>
#include <functional>
#include <set>
#include <limits>

#include "EffectHost.h"
#include "HoldBack.h"
#include "Mix.h"
#include "MixGraph.h"
#include "PeakGuard.h"
#include "WavFile.h"

const char* const kMixdownCancelled = "analysis cancelled";

namespace {

constexpr int kChunk = 4096;
constexpr int kMaxTailSeconds = 12;
constexpr float kTailSilence = 0.0002f;  // -74 dBFS: under any song's noise floor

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
                          const std::function<bool(const float*, int)>& sink,
                          const std::function<bool()>& cancelled = {},
                          const std::function<void(float)>& progress = {},
                          int64_t exactFrames = 0) {
    if (cancelled && cancelled()) return kMixdownCancelled;
    if (sampleRate < 8000 || sampleRate > 192000) return "invalid mixdown sample rate";
    int64_t endFrame = 0;
    auto addEnd = [&](int64_t start, int64_t length) {
        if (start < 0 || length < 0 || start > std::numeric_limits<int64_t>::max() - length - sampleRate)
            return false;
        endFrame = std::max(endFrame, start + length);
        return true;
    };
    for (const MixdownTrack& t : tracks) if (!t.routing.bus)
        for (const ClipRef& c : t.clips)
            if (!addEnd(c.timelineStart, c.length)) return "invalid clip duration";
    for (const SampleHit& h : hits.hits)
        if (h.sample >= 0 && h.sample < static_cast<int>(bank.samples.size()))
            if (!addEnd(h.frame, bank.samples[h.sample].lasts())) return "invalid sample duration";
    if (endFrame == 0) return "nothing to render";
    endFrame += sampleRate;  // the shortest effect tail
    int64_t lastFrame = endFrame + int64_t{sampleRate} * (kMaxTailSeconds - 1);
    if (exactFrames > 0) {
        if (exactFrames < endFrame - sampleRate) return "the export is shorter than the song";
        endFrame = lastFrame = exactFrames;
    }

    using Voice = MixdownTrack::Voice;
    MixGraph graph;
    for (const auto& t : tracks) {
        auto route = std::make_shared<Routing>(t.routing);
        route->prepare();
        graph.add(t.id, nullptr, std::move(route));
    }
    graph.connect();
    for (size_t i = 0; i < tracks.size(); ++i) {
        graph[i].solo = tracks[i].solo;
        graph[i].mute = tracks[i].mute || tracks[i].voice == Voice::Heard;
    }
    graph.paths();
    auto node = [&](const MixdownTrack& t) -> MixGraph::Node& { return graph[&t - tracks.data()]; };
    auto played = [&](const MixdownTrack& t) {
        return !t.routing.bus && (t.voice == Voice::Heard || node(t).audible);
    };

    // Refuse incomplete input up front instead of mistaking it for quiet audio.
    auto onTrack = [](const MixdownTrack& t) {
        return t.name.empty() ? std::string() : " on " + t.name;
    };
    for (const MixdownTrack& t : tracks) {
        if (!played(t)) continue;
        for (const ClipRef& c : t.clips) {
            if (cancelled && cancelled()) return kMixdownCancelled;
            WavReader reader;
            std::string error;
            if (!reader.open(c.path, error)) return "A recording is missing" + onTrack(t);
            if (reader.sampleRate() != sampleRate)
                return "A recording" + onTrack(t) + " has the wrong sample rate";
            if (c.srcStart < 0 || c.length < 0 || c.srcStart > reader.frames() ||
                c.length > reader.frames() - c.srcStart)
                return "A clip" + onTrack(t) + " is longer than its recording. Trim its end";
        }
    }
    for (const SampleHit& h : hits.hits) {
        if (h.sample < 0 || h.sample >= static_cast<int>(bank.samples.size()))
            return "A beat sample is missing";
        const auto& sample = bank.samples[h.sample];
        auto t = std::find_if(tracks.begin(), tracks.end(),
                              [&](const MixdownTrack& track) { return track.id == sample.trackId; });
        if (t != tracks.end() && played(*t) && sample.frames <= 0)
            return "A beat sample is missing" + onTrack(*t);
    }

    // Fresh effect instances per render; live chains keep their state.
    struct TrackState {
        const MixdownTrack* model;
        TimelineRenderer renderer;
        std::unique_ptr<EffectChain> chain;
        std::vector<float> buf;
        HoldBack hold;
        int waits = 0;
    };
    std::vector<TrackState> states;
    states.reserve(tracks.size());
    for (const MixdownTrack& t : tracks) {
        TrackState st;
        st.model = &t;
        st.buf.assign(kChunk * 2, 0.0f);
        node(t).buffer = st.buf.data();
        if (!t.effectIds.empty())
            st.chain.reset(EffectHost::instance().buildChain(t.effectIds, t.effectValues,
                                                             t.effectBypasses, t.effectMixes,
                                                             sampleRate, kChunk));
        if (node(t).audible && !t.effectIds.empty() &&
            (!st.chain || st.chain->unitCount() != t.effectIds.size())) return "An effect is missing" + onTrack(t);
        states.push_back(std::move(st));
    }
    std::unique_ptr<EffectChain> masterChain;
    if (!master.effectIds.empty())
        masterChain.reset(EffectHost::instance().buildChain(master.effectIds, master.effectValues,
                                                            master.effectBypasses,
                                                            master.effectMixes,
                                                            sampleRate, kChunk));

    if (!master.effectIds.empty() && (!masterChain || masterChain->unitCount() != master.effectIds.size()))
        return "A master effect is missing";

    // Some effects need a moment. Every track waits for the slowest, as it does
    // when the song is played, and here the wait is cut off the beginning: the
    // file starts with the song and lines up with any other made from it.
    MixGraph::Latency latency;
#ifdef __EMSCRIPTEN__
    DesktopFx::Bounce vst;
    if (!vst.valid) return "Another VST3 export is running";
    auto delay = [&](const TrackState& st) { return vst.delay(st.model->id) + (st.chain ? st.chain->lateness() : 0); };
    for (const auto& st : states) {
        if (delay(st) > HoldBack::kMost) return "VST3 latency exceeds track compensation";
        latency.add(st.model->routing.bus, delay(st));
    }
    for (auto& st : states) {
        st.waits = latency.wait(st.model->routing.bus, delay(st));
#else
    for (const auto& st : states)
        if (st.chain) latency.add(st.model->routing.bus, st.chain->lateness());
    for (auto& st : states) {
        st.waits = latency.wait(st.model->routing.bus, st.chain ? st.chain->lateness() : 0);
#endif
        st.hold.prepare();
        st.hold.set(st.waits);
    }
    HoldBack direct;
    direct.prepare();
    direct.set(latency.buses);
#ifdef __EMSCRIPTEN__
    const int64_t late = latency.total() + (masterChain ? masterChain->lateness() : 0) + vst.delay(-1);
#else
    const int64_t late = latency.total() + (masterChain ? masterChain->lateness() : 0);
#endif

    std::vector<float> mixBuf(kChunk * 2), sung(kChunk);
    VoicePool voices;
    voices.adopt(&bank);

    // An echo is quiet between two repeats, on a track, on a return or on the
    // whole song: the effects themselves say when there is none left to come.
    for (auto& st : states) if (st.chain) st.chain->listen(sampleRate);
    if (masterChain) masterChain->listen(sampleRate);
    auto moreToCome = [&] {
        for (const auto& st : states)
            if (st.chain && node(*st.model).audible && st.chain->stillToCome()) return true;
        return masterChain && masterChain->stillToCome();
    };

    int64_t quiet = 0;  // frames since the mix last made a sound
    // Silence that is only part of the song if something comes after it.
    std::vector<float> maybe;
    for (int64_t pos = 0, frames = 0; pos < lastFrame + late; pos += frames) {
        // Past the shortest tail, half a second of silence means it is over,
        // unless an effect has more. What is silent until then is kept back, so
        // that waiting for nothing makes no file longer.
        const bool waiting = pos >= endFrame + late && quiet >= sampleRate / 2;
        if (waiting && !moreToCome()) break;
        const int64_t until = (pos < endFrame + late ? endFrame : lastFrame) + late;
        if (cancelled && cancelled()) return kMixdownCancelled;
        frames = std::min<int64_t>(kChunk, until - pos);
        std::fill_n(mixBuf.data(), 2 * frames, 0.0f);

        // Clips first, then the voices on top, then chains and faders: the
        // order the callback mixes in.
        for (TrackState& st : states) {
            if (st.model->routing.bus) {
                std::fill_n(st.buf.data(), frames * 2, 0.0f);
                continue;
            }
            const bool complete = st.renderer.render(st.model->clips, pos, static_cast<int>(frames), st.buf.data());
            if (!complete && played(*st.model))
                return "A recording" + onTrack(*st.model) + " could not be read";
        }
        voices.startHits(hits, pos, static_cast<int>(frames), 0);
        voices.render(static_cast<int>(frames), [&states](int trackId) -> float* {
            for (TrackState& st : states)
                if (!st.model->routing.bus && st.model->id == trackId) return st.buf.data();
            return nullptr;
        });

        // What the voices sing, before their own effects and faders.
        std::fill_n(sung.data(), frames, 0.0f);
        for (const TrackState& st : states)
            if (st.model->voice != Voice::No && played(*st.model))
                for (int i = 0; i < frames; ++i) sung[i] += 0.5f * (st.buf[2 * i] + st.buf[2 * i + 1]);

        const MixClock clock{pos};
        for (bool bus : {false, true}) {
            // Returns arrive later than the ungrouped sources.
            if (bus && latency.buses) direct.run(mixBuf.data(), frames, latency.buses);
            const int inputDelay = bus ? latency.sources : 0;
            const MixClock fader = clock.behind(bus ? latency.total() : latency.sources);
            for (TrackState& st : states) {
                const auto& t = *st.model;
                auto& strip = node(t);
                if (bus != strip.bus() || !strip.audible) continue;
                st.hold.run(st.buf.data(), frames, st.waits);
                if (st.chain) st.chain->process(st.buf.data(), frames,
                    std::max<int64_t>(0, pos - inputDelay - st.waits), sung.data());
#ifdef __EMSCRIPTEN__
                if (!vst.process(t.id, st.buf.data(), frames, sampleRate, int(pos - st.waits))) return "VST3 render interrupted";
#endif
                MixGraph::mix(strip, mixBuf.data(), frames, fader, t.gain, t.pan);
            }
        }

        if (masterChain) masterChain->process(mixBuf.data(), frames, std::max<int64_t>(0, pos - latency.total()));
#ifdef __EMSCRIPTEN__
        if (!vst.process(-1, mixBuf.data(), frames, sampleRate, int(pos))) return "VST3 render interrupted";
#endif
        applyGainPan(mixBuf.data(), static_cast<int>(frames), master.gain, master.pan);

        // Master mute is applied here, on the samples, and nowhere else, so
        // there is only ever one mute rule.
        if (master.mute) std::fill_n(mixBuf.data(), frames * 2, 0.0f);
        for (int i = 0; i < frames; ++i) {
            const float l = mixBuf[2 * i], r = mixBuf[2 * i + 1];
            if (!std::isfinite(l) || !std::isfinite(r)) return "An effect produced invalid audio";
            quiet = std::max(std::fabs(l), std::fabs(r)) > kTailSilence ? 0 : quiet + 1;
        }
        if (waiting) {
            if (quiet >= frames) {
                maybe.insert(maybe.end(), mixBuf.begin(), mixBuf.begin() + 2 * frames);
                continue;
            }
            for (size_t at = 0; at < maybe.size(); at += 2 * kChunk)
                if (!sink(maybe.data() + at, static_cast<int>(std::min<size_t>(kChunk, (maybe.size() - at) / 2))))
                    return "mixdown sink failed";
            maybe.clear();
        }
        const int64_t early = std::clamp<int64_t>(late - pos, 0, frames);
        if (early < frames && !sink(mixBuf.data() + 2 * early, static_cast<int>(frames - early)))
            return "mixdown sink failed";
        if (progress) progress(std::min(1.0f, static_cast<float>(pos + frames) /
                                                      static_cast<float>(endFrame)));
    }
    return "";
}
} // namespace

std::string renderMixdown(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                          const SampleBank& bank, const HitList& hits, int sampleRate,
                          const std::string& outPath, const MixdownOptions& options) {
    const std::string part = outPath + ".part";
    const bool wide = options.format == WavWriter::Format::I24Packed;
    // Float is the working copy mastering measures: nothing in it is clipped.
    const bool isFloat = options.format == WavWriter::Format::Float32;
    const size_t bytes = isFloat ? 4 : wide ? 3 : 2;
    WavWriter writer;
    bool opened = false;
    int64_t written = 0;
    std::vector<uint8_t> pcm(static_cast<size_t>(kChunk) * 2 * bytes);
    auto write = [&](const float* buf, int frames) {
            if (!opened) {
                opened = writer.open(part, sampleRate, wide || isFloat ? options.format : WavWriter::Format::I16, 2);
                if (!opened) return false;
            }
            uint8_t* p = pcm.data();
            if (isFloat) std::memcpy(p, buf, static_cast<size_t>(frames) * 2 * bytes);
            else for (int i = 0; i < frames * 2; ++i, p += bytes) {
                const float v = std::clamp(buf[i], -1.0f, 1.0f);
                if (wide) {
                    const auto n = static_cast<int32_t>(std::lround(v * 8388607.0f));
                    p[0] = static_cast<uint8_t>(n);
                    p[1] = static_cast<uint8_t>(n >> 8);
                    p[2] = static_cast<uint8_t>(n >> 16);
                } else {
                    const auto n = static_cast<int16_t>(std::lround(v * 32767.0f));
                    std::memcpy(p, &n, 2);
                }
            }
            writer.writeSamples(pcm.data(), static_cast<size_t>(frames) * 2 * bytes);
            written += frames;
            return true;
    };
    // A whole-number file has no room over full scale. What goes over is turned
    // down, never cut off flat; what doesn't passes untouched. There is time to
    // look ahead here, and what that puts late is cut off the beginning again.
    PeakGuard guard(PeakGuard::kMostAhead);
    guard.rest();
    std::vector<float> held(static_cast<size_t>(kChunk) * 2);
    int late = guard.ahead();
    auto guarded = [&](const float* buf, int frames) {
        std::copy_n(buf, 2 * static_cast<size_t>(frames), held.data());
        guard.run(held.data(), frames);
        const int early = std::min(late, frames);
        late -= early;
        return early == frames || write(held.data() + 2 * early, frames - early);
    };
    std::string err = renderFloatMix(tracks, master, bank, hits, sampleRate,
        [&](const float* buf, int frames) { return isFloat ? write(buf, frames) : guarded(buf, frames); },
        options.cancelled, options.progress, options.exactFrames);
    if (err.empty() && !isFloat) {
        const std::vector<float> rest(static_cast<size_t>(guard.ahead()) * 2, 0.0f);
        if (!guarded(rest.data(), guard.ahead())) err = "mixdown sink failed";
    }
    if (err == "mixdown sink failed") err = "Can't create the export file";
    if (opened && !writer.finalize() && err.empty()) err = "Couldn't write the export. Is storage full?";
    if (err.empty()) {
        // Read back what is on disk before calling it finished.
        WavReader check;
        std::string why;
        if (!check.open(part, why) || check.frames() != written || check.channels() != 2)
            err = "The export didn't verify. Is storage full?";
    }
    if (err.empty() && std::rename(part.c_str(), outPath.c_str()) != 0)
        err = "Can't create the export file";
    if (!err.empty()) std::remove(part.c_str());
    return err;
}

MasteringMeasurement measureMixdown(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                                     const SampleBank& bank, const HitList& hits, int sampleRate,
                                     const std::function<bool()>& cancelled) {
    MasteringMeter meter(sampleRate);
    const auto err = renderFloatMix(tracks, master, bank, hits, sampleRate,
        [&](const float* buf, int frames) { return meter.add(buf, frames); }, cancelled);
    auto out = meter.finish();
    if (!err.empty() && (out.error.empty() || err != "mixdown sink failed")) out.error = err;
    return out;
}
