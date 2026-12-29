#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

// The sampler's sounds and the voices that play them.
//
// A Sample is a slice of a take read into memory once, so a touch can start it
// inside the next callback burst instead of waiting on the disk thread, whose
// rings run up to ~0.7 s ahead, and the way it is played. A SampleBank is every
// sample the open song uses; the engine publishes it through an atomic pointer
// and retires the old one like any other graph object. Banks share the sound
// itself, so a knob on a pad costs a small new bank and nothing is read again.
//
// The voice pool is callback-owned and never allocates. When it sees another
// bank, a voice whose sound is in there too plays on, with the new settings;
// the others are forgotten.

using SampleAudio = std::shared_ptr<const std::vector<float>>;  // interleaved stereo

// How a sound is played. Frames count in the sound as it was recorded.
struct SampleShape {
    float gain = 1.0f, pan = 0.0f;
    double rate = 1.0;           // 2 = an octave up and half as long
    int64_t from = 0, to = -1;   // the part of it that plays; -1 = to the end
    int fadeIn = 0, fadeOut = 0;  // in frames of what comes out
    bool reverse = false;
    bool cutsItself = false;     // a new hit ends the one before
    bool hold = false;           // plays for as long as it is held
    int group = 0;               // sounds of one track in one group end each other; 0 = none
};

struct Sample {
    int trackId = 0;  // the sample track whose chain it plays through
    SampleAudio audio;
    int64_t frames = 0;
    uint64_t id = 0;  // of the sound: the same in every bank that shares it, and never given twice
    SampleShape shape;

    void own(std::vector<float> stereo) {
        static std::atomic<uint64_t> next{1};
        id = next.fetch_add(1, std::memory_order_relaxed);
        frames = static_cast<int64_t>(stereo.size() / 2);
        audio = std::make_shared<const std::vector<float>>(std::move(stereo));
    }
    int64_t from() const { return std::min(std::max<int64_t>(shape.from, 0), frames); }
    int64_t to() const { return shape.to < 0 ? frames : std::min(std::max(shape.to, from()), frames); }
    // How long it sounds when nothing ends it.
    int64_t lasts() const { return static_cast<int64_t>(std::ceil(static_cast<double>(to() - from()) / shape.rate)); }
};

struct SampleBank {
    std::vector<Sample> samples;
};

// One programmed hit: a sample (index into the bank) starting at a frame.
struct SampleHit {
    int64_t frame;
    int32_t sample;
    float velocity;
    int64_t length = 0;  // how long a held sound is held; 0 = to its end
};

// Hits sorted by frame. For the timeline the frames are timeline frames; for
// a pattern preview they are offsets into a loop of loopFrames.
struct HitList {
    std::vector<SampleHit> hits;
    int64_t loopFrames = 0;
    // A preview only: frames before its first pass, and a click on every beat
    // of so many frames (0 = none), with an accent on the first of each bar.
    int64_t lead = 0;
    double clickFrames = 0.0;
    int clicksPerBar = 4;
    bool clickAlong = true;  // or only before the first pass
};

// Reads [srcStart, srcStart + length) of a take into out.audio. Control
// threads only: it allocates and does file I/O. False with err set when the
// take cannot be opened or holds nothing in that range.
bool loadSampleSlice(const std::string& path, int64_t srcStart, int64_t length, Sample& out,
                     std::string& err);

class VoicePool {
public:
    // Voices that may sound at once. Past this the oldest fades out over
    // kStealFrames; the pool keeps spare slots so the fading voice and its
    // replacement can overlap.
    static constexpr int kMaxSounding = 32;
    static constexpr int kSlots = 48;
    static constexpr int kStealFrames = 96;  // 2 ms at 48 kHz
    static constexpr int kCutFrames = 240;   // 5 ms: a sound another one ends

    VoicePool();

    // Goes on with bank. Voices whose sound isn't in it are forgotten.
    void adopt(const SampleBank* bank);
    const SampleBank* bank() const { return mBank; }

    // Starts sample index at gain velocity (0..1), delay frames into the next
    // render. Ignored when the index is out of range for the adopted bank.
    // live: played by hand, not by the song. length: how long a held sound is
    // held, 0 = until release() or its end.
    void start(int index, float velocity, int delay = 0, bool live = false, int64_t length = 0);

    // Lets go of a held sound that was started by hand.
    void release(int index);

    // Starts every hit in [from, from + frames) of list, each at its own
    // offset plus burstOffset into the next render.
    void startHits(const HitList& list, int64_t from, int frames, int burstOffset);

    // Adds every voice into the stereo buffer of its sample's track and
    // advances it by frames; only those of one kind when which says so. Every
    // voice has to be rendered once a burst. bufferFor(trackId) returns that buffer (frames
    // stereo floats) or nullptr, in which case the voice advances silently.
    enum class Which { All, Song, Live };
    template <typename BufferFor>
    void render(int frames, BufferFor&& bufferFor, Which which = Which::All) {
        for (Voice& v : mVoices) {
            if (v.sample < 0 || (which != Which::All && v.live != (which == Which::Live))) continue;
            renderVoice(v, frames, bufferFor(mBank->samples[v.sample].trackId));
        }
    }

    int sounding() const;

private:
    static constexpr int64_t kNever = INT64_MAX;
    struct Voice {
        int sample = -1;  // index into the bank; -1 = free
        uint64_t sound = 0;  // the sound it plays and its track, to know them again
        int track = 0;
        double pos = 0;   // from the first frame that plays, in the direction it plays
        int64_t age = 0;  // frames it has sounded
        int delay = 0;    // frames of the next render before the sample starts
        float gain = 1.0f;
        float l = 0, r = 0;      // the level it had last; below 0 = none yet
        int64_t stopIn = kNever;  // frames of the next render before it begins to end
        int stopOver = 0;         // and how long it takes
        int fadeLeft = -1;        // frames left of that; -1 = not ending
        uint64_t order = 0;
        bool live = false;
    };

    static void stop(Voice& v, int64_t in, int over);
    static int letGo(const SampleShape& s) { return std::max(s.fadeOut, kCutFrames); }
    void renderVoice(Voice& v, int frames, float* dst);

    const SampleBank* mBank = nullptr;
    Voice mVoices[kSlots];
    uint64_t mNextOrder = 1;
};
