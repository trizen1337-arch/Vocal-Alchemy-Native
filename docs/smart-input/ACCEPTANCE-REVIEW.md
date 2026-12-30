# Smart Input: acceptance review of the nine fixes

30 December 2026. Reviewed: `codex/smart-input-defect-remediation` at `e197115095e84c628165221232486cbcdcbcfe23`, against the verification baseline `bbf5147`. App code was not changed by this review. Nothing was merged, deployed or released.

## Verdict

**The recording and calibration foundation is suitable for the next development phase once one small fix is made (R-1).** Eight of the nine fixes hold. SI-6 is fixed in the engine, the copied report and calibration, but not on the App settings screen.

| | State |
|---|---|
| Automated verification | Passed, with R-1 open. Details below, each labelled by how it was obtained |
| Physical acceptance | Passed for what was tried: calibration and ordinary takes on the owner's Galaxy S23 Ultra with the Samson C01U Pro. The rest is listed under Physical results |

One blocker: **R-1**. App settings > Audio > Dropouts can show 0 where input dropouts are not counted, so the requirement that an unavailable count can't be mistaken for a measured zero isn't met yet.

## The nine fixes

How: *host* is a check of the real C++ on a desktop; *simulated* is the whole engine on simulated Oboe; *emulator* is Android 14 in CI; *physical* is the owner's Galaxy S23 Ultra with the Samson.

| | Verdict | What was found |
|---|---|---|
| SI-1 gain advice | Holds | Host: 368 generated sounds (four rooms, 23 peak levels, four kinds of peak). "Move closer" came 116 times, never with under 12 dB of headroom or with clipping; too loud and too quiet were never missed. Physical: the advice fitted all three runs |
| SI-2 unplugging | Holds | Simulated: 40 of 40 unpluggings, each reopened before anybody looked, keep the reason; a plain reopening isn't called one. Not tried by pulling the real cable |
| SI-3 clipping | Holds for the formats this app gets | Host: a 16-bit converter driven too hard is counted in full as PCM16, float and PCM32 (77,106 of 77,106). No false counts up to 0.1 dB under full scale. Packed 24-bit counts half (R-2) |
| SI-4 unused channel | Holds | Simulated and physical: with the track on channel 1, channel 2 is marked as not selected and carries no advice. A track set to the empty channel still gets the warning |
| SI-5 Hear yourself | Holds | Simulated: it won't start with Hear yourself on, and a measurement during which it is switched on is thrown away |
| SI-6 uncounted dropouts | **Partly** | Engine, copied report and calibration use null or ignore the count. The Dropouts row doesn't (R-1) |
| SI-7 noise floor | Holds | Host: at most 0.05 dB off from -75 to -35 dBFS in four formats; a tap and two barks move it by 0.1 dB. Physical: -85.7 and -86.1 dBFS in two runs with the furnace off, -75.9 before |
| SI-8 finding it | Holds | Emulator: the panel opens from App settings > Audio while a song is open |
| SI-9 timing and live level | Holds | Simulated: sound before the cue is not in the measurement, which lasts 3.00 s; the level follows the microphone. Code and emulator: three-second countdown, then the cue at the moment the capture starts. Physical: three runs of three heard the voice |

**The former KNOWN checks are enforced.** `tools/smart_input_verification.cpp` has 37 ordinary checks and exits with an error when one fails. Taking each engine fix out of a copy (SI-1 to SI-7 and SI-9) makes the matching check fail, 8 of 8. SI-8 and the countdown are held by the emulator test.

**Android's count can be trusted where it is used.** The branch asks Oboe whether the faster (MMAP) path is in use. In Android's source that path counts an input overflow when the capture buffer runs over; the older path returns a fixed 0. The owner's phone reports `inputMmap: true` with the Samson, so there the counts are measured. It showed one input overflow since the stream had opened, none during the diagnostic.

## The test app and the newest commit

The app was built from `8810d36`; the branch is at `e197115`. The two commits in between change `docs/smart-input/HANDOFF.md`, `docs/smart-input/SAMSON-TEST.md` and `tools/smart_input_verification.cpp`. The `app` folder is the same git tree in both (`41d18a63`). **Nothing differs that affects physical testing.**

Reused CI evidence, read from the logs: run 52662737186 (APK, 126,166,902 bytes, SHA-256 `d3647405f1dfb59fb7007b45275189c4e0ec79c1f8ced2072a3a374c6f343a65`, native methods present in the debug and the shrunk build) and run 52662737177 (3 of 3 Smart Input tests on the emulator). That second run left out the native host checks and the JVM tests for this branch, so they were run here instead.

Run here, on `e197115` ([run 52667754667](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52667754667)):

| | Result |
|---|---|
| Native host checks, all of them | Passed |
| JVM and screen tests | 825 of 826. `SocialScreens.barvis` fails, as it did before Smart Input |
| Extended reliability suite, simulated | 180 passed, 0 failed. Every take is the raw input, sample for sample |
| Thread and address sanitizers | 68 passed, 0 failed |
| Emulator, screen off and leaving the app ([run 52670882967](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52670882967)) | 10 minutes with the screen off and ten other situations: every take survived. Details in RELIABILITY-REPORT.md |

## What is left

| | Severity | What | Where |
|---|---|---|---|
| R-1 | Medium | **Dropouts** in App settings > Audio, and the "Dropouts" line of the problem report, add the input count without knowing whether there is one. Uncounted input shows as "0 since connected". It doesn't mislead on the owner's phone with the Samson, where input is counted; it can on other phones and microphones | `AudioEngine::stateSnapshot` (`kStXRuns`), `OptionsScreen.kt:155`, `MainActivity.kt:777` |
| R-2 | Low | A 16-bit converter handed over as packed 24-bit: clipping at the top isn't counted, at the bottom it is | `AudioRouteReport::clipThreshold` |
| R-3 | Low | A knock that clips in the quiet step brings "move back slightly" even when the performance had 12 dB to spare | `InputCalibration::analyze` |
| R-4 | Low | A loud quiet step and a performance no louder than it: "Pause fans and playback" is said twice | same |
| R-5 | Low | The live level shows the last 2 ms ten times a second, so it jumps about and can miss a short sound. With the phone's own microphone it includes the app's boost, and the result doesn't | `inputCalibrationPeak` |
| R-6 | Low | The calibration result doesn't say when gaps couldn't be looked for | `finishInputCalibration` |
| R-7 | Watch | A take of exact zeros is only mentioned after it ends, unless Android itself reports the microphone as taken. Seen once physically: 10.1 s, both channels, with 188 empty reads, no stream error and no reopening. The cause isn't known. The owner may have been handling or unplugging the microphone, and their other takes had sound | `SongController.kt:1505` |
| R-9 | Low | When Android's sound system restarts in the middle of a take, the take goes on 1 to 2 seconds short and nothing says so. Emulator only; in the recording path since before these fixes, as far as the code shows | `AudioEngine::captureInput` |
| R-8 | Before a merge | The branch's CI has conditions of its own that skip the native host checks, the JVM tests and most emulator tests | `core-loop-checks.yml`, `emulator_test.sh` |

A stereo track on the Samson is told to check the connection of channel 2. That is defensible, since that channel was chosen.

## Physical results on this version

Reported by the owner, app build `8810d36`, Galaxy S23 Ultra, Samson C01U Pro, at home:

| Time (Detroit) | Noise floor | Peak | Level | Advice |
|---|---|---|---|---|
| 9:49 PM, furnace on | -75.9 dBFS | -25.2 dBFS | -38.4 dBFS | Move closer |
| 9:52 PM, furnace off, louder | -86.1 dBFS | -20.1 dBFS | -33.2 dBFS | None |
| 9:55 PM, furnace off | -85.7 dBFS | -26.2 dBFS | -37.2 dBFS | Move closer |

The owner also made takes of their own and says that they had sound and a normal waveform. They were heard and looked at by the owner, not measured here, and which app version made them is taken to be this one.

Nothing here was tested physically by Claude or Codex. Not confirmed on a phone: pulling the cable during a calibration, deliberate clipping, screen-off and long takes, and any phone or microphone other than these.

## Run it again

```
tools/reliability/build.sh <checkout> /tmp/acceptance "" acceptance && /tmp/acceptance/acceptance
tools/reliability/remediation_mutants.sh <checkout>
tools/reliability/run.sh --app <checkout> --full
```

`OPEN` lines are the findings above. When R-1 is fixed, that line will still compare the two state snapshots, so look at the screen as well.
