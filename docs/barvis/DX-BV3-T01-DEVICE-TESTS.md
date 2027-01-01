# DX-BV3-T01 Device Tests

These checks need real hardware: Android with a microphone and audio routing, a browser with Web Audio/Studio, and a Windows browser/host. Do not mark them complete from JVM tests alone.

## Android phone

- [ ] Start with the picture lessons off (`lessons.json` `"on": false`) and an adult account. Ask BARVIS "show lessons": only the first-recording guide is offered, and lesson entries are not advertised.
- [ ] Ask "open lesson 2" while lessons are off: the unavailable fallback appears and no lesson opens.
- [ ] Turn the existing lesson switch on (only if approved for the test device) and ask "open lesson 2" from the app, from a song, and from social BARVIS. The correct picture lesson opens; Back returns to the prior screen.
- [ ] Ask BARVIS "start the first recording guide" or "walk me through my first recording". The guide opens from the app and from social BARVIS.
- [ ] Open the guide with no song. Use "New vocal song"; confirm a project opens with a voice track and the guide advances without recording.
- [ ] Open the guide with an existing song that has no voice track. Use "Add voice track"; confirm the existing track data is untouched.
- [ ] On the microphone step, deny permission first: confirm the guide does not record and explains that permission is needed. Then allow permission and choose the phone mic plus a wired/USB input if available.
- [ ] On the monitoring step, turn monitoring on and off. Confirm the user explicitly requests it; the guide does not auto-arm monitoring or recording.
- [ ] Use "Skip" on monitoring. Confirm the guide advances to Start and no recording starts.
- [ ] Press Start recording, wait for the count-in, and confirm recording starts only after the user action. Stop with the user action. Confirm no take is published or overwritten.
- [ ] Press Play and confirm only the new take plays; confirm the existing song audio is preserved. Confirm Finish completes the guide and autosave has the take after reopening the song.
- [ ] Minimize the guide during monitoring/recording; confirm the resume/exit pill appears. Resume and confirm the current step is retained.
- [ ] Exit the guide mid-step and confirm it closes without recording, deleting or publishing. Reopen it and confirm a fresh guide starts safely.
- [ ] Put the app in the background, lock/unlock, and rotate while the guide is open. Confirm the overlay does not trap navigation and audio state remains consistent.
- [ ] Ask generic lines such as "walk me through it", "how do I tune my voice?" and "open the feed" and confirm existing BARVIS behavior is unchanged.
- [ ] Open the ambassador chat shortcut "Tutorial" and confirm it still reaches a valid RecordSong/how-to destination; separately confirm BARVIS tutorial/guide commands reach the new destinations.
- [ ] With a young account, confirm lessons remain hidden/unavailable and the guide does not expose restricted social actions.

## Browser / mobile web

- [ ] Load the built web app and ask "open lesson 2" with lessons off: no lesson opens and the unavailable fallback is shown.
- [ ] With lessons on, ask "open lesson 2": `/lessons/2` opens. Use Back/browser navigation to return.
- [ ] Ask "start the first recording guide" from outside Studio: the app switches to Studio and the guide overlay appears.
- [ ] In the guide on web, create a vocal song, add a voice track, and allow the browser microphone prompt. Confirm the guide does not auto-record.
- [ ] Explicitly enable monitoring, start recording, stop, play the take, and finish. Confirm the browser writes the take and the guide can be minimized, resumed and exited.
- [ ] Repeat the guide with permission denied and confirm it fails safely with no recording.
- [ ] Confirm old BARVIS lines and the static parity check (`web/test/barvis.test.js`) still pass; if the full web bundle is built, run its compiled-ear parity test too.

## Windows host / desktop web

- [ ] Repeat the browser tutorial/guide checks on Windows with the Windows audio input selected.
- [ ] Confirm the tutorial registry reports Windows support and that unavailable/disabled lessons fall back safely.
- [ ] Confirm microphone permission, monitoring, record/stop/play and finish work without leaving the guide stuck or auto-starting audio.
- [ ] Confirm text and keyboard navigation reach every guide control and the minimized pill, and that WASAPI/Bluetooth input changes during the guide do not lose the current step.
