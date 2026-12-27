// PAW built-in effects: 3-band EQ, compressor, stereo delay, reverb,
// chorus, noise gate, peak limiter, resonant filter.
//
// Copyright (C) 2026 PAW contributors
//
// This program is free software: you can redistribute it and/or modify it
// under the terms of the GNU General Public License as published by the Free
// Software Foundation, either version 3 of the License, or (at your option)
// any later version.
//
// This program is distributed in the hope that it will be useful, but WITHOUT
// ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
// FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
// more details. You should have received a copy of the GNU General Public
// License along with this program. If not, see <https://www.gnu.org/licenses/>.
//
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include <cstdint>

#include "ladspa.h"

// The built-ins are plain LADSPA descriptors compiled into the engine, with
// no dlopen, so the host code, the parameter UI and the preset format have a
// single path for our effects and for third-party plugins alike.
//
// All of them are stereo (2 audio in, 2 audio out), in-place safe and hard
// real-time capable. Control ports come first; see BuiltinEffects.cpp for the
// port tables, which are the authority the UI renders from.
constexpr unsigned long kPawBuiltinCount = 49;

// Descriptor for built-in `index`; nullptr at or past kPawBuiltinCount.
// Mirrors the LADSPA `ladspa_descriptor` entry point so callers can walk it
// the same way.
const LADSPA_Descriptor* pawBuiltinDescriptor(unsigned long index);

// The built-ins that move with the song (LADSPA has no word for that): their
// handle is told where the song is before each run, or not at all while it
// stands still, and then they run on by themselves.
bool pawFollowsSong(const LADSPA_Descriptor* d);
void pawSongPosition(const LADSPA_Descriptor* d, LADSPA_Handle handle, int64_t frame);

// The one that listens to the song's voices: its handle is told what they sing
// during the next run, mono and as it was recorded, or null when nobody does.
bool pawHearsVoices(const LADSPA_Descriptor* d);
void pawVoices(const LADSPA_Descriptor* d, LADSPA_Handle handle, const float* voices);

// The last n frames that came out of an effect that keeps them for a picture;
// false for the others. From any thread.
bool pawScope(const LADSPA_Descriptor* d, LADSPA_Handle handle, float* out, unsigned n);

// True for a control the effect moves over to by itself, however far it jumps:
// smoothing it on the way there would only pass through times nobody asked for.
bool pawTakesAtOnce(const LADSPA_Descriptor* d, unsigned long port);

// How many frames later the sound comes out than it went in, 0 for most. What
// an effect adds of its own (an echo, a second voice) doesn't count. The pitch
// movers wander around this figure by half a cycle of the voice.
int pawLateness(const LADSPA_Descriptor* d, double rate);

// The longest an effect can keep sound to itself, in frames, as its controls
// stand (one value per control port, in port order): a delay is silent from one
// repeat to the next, and by then nobody can hear that there is more to come.
// Once nothing went in and nothing came out for this long, it is empty.
// -1 for one that isn't ours: it might keep anything.
int64_t pawKeeps(const LADSPA_Descriptor* d, const float* controls, double rate);

// The sound as it went in, as late as pawLateness says and with its phase
// turned as the effect turns it, for blending the two: beside the last run of
// n frames. False for effects that leave the phase alone; n = 0 only asks.
bool pawDrySide(const LADSPA_Descriptor* d, LADSPA_Handle handle, float* l, float* r, unsigned long n);
