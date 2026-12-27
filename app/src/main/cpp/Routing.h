#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

// Frame numbers are on the song timeline. A bus is a return: it takes no
// input from disk and always goes to the master, so cycles are impossible.
struct Routing {
    struct Point {
        int64_t frame;
        float value;
    };
    struct Send {
        int bus;
        float gain;
        bool pre;
        std::vector<Point> automation;  // absolute level
    };
    bool bus = false;
    int output = -1;  // master, or the id of a bus
    std::vector<Send> sends;
    std::vector<Point> gain, pan;  // multiplier and offset from the fader

    // Control/render thread only. Last edit wins at a duplicate time.
    void prepare() {
        auto clean = [](std::vector<Point>& line, float low, float high) {
            line.erase(std::remove_if(line.begin(), line.end(), [](const Point& p) {
                return p.frame < 0 || !std::isfinite(p.value);
            }), line.end());
            std::stable_sort(line.begin(), line.end(), [](const Point& a, const Point& b) {
                return a.frame < b.frame;
            });
            size_t n = 0;
            for (Point p : line) {
                if (n && p.frame == line[n - 1].frame) --n;
                line[n++] = {p.frame, std::clamp(p.value, low, high)};
            }
            line.resize(n);
        };
        clean(gain, 0, 2);
        clean(pan, -2, 2);
        if (bus) {
            output = -1;
            sends.clear();
        }
        for (auto& s : sends) {
            s.gain = std::isfinite(s.gain) ? std::clamp(s.gain, 0.0f, 1.0f) : 0.0f;
            clean(s.automation, 0, 1);
        }
    }
};
