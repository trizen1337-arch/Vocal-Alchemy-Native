# Smart Input Calibration foundation

The native entry point is `InputCalibration::analyze` in `app/src/main/cpp/InputCalibration.h`. Call it on a worker with the diagnostics `AudioRouteReport` and two borrowed PCM windows from the same route. Capture at least one second of quiet with playback stopped, then a representative performance including its loudest passage. Each window accepts up to ten seconds of complete interleaved mono or stereo PCM frames. The analyzer reuses the recorder's format and clipping definitions. It retains measurements only, with no audio files, uploads or gain changes.

Results include per-channel peak, RMS, AC RMS, headroom, clipping and invalid sample counts, DC offset, noise floor in dBFS, signal availability, and recommendation codes with user-facing text. Noise floor uses quiet-window AC RMS, with digital silence represented at −120 dBFS. Hum checks use a Hann-windowed estimate around 50 and 60 Hz on up to the first two quiet seconds. Reports distinguish an unevaluated hum check and an unavailable input from observed digital silence. Hum indicators are advisory and require a repeat quiet sample to verify. The reusable analyzer owns no microphone or buffers. The Android adapter below supplies temporary PCM windows.

The focused host test passed eight synthetic scenarios covering silence, nominal levels, clipping, low signal, DC offset, both mains frequencies, missing or invalid windows, and stereo PCM diagnostics parity. It is registered in `tools/host_checks.sh`. Run it independently from the repository root.

```sh
g++ -std=c++17 -O2 -Wall -Wextra -Werror -Itools/fakes -Iapp/src/main/cpp tools/input_calibration_sanity.cpp -o /tmp/input-calibration-sanity
/tmp/input-calibration-sanity
```

## Android integration

From an idle Studio project, open **Setup → Audio I/O → Calibrate Input**. Select **Measure quiet** and keep the room quiet for two seconds. Then select **Measure performance** and sing or play normally for three seconds. Results report each negotiated channel separately. If Android denied microphone access, enable permission in Android Settings and reopen Studio. Calibration uses the Studio route already open. It also leaves the previous routing, gain, monitoring and effects as they were.

The adapter copies raw input frames into two buffers allocated on the control thread before capture, sized to two and three seconds at the negotiated format. Each capture stage has a deadline and a fixed buffer size. The audio callback copies frames and never waits for analysis. The worker takes ownership of both temporary buffers and discards them on return. Cancelling or leaving the panel, starting playback or recording during capture, opening another song, and losing or reopening the input invalidate pending calibration. The UI checks the stream generation before displaying or retaining results.

The analysis transport reports an unavailable window separately from a stream read error or a change in the input xrun count. An xrun comparison is possible only when the route provides the counter. A timeout indicates insufficient frames for analysis. It does not establish a discontinuity in a recording. The calibration path does not save microphone samples or alter the recording write path.

The native integration fixture is registered in `tools/host_checks.sh`. It passed 24 checks with the real engine and simulated Oboe, covering both stages, cancellation, reopen, unplug, separate capture and analysis failures, recording priority, and exact raw sample equality in the resulting stereo WAV. The eight analyzer scenarios remain independently runnable. Web bridge generation passed, with the Android-only entry excluded from the web build. The Android SDK and hardware were unavailable in this workspace. APK compilation, microphone-permission behavior on a phone and physical USB calibration remain device checks.
