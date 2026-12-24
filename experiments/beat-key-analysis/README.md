# Beat + key analysis — independent offline prototype

**Status: HOST PROOF OF CONCEPT, not in the APK.** It is confined to
`experiments/beat-key-analysis` on the experiment branch based on green
Alpha.9 (`bdb3d31137fdbcd652de006319a9b5f52ab39cc3`). It does not modify the
audio engine, JNI, Kotlin, UI, workflows, project storage, signing, or
Claude's work. Nothing is automatically applied to a song.

It actually reuses **aubio** (C) onset spectral flux and tempo/beat tracking,
**libKeyFinder** (C++) progressive chromagram and key profiles, and Vocal
Alchemy's existing native **WavReader**. KeyFinder uses FFTW on this host;
aubio uses its own included Ooura FFT. There is no model, cloud API, paid
dependency, or runtime network use.

## Run locally

Linux x86_64 host with a C99/C++17 compiler, bash, git and FFTW 3 double
runtime (`libfftw3.so.3`). From repo root:

```sh
deps=/path/to/temporary/va-beat-deps
bash experiments/beat-key-analysis/fetch-deps.sh "$deps"
bash experiments/beat-key-analysis/build.sh "$deps"
"$deps/va-beat-build/va-beat-key-test" "$deps/diagnostic-fixtures"
"$deps/va-beat-build/va-beat-key" /path/to/authorized-import.wav
```

`FFTW_LIB` may point at an alternate *compatible double-precision* FFTW3
library; no executable or dependency source is committed. Host test compiled
every selected upstream C/C++ compilation unit, not mock libraries. The 
prototype accepts the same PCM WAV reader as the app (16/24/32-bit integer,
32-bit float, mono/stereo, 32–96 kHz); let the existing decoder import MP3/M4A
to the project's standard 48 kHz WAV first. At least six seconds of signal.
Analyzes **first 90 seconds** only and reports the partial flag if limited.
Never rewrites the source.

Source fetch is explicit at build time; production must vendor the exact
source and notices, build offline from known source, and audit Android
dependencies. See [PROVENANCE.md](PROVENANCE.md).

## Output contract and decision rules

`va::analysis::analyzeWav(path, cancellationCallback, progressCallback)`
returns a structured result; `json(result)` serializes it. Work on a single
offline job/IO worker, not the audio callback. Do not call the function
recursively from the callbacks. Calls serialize on a mutex to avoid overlapping
analysis planners. No user song/project mutation or take processing. Cancellation
is checked between 512-frame hops and before/after upstream block work; progress
is 0–1. A canceled or error result must not appear as a recommendation.

- `tempo=null` on weak, inconsistent, short, silence, or unsupported evidence.
  Otherwise `pulseBpm` is a candidate **pulse rate**, not guaranteed tempo.
  A robust linear pulse fit refines regular aubio onset times beyond hop
  resolution; if sparse impulse markers are suppressed by aubio's silence
  gate, local peaks of its own spectral-flux descriptor provide the fallback.
  For less regular material the upstream tempo tracker may be used only if
  stable and onset phases also agree. Rate range 40–240 BPM. Returns plausible
  half/double alternatives within range (boundary values rounded only when
  within 0.1 BPM).
- `pulseOffsetSec` is an approximate periodic onset phase, if detectable.
  It is **not** the bar-1 downbeat, does not infer meter, does not warp audio
  and must not become automatic sample-exact placement or latency calibration.
- `key.candidates` ranks up to three major/minor pitch classes using upstream
  cosine scores; C=0, C#/Db=1, … B=11. Suggestion requires tonal mass,
  strongest-profile margin, local window agreement, and varying tonal energy;
  flat, sparse, or one-note audio is withheld. A single isolated major/minor
  triad does not establish a composition's key. Unknown is a valid result.
- The numbers named `confidence` are bounded **heuristic evidence scores**,
  not probabilities, not a scientifically calibrated confidence percentage.
  `key.suggest=false` should display “Key uncertain — try these candidates or
  choose manually,” never a definite key. No confidence is implied by an
  alternative merely appearing in the list. Relative major/minor, mode changes,
  blues, sampled beats, detuning, bass-heavy arrangements, and instrumental
  arrangements require more tests. Do not make key confidence thresholds
  less conservative simply to force a suggestion.

## Suggested integration, only after device tests

1. After the existing Add beat decoding/placement succeeds, enqueue analysis
   on the immutable imported asset. Job owns asset ID + exact file version,
   source manifest/project generation, and cancellation. Hold asset ref while
   reading; drop stale completion if song switched, file changed, or user
   canceled. A missing/corrupt file must surface as an error or unknown.
2. Show a compact non-modal suggestion: approximate BPM, half/double buttons,
   key candidates, uncertain/unknown, and a manual entry. Default to current
   tempo/key. Never silently update BPM, existing song grid, pitch correction
   or beat position. On an explicit Accept tempo, use existing undoable tempo
   transaction and preserve audio timing; avoid replacing a user's explicit BPM.
3. Key acceptance is explicit, persisted metadata (e.g. pitch class and
   major/minor), and user may choose a custom scale. Send confirmed notes to
   FAT1 or other validated pitch corrector by its supported scale controls;
   never select pitch correction or key automatically merely because a beat
   imported. Pitch correction latency compensation is a separate responsibility.
4. Test full Android NDK arm64 and x86_64 builds. KeyFinder uses FFTW library;
   port audited FFTW double with source/no unsupported CPU features and
   serialize its plan lifecycle with any other FFTW users. Alternatively,
   upstream KeyFinder's FFT-adapter seam can be ported to an already audited
   in-app FFT implementation, but **not yet done** and requires parity tests.
   Do not add ALSA/JACK, a second output driver, decoder, DAW, generic plugin
   host, or FFT work on the real-time audio callback.
5. Add device tests for imported beats, mixed signed APK, cancellation,
   permission/no-network, memory/thermal budget and effect-free recording
   while analysis runs. Defer analysis during active capture until proven
   not to cause xruns. Evaluate actual authorized instrumental corpus with
   human labels, especially 70/140 BPM ambiguity and sparse/melodic beats.
   Calibrate confidence using false suggestion rate, unknown rate and
   user-selected candidates before widening to end users.

## Measured host evidence (2026-12-23)

42 native diagnostic cases passed. Seven clean periodic pulse fixtures from
60 to 220 BPM at 44.1/48 kHz gave 60.00317, 75, 90.00375, 120.0051, 150,
180.0025, and 219.9933 BPM (maximum 0.0067 BPM error); half/double candidates
are preserved. All 24 isolated major/minor triads ranked their correct root/mode
first and were withheld as song keys. Silence, random noise, stationary single
tone, irregular pulses, mixed-tempo train, stereo antiphase, short input,
missing file, non-finite PCM, early cancellation and a 90-second analysis cap
were also exercised. These short diagnostic fixtures are not hip-hop songs
and do not establish genre-level accuracy.

The two explicitly public-domain classical score renders (source provenance
in PROVENANCE) had their nominal key in the top 3 but neither met confidence
gates. Mozart K.574, ~52 s, G major was third; K.457 first movement, first
90 s, C minor was third. Tonal music with modulation legitimately needs
uncertainty rather than confident false precision. A 20-second K.457 excerpt
produced a stronger but incorrect G major ranking **withheld** by the final
margin gate. The code's positive automatic key-suggestion threshold is not
qualified on any real rap-beat corpus; this is a candidate/uncertainty engine
ready for broader evaluation, not a certified key detector.

Measured standalone host CLI: ~0.57 s/52 s and ~0.95 s/90 s score audio,
peak child RSS ~8.1 MiB on Linux x86_64, plus ~0.63 s/90 s silence. These
are single scratch-host measurements, not S23 Android benchmarks. The
chromagram uses progressive 16,384-frame blocks; no whole-track PCM buffer.
Capped onset/flux histories and chromagram still scale within the window.

Limitations: no acoustic listening or S23 test, no APK, no Android NDK
qualification, no benchmark of phone temperature or battery, no exhaustive
polyphonic/modal key corpus, no beat-grid/downbeat guarantee, no live detection.
