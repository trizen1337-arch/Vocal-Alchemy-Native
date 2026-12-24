// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "Instrument.h"
#include <filesystem>
#include <functional>

namespace va::instruments {
// First safe integration seam: immutable derived audio, not a second live
// engine. Worker only. Caller has already validated/pinned the SF2 and note
// recipe; the cache name must be unique in internal storage. No overwrite.
bool freeze(const std::string& soundFont, Config config, int bank, int program,
            const std::vector<Event>& events, uint64_t frames,
            const std::filesystem::path& out, std::string& error,
            const std::function<bool()>& cancel = {},
            const std::function<void(double)>& progress = {});
}
