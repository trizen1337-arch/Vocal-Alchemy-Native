#include "Timeline.h"

#include <algorithm>
#include <cstring>
#include <unordered_map>

WavReader* TimelineRenderer::readerFor(const std::string& path) {
    auto it = mReaders.find(path);
    if (it != mReaders.end()) return it->second.get();
    if (mFailed.count(path)) return nullptr;
    auto reader = std::make_unique<WavReader>();
    std::string err;
    if (!reader->open(path, err)) {
        mFailed.insert(path);
        return nullptr;
    }
    return mReaders.emplace(path, std::move(reader)).first->second.get();
}

void TimelineRenderer::retain(const std::vector<std::string>& keep) {
    const std::set<std::string> live(keep.begin(), keep.end());
    std::vector<std::string> doomed;
    for (const auto& [path, reader] : mReaders)
        if (!live.count(path)) doomed.push_back(path);
    for (const std::string& path : mFailed)
        if (!live.count(path)) doomed.push_back(path);
    for (const std::string& path : doomed) dropReader(path);
}

namespace {

// True when a clip earlier in the list (lower in the stack) is sounding on
// both sides of frame `edge`, so a clip that starts or ends there switches
// the track from one take to another rather than from or to silence.
bool coveredBelow(const std::vector<ClipRef>& clips, size_t top, int64_t edge) {
    for (size_t j = 0; j < top; ++j) {
        const ClipRef& c = clips[j];
        if (c.length > 0 && c.timelineStart < edge && edge < c.timelineStart + c.length)
            return true;
    }
    return false;
}

// A clip from below [top] and above [low] in the stack that sounds around frame
// `edge`: then one take gives way to another there after all.
bool parted(const std::vector<ClipRef>& clips, size_t low, size_t top, int64_t edge) {
    constexpr int64_t near = TimelineRenderer::kTakeCrossfadeFrames;
    for (size_t j = low + 1; j < top; ++j) {
        const ClipRef& c = clips[j];
        if (c.length > 0 && c.timelineStart < edge + near && edge - near < c.timelineStart + c.length) return true;
    }
    return false;
}

}  // namespace

void joinRuns(std::vector<ClipRef>& clips) {
    const size_t n = clips.size(), none = n;
    std::unordered_multimap<int64_t, size_t> startingAt;
    for (size_t i = 0; i < n; ++i) {
        clips[i].runStart = clips[i].runLength = clips[i].runFadeIn = clips[i].runFadeOut = 0;
        if (clips[i].length > 0 && clips[i].fadeIn == 0) startingAt.emplace(clips[i].timelineStart, i);
    }
    std::vector<size_t> after(n, none);
    std::vector<bool> follows(n, false);
    for (size_t i = 0; i < n; ++i) {
        const ClipRef& a = clips[i];
        if (a.length <= 0 || a.fadeOut != 0) continue;
        const int64_t edge = a.timelineStart + a.length;
        const auto [from, to] = startingAt.equal_range(edge);
        for (auto it = from; it != to; ++it) {
            const size_t j = it->second;
            const ClipRef& b = clips[j];
            if (follows[j] || b.srcStart != a.srcStart + a.length || b.gain != a.gain || b.path != a.path) continue;
            if (parted(clips, std::min(i, j), std::max(i, j), edge)) continue;
            after[i] = j;
            follows[j] = true;
            break;
        }
    }
    for (size_t i = 0; i < n; ++i) {
        if (follows[i] || after[i] == none) continue;
        size_t last = i;
        while (after[last] != none) last = after[last];
        const int64_t start = clips[i].timelineStart;
        const int64_t length = clips[last].timelineStart + clips[last].length - start;
        const int64_t in = std::min(clips[i].fadeIn, length), out = std::min(clips[last].fadeOut, length);
        for (size_t k = i; k != none; k = after[k]) {
            clips[k].runStart = start;
            clips[k].runLength = length;
            clips[k].runFadeIn = in;
            clips[k].runFadeOut = out;
        }
    }
}

bool TimelineRenderer::render(const std::vector<ClipRef>& clips, int64_t startFrame,
                              int numFrames, float* dstStereo) {
    std::memset(dstStereo, 0, sizeof(float) * 2 * numFrames);
    const int64_t windowEnd = startFrame + numFrames;
    bool complete = true;

    // Clips are composited in list order, each one over what the clips before
    // it left in dst: out = under * (1 - g) + clip * g, where g is the clip's
    // edge gain. In the middle of a clip g is 1, so the clip replaces whatever
    // lies under it outright and the top take is the only one heard.
    for (size_t k = 0; k < clips.size(); ++k) {
        const ClipRef& clip = clips[k];
        const int64_t clipEnd = clip.timelineStart + clip.length;
        const int64_t s = std::max(startFrame, clip.timelineStart);
        const int64_t e = std::min(windowEnd, clipEnd);
        if (s >= e) continue;

        // A missing or short take leaves its frames transparent, so the take
        // under it keeps playing.
        WavReader* reader = readerFor(clip.path);
        if (!reader) { complete = false; continue; }

        const int64_t frames = e - s;
        const int64_t srcPos = clip.srcStart + (s - clip.timelineStart);
        mScratch.resize(static_cast<size_t>(frames) * 2);
        const int64_t got = reader->readFrames(srcPos, frames, mScratch.data(), 2);
        if (got != frames) complete = false;
        if (clip.gain != 1.0f)
            for (int64_t i = 0; i < got * 2; ++i) mScratch[i] *= clip.gain;
        float* out = dstStereo + (s - startFrame) * 2;

        // Edge ramps, linear over clip-relative positions. The gain is 0 at
        // the first sample of a fade-in and at the last sample of a fade-out;
        // where the two overlap they multiply. An edge that lands inside an
        // older clip gets at least kTakeCrossfadeFrames of ramp even with no
        // fade set, so the switch between takes is a short crossfade and not
        // a click. A longer fade there is itself the crossfade: the take
        // underneath is revealed by it rather than the track dipping to
        // silence. An edge with nothing under it keeps exactly its own fade.
        // A clip that was only cut has the edges of the whole it is a piece of.
        const bool piece = clip.runLength > 0;
        const int64_t wholeStart = piece ? clip.runStart : clip.timelineStart;
        const int64_t wholeLength = piece ? clip.runLength : clip.length;
        const int64_t minRamp = std::min<int64_t>(kTakeCrossfadeFrames, wholeLength / 2);
        int64_t rampIn = piece ? clip.runFadeIn : std::min(clip.fadeIn, clip.length);
        int64_t rampOut = piece ? clip.runFadeOut : std::min(clip.fadeOut, clip.length);
        if (rampIn < minRamp && coveredBelow(clips, k, wholeStart)) rampIn = minRamp;
        if (rampOut < minRamp && coveredBelow(clips, k, wholeStart + wholeLength)) rampOut = minRamp;

        if (rampIn == 0 && rampOut == 0) {
            std::memcpy(out, mScratch.data(), sizeof(float) * 2 * got);
            continue;
        }
        const int64_t rel0 = s - wholeStart;
        const int64_t lastRel = wholeLength - 1;
        for (int64_t i = 0; i < got; ++i) {
            const int64_t p = rel0 + i;
            float g = 1.0f;
            if (p < rampIn) g *= static_cast<float>(p) / static_cast<float>(rampIn);
            if (rampOut > 0 && p > lastRel - rampOut)
                g *= static_cast<float>(lastRel - p) / static_cast<float>(rampOut);
            if (g == 1.0f) {
                out[2 * i] = mScratch[2 * i];
                out[2 * i + 1] = mScratch[2 * i + 1];
            } else {
                const float under = 1.0f - g;
                out[2 * i] = out[2 * i] * under + mScratch[2 * i] * g;
                out[2 * i + 1] = out[2 * i + 1] * under + mScratch[2 * i + 1] * g;
            }
        }
    }
    return complete;
}
