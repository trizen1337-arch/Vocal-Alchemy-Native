# DX-BV3-T01 BARVIS Tutorial Integration

Branch: `deepseek/barvis-tutorial-integration` (isolated worktree; do not merge into `release/beta8` without separate release approval).

## What existed before this change

- Android picture lessons live in `app/src/main/assets/lessons/lessons.json`. The file has `"on": false` and 20 lessons in four groups: Start here (1-10), Effects (11-14), The beat maker (15-18), Finish it (19-20).
- The picture-lesson switch is default off and is also hidden from under-18 accounts. `Lessons.shown(...)` controls the entry points; there was no shared tutorial registry.
- BARVIS had `HowTo.RecordSong` and the generic `how` answer, but no stable tutorial IDs, no natural-language tutorial selection and no interactive first-recording guide.
- The BARVIS ambassador chat had a `Tutorial` shortcut that called `askBarvis(how = HowTo.RecordSong)`. It remains a valid RecordSong shortcut and now sits beside the tutorial-capable BARVIS.
- Android had lesson routes (`MainActivity.Nav.Lessons` and `SocialSession.Route.Lessons`) and web had `/lessons` and `/lessons/:id`. Neither accepted a tutorial/guide entry ID, and there was no web first-recording guide.

## What was added

### Shared registry and BARVIS selection

`app/src/main/kotlin/org/paw/app/barvis/Tutorials.kt`:

- Stable tutorial IDs: `first_recording`, and `lesson_1` through `lesson_20`.
- Each entry has a title, description, aliases, platform support (Android, Web, Windows), destination, prerequisites, steps, capabilities, permissions where relevant, and a gate flag.
- The 20 picture lessons stay behind the existing default-off lesson switch and are not advertised while `lessonsOpen` is false. `first_recording` is not gated by that switch.
- Explicit tutorial wording and numbered lessons are resolved before the normal BARVIS ear. Ordinary talk such as `walk me through it`, `how do I tune my voice?` and `open the feed` is left to the existing BARVIS/HowTo behavior.
- Unavailable lessons return a safe fallback and only offer currently available choices.

`app/src/main/kotlin/org/paw/app/barvis/Talk.kt`:

- `Choice` and `Reply` can carry optional `tutorial` and `guide` IDs.
- `Barvis.reply` and `Barvis.spoken` accept `lessonsOpen`, defaulting to true for existing callers, and check the tutorial pre-parser before normal matching unless a take is running.

### Interactive first-recording guide

`app/src/main/kotlin/org/paw/app/barvis/TutorialGuide.kt` and `app/src/main/kotlin/org/paw/app/ui/TutorialGuide.kt`:

- Steps: project -> voice track -> microphone permission/input -> monitoring -> explicit Start recording -> explicit Stop -> playback -> finish/autosave. Optional lessons can be opened from the guide.
- Guide state is observation-driven. It never starts monitoring, recording, playback, saving, publishing, deleting or overwriting audio by itself. The user presses every recording/playback button.
- Supports minimize, resume, cancel/exit and finish. Back minimizes the guide instead of silently discarding it. Minimized state is shown by a resume/exit pill.
- The microphone permission step uses the existing Android permission launcher. Monitoring and recording use the existing SongController/Engine paths.

### Android integration

- `MainActivity.kt`: global first-recording guide overlay/pill, tutorial resolution for the app BARVIS, lesson routing with an optional first lesson ID, and guide callbacks through the existing Studio session/recording APIs.
- `SocialSession.kt`, `SocialShell.kt`, `BarvisSocial.kt`, `AccountScreens.kt`: social BARVIS tutorial/guide callbacks, lesson route IDs and compatibility with the existing Lessons route.
- `BarvisCard.kt`, `SongScreen.kt`: tutorial/guide callbacks and `lessonsOpen` propagation into BARVIS.

### Web integration

- `web/studio/ear/src/Exports.kt`: exports tutorial/guide fields and `lessonsOpen` to the browser BARVIS.
- `web/public/js/barvis.js`: waits for lesson availability, passes the gate to BARVIS, opens lessons or the Studio first-recording guide from tutorial/guide replies and buttons, and leaves unavailable lessons unavailable.
- `web/studio/src/app/WebStudio.kt`: renders the shared first-recording overlay/pill and handles tutorial/guide callbacks with the existing browser Studio controller.
- `web/public/js/studio/room.js`, `web/public/js/studio/studio.js`: added the single-lesson route door and `openGuide` for BARVIS/Studio callers.

## Tests and checks run

- Android focused JVM tests passed:
  `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew testDebugUnitTest --tests 'org.paw.app.barvis.TutorialsTest' --tests 'org.paw.app.barvis.BarvisTest' --tests 'org.paw.app.barvis.TalkTest' --tests 'org.paw.app.barvis.HowToTest' -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 --console=plain`
- Android main Kotlin compilation passed:
  `ANDROID_HOME=/data/data/com.termux/files/home/android-sdk ./gradlew compileDebugKotlin --console=plain`
- Web Studio Kotlin/JS compilation passed:
  `cd web/studio && node sync.mjs && ../../gradlew -p . compileProductionExecutableKotlinJs --console=plain`
- JavaScript syntax checks passed for `web/public/js/barvis.js`, `web/public/js/studio/room.js` and `web/public/js/studio/studio.js`.
- `web/test/barvis.test.js` passed its static checks; its compiled-ear parity test was skipped because the full web bundle/ear was not built in this environment.
- `git diff --check` passed (no whitespace errors).

## Known gaps and physical-device work

- No Android hardware/emulator, real microphone, headset/Bluetooth routing, or Windows host was available here.
- Android full resource/build packaging was not run. `compileDebugKotlin` and focused JVM tests passed with the Termux aarch64 AAPT2 override.
- Web full bundle/browser interaction was not run; only web Studio Kotlin/JS compilation and JS syntax/static tests were checked.
- Full guide interaction, permission prompts, microphone/input selection, monitoring, recording, take playback, autosave and minimize/resume/exit must be checked on physical devices using `DX-BV3-T01-DEVICE-TESTS.md`.
- The existing ambassador `Tutorial` shortcut continues to use `HowTo.RecordSong`; that remains a valid destination. New BARVIS tutorial/guide commands are available through the shared BARVIS path, and this compatibility should be rechecked on device.
