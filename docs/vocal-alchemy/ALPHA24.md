# Alpha 24: songs that travel, and a more giving way to be a member

On top of alpha 23 and the website. The website and the server have it since 26 December 2026. It was signed and never
given out: [alpha 25](ALPHA25.md) came the same evening, with all of this in it.

## Project files

A whole song in one `.deivox` file: takes, beats, notes, lyrics, tempo, effects, racks, mastering, and the musician's own
SoundFonts if they are sent along. The format and what is checked: [docs/project-file.md](../project-file.md).

- In the song list: ⋮, "Share as a project file". In the studio: the export menu. Both ask what to take along first.
- In: "New song", "Open a project file", or "Open with Deivox" and "Share" from Files, Quick Share and other apps. One that
  comes from another app is shown first, with its name and length, and only added after a yes.
- No account, no connection. The website makes and opens the same files with the app's own code.
- What is only about one device stays there: microphone, boost, arming, monitoring, click, measured delay.
- The same song opened twice stays one. Another version comes in beside it. Nothing that is there is ever changed.

## Lasting names

Patterns and pads have a `uid` now, like songs, tracks and clips. The engine's own numbers stay the engine's. A copy gets a
new one, the original keeps its own, and another kit on the same pads leaves them the same pads. Songs from before get theirs
the first time they are opened or packed. An older app that saves such a song drops them; the next newer one gives new ones.

A SoundFont that any song plays can't be deleted any more; the app names the songs.

## Mix for me

In the mixer and in the song's menu. It renders every track on its own, listens to it, and works out what the mix needs
(`model/AutoMix.kt`, only arithmetic; `MixDesk.kt` does the listening). Everything it does is an ordinary fader, pan or
effect, stands there as one line with the reason, and has a switch. Nothing is on the song until "Keep it", and then it is
one step to undo.

- **Who is who** (`model/MixParts.kt`). Lead, double, harmony, ad-lib; whole beat, drums, kick, snare, hats, bass, melody,
  sounds. From the track's name, then from the name of the file it came in ("02_HiHat1"), then from its sound. What was
  recorded here and says nothing is a voice; what was brought in and says nothing is one only if the song has no other or it
  sounds like the one there is. A tap changes it, and it is saved with the track (`part`).
- **The parts of a beat against each other.** Every style has a place for each part against the whole mix, starting from
  what finished songs measure: drums -6.5, bass -8.1, the rest -5 LU (Ward and others 2017), a kick -13 with a spread of 4
  between songs (De Man and others 2014). A part within 3 dB of its place is taste and stays. Drums, bass and the first
  melody are moved up or down; everything else only down, unless it is 9 dB under and lost. Several hats share the place of one.
- **The voice over the beat** in dB(A), as it was measured in released songs: rap 3.2, pop 2.7, country 3.9, rock 0.2
  (Gerdes and Siedenburg 2023); the other styles are ours. "In the beat" is 2 less, "Up front" 2 more. Measured only where
  it sings. LUFS alone put a voice over an 808 beat 3 dB too high. The lows are let off for 6 dB at most. Doubles stand 7 under
  the lead, harmonies 8, ad-libs 5. The song stays as loud as it was, unless it would go over -1 dBTP.
- **In words** (`model/MixWish.kt`). "Voice up, softer hats, more space, don't touch the drums". On the device, by rules. What
  was understood is shown with its size, and so is what wasn't, and what has no track of its own to do it on.
- **Songs without a voice** are mixed too, from two tracks on.
- **Effects** only for a voice that has none: its takes are brought to one level, then Clean lead, Warm lead for a take that
  is bright already, Doubles or Ad-libs. Effects that are there stay.
- **Place.** Doubles, harmonies and ad-libs around the lead, melodies and hats that stand in the middle by themselves out of
  it, never the lows. Unless somebody has panned one of them.
- **Room.** Where the beat covers the words between 1 and 4 kHz it gets "Make room": a wide dip in the middle of the beat (its melodies, if it is in parts),
  up to 5 dB, only while somebody sings. It is a new effect in the list as well. It hears the voices as they were recorded,
  in playback and in exports alike, and a stem of the beat has the same dip (`tools/room_sanity.cpp`).
- "Before" plays the song as it was, as loud as the new mix, so that only the mix is judged.

A song with "Make room" in it can be opened by an older build, which plays it without and can't export it.

## Say the sound

In a track's effects: "Say it" beside the presets (`model/SaySound.kt`, `ui/SayPage.kt`). What is typed becomes a rack: a
name, a chain, every part with its knobs.

- **Numbers to the letter.** "Cut 300 Hz by 3 dB, compressor 4:1, a little reverb" is exactly that. "Louder by 2 dB" is the
  track's fader, not an effect.
- **Plain words.** Moods ("dark", "wide", "far away"), effects by their usual names, parts of the sound ("less mud", "more
  air"), how much ("a touch of", "lots of"), and "then" or "into" for the order. Small spelling mistakes are read past.
- **It says what it heard and what it didn't**, line by line, before anything is on the track. Tuning is pointed to Tune.
- **It doesn't know** artists' names, "crackle", "slowed", how steep a filter is ("24 dB"), or two of the same compressor.
- The rack is an ordinary one: change it, save it under "Mine", or open "Change the words" and say it another way.

## Beats without recording

See [BEATS.md](BEATS.md).

## Tuning styles

On the Tune card, under Loose, Natural, Tight and Hard: Wide, Airy, Third up, Fifth down, Shadow, Octaves, Choir, Robot and
Radio (`model/TuneStyle.kt`). One tap sets the speed and brings other singers or a colour along; Voices and Colour are knobs.
The singers follow the song's key and scale, and a style asks the beat for the key when none is set. Its effects sit between
the tuning and the rack, so a rack can be changed without losing the style, and are heard live like the tuning. All styles
are as loud as the plain tuning (`tools/style_sanity.cpp`). An older build plays such a song the same, and shows the
style's effects in the list.

## Shared songs on the server

- A turn goes over once. Passing, answering, finishing and filing are each one conditional change, so requests that cross
  can't pass a turn twice, and a file that was still on its way when the turn went over isn't filed under the next one.
- A block ends a song made together. From then on neither can see or change it or read the other's files; what one sent
  oneself can still be fetched and taken back. The same for someone who said no.
- Marking it done again doesn't start the files' month over.

## Membership and credits

| | Everyone | Members |
| --- | --- | --- |
| Free sends to Hot a week | 1 | 3 |
| Space for what is posted | 1 GB | 5 GB |
| Songs a day | 10 | 20 |
| Credits for checking in | 1 to 5 | double |
| A gold ring with a sound wave drawn from their handle, on the picture wherever it shows | | yes |

- $3.99 a month on the website, or 30 days for 400 credits, or 7 days for 120, up to 60 days ahead.
- New ways to earn: contests 100, 60, 30 (or what the contest says) and 5 for everyone who was judged; battles 5, three a day;
  the week's chart 30, 20, 10; the beat of the day 15, 10, 5; the crew clash 5; an artist on your beat 2.
- Credits can be bought on the website: 200 for $1.99, 550 for $4.99, 1,200 for $9.99. Bought and earned ones are the same.
- A prize has what it was for beside it and can't be paid twice, however often a result is settled.
- When membership ends, what is stored stays; there is only no room for more until it fits again.

Credits can come from money now, so what they buy never touches a result: a day in Hot for credits is a boost, marked, in
at most one place of five, and its plays count for no chart. It isn't sold while Hot has too few songs for a boost to show.

All numbers are in `social/worker/src/rules.js`, and the app shows what the server says.

## A judge session

10 judges for 100 credits, 25 for 225, 50 for 400: that many judges within 72 hours, or credits back for every one that is
missing. Only sizes that can be kept are open: it counts who judged in the last two weeks and could be given this song.
Judges aren't told, and judge as always. Every other song a judge gets may come from a session, so the ten free first
listens of a new song still get their turn. Extra listens for a credit each stay, without a promise.

## Deivox Radio

One line of songs for everyone, on Discover and on a page of its own, shuffled anew each day. Mods and admins pick, and can
say why; featured songs and the best of the week fill the rest. It goes on by itself. Plays from it count for the artist
and for no chart.

## The team

A new role, **mod**, between nobody and admin. A shield on every song, person, beat, playlist, battle, crew, comment and
public chat opens one sheet with what this member of the team can do there: the radio, Featured, Deivox's playlists, beat of
the day; hide or put back, warn, mute for an hour to 30 days; for admins also take down for good, ban, verify, membership,
reset codes; for the owner credits and admins. Everything is written down, and whoever it's about is told what and why.
Who can do what: [social/worker/README.md](../../social/worker/README.md).

## The shop

On the website only, shut until the owner opens it: [SHOP.md](SHOP.md).

## Checked

- The server: 156 tests, and the same on Cloudflare's own engine with crossing requests. Paying is tested against a
  stand-in for Stripe: forged, late, repeated, crossing and out-of-order messages, refunds, disputes, an outage.
- Project files: damaged, cut off, repacked, nested without end, reaching outside their folder, numbers that would hurt the
  engine; out of the app and into the site and back, in Chrome's and Safari's engines.
- Older apps and the site as it is now against the new server.

## Not checked

Nothing has been paid through Stripe itself yet, not even with test money: that needs the owner's keys.
Nothing of this has run on a phone. Sharing over Quick Share itself needs two of them.
