# Alpha 12: singing without headphones

Branch `claude/alpha12-speaker`, on top of `claude/alpha11-tune`. Not merged, not signed, not released.

## What happens

- When nothing is plugged in or paired, a take also keeps what the phone played during it: `played/<take>.wav`, 16-bit stereo, about 11 MB a minute, after the master and the click, from the take's first frame (`AudioEngine::setPlayedDir`). If a buffer is lost it is deleted, because out of step it is worse than nothing. Silent ones are deleted too, and the rest go when their take has left the trash.
- After such a take the screen offers "Remove the beat". It is also in the clip's menu. It is an edit like the others (`Render.beatRemoved`): a new file with a recipe. The recording is not touched, and undo or "Back to the recording" brings it back.
- With "Hear yourself" on, the voice would be in what was played, so nothing is kept, and the screen says that it will howl.

## How

`BleedRemover`: the delay from the phases of the whole take; then, for each frequency, the path from the speaker to the microphone over 200 ms, by weighted least squares. Moments in which the voice is loud weigh little, so the gaps between syllables teach it and nobody has to stay silent first. The path may drift over the take. What the prediction leaves is turned down by 12 dB at most, where the voice isn't. If the beat can't be found, nothing is changed and it says so.

The branch `experiment/speaker-bleed-removal` had the same aim and contract, and its rules for keeping the recording and refusing in doubt are kept here. Its calibrated method was run on the same made-up takes with four seconds of beat alone in front. In the gaps the beat went down by 16 to 21 dB with it, and it refused one beat of four. This went down by 26 to 38 dB without calibration.

## Checked, and not

- Made-up voices over made-up beats: bleed 20 to 3 dB under the voice, a distorting speaker, a phone that moves halfway (17 to 20 dB in the gaps, over the whole take). A take with headphones and a take with another beat are refused.
- `tools/session_sanity.cpp`: on the simulated device every click in the take is heard one air delay after it was played.
- On the emulator: what was played is kept beside a real take, and the removal runs in the app.
- Not checked: a real room, a real phone speaker, or a real voice. Real speakers distort more at full volume, and rooms ring longer than 200 ms. Headphones stay the way to the best sound.
- Bluetooth speakers are not covered: Android doesn't say whether a Bluetooth device is a speaker or headphones.
