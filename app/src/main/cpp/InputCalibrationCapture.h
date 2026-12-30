#pragma once

#include "InputCalibration.h"

#include <cstring>
#include <thread>
#include <utility>

// Control operations are serialized by AudioEngine. The audio callback has one
// producer and only claims a prepared window for the duration of one memcpy.
class InputCalibrationCapture {
public:
    enum Phase { Idle, Quiet, QuietDone, Ready, Performance, Complete, Writing };
    enum class Failure { None, AnalysisGap, CaptureInterrupted, Monitoring };
    struct Windows {
        AudioRouteReport route;
        std::vector<uint8_t> quiet, performance;
    };

    void begin(const AudioRouteReport& route) {
        clear();
        windows.route = route;
        stride = route.channels * AudioRouteReport::sampleBytes(route.format);
        windows.quiet.resize(size_t(route.rate) * 2 * stride);
        windows.performance.resize(size_t(route.rate) * 3 * stride);
        phase.store(Quiet, std::memory_order_release);
    }

    Phase state() const { return phase.load(std::memory_order_acquire); }
    Failure failure() const { return error.load(std::memory_order_acquire); }

    void quietAccepted() { phase.store(Ready, std::memory_order_release); }
    void next() {
        used = 0;
        phase.store(Performance, std::memory_order_release);
    }
    void interrupted() {
        if (state() != Idle) error.store(Failure::CaptureInterrupted, std::memory_order_release);
    }

    void monitoring() {
        const auto active = state();
        if (active == Quiet || active == Performance) {
            Failure expected = Failure::None;
            error.compare_exchange_strong(expected, Failure::Monitoring);
        }
    }

    void offer(const uint8_t* data, size_t frames, size_t frameBytes) {
        Phase active = phase.load(std::memory_order_acquire);
        if (active != Quiet && active != Performance) return;
        if (!phase.compare_exchange_strong(active, Writing, std::memory_order_acquire)) return;
        if (frameBytes != stride || !data) {
            Failure expected = Failure::None;
            error.compare_exchange_strong(expected, Failure::AnalysisGap);
        }
        auto& target = active == Quiet ? windows.quiet : windows.performance;
        if (failure() == Failure::None) {
            const size_t count = std::min(frames, (target.size() - used) / stride) * stride;
            std::memcpy(target.data() + used, data, count);
            used += count;
        }
        const auto finished = active == Quiet ? QuietDone : Complete;
        phase.store(used == target.size() ? finished : active, std::memory_order_release);
    }

    void clear() {
        detach();
        windows = {};
    }
    Windows take() {
        detach();
        return std::exchange(windows, {});
    }

private:
    void detach() {
        Phase was = state();
        do {
            if (was == Writing) {
                std::this_thread::yield();
                was = state();
            } else if (phase.compare_exchange_weak(was, Idle, std::memory_order_acq_rel)) break;
        } while (true);
        error.store(Failure::None, std::memory_order_relaxed);
        used = 0;
    }

    std::atomic<Phase> phase{Idle};
    std::atomic<Failure> error{Failure::None};
    Windows windows;
    size_t stride = 0, used = 0;
};
