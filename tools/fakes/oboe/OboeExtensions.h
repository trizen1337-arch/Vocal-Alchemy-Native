#pragma once
// AudioEngine asks for this on Android only, and tools/instrument_checks builds
// it for Android with the simulated device. That one says itself whether its
// input dropouts can be believed, which is what the engine wants to know.
#include "Oboe.h"

namespace oboe {
struct OboeExtensions {
    static bool isMMapUsed(AudioStream* stream) { return stream && stream->reportsInputXruns(); }
};
}  // namespace oboe
