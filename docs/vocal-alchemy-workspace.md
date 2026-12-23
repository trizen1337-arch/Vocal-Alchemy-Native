# Vocal Alchemy: vocalist workspace

## Alpha 3

The Android application has one project model and one native audio engine. Each workspace is a view of the same project; the transport stays pinned below the workspace.

- **Tracks:** import/place takes, arrange beat and vocal tracks, trim, select, split and edit clips. Deep editing stays in the track/clip inspector.
- **Mix:** existing native mixer, track gain/pan, mute/solo, master and per-track effects. Do not duplicate controls into the lyric sheet.
- **Beats:** drum/sample/pattern tools are available, but outside the primary vocal workflow.
- **Lyrics:** switch directly from the mode bar or song menu; portrait uses the whole workspace, landscape uses the side panel. Paste/edit text, read with adjustable font size, and scroll while record/play/stop remain visible. Lyrics are project metadata; changes save through the existing project store, do not touch engine or undo history, and existing manifests open with an empty sheet.

The branded adaptive launcher icon uses the approved waveform emblem, centered within Android's adaptive safe area; the project list shows the mark alongside the title and the empty-project screen shows the wordmark. No splash delay or redesigned recording screen.

## Alpha 4 — one-tap recording

Normal Record arms only the selected audio track and begins capture immediately when its input is ready. In the absence of a selection, prefer a previously armed ready track, then an empty ready track, then create a new vocal track. Selecting the master or a beat track cannot record into it. A selected audio track with existing clips accepts a new take non-destructively; the usual take undo removes only the new clip reference. Explicit simultaneous multi-track capture remains available as **Record armed tracks** in the song overflow when multiple tracks are armed. The existing input-switch rule waits for successful opening of the selected input, with a cancelable four-second timeout. An unplugged explicitly configured device does not silently switch to the phone mic.

## Alpha 5 — reusable vocal DSP and sessions

Kotlin/Compose owns the UI, persistent state and non-real-time orchestration. C++ owns the single native Oboe engine, signal routing, playback, capture, and mixdown. Reusable DSP can be written in C, C++ or Rust; prefer proven source with a compatible license and expose a narrow stable real-time ABI (LADSPA or a small C adapter). The callback must not allocate, block, perform disk I/O or call Kotlin. A second transport or mixer would add latency and state duplication, so we do not graft a separate DAW engine into Vocal Alchemy.

The original TAP DeEsser and TubeWarmth C modules are statically embedded through namespaced C-to-LADSPA entry points. Source provenance, licensing and safety changes are documented in `app/src/main/cpp/effects/tap/NOTICE.md`. Standard host chain, wet/dry, bypass, control smoothing and mono-to-stereo handling are reused. Local native tests verify frequency-selective de-essing, warmth processing, stereo isolation, bypass and finite output. No desktop VST binary or imported proprietary preset is included.

New song offers Vocal session or Blank project. Vocal sessions have Beat, Lead, Doubles, Ad-libs and Master lanes; input monitoring defaults off. Original editable Clean lead, Warm lead, and Spacious ad-libs factory racks can be applied to an audio track as one undoable replacement. Presence, Warmth and Space are shortcuts to the actual EQ, saturation and reverb controls. They create no additional processing stage. Factory settings are conservative starting points, not finished mixes. The next preset milestone is naming/saving the user's own racks and importing/exporting presets, after the device proves these effects and quick controls reliable.

## Before expanding the mixer

1. Phone test: install/update, import real MP3 and AAC M4A in portrait, place and play both, save/reopen, export WAV. Verify old projects still load.
2. Phone test: paste multiline lyrics, change reading size, record and scroll with the controls visible, switch back to Tracks/Mix during playback, and reopen the song. Check existing projects, in-place upgrade and recorded takes.
3. Calibrate monitoring/overdub timing with headphones and stable input routing; add clear count-in and punch-in/out workflow without altering raw takes.
4. Refine mixer with input/output metering, coherent gain staging and existing per-track FX editor. Curate vocal chain (EQ, de-esser, compressor, saturation, reverb/delay) using compatible native components, not proprietary BandLab code. Keep actual audio processing outside the UI thread.
5. Add optional paced lyrics scrolling/cue points only after manual recording workflow is reliable. Add buses/sends and mastering/stem export after core recording and project integrity are validated.

All private alpha builds use the same dedicated signing certificate and increasing versionCode. No public APK release or paid services without owner approval. Real codec and recording behavior require the S23 Ultra test, even when host/JVM regression suites pass.

## Alpha.6: master audition and icon packaging

Open song menu > Mastering (or Master > FX > Mastering). Five original profiles Balanced, Punch, Clarity, Warm, Natural and three strengths reuse the existing EQ, compressor, TAP warmth and stereo sample-peak limiter. Selections preview the running stereo bus only; Original and Cancel restore the saved master, and Apply persists one undoable replacement. No vocal effects, individual faders, audio or lyrics change. A positive master fader is capped at unity because it follows the limiter. The audition is **not loudness-matched** yet; the limiter is sample-peak (-1.5 dBFS), not certified true peak. Next: measured offline analysis (integrated loudness/true peak), auto input gain, gain-matched A/B and independent mastered export.

Launcher uses the approved brand art as actual legacy-density PNGs plus a safe-zone adaptive foreground bitmap and background. The manifest references the new mipmap resource. Signed APK validation checks manifest and PNG payload; app settings displays the installed version. No package ID or signing key change. Alpha.5 mic recording was confirmed by Emery on the S23 Ultra after upgrading from alpha.2; recording logic intentionally unchanged.
