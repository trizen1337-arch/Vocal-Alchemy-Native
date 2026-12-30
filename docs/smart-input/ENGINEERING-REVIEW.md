# Input compensation: engineering review for the next assignment

Read-only review of commit `71d4d31`. Nothing was built or run; statements come from reading the code. Numbers marked "worked out" are arithmetic, not measurements.
Paths: `cpp/` = `app/src/main/cpp/`, `kt/` = `app/src/main/kotlin/org/paw/app/`, `SC` = `kt/SongController.kt`, `AE` = `cpp/AudioEngine.cpp`, `BE` = `cpp/effects/BuiltinEffects.cpp`, `LE` = `cpp/effects/LibraryEffects.h`.

## Short answer

- **Do an input trim first, through the path the phone's Mic boost already uses.** Monitor gain (`Engine.setInputGain`) plus the take's clip gain (`takeGain` / `takeGains`). The WAV stays raw, playback and export use the same clip gain, no latency is added, and neither the audio callback nor the project format changes.
- **It does not double up with take matching when done this way.** Matching replaces the clip gain with one computed from the raw file. A Gain effect placed in the chain *would* double up.
- **Low cut (DC, rumble, part of the hum) is step two**, as the existing `paw_filter` effect, offered to the musician and visible. Do not insert a hidden first effect: it breaks the rack and tuning model (section 4).
- Do not automate a gate, a notch or noise reduction from this measurement yet (section 6).

## 1. DSP primitives that exist

All built-ins are GPL-3.0-or-later (`cpp/effects/BuiltinEffects.h:17`). Chains always run stereo; a mono plug-in gets two instances (`cpp/EffectHost.h:14-17`), a mono take is played on both sides. The project rate is fixed at 48 kHz (`kt/model/Song.kt:16`); `tools/effect_audit.cpp:150` covers 44.1, 48 and 96 kHz. `run()` has no locks or allocation; allocation is in `buildChain` (`cpp/EffectHost.cpp:196-299`). Effects not listed in `pawLateness` add 0 frames (`BE:2407-2413`).

| Primitive | Where | Range | Latency | Use for compensation | Test |
|---|---|---|---|---|---|
| Filter, `paw_filter`, 2-pole low or high pass | `BE:1864`, hints `BE:2079` | mode 0/1, 20-20000 Hz, Q 0.707-16 | 0 | **Best DC and rumble tool.** Mode 1. | `effects_sanity.cpp:749`, `timing_sanity` |
| Picture EQ, `paw_picture_eq` | `LE:343` | low cut 20-1000 Hz, 3 bells 80-12000 Hz, +/-15 dB, Q up to 10 | 0 | Low cut; bells reach 100/120 Hz harmonics but not 50/60 Hz | `library_sanity.cpp:178-187` |
| 3-band EQ, `paw_eq3` | `BE:306`, `BE:1987` | mid 125-8000 Hz, +/-24 dB | 0 | Tone only | `effects_sanity.cpp:298-316` |
| `Biquad`, `Cut` (building blocks) | `BE:119`, `BE:215` | shelf, peak, Butterworth cut with fade in/out | 0 | Raw material for a real notch | through the EQs |
| Noise gate, `paw_gate` | `BE:937`, hints `BE:2052` | -80..0 dB, attack 0.1-100, hold 0-500, release 10-1000 ms | 0 | Has hysteresis, but **closes to silence; there is no depth control** | `effects_sanity.cpp:626` |
| Gain, `paw_gain`, ramped | `BE:1235`, `BE:2091` | +/-24 dB | 0 | Not for the trim (section 4) | `recording_sanity.cpp:232` |
| Limiter, `paw_limiter` | `BE:1024` | threshold, ceiling -24..0 dB | 0 | Not needed; does not repair ADC clipping | `effects_sanity.cpp:684` |
| True peak limiter | `BE:1182`, `BE:1092` | same | 70 frames | Too late for a monitored input | `mastering_sanity.cpp:71` |
| Mud guard | `BE:1771` | 100-2000 Hz, 0-12 dB | 0 | Tone, not calibration | `effects_sanity.cpp:859` |
| De-esser, tube warmth (TAP) | `cpp/effects/tap/NOTICE.md` | see notice | 0 | Not relevant. GPL-2-or-later, upstream included | `tap_vocal_sanity.cpp` |
| Output guard `PeakGuard` | `cpp/PeakGuard.h:21` | ceiling -0.1 dBFS | 0 live, up to 256 offline | Already protects the monitor output (`AE:862`) and exports (`cpp/Mixdown.cpp:327`) | `clean_sanity.cpp:240-256` |
| Clean noise (spectral) | `cpp/ClipFx.cpp:30`, `:225` | on/off, floor about -16 dB | offline | **Not real-time** (allocates, whole clip). Learns noise from the clip and writes a new file. In the clip menu as "Clean noise" (`kt/ui/ClipTools.kt:151`). Its FFT is MIT, `effects/signalsmith/NOTICE.md` | `clipfx_sanity.cpp:189-210` |
| Bleed remover | `cpp/BleedRemover.h` | none | offline | Removes the known beat, not noise | `clipfx_sanity` |
| `voiceLevel`, `clipPeak` | `cpp/ClipFx.cpp:251`, `:297` | 50 ms blocks, pauses excluded | offline | Better level measure than the calibration RMS. `voiceLevel` has a 100 Hz high-pass, `clipPeak` does not | `clipfx_sanity.cpp:95`, `:214` |
| Input gain glide | `AE:705-724` | linear, about 5 ms (`kSmooth`) | 0 | **The trim for monitoring exists already** | `clean_sanity.cpp:238` |
| Fader and pan ramp | `AE:875`, `cpp/Mix.h` | linear | 0 | Pattern only | `clean_sanity` |
| `HoldBack` | `cpp/HoldBack.h:14` | up to 4095 frames per stage | is delay | Aligns tracks; not a corrector | `timing_sanity` |
| `MonitorFifo` | `cpp/MonitorFifo.h:29` | cushion up to 4096 frames | is delay | Owned by the callback; do not add DSP to it | `monitor_sanity` |
| `LatencyProbe`, `SoundMap`, `MixTone` | `cpp/LatencyProbe.h`, `SoundMap.h`, `MixTone.h` | n/a | n/a | Measurement only. SoundMap (eight octave bands per hop, offline) suits a better noise profile | `recording_sanity`, `soundmap_sanity` |

**Missing:** a dedicated DC blocker, a notch at 50/60 Hz, a real-time de-noiser, a gate with a depth setting.
A high-pass covers DC completely. It covers hum only partly (worked out for the 2-pole filter): 80 Hz cutoff gives -8.8 dB at 50 Hz and -6.2 dB at 60 Hz; 100 Hz gives -12.3 and -9.4 dB. Harmonics from 100 Hz up are barely touched.

## 2. Who owns a processor

| Step | Thread | Where |
|---|---|---|
| Build the whole chain, allocate, activate | control (JNI), effect catalogue mutex | `cpp/jni_bridge.cpp:667-680`, `cpp/EffectHost.cpp:196` |
| Ownership passes to the engine; a stale song generation deletes it | control, `mControlMutex` | `AE:1808-1824` |
| Publish by atomic exchange on `TrackRT::chain` | control | `AE:1820` |
| Adopt, warm up 1024 frames plus latency, crossfade, mark `held` | callback | `AE:819-837`, `AE:839-858` |
| Old chain waits on `mRetired` with a tick | control | `AE:1533-1548` |
| Free after 2 further bursts and no longer `held` (or at once with streams closed) | **disk thread** | `AE:1550-1573`, called at `AE:1385` |
| Track removed: chain dies with the last `TrackRT` reference | disk thread | `AE:60-62`, `AE:1773` |

- **Parameter changes:** control writes `std::atomic<float>` targets (`cpp/EffectHost.cpp:302-316`). The callback alone smooths them every 64 frames, about 15 ms. Integer and toggle ports snap. No rebuild. A changed list of effects needs a new chain (`SC:1754-1759`).
- **Per track:** chain, clips, fader, routing, input mode, armed, monitor. The master is a `TrackRT` too. **Global:** input stream, `mInputGain`, monitor FIFO, record ring, output guard, calibration.
- **Input gain:** one atomic (`cpp/AudioEngine.h:216-219`), glided by the callback. Kotlin sets it when streams open (`SC:1634`) and from the Mic boost slider (`SC:980`, `SC:1817`). It is 1 for anything but the phone mic.
- **Song reset** (`AE:1653-1702`) retires every track and the master chain and resets transport and loop. `openSong` also cancels calibration (`AE:1713`). **`mInputGain` is not reset**; it holds until the next set. The record thread owns the take's writer until it publishes (`AE:2212-2290`).
- Consequence: a processor on the shared input (before the FIFO) has no owner or retire slot today. It would need its own publish and retire path.

## 3. The input path as it is

Order inside `captureInput` (`AE:663-762`), called by the output callback:

1. Backlog drain: up to 64 reads thrown away after opening (`AE:671-689`).
2. One non-blocking read of up to 4096 frames into `mInBuf`, raw negotiated bytes (`AE:691`).
3. **Calibration tap, raw.** Only when settled, stopped and not capturing (`AE:699-701`).
4. Convert to stereo float times the gliding input gain into `mInFloat`; mono is copied to both sides (`AE:703-722`).
5. Meters, after gain (`AE:725-726`).
6. `mMonitor.push`, after gain (`AE:727`).
7. If capturing: fix the start frame, trim to the frame limit, diagnostics on **raw** data (`AE:746`), then **raw bytes** into the record ring (`AE:747`).

| Stage | Raw? | Where |
|---|---|---|
| Record thread to WAV: picks a channel, copies bytes, keeps the input's sample format | raw | `AE:2122-2147`, `AE:1977` |
| Placement: clip shifted by route latency and song lateness | raw file, only `srcStart`/`start` change | `SC:2167-2170`, `SC:2189-2200` |
| Take gain: phone mic boost, else 1, saved on clip and in `takeGains` | gain is metadata | `SC:2090`, `SC:2198`, `SC:2205` |
| Take matching with a rack: clip gain set toward -20 dBFS voice | metadata | `SC:3292-3317` |
| Playback: the disk thread applies clip gain and fades | gained | `cpp/Timeline.cpp:167` |
| Mixer: held clip audio, **then live monitor audio added, then chain**, then fader | gained | `AE:1010`, `AE:1024-1039`, `AE:1083`, `AE:1088` |
| Master chain, master fader, click, output guard | processed | `AE:1277-1332` |
| Mixdown: same clip renderer, fresh chain of the same effects, same fader law | processed | `cpp/Mixdown.cpp:134`, `:246-259` |
| Latency test: records `mInFloat`, after gain | gained | `AE:1334-1335` |

So the calibration tap, the diagnostics and the WAV see raw input. The meters, monitoring and latency test see the trimmed input. A test already holds the raw-WAV property with gain set to 2 (`tools/input_calibration_capture_sanity.cpp:75-108`).

## 4. Where compensation can go

| Insertion point | Raw take | Monitor = playback = export | Latency | Project file | Web | Real-time risk |
|---|---|---|---|---|---|---|
| **A. Existing trim path** (`setInputGain` + clip gain + `takeGains`) | kept | yes for level, until matching or a hand edit changes the clip | 0 | none: `Clip.gain` and `takeGains` exist (`kt/model/Song.kt:42`, `:321`), limit 501x (`:25`), only written when not 1 | shared Kotlin; trim stays 0 unless set | none, gliding is tested |
| **B. First effect in the track chain** | kept | yes, by design: live input joins before the chain | 0 for the low cut | none as an ordinary `Effect`; a *hidden* one needs a new field | shared engine and Kotlin | proven path |
| C. Monitor only (before the FIFO) | kept | **no**: the singer hears a cleaned voice, the take plays unclean | 0-n | none | shared | new owner needed |
| D. In the record writer | **lost** | playback and export yes, monitor no | file must be shifted if late | none, but irreversible | shared | off the callback, but a wrong measurement is baked in |
| E. In the callback before the ring | **lost** | yes | shifts the take | none, irreversible | shared | highest; breaks the raw-WAV test |

**Recommendation: A for the first version.** Reasons:

- It has been in use for the phone mic. Crash recovery (`SC:2107`, `SC:1317`), undo, Takes panel and export already carry it.
- It fixes a real gap. A USB mic is monitored at unity (`SC:1634`) while the finished take may be raised toward -20 dBFS (`SC:3311-3315`). So the singer hears the chain working at a different level from playback. The existing guard keeps an over-boosted monitor under full scale.
- It adds nothing to the callback or to overdub alignment.

**Does a trim double up with the automatic boost?** `takeGains(track)` reads level and peak from the raw file and *replaces* a clip's gain, but only when that gain still equals `defaultGainOf(clip)` (`SC:3308-3315`, `SC:2552`).

- Trim in **both** `clip.gain` and `takeGains`: replaced by matching. No doubling. Without a rack the trim stays, and `fitBoost` lowers it if the take would pass full scale (`SC:2291-2311`).
- Trim in `clip.gain` **only**: looks like a hand setting, so matching skips the take. Wrong.
- Trim as `paw_gain` in the chain: added on top of matching. Wrong.

**Why B is not free.** `Track.withRack` rebuilds `effects` as tuning slot plus rack (`kt/model/Rack.kt:126`), so an extra first effect is dropped. Loading accepts a rack only if tuning plus rack equals the effect list exactly (`kt/model/Song.kt:684`). Tuning is found by looking at the *first* effect (`kt/model/Tune.kt:58`). A hidden cleanup effect in front therefore hides both. The safe form is the visible `paw_filter` added through `withShownEffects` (`Rack.kt:129`), which lands after tuning. The Clean Lead, Warm Lead, Doubles and Spacious Ad-libs presets already start with a low cut (`kt/model/VocalPresets.kt:55-71`), so offer it only when there is none.

**DC and the boost.** `clipPeak` includes DC, and clip gain also multiplies it. Worked out: 1% DC on a take raised by 30 dB becomes about 32% ahead of the compressors. Presets without a low cut (for example Punchy Rap, `VocalPresets.kt:90`) receive it. This is the best argument for step two.

**Web build.** The browser compiles the C++ files named in the app's CMake list (`web/studio/engine/build.sh:18-19`). The calibration tap in the engine is compiled there but unused; the JNI entries are excluded by `#ifndef __EMSCRIPTEN__` (`cpp/jni_bridge.cpp:274-297`). The panel file is in `skip` and its call is cut by an exact text match (`web/studio/patches.mjs:2`, `:10`). `sync.mjs` stops the build if a patch no longer matches the expected number of times. So:
- keep the line `    InputCalibrationPanel(controller)` unchanged, or update the patch;
- new functions in `Engine.kt` are generated for the web automatically (`web/studio/gen.mjs`), so Android-only calls belong in `InputCalibrationBridge`;
- `SongController.kt` is shared. It must not refer to anything in the skipped panel file.

## 5. Defects found in calibration and diagnostics

| # | Severity | What happens | Evidence |
|---|---|---|---|
| D1 | Low-medium | **Wrong advice for short loud sounds.** `RaiseInput` depends on the RMS of the whole 3 s window. Example: one 5 ms, 0.6-peak burst in three seconds is -35.2 dBFS RMS with 4.4 dB headroom (worked out). The panel says to raise the gain "slightly"; 5 dB more clips. Claps, snaps and percussion hit this; normal singing should not. | `cpp/InputCalibration.h:149-153` |
| D2 | Low | **The unplug message never appears.** `noteStreamLoss` raises the version, and the panel checks the version before it asks for the status. On unplug the musician reads "The audio state changed. Start a fresh calibration." instead of "Reconnect the input and retry." The host test asks the engine directly, so it passes. | `AE:595`, `kt/ui/InputCalibrationPanel.kt:74-77`, `AE:510-511` |
| D3 | Low | **Clipped samples are under-counted on float or 32-bit streams fed by a 16 or 24-bit converter.** Positive full scale is 32767/32768 or lower, but the threshold for those formats is exactly 1.0, so only negative peaks count. A take clipped only on the positive side reports 0. `LowerInput` still appears because headroom is under 3 dB. The recording diagnostics share the threshold. Needs a device that negotiates such a format. | `cpp/AudioDiagnostics.h:32-36`, `cpp/InputCalibration.h:81`, `cpp/WavFile.h:29-40` |
| D4 | Low | **An unused second input gets a warning.** Advice is given for every stream channel, without looking at what the armed track records. A mic in input 1 of a two-input interface shows "Check input selection, microphone permissions and the cable" for channel 2. | `cpp/InputCalibration.h:144-156`, `AE:549-575` |
| D5 | Low | **The engine accepts a calibration while it makes sound itself.** Only transport and recording are refused. With "Hear yourself" on and the phone's speaker, the monitor plays the mic back into the "quiet" window. Pads, keys and pattern previews also sound while stopped; I did not trace whether the panel can be open then. The panel only covers the transport and the latency test. | `AE:484`, `AE:1020-1039`, `AE:1110-1135`, `InputCalibrationPanel.kt:41` |

Not a defect but relevant: capture starts on the button tap. A 10 ms thump at 0.1 lifts a -65 dBFS room to about -46 dBFS (worked out), because the floor is a plain RMS over two seconds.
I found no data race or callback allocation in `InputCalibrationCapture`: the callback claims the window by compare-exchange and copies once (`cpp/InputCalibrationCapture.h:41-57`), and the control side waits out that copy (`:69-79`).

## 6. When not to trust the values automatically

| Value | Why |
|---|---|
| Peak and headroom | Three seconds, once. Performers get louder in a real take. Suggest, never apply silently. |
| RMS level | Includes pauses (D1). Use peak, or `voiceLevel` on a real take. |
| Clipping | Cannot be undone by any trim. If anything clipped, offer no trim at all, only the hardware advice. Clipping before the converter may sit below full scale and go unnoticed. |
| Noise floor | Full band and unweighted, includes tap noise, traffic, monitor bleed. A gate threshold from it would cut quiet words. |
| Hum flag | True when 49-51 or 59-61 Hz holds 30% of the quiet window's power (`InputCalibration.h:136-139`). A fan or rumble there looks the same; hum made mostly of harmonics is missed; so is weak hum under louder hiss. Not a reason to notch by itself. |
| DC offset | Trustworthy enough to *offer* a low cut if both windows agree. The report prints only the performance window's value, while the advice uses the larger of the two (`AE:565`, `InputCalibration.h:155`). |
| Phone mic, some USB phones | The mic runs with Android's Camcorder preset, USB asks for Unprocessed (`AE:178-179`). The phone may still apply gain control, so levels can move after measuring. |
| Low-level 16-bit input | A trim lifts converter noise too. It cannot replace the mic's own gain knob. |
| A stored trim | Wrong once the mic's hardware knob moves. The app cannot see that. |
| Xruns | A discontinuity is detected only where the counter exists (`AE:514`). |

## 7. Task list for Codex (paste-ready)

> **Goal:** a per-device input trim for USB microphones, suggested by calibration and applied only when the musician taps. The recorded WAV stays bit-exact.
>
> **Do not touch:** `captureInput` order, the record ring, `demuxAppend`, `MonitorFifo.h`, `HoldBack.h`, `EffectHost.*`, `Mixdown.cpp`, `Timeline.cpp`, the project format version, anything in `social/`. No new dependency.
>
> 1. **Fix D1, D2, D4 and D5 first.** `InputCalibration.h`: `RaiseInput` only when headroom is also large (for example over 12 dB). `InputCalibrationPanel.kt`: ask for the status before comparing the version, keeping the failure text through the version change. Give channel advice only for channels an armed track uses, or label the others "not used". `beginInputCalibration`: refuse while a pattern preview, live sound or software monitoring is audible. Consider D3 separately, since it changes the diagnostics count too. Extend `tools/input_calibration_sanity.cpp` and `tools/input_calibration_capture_sanity.cpp`.
> 2. **Suggestion as a pure function.** Add `suggestedTrimDb(const Channel&)` to `InputCalibration.h`. Peak-based: target peak minus measured peak, limited to 0..max dB. Return nothing if any sample clipped, the signal is not present, or the signal is less than 10 dB above the floor. Test in `tools/input_calibration_sanity.cpp`: quiet voice, hot voice, clipped, silence, noisy, stereo with one dead side.
> 3. **Pass numbers, not text, to Kotlin.** Add one call on `InputCalibrationBridge` in `jni_bridge.cpp`, inside the existing `#ifndef __EMSCRIPTEN__`, tied to the same version token. Do not parse the report string.
> 4. **Store per device, not in the song.** `AppPrefs.kt`, keyed by `InputDevice.serialize()`, in the style of `latencyTrimMs` (`AppPrefs.kt:165`). Device names must not reach project or shared files (`ProjectFileTest.kt:249`).
> 5. **One helper in `SongController.kt`** for "gain of the current input": Mic uses `micBoostDb`, USB uses the stored trim, else 0 dB. Use it at the four places that ask for `InputDevice.Mic` today: lines 980, 1634, 1817 and 2090. Then `clip.gain`, `takeGains` and the crash note follow by themselves. Add a public setter for the panel. A change during a take must not alter that take's `takeGain`.
> 6. **UI.** In the result step show "Use +N dB for this microphone" and a slider with reset to 0 for USB in `IoPanel.kt`. Correct the "bit-perfect" label in `OptionsScreen.kt:142` when a trim is on (the recording still is, the monitor is not). Say that the trim does not repair clipping.
> 7. **Tests.**
>    - new `tools/input_trim_sanity.cpp`, registered in `tools/host_checks.sh` with the same source list as `input_calibration_capture_sanity`: raw WAV equals input at trims 0, +6 and +24 dB; monitor output changes by the trim; clip gain in playback equals mixdown; `routeLatencyFrames` and `songLateFrames` unchanged; no click when the trim moves;
>    - `ControllerEditsTest.kt`: USB take gets `clip.gain == takeGains[take] == trim`; matching replaces it and is not multiplied; switching USB, phone, USB restores each value; an old song opens unchanged;
>    - `ProjectFileTest.kt`: no device name or trim key in an exported project.
> 8. **Web.** Run `node web/studio/sync.mjs`. Keep the panel call line intact.
> 9. **Second change, separate commit:** when DC or hum is reported and the target track has no low cut, offer "Add a low cut" that adds the visible `paw_filter` (mode 1, 80 Hz, Q 0.707) at the front of the shown effects through `withShownEffects`. One undo step. Mind that `edited()` renames a rack to an edited one and sets Depth to 100% (`Rack.kt:51`): build the new list from the shown, already scaled effects.
>
> **Accept when:** host checks and unit tests pass; the raw-sample test still passes untouched; trim 0 gives the same results as before; a USB take with and without a rack peaks at the same level in playback and WAV export; Android debug build compiles. A physical Samson C01U Pro check stays open until someone does it.

**Decisions only the owner can make**

1. Suggest and tap (recommended), or apply automatically?
2. Target peak: -6 dBFS suggested. Maximum trim: +24 dB suggested (Mic boost goes to +32).
3. Remember the trim per microphone on this phone (recommended), or per song?
4. Low cut default: 80 Hz, or higher for rap vocals? The presets use 110-300 Hz.
5. Should the web and Windows studio get a USB trim slider without calibration?
6. Later: is a gate with a depth control, a true hum notch or live noise reduction wanted? Each is new DSP and new review work.

## 8. Not verified

- Which sample format and channel count the Samson C01U Pro negotiates on real phones (decides D3 and D4), and whether its system driver applies processing.
- Whether every path that opens another song reopens the streams and so resets the input gain. I only saw the gain set at stream opening and from the slider.
- Nothing was compiled or run for this review.
