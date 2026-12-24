// SPDX-License-Identifier: GPL-3.0-or-later
#include "LiveKeys.h"

#include <sys/resource.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <utility>

namespace va::instruments {
namespace {
constexpr int kFrameBytes = 2 * sizeof(float);
constexpr int kLeast = 256;           // frames kept ready, at least: 5 ms
constexpr int kMost = 960;             // and at most this much more on a phone that falls behind
constexpr int kTail = 48000 / 4;      // quiet for this long, and the thread rests
constexpr float kQuiet = 1e-5f;
}

LiveKeys::LiveKeys() {
    sem_init(&mWake, 0, 0);
    mThread = std::thread([this] { run(); });
}

LiveKeys::~LiveKeys() {
    mQuit.store(true);
    sem_post(&mWake);
    if (mThread.joinable()) mThread.join();
    sem_destroy(&mWake);
}

void LiveKeys::push(Command c) {
    {
        std::lock_guard<std::mutex> lock(mMutex);
        mCommands.push_back(std::move(c));
    }
    sem_post(&mWake);
}

void LiveKeys::select(const std::string& font, int bank, int program, float gain) {
    push({Command::Select, bank, program, font, gain});
}
void LiveKeys::note(int pitch, int velocity) { push({Command::Note, pitch, velocity, {}, 0.0f}); }
void LiveKeys::sustain(bool down) { push({Command::Sustain, down ? 1 : 0, 0, {}, 0.0f}); }
void LiveKeys::allOff() { push({Command::Off, 0, 0, {}, 0.0f}); }

std::string LiveKeys::error() {
    std::lock_guard<std::mutex> lock(mMutex);
    return mError;
}

void LiveKeys::mixInto(float* stereo, int frames) {
    mBurst.store(frames, std::memory_order_relaxed);
    std::array<float, 512> chunk;
    int done = 0;
    while (done < frames) {
        const int want = std::min<int>(frames - done, chunk.size() / 2);
        const int got = static_cast<int>(mRing.read(reinterpret_cast<uint8_t*>(chunk.data()), want * kFrameBytes)) / kFrameBytes;
        for (int i = 0; i < 2 * got; ++i) stereo[2 * done + i] += chunk[i];
        done += got;
        if (got < want) {
            mLate.fetch_add(1, std::memory_order_relaxed);
            break;
        }
    }
    sem_post(&mWake);  // allowed in a signal handler, and so here
}

void LiveKeys::run() {
    (void)setpriority(PRIO_PROCESS, static_cast<id_t>(syscall(SYS_gettid)), -16);
    Instrument synth;
    std::string font;  // what is loaded, so that a change of patch is quick
    float gain = 0.0f;
    std::vector<Command> todo;
    std::array<float, 128> block{};  // one quantum
    int quiet = 0;
    bool sounding = false;
    int64_t seenLate = 0;
    int extra = 0;
    while (!mQuit.load(std::memory_order_acquire)) {
        if (sounding) {
            // The callback posts after every burst; the time limit is for when
            // there is none.
            timespec until{};
            clock_gettime(CLOCK_REALTIME, &until);
            until.tv_nsec += 20'000'000;
            if (until.tv_nsec >= 1'000'000'000) { until.tv_nsec -= 1'000'000'000; ++until.tv_sec; }
            sem_timedwait(&mWake, &until);
        } else {
            sem_wait(&mWake);
        }
        while (sem_trywait(&mWake) == 0) {}
        todo.clear();
        {
            std::lock_guard<std::mutex> lock(mMutex);
            todo.swap(mCommands);
        }
        // Only the last sound asked for is loaded, and only keys after it count.
        for (size_t i = todo.size(); i-- > 0;)
            if (todo[i].kind == Command::Select) { todo.erase(todo.begin(), todo.begin() + static_cast<long>(i)); break; }
        for (const Command& c : todo) switch (c.kind) {
            case Command::Select: {
                mReady.store(false, std::memory_order_release);
                extra = 0;
                std::string why;
                bool ok = !c.font.empty();
                if (ok && (c.font != font || c.gain != gain)) {
                    font.clear();
                    ok = synth.open(c.font, {48000, 64, c.gain}, why);
                    if (ok) { font = c.font; gain = c.gain; }
                }
                ok = ok && synth.playLive(c.a, c.b, why);
                {
                    std::lock_guard<std::mutex> lock(mMutex);
                    mError = why;
                    // Pressed while it loaded: too late to be music.
                    mCommands.erase(std::remove_if(mCommands.begin(), mCommands.end(), [](const Command& k) {
                        return k.kind == Command::Note && k.b > 0;
                    }), mCommands.end());
                }
                mReady.store(ok, std::memory_order_release);
                break;
            }
            case Command::Note:
                if (!mReady.load(std::memory_order_relaxed)) break;
                synth.noteLive(c.a, c.b);
                if (c.b > 0) { sounding = true; quiet = 0; }
                break;
            case Command::Sustain: synth.sustainLive(c.a != 0); break;
            case Command::Off: for (int n = 0; n < 128; ++n) synth.noteLive(n, 0); synth.sustainLive(false); break;
        }
        if (!sounding) continue;
        // Two bursts, so that the callback never waits for this thread's turn.
        // Each time it did run dry, a little more from now on: a click now and
        // then is worse than two milliseconds.
        if (const int64_t late = mLate.load(std::memory_order_relaxed); late != seenLate) {
            seenLate = late;
            extra = std::min(extra + 96, kMost);
        }
        const size_t ahead = static_cast<size_t>(std::max(kLeast, 2 * mBurst.load(std::memory_order_relaxed)) + extra) * kFrameBytes;
        while (mRing.availableToRead() < ahead) {
            std::string why;
            if (!synth.render(block.data(), static_cast<int>(block.size() / 2), why)) block.fill(0.0f);
            float top = 0.0f;
            for (float v : block) top = std::max(top, std::fabs(v));
            quiet = top > kQuiet ? 0 : quiet + static_cast<int>(block.size() / 2);
            if (!mRing.write(reinterpret_cast<const uint8_t*>(block.data()), sizeof block)) break;
        }
        if (!mActive.load(std::memory_order_relaxed)) mActive.store(true, std::memory_order_release);
        if (quiet > kTail && synth.silence() > 0) {
            // Handed back empty: the callback stops looking before the ring
            // is touched again, and what is left in it is silence.
            mActive.store(false, std::memory_order_release);
            sounding = false;
        }
    }
}

}  // namespace va::instruments
