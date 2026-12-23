#pragma once

#include <atomic>
#include <cstdint>
#include <vector>

// Measures the round trip a take has to be shifted by: chirps go out, the
// input is recorded beside them, and the delay between the two is the number
// of frames a sound heard at the playhead arrives late in a recording. The
// output and input are counted from the same burst, exactly as the playhead
// and a take are, so the result needs no conversion.
//
// Threads: start, analyze and cancel belong to control threads; beginBurst
// and process to the audio callback, which only copies into buffers start()
// sized beforehand. start() refuses to touch those buffers until two bursts
// have begun since the callback could last have been using them.
class LatencyProbe {
public:
    static constexpr int kIdle = 0;
    static constexpr int kRunning = 1;
    static constexpr int kDone = 2;
    static constexpr int kChirps = 6;

    // False while a previous run may still be in the callback's hands.
    bool start(int sampleRate, uint64_t tick);
    void cancel() {
        int e = kRunning;
        if (mState.compare_exchange_strong(e, kIdle))
            mCancelTick = mLastTick.load(std::memory_order_relaxed);
    }
    int state() const { return mState.load(std::memory_order_acquire); }
    // Frames, or -1 when fewer than four chirps agree. Moves back to idle.
    int analyze();

    void beginBurst(uint64_t tick) { mLastTick.store(tick, std::memory_order_relaxed); }
    // Adds the chirps to stereo out and records the stereo input.
    void process(float* out, int frames, const float* in, int inFrames);

    // The measurement itself, on plain buffers: rec holds mono input counted
    // from the frame the first output frame went out in.
    static int measure(const std::vector<float>& rec, const std::vector<float>& chirp,
                       int firstAt, int spacing, int maxDelay);
    static std::vector<float> makeChirp(int sampleRate);

private:
    std::atomic<int> mState{kIdle};
    std::atomic<uint64_t> mLastTick{0};
    uint64_t mCancelTick = 0;  // control side; 0 = never cancelled
    std::vector<float> mChirp, mRec;
    int mFirstAt = 0, mSpacing = 0, mMaxDelay = 0;
    int mOutPos = 0, mInPos = 0;  // callback only while running
};
