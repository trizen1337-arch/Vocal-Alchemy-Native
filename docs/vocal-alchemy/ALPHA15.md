# Alpha 15: South Wicked with all its settings, and two ad-lib racks

Branch `claude/alpha15-south-wicked`, on top of `claude/alpha14-waves-and-takes`. Not merged, not signed, not released.

## South Wicked

All five effects of the BandLab preset, in its order, with the numbers on the owner's screenshots:

| Effect | Settings |
| --- | --- |
| Graphic EQ | +4.9, +2.5, +0.2, -0.8, +1.9, +5.3, +6.4 dB from 100 Hz to 6.4 kHz, Level +1.7 dB |
| Opto compressor | Gain 56, Squeeze 8, Compress |
| Reverb | 11% of the mix at half Space, size 18, dark |
| De-esser | 6788 Hz, -29.9 dB |
| Limiter | output stops at -4.3 dB, slow release |

Before, the bands above 1.6 kHz stood at zero, the compressor was a general one, the de-esser stood at -24 dB and the limiter was missing. It is a members-only effect on BandLab and greyed out on the screenshots, but switched on.

## Two ad-lib racks

From two BandLab presets the owner likes for ad-libs:

- **Slapback**: gate at -37.5 dB (1 ms, 250 ms), 8:1 compressor, one echo at 145 ms (cuts at 450 and 10 052 Hz, spread 30%), then low -4.4, mid +9.6 at 1584 Hz, high +4.2 dB.
- **Slow pan**: echo at 309 ms, 45% feedback, cuts at 277 and 1500 Hz, spread 80%, then an auto-pan with spread 180 and depth 89%. Depth sets how far it swings, Space how much echo there is.

## What was built for them

- `paw_opto`: a compressor of the kind with a light and a photocell. 10 ms to take hold, half let go in some 60 ms, the rest over 0.5 to 5 s depending on how long and deep it was held, 3:1 or a limit, soft knee.
- `paw_tremolo`: tremolo and auto-pan. It hangs on the song's own time, which the engine and the export now pass to the effect chain, so a word is on the same side in playback and in the export.
- `paw_delay` has a low cut, a high cut and a spread, which is gone again in mono. `paw_eq8` has a Level.
- The new settings come after the old ones, so a song saved without them loads and sounds as before. A setting such a song doesn't have can be turned.
- A setting that is one thing or the other (Compress or Limit, low-pass or high-pass) is a two-way switch now, not a slider.

## What is a stand-in

BandLab publishes no scale for these, so the numbers are the owner's and what they do is our reading:

- Gain and Squeeze of the opto: a step of Squeeze is half a dB of threshold here, a step of Gain 0.4 dB.
- The fast compressor in Slapback: Input 10 dB drives a threshold no screen shows (-20 dB here), Attack 0.9 and Release 2.8 have no unit (1 ms and 250 ms here).
- Speed 0% of the auto-pan: 0.25 Hz here, once around in four seconds.
- The width of the EQ's bands, the ratio of the de-esser, and what Spread does to an echo.

A test file run through the presets on BandLab and exported would settle all of them.

## Not checked

Nothing here has run on a phone, and no effect has been judged by ear.
