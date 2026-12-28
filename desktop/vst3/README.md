# VST3 effects preview for Windows x64

In Studio open a track’s menu and choose **Export track as WAV**, then **Apply VST3 effect**. For a WAV mix use **Send to another app** when asked. Direct posting skips this step. For an existing WAV, use the desktop **VST3 → Process a WAV** menu. Studio exports larger than 128 MiB use the regular save flow, then can be processed from that menu.

Choose an installed, trusted Windows x64 effect in the file picker. For a package, open its **Contents → x86_64-win** folder and select the inner .vst3. Confirm the path. The native window opens the plug-in editor or a generic parameter list. Preview plays the first 15 seconds through the Windows default output. Stop, adjust, then preview again. **Render WAV** writes a separate 24-bit stereo copy. Pick a new filename. In the song menu choose **Import tracks or stems** and mute the original for comparison.

This is offline processing. The saved audio travels with the project once imported. Plug-in settings are not saved in the project. There are no live inserts, instruments, MIDI, sidechains or tempo sync. For a shell containing multiple effects the first compatible one is used. Mono sources are duplicated to stereo. The renderer compensates reported latency up to ten seconds and preserves up to ten seconds of reported tail. Inputs are limited to 30 minutes and 8–192 kHz. Leave headroom to avoid clipping.

A separate helper process improves crash recovery. It runs with your Windows user permissions. Only load trusted software. **VST3 → Close active effect** terminates a stuck helper. Temporary audio is local and deleted on normal completion or cancellation. A forced app or system shutdown may leave temporary files.

## Build and check

The x64 Windows job in `.github/workflows/windows-preview.yml` builds the GPLv3 host against JUCE 7.0.12, runs a local VST3 gain and latency test, then includes the helper in the Electron resources. The test plug-in is excluded from the app. Use the manual Windows-only workflow with the matching Studio run ID. See the repository LICENSE for GPLv3 terms. Keep the matching source and dependency notices available with any distribution. VST is a trademark of Steinberg Media Technologies GmbH.

## Live mixer work in progress

`LiveInsert.h` is a transport prototype for Deivox's 128-frame stereo mixer. It is separate from the Windows WAV renderer. To exercise the existing mixer graph with a simulated one-frame-latency effect, run from this folder

```sh
c++ -std=c++17 -I../../app/src/main/cpp live-test.cpp -o /tmp/live-test
/tmp/live-test
```

The test uses a deterministic helper on the same thread. It measures sample alignment and routing, not wall-clock latency. It also checks bypass, invalid samples and a stalled consumer. The two-block buffer in this test is illustrative. The production buffer needs measurements across Windows drivers and processor loads.

### Remaining integration

1. Put the VST3 slot on the existing track effects panel. Load by stable class ID and display the native editor from the helper process. Store per-instance preset state locally. Never let a downloaded project specify executable paths or automatically load untrusted code.
2. Connect the worklet to a native helper via a bounded transport. WebAssembly memory in the Electron renderer is separate from the native process. Never wait on IPC in the audio callback. Reset the plug-in and queues at seeks and dropped input, account for discontinuities, and signal a visible bypass on failure.
3. Use the slot between runChain and MixGraph::mix in AudioEngine.cpp. Include buffering plus reported latency in both source and bus wait calculations, recording offset and click alignment. Reject chains above HoldBack::kMost until delay storage is expanded.
4. Instantiate matching state for Mixdown.cpp on a separate render path. Offline blocks may have other sizes and must never fall back silently to dry audio. Keep the same pre-fader send order as live playback. Compare playback and export with real plug-ins, automation, tails, missing plug-ins and a full project reopen.
5. Freeze processed audio for collaborators without the plug-in. Preserve the editable original and plug-in settings for the owner.
