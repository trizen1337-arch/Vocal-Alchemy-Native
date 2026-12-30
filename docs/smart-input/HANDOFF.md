# Smart Input: consolidated handoff

30 December 2026. Branch `claude/smart-input-verification`, from `codex/smart-input-calibration` at `71d4d31`.
Results and run numbers are in [LEDGER.md](LEDGER.md) and are not repeated here.

## Defect remediation on the isolated branch

The latest Claude verification source was `bbf51479e55b665feed62122da742280375c4d15`. Production fixes are in `afc5334` and `8810d360b0df175849a54504c4ab0d0fed67200e` on `codex/smart-input-defect-remediation`. This pass stops at calibration and diagnostics.

- SI-9 adds the live input meter, a countdown before each capture and an active performance cue. A performance that did not rise clearly above the background gets targeted retry advice.
- SI-4 uses the armed channel selection and suppresses advice on unused channels. With no selection, a silent second channel beside a working channel receives no cable advice.
- SI-6 uses Oboe's Android MMAP capability to avoid treating legacy input's stub zero as a measurement. Reports show null for unavailable input counts and retain independent output xruns. Android also reports the granted sharing and performance modes.
- SI-1 requires at least 12 dB of measured peak headroom before recommending a closer position for quiet input. SI-3 counts converter rails for float and 32-bit streams that carry 16-bit PCM. The count is deliberately conservative near full scale.
- SI-7 excludes the initial 300 ms and uses the median of 100 ms quiet blocks for the two-second room estimate. SI-2 keeps the reconnect cause through automatic route reopen. SI-5 blocks calibration while software monitoring or a preview is active and rejects contaminated captures.
- SI-8 opens the calibration controls directly under **App settings → Audio** while a song is open. **Song settings → Audio I/O** remains available.

Local verification passed eight analyzer scenarios, 24 capture/lifecycle checks, 24 USB diagnostics checks, and 37 ordinary Smart Input regression checks. The latter verify raw sample equality after explicit cancellation, stream reopen, and concurrent analysis. Web sync passed and web tests reported 51 passed with the existing built-Studio skip. The exact Android build source for this pass is `8810d360b0df175849a54504c4ab0d0fed67200e`. The [diagnostic APK build](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52662737186) passed debug and shrunk compilation and JNI checks. Download the [signed debug preview artifact](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52662737186/artifacts/18204616620), then verify `Deivox-Smart-Input-diagnostic-8810d36.apk` (126,166,902 bytes, SHA-256 `d3647405f1dfb59fb7007b45275189c4e0ec79c1f8ced2072a3a374c6f343a65`). It installs as `com.deivox.studio.preview` on arm64 Android 12 or newer. [Android UI validation](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52662737177/job/162974845782) compiled the test build and passed all three `SmartInputOnPhoneTest` cases. The emulator covers calibration timing and subsequent recording, route reopen, and the App settings entry. Physical Samson validation of this APK remains open. Follow [the updated Samson procedure](SAMSON-TEST.md) on the affected phones. The historical results below refer to Claude's verification build.

## Verdict

**The recording path is sound in every test that can run without a phone, and the app compiles.** Calibrating
never changed a take: every sample stayed the raw input, with diagnostics on or off, while the panel kept asking,
and with a calibration still being analysed. The hand-over between the audio callback and the panel showed no
data race and no gap.

**The first physical test went well, and it is preliminary.** The owner recorded with the Samson C01U Pro on their phone and
heard no scratching, and the diagnostic report they sent agrees. The first calibration on hardware missed the voice;
the second measured it. The owner first found that it didn't seem to pick them up, then that it worked much better. The screen still needs SI-9. See [First physical results](#first-physical-results).

**Its advice isn't ready to act on by itself.** Fix SI-1, SI-3 and SI-6 before any automatic correction uses these numbers.

## First physical results

Reported by the owner on 29 December 2026, 20:58 Detroit time (30 December, 01:58 UTC), with the diagnostic app and a physical
Samson C01U Pro on a Galaxy S23 Ultra. The owner says it runs the newest Android; the version number wasn't given. These are the owner's observations; nobody else has checked them.

| What | Result |
| --- | --- |
| Scratching | none heard |
| Dropouts shown | 0 |
| Dips while hearing yourself | 0 |
| Latency, compensated | 26.2 ms |
| Added by hearing yourself | 1.3 ms |
| Against BandLab | recording quality sounded better, by ear |
| Calibration | usable but confusing: the first run missed the voice, the second measured it, and the owner then said it "seemed to work much better". See below |

**How far this goes.** "So far" is the owner's own wording. Not reported yet: Android version number, adapter,
number of takes, whether a beat was playing, and the second phone. The 0 dropouts agree with what was heard, but don't prove by
themselves that no input was lost, because of SI-6. The BandLab comparison is by ear, with no level match reported.

### The diagnostic report

Sent by the owner at 02:03 UTC on 30 December, version 0.1.0-beta.5. **Measured by the app on the phone:**

| What | Value |
| --- | --- |
| Input | external, 48 kHz (hardware too), 2 channels, float32, bursts of 96 frames, the requested route |
| Output | USB, chosen automatically, 48 kHz, 2 channels, float32 |
| Recorded while collecting | 34.7 s per channel (1,665,792 samples), of 45.5 s collected |
| Lost | 0 dropped frames, 0 ring overflows, 0 interruptions, 0 stream errors, 0 input and 0 output xruns |
| Callback | always 96 frames; longest gap between two 3.9 ms, longest work 0.8 ms, against 2 ms a burst; 1 read found nothing waiting |
| Channel 1 | peak 0.1626 (-15.8 dBFS), RMS 0.0264 (-31.6 dBFS), 0 clipped |
| Channel 2 | exactly 0 throughout |

What follows from it:

- **The Samson is on channel 1 only, and Android calls it stereo.** New takes record channel 1, so they are right. Calibration
  will always tell this microphone's owner to check the cable for channel 2: SI-4 is now seen on hardware.
- **Android delivers float.** The peak is 5327/32768 to the digits shown, which fits a 16-bit microphone. That is the case SI-3
  is about: clipping at the top of the wave would not be counted. Inferred from one number, not proven.
- **Hear yourself was off** (`monitoringTracks` 0). The 0 dips and the 1.3 ms (a 64-frame cushion) are therefore no test of monitoring.
- The 0 input xruns still can't be told apart from "not counted" (SI-6).
- The level leaves room: a trim toward -6 dBFS would be about +9.8 dB for this take.

### Calibration on hardware

From the owner's two screenshots, 02:03 and 02:07 UTC. Channel 2 was digital silence both times. Channel 1:

| | Run 1 | Run 2, rapping through the window |
| --- | --- | --- |
| Signal | silent or below detection | **present** |
| Noise floor | -70.9 dBFS | -78.3 dBFS |
| Peak | -71.2 dBFS | -25.8 dBFS |
| RMS | -84.4 dBFS | -37.3 dBFS |
| Headroom | 71.2 dB | 25.8 dB |
| Clipped, hum, DC | none | none |
| Advice | check the cable (wrong) | move closer or raise the gain (right for this level) |

**Run 2 measured a voice on real hardware**: it is 41 dB above the noise floor, and the advice fits the numbers.

**The owner reported at 02:07 UTC that calibration didn't seem to pick them up, whatever they did, and at 02:08 UTC that it
"seemed to work much better".** What the source shows about the first impression:

- **Nothing on this screen moves with the voice.** The thin bar above the buttons is the master's level (`Transport.kt:89`). With Hear
  yourself off, the microphone never reaches it. The track's own meter does move, but it is on the Tracks page, hidden here.
- **The panel asks for the performance before it listens.** "Sing or play at your usual level for three seconds" appears together with
  the **Measure performance** button, and listening begins only on that tap. Whoever sings on the words is not recorded.
- **The last thing on the screen is channel 2**, which for this microphone always says "silent" and blames the cable (SI-4). On the
  screenshot it takes the lower half, while "Signal: present" is at the very top.

These explain both the impression and run 1, and no path was found where calibration gets other samples than a take does. They don't
prove there is no intermittent fault. To tell them apart: on the Tracks page, with the vocal track armed and nothing playing, the track's
meter must move with the voice. Then rap through the whole window after the tap. A moving meter and a silent channel 1 would be a real fault.

**Don't apply a trim from this by itself.** Run 2 asks for +19.8 dB to reach -6 dBFS. The recorded take peaked 10 dB louder than
that run (-15.8 dBFS), so the same trim would have pushed it to +4.0 dBFS, over full scale. Three seconds aren't the take.

**The noise floor moved 7.4 dB between the runs**, against the 3 dB this test asks for. The owner tests at home with animals and other
sounds around, so the room alone can explain it. That is also how most people will use it: a quiet step should survive one short noise (SI-7).

**Run 1 in detail.** The performance window was 13.5 dB quieter than the quiet one and about 53 dB below the recorded take, so
no voice was in those three seconds. Calibration and recording read the same buffer (`AudioEngine::captureInput`), and the
simulated engine measures a voice there correctly. The likely reason is timing: it starts on the tap, lasts three seconds and shows no
meter or countdown.

Nor is -70.9 dBFS the room: the same microphone read -84.4 dBFS a moment later. Something louder was in the quiet window,
possibly the tap itself (SI-7).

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
| SI-4 | Medium, seen on hardware | An unused second channel is told to check the cable. With the Samson this happens every time. | `InputCalibration.h:144` | Advise only on channels an armed track uses. |
| SI-5 | Low | The quiet step starts while Hear yourself plays the mic through the speaker, so it measures itself. | `AudioEngine.cpp:484` | Refuse, or say to turn it off. |
| SI-7 | Medium | The quiet step begins on the tap, and counts every sound in two seconds, the tap and the house included: the noise floor moved 7.4 dB between two runs at home. Also, "Reduce input gain at the interface" can't be followed on a C01U Pro: it has no gain knob, and Android shows no control. | `InputCalibration.h:22`, `InputCalibrationPanel.kt` | Word it as "move back"; skip the first 300 ms and take the floor from the quietest parts, so one bark or bump doesn't set it. |
| SI-8 | Low | Calibration is hard to find. App settings → Audio shows latency, dropouts and dips, but nothing there leads to it. The owner looked there first. | `OptionsScreen.kt` Audio section, `SetupPanel.kt` | Add a line there that opens Song settings at Calibrate Input. |
| SI-9 | High for use, seen on hardware | When nobody is heard in the performance window, the panel blames the cable and permissions, though the quiet window just proved the microphone works. Nothing on the screen moves with the voice, there is no countdown, and the words ask you to sing before the button that starts listening. | `InputCalibration.h:144`, `InputCalibrationPanel.kt` | Show a live input level and a countdown, and only say "sing now" once it listens. If the performance isn't clearly above the quiet step, say "I didn't hear you, try again" and keep the result out of any correction. |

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

1. Fix the nine defects above: SI-9 and SI-4 first, then SI-6, SI-1, SI-3 and SI-7. Turn each `KNOWN` line into an ordinary check.
2. Then the first correction: **a trim per USB microphone, suggested by calibration and applied only on a tap**, through
   the path the phone's Mic boost already uses. The WAV stays raw, playback and export match, and no delay is added.
   The paste-ready task list, files not to touch and tests are in [ENGINEERING-REVIEW.md](ENGINEERING-REVIEW.md), section 7.
3. Offer the existing low cut afterwards. Don't automate a gate, a hum notch or noise reduction from these numbers yet.

Decisions for the owner: tap or automatic (the numbers above argue for a tap, checked against a real take); target peak (-6 dBFS suggested) and the most it may add (+24 dB suggested);
remembered per microphone or per song; the low cut's frequency.

## Still needed before this can be accepted

| # | Requirement | Who |
| --- | --- | --- |
| 1 | [Samson C01U Pro test](SAMSON-TEST.md), part 1. Recording and the report passed on a Galaxy S23 Ultra. Open: calibration the owner can trust, the loud test that makes it clip (step 4), Hear yourself on, part 2, and the other affected phone | owner |
| 2 | Which input path the Samson gets (needs SI-6), and format and channels on the second phone. On the first: 48 kHz float32, 2 channels with only the first in use | owner, then Codex |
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
