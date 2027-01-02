# Beta 8 founder test build: handoff

**Founder feedback, January 2, 2027 (reported by founder):** the founder exercised the parental-consent flow on the isolated teen environment; an email arrived and parent agreement to terms was required. This is evidence for those steps only, not a pass of the full Y-01 test or approval to enroll minors in production. General website testing was favorable; the BARVIS welcome Tutorial action opened the assistant rather than Lessons and its DAW button looked disconnected from the workspace tabs. The correction makes Tutorial open Lessons and gives BARVIS the same icon/label tab treatment, with no behavior change to its assistant. Keep Pulse/Radio styling unchanged pending review with actual art and keep Google sign-in and teen enrollment off until their own checks and approval. The founder supplied adult cover art for isolated visual checks only; do not publish it or use it in youth fixtures.

**Candidate:** branch `integration/beta8-founder-testing`, commit `e9d0fcbcfd43258d5a830a380920de2d79d73d92`. That is build 1, and the files, the test server and the checks below are of it. **Build 2** (`821a929`: Pulse, titles, Studio Library) is joined on this branch and not finished. What is left: [CODEX-FINISH.md](CODEX-FINISH.md).


**Second build visual pass:** founder approved the five design mockups. This candidate implements the shared library layout, fixed lesson location, outlined studio controls, and quiet BARVIS chat actions. Pulse already draws the waveform around the play disc on both platforms; only the thin seek line remains beneath it. The emulator assertion now opens the reaction picker, checks its accessible GOAT button, closes it, and continues the original town walk. These source changes are awaiting the full candidate checks, artifact hashes and founder deployment; the original build 1 links below are still the last deployed/verified ones. Real-device checks remain UNTESTED (including U-06 through U-09).

**Latest prior checks:** [53222672442](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53222672442) completed its Chromium and WebKit tests, pictures and tours successfully. [53221031023](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53221031023) completed Android build/app tests and upgrade successfully; emulator failed at the old GOAT text assertion. No new build has been deployed yet. The first visual candidate (b555fd73) failed Android and web Kotlin compilation because the header measured its width inside a nested layout scope. The correction captures the width at the outer constraint scope; no tests are disabled. The replacement candidate reruns the same complete checks.

Nothing of it is live. No production deploy, migration, switch, Google setup, Play upload, release merge or public post was made. Only the separate test server is up, on the owner's yes (below).

## Get it and install it

GitHub asks you to be signed in for these. Each comes as a zip.

| | File | SHA-256 |
| --- | --- | --- |
| Android | [Deivox-Test-Android](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53211952148/artifacts/18431482420), `Deivox-Test-Android.apk` inside | `5b372c7019b817b2174814549ef7497272ce30dc789940c7cb0ac8a53e73cf4b` |
| Windows | [Deivox-Test-Windows-x64](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53211952127/artifacts/18430986715), one `.exe` inside | `b2bbb6b91861b644a34f1c3aae9ee3c13127989ecb8b21d82c6b8e4733a817e5` |
| Website | branch `claude/deivox-founder-site`, commit `651e8528` | [the test website](https://deivox-founder.risingsunresell.workers.dev) |

**On the Galaxy**
1. Open the Android link in the browser where you are signed in to GitHub, and let it download.
2. Open the zip in My Files, take out the APK and tap it. Allow this one source if Android asks.
3. It is called **Deivox Test** and has the same icon as Deivox.

It **does not replace** the Deivox you have. Android sees another app (`com.deivox.founder`) with a songs folder of its own (`Documents/DeivoxTest`). Your songs and your sign-in in the real Deivox stay as they are, and they don't show up in the test app. To try an old song, save it as a project file in the real one and open that in the test one. Removing the test app removes only its own sign-in; its songs stay in that folder.

**On the PC**
1. Download and unzip, then start the `.exe`. Nothing is installed.
2. It isn't signed, so Windows may warn: More info, then Run anyway.
3. It is called **Deivox Test** and keeps its own songs and sign-in. Feed needs a test account (below).

Without an account you can do the studio, microphones, Barvis, lessons, beats, VST3, MIDI and accessibility tests. The list: [FOUNDER-ACCEPTANCE.md](FOUNDER-ACCEPTANCE.md), 90 tests, **all UNTESTED on a real device**. Results: [FOUNDER-RESULTS.csv](FOUNDER-RESULTS.csv).

## What is in it

| | From | State in this build |
| --- | --- | --- |
| Joining, email joining, recovery, account continuity | `claude/beta8-join` 12cd3cdc (holds `release/beta8` 0fb200f5 and DeepSeek's `beta8-integration-candidate` 2cd31063) | on; email shows only with a mail sender |
| deivox.win, copying songs over, clearer blind battles | the same | in the code; nothing here uses the real address |
| Barvis V3, parts A and B | `codex/barvis-v3-b` 3f491b5c | on |
| BARVIS in the community | `codex/barvis-v3-community` c513398f | on, test server only |
| Tutorial registry, asking for a lesson in your own words, first recording guide | `deepseek/barvis-tutorial-integration` 8913041a | on |
| The twenty picture lessons | `claude/deivox-web-lessons` 7877d84a. DeepSeek's branch holds the same five commits, so there is one lesson system and not two | on in the three test copies, off in the source |
| Studio Library, microphone only when needed, human percussion and beatbox, scratch deck, Radio, typed values | already in Beta 8 | on |
| **Deivox Pulse**, the new look of the feed: song card, ring from the song's own wave, hold to react, touch, slimmer tabs, one set of colors | `claude/deivox-web-pulse` 2554868 | on, second build |
| **Titles** people earn, wear, take off and are congratulated on; weekly and yearly ones given by an admin | `claude/deivox-web-titles` d7b4648 | on here by the switch `TITLES`, off anywhere else |
| **Studio Library**: search, sorting, favorites, copies, Recently deleted, inviting from a song | `codex/beta9-studio-library` 529e89ae | on, second build |
| 13 to 17 with a parent's yes | `claude/teens-and-join` 101249d4 | **off** |
| Page for people from BandLab | `claude/from-bandlab-page` 020a3668 | **off** |

**Settled while joining**
- The ambassador's migration was 0050, a number that was taken. It is `0052_barvis_ambassador.sql` now, word for word the same. 0050 and 0051 are untouched. Titles are `0053_titles.sql`. The next one is 0054.
- Where the teen branch and Beta 8 had different joining screens, Beta 8's simpler ones stay. The teen parts behind them came in whole.
- Parents' mail and joining codes share one sender. The daily limit of 50 counts joining codes only. **Before parents' mail is ever on for people, give it a limit for everybody together as well.**

**About the three that came last**
- Pulse changes looks only. What is played, liked and thrown is as before. Not restyled yet: Studio, the big Radio player, profiles beyond the new colors.
- Titles are counted on the server. Founder goes to everybody while the beta runs. Judging is only counted once a day and shows no progress, so nothing tells who judged or when. By hand, by an admin and never a mod: the weekly and yearly awards, Award Nominee, Beta Champ, Beta Finalist, Ambassador.
- **Night Shift can't be earned yet:** the server doesn't know anybody's time zone. It isn't mentioned in the app. Also not built: a screen where Barvis and judges recommend the weekly picks.
- The Studio Library moves and erases song folders. A removed song stays on the device in Recently deleted until it is erased there. **Restore removed projects before going back to an older version:** an older one can't show them. Not part of it: folders, cloud backup, a larger redesign.

**Left out**
- `codex/barvis-studio-check`: a first slice that its own notes call experimental, never tried on a phone and never built for the website.
- `codex/backup-recovery-rehearsal`: a script and a document, nothing in the app.
- DeepSeek's `beta8-founder-prep`, `INTEGRATION-HANDOFF.md`, `INTEGRATION-CANDIDATE.md`: not on GitHub. If they hold more than this page, push that branch.
- What `claude/teens-and-join` got after 101249d4 (from 22:32 UTC on January 1: a new look for under 18, lessons for teens, reporting by one tap). It is new work that came while this build was frozen, and it is off for people in any case. Its own test server has it.
- Google sign-in: on hold as asked. Its code is in, its settings are not, its button doesn't show. It is no reason to hold Beta 8 back.

## The two failures that were open

**Beat Maker, "Java heap space" (run 53182271952).** It is the test setup, not the app.
- The tests run about a thousand screens in one process with 1 GB. Robolectric, which stands in for Android there, reads a file of the app whole into memory each time it is opened, and the starter sounds are 57 MB. The app copies that file a little at a time (`SoundStore.assetFile`).
- Measured at 1 GB with the beat page in it (run 53207830151): memory in use fell back to between 81 and 200 MB all the way through, while single moments reached 1,002 of 1,024 MB. Something that is never let go of would climb instead.
- The process has 2 GB now, a part of the tests still runs at 1 GB, and `tools/heap_report.py` prints the numbers in every run. No test was changed for it. On a real phone: test D-02.

**Community Android (run 53186087327).** No test failed. A guard against hanging tests ended the run after 840 seconds, and a healthy run takes about 820. The thread it stopped was in the middle of drawing. The guard waits 1,500 seconds now.

Also fixed, in tests only: the youth walk in the browser still looked for "Another way to join", which is called "Back" in Beta 8. Joining's walk answers the question about 18 on a new phone (`claude/beta8-join` 12cd3cdc). And it lets the studio finish loading before it leaves the page: WebKit, Safari's engine, called the downloads it cut off errors of the page (5 or 6 of 6 rounds in run 53207904299, with the lessons and without). What the walks check is unchanged.

## Checks on this commit

| Check | Run | Result |
| --- | --- | --- |
| Website: tests, both browsers, studio tours, every screen | [53211952127](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53211952127) | passed |
| Windows package, started and checked | the same run | passed |
| Youth screens and server tests | [53211952159](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53211952159) | passed |
| Server tests, all 583 | on the machine that joined it | passed |
| Android: a recording session on an emulator, moving from the old version | [53211952148](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53211952148) | passed |
| Android: 992 app tests | the same run | **991 passed, 1 ran out of time** |

The one is `InstrumentTest.theFolderKeepsWhatPlaysAndAFewForUndo`: it waits up to 20 seconds of real time for a changed melody to be rendered, five of nine rounds in. The same test passed on this branch four commits earlier (run 53207830151). It looks like a busy machine and not like the app, but that is an inference: the next full run has to confirm it. Nothing was loosened to get around it.

A server test about suggested people failed once for the release thread and passed unchanged. It passed every time here. If it fails, run it again before looking further.

Rehearsed on one machine in Cloudflare's own runtime with `tools/rehearsal/rehearse.mjs`, from Beta 7's server (37ab1893) to this one: migrations first, then the server, then back, then forward again. Everybody stayed signed in and everything was still there. An empty database takes 0001 to 0053. The rehearsal ran again with 0053 in it: all good.

## Switches

"Live" is what the live app has today, and nothing here changes it. They are set on the server unless it says otherwise.

| Switch | Live | Founder test | What it does |
| --- | --- | --- | --- |
| `BARVIS_AMBASSADOR` | not there | `1` | BARVIS's official page |
| `TITLES` | not there | `1` | titles: earning, wearing, congratulations, giving them. `TITLES_FOUNDER_UNTIL` (a date) ends Founder; not set: everybody gets it |
| `BARVIS_WELCOME`, `BARVIS_FIRST_COMMENT`, `BARVIS_POSTS` | not there | `1` | welcome message, comment under a first public song, owner's News as BARVIS |
| Lessons (`"on"` in `lessons.json`) | off | on | in the Android test copy by its build; in the website and Windows copies by `web/founder-lessons.mjs` |
| `OPEN_SIGNUPS` | on | off | joining needs an invite, because the test address is public |
| `PAYMENTS_ENABLED` | on | off | the shop |
| `MAIL`, `MAIL_FROM`, `CODE_MAILS_A_DAY` | not set | not set | joining by email |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` | not complete | not set, don't add | Google sign-in |
| `AGE_SIGNAL`, `YOUNG_ACCOUNTS`, `YOUNG_PLACES`, `KIDS_SHELF`, `FEED_NEEDS_AGE` | not set | not set | anything for under 18 |
| `FAMILY_PAGES`, `SAFETY_DESK` | not set | not set | quiet pages, safety desk |
| `BARVIS_LEADS`, `BARVIS_IDEAS` | not set | not set | words or sound, suggestions |
| AI binding | there | not there | Barvis's feedback on songs |
| `PUBLIC_ANDROID_APP_HANDOFF` | not set | not set | shared songs open in the app |
| `FROM_BANDLAB`, `BRING_NOTICE`, `APPS_PAUSED_IN` (website) | not set | not set | BandLab page, note about the new address, app pause by place |
| `vaAge` (Android build) | never | never | Google's age code. The build looks for it and stops if it is there |

The live column comes from the repository's settings and the notes of January 1. Read the live Worker again before any live step.

## The test server

Put up on January 1, 2027, on the owner's yes ("as long as it's within my $5 plan and we're not seeing additional charges"). It is separate from the live app and from the teen test server.

| | |
| --- | --- |
| Website | `https://deivox-founder.risingsunresell.workers.dev`, Worker `deivox-founder`, config `web/wrangler.founder.jsonc` |
| Server | `https://deivox-social-founder.risingsunresell.workers.dev`, Worker `deivox-social-founder`, config `social/worker/wrangler.founder.toml` |
| Database | `deivox-social-founder`, 390fcde6-f9fe-4d3f-af4f-6b1eccf575df |
| Buckets | `deivox-media-founder`, `deivox-site-founder` |
| In it | the ten invented artists (`claude/deivox-staging-town` 2f40c32b), 101 files of made-up sound and pictures |
| What it shows | build 1: site `651e8528`, server from `e9d0fcbc`, migrations to 0052. Build 2 isn't on it yet |

Off there: joining without an invite, mail, Google, payments, AI, everything for under 18. Two secrets were made at random for it alone and nobody has seen them.

**Use, January 1, before it went up:** storage 1.85 of 10 GB, about 25,000 of a million writes and 86,000 of ten million reads; 160,000 of ten million requests; the databases far below one percent. It adds about 0.2 GB for each site version it keeps. Cloudflare's billing page couldn't be read from here. The website's copying schedule runs only while a version is copied.

**The next version, in this order**
1. New migrations on that database, and their names in `d1_migrations`.
2. The server with `keep_bindings: ["secret_text"]`, or with `wrangler deploy --config wrangler.founder.toml`, which keeps secrets by itself. Never the other configs.
3. `SITE` of `deivox-founder` set to the new site commit, its schedule on every minute until `current` in the bucket is that commit, then off.

**Never** use `web/wrangler.jsonc` for this: it carries deivox.win and would attach the real address.

**Taking it down or going back:** put the version before up again (Cloudflare keeps them), or delete the two Workers, the database and the two buckets. Nothing else refers to them. To stop testing on a device, remove Deivox Test.

### Test accounts
1. **Still open: the owner's way in.** The invented owner is @sots. Nobody has a password or a code for them: making one was refused by a safety check of the tool this was set up with. Until somebody with the Cloudflare account does it, the tests that need the owner or an admin wait (BARVIS posting as the owner, Team, giving titles).
2. Ordinary accounts: add an invite in the D1 console of that database, with a word of your own (capital letters and digits): `INSERT INTO invites (code, created_by, uses_left, created_at) VALUES ('MYWORD', NULL, 10, unixepoch() * 1000);` Then join with it as an artist (`test_artist`), a listener (`test_listener`) and a third person to judge.
3. Made-up people only. Passwords and recovery codes stay with you, never in this repository.
4. Under 18: not here. The teen test server has that, with made-up people and mail to yourself (`docs/age-access/TURN-ON.md`).

## Known limits

- **No real device has run this.** Not a phone, a USB microphone, Bluetooth, an iPhone, a PC with sound, a real plug-in or a real keyboard.
- **The scratching with the Samson on real phones was never explained.** The repairs are tested with made-up devices only. M-03 to M-05 decide it.
- **Lesson pictures are older than this build.** Barvis has a button of its own in the studio's top bar now, so lessons 2, 3, 4 and 7 to 20 show that bar as it was. The steps still fit as far as the code says. Lessons 1, 5 and 6 don't show it. New pictures: `docs/lessons.md`.
- The guide for a first recording was never walked through by a machine from start to end with sound. Its steps are tested one by one.
- No real mail was sent from this build. Barvis's feedback on songs isn't on the test server.
- `/get` on the test website still hands out the live Beta 7, not the test app. Take the test app from the links above.
- A walk through the website looks for two join pictures and one statistics picture under their old names and doesn't find them. It has been so since before this build and hides no failure of a test.
- The Scratch deck is on Android only. VST3 is on Windows only.
- The Android test copy is signed with the preview key that lies in the public repository. It is for testing and must never be handed out.

## Before Beta 8 can go out

1. The owner's tests of parts 1 to 4, and a yes to the six sentences in FOUNDER-ACCEPTANCE.md.
2. A choice for each: lessons on, BARVIS in the community on, mail on.
3. New lesson pictures, if lessons go on.
4. Then the usual way, each step on the owner's own yes: join this branch into `release/beta8`, signed Android and Windows files, a site for deivox.win, the rehearsal on the test server, migrations 0050 to 0053 before the server, and the rest of [HANDOFF.md](HANDOFF.md) and [DEIVOX-WIN.md](DEIVOX-WIN.md). Before 0052 on live: `SELECT id,handle FROM users WHERE id='system_barvis' OR handle='BARVIS' COLLATE NOCASE` must find nobody.

## To go on from here

1. `git fetch`, then `git log e9d0fcbc..origin/integration/beta8-founder-testing`. Start with CODEX-FINISH.md.
2. Look for newer commits on `claude/beta8-join`, `claude/teens-and-join` and the Barvis branches, and join only fixes. Feature work is frozen.
3. A new set of files: one commit with `[release][founder-site]` in its message. It builds the Android and Windows copies, puts the site on `claude/deivox-founder-site` and runs every check. A commit with `[quick]` only compiles the app; `[skip ci]` is for documents.
4. Put the new version on the test server as above, then push a commit with `[founder-look]`: GitHub opens the test website as anyone would.
5. For a FAIL: its test ID, one fix, one test that fails without it, then step 3. Add a row under "Checks on this commit".
