// LADSPA wrapper for the fat1 / zita-at1 pitch corrector (upstream/).
//
// Copyright (C) 2026 Vocal Alchemy contributors
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Mono plugin (the host runs a pair for stereo, like the TAP effects). Takes
// the place of fat1's LV2 shell: no MIDI, the note set comes from Key + Scale.
// Port layout is the authority the UI renders from.

#include "AutoTune.h"

#include <cmath>
#include <new>

#include "upstream/retuner.h"

namespace {

enum Port : unsigned long {
    kIn = 0,
    kOut,
    kKey,      // 0..11, C = 0
    kScale,    // 0 chromatic, 1 major, 2 natural minor
    kRetune,   // seconds, fat1 "Filter": how fast the pitch is pulled to the note
    kAmount,   // 0..1, fat1 "Correction"
    kBias,     // 0..1, stickiness to the current note
    kFast,     // toggle: fat1 fast mode, ~1/8 of the latency
    kTuning,   // A4 in Hz
    kLatency,  // output: samples of delay this unit adds
    kPortCount
};

struct AutoTune {
    LV2AT::Retuner* retuner = nullptr;
    float* port[kPortCount] = {};
    int latencyNormal = 1024;
    int latencyFast = 128;
    int extra = 0;
};

int noteMask(int key, int scale) {
    static const int kMajor[7] = {0, 2, 4, 5, 7, 9, 11};
    static const int kMinor[7] = {0, 2, 3, 5, 7, 8, 10};
    if (scale <= 0 || scale > 2) return 0xFFF;
    const int* steps = scale == 1 ? kMajor : kMinor;
    key = ((key % 12) + 12) % 12;
    int mask = 0;
    for (int i = 0; i < 7; ++i) mask |= 1 << ((key + steps[i]) % 12);
    return mask;
}

inline float clampf(float v, float lo, float hi) {
    return !(v >= lo) ? lo : (v > hi ? hi : v);
}

LADSPA_Handle instantiate(const LADSPA_Descriptor*, unsigned long rate) {
    if (rate < 8000 || rate > 192000) return nullptr;
    auto* self = new (std::nothrow) AutoTune;
    if (!self) return nullptr;
    self->retuner = new (std::nothrow) LV2AT::Retuner(static_cast<int>(rate));
    if (!self->retuner) { delete self; return nullptr; }
    // Mirrors the Retuner constructor (fat1.cc instantiate/run): reads half the
    // input ring behind the write head; fast mode reads 7/16 of it ahead.
    if (rate < 64000) { self->latencyNormal = 1024; self->extra = 32; }
    else if (rate < 128000) self->latencyNormal = 2048;
    else self->latencyNormal = 4096;
    self->latencyFast = self->latencyNormal / 8;
    return self;
}

void connect(LADSPA_Handle h, unsigned long port, LADSPA_Data* data) {
    if (port < kPortCount) static_cast<AutoTune*>(h)->port[port] = data;
}

void run(LADSPA_Handle h, unsigned long n) {
    auto* self = static_cast<AutoTune*>(h);
    float** p = self->port;
    const bool fast = *p[kFast] > 0.5f;
    if (p[kLatency]) *p[kLatency] = static_cast<float>((fast ? self->latencyFast : self->latencyNormal) + self->extra);
    if (n == 0) return;
    LV2AT::Retuner& r = *self->retuner;
    r.set_fastmode(fast ? 1.0f : 0.0f);
    r.set_refpitch(clampf(*p[kTuning], 400.0f, 480.0f));
    r.set_notebias(clampf(*p[kBias], 0.0f, 1.0f));
    r.set_corrfilt(clampf(*p[kRetune], 0.02f, 0.5f));
    r.set_corrgain(clampf(*p[kAmount], 0.0f, 1.0f));
    r.set_corroffs(0.0f);
    r.set_notemask(noteMask(static_cast<int>(std::lround(*p[kKey])), static_cast<int>(std::lround(*p[kScale]))));
    r.process(static_cast<int>(n), p[kIn], p[kOut]);
}

void cleanup(LADSPA_Handle h) {
    auto* self = static_cast<AutoTune*>(h);
    delete self->retuner;
    delete self;
}

}  // namespace

const LADSPA_Descriptor* vaAutoTuneDescriptor() {
    static const LADSPA_PortDescriptor kDesc[kPortCount] = {
        LADSPA_PORT_INPUT | LADSPA_PORT_AUDIO,
        LADSPA_PORT_OUTPUT | LADSPA_PORT_AUDIO,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_INPUT | LADSPA_PORT_CONTROL,
        LADSPA_PORT_OUTPUT | LADSPA_PORT_CONTROL,
    };
    static const char* const kNames[kPortCount] = {
        "In", "Out", "Key", "Scale", "Retune (s)", "Amount", "Note hold",
        "Low latency", "Tuning A4 (Hz)", "latency",
    };
    constexpr LADSPA_PortRangeHintDescriptor kB = LADSPA_HINT_BOUNDED_BELOW | LADSPA_HINT_BOUNDED_ABOVE;
    static const LADSPA_PortRangeHint kHints[kPortCount] = {
        {0, 0, 0},
        {0, 0, 0},
        {kB | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_MINIMUM, 0.0f, 11.0f},
        {kB | LADSPA_HINT_INTEGER | LADSPA_HINT_DEFAULT_MINIMUM, 0.0f, 2.0f},
        {kB | LADSPA_HINT_LOGARITHMIC | LADSPA_HINT_DEFAULT_MIDDLE, 0.02f, 0.5f},
        {kB | LADSPA_HINT_DEFAULT_MAXIMUM, 0.0f, 1.0f},
        {kB | LADSPA_HINT_DEFAULT_MIDDLE, 0.0f, 1.0f},
        {LADSPA_HINT_TOGGLED | LADSPA_HINT_DEFAULT_0, 0.0f, 1.0f},
        {kB | LADSPA_HINT_DEFAULT_440, 400.0f, 480.0f},
        {0, 0, 0},
    };
    static LADSPA_Descriptor d = [] {
        LADSPA_Descriptor x = {};
        x.UniqueID = 0x7A1A71;
        x.Label = "va_autotune";
        x.Properties = LADSPA_PROPERTY_HARD_RT_CAPABLE;
        x.Name = "Pitch Correct (fat1, test)";
        x.Maker = "Fons Adriaensen, Robin Gareus; Vocal Alchemy wrapper";
        x.Copyright = "GPL";
        x.PortCount = kPortCount;
        x.PortDescriptors = kDesc;
        x.PortNames = kNames;
        x.PortRangeHints = kHints;
        x.instantiate = &instantiate;
        x.connect_port = &connect;
        x.run = &run;
        x.cleanup = &cleanup;
        return x;
    }();
    return &d;
}
