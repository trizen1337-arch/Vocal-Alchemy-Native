# Smart Input verification ledger

The one place where progress of this assignment is kept. Every result says how it was obtained:
**host** (plain C++ on a desktop), **simulated Oboe** (the real engine on `tools/fakes/oboe`),
**CI build**, **CI emulator** (x86_64 Android 14, virtual sound card), **read** (from the code or a
source) or **not run**. Nobody has done a physical test in this assignment.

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
| B5 | Website checks on `bbd066e`, run 52652008839 | running; Studio build, tests and both Flows jobs passed | CI build |
| B6 | New `SmartInputOnPhoneTest`, the panel tapped through on Android | written, not run yet | CI emulator |
| C1 | Engineering review | done, [ENGINEERING-REVIEW.md](ENGINEERING-REVIEW.md) | read |
| D1 | Samson C01U Pro procedure | not written yet | |
| D2 | Consolidated handoff | not written yet | |
