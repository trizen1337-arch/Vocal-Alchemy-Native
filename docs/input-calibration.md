# Smart Input Calibration foundation

The native entry point is `InputCalibration::analyze` in `app/src/main/cpp/InputCalibration.h`. Call it on a worker with the diagnostics `AudioRouteReport` and two borrowed PCM windows from the same route. Capture at least one second of quiet with playback stopped, then a representative performance including its loudest passage. Each window accepts up to ten seconds of complete interleaved mono or stereo PCM frames. The analyzer reuses the recorder's format and clipping definitions. It retains measurements only, with no audio files, uploads or gain changes.

Results include per-channel peak, RMS, AC RMS, headroom, clipping and invalid sample counts, DC offset, noise floor in dBFS, signal availability, and recommendation codes with user-facing text. Noise floor uses quiet-window AC RMS, with digital silence represented at −120 dBFS. Hum checks use a Hann-windowed estimate around 50 and 60 Hz on up to the first two quiet seconds. Reports distinguish an unevaluated hum check and an unavailable input from observed digital silence. Hum indicators are advisory and require a repeat quiet sample to verify. This foundation has no microphone acquisition, JNI binding or Audio I/O screen. A future caller owns the temporary capture buffers and discards them after analysis.

The focused host test passed eight synthetic scenarios covering silence, nominal levels, clipping, low signal, DC offset, both mains frequencies, missing or invalid windows, and stereo PCM diagnostics parity. It is registered in `tools/host_checks.sh`. Run it independently from the repository root.

```sh
g++ -std=c++17 -O2 -Wall -Wextra -Werror -Itools/fakes -Iapp/src/main/cpp tools/input_calibration_sanity.cpp -o /tmp/input-calibration-sanity
/tmp/input-calibration-sanity
```
