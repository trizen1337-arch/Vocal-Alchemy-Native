#pragma once
#include "LiveInsert.h"
#include <chrono>
#include <thread>
#include <cstring>

// The page drains the same shared WebAssembly memory the audio worklet writes.
// Changes publish between callbacks. Only the bounced-file worker may wait.
namespace DesktopFx {
constexpr int count = 4, buffers = 16, empty = -999;
struct Slot {
    std::atomic<int> track{empty}, misses{0};
    std::atomic<bool> bypass{false};
    int rate = 0, latency = 0;
    LiveInsert live;
    LiveInsert::Packet packet;
};
inline Slot slots[count];
inline std::atomic<int> readers{0}, revision{0};
struct Read {
    Read() { ++readers; }
    ~Read() { --readers; }
};
inline Slot* find(int track) {
    for (auto& s : slots) if (s.track.load() == track) return &s;
    return nullptr;
}
inline int delay(int track, int builtIn) {
    if (auto s = find(track)) {
        const int total = s->live.latency() + builtIn;
        if (total <= HoldBack::kMost) return total;
    }
    return builtIn;
}
inline void process(int track, float* data, int frames, int builtIn, int at = -1, int start = 0, int end = 0) {
    if (auto s = find(track)) {
        if (frames != LiveInsert::frames || delay(track, builtIn) == builtIn) { ++s->misses; return; }
        if (!s->live.process(data, s->bypass, at, start, end)) ++s->misses;
    }
}
// One outstanding job, serialized by the mixdown worker. Ownership passes via
// phase (0 idle, 1 ready, 2 copied to page, 3 done, 4 failed). A ticket guards
// against late replies from a cancelled job or a previous project.
struct Job {
    std::atomic<int> phase{0};
    int ticket = 0, slot = 0, frames = 0, first = 0, at = 0;
    float data[8192];
};
inline Job job;
inline std::atomic_flag exporting = ATOMIC_FLAG_INIT;
struct Bounce {
    const int version = revision.load();
    int id[count], late[count], rate[count];
    bool started[count]{}, active = false, valid = true;
    Bounce() {
        Read read;
        for (int i = 0; i < count; ++i) {
            auto& s = slots[i];
            id[i] = s.bypass ? empty : s.track.load();
            if (id[i] == empty) continue;
            late[i] = s.latency;
            rate[i] = s.rate;
            if (!active) {
                if (exporting.test_and_set()) { valid = false; return; }
                active = true;
            }
        }
    }
    ~Bounce() { if (active) exporting.clear(); }
    int delay(int track) const {
        for (int i = 0; i < count; ++i) if (id[i] == track) return late[i];
        return 0;
    }
    bool process(int track, float* pcm, int frames, int hz, int at) {
        if (revision != version) return false;
        for (int i = 0; i < count; ++i) if (id[i] == track) {
            if (rate[i] != hz || frames > 4096 || job.phase != 0) return false;
            job.at = at; job.slot = i; job.frames = frames; job.first = !started[i]; started[i] = true;
            ++job.ticket;
            std::memcpy(job.data, pcm, frames * 8);
            job.phase = 1;
            const auto end = std::chrono::steady_clock::now() + std::chrono::seconds(15);
            while (job.phase < 3) {
                if (revision != version || std::chrono::steady_clock::now() > end) {
                    int pending = job.phase.load();
                    while (pending == -1 || !job.phase.compare_exchange_weak(pending, 0))
                        pending = job.phase.load();
                    return false;
                }
                std::this_thread::sleep_for(std::chrono::milliseconds(1));
            }
            const bool success = job.phase == 3 && revision == version;
            if (success) std::memcpy(pcm, job.data, frames * 8);
            job.phase = 0;
            return success;
        }
        return true;
    }
};
}
