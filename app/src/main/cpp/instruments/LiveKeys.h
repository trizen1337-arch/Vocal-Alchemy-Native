// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <atomic>
#include <cstdint>
#include <mutex>
#include <semaphore.h>
#include <string>
#include <thread>
#include <vector>

#include "../LiveSource.h"
#include "../RingBuffer.h"
#include "Instrument.h"

namespace va::instruments {

// The sound of a keyboard being played. A thread of its own holds the synth
// and keeps a few milliseconds of sound ahead of the audio callback, which
// only copies them out: nothing FluidSynth does can hold up the callback.
// With no key down and nothing ringing the thread sleeps.
class LiveKeys : public LiveSource {
public:
    LiveKeys();
    ~LiveKeys() override;

    // Takes a sound; "" for none. Returns at once: loading happens on the
    // thread, keys pressed meanwhile are dropped. A sound that can't be had
    // leaves silence and shows in error().
    void select(const std::string& soundFont, int bank, int program, float gain);
    void note(int pitch, int velocity);  // 0 lets go
    void sustain(bool down);
    void allOff();
    // Why the last select() didn't work; "" when it did or is under way.
    std::string error();
    bool ready() const { return mReady.load(std::memory_order_acquire); }
    // Bursts that found too little sound waiting, since the start.
    int64_t late() const { return mLate.load(std::memory_order_relaxed); }

    // LiveSource, on the audio callback.
    bool active() const override { return mActive.load(std::memory_order_acquire); }
    void mixInto(float* stereo, int frames) override;

private:
    struct Command {
        enum Kind { Select, Note, Sustain, Off } kind;
        int a = 0, b = 0;
        std::string font;
        float gain = 0.0f;
    };
    void push(Command c);
    void run();

    std::mutex mMutex;  // mCommands, mError; never taken by the callback
    std::vector<Command> mCommands;
    std::string mError;
    sem_t mWake;
    std::atomic<bool> mQuit{false}, mReady{false}, mActive{false};
    std::atomic<int> mBurst{192};
    std::atomic<int64_t> mLate{0};
    RingBuffer mRing{1u << 16};  // 8192 frames
    std::thread mThread;
};

}  // namespace va::instruments
