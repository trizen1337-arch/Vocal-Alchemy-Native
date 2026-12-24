# Alpha 15: the owner's BandLab presets as racks

Branch `claude/alpha15-south-wicked`, on top of `claude/alpha14-waves-and-takes`. Not merged, not signed, not released.

## The racks

Eight racks in their own section of the picker, "From your BandLab presets", with the numbers on the owner's screenshots and in the order of the effects there. They start at full Depth; half Space is where he had the echo and the room.

| Rack | BandLab preset | Effects |
| --- | --- | --- |
| South Wicked | his own mix | EQ +4.9 +2.5 +0.2 -0.8 +1.9 +5.3 +6.4, Level +1.7; opto 56 / 8 / Compress; reverb 11%, tone 18, size 18; de-esser 6788 Hz -29.9 dB; limiter -4.3 dB |
| Clean rap | Clean Rap | de-esser 9324 Hz -7.8 dB; compander -24.9 dB, +3 dB; EQ +6.6 +2.1 +1.3 +4.2 +1.8 +6.0 +6.7, Level -7.6; de-esser 3325 Hz -12 dB; bouncing echo 5%, 1/16, 15%, cut 1757 Hz, spread 58; reverb 20%, tone 80, size 14 |
| Punchy rap | Punchy Rap | compressor 5.7:1, 18 ms, 751 ms, +6 dB; gate -40.6 dB, 30 ms, 490 ms |
| Slapback | Beatle Slapback | gate -37.5 dB, 1 ms, 250 ms; compressor 8:1; echo 145 ms, 1%, cuts 450 and 10 052 Hz, dry 50, wet 25, spread 30; EQ -4.4, +9.6 at 1584 Hz, +4.2 |
| Slow pan | Slow Pan | echo 309 ms, 45%, cuts 277 and 1500 Hz, dry 70, wet 20, spread 80; tremolo, spread 180, depth 89% |
| Echo doubler | Echo Doubler | EQ -4, 0 at 2000 Hz, +1; compressor 8:1, +1.1 dB; echo 30%, 60 ms, 12%, cut 16 000 Hz; reverb 20%, size 8.8 of 10, damping 7500 Hz |
| Cosmic vocals | Cosmic Vocals | gate -30 dB, 5 ms, 200 ms; doubler depth 25%, spread 100%; chorus; echo 40%, 1/8, 15%, cut 14 000 Hz; phaser, low resonance; reverb 50%, tone 90, size 25 |
| Fuzz | Fuzz Starpower | gate -44 dB, 20 ms, 200 ms; opto 66 / 56 / Limit; EQ +1 -2 -1 +2 +7 +5 +5; distortion, tone 3261 Hz; chorus; echo 1/4, 24%, cuts 324 and 2258 Hz, dry 50, wet 6, spread 70 |

South Wicked was a stand-in until now: the bands above 1.6 kHz stood at zero, the compressor was a general one, the de-esser stood at -24 dB and the limiter was missing. That limiter is a members-only effect and greyed out on the screenshots, but switched on.

## What was built for them

- `paw_opto`: a compressor of the kind with a light and a photocell. 10 ms to take hold, half let go in some 60 ms, the rest over 0.5 to 5 s depending on how long and deep it was held, 3:1 or a limit, soft knee.
- `paw_tremolo` (tremolo and auto-pan) and `paw_phaser` hang on the song's own time, which the engine and the export now pass to the effect chain: a word is on the same side, or at the same place of the sweep, in playback and in the export.
- `paw_doubler`: two copies of the voice, 17 and 26 ms late, that stray by up to 12 cents.
- `paw_drive`: distortion with a tone control. False tones stay 77 dB under a loud 5 kHz at Drive 1.8 and 28 dB under it at 6.
- `paw_delay` has a low cut, a high cut, a spread, which is gone again in mono, and Bounce, which sends the repeats left and right in turn. `paw_eq8` has a Level.
- **Echo times in notes** (`model/InTime.kt`): Time can be counted in ms or in notes from 1/32 to 1/2. An echo in notes follows the tempo. The ms are kept as the effect's setting, so an older version of the app plays the song as it is.
- The new settings come after the old ones, so a song saved without them loads and sounds as before. A setting such a song doesn't have can be turned.
- A setting that is one thing or the other (Compress or Limit) is a two-way switch now, not a slider.

## What is a reading of his settings

BandLab publishes no scale for these, so the numbers are the owner's and what they do is ours:

- Opto: a step of Squeeze is half a dB of threshold, a step of Gain 0.4 dB.
- The fast compressor in Slapback and Echo doubler: Input drives a threshold no screen shows (-20 dB here at 10 dB), Attack and Release have no unit (1 ms and 250 ms here). Since alpha 16 it is the library's own fast compressor, with Input and Output as on his screens.
- Punchy rap's Threshold 3.9 has no unit (-20 dB here). Clean rap's compander has no ratio on its screen (3:1 here); its Expand stands at -86.5 dB, under anything a phone hears, and is left out.
- Fuzz: Drive 1.8 has no unit (3.5 here, so that it is a fuzz).
- Speed 0% of the auto-pan is 0.25 Hz here, once around in four seconds, and so is Speed 2.5 of the phaser. The two choruses are the app's own at a matching strength.
- "1/4 beat" is read as a quarter note.
- The width of the EQ's bands, the ratio of the de-esser, and what Spread does to an echo.

A test file run through the presets on BandLab and exported would settle all of them.

## Not checked

Nothing here has run on a phone, and no effect has been judged by ear.
