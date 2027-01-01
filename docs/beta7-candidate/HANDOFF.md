# Beta 7 candidate

Branch `claude/beta7-candidate`, from `codex/beta7-candidate` 9d1be8ae (Beta 6 a64e8e70 + `codex/studio-library-phase1` bd7675ca + `codex/youth-family-screens` 5af41a96).
Version 0.1.0-beta.7, Android code 33. No new migration; the next one is 0050. **Nothing here is live, published or uploaded.** That waits for the owner's yes to Beta 7.

Off, and stays off: `AGE_SIGNAL`, `YOUNG_ACCOUNTS`, `KIDS_SHELF`, `FEED_NEEDS_AGE`, family pages, safety desk, `BARVIS_LEADS`, `BARVIS_IDEAS`, rewards. No accounts under 13. No copy with Google's age code (`vaAge`): its build isn't even compiled on this branch, and the packaged app is searched for it.

## What was wrong, and what was done (Dec 31, 2026)
1. **A guardian's posting permission** (1 server test). Codex's new rule refuses a yes to posting for 13 to 15; the test's helper still asked for one. The rule is right and stays. The test checks the refusal, and that a yes standing in the row anyway opens nothing.
   Looking at it: a parent whose own account was on hold couldn't say **no** either. Now a no needs only being that child's parent, as taking the whole yes back did. New test: the no with a hold, with every switch off and on again, and from the owner.
2. **Studio, AutoChop, sample pads "in Safari"**. Chrome's engine failed on the same three and on the lost take, so it isn't Safari. The Studio Library put its name and three filters over the song list, and the tests tapped where the first song used to be. They go through `web/test/songs.js` now: choose Mine, tap the first song, and check that it opened. `project.js` (skipped behind the failure) needed the same.
   `clip-drag.js` and `studio-library-browser.js` waited in the page on a promise, which counts as a yes at once. They really wait now.
3. **Android: a grown-up's app waited for the server** (emulator, `anUploadGoesOnInTheBackground`). The under-18 screens held back every page, post and play until the account had been read, for everybody: right after the start, and always without a line. A song sent to "Post to Deivox" or a tapped notification was dropped without a word. Now only a phone that last knew the account as somebody young waits (`SocialSession.unsure`); the server refuses as before.
4. **The microphone only while it is needed**: Codex's c8841435 as one commit, asked for by the owner. Revert that commit to take it out. The studio for the website and Windows keeps its own way (`releaseIdleMic` is Android's alone). Its own desktop check failed now and then; why is in the commit. The level of an armed track moves only while it is monitored, recorded or calibrated.
5. **Words for every genre**, asked for by the owner. See below.
6. **Radio's station cards** ("By feel" and "By sound"), a drawing the owner approved: a color, a white line symbol and a faint pattern each. `web/public/js/stationArt.js` and `StationArt.kt` hold the same twelve and a plain one; `web/test/station-art.test.js` compares them. Name, count and play button are as they were; the symbol stands at the bottom left, since the button has the right.
   Only the card that plays moves: waves and lines drift, Steady bounces, High energy pulses, Hip hop turns off its middle, Trap's lines cross, Pop pulses and fades. It stops where it is on pause, and never moves where the device asks for reduced motion (Android: animations off).
   Drawn: Calm, Steady, High energy, Hip hop, Melodic, Trap, R&B, Rock, Country, Pop, Jazz. Spiritual is drawn too, but it is a word for writing here and has no card on those two shelves. Every other sound or mood gets the plain record with slanted lines in the colors its name had, until the owner approves more.

7. **Easier to start with** (January 1, the owner's picks from a list of five; the other two, + Add beat and the question before the first take, stay as they are). One commit each, so each can be taken out alone:
   - **The first screen** (`ui/StartHere.kt`): with no song here and none shared, "What do you want to make?" with Sing or rap on a beat (the beats page; signed out, on your own beat), Make a beat, and Start empty. Whoever has a song sees the Library as before. Before young accounts are switched on: on the website its first button does nothing for them (`findBeat` in room.js, as Start a collab), give them their own beat there.
   - **Retake** asks "Record it again?" once a take is finished. While it records or counts in, it starts over at once, as before.
   - **Names** under Song, Beats, Lyrics, Settings, and under Mute, Solo and Hear me.
   - **A knob's value can be typed**: a tap on its number opens it. With or without the unit (`2.5k`, `800`, `-6 dB`, `L20`), kept inside the knob's ends, one step for undo. `model/Typed.kt` reads the words, `ui/TypeValue.kt` is the card, `TypedTest` goes both ways for every unit. Not typed, since they read as names: Time as a note (it can be typed in ms), and Harmony's key, scale and two voices. Faders (volume, the EQ's bands) are no knobs and stay as they are.
   No recording code changed in any of them: a trial with a real microphone on f8fdf15b counts for this one too.

## Words
| Where | Was | Is |
| --- | --- | --- |
| Barvis, an empty song | Start with something to rap on, or with your voice. | Start with a beat, or with your voice. |
| The big +, Find a beat | And rap on it | And record on it |
| Radio, the song that plays | Rap on this beat | Record on this beat |
| Sharing a beat | Kind of rap | Genre |
| A cypher | Everyone raps on the first 8 bars | Everyone records on the first 8 bars |
| A new cypher | Everyone raps over the same bars, ... | Everyone records over the same bars, ... |
| Barvis's help | Rap over a beat you have | Record over a beat you have |
| Fast compressor | For rap, ad-libs, anything that jumps out | For fast vocals, ad-libs, anything that jumps out |

Left as they are, for the owner to say:
- **"Bars"** as the first of the three marks judges give every song ("Bars is the writing"). A singer may not feel meant. The saved name stays `bars` whatever it is called.
- The house rules' heading "Go after the bars, not the person". The rules have a version that people agreed to.
- The titles Rapper of the Year, Rap of the Week and Cypher Spitter; the presets Clean rap and Punchy rap; genre and writing tags; battles ("Put a verse up and let someone step to it").
- Not words: `reviewform.js` takes every style but gospel, R&B, melodic and rock for rapped until the reviewer says otherwise.
- The beginner's guide (a PDF, not in the app; its words are right since January 1) called Deivox "a community for rap" in its description.

## Not tried by anybody
- A real phone, a USB microphone, a call or a screen that goes off during a take, a real iPhone, a real Windows PC.
- Before it goes live: count the live accounts whose `age_band` says under 18. Beta 6 let such an account in with the switches off; this server closes it (`youngOf`).

## Trying it on a phone
The preview app (`com.deivox.preview`) stands beside the real one and talks to the test server (`docs/beta6-staging/HANDOFF.md`), which needs nothing new for this. It is the `preview-apk` of the Android run below.
With a USB microphone, on a song made for it: no microphone sign while a beat plays; a take from the start and one from the middle; unplug and plug in again during a take; a call, and the screen off, during a take. More in `docs/smart-input/ANDROID-MIC-LIFECYCLE-TRIAL.md`.

## Checks

Final code: 37b15487 (later commits on this branch are notes only).

- Server: 53051185164 (551 tests, on 0e43c444; no server file changed since).
- Website (Chromium and WebKit, with the two-account Studio Library test) and Windows: 53075648440, green.
- Android (JVM, Compose, emulator, with a value typed on the emulator): 53075648424, green. The test app is its "preview-apk" file.
- Before the four changes of item 7: f8fdf15b, 53057939462 and 53057939527, green.

## Before it goes live

- The Privacy page (social/worker/src/pages.js) says the microphone is on while a song is open in the studio. With the microphone commit in, Beta 7 opens it only when needed. Change that sentence in the release, once it is settled that the commit stays.
