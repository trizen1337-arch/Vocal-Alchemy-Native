# DX-LISTENER-001: Listener Mode, Radio, DMTC and DMIE

Read this first to go on with the work. Newest state on top. Design: [ARCHITECTURE.md](ARCHITECTURE.md). What the beat
maker, the beat library, Barvis and the writing helper can build on: [CONTRACTS.md](CONTRACTS.md).

Branch `claude/listener-radio-dmtc-dmie`. Nothing here is live: no migration was run on the real database, nothing was
deployed or published, no paid service was added, and accounts for minors stay off.

## Where it starts from

`d47d095` on `claude/deivox-web-dx-consolidation` (Dec 31, 01:34 UTC). It holds everything that was joined before it: the
integration baseline `461097e`, the share page fix, Codex's sign-in work `1276e12`, Beat Maker 2 and Barvis's writing help.
On that exact commit, before any change: 407 of 407 server tests and 68 of 69 website tests here (one is skipped by
design). On GitHub, "Social backend checks", "Browser compatibility" and "Deivox desktop previews" had passed for it.
"Website checks" passed after that. "Core loop checks" built it, passed 872 of 872 tests and 43 of 44 on the emulator. The
one left, a microphone calibration test, pressed another button of the same name. Its owner mended the test in `f034bda`,
which changes no part of the app and is merged here.

## Steps

| Step | State |
| --- | --- |
| A Recover earlier work | done, below |
| B DMTC: words, sources, history, migration 0045 | done, tested |
| C DMIE: likeness, seats, reasons, taste, off and reset | done, tested |
| D Radio: stations, the line for everyone | done, tested |
| E Listener Mode: website, then Android | done, tested, see "Steps of E" |
| E2 Reasons to come back, from the research he sent | done, tested: [RESEARCH.md](RESEARCH.md) |
| F Barvis and the makers of beats | server, contracts and the app's note done; sending the note is open |
| G Checks | done, see "Checks". Not on a real phone |

### Steps of E

| What | Website | Android |
| --- | --- | --- |
| Player: queue, shuffle, repeat, goes on by itself, stations | `player.js` | `PlayQueue.kt`, `SocialSession.kt` |
| Listen, a station, what is on, looking around, liked, played, your listening | `listen.js` | `ListenScreens.kt` |
| The long tag list with search and groups | `listened.js` | `Listened.kt` |
| "What it's like" on a song, with who says so; curators set it right there | `listen.js` | `ListenScreens.kt` |
| Kept after closing | the queue comes back, paused | not yet: Android starts empty after the system closed the app |

## What was found from before

* Deivox Radio since Dec 25 (`dc184aa`, `092dd3f`, `70a81b6`, cover on the button `040d626`), with the team's picks and
  notes, the same line for everybody. Kept, and extended.
* Discovery shelves (`ad5236c`): first listens, emerging artists, spotlights. Kept as they are.
* Permanent featuring, separate from Radio and Hot (`7feea48`, docs/editorial-role-permissions.md). Untouched.
* Battle Radio (`debf374`), playlists, artist playlists. Untouched; the team's playlists are now stations too.
* Two lists of tags (41 sounds, 14 kinds of writing) and Barvis's yardstick for each style. Extended.
* Measured facts about a song's sound, and when it hits. Used for the first time for finding music.

Not found anywhere: a specification of Listener Mode, of "DMTC" or of "DMIE", and the cross-genre statistical research.
Searched: every branch of this repository (text and commit messages), the owner's claude.ai chats that can be searched,
the first half of the chat "Vocal Alchemy BandLab comparison", and the titles and text of files in Google Drive. Chats
in ChatGPT, Codex and DeepSeek can't be reached from here. So nothing here claims to rest on that research: the families
and neighbours of styles are written by hand (taxonomy.js) and can be replaced by numbers when they turn up.

## Checks

**The candidate is `1619015`.** What ran on GitHub, and on which commit:

| What | Commit | Result |
| --- | --- | --- |
| Core loop checks 52916679279: engine, build, preview app, JVM and Compose tests | 1619015 | pass |
| the same, emulator | 1619015 | pass, 44 of 44, 13 of them social |
| Social backend checks 52916679317 | 1619015 | pass, 432 of 432 |
| Website checks 52892510726: tests, studio, pictures, every flow and the listening tour, in Chromium and WebKit | 33be960 | pass. Nothing of the website or the app differs between the two |

On 33be960 one older studio test (`InstrumentTest`) had run out of time and one of the microphone calibration had missed a two
second wait. Neither is about listening, and both passed on 1619015.


**Here, on made-up data.** Server and website tests, all of them, at every checkpoint. Simulation of 200 listeners with 36
songs each over 1600 songs by 400 artists (`test/music-fair.test.js`): 79% of all songs were played at least once, 377 artists
heard, songs hardly anybody knew got 73% of the seats and are 69% of the town, the very played ones 1.5% of the seats and
2.3% of the town, 11% bridges to another style, about 14 ms for a choice. Energy leaps of three steps or more: 4% of
changes, 25% where dice alone decide. The pulse finder on drums made by a program: 150 of 162 right, 9 "don't know", 3
wrong, nothing found in noise 30 of 30 times.

**With 20,000 songs and 2,000 people** in the test database: Listen 247 ms the first time and 96 ms after, a station about 30 ms, a
song's details 3 ms. Every new question to the database goes by an index, except the one that draws the songs to choose
from, once in ten minutes, and the search for songs without a profile, once a day.

**Never done:** a real phone, a real iPhone, real songs through the pulse finder, real listeners, the real database.

## Putting it together with the other branches

Tried with `git merge-tree` on Dec 31, 02:53 UTC, changing nothing there. `claude/deivox-web-dx-consolidation` is in already.
`claude/deivox-web-family-pages` and `claude/family-pages-android` touch the same lines in `settle.js` and `app.js`, and
`claude/deivox-web-dx-staff-roles` in `app.js` and `same.test.js`: keep both sides, they are lists of pages and of things to do. Migrations: this one is 0045. 0043 and 0044 are the family pages'.

## Sixteen real beats

`social/worker/test/made-notes.txt` holds the notes of 16 beats of the new Beat Maker, two of each style, as `BeatNoteTest` wrote
them on GitHub (run of `9ebb5b0`). The server reads all of them. Groove, how much the drums push against the beat: drill
3.3 and 6.8, trap 3 and 3.5, R&B 2.8 and 3.5, boom bap 2 and 2.8, lo-fi 2 and 3, metal 1.8 and 2.8, rock 1.5 and 2, country 0.3.
Of all their sounds only "Vinyl", which is a noise and no instrument, has no word. When the beat maker changes, take the
lines from the log of a commit that says [quick] [model] (they are base64 after `APPFILE`) and put them here.

## The Radio tab and its new look (Dec 31)

The owner, 09:30 UTC: Radio "probably needs its on tab and the radio look needs an overhaul". Branch `claude/deivox-web-dx-radio-tab`,
on top of `claude/deivox-web-dx-listener-choice` and the joined app. No migration and nothing new on the server.

- In the bar for everybody. Artists: Feed, Studio, +, Radio, Discover, Me. Listeners: Feed, Radio, +, Discover, Me. Each side of the
  + has half of the room, so it stays in the middle.
- Deivox Radio and the Listen page are one screen now (`radio.js`, `RadioScreens.kt`; the shelves under it in `listen.js`,
  `ListenScreens.kt`). `/listen` and `/radio` both open it. Discover keeps its Deivox Radio card.
- The dial: tapped while it is quiet, a station is only shown; while the radio plays, it is tuned in to. On the website the arrow
  keys turn it. With a station on that isn't on the dial, like one from a song, it gets a place there.

Checked at `85cca11`: 477 server and 76 website tests here; on GitHub all of the
website's browser tests in Chromium and WebKit (phone, small phone, tablet, desk), and Android compiled, for Google Play too,
with all social screen tests. Not done: the emulator run, which belongs to the joined app, and a real phone.
