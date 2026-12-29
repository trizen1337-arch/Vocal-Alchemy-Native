# DJ-002 Scratch Deck handoff

The recovered implementation is based on `claude/scratch-deck` at `cf7268e3a31ca6dfdd4462c2f5685a6b771d5473`. In Android Studio, open a beat pad's **Sound** panel and choose **Scratch**. Drag the platter in either direction, tap **Spin** for motor playback, and hold **Cut** to mute the deck while it moves. Pads made with AutoChop use the same sample bank, trim, pitch, reverse, gain, and pan as other pads.

The deck plays live through the beat track's processing. It does not write scratch gestures, pad notes, or an audio clip to the project. Opening the deck is blocked during microphone recording or pending capture. A take starting while the deck is open dismisses it on recording state change. Physical testing should establish whether any transient bleeds into the mic at that boundary.

The engine now routes a replacement pad to its own track before rendering it. It keeps input queued during the old pad's fade and accepts input immediately if no fade is needed. Motion events leave spare queue slots for release and close, and stream reset drops stale deck events. The callback reads the existing sample bank and prewarmed interpolation table, with a fixed-size event queue and no new locks, disk reads, or heap allocations. The optimized host stress test used about 2.4% of the simulated audio interval in one run. This measures the isolated deck on Linux, not the full mixer or device CPU use.

## Verification and integration

- Local validation passed for the Android Compose touch and mouse test, optimized scratch DSP suite, ASan/UBSan scratch run with leak detection disabled, 55 native session checks, and website unit suite. Touch and mouse are simulated.
- Core-loop CI run 52523531040 passed its quick job at the recovered commit. The full build and emulator jobs were skipped. The completion branch runs the existing read-only core-loop workflow, including its Android emulator checks.
- Web and Windows use the separate web Studio engine and have no Scratch Deck control on this branch. The web and desktop trees match the earlier AutoChop-to-pads baseline at `77ad6d6`, whose CI run 52515793568 passed Chromium and WebKit, Windows Edge, and the Electron startup smoke test. Those results cover the existing sampler and AutoChop paths.
- Keep the AutoChop and sampler ancestor commits when integrating. There are no server settings, database migrations, or project schema changes for DJ-002. The deck ships with an Android build that contains both the Kotlin UI and native engine from this branch.

## Physical validation before release

- On a low-end 60 Hz Android phone and a 120 Hz device, try slow drags, rapid direction changes, both sample directions, trim edges, pitch extremes, switching pads while spinning, and two-finger Cut. Listen for clicks, dropouts, and latency using headphones and the speaker. Repeat with effects and a busy project, and watch underruns.
- Repeat the platter and Cut tests with a mouse on Android. Include pointer leaving the platter, focus loss, cancellation, app backgrounding, and reconnecting audio. Confirm release and close never leave the deck sounding.
- While the deck is spinning, start a mic take and verify the deck closes, that only expected audio is recorded, and that the deck works again after the take. Confirm save/reopen and export leave the original sampler and project intact.
- Browser and Windows scratch gesture and recording tests require a separate implementation of the deck on those surfaces.
