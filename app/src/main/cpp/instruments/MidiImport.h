// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "Instrument.h"
namespace va::instruments {
struct MidiImport {
    std::vector<Event> events;
    uint64_t frames=0;
};
// Single-preset revoice of a user-selected SMF 0/1. Retains PPQ tempo map,
// notes and supported performance controls. Refuses unsupported timing,
// SysEx, mid-song patch changes, overlapping same-pitch notes or ambiguous
// malformed tracks rather than rendering something different silently.
bool readMidi(const std::string& path,MidiImport& out,std::string& error);
}
