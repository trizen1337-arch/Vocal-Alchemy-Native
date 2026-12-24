#pragma once
#include <cmath>
#include <cstdint>
#include <limits>
#include <mutex>
#include <string>
#include "mastering/libebur128/ebur128/ebur128.h"

// libebur128 v1.2.6 rebuilds tables of its own on init, shared by every meter:
// whoever touches one holds this.
std::mutex& ebur128Mutex();

// Full-song measured audio, before quantization/clipping. Negative infinity
// represents silence/no gated blocks, not 0 LUFS or a made-up gain target.
struct MasteringMeasurement {
    double integratedLufs = -std::numeric_limits<double>::infinity();
    double samplePeakDbfs = -std::numeric_limits<double>::infinity();
    double truePeakDbtp = -std::numeric_limits<double>::infinity();
    uint64_t frames = 0;
    uint64_t clippedSamples = 0; // samples outside [-1,+1], before export clipping
    std::string error;
    std::string toJson() const;
};

// Streaming bounded-memory libebur128 meter. Offline only, stereo float.
// The final FIR delay is flushed for true peak after integrated loudness has
// been read. Additional zeros do not count toward reported frames/loudness.
class MasteringMeter {
public:
    explicit MasteringMeter(int sampleRate);
    ~MasteringMeter();
    MasteringMeter(const MasteringMeter&) = delete;
    MasteringMeter& operator=(const MasteringMeter&) = delete;
    bool add(const float* stereo, size_t frames);
    MasteringMeasurement finish();
private:
    ebur128_state* state_ = nullptr;
    MasteringMeasurement result_;
    bool finished_ = false;
};
