# Alpha 17: mastering, and everything on time

Branch `claude/alpha17-mastering`, on top of `claude/alpha16-effects-library`. Not merged, not signed, not released.

## Mastering

One full page instead of a dialog, laid out like the one the owner uses: a song to sound like, a switch, eight styles, a three-band EQ, an intensity from Light over Normal to Heavy in eleven steps, a player, and Apply. The mixer shows what is on the song ("Tape · 50") with its own switch.

| Style | What it does |
| --- | --- |
| Balanced | A little of everything, for any song |
| Loud | More bass and bite, hardest push |
| Clarity | Less mud, more voice and air |
| Tape | Warm, round, glued together |
| Natural | Hardly touched, one and a half dB softer |
| Wide | Opens the sides, keeps the lows in the middle |
| Cinema | Deep lows, a room around it, softer |
| Punch | Drums forward |

The names and the settings are our own. They are not copies of another app's masters.

How it works: the mix is played into a file once and listened to (loudness, peaks, width, fifteen bands). It goes into the style at a fixed loudness, so a style means the same on a quiet and a loud mix. A new choice is heard at once with a good guess, while the exact level is searched for behind it: first on a half-minute excerpt that has the quiet and the loud places in it, then on the whole song. What is put on the song has been measured on the whole song: within half a dB of its loudness, or the page says that this mix does not get that loud, and never over -1 dB true peak.

| Step | Loudness of Balanced |
| --- | --- |
| Light | -13.5 LUFS |
| Normal | -11 LUFS |
| Heavy | -8.5 LUFS |

"Same volume" plays the master no louder than the mix, so the ear judges the sound and not the level.

"Sound like another song" takes any song from the phone, listens to it once and keeps only the numbers (`references.json`, twelve at most), not the song. It brings balance, width and loudness closer: half the way at Light, all of it at Heavy.

The song's own master effects stay, before the mastering. A master from before this version, or the limiter a vocal session starts with, makes way for the new one. When the mix has changed since, the page says so and works it out again.

New underneath: a maximizer (`paw_maximizer`: a slow stage that turns loud passages down, a clipper at twice the sample rate for what sticks out, a limiter that looks ahead) and a fifteen-band EQ (`paw_eq15`).

## Everything on time

Some effects need a moment before they give the sound back: the clean limiter 1.5 ms, the maximizer 1.5, pitch correction and the voice shifter about 3, the amp 0.1. Until now nobody waited for them. A track with one on it was late against the others, a unit's Mix knob laid a late sound over an early one and hollowed both out, and every export carried the delay with it.

- Every effect says how late it is (`pawLateness`), and a test holds it to that.
- What the song plays on a track, clips and drum hits, waits until the slowest track is there. What is sung, played on keys or tapped on pads right now waits for nobody.
- Mix and bypass: the untouched side waits as long as the effect needs. The multiband, the maximizer and the amp turn the phase, and the untouched side is turned with them; before, a multiband at half Mix had two holes at its splits.
- The metronome and the count-in wait with the song. A take is placed by when the song was heard, that wait included.
- Exports, stems and measurements cut the wait off the front, so a file starts with the song and stems add up again.
- An effect that is switched back on runs unheard for a moment first. It used to come in with a click of what it had kept.
- Pitch correction and the voice shifter go back to being exactly on time whenever the voice pauses.

`tools/timing_sanity.cpp` checks all this, on the real engine with a simulated speaker and microphone, clicks at uneven distances, a recording, a loop and an export.

What stays: while a note is being moved, pitch correction wanders around its 3 ms by up to half a cycle of the voice, a few ms on a deep one. Bypassed it stays 3 ms late, so switching it on and off compares the sound and nothing else; to have it out of the way, take it off the track.

An older song that has one of these effects on it plays with its tracks closer together than before, by those few milliseconds. Takes that were moved by hand to make up for it should be looked at once.

## Not checked

Nothing here has run on a phone, and no master has been judged by ear. The songs of the tests are made up: a beat, a bass and a voice of buzz and noise. How long the search takes on the phone is not known; on the test emulator it is 2 to 7 seconds for a 48 second song.
