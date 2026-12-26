# BandLab's membership tools, built our way

Written 26 December 2026, from BandLab's own membership list and what the
studio has today. Order: what helps a vocalist most, first.

One rule for all of it: **whatever runs on the phone stays free.** The
membership page promises "recording, your own beats, every effect, exports and
saving are free", it costs us nothing per use, and BandLab sells most of it.
Only what costs us money each time (a server that splits songs, say) may take
credits.

## What we already have

| BandLab | Deivox |
| --- | --- |
| Mastering presets, intensity, EQ | Eight styles, intensity, three-band EQ, and matching a song you like |
| Premium effects | 48 effects, all free |
| AutoMix | Mix for me, see below |
| Takes | Loop takes, all kept |
| Verified, statistics | Both |
| Pitch correction | Live, in key, with speed and amount |
| Noise removal | Clean noise, and speaker bleed removal |

## What we build, in this order

1. **Mix for me** (their AutoMix). *Built, see [ALPHA24.md](ALPHA24.md).* Theirs, going by their help page and blog in
   December 2026: volume and panning of two or more tracks, eight genres, a prompt of up to 500 characters, in Pro and Max.
   Ours: the same for every part of a beat, eleven styles, and words, plus effects for a bare voice, takes brought to one
   level, room in the beat while somebody sings, a guard against clipping, and Before at the same loudness. Every change
   is a line with its reason and a switch. Works offline and is free. Theirs may understand freer wording: ours goes by
   rules and says what it didn't get. How theirs sounds next to ours has not been compared yet.
2. **Tuning styles** (their 18 AutoPitch effects). *Built, see [ALPHA24.md](ALPHA24.md).* One tap sets speed, amount,
   harmony, voice shift and a little colour: natural, tight, hard, fifth below,
   octave stack, choir, robot and more. Better: every style opens into its
   knobs, and is heard live while singing.
3. **Best of your takes** (their comp recording). Takes under each other; swipe
   over the line you like in each, and joins are crossfaded by themselves.
   Better: it can suggest the best take of each line by timing and pitch.
   Changes the project format, so it follows the rules for `.deivox` files.
4. **Clean my voice** (their Voice Cleaner). Noise, room and level in one tap.
   DeepFilterNet3 is small (about 8.5 MB) and MIT/Apache-2.0, which fits our
   GPL. It is made for speech: rap and singing have to be tested before it is
   promised, with our own noise tool as the fallback.
5. **Hum it** (their audio to MIDI). Hum a bass line or beatbox a pattern, and
   it becomes notes or pads. We have the pitch detector and the pads already.
6. **Voice characters** (their Voice Changer). *On hold.* Only with something
   open source we can make better than theirs, not with effects that sound less
   real. None named after a real artist.
7. **Say the sound** (their preset generator). *Built, 26 December 2026.* Words
   and exact numbers become a rack you can change, name and save. By rules, on
   the phone, offline and free. What it knows and doesn't: [ALPHA24.md](ALPHA24.md).
8. **Splitter**. Demucs is MIT but its smallest good model is about 316 MB, and
   a phone needs minutes for a song. First as an optional download, tested on a
   mid-range phone; on a server only if credits pay for it.

## On the social side

*On hold (26 December 2026):* free beats of the week with stems, an opportunities
board, a count of visitors to a page, and distribution, which needs a partner and
contracts. Several profile photos will not be built: too much to store.

## What only we can do

The studio and the judges are in one app. Judges score bars, delivery and
impression, and write what they heard. From that feedback one tap can open the
song in the studio, with "Mix for me" at hand, and the next version goes back in
front of judges.
