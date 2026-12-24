// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <vector>

namespace va::analysis {
struct Candidate {
    int root; // pitch class: C=0, C#=1, ... B=11
    bool minor;
    double score; // cosine similarity, not a calibrated probability
};
struct Tempo {
    double pulseBpm;
    double confidence; // heuristic, not probability of true metrical beat
    std::vector<double> alternatives; // half/double candidates, user chooses
    std::optional<double> pulseOffsetSec; // relative to file start, not bar 1
    std::string evidence;
};
struct Key {
    std::vector<Candidate> candidates; // may contain low-confidence ranking
    double confidence = 0.0; // heuristic, not probability
    bool suggest = false;
};
struct Result {
    std::optional<Tempo> tempo;
    Key key;
    int64_t framesAnalyzed = 0;
    int sampleRate = 0;
    bool partial = false;
    bool canceled = false;
    std::string error;
};
// Offline-only; call from worker. Immutable source file from existing take importer.
// Cancellation callback is evaluated between 512-frame hops; progress 0..1.
// Max first 90 s, 32-96 kHz input, mono/stereo; never applies detected metadata.
Result analyzeWav(const std::string& path,
                  const std::function<bool()>& canceled = {},
                  const std::function<void(double)>& progress = {});
std::string json(const Result& result);
}
