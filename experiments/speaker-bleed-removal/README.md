# Speaker Recording: offline beat-bleed cancellation experiment

**Status:** standalone host proof of concept, not an installed app feature. No shared audio engine, UI, project format, release workflow, signing files or production branches changed. A user must supply a synchronized microphone take and the exact played reference; this module does not fetch music or generate tracks.

## Why this approach

Speaker recording is an acoustic echo-cancellation problem, not ordinary noise suppression. Vocal Alchemy already knows the speaker signal. A fixed inverted beat cannot cancel device latency, speaker response, room reflections or movement. The prototype estimates the acoustic path, predicts leakage from the known backing signal and subtracts just that prediction. It never recreates singing, invents absent audio, nor changes the beat. Unlike generic speech enhancement, the default does not impose a voice-band filter.

Two **offline** backends share one guarded entry point:

* **CalibratedReference (default):** fits a finite causal room FIR from a deliberately voice-free calibration using regularized cross-spectral least squares and the vendored SpeexDSP smallft FFT. Stereo playback is solved jointly. The final half-second is held out for a validation measurement. Overlap-save predicts echo; conservative local coherence estimates a scalar playback gain and, only with clear improvement, a small reference-path delay (±2 ms). Five-ms crossfades smooth changes. The microphone itself is never moved or resampled.
* **SpeexAdaptive:** original Xiph MDF/AUMDF echo cancellation through `speex_echo_cancellation`, with the 48-kHz capture DC-notch portion restored to retain the raw vocal tone. The raw mic minus the estimated echo is mixed with the dry input through Strength. This is an alternative adaptive baseline, not a second engine. Without calibration it is explicitly an unverified preview.

Initially, plain Speex residual output removed low-frequency speech energy (modeled voice projection ~0.82 of the dry voice). Restoring the notch gave ~1.0 but sacrificed bass-heavy cancellation. The calibrated raw-reference path performed substantially better on the controlled tests. We retain Speex as a comparison, not a reason to declare production voice quality established.

## Reproduce

```sh
cd experiments/speaker-bleed-removal
bash run_tests.sh
ASAN_OPTIONS=detect_leaks=0 SANITIZE=1 bash run_tests.sh
```

The script compiles **the pinned vendored C sources**, not a system package, with C99/C++17. It creates a temporary build directory, runs the public `clean` entry point with the synthetic diagnostic checks, then removes it. Linux host GCC tested; AddressSanitizer/UBSan passed (leak detector disabled). A minimal independent CMake target is provided for future NDK integration but was not compiled with the Android NDK here.

## Measured host results

All signals below are deliberately nonmusical synthetic diagnostic signals: seeded broadband/low-heavy noise, filtered and delayed leakage, changing gain, reflected paths, and variable speech-like harmonic/noise bursts. No real rap, songs, or externally sourced audio were used. Each fixture lasts 12 seconds at 48 kHz, calibration 4 seconds, one known 1,637-sample direct path plus reflections (34.10 ms). Actual delay recovered exactly in the cases below.

| Scenario | Calibrated reference: residual reduction | Adaptive Speex (raw-tone-preserving) |
|---|---:|---:|
| Stationary mono | 37.64 dB | 17.00 dB |
| Playback level changes at second seven | 34.50 dB | 13.34 dB |
| Independent stereo speakers | 33.92 dB | 17.18 dB |
| Synthetic nonlinear speaker saturation | 19.47 dB | 14.43 dB |
| Low-heavy diagnostic | 30.67 dB | 6.53 dB (early stress run; not an acceptance target) |
| Abrupt 31-sample path movement | 32.12 dB | 8.97 dB (early stress run; not an acceptance target) |

Reduction is `10*log10(E_known_echo / E(cleaned - known_near_end))` during the modeled vocal interval; residual includes remaining leakage **and** any vocal distortion. Calibrated voice projection onto the known near-end signal was 0.9983–0.99998; waveform correlation 0.9881–0.9997. These are controlled fixture metrics, not S23 Ultra results. The optimized x86-64 host processed each 12-second FIR case in ~0.07–0.14 seconds, Speex cases ~0.17–0.43 seconds, on this particular machine. No Android speed or battery claim. FFT workspace is bounded by the configured 40–400 ms tail and 2–8-second calibration; the current public entry point still expects caller-owned in-memory mic, reference, and output buffers. File streaming / memory mapped reads, bounded mobile memory and long recordings must be qualified separately.

Safety tests cover zero reference, zero strength, clipped capture, insufficient/uncertain/periodic calibration, length mismatch, output capacity, illegal overlapping output buffer, cancellation before and during processing, exact raw fallback, deterministic blend, partial final frame, and two-second calibration. The diagnostic suite deliberately retains original arrays and compares exact equality.

## Integration contract (after core branches stabilize)

1. **Capture before processing.** Use verified phone-speaker route; monitor OFF (do not feed a live copy of the singer back into the reference). Preserve original capture in a durable immutable WAV. Record a separate sidecar of the exact playback samples delivered to the output callback after clips, FX, faders, mute/solo, master and any limiter, in their original order. Do not recreate the reference from a later timeline snapshot; loops/retakes and playback changes would invalidate it. Treat the metronome and audible playback similarly. Never capture other apps' audio; this is our own playback reference.
2. Preserve timestamps/frame counters for capture and output, route and sample rates, measured compensation, and the speaker-volume/route changes. Before processing, align/resample reference to the capture clock with verified timestamps, retaining pre-roll. Refuse dropped frames, gaps, unknown drift, route changes, clipping, or mismatched sample clocks until correctly handled. If input is not 48 kHz, convert only the derived working copy or build a properly qualified backend. Keep both original files intact.
3. For a qualified candidate, provide 2–8 seconds of **known playback-only** calibration, ideally 4 seconds of broadband content with the singer silent. Estimate the path independently, reject uncertain/ambiguous alignment, fit only the known silent interval, hold out the final half-second. The calibration must represent the same speaker route, volume and room as the take; never assume a silent singer from a heuristic. Periodic narrow-band audio alone can confuse delay alignment.
4. Call `va::speaker::clean(mic, reference, referenceChannels, frames, referenceFrames, out, outCapacity, config, cancel)` on a worker, never on Oboe's callback. Inputs are normalized finite floats, mono mic and mono or interleaved stereo reference, common capture-clock frame indexes and exact lengths. `out` must be a separate non-overlapping mono buffer; fully normalized raw output can exceed full scale after subtraction, so meter derived audio and don't clip it. Cancellation is a level-triggered boolean callback. Main app must not consume invalid or cancelled output; `RawBypass` means no qualified cleanup and exact raw retained. `Cleaned` is a successful **calibrated preview**, not a claim that all subsequent frames were perfect. `Unverified` may be offered as experiment only. Neither outcome automatically applies an edit.
5. Write any accepted derived result to a separate temporary file; verify duration, format, finite samples and checksum; atomically publish as a new derived asset whose recipe records original take, reference, alignment, backend and strength. When preview is rejected/cancelled/unknown, discard working files and keep raw. Pin both sources in project history, trash and backup. No overwriting originals and no irreversible delete. Preserve exact timeline placement, undo, retakes and export parity.
6. Show a Studio Mode (normal headphones, raw capture) and an optional experimental Speaker Mode (clear recording-quality warning, calibration status, raw/cleaned A/B and Strength). Keep headphones as the reference-quality workflow.

## Remaining qualifications and alternative approaches

* A physical S23 Ultra / other phone test is mandatory. Need a playback-only acoustic calibration fixture (owner-authorized source), real independent spoken/rap takes, measured time alignment, headphones reference and matched listening tests at several speaker levels/distances. Validate low-frequency leakage, plosives, rapid consonants, silence, singing, stereo, long takes, interruptions, clips and crossfades. Inspect residual echo and any voice artifacts with actual ear tests. Do not promise full isolation on loud speakers, nonlinear distortion, significant motion, changing route or other background noise.
* The calibrated model's limited scalar/gain-delay tracking assumes stable reflection structure; major room changes, clipping, moving speaker/mic geometry, high correlation between sung voice and beat and clock drift are edge cases. It can under-cancel or alter correlated vocals; keep the manual original/cleaned comparison. Training on known playback-only data is a key safety distinction from aggressive voice-first suppression.
* Android framework [AcousticEchoCanceler](https://developer.android.com/reference/android/media/audiofx/AcousticEchoCanceler) is worth a fast hardware A/B but is device-specific and voice-call-oriented; preserve Studio mode's unprocessed fidelity. [WebRTC APM/AEC3](https://webrtc.googlesource.com/src/+/133428d9db095ec051419dbcab2643dc9b188a7a/api/audio/audio_processing.h) is a future candidate for difficult real-time acoustic/double-talk scenarios; larger dependency and latency/performance qualification. No WebRTC or Android AEC port was built here. The offline experiment keeps recording independent of processing latency.
* Review license notices and corresponding source for every eventual shipped integration, including the unmodified SpeexDSP subset; see `third_party/speexdsp/NOTICE.md`.

Pinned base: green Alpha.9 `bdb3d31137fdbcd652de006319a9b5f52ab39cc3`. Branch: `experiment/speaker-bleed-removal`. No APK or release.
