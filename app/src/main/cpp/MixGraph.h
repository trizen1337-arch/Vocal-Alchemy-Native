#pragma once

#include <algorithm>
#include <cmath>
#include <memory>
#include <utility>

#include "HoldBack.h"
#include "Mix.h"
#include "Routing.h"

// Frame of the audio at one point in the mixer. Keep time unwrapped until
// after subtracting the delay: just after a loop starts the effects can still
// be passing the end of the previous lap. A stopped playhead stays put.
struct MixClock {
    int64_t frame;
    int64_t start = 0, end = 0;
    bool rolling = true;

    MixClock behind(int delay) const {
        return {rolling ? frame - delay : frame, start, end, rolling};
    }

    template<class F>
    void spans(int frames, F run) const {
        int64_t at = frame;
        for (int done = 0; done < frames;) {
            int n = frames - done;
            if (end > start) {
                if (at >= end) at = start + (at - end) % (end - start);
                if (rolling && at + n > end) n = static_cast<int>(end - at);
            }
            run(done, n, at);
            at += n;
            done += n;
        }
    }
};

// Built on the control thread alongside the track array, or once at the
// beginning of a bounce. The callback only reads the prepared connections and
// owns the per-burst flags. No lookups by id or allocations in the mix loop.
class MixGraph {
    // One binary search per lane per continuous stretch. Recompute from the
    // anchors at each frame so seeks and different buffer sizes agree exactly.
    class Lane {
        const std::vector<Routing::Point>& points;
        size_t next;
        float fallback;
    public:
        Lane(const std::vector<Routing::Point>& line, int64_t at, float plain)
            : points(line), next(0), fallback(plain) {
            if (!line.empty()) next = std::upper_bound(line.begin(), line.end(), at,
                [](int64_t t, const Routing::Point& p) { return t < p.frame; }) - line.begin();
        }
        float at(int64_t t) {
            if (points.empty()) return fallback;
            if (next < points.size() && t >= points[next].frame) ++next;
            if (next == 0) return points.front().value;
            const auto& a = points[next - 1];
            if (next == points.size()) return a.value;
            const auto& b = points[next];
            const float x = static_cast<float>(t - a.frame) / static_cast<float>(b.frame - a.frame);
            return a.value + x * (b.value - a.value);
        }
    };

public:
    struct Fader {
        float gain = 0, pan = 0;
        float direct = -1;  // how open the way to the output is; below 0 not run yet
    };
    // Compensate twice. First align all insert outputs so each send and
    // direct path sees the same frame. Then align returns with the dry mix.
    struct Latency {
        int sources = 0, buses = 0;
        void add(bool bus, int late) {
            int& stage = bus ? buses : sources;
            stage = std::max(stage, std::min(late, HoldBack::kMost));
        }
        int wait(bool bus, int late) const {
            return std::max(0, (bus ? buses : sources) - late);
        }
        int total() const { return sources + buses; }
    };
    struct Node {
        int id;
        float* buffer;
        std::shared_ptr<const Routing> route;
        bool bus() const { return route->bus; }
        bool mute = false, solo = false;
        bool audible = false, direct = false;

        // Pointers within nodes are resolved after the last add().
        Node* output = nullptr;
        struct Tap {
            const Routing::Send* send;
            Node* dest;
            bool on = false;
            float open = -1;  // live only: glides to on, or a mute would click
        };
        std::vector<Tap> taps;
        Node(int id, float* buffer, std::shared_ptr<const Routing> route)
            : id(id), buffer(buffer), route(std::move(route)) {}
    };

    MixGraph() = default;
    MixGraph(const MixGraph&) = delete;
    MixGraph& operator=(const MixGraph&) = delete;

    void add(int id, float* buffer, std::shared_ptr<const Routing> route) {
        nodes.emplace_back(id, buffer, std::move(route));
    }
    void connect() {
        auto busFor = [&](int id) -> Node* {
            if (id >= 0)
                for (auto& n : nodes) if (n.id == id && n.bus()) return &n;
            return nullptr;  // missing output goes to master, missing tap is silent
        };
        for (auto& n : nodes) if (!n.bus()) {
            n.output = busFor(n.route->output);
            for (const auto& send : n.route->sends)
                if (auto* to = busFor(send.bus)) n.taps.push_back({&send, to});
        }
    }
    Node& operator[](size_t i) { return nodes[i]; }

    // Solo a source and hear it through all its buses. Solo a bus and hear
    // only the paths feeding it, without the same tracks' dry outputs.
    void paths() {
        const bool solo = std::any_of(nodes.begin(), nodes.end(), [](const Node& n) { return n.solo; });
        for (auto& n : nodes) if (n.bus()) {
            n.direct = true;
            n.audible = !n.mute && (!solo || n.solo);
        }
        for (auto& n : nodes) if (!n.bus()) {
            auto through = [&](Node* to) {
                if (n.mute || (to && to->mute) || (solo && !n.solo && !(to && to->solo))) return false;
                if (to) to->audible = true;
                return true;
            };
            n.direct = through(n.output);
            n.audible = n.direct;
            for (auto& tap : n.taps) {
                tap.on = through(tap.dest);
                n.audible |= tap.on;
            }
        }
    }

    // Called after the inserts. A pre-fader tap is before both gain and pan.
    // Only the manual controls glide. Written moves take effect at their
    // exact samples and are identical in playback, metering and exports.
    static float mix(Node& n, float* master, int frames, MixClock clock,
                     float gain, float pan, Fader* live = nullptr, float smoothing = 0) {
        if (!n.audible) gain = 0;
        Fader base = live ? *live : Fader{gain, pan, 1};
        float peak = 0;
        float* dst = n.output ? n.output->buffer : master;
        // Mute and solo open and close ways through the mixer. Live they do it
        // gliding, and land exactly on open or closed.
        auto glide = [smoothing](float& now, bool on) {
            const float to = on ? 1.0f : 0.0f;
            if (now != to && std::fabs((now += smoothing * (to - now)) - to) < 1e-4f) now = to;
            return now;
        };
        if (live && base.direct < 0) base.direct = n.direct ? 1.0f : 0.0f;
        if (live) for (auto& tap : n.taps) if (tap.open < 0) tap.open = tap.on ? 1.0f : 0.0f;
        clock.spans(frames, [&](int offset, int count, int64_t at) {
            float* buf = n.buffer + 2 * offset;
            auto send = [&](bool pre) {
                for (auto& tap : n.taps) {
                    if ((!tap.on && !(live && tap.open > 0)) || tap.send->pre != pre) continue;
                    Lane level(tap.send->automation, at, tap.send->gain);
                    float* out = tap.dest->buffer + 2 * offset;
                    for (int i = 0; i < count; ++i) {
                        float g = level.at(clock.rolling ? at + i : at);
                        if (live && tap.open != (tap.on ? 1.0f : 0.0f)) g *= glide(tap.open, tap.on);
                        out[2 * i] += buf[2 * i] * g;
                        out[2 * i + 1] += buf[2 * i + 1] * g;
                    }
                }
            };
            send(true);
            Lane volume(n.route->gain, at, 1), balance(n.route->pan, at, 0);
            for (int i = 0; i < count; ++i) {
                const int64_t frame = clock.rolling ? at + i : at;
                if (live) {
                    base.gain += smoothing * (gain - base.gain);
                    base.pan += smoothing * (pan - base.pan);
                }
                const auto g = panGains(base.gain * volume.at(frame),
                                        std::clamp(base.pan + balance.at(frame), -1.0f, 1.0f));
                const float l = buf[2 * i] *= g.l;
                const float r = buf[2 * i + 1] *= g.r;
                if (live && base.direct != (n.direct ? 1.0f : 0.0f)) {
                    const float g = glide(base.direct, n.direct);
                    dst[2 * (offset + i)] += l * g;
                    dst[2 * (offset + i) + 1] += r * g;
                } else if (n.direct) {
                    dst[2 * (offset + i)] += l;
                    dst[2 * (offset + i) + 1] += r;
                }
                peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
            }
            send(false);
        });
        if (live) *live = base;
        return peak;
    }

private:
    std::vector<Node> nodes;
};
