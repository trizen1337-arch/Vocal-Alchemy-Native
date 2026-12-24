// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "Instrument.h"
#include <filesystem>
#include <functional>
#include <vector>

namespace va::instruments {
// A stretch of a freeze that has sound in it.
struct Span { uint64_t inFile=0, at=0, frames=0; };
// First safe integration seam: immutable derived audio, not a second live
// engine. Worker only. Caller has already validated/pinned the SF2 and note
// recipe; the cache name must be unique in internal storage. No overwrite.
bool freeze(const std::string& soundFont, Config config, int bank, int program,
            const std::vector<Event>& events, uint64_t frames,
            const std::filesystem::path& out, std::string& error,
            const std::function<bool()>& cancel = {},
            const std::function<void(double)>& progress = {},
            // Given a list, the file holds only what sounds, end to end, and
            // the list says where each piece belongs. Nothing sounding at all
            // is a success with an empty list and no file.
            std::vector<Span>* spans = nullptr);
}
