// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstdint>
#include <memory>
#include <functional>
#include <string>
#include <vector>

namespace va::instruments {
// Worker-owned prototype. No FluidSynth audio driver, MIDI driver, filesystem IO
// during rendering, or Oboe engine changes. FluidSynth RT behavior not certified.
struct Patch { int bank=0, program=0; std::string name; };
enum class EventType { NoteOn, NoteOff, Control, PitchBend, Program, AllSoundsOff };
struct Event {
    uint64_t frame=0; // session sample frames; stable order among equal or rounded frames
    EventType type=EventType::NoteOn;
    int channel=0, a=0, b=0; // note/velocity, CC/value, bend 0...16383, bank/program
};
struct Config { int sampleRate=48000; int polyphony=64; float gain=0.2f; };
class Instrument {
public:
    Instrument();
    ~Instrument();
    Instrument(const Instrument&)=delete;
    Instrument& operator=(const Instrument&)=delete;
    // Load selected, authorized SF2 on worker. No samples included.
    bool open(const std::string& sf2, Config config, std::string& error);
    const std::vector<Patch>& patches() const noexcept;
    int quantum() const noexcept;
    // Validates immutable session events and exact initial patch. Failed start
    // disarms this instance; render is unavailable until a valid start.
    bool start(int bank, int program, const std::vector<Event>& events, std::string& error);
    // Output interleaved stereo float. Uses internal synthesis quanta to keep
    // timing deterministic across arbitrary caller chunk sizes. Worker only.
    bool render(float* out, int frames, std::string& error);
    // Replays schedule from frame zero on worker to rebuild held-note state.
    bool seek(uint64_t frame, std::string& error, const std::function<bool()>& cancelled = {});
    void stop() noexcept; // discard buffered sound and future events
    uint64_t position() const noexcept;
private:
    struct Impl;
    std::unique_ptr<Impl> p;
};
}
