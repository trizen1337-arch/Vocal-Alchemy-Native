# Smart Input: consolidated handoff

30 December 2026. Branch `claude/smart-input-verification`, from `codex/smart-input-calibration` at `71d4d31`.
Results and run numbers are in [LEDGER.md](LEDGER.md) and are not repeated here.

## Verdict

**The recording path is sound in every test that can run without a phone, and the app compiles.** Calibrating
never changed a take: every sample stayed the raw input, with diagnostics on or off, while the panel kept asking,
and with a calibration still being analysed. The hand-over between the audio callback and the panel showed no
data race and no gap.

**The first physical test went well, and it is preliminary.** The owner recorded with the Samson C01U Pro on their phone and
heard no scratching. Calibration itself hasn't been run on hardware yet. See [First physical results](#first-physical-results).

**Its advice isn't ready to act on by itself.** Fix SI-1, SI-3 and SI-6 before any automatic correction uses these numbers.

## First physical results

Reported by the owner on 29 December 2026, 20:58 Detroit time (30 December, 01:58 UTC), with the diagnostic app and a physical
Samson C01U Pro. These are the owner's observations; nobody else has checked them.

| What | Result |
| --- | --- |
| Scratching | none heard |
| Dropouts shown | 0 |
| Dips while hearing yourself | 0 |
| Latency, compensated | 26.2 ms |
| Added by hearing yourself | 1.3 ms |
| Against BandLab | recording quality sounded better, by ear |
| Calibration | not run yet: the button wasn't found from App settings (see SI-8) |

**How far this goes.** "So far" is the owner's own wording. Not reported yet: phone model, Android version, adapter, length and
number of takes, whether a beat was playing, and the second phone. The 0 dropouts agree with what was heard, but don't prove by
themselves that no input was lost, because of SI-6. The BandLab comparison is by ear, with no level match reported.

## Where calibration is in the app

Checked in the source of `bbd066e`, which the diagnostic APK was built from, and on the Song settings screen that CI rendered from the
same app source (`setup-portrait`, run 52654645462):

**Studio → open a song → the dial, fourth icon at the top → scroll down past Input, Output and Take timing → Calibrate Input.**

Recording diagnostics is right below it. The button is grey while the song plays or records. **App settings → Audio** only shows
readouts and has no calibration button.

## Open defects

The app's source was left alone, because this assignment was to verify. SI-1 to SI-5 are reproduced by
`tools/smart_input_verification.cpp`, which prints `KNOWN` for each and `FIXED` once it is gone.

| ID | Severity | What happens | Where | Suggested fix |
| --- | --- | --- | --- | --- |
| SI-6 | High for diagnosis | **"0 input xruns" can mean "not counted".** On Android's older input path the system's own `getXRunCount` is `return 0; // TODO implement when AudioRecord supports it` ([AOSP main](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/media/libaaudio/src/legacy/AudioStreamRecord.cpp)). The app reports that 0 as a measurement, and calibration's "discontinuity" check can't fire there. The report doesn't say which path is in use. | `AudioEngine.cpp` `openStreams`, `inputCalibrationStatus`; `AudioDiagnostics.h` | Ask Oboe whether the stream is MMAP (`OboeExtensions::isMMapUsed`) and report it with the granted sharing and performance mode. Print `null` for input xruns when it isn't. For a real gap check, compare frames read with the stream's timestamp. |
| SI-1 | Medium | A short loud sound (5 ms at 0.6 of full scale: -35.2 dBFS RMS, 4.4 dB headroom) is told to **raise** the gain. | `InputCalibration.h:149` | Only suggest raising when the headroom is large too, for example over 12 dB. |
| SI-3 | Medium | If Android hands a 16-bit mic over as float, clipping at the top of the wave isn't counted. The same flattened wave gave 13,000 clipped samples as PCM16 and 0 as float. The recording report shares the threshold. `LowerInput` still appears, from headroom. | `AudioDiagnostics.h:32` | For float and 32-bit use 32767/32768 as the threshold, or count runs of equal samples at the peak. |
| SI-2 | Low | Pull the mic out while measuring and the panel says "The audio state changed", never "Reconnect the input". | `InputCalibrationPanel.kt:74` | Ask for the status before comparing the version. |
| SI-4 | Low | An unused second channel is told to check the cable. | `InputCalibration.h:144` | Advise only on channels an armed track uses. |
| SI-5 | Low | The quiet step starts while Hear yourself plays the mic through the speaker, so it measures itself. | `AudioEngine.cpp:484` | Refuse, or say to turn it off. |
| SI-7 | Low | "Reduce input gain at the interface" can't be followed on a C01U Pro: it has no gain knob, and Android shows no control. The quiet step also begins on the tap, so the tap's own noise is measured. | `InputCalibration.h:22`, `InputCalibrationPanel.kt` | Word it as "move back"; skip the first 300 ms. |
| SI-8 | Low | Calibration is hard to find. App settings → Audio shows latency, dropouts and dips, but nothing there leads to it. The owner looked there first. | `OptionsScreen.kt` Audio section, `SetupPanel.kt` | Add a line there that opens Song settings at Calibrate Input. |

Two smaller things. The 20-second step in `tools/audio_diagnostics_sanity.cpp` waits 2 s and needs more than 1 s of
it, so a busy machine can fail it; give it 10 s. And the notes say **Setup → Audio I/O**, but in the app it is **Song settings**, the dial at the top of a song.

## The diagnostic app

Built by GitHub Actions run [52651930005](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52651930005)
from commit `bbd066e`, whose app source equals `71d4d31`. Download it there while signed in to GitHub, under **Artifacts**.

| | |
| --- | --- |
| Artifact | `smart-input-diagnostic-apk`, a zip of 85,304,619 bytes, kept until 30 March 2027 |
| Zip SHA-256 | `787fa19a146893fe2879579798eb56ffaa52ed712d376c005d333037d8a452c8` |
| Inside | `Deivox-Smart-Input-diagnostic-bbd066e.apk`, 126,146,102 bytes, and its checksum |
| APK SHA-256 | `d1753270c723727d89fd28a597199a5913565e68521c5a7dfa8c2e87da4fde5a` |
| App | Deivox Studio Preview, `com.deivox.studio.preview`, version 0.1.0-beta.5 (31), Android 12 or newer, arm64, debug key |

It was not opened by hand: the build checked its name, signature and native methods. The same source, as the ordinary
preview app, ran on the Android emulator. There the calibration screen finished, a reopened input was noticed, and a take
after it was whole with no dropped frames. The emulator's microphone stayed silent, so **no real sound has gone through calibration on Android yet**.

## Next assignment for Codex

1. Fix the eight defects above, in that order. Turn each `KNOWN` line into an ordinary check.
2. Then the first correction: **a trim per USB microphone, suggested by calibration and applied only on a tap**, through
   the path the phone's Mic boost already uses. The WAV stays raw, playback and export match, and no delay is added.
   The paste-ready task list, files not to touch and tests are in [ENGINEERING-REVIEW.md](ENGINEERING-REVIEW.md), section 7.
3. Offer the existing low cut afterwards. Don't automate a gate, a hum notch or noise reduction from these numbers yet.

Decisions for the owner: tap or automatic; target peak (-6 dBFS suggested) and the most it may add (+24 dB suggested);
remembered per microphone or per song; the low cut's frequency.

## Still needed before this can be accepted

| # | Requirement | Who |
| --- | --- | --- |
| 1 | [Samson C01U Pro test](SAMSON-TEST.md), part 1. Recording passed on one phone so far, as reported; calibration (steps 2 to 4), the copied report and the other affected phone are open | owner |
| 2 | Which format, channel count and input path the Samson gets on those phones (the report says the first two; the third needs SI-6) | owner, then Codex |
| 3 | The microphone permission refused and given on a real phone | owner |
| 4 | SI-1, SI-3 and SI-6 fixed and checked | Codex |
| 5 | A green core loop run. It fails today on 1 of 826 screen tests (`SocialScreens.barvis`), on `drumsOnTheRealEngine` and on 6 social tests. All eight failed the same way on the integration branch before Smart Input (run 52624519855), so none comes from it | Codex |
| 6 | Owner's review before anything goes to the integration branch | owner |

## Files on this branch

| File | What it is |
| --- | --- |
| `tools/smart_input_verification.cpp` | 21 checks and the 5 reproduced defects; runs in `tools/host_checks.sh` |
| `app/src/androidTest/.../SmartInputOnPhoneTest.kt` | The panel tapped through on Android, then a take |
| `.github/workflows/smart-input-diagnostic.yml` | Builds the diagnostic app for this branch only; can't publish or deploy |
| `docs/smart-input/` | This handoff, the ledger, the review and the Samson test |
