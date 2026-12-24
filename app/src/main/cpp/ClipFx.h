#pragma once

#include <cstdint>
#include <string>

// Edits that change how a clip sounds. Each reads a stretch of a recording and
// writes a new file; the recording is never opened for writing. Offline only:
// these allocate, take seconds, and belong on a worker thread.
struct ClipFx {
    float semitones = 0.0f;  // -12..12
    float stretch = 1.0f;    // length out / length in, 0.5..2
    bool natural = false;    // keep the voice's formants while the pitch moves
    bool reversed = false;
    bool cleaned = false;    // take steady background noise down
    // The WAV of what the speaker played during the recording, frame for frame
    // with it: takes that back out of the voice first. Empty for no.
    std::string played;
};

// Renders [srcStart, srcStart + length) of the WAV at inPath into a 32-bit
// float WAV at outPath, round(length * stretch) frames long, with the source's
// channel count. "" on success, else a short reason; on failure whatever is at
// outPath is not a result.
std::string renderClipFx(const std::string& inPath, int64_t srcStart, int64_t length,
                         const std::string& outPath, const ClipFx& fx);

// How loud the voice in that range is while it sounds: the RMS in dBFS of its
// active moments, pauses and rumble left out. -120 when there is no voice to
// speak of, or nothing but steady noise.
float voiceLevel(const std::string& path, int64_t srcStart, int64_t length);

// The largest sample magnitude in that range, over all channels; 0 when it
// can't be read.
float clipPeak(const std::string& path, int64_t srcStart, int64_t length);
