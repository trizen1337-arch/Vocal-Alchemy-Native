# Windows x64 VST3 preview

## Live mixer inserts

1. Open **Effects** on an audio track, return bus or master, then **+ VST3**. Stop recording or exporting before changing a slot.
2. Pick an installed stereo effect. For a Windows bundle, open **Contents → x86_64-win** and select the .vst3 inside. Confirm the path. Only load trusted plug-ins. Each runs in its own process with your Windows user permissions.
3. Adjust the native editor during playback. A generic parameter list opens if the plug-in has no editor. Closing the window keeps the effect active. Click its name in Effects to reopen the editor, bypass, enable or remove.
4. Export normally. The export processor takes a snapshot at the first block. Avoid changing settings during a bounce. The plug-in follows Deivox effects and precedes the fader and sends.
5. Reopen the song on this computer and confirm **Load effects** to restore your settings. Choosing **Keep offline** leaves playback and export dry for these slots. A saved slot can be loaded individually. Wait for the active name to appear before exporting.

Windows stores the local slot configuration by project directory and track ID under the app user data folder in VST3. State is sampled every 1.5 seconds and on clean shutdown. Renaming or moving a project may disconnect its slots. The project file itself does not carry native plug-in state. For collaborators, export the processed track to WAV and use **Import tracks or stems**. Keep the editable original muted.

### Preview limits

- One VST3 per strip and four assigned slots per project. No VST instruments, MIDI, automation of native parameters, tempo sync or external sidechains. Shells use their first compatible effect.
- The 16-block queue adds 2048 samples per active routing stage, about 43 ms at 48 kHz, plus plug-in latency. Use for mixing. Remove inserts before low-latency monitoring. Bypass keeps the delay for alignment.
- The host accepts up to 2047 samples of plug-in delay. Built-ins and VST3 together must fit 4095 samples per stage including buffering. Changing plug-in latency requires reloading. Missed deadlines use delayed dry audio. Export waits for a separate instance and fails on interruption. Test with your plug-ins before using on important work.
- Only local audio and local plug-ins are exchanged via the helper. Process isolation is crash protection, not a security boundary.

## Standalone WAV processing

The **VST3 → Process a WAV** desktop menu and the optional additional processing step on WAV export launch a separate offline effect. **Preview** plays the first 15 seconds through Windows. **Render WAV** writes a separate 24-bit stereo file. Inputs are limited to 30 minutes at 8–192 kHz, with up to ten seconds of reported tail and delay compensation. Exports over 128 MiB use normal saving first. **Close active effect** terminates a stuck standalone helper. A forced shutdown may leave temporary audio files.

## Build and checks

The Studio job in `.github/workflows/windows-preview.yml` builds the updated engine. Use the manual Windows-only workflow with that Studio run ID. The Windows job builds JUCE 7.0.12, checks a compiled gain and delay fixture, and runs an Electron integration check before packaging. Only the host ships in the app. Keep GPLv3 source and dependency notices available with distributions. VST is a trademark of Steinberg Media Technologies GmbH.

From this folder, exercise routing, send levels, timed bypass and late or missing responses with a deterministic test processor.

```sh
c++ -std=c++17 -I../../app/src/main/cpp live-test.cpp -o /tmp/live-test
/tmp/live-test
```
