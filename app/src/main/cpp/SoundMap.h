#pragma once

#include <cstdint>
#include <string>
#include <vector>

// What a recording does over time, in numbers small enough to keep: level, peak
// and the strength of eight octaves for every hop of about 10 ms. What they mean
// (a pause, a hit, a change) is worked out from them in model/Segments.kt, which
// is why nothing here knows about voices, drums or styles.
//
// Asked for in stretches: a hop comes out the same whichever stretch it was
// asked in, so whoever asks can stop between two of them, and only one stretch
// of sound is ever read at a time. Never on the audio thread.

constexpr int kMapBands = 8;
// The lowest is everything under 125 Hz, the highest 8 to 16 kHz.
constexpr float kMapEdges[kMapBands + 1] = {25, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
constexpr int kMapValues = 2 + kMapBands;  // RMS, peak, then the bands
constexpr float kMapNothing = -140.0f;     // dB, also for bands the recording is too slow to hold

// kMapValues numbers in dB full scale for each hop from [firstHop] on, hop 0
// starting at frame [srcStart] of the file. A stereo file is measured by the
// power of both sides, so that sides out of step don't cancel. A hop is in only
// when all of its frames are in the file. Empty when it can't be read.
std::vector<float> soundMap(const std::string& path, int64_t srcStart, int hopFrames,
                            int64_t firstHop, int hops);

// Where exactly to cut near each of [frames]: the engine's fades are about a
// millisecond, a hop is ten.
enum CutSpot {
    kCutPause = 0,   // the quietest moment within 25 ms
    kCutAttack = 1,  // right before whatever starts there
    kCutPlain = 2,   // where the wave is at rest, within 3 ms
};
std::vector<int64_t> cutSpots(const std::string& path, const std::vector<int64_t>& frames,
                              const std::vector<int32_t>& kinds);
