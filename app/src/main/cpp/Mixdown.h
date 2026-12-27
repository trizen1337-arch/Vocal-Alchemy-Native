#pragma once

#include <string>
#include <functional>
#include <vector>

#include "Routing.h"
#include "Sampler.h"
#include "Timeline.h"
#include "MasteringMeter.h"
#include "WavFile.h"

// Offline render of the master bus: same clip render, gain/pan law and effect
// hosting as live playback, pulled straight from the take files with no
// real-time constraint. Output is a 16-bit stereo WAV for the share sheet.

struct MixdownTrack {
    int id = 0;  // what the sampler's samples name as their track
    std::vector<ClipRef> clips;
    float gain = 1.0f;
    float pan = 0.0f;
    bool mute = false;
    bool solo = false;
    // A voice: what makes room for voices listens to it. One that is Heard is
    // only listened to and is in the mix nowhere, for a stem of the beat alone.
    enum class Voice { No, Yes, Heard } voice = Voice::No;
    std::vector<std::string> effectIds;
    std::vector<std::vector<float>> effectValues;
    std::vector<uint8_t> effectBypasses;
    std::vector<float> effectMixes;
    std::string name;  // only for messages the user reads
    Routing routing;
};

struct MixdownOptions {
    WavWriter::Format format = WavWriter::Format::I16;  // I16, I24Packed or Float32
    // Exactly this many frames, silence or tail included, instead of stopping
    // when the mix has rung out: stems have to line up at both ends. 0 = off.
    int64_t exactFrames = 0;
    std::function<bool()> cancelled;
    std::function<void(float)> progress;  // 0..1, from the rendering thread
};

// What a cancelled render or analysis returns.
extern const char* const kMixdownCancelled;

// Blocking; call off the UI thread. Renders from frame 0 to the last clip end
// or the last hit's end, plus the effect tail: at least one second, and then on
// until the mix has rung out and no effect has more to come, up to kMaxTailSeconds. The sampler's hits play
// through the same voice pool the callback uses, into their track ahead of its
// chain. Returns "" on success, else an error to show.
//
// Strict: a missing take, a missing effect or an effect that produces garbage
// fails the render rather than leaving a hole in a file that looks finished.
// The audio is written beside outPath and only takes that name once it has been
// read back whole, so a cancelled or failed render never leaves one.
std::string renderMixdown(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                          const SampleBank& bank, const HitList& hits, int sampleRate,
                          const std::string& outPath, const MixdownOptions& options = {});

// Same float signal as WAV export, *before* sample clipping/quantization.
MasteringMeasurement measureMixdown(const std::vector<MixdownTrack>& tracks, const MixdownTrack& master,
                                     const SampleBank& bank, const HitList& hits, int sampleRate,
                                     const std::function<bool()>& cancelled = {});
