# Offline SoundFont instrument experiment

**Standalone host proof of concept, not an Android app feature.** Independent
branch based on the green Alpha.9 commit bdb3d31137fdbcd652de006319a9b5f52ab39cc3.
No changes to PAW's existing engine, mixer, transport, project files, UI,
signing, workflows, Claude branches or APKs.

## Why FluidSynth

[FluidSynth](https://github.com/FluidSynth/fluidsynth) is a mature SoundFont
synthesizer. It can process MIDI events and return stereo float PCM from its
library API, without creating an audio driver. The prototype deliberately
does not use its player, MIDI driver, Oboe driver, ALSA, JACK or its own
transport. Vocal Alchemy will still own the timing, project, mixer and FX.

- A user-authorized local SF2 file provides presets. List exact bank/program
  combinations rather than guess from names. No sound bank, copyrighted
  recording, demo song or original music is distributed in this branch.
- Accept immutable, sorted, frame-timed NoteOn/Off, Program, PitchBend,
  selected control changes (modulation, volume, pan, expression, sustain)
  and channel-specific AllSoundsOff.
- Produce 48 kHz interleaved finite stereo float, no PCM clipping. The mixer
  should handle gain and headroom. One instrument instance owns its source
  bank, voice state, event index, and buffered render samples. FluidSynth's
  built-in room and chorus are disabled; the app's existing effects own
  processing.
- The backend uses FluidSynth's actual internal synthesis quantum rather than
  dispatch based on a host UI block. Round scheduled events **up** to the
  nearest internal quantum, preserving order. In 2.4.4 the quantum is
  64 samples, so worst-case event scheduling error is 63/48000 = 1.31 ms.
  This is not sample-exact automation or a claim about phone output latency.
- Seeking currently resets and deterministically replays to the target,
  with cancellation, and stop discards the event queue and buffered audio.
  Do not run long seeks on UI or audio callback; snapshot/chase/checkpoint
  design is a subsequent build. A seek must not invent new notes.
- This prototype has a 128 MiB SF2 file cap, 8–128 configured voices, 250k
  scheduled events, four-hour frame bound and 16 MIDI channels per instance.
  File-size cap does **not** guarantee phone memory safety for a parsed SF2.
  Test real device memory, sample-bank quotas, parsing and interruption.
- Same channel/same pitch overlaps use FluidSynth MIDI retrigger semantics;
  piano roll should resolve overlap/note identity before generating events.
  Do not pretend arbitrary overlapping same-key notes are separately
  addressable MIDI voices. CCs not explicitly supported are rejected.

## Reproduce the host test

Use a C++17 compiler, Python 3 and a matching FluidSynth development package
(2.4.4 was tested), then run:

```sh
bash run_tests.sh
```

If only the runtime library is installed, obtain pinned official headers:
```sh
bash fetch-headers.sh /tmp/va-fluid-headers
FLUID_INCLUDE=/tmp/va-fluid-headers/include \
  FLUID_LIB=/path/to/libfluidsynth.so.3 bash run_tests.sh
```

Source retrieval is an explicit build-time action, not an app dependency at
runtime. No library binaries are bundled. `CMakeLists.txt` offers an independent
target for future integration; the host shell build is the verified entry
point. With the same headers/library, set `SANITIZE=1` and
`ASAN_OPTIONS=detect_leaks=0` to rerun the wrapper and fixture under ASan/UBSan.
The external system library itself is not instrumented by that run.

Tests generate a tiny **diagnostic-only** SoundFont of a single isolated
oscillator sample into a temporary directory; they measure individual pitch,
envelope, silence, and simultaneous diagnostic voice stress in memory. No
audio file or original music is rendered for delivery. The two fixed preset
names and sample exist only to exercise SF2 loading and selection.

## Host evidence, Dec 23 2026

FluidSynth runtime 2.4.4, x86-64 Linux, native C++17 wrapper; 52 checks passed
with optimized build and 52/52 with ASan+UBSan (leak checker disabled). Measured:

- Patch enumeration, missing/invalid patch and event guards, invalid channel,
  unsupported controls, no fallback to a prior bank after a failed load.
- Single isolated nominal 262.5 Hz diagnostic pitch and corresponding
  525 Hz octave measured at 262.5 and 525 Hz, respectively; verified MIDI
  pitch bend at the default +/-2 semitone range.
- No output before rounded 64-frame event boundary. Sustain, release,
  velocity-zero note-on, pan, channel isolation and AllSoundsOff behavior.
- Identical output (maximum absolute difference 0) across 4096-frame versus
  irregular 1/17/127/513/2048-frame caller blocks. Seek output matched linear
  render exactly in the same fixture; cancellation disarmed the instrument.
- Six seconds of 64 simultaneous synthetic diagnostic notes rendered in
  approximately 0.15–0.23 seconds on this particular host; finite output,
  channel panic returned to silence. Not a phone benchmark or claim of
  realtime safety. No stress benchmark of realistic SoundFont memory,
  envelopes, modulation, or streaming is yet qualified.

## Integration order (after Claude branch settles)

1. **Build and rights.** Integrate an exact FluidSynth source release via the
   Android NDK, minimal portable configuration; prefer a separately built
   shared library with its required license/source/relinkability artifacts.
   No secondary driver, effects graph, synthesizer backend discovery or
   external dynamic plugins. Review all transitive library licenses and
   dependencies, including actual sound-bank redistribution rights. User
   chooses their own authorized SF2; no sound-bank downloads by default.
2. **Instrument asset and model.** Use a separate Track kind and stable
   project/track/clip/note IDs. The immutable SF2 asset (hash, metadata,
   bank/program) and MIDI note objects (tick start/end, pitch, velocity,
   channel) are project data, separate from audio takes. Save and restore
   patch/controls, pin the source font in undo/export/backup and show missing
   bank or preset errors rather than silently substitute. Store ticks with
   tempo/meter mapping; convert to sorted sample-frame events (note-off
   before retrigger at same frame), not wall-clock callbacks.
3. **Render path.** A single worker-owned instrument instance per instrument
   track (bounded pool/memory, consider shared font memory only after review).
   Translate events at quantum boundaries into PCM and route stereo through
   the existing track mixer/FX/master. Never create its own driver or use a
   separate clock. The offline renderer must invoke the same event model and
   sampler settings; preserve transport seek, loop, mute/solo, tails, freeze,
   stems, export and latency semantics. For live jam/piano keyboard events
   use a bounded timestamped command queue; prototype accepts only immutable
   events, not realtime live input.
4. **RT safety.** Audio callback only consumes preallocated ring PCM and
   updates simple counters. SoundFont loading, preset lookup, event sorting,
   initialization and seek reconstruction on worker. Disable internal
   unneeded threads and audit FluidSynth's actual allocation/locking paths.
   No assertion of RT safety just because the wrapper uses a fixed block.
   Measure polyphony, callback xruns, import/seek latency, timing, underrun
   recovery, effects parity, thermal behavior, and memory on S23.
5. **UI in controlled batches.** Add Instrument track and local SF2 picker
   first; patch list and keyboard audition, then non-destructive piano roll
   with scale/quantize controls, velocity, copy/trim, undo, loop and MIDI
   import/export. Start with one stable instrument engine. An empty local
   instrument list is better than shipping assets we do not have rights to.
   User-authored or authorized note events only; no automatic music generation.
6. **Gate.** Verify actual NDK arm64 (and x86_64 test build), no network,
   physical latency and full project reopening/export. User-controlled
   SoundFont and MIDI are never uploaded. Do not publish an APK or merge
   these changes until requested.

The immediate result is a reusable source-level adapter and test harness,
not hundreds of finished instruments, a piano-roll UI or an installed app.
See PROVENANCE.md for exact upstream/runtime source information.
