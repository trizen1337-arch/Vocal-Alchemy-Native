# Qualification pass — frozen instrument playback through PAW

Scope: independent experimental branch only. No signing, distribution or
studio/UI branch changes. This pass deliberately qualifies the existing
mixer's **frozen-render** path before attempting live instrument callbacks.

## Worker freeze and actual native mixer

`FrozenInstrument::freeze` creates a fresh FluidSynth instance on a worker,
compiles the caller's validated immutable events into 48 kHz float stereo
PCM through the existing WavWriter, then reads back format/frame length,
fsyncs and atomically publishes a new internal-cache file. Existing caches
are never overwritten (hard-link publication is no-clobber; failure leaves
the original/previous version untouched). No output file on cancellation.
Keep the entire event recipe and SoundFont hash in the future project model;
this generated cache is replaceable, not the authoritative composition.
User-owned note events only. No sound bank is shipped.

A reused synth after stopping was **not bit-identical** to a fresh render
(max absolute difference ~0.00498 in the diagnostic session). Making a fresh
instance for each offline freeze resolved this on the host: independent
render and cache now match exactly. Playback/export read the same frozen
float file, so there is no second clock, duplicated routing graph or timing
guess. We will not claim arbitrary plugin/real-time sample identity.

`mix_session_test.cpp` runs the actual existing native TimelineRenderer,
EffectHost, Mixdown, WavWriter/Reader and MasteringMeter from the green
Alpha.9 base. A single diagnostic note and independent calibration noise
(no music) exercise two-track playback, effects/pan/faders, strict export,
stems and mute/solo. Host test also runs the **original AudioEngine** disk
thread and callback on PAW's existing fake Oboe device, aligning the
independent noise signal to compare actual live output vs offline mix.

Host first qualifying run: 25/25 checks. Frozen float PCM matched fresh
render exactly; actual offline two-track mix matched the expected per-track
gain, pan and FX exactly; aligned 24-bit stem differed by < 6e-8 absolute.
Simulated live playback vs actual offline mix max absolute difference
3.04e-7 after exact alignment (startup offset 192 frames in fixture). Strict
missing cache, cancellation, non-overwrite and no stale partial file passed.
This proves the cached signal follows the same existing playback/export
path; it does **not** prove hardware latency, live MIDI or microphone capture.

Reproduce from repo: `bash experiments/soundfont-instruments/qualify_mixer.sh`
with the same FluidSynth header/library settings described in README.
`VA_REPO_ROOT` may identify an exact matching source checkout when running
the isolated harness outside repo root.

## Android qualification workflow

The test-only workflow cross-compiles actual adapter and native mixdown for
ARM64 and x86_64 using NDK 28.2.13676358, against the official pinned
FluidSynth 2.4.4 Android 24 release archive (upstream v2.4.4 tag exact SHA
in PROVENANCE). The upstream release metadata has no SHA256 digest; workflow
prints observed digest, checks ABI ELF machine and dependency metadata.
No artifact, APK, release or binary redistribution. Official library
dependency/16KB-page production qualification remains required.

An Android x86_64 emulator executes only the standalone test programs,
without the app or fake Oboe live test. ARM64 compilation and emulator
runtime verdicts must be checked from CI; these are not yet claimed at the
time this file was written. No ARM64 hardware runtime or latency evidence.

## Next gate: non-destructive instrument track

Once these tests pass, use a separately reviewed development branch from the
current accepted studio source. Add an explicit Instrument track role,
immutable user-selected SoundFont asset, bank/program and tick-based notes,
one recipe hash including engine/version, source file, note/tempo events,
and requested length; derive cache in app-private storage. Store and reopen
the recipe (never just the WAV), recalculate on edits, preserve old cache
while rendering, cancel stale jobs, pin its source and active export
snapshots, and never let auto-record arm an Instrument track. Existing
timeline, mixer and export then treat the derived waveform as audio.
Use transaction/undo to apply cache only when current recipe still matches.
An invalid/missing bank should produce explicit error and permit relink.
The next step is an instrument track + instrument browser/keyboard input;
piano roll, raw MIDI I/O and real-time jam mode are subsequent verified
features. No live synth processing on the audio callback until a separate
worker/bounded ring and device test proves it can meet deadlines.

First Android run: both target architectures linked; emulator load refused
missing `libomp.so`. Added exact-ABI OpenMP runtime from the same NDK for
follow-up validation. The official release ZIP also depends on its own
`liboboe.so`, GLib and multiple codec/DLS libraries. It is acceptable for
this isolated command-line qualification only; **do not copy the binary
pack into the PAW APK** (existing Oboe is from its own pinned prefab).
Production integration requires a minimal driver-free FluidSynth source
build with a complete dependency/license/16 KiB page-size audit.

### Android atomic cache publication follow-up
The driver-free source build at `0437cb2` compiled both Android ABIs (16 KiB segment alignment, only libc/libm/libdl/libc++ dependencies). All 52 instrument checks passed on x86_64 Android; mixer qualification reached freeze publication and failed with the hard-link primitive. This pass uses Linux/Android atomic no-replace rename, with hard-link fallback only for unsupported rename primitives, and records errno on failure. Added competing-writer and late cancellation regression checks. Android status is pending the new CI run; the existing host and emulator totals must not be interpreted as evidence of full instrument-track integration.

The derived cache is internal float PCM WAV, not a limit on user-facing imports. Keep source MP3 and M4A/AAC decoding and preserve the original imported assets; future FLAC/Ogg/Opus and other containers should use the same validated decoder/PCM path. No changes to audio import formats in this experiment.
