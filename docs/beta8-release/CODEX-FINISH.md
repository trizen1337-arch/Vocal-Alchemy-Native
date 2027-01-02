# Beta 8 founder build: what is left, for Codex

Written January 2, 2027, 00:45 UTC. Work on `integration/beta8-founder-testing`. Read [FOUNDER-BUILD-HANDOFF.md](FOUNDER-BUILD-HANDOFF.md) next to this. The rules there and at the end here hold.


## Founder-approved visual pass

The founder approved all five concepts. The source now has the shared Studio Library redesign and header lesson symbol, an empty-library-only large lesson action, an outlined studio control family and quiet wrapping BARVIS chat actions on both platforms. Existing Pulse song cards retain their circular waveform and thin scrubber; there is no linear bottom waveform. The Android emulator walk explicitly checks the accessible GOAT reaction in the picker before going on. Browser tour coordinates are updated for the library layout. The prior full Android build/app tests and upgrade are green; the prior emulator was red at GOAT. The first visual candidate b555fd73 failed both Kotlin compilers at the library header width reference; corrected by capturing the constraint in the outer layout scope. The full replacement candidate must pass before any founder deployment. The lesson snapshot now additionally checks the large action is gone once a song exists and that the accessibility-labelled header button is present.

Next: inspect all new candidate CI jobs and pictures. When every required job passes, record the Android/Windows artifact paths and SHA-256, then verify authenticated Cloudflare account and plan headroom before applying 0053 to the founder database only, deploying the founder server with secrets retained, and copying the new founder SITE. Keep all actual-device acceptance rows UNTESTED.

## Where it stands

- **Build 1** (`e9d0fcbc`) is finished and is what the test website and server run today. The founder tried the website on a phone on January 1: four complaints below, "Otherwise everything seemed great".
- **Build 2** (`821a929`) holds Deivox Pulse, titles (migration `0053_titles.sql`) and the Studio Library. It is **not finished and not on the test server**.
- The commit after it, `55bfe34`, changes the website's tours only.

| Build 2's checks | Result |
| --- | --- |
| Server tests, 595, and the rehearsal from Beta 7 with 0053 | passed, on the machine that joined it |
| Website tests, both browsers' flows and screens, Windows package (run 53221030989) | passed |
| Website's studio tours, same run | failed: under Mine the library now lists shared songs one started, and the tours tapped that row. Corrected in `55bfe34`; run [53222672442](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53222672442) was still going and good so far |
| Moving from the old Android version (run [53221031023](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53221031023)) | passed |
| Android app tests, same run | still running when this was written: read the result |
| Android emulator, same run | **failed**: `SocialOnPhoneTest.theAppShowsTheTown`, `No "GOAT"`. Most likely the test and not the app: it looks for the reaction's word on the card, and Pulse moved those words into the picker behind the smiley or a long press. Not proven. Make the test open the picker and find GOAT there, so it checks as much as before |

## 1. What the founder asked for

Looks and placement only. Playback, recording, storage and what buttons do stay as they are.

1. **The projects page feels cheap, all of it.** `app/src/main/kotlin/org/paw/app/ui/ProjectListScreen.kt`, used by Android and, through `web/studio`, by the website. Everything is a filled box of the same weight: Settings, the three filters, Start collab, the song, Make a beat, New song. In build 2 Search and a menu came on top. Suggested: Settings and Search as plain symbols, the filters as one slim segmented control, Start collab quiet or under Collabs only, song rows with a real picture of the song and clear type, one strong button.
2. **Lessons sit badly.** A lone box under the last song, which moves as the list grows. Suggested: a small Lessons symbol beside Search in the library's header, always in the same place, and the large "New here? See the lessons" only while there is no song (`StartHere.kt` has it). Keep the row under Me, Help, and Barvis's way to them. The founder asked whether there is a better place and hasn't picked one: show this one on the test site.
3. **The studio's buttons look cheap.** `SongScreen.kt`, `Widgets.kt` (`AppButton`, `IconButton`). Seen in the picture: the BARVIS box beside the tabs, the large + box under the tracks, Add beat, and the Mute, Solo and Hear me boxes don't belong to one family. Give them one shape, stroke and pressed state from the shared colors. Touch areas stay at least 44 dp, and nothing may cost the audio thread anything.
4. **The wave belongs around the play button, not along the bottom.** Pulse does that already (`social/Pulse.kt` `PlayRing`, `web/public/js/cards.js`), so it comes with build 2. Check it on a phone after the update, and take out any old bottom wave that is still drawn on a song card.
5. **Barvis's chat**, also in the founder's pictures: four equal violet buttons, and "BARVIS commands" is cut off. `social/ChatScreens.kt` near line 243, `web/public/js/chat.js` near line 95. Suggested: smaller quiet chips, whole words.

Keep Android and the website alike. The tours tap the list by position: after the redesign correct `web/test/songs.js` (and the numbers in `web/test/project.js`) in the same commit. Run the snapshot tests for both and look at the pictures.

## 2. Finish build 2

1. Read the two runs above. Fix the emulator failure and anything the Android tests found.
2. Push one commit with `[release][founder-site]` in its message. It builds both test apps, runs every check and puts the site on `claude/deivox-founder-site`. Every check has to pass: the site is only made then. A newer push stops the run before it.
3. Update the test server in the order under "The next version, in this order" in the handoff: 0053 on database `deivox-social-founder` and its name in `d1_migrations`, then the server with `TITLES = "1"` and its secrets kept, then the site. Write down the version ids of the live Workers `deivox` and `deivox-social` before and after: they must be the same.
4. Open the test website as anyone would: a commit with `[founder-look]`.
5. Fill in the handoff: commit, file links, SHA-256, checks, what the test server shows. Add tests for the redesign to FOUNDER-ACCEPTANCE.md as UNTESTED. Tests on a real device stay UNTESTED until the founder reports them.

## Not built, and not asked for now

Night Shift (no time zones on the server), a screen where Barvis and judges recommend the weekly picks, library folders and cloud backup, new pictures for lessons 2, 3, 4 and 7 to 20 (the redesign will date more of them), an owner's sign-in on the test server.

## Rules

- No live deploy, live migration, live switch, release merge, Play upload, public post, mail or Google setup.
- Never deploy with `web/wrangler.jsonc` or `social/worker/wrangler.toml`. Don't touch `deivox`, `deivox-social`, `deivox.win`, `deivox-staging` or `deivox-social-staging`.
- Stay inside the founder's $5 Cloudflare plan. No AI binding on the test server.
- No test weakened, skipped or removed to pass. No force push. 0050 to 0053 aren't edited; the next migration is 0054.
- Teen setup, BandLab page and `vaAge` stay off. Judges stay unknown to artists. Words fit every genre.
- No code, key or password in the repository or a log.
