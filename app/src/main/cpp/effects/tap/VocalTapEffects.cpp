#include "VocalTapEffects.h"
extern "C" const LADSPA_Descriptor* va_tap_deesser_descriptor(unsigned long index);
extern "C" const LADSPA_Descriptor* va_tap_tubewarmth_descriptor(unsigned long index);
const LADSPA_Descriptor* vaVocalTapDescriptor(unsigned long index) {
    if (index == 0) return va_tap_deesser_descriptor(0);
    if (index == 1) return va_tap_tubewarmth_descriptor(0);
    return nullptr;
}
