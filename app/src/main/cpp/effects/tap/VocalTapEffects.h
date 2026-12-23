#pragma once
#include "../ladspa.h"
constexpr unsigned long kVocalTapCount = 2;
const LADSPA_Descriptor* vaVocalTapDescriptor(unsigned long index);
