#pragma once
#include <array>
#include <atomic>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include "HoldBack.h"

// Prototype for a stereo insert between runChain and MixGraph::mix.
// One mixer producer, one helper consumer. Transport copies fixed-size
// blocks. The audio callback never waits for the helper or owns a plug-in.
class LiveInsert {
public:
    static constexpr int frames = 128;
    using Audio = std::array<float, frames * 2>;
    struct Packet {
        uint64_t index;
        Audio audio;
        int32_t at, start, end;
    };
private:
    static_assert(std::atomic<unsigned>::is_always_lock_free);
    struct Queue {
        std::array<Packet, 32> data{};
        std::atomic<unsigned> head{0}, tail{0};
        bool push(const Packet& in) {
            const auto pos = head.load(std::memory_order_relaxed);
            if (pos - tail.load(std::memory_order_acquire) >= data.size()) return false;
            data[pos % data.size()] = in;
            head.store(pos + 1, std::memory_order_release);
            return true;
        }
        const Packet* next() const {
            const auto pos = tail.load(std::memory_order_relaxed);
            return pos == head.load(std::memory_order_acquire) ? nullptr : &data[pos % data.size()];
        }
        void pop() { tail.fetch_add(1, std::memory_order_release); }
    } requests, replies;
    std::array<float, 2 * (HoldBack::kMost + 1)> dry{};
    uint64_t index = 0;
    int cursor = 0;
    int buffering = 0, delay = 0;
    float wet = 0;
public:
    // Configure only before publishing a fresh instance. Replace on seek,
    // latency change or helper restart to prevent old results leaking through.
    bool prepare(int blocks, int pluginFrames, int chainFrames) {
        if (blocks < 1 || blocks >= 32 || pluginFrames < 0 || chainFrames < 0 ||
            chainFrames > HoldBack::kMost ||
            pluginFrames > HoldBack::kMost - chainFrames - frames * blocks) return false;
        buffering = blocks;
        delay = blocks * frames + pluginFrames;
        return true;
    }
    int latency() const { return delay; }
    bool take(Packet& out) {
        const auto* p = requests.next();
        if (!p) return false;
        out = *p;
        requests.pop();
        return true;
    }
    bool returnProcessed(const Packet& packet) { return replies.push(packet); }

    // Mixer thread. Late replies are discarded, never played a block late.
    // Keep feeding bypassed plug-ins so their internal state stays current.
    bool process(float* stereo, bool bypass, int at = -1, int start = 0, int end = 0) {
        if (!delay) return false;
        Packet request;
        request.index = index;
        request.at = at; request.start = start; request.end = end;
        std::copy_n(stereo, frames * 2, request.audio.begin());
        requests.push(request);
        const Packet* result = nullptr;
        if (index >= uint64_t(buffering)) {
            const auto expected = index - buffering;
            for (int count = 0; count < 32; ++count) {
                const auto* p = replies.next();
                if (!p || p->index > expected) break;
                if (p->index == expected) { result = p; break; }
                replies.pop();
            }
        }
        const bool valid = result && std::all_of(result->audio.begin(), result->audio.end(),
                                                [](float x) { return std::isfinite(x); });
        for (int i = 0; i < frames; ++i) {
            wet = !valid ? 0.f : std::clamp(wet + (bypass ? -1.f : 1.f) / frames, 0.f, 1.f);
            for (int c = 0; c < 2; ++c) {
                float& d = dry[2 * cursor + c];
                auto& x = stereo[2 * i + c];
                const float original = x;
                x = wet == 0.f ? d : d * (1.f - wet) + result->audio[2 * i + c] * wet;
                d = original;
            }
            if (++cursor == delay) cursor = 0;
        }
        if (result) replies.pop();
        ++index;
        return valid;
    }
};
