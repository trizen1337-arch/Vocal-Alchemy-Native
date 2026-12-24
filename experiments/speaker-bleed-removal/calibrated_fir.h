// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "speaker_cleanup.h"
namespace va::speaker::detail {
// Fits a raw-domain, causal FIR on known playback-only audio, then subtracts
// its predicted echo. Slow scalar gain/delay adjustments use local coherence
// rather than changing the microphone signal's spectral envelope.
bool predictAndRemove(const float* mic,const float* ref,int channels,std::size_t frames,
                      int shift,const Config& config,float* output,double& before,double& after,
                      const Cancel& cancel);
}
