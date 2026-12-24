// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstddef>
#include <functional>

namespace va::speaker {
constexpr int kRate = 48000;
enum class Backend { CalibratedReference, SpeexAdaptive };
struct Config {
    Backend backend = Backend::CalibratedReference;
    // Known initial playback-only segment. Never classify vocals as calibration automatically.
    // Zero allows a provisional, unqualified preview.
    std::size_t calibrationFrames = 0;
    int maxDelayFrames = 24000;  // up to 500 ms
    int tailMs = 200;            // maximum remaining acoustic delay + reverb
    float strength = 1.f;        // 0 = exact raw, 1 = fully cleaned
};
enum class Outcome { Cleaned, Unverified, RawBypass, Invalid, Cancelled };
struct Result {
    Outcome outcome = Outcome::Invalid;
    int measuredDelayFrames = -1;
    float correlation = 0;
    float calibrationReductionDb = 0; // full-strength estimate on known playback-only audio
    const char* reason = "";
};
using Cancel = std::function<bool()>;

// All arrays use capture-clock frame indexes, 48 kHz, normalized PCM.
// Reference is precisely what was rendered to the playback endpoint, mono or
// interleaved stereo. Both arrays MUST cover exactly frames (including pre-roll); referenceFrames is
// the number of frames, not scalar samples. The output capacity is in mono frames.
// output must be separate from both immutable inputs. This is offline only;
// never call on the Oboe callback. Cancellation never returns partial cleaned audio.
// No references to buffers survive this call. A preview is not an edit: persist
// the untouched take and reference independently, and use a new derived asset.
Result clean(const float* mic, const float* reference, int referenceChannels,
             std::size_t frames, std::size_t referenceFrames, float* output, std::size_t outputCapacity,
             const Config& config = {},
             const Cancel& cancel = {});

} // namespace va::speaker
