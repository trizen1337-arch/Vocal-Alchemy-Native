# Smart Input: extended reliability testing

30 December 2026, branch `claude/smart-input-reliability`. Tests only: `app/src/main` is untouched. **No result here is from real hardware.** *Simulated* means the real C++ engine on simulated Oboe (`tools/reliability/fakes`); *emulator* means Android 14 in CI.

Versions: **A** is the baseline `bbf5147`; **B** is Codex's branch `e197115`.

## Result

No recording lost, doubled or changed a single sample in simulation, for either version, except where the test made Android or the disk lose sound on purpose. Every loss the app could know of was reported exactly.

| Simulated run | A | B |
|---|---|---|
| Full suite, 22 scenarios, sound 12 times faster than life | 180 passed, 0 failed, SI-3 and SI-6 still there | 180 passed, 0 failed, after one test was corrected (below). SI-3 and SI-6 fixed |
| 5, 10 and 30 minutes at normal speed | 60 passed, 0 failed | Not repeated: the recording path is the same code |
| Thread and address sanitizers, 16 scenarios | No races, no memory errors | 68 passed, no races, no memory errors |

The corrected test: the "switched back and forth" scenario could end with Hear yourself on, and B then rightly refuses to calibrate (SI-5). The test now switches it off first; three repeats passed on B and one on A.

## What was tested (simulated)

The simulated route copies what the owner's phone reported for the Samson: 48 kHz float, two channels with the second one empty, 96-frame bursts, 3,072 frames of input buffer. Every input sample carries its own number, and the finished WAV is read back byte by byte, not through the app.

| | Result |
|---|---|
| 5, 10 and 30 minute takes, beat on and off, Hear yourself on and off (12) | All exact: 86,400,000 of 86,400,000 frames at 30 minutes |
| 30 minutes in stereo with an empty second channel | Exact; the right side is exact silence |
| Memory over 30 minutes | Flat: 5.56 to 5.58 MB asked for |
| Callback time | Half under 16 µs, 99.9% under 128 µs, of 2,000 µs. Desktop times: a phone is slower. The owner's phone reported at most 774 µs |
| Buffers | Speaker buffer constant (768 frames; 288 with Hear yourself on). No dips, beat never ran dry |
| 144 layouts: 44.1/48 kHz, 16, 24, 32 bit and float, mono and stereo, channel 1, 2 and stereo, three burst sizes | 144 of 144 exact |
| Levels from -80 dB to 12 dB too loud, four formats | 40 of 40 takes are the raw input; peaks right in 40 of 40 |
| Unplugged, speaker lost or route reopened, 400 times at random moments | 400 of 400 whole up to the cut, every loss reported, nothing piles up |
| 1,000 short takes | All whole, nothing left behind |
| Callbacks up to 54 ms late | Nothing lost |
| Later than that | Android has to drop sound. Reported where Android counts it; otherwise A says 0 (SI-6) and B says null in the copied report |
| Storage stops for 4.3 s (float) or 9.7 s (16 bit) | Nothing lost |
| Storage stops for 7.0 s or 12.4 s | Sound is lost, and the reported number is exact |
| Hear yourself, gain, diagnostics and calibration switched 4,190 times during a 3 minute take | Exact |

**Worth knowing:** a microphone on a clock of its own moves against the beat. At 60 millionths of difference that is about 100 ms after 30 minutes, and the app doesn't correct it. Headphones plugged into the microphone itself share its clock.

**The suite was tested too.** Four faults were built into copies of the engine: one doubled sample every 40 seconds, one lost burst, memory taken on the audio thread, and a slow callback. All four were caught (`selftest.sh`).

## Android emulator

Version B, Android 14, real taps on the real app ([run 52670882967](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52670882967)). Every take ran on in the same app with its recording service, and no exact silence was longer than a tenth of a second.

| During a take | In the file | It lasted |
|---|---|---|
| 10 minutes with the screen off | 622.4 s | 622.2 s |
| The phone dozes, unplugged | 88.0 s | 87.9 s |
| Screen off and on twelve times | 43.0 s | 42.9 s |
| The Home button, twenty seconds | 30.8 s | 30.7 s |
| To other apps and back, three times | 39.4 s | 39.2 s |
| The phone turned four times | 27.3 s | 27.2 s |
| Dark mode and larger letters, and back | 27.6 s | 27.4 s |
| Android asks for memory back | 24.9 s | 24.8 s |
| Android throws the screen away behind the app | 31.1 s | 31.0 s |
| **Android's sound system restarts**, app in sight | 28.8 s | 30.9 s |
| **Android's sound system restarts**, screen off | 32.8 s | 33.7 s |

- **Memory over the 10 minutes:** 82 to 83 MB, native heap 16.8 MB throughout, 30 threads and 104 open files at both ends.
- **A gap nobody mentions:** when Android's sound system itself is killed, the take survives and goes on in the same file, but 1 to 2 seconds are missing and what follows sits too early. The next take is fine. This is rare on a real phone. Reproduce: record, `adb root`, `adb shell 'kill -9 $(pidof audioserver)'`, stop after 12 s and compare lengths.
- **What the emulator can't say:** its microphone doesn't hear the tone played in the room, here or in the project's own emulator tests, so sound quality and small gaps can't be judged. It gives faint noise with single tenths of exact silence, also with the app simply in sight.
- That run is marked as failed in GitHub because of one check in each half: the comparison take had to contain the tone. The script no longer judges that. The corrected script has not been run again.
- Two earlier runs failed through the script's own mistakes (it read file sizes from a folder that learns of them late), not through the app.

## Not tested

- Real hardware: nothing in this report. Physical results are in ACCEPTANCE-REVIEW.md.
- Hear yourself and a beat with the screen off on Android (simulated only), Bluetooth, and a real USB disconnect.

## Use it on another version

```
tools/reliability/run.sh --app <checkout> --quick      # about 2 minutes
tools/reliability/run.sh --app <checkout> --full       # about 5 minutes
tools/reliability/run.sh --app <checkout> --sanitize   # about 5 minutes
tools/reliability/run.sh --app <checkout> --realtime   # 30 minutes
tools/reliability/selftest.sh                          # 1 minute
```

For the emulator, put the full commit in `tools/reliability/TARGETS` and push `claude/smart-input-reliability`. The workflow only builds and tests, with a read-only token and no secrets. One scenario alone: `tools/reliability/build.sh <checkout> /tmp/r && /tmp/r/reliability unplug rounds=400 seed=7`.
