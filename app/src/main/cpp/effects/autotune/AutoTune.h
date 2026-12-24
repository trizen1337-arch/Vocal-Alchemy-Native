#pragma once
// Pitch correction built on fat1 (x42-autotune), itself zita-at1's Retuner.
// SPDX-License-Identifier: GPL-3.0-or-later
#include "../ladspa.h"
const LADSPA_Descriptor* vaAutoTuneDescriptor();
