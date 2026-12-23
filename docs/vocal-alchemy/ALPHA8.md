# Alpha 8: never lose a take, and the vocalist's loop

Branch `claude/alpha8-core-loop`, on top of alpha.7 (`29a9890`). Not merged, not signed, not released.

## What changed

**Takes**
- Phone mic boost is no longer written into recordings. Takes are what the mic delivered; the boost is `Clip.gain`, remembered per take in `Song.takeGains`. Songs recorded before keep their old, already boosted takes at 0 dB.
- A full disk keeps the part that was written, at its real length.
- Deleted recordings go to the song's `trash/` for 7 days. Undo restores them. "Free the space" also drops the undo steps that needed them.
- Saves of one song are ordered and locked; an older one can't land on a newer one. A torn manifest never replaces the backup. A failed save shows NOT SAVED until one succeeds.
- `RecordingService` (microphone type) runs while a take does. A call or another player stops the take cleanly.
- Take files carry milliseconds and a random part. Before, two takes within a second shared a file.
- Tracks, clips and songs have `uid`s. The integer ids stay for the engine.

**The loop**
- Add beat: file to bar 1 of the backing track. Rec never records onto an imported beat.
- Rec with Loop on records in cycles into one file, cut into stacked clips by `cutTake`.
- Retake, during or after a take. The armed track's old audio is silent while recording over it.
- Clip volume, ±5/±20 ms nudge, timing test and correction in Audio I/O.

**Finishing**
- `levelMaster` sets loudness by measuring the real chain: Light −14, Normal −11, Strong −9 LUFS, true peak at most −1 dBTP, and says when a mix can't get there. New built-ins `paw_gain` and `paw_tplimiter`.
- Exports fail on missing audio or effects, ring out their tails (up to 12 s), and are read back before they get their name. WAV 16/24, M4A 256 kbps, stems.

**Also fixed**
- Closing the app's screen shut the engine down for the life of the process.
- A take started right after a seek could be placed late.
- Starting a take after the loop had wrapped played the wrong part of the song.

## How it was checked

- `tools/host_checks.sh`: all native checks. `session_sanity` runs the real engine on a simulated speaker and microphone and finds every beat click in the takes within 2 frames of the timeline, on each loop pass.
- JVM and Compose tests, with screenshots.
- `RealSessionTest` on an Android 14 emulator: beat, take, retake, loop takes, every export, levelled master, reopen.

## Only a phone can tell

Whether the timing test hears itself through the S23's mic, monitoring latency, a take with the screen off, an incoming call, Bluetooth, USB, long sessions, and how any of it sounds.

## Not done

Pitch correction, buses and sends, automation, portable project bundles, comping within a pass. Effects still add no delay compensation; the mastering limiter delays the whole mix by 1.5 ms, which moves nothing against anything else in an export.

## Merging

Merging into `vocal-alchemy/phase0-native-baseline` triggers the signed alpha.8 build and its private draft. An alpha.7 or older app opens an alpha.8 song but plays mic takes without their boost. `core-loop-checks.yml` is read-only and runs on `claude/**` only.
