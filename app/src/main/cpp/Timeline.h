#pragma once

#include <map>
#include <memory>
#include <set>
#include <string>
#include <vector>

#include "WavFile.h"

// A clip is a window into an immutable take file placed on the timeline.
// All edits (trim/split/duplicate/drag/fade) are arithmetic on these fields;
// the take on disk is never touched.
struct ClipRef {
    std::string path;       // take WAV
    int64_t srcStart = 0;   // first frame of the take that plays
    int64_t length = 0;     // frames
    int64_t timelineStart = 0;
    // Linear edge fades in frames, 0 = none: then an edge that was cut out of
    // the middle of a recording still gets kCutFadeFrames, or it would click.
    // Everything else is bit-exact (the ramp code never touches those samples),
    // which the split invariant depends on.
    int64_t fadeIn = 0;
    int64_t fadeOut = 0;
    // Linear level of this clip alone, ahead of the track's effects. Takes
    // from the phone mic carry their boost here, so the file on disk stays
    // exactly what the mic delivered.
    float gain = 1.0f;
    // The stretch of recording this clip is a piece of, when a cut was made in
    // it that nobody has touched since: see joinRuns(). Its edges and fades are
    // the ones that sound; the cut itself is not an edge. runLength 0: a clip
    // by itself.
    int64_t runStart = 0;
    int64_t runLength = 0;
    int64_t runFadeIn = 0;
    int64_t runFadeOut = 0;
};

// Finds the clips that carry on one another: the same recording going on at the
// same level, with no fade at the cut and nothing of another take in between.
// They sound as if they had never been cut. A fade may be longer than the piece
// that carries it, and then goes on in the next. Done once for a list, by
// whoever makes it, before it is rendered. As soon as a half is moved, trimmed,
// deleted or changed in any other way it no longer fits, and both have edges
// of their own again. The song model has the same rule: List<Clip>.runs().
void joinRuns(std::vector<ClipRef>& clips);

// Renders windows of a clip list into interleaved stereo float buffers.
// Owns its readers and scratch, so each consumer (prefetch thread, offline
// mixdown) keeps its own instance and no locking is needed, because take
// files are immutable. Missing/broken takes are counted and render nothing:
// silence, or whatever older take lies under them.
//
// Both caches are bounded by what the song currently references, not by what
// it has ever referenced: retain() drops the reader (an open FILE* plus a
// grown buffer) and the remembered open failure for every path no clip names
// any more, and clear() forgets the lot. Without that a long session trends
// toward EMFILE, and a take that failed to open once (a transient EMFILE, say)
// stays silent for the life of the process.
//
// Overlapping clips do not sum. The clip list is a stack, first entry at the
// bottom: where clips overlap only the one latest in the list is heard, and
// the older ones stay referenced and play again wherever nothing covers them.
// New takes are appended, so the newest is on top. The order is the song
// model's own clip order, carried unchanged through Engine.syncClips (and the
// mixdown's track list) and the JNI bridge; the timeline UI draws in that
// same order, last on top. A change of the audible take inside an older clip
// crossfades over kTakeCrossfadeFrames (see render()).
class TimelineRenderer {
public:
    // Length of the crossfade where one take gives way to another: 5 ms at
    // 48 kHz.
    static constexpr int64_t kTakeCrossfadeFrames = 240;
    // What a bare cut through a sounding recording gets: 1.3 ms, too short to
    // take anything from a drum and long enough not to click. Where two cuts
    // meet, one runs on for as long under the other, so that nothing dips. An
    // edge where the recording itself begins or ends beside another clip is
    // left alone: whole loops set end to end stay seamless.
    static constexpr int64_t kCutFadeFrames = 64;

    // Overwrites dst (numFrames * 2 floats) with the clips overlapping
    // [startFrame, startFrame + numFrames), each composited over the ones
    // before it in the list. The result depends only on the clip list and the
    // frame, never on how the timeline is cut into windows.
    // False if requested take frames were unavailable; live playback retains
    // the transparent fallback, offline meters can refuse incomplete input.
    bool render(const std::vector<ClipRef>& clips, int64_t startFrame, int numFrames,
                float* dstStereo);

    // Distinct take paths that are referenced by the clips rendered so far and
    // currently fail to open. Not cumulative: a path drops out of the count
    // when retain() forgets it, and a retry after that can succeed.
    int missingTakes() const { return static_cast<int>(mFailed.size()); }

    // Forgets a single path, reader and failure alike, so the next render of
    // it starts from a fresh open().
    void dropReader(const std::string& path) {
        mReaders.erase(path);
        mFailed.erase(path);
    }
    // Forgets every path not named in keep (which need be neither sorted nor
    // unique). Call it whenever the clip lists change.
    void retain(const std::vector<std::string>& keep);
    void clear() {
        mReaders.clear();
        mFailed.clear();
    }

private:
    WavReader* readerFor(const std::string& path);

    std::map<std::string, std::unique_ptr<WavReader>> mReaders;
    std::set<std::string> mFailed;  // don't retry a broken path every chunk
    std::vector<float> mScratch;
};
