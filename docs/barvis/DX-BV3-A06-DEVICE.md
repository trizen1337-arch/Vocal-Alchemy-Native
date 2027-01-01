# BARVIS V3-A · Physical test card

**A06 · Procedure ready · No device results yet · Phase B on hold**

## Start on your phone

1. Use a test build whose source SHA you can verify. The reference is [56a043e](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/commit/56a043e5acf09857201bba82f73dc6d65d0cd0cd). A public Beta 8 install alone cannot verify Phase A. If DeepSeek fixes something, use its exact candidate SHA for the final run. If no matching build is available, mark BLOCKED. Keep your installed release and its projects intact.
2. Use only disposable local songs and made-up words. Use wired headphones at low volume. Turn monitoring off. Disconnect USB initially. Avoid screen recorders that use the mic. Device speech services may send speech off-device. Skip speech if you do not consent and mark it untested.
3. Start with **P01–P05**, then **U01–U03** with the Samson. Inside a song use the Studio menu → **Ask Barvis**. Reopen after each completed action. Type commands unless the step says **speak**. A speech preview requires a tap to run.
4. Copy this line into private notes for each test or download the [results sheet](DX-BV3-A06-RESULTS.csv). Keep one row per attempt. A blocked or untested row never counts as a pass.

```text
Run / source SHA / build ID / device + OS / input → output / test ID
Typed or spoken / recognized words / before → after / exact message
PASS • FAIL • BLOCKED • UNTESTED / evidence reference / repeat count
```

**Stop immediately** for an unintended recording, a wrong-project edit, loss of a take, unexpected sharing, persistent unexplained microphone activity or unsafe headphone volume. Stop transport and monitoring, close speech, preserve the disposable project and record the sequence. Don't retry on valuable work. Keep audio, diagnostic reports and identifiable screenshots private. A redacted note with the exact result is enough.

## Android · First pass

### P01 · Idle and permission denial

With microphone permission denied on the test install, start Studio, play an imported test clip, move a fader and type **how do I tune my voice**. Expect usable text help and playback without capture. Try the speech mic and decline permission if asked. Expect a clear refusal or system permission prompt, no edit and no take. Re-enable permission in Android Settings → Apps → the test app → Permissions → Microphone. Record any system speech service permission separately.

### P02 · One edit and Undo

Create a vocal session. Select Lead. Note Lead and Doubles fader values. Type **turn this track up**. Only Lead should rise by 3 dB within range. Type **undo** once. Both values and the clips should match the initial state. Type **turn the voice down 6 dB**. Expect guidance about the supported step with no change. If the display rounds values, record the displayed values and precision.

### P03 · Speech cancellation and handback

**Speak** using the mic beside Ask Barvis. Say **turn this track up** slowly. Watch partial words, wait for the preview and close it without confirming. No fader should move. Immediately press the normal red Record button, wait for the count, say “first, middle, last” over ten seconds and stop. Check that the take plays from first word to last. Repeat after cancelling while still listening. Check Android's active microphone attribution after each stop, allowing for the indicator's display delay. Recent access alone does not prove active capture.

### P04 · Retake cancellation

Immediately after a completed take, note its lane, length and position. Type **one more time that take was bad**. Expect the Retake dialog before capture starts. Choose **Keep this take**. Replay it. No replacement, extra take or microphone restart should occur. If no dialog appears, record exactly what BARVIS offered.

### P05 · Confirmed recording and persistence

Select the intended input lane. **Speak** “record”. Wait several seconds before confirming. Expect no recording before the tap. Confirm once, wait for transport to show recording, speak a short count and stop manually. A request or count-in alone proves nothing. Verify the clip, play it, leave the song, reopen it and play it again. Check that the command itself was not recorded. With monitoring off, idle playback should not retain the mic.

## Android · Samson C01U Pro

Use the same phone, adapter, cable, distance, room, beat, gain and headphone route across comparisons. Confirm USB input in **Setup → Audio I/O**. Note the actual output separately. If USB selection cannot be established, record BLOCKED for USB attribution. Android speech recognition may use a different mic from Studio.

### U01 · Control take without speech

Connect the Samson before opening a fresh song. Start with both hardware and software monitoring off where possible. Note any direct monitoring you cannot disable. Under **Setup → Audio I/O → Recording diagnostics**, choose **Start diagnostics**. Record 30 seconds manually with spoken numbers and quiet gaps. Stop, replay and note crackles or missing numbers with offsets. **Before leaving the song**, choose **Stop diagnostics → Copy diagnostic report**. Save privately. Use a separate session for each run.

### U02 · Speech to USB recording

Repeat U01 after P03's cancelled speech, then after P05's confirmed speech. Repeat the handback three times. Check for the correct input, first syllable, gaps, speed changes, clipping and mic release. Repeat with a beat playing through headphones, then once with diagnostics off. Compare the same passage on playback with monitoring off and in a local WAV export. A noisy live monitor with clean playback differs from an artifact at the same offset in the saved take. An exported mix alone cannot establish raw capture corruption.

### U03 · Screen off and route loss

On a separate take, count aloud for a minute, lock the screen for the middle 30 seconds and unlock before stopping. Check continuity and alignment against the beat. On another disposable take, disconnect only the USB mic once after ten seconds, then reconnect. Record any route notice, pause, stop or recovery. Check the pre-disconnect material survives, the route is identifiable and no extra recording starts after an explicit Stop. Verify a fresh USB take works. Do not unplug shared storage or a powered hub.

For a reproducible scratch, compare the same passage in BandLab using the [existing dry and overdub procedure](../usb-audio-reliability.md#physical-samson-ab). Close one app before opening the other. Record unknown settings as unknown. Compare route, negotiated rate, channels, per-stream xruns, lost frames and recovery events. Missing or null counters mean unavailable. Never infer a cause from one counter.

## Artist scenarios · Android and browser Studio

Repeat each case on each available client. Log client and build separately.

### S01 · Instrumental and unknown audio

Use a song containing a drum pattern and an imported instrumental clip on a track named Audio with no vocal role. Type **what now**, then **turn the voice up**. Expect arrangement or mixer guidance without a vocal requirement. The second request should ask for a target or refuse. No fader moves.

### S02 · Duplicates and changed selections

Give two tracks the same name, Bass. Type **mute bass**. Neither should change. Give them distinct names and try **mute Night Sky** on a single track named Night Sky. Verify only that track changes and Undo restores it. Separately, **speak** “turn this track up” and change selection before tapping the preview if the UI allows it. Expect a fresh request or invalidated preview, never an edit on the new selection. If the overlay prevents changing selection, mark that subcase BLOCKED and link A05's automated evidence separately.

### S03 · Partial completion

In a disposable song with no track called Ghost, start at 100 BPM. Type **set it to 92 bpm then mute Ghost**. Check the actual tempo, every mute and the message. If the first step ran, expect 92 BPM plus a visible refusal for the missing target. Undo once should restore 100 BPM. If the parser refused the entire chain, expect no changes and record the partial-execution path as untested. Report silent omissions.

### S04 · Failed open and controller isolation

Outside Studio, ask **open song MissingQuartz then record** using a name absent from the library. Do not confirm an unrelated suggestion. Open another disposable song manually. No recording should start. Repeat with **new song, 92 bpm**. Only the new song should get 92 BPM. Reopen the earlier song to check. Record the recognized operation if the first phrase was never routed to Open Song.

### S05 · Shared project

Only with two authorized adult test accounts in a nonproduction environment, have the second account hold the editing turn. On the read-only client request a fader change and recording. Neither may mutate the song. Return the turn normally. No refused action should replay. Issue a fresh edit and verify it affects only the intended track. Otherwise mark BLOCKED. Never enable teen accounts for this check.

## Windows and web · Capability checks

### W01 · Host absent

On Android and in a normal browser, ask **can I use vst3**, **how do I use vst plugins** and **open VST 3**. Check the website outside a song as well as Studio. Expect the Windows preview limitation, no plug-in launch or executable VST button. Repeat on a host-disabled desktop build if available. An empty plug-in list does not prove the host is absent.

### W02 · Host present and routing

On a verified Windows x64 preview with a working insert host, repeat W01 on both surfaces. Compare answers with the visible controls. Expect **Effects → + VST3** for an audio strip and **Keys → VST3 → Instrument** for instruments. Help must not load anything. Check trusted plug-ins, one slot per strip, four per project, monitoring delay even on bypass and state local to this PC. Flag disagreement between the outer website bridge and Studio.

### W03 · Local restore

Only with a known trusted installed x64 stereo effect, stop recording and export first. Follow the [Windows preview instructions](../../desktop/vst3/README.md#live-mixer-inserts) to add it manually at low volume. Save and reopen on the same PC. Choose **Keep offline**, check dry playback, then reopen and confirm **Load effects**. Check the effect returns after activation and the source clip stays intact. Remove the insert before monitoring. Without a trusted fixture mark BLOCKED. Do not install a plug-in just to complete this test.

## Integration decision

- [ ] Record exact source SHA, build provenance and environment for each client. Link DeepSeek's A05 record and fix SHA separately. Compare candidate changes before carrying results forward. Rerun affected cases on the final candidate.
- [ ] Reconcile A05's parser, Compose, handoff, browser and youth-boundary results with physical rows. Confirm flags remain off. A passing parser test cannot establish successful recording or mic release.
- [ ] For each failure record severity, repeat count, last known good build if available, owner, fix SHA and retest evidence. Separate a recognition mismatch from a correct transcript dispatched incorrectly.
- [ ] **NO-GO** for unsafe mutations, privacy or permission failures, data loss, unresolved recording corruption or missing critical safety evidence. **CONDITIONAL GO** only for documented noncritical gaps with named owner and explicit founder deferral. **GO** requires matching evidence, no unresolved required failures or gaps and founder approval to begin B.
- [ ] Record the decision, reviewer and date. Phase B approval grants no merge, deployment or publication authority.

## Task record

DX-BV3-A06 · Codex · Documentation only · No separate numeric ceiling specified. Branch `codex/barvis-v3-a06-device-checks` from `56a043e5acf09857201bba82f73dc6d65d0cd0cd`. This card and the adjacent results CSV are the only owned files. Use the branch commit for the document revision and the tested binary's source SHA for results. A05 remains independent. All physical results are initially UNTESTED. Next action is to identify a matching Android test build and run P01. No merge or deployment approval.
