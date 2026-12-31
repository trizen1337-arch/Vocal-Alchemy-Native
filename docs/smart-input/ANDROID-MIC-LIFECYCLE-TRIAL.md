# Android microphone lifecycle trial (not release verified)

Base: 2f6ec368aeb6aba0664c4d7913a4fb343cfa935e; original patch 34661e5; failed trial a663d60. No production or integration changes. The patch is rebased by three-way file merge; existing song monitoring flags are preserved rather than cleared on Studio entry. Idle playback without monitoring does not open input; armed-only meters require explicit input demand (monitoring, calibration or recording). A denied/failed input suppresses repeat automated requests; explicit monitor/record/calibration action or chosen input change retries. Background idle releases input, not an owned take.

## Physical acceptance (Samson C01U Pro on Android)
Use a disposable project in the preview APK, not your release app. Record device, Android version, input/output route, sample rate and acoustic route; don't share credentials or personal audio.
- On cold open, play a backing track with monitor off; verify no mic privacy indicator until demand, no playback gap. Allow/deny/retry permission.
- Enable monitoring on an armed audio track, check the correct input and volume; disable it and confirm playback continues. Reopen a song with monitoring on; compare behavior, avoid USB direct-monitor doubling and feedback.
- Connect Samson via adapter, choose it, record a click/backing and vocal at beginning and at a nonzero playhead; compare placement against Beta 5 and check exported WAV alignment, scratching, gaps and drift after five minutes.
- Punch in/out repeatedly; stop while mic is opening; ensure one take, no empty/missing/duplicate clips. Test multi-armed record and lyric phrase record.
- While recording, unplug USB and reattach; verify partial take is recoverable, no silent substitute; retry on intended route. Switch input/output between takes and during playback.
- Background/screen off during recording, return, check full or documented interrupted take; background idle releases mic. Check notifications/call interruptions and mic permission revocation.
- Run quiet/performance calibration and latency measurement, cancel/timeout and re-open; verify route changes invalidate results.
- Compare regular phone mic, Samson, wired headphones, and Bluetooth if available. Any timing regression, dropouts, unwanted monitor audio or crashes blocks release.

Native host regression now checks idle output-only playback, input negotiation failure, attachment/detachment while rolling, active take protection, and take duration/start position. CI on this branch is explicitly allowed to run core checks only (no release). Physical device verification remains open.
