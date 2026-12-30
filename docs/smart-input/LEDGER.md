# Smart Input verification ledger

The one place where progress of this assignment is kept. Every result says how it was obtained:
**host** (plain C++ on a desktop), **simulated Oboe** (the real engine on `tools/fakes/oboe`),
**CI build**, **CI emulator** (x86_64 Android 14, virtual sound card), **read** (from the code or a
source), **owner, physical** (reported by the owner from a real phone) or **not run**.

- Branch: `claude/smart-input-verification`, from `codex/smart-input-calibration` at `71d4d31`.
- The app's own source is unchanged from `71d4d31`. This branch adds tests, one build-only workflow and documents.
- Nothing is merged, deployed, signed for release or uploaded to Google Play.
- No separate written assignment for Smart Input was found in the repository. The owner's directive of 30 December and Codex's two notes were followed.

## Results

| # | Item | Result | How |
| --- | --- | --- | --- |
| A1 | All host checks on `71d4d31` (`tools/host_checks.sh`) | pass, 0 failed, 8 min 57 s on 4 cores | host + simulated Oboe |
| A2 | Calibration analyzer, 8 scenarios | pass | host |
| A3 | Calibration capture, 24 checks | pass; also under ThreadSanitizer and Address/UB Sanitizer | simulated Oboe |
| A4 | Audio diagnostics, 24 checks | pass; clean under Address/UB Sanitizer. Under ThreadSanitizer no race, but the 20 s step needs more than its 2 s limit; with a longer limit all 24 pass | simulated Oboe |
| A5 | New `tools/smart_input_verification.cpp`, 21 checks | pass; no race, no memory error under the sanitizers | host + simulated Oboe |
| A6 | Defects SI-1 to SI-5 reproduced by A5 | open, see the handoff | host + simulated Oboe |
| A7 | SI-6, input xrun count is always 0 on Android's older input path | open | read (AOSP and app source) |
| B1 | Diagnostic APK of `bbd066e` (app source as `71d4d31`) | built, run 52651930005 | CI build |
| B2 | All 7 native methods present in the APK's engine | yes | CI build |
| B3 | Shrunk release build keeps the calibration methods | yes | CI build |
| B4 | Core loop checks on `bbd066e`, run 52651929932 | cancelled for the run that includes B6 | CI build + CI emulator |
| B5 | Website checks on `bbd066e`, run 52652008839 | Studio build, tests, Flows (both browsers) and the Chromium tour pass. The WebKit tour fails only on `secondary click deletes after scrolling`, which also failed at `f6a2d34`, before Smart Input, and passed at `edf608a` | CI build |
| B6 | New `SmartInputOnPhoneTest`, 2 tests, commit `2258531`, run 52654645462 | pass. Input and output opened at 48 kHz stereo float; 0 dropped frames. The virtual microphone was silent, so no signal was measured | CI emulator |
| B7 | Host checks, preview APK and its packaging checks on `2258531`, same run | pass | CI build |
| B8 | JVM and Compose tests, same run | 825 of 826 pass; `SocialScreens.barvis` fails, as on the integration branch (run 52624519855) and on the USB branch (52631388505) | CI build |
| B9 | Rest of the emulator session, same run | `drumsOnTheRealEngine` and 6 `SocialOnPhoneTest` tests fail, the same seven as on the integration branch (52624519855). Texts and calls 6 of 6, songs after a reinstall 2 of 2 pass | CI emulator |
| C1 | Engineering review | done, [ENGINEERING-REVIEW.md](ENGINEERING-REVIEW.md) | read |
| D1 | Samson C01U Pro procedure | written, [SAMSON-TEST.md](SAMSON-TEST.md). The test has begun, see D3 | |
| D2 | Consolidated handoff | written, [HANDOFF.md](HANDOFF.md) | |

## Physical results

| # | Item | Result | How |
| --- | --- | --- | --- |
| D3 | Recording with the Samson C01U Pro in the diagnostic app, reported 30 December 01:58 UTC | preliminary pass: no audible scratching, 0 dropouts, 0 monitoring dips, 26.2 ms compensated latency, 1.3 ms added by monitoring, sounds better than BandLab. Galaxy S23 Ultra, newest Android as the owner put it; number of takes not reported | owner, physical |
| D4 | Calibration with the Samson on a Galaxy S23 Ultra, two runs, 30 December 02:03 and 02:07 UTC | run 1 held no voice. Run 2: signal present, peak -25.8, RMS -37.3, floor -78.3 dBFS, fitting advice. The floor moved 7.4 dB between runs, in a home with animals and other sounds. The owner: first "doesn't seem to pick me up", then "seemed to work much better". Usable, screen to be fixed (SI-9) | owner, physical |
| D6 | Diagnostic report from the phone | 34.7 s recorded, 0 dropped frames, 0 errors, 0 xruns reported; 48 kHz float32, channel 2 always 0; Hear yourself off | owner, physical, measured by the app |
| D5 | Part 2 of the test, and the other affected phone | not run | not run |

## Blockers

- Hardware: only the owner can finish the Samson test.
- This workspace can't download GitHub artifacts, so the APK was checked by the build that made it and not opened here.

## Remaining

The defects, the next assignment and the acceptance list are in [HANDOFF.md](HANDOFF.md).
