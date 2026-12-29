# Remediation ledger, audit C-001

Read on 2026-12-29 (UTC). Lines are those of `018334b` unless another commit is named; the server that is live is `4b7fb89`.
How sure each entry is: **confirmed** means reproduced, seen on the live service, or plain in the code. **Likely** means the
code points to it and it wasn't reproduced. **Unverified** means it has to be looked at by someone else, and says by whom.

Severity: **P0** stop everything now. **P1** has to be done before a public release. **P2** soon after, or before the change
it belongs to goes live. **P3** when there is time.

This repository is public. Entries that touch security say what is wrong and how to fix it, not how to use it.

| | Count | Entries |
| --- | --- | --- |
| P0 | 0 | |
| P1 | 11 | PR-001 to PR-011 |
| P2 | 17 | PR-012 to PR-025, PR-032, PR-033, PR-034 |
| P3 | 7 | PR-026 to PR-031, PR-035 |

**C-009, the fixes** (branch `claude/production-readiness-fixes`, from `26dff13`). Entries with a **Done** line are fixed on that branch; none of it is live.
What an entry says below its Done line is how it was found. Test runs are in `EVIDENCE.md`.

| State | Entries |
| --- | --- |
| Done on the branch | PR-001 (live setting too), PR-002, PR-012, PR-019, PR-027, PR-032 |
| Works in a test copy, waits for the owner's yes to go live | PR-011 |
| Designed or researched, waits for a decision | PR-003, PR-006, PR-010 |
| Partly | PR-031 |
| New | PR-033 (Codex), PR-034, PR-035 |

**Numbers of migrations.** 0028 (leagues, on this line), 0029 (chat reactions, `codex/chat-emoji`, not on this line), 0030 (pictures, this branch),
0031 (limits on tries) and 0032 (rules and reviewers), both Codex's. They don't get in each other's way; the next free number is 0033.

**Codex's work since** (`codex/p0-005-auth-remediation` 38cbc7a, `codex/p0-006-publication-readiness` 2369277) is on PR-004, PR-005 and part of PR-008. It wasn't audited here. A trial merge of the second into
this branch had no conflicts, with 297 of 297 server tests and 38 of 39 website tests (1 skipped).

**Codex's areas** (Google sign-in, beta enrollment, website onboarding) are touched by PR-004, PR-005, PR-008, PR-009, PR-010 and
PR-014. Hand those over or agree on them first; this audit changed nothing there.

## P1: before a public release

### PR-001 The website's request log keeps full internet addresses and places, and /privacy says it doesn't
- **Done.** Live since 2026-12-29 01:43 on the owner's word (log setting only): both Workers read back `invocation_logs: false`. In the six hours before, 4,151 of 4,211 lines carried an address;
  after it, none did. In the code (`0c1c889`): both wrangler files carry the setting, the website's own error line names only the first two parts of a path, `/privacy` says what is kept (errors, 7 days,
  no list of visits), and `privacy.test.js` keeps them in step. Kept on purpose, and written on `/privacy`: the scrambled address of sign-in tries for a day, and the state or country without a person. See PR-033 for how it is scrambled.
- **Confirmed**, on the live Worker `deivox`: observability is on with invocation logs, kept, for every request. In the six hours
  looked at, 97% of the log lines carried `cf-connecting-ip` in the clear, and the log has fields for city, postal code, latitude and
  longitude, the browser, and the path, which for chats holds the other person's handle. Sign-in cookies are blanked by Cloudflare
  in every line that has any, so no session leaks. Only counts were read, no values. `deivox-social` has invocation logs off.
- `social/worker/src/pages.js:92-96` promises that the address is "kept only in scrambled form", and that place is kept as state or country and never
  with a person. The Data safety draft (`play/forms.md` on `claude/play-beta`) says the same to Google.
- **Fix:** turn invocation logs off for `deivox` as for `deivox-social`, and write `observability` into `web/wrangler.jsonc` and
  `social/worker/wrangler.toml`, so that the next upload can't bring it back. Or change the page, the date on it and the Data safety form.
- **Test:** after a few visits, a telemetry query for `$workers.event.request.headers.cf-connecting-ip` on `deivox` counts 0 new lines.

### PR-002 A picture stays public after the team takes it down, and the team can't take down a profile picture
- **Done** in `7609cab`, migration 0030. `/i/:id` answers 404 once what it is on is hidden, removed or by a banned account, and works again after a restore. The team can take off and put back an avatar, a banner and the
  pictures of songs, beats, crews, rooms and playlists (moderators up, logged, person told, file kept 30 days). Copies: `private, max-age=3600` and an ETag in place of a year; the website's offline copy keeps no pictures or shared songs any more; the app asks again after an hour.
  Buckets stay closed and there is no copy at Cloudflare's edge (Workers Cache is off). **Left:** what a phone with beta 4 or a browser already fetched stays there until the update or its year is over; nobody can call that back.
- **Confirmed**, reproduced against the test server (`probes/wanted.test.mjs`). After an admin removes a song, its cover still answers 200 without a
  sign-in, for up to 30 days (`storage.js:119-128`, `rules.js` `keepRemovedDays`), and browsers and caches may keep it for a year (`media.js:64-70`).
  After a ban, the profile picture still answers 200, with no end date.
- `team.js:20-23` has no action for an avatar or a banner. All the team can do is ban the account, which leaves the picture up.
- **Rule:** Google Play's User Generated Content policy asks for acting against content "where appropriate"; Child Safety Standards ask for removing CSAM.
- **Fix:** `picture()` looks up what the image belongs to and refuses it when that is hidden, removed or by a banned account; a shorter cache time
  for user pictures; a team action "take off picture" for avatars, banners, and crew, room and playlist pictures. Keep the file itself for the team (see PR-003).
- **Test:** hide, remove and ban each make `GET /i/:id` answer 404 to everyone but the team; restore brings it back; the new action is in `mod_actions`.

### PR-003 What the child safety page promises isn't built
- **Designed, not built:** `CHILD-SAFETY-DESIGN.md`, with what to do by hand until then and the decisions it needs (its section 7).
- **Confirmed.** `/child-safety` (`pages.js:184-203`) says that confirmed material is reported to NCMEC and that "we keep what the law tells us to keep".
  There is no hold: files go 30 days after a removal, and deleting the account removes them at once, reported or not
  (`profile.js:180-200`, reproduced). There is no report reason for it either: `moderation.js:39` has "sexual" and nothing about someone under 18.
- **Rule:** Google asks for a self-certification of these points. US law (18 U.S.C. 2258A(h), read at law.cornell.edu) treats a report to the CyberTipline as a
  request to keep its contents for one year.
- **Fix:** a "legal hold" flag that the sweep and account deletion respect, storage only the owner can open, a reason "Involves someone under 18" that goes to the
  top of the queue and hides at the first report, and a short written procedure. The owner has to be able to file with NCMEC before ticking Google's boxes.
- **Test:** content under hold survives the sweep and the account's deletion, answers 404 to everyone else, and is gone after its date.

### PR-004 One person can lock others out of joining, signing in, recovery and deleting their account (Codex: sign-in)
- **Confirmed**, reproduced against the test server. The limit on wrong guesses is counted per name, whoever makes them, and invites share one count for everybody
  (`auth.js:163-178`, `290-294`). While a limit is used up, the right password or a good invite from elsewhere is refused too, and so is the
  confirmation that account deletion asks for (`auth.js:364-375`).
- It opens nothing: nobody gets into an account this way. It is a way to shut people out, and on opening day it would shut out everyone who joins.
- **Fix:** count invites per address only. For handles count address and handle together, keep a much higher count for the handle alone, and slow down instead of refusing.
  Leave confirmation on a device that is signed in out of the count that strangers can fill.
- **Test:** wrong tries from one address never refuse the right password, a good invite or a confirmation from another; guessing from one address still stops.

### PR-005 People don't accept the rules before they post (Codex: onboarding)
- **Confirmed.** The app shows "Joining means you keep to the house rules" under the button (`AccountScreens.kt:120`). The tick is only about age (line 110). The
  server neither asks for nor writes down an acceptance: a sign-up without one gets 201, and `users` has no column for it.
- **Rule:** "Requires users accept the app's terms of use and/or user policy before users can create or upload UGC" (User Generated Content policy).
- **Fix:** one tick, "I'm 18 or older and I keep to the house rules", with the link in it; the server refuses without it and stores version and time; people who have an
  account are asked once, before their next post. Google sign-in has to go through the same step.
- **Test:** no post, comment, message or picture is possible for an account without a stored acceptance of the current version.

### PR-006 The copy for Google Play joins a closed library to GPL code that isn't all Deivox's
- **Researched:** `RESEARCH.md`, part 1. PAW's part has one author, so (b) is one letter; (a) is about half a day. Nothing was changed.
- **Likely a licence conflict; needs a decision by the owner.** `app/build.gradle.kts:150` adds Google's Play Billing Library (Android SDK licence) to an app that
  is GPL-3.0 and still holds PAW's code (`README.md`, "Built on PAW"). `docs/handoff.md` and `docs/play-beta.md` name it as open; nothing has settled it, and that copy is
  already with internal testers.
- **Ways out:** (a) a Play build that sells nothing and leaves the library out: free, quick, and nothing is lost today because no
  `PLAY_SERVICE_ACCOUNT` is set, so buying there is closed anyway; (b) written permission from PAW's authors; (c) replace what is left of PAW.
- **Test for (a):** the Play bundle has neither `com/android/billingclient` nor `vending.BILLING`, and no screen offers to buy.

### PR-007 Beta 4 hasn't been tried on a real phone
- **Unverified; needs the owner or a tester.** `docs/handoff.md` says so, and no later note says otherwise. New in it: shrunk code, a new recording path, automatic change of microphone.
  An emulator has no USB microphone, no Bluetooth, no calls and no battery manager.
- **Do:** the list in `HANDOFF-PHONE-TEST.md`, on at least one Samsung and one Pixel, on the build that comes from Google Play.
- **Test:** every line on that list has a phone, a date and a result.

### PR-008 Google's reviewers and new people can't get in (Codex: beta enrollment)
- **Confirmed** on the live server: `OPEN_SIGNUPS` is `false`, so joining needs an invite. Feed, judging, chat and account deletion are behind it.
- **Owner:** an account for reviewers without two-step sign-in, entered only in Play Console. If the developer account is personal and newer than
  November 13, 2023: 12 testers in a **closed** test for 14 days in a row. Internal testing doesn't count.
- **Before opening sign-ups:** PR-001 to PR-005, and enough people to answer reports.
- **Test:** someone who has never seen Deivox gets in with only what Play Console says.

### PR-009 The answers for Google's forms are out of date and on a branch nobody merged (Codex: sign-in)
- **Confirmed.** `play/forms.md`, the store page and `play/bundle.py` are only on `claude/play-beta` (12 commits that aren't in the newest line). What was sent in Play Console can't be seen from here.
- To put right: internet address and place (PR-001); the **email address and Google account number once Google sign-in is in**, which today's draft
  says aren't collected; Barvis's transcripts and measurements; the permission for Do Not Disturb. `/privacy` needs the same changes on the same day.
- **Fix:** merge the `play/` folder alone, and make "forms, /privacy and the manifest agree" part of every release.
- **Test:** each row of the form points to a line in the code; each permission in the bundle is in `play/bundle.py`.

### PR-010 No age signal, with California's rule from January 2027 (Codex: onboarding)
- **Researched:** `RESEARCH.md`, part 3. As passed, the law makes no exception for apps only adults may use, so it most likely applies from January 1, 2027. There are two ways to ask for the signal; where it goes is Codex's.
- **Unverified as law; confirmed as missing.** Age is one tick of the person's own (`auth.js:277`, `PlayAge.kt`). Google says that Play Age Signals returns age ranges for
  California from January 2027 on a mandatory basis, and that each developer has to find out what applies to them. An earlier note of the owner's, from the text of the law, says an app has to
  ask for the signal at download and first opening. Whether that holds for an app only adults may use isn't settled here.
- Google's library is closed, so it meets the same question as PR-006. Android has its own Age Signals interface as well; whether that one avoids the library is the first thing to look at.
- **Until then:** "Restrict minor access" in Play Console, 18 and over as the audience, sign-ups by invite only.
- **Test:** with a signal under 18 no account is made; with an error or no signal an adult isn't locked out; nothing but yes or no is kept.

### PR-011 The live website offers Leagues and Battle Radio, and the live server doesn't have them
- **Works in a test copy** (`aa07ca7`). What was missing on the live server: migration 0028 and 8 routes (`/v1/leagues`, `/v1/leagues/:mode`, `/v1/battle-radio`, `/v1/battles/:id/promote`, `/v1/matches/:id/verse`, `/v1/pitches`,
  `/v1/pitches/:id`, `/v1/spotlights/:id`). No feature flag is involved. `tools/rehearsal/rehearse.mjs` starts the live server's code with accounts and songs, moves it to this branch, and plays a league week, a promotion, a pick and a pitch; everything that was there stays.
  It also shows that the **database has to go first**: the new server on the old database answers 500 for leagues, battles and covers, while the old server runs well on the new database. `node social/worker/test/routes.js <server address>` is the check before any site or app goes out.
  **Going live** is written out in `README.md` and needs the owner's yes.
- **Confirmed.** The live site is `a67980f`, whose Battles page has both tabs (`web/public/js/battles.js:14`). The live server is `4b7fb89`, which answers 404 to `/v1/leagues`,
  `/v1/battle-radio` and `/v1/pitches` (run on that commit's own code), and the live database ends at migration 0027 while they need 0028.
- `018334b`, already built and waiting on `claude/deivox-web-site`, has the same tabs. The Android code there asks for them too, so an app made from it must not go out first.
- **Fix:** migration 0028, then the server, then the site, on the owner's word; or hide the tabs until then. Do PR-019 first.
- **Test:** before a site or an app goes out, a check asks the live server for every route the new version uses.

## P2: soon

### PR-012 A new upload by the book would switch things off
- **Done** in `0c1c889`, with tests that compare the lists.
- **Confirmed.** The live server has a takedown contact; `social/worker/wrangler.toml:13` has an empty one. `wrangler deploy`, as the README describes it, would replace the live
  value: the contact vanishes from every legal page and the shop closes. `web/wrangler.jsonc:16` leaves out `/delete-account` and `/child-safety`, so
  a site put up that way would show the app there instead of the two pages Google asks for. The way it is put up today isn't affected.
- **Fix:** the contact in `wrangler.toml` (it is public anyway), both pages in `run_worker_first`, and a test that compares that list with `PAGES` in `web/src/worker.js:12`.
- **Test:** that test, and a dry run whose variables equal the live ones.

### PR-013 The app looks for effects from outside itself and would load them
- **Confirmed in the code; likely without effect on today's phones.** `SongController.kt:1045` scans `Android/data/com.deivox/files/effects` and `EffectHost.cpp:112-147` opens every `.so` there.
  Google Play forbids executable code from anywhere but Google Play. Android normally refuses to run code from that place.
- **Fix:** leave the folder scan out of the Play build, or out altogether; built-in effects don't need it.
- **Test:** `dlopen` isn't imported by `libpaw-engine.so` in the Play bundle.

### PR-014 An admin's reset takes off two-step sign-in and nobody tells the person (Codex: sign-in)
- **Confirmed**, reproduced. `auth.js:401-412` and `450-465`: a reset code sets a new password and removes the second step, and the person gets no notice. Whoever controls one admin account can take over any account
  that isn't on the team or the owner's, with its private messages.
- **Fix:** a notice and a mark in the account's security page; two-step stays on unless the owner takes it off; a day's wait for accounts that have it, or a second admin.
- **Test:** after a reset the person's activity says so, and two-step is still asked for.

### PR-015 What Android copies to a backup was never decided
- **Confirmed as unset; the effect is likely.** `AndroidManifest.xml:28` has neither `allowBackup` nor extraction rules, so Android's default is on: preferences (the sign-in token among them,
  `SocialSession.kt:699`), waiting uploads and the 80 MB of sounds. Above 25 MB Android's cloud backup stops, so most likely nothing is backed up at all, while moving to a new phone carries the token along.
- **Fix:** `dataExtractionRules` that leave out the token, sounds and the outbox and keep the settings. Tell people that songs live in Documents/Deivox and aren't in any backup.
- **Test:** `adb shell bmgr backupnow com.deivox` succeeds and a restored phone asks for a sign-in.

### PR-016 No trial copy of the server, no copy of the songs, no written way back
- **Confirmed.** There is one server, one database and one bucket. `docs/battle-leagues-and-radio.md` asks for tests "in staging", which doesn't exist. The database can be turned back by Cloudflare's
  own history; the bucket has no second copy, and deleting is final. Nothing says how to undo a migration.
- **Fix:** a second Worker with its own database and bucket for trials (inside the plan already paid for, at this size), a page on going back, one rehearsal, and losing `AUTH_PEPPER` in it.
- **Test:** the page was followed once from start to finish, with the date.

### PR-017 When the shared 9 GB are full, nobody can post
- **Confirmed by the numbers.** One cap for everyone (`rules.js:20`) minus what the website takes (about 0.5 GB). A song with its preview takes about 3.7 MB today, a picture 0.2 MB: room for
  roughly 2,100 songs. One person may use 1 GB, so nine people could fill it. Nobody is warned before.
- **Fix:** a notice to the owner at 70% and 90%, a smaller share for new accounts, and a price for the step after (R2 costs money past 10 GB; the owner decides).
- **Test:** with the cap set low in a test, both notices come once and an upload past it says why.

### PR-018 No limit on ordinary requests, and nobody hears of errors
- **Confirmed.** Only sign-in, posting and reports are limited. Every other route, the public song page and pictures included, can be asked without end, and Cloudflare bills past its included share. Errors
  go to a log; the one alert on the account is about money, none about failures.
- **Fix:** Cloudflare's rate limiting binding for anonymous routes by address and for signed-in ones by session; an alert on errors; a first page saying who looks when.
- **Test:** 429 past the limit in a test, normal use of the app stays under a fifth of it.

### PR-019 Migration 0028 keeps league entries and pitches after an account is deleted
- **Done** in `aa07ca7`. League entries, verses and pitches go with the account, and an admin's name goes from picks. Match results and promotions stay as a number without a person, because they are other people's results and the books. `/terms` names Battle Radio.
- **Confirmed**, reproduced. `league_entries` and `playlist_pitches` still hold rows for an account that was deleted; `league_verses`, `league_matches` and `battle_promos` aren't cleaned either. No text of the person's stays, but their number does.
  `profile.js:180-247` and `test/leaving.test.js` don't know these tables. Not live yet, so do it before 0028 is.
- **Fix:** delete or blank them in `deleteMe`, add them to that test, and add Battle Radio to `/terms`, which lists what credits are for.
- **Test:** `leaving.test.js` enters a league, sends a verse, a pitch and a promotion, and finds nothing of the person afterwards.

### PR-020 The app can't report what Barvis writes
- **Confirmed as missing; whether Google's rule covers it is unverified.** `reports` takes no such target (`moderation.js:25-38`). Google's AI-Generated Content policy asks for in-app
  reporting; its help page counts chatbots, pictures and voices, and leaves out AI that improves an existing feature. A reviewer may see it either way.
- **Fix:** "Report this" next to his words, as an ordinary report with the note attached. **Test:** it reaches the team's queue with the text he wrote.

### PR-021 Songs go up without a word about rights, and there is no copyright agent
- **Confirmed.** Beats need `rightsOk` (`beats.js:48`), songs and pictures don't (`tracks.js:129`). `COPYRIGHT_AGENT` is empty on the live server. In the US the protection for hosts depends on a registered agent.
- **Fix:** the same line for songs, covers and profile pictures. **Owner:** decide on registering an agent (the Copyright Office charges a fee). **Test:** the server refuses a song without it.

### PR-022 The copy from Google Play still leads to a page about paying on the website
- **Confirmed.** `ShopScreen.kt:89` and the links under `/rules` and `/privacy` open `/terms`, which describes buying with a card on Stripe's page. Google's payments policy limits leading people
  to other ways of paying, with exceptions by country.
- **Fix:** a version of these pages for the Play copy that speaks only of Google Play. **Test:** no page opened from that copy says Stripe or website in a sentence about paying.

### PR-023 The key that signs every Deivox lies in a public repository, behind one secret
- **Confirmed.** `tools/keys/com.deivox.p12.gpg` is locked with AES-256 and a 256-bit value made from the GitHub secret, so it can't be guessed. But it can never be taken back, and whoever gets that secret has the key for good.
  Losing the secret loses the key. Which key Google signs with isn't written down (`docs/play-beta.md` names two possibilities).
- `app/build.gradle.kts:101-102`: without `keystore.properties` a release build is signed with the debug key, whose password is in the repository. CI checks the certificate, a build by hand doesn't.
- **Fix:** copies of the key off GitHub, the locked file out of the tree afterwards, a release build that stops without its key. **Owner:** Play Console, App integrity: write down both certificates. A phone with a copy from outside Google can only be updated by Google's if they match.
- **Test:** installing Google's copy over the one handed out works on a phone and keeps songs and sign-in.

### PR-024 Work on `codex/**` isn't tested for Android or the server
- **Confirmed.** `core-loop-checks.yml:8` and `social-worker.yml:5` run only for `claude/**`. Since beta 4, 7 commits changed 15 files of the app's code and 7 of the server's; the only checks they
  got were the website's. This audit's branch ran the full Android suite on them for the first time (run 52422285236): the emulator part passed, and 768 of 769
  tests without a phone; the one that failed is PR-032. Beta 4 itself (`4b7fb89`) had only the quick checks and the release build; its last full parts passed on commits just before it.
- `main` and the release branch have no protection, so anything can be pushed to the branch that signs releases.
- **Fix:** both workflows for every branch and pull request; protection for the release branch. **Test:** a push to `codex/x` that breaks a server test turns red.

### PR-025 Songs made on the website live only in that browser
- **Likely.** The studio asks the browser to keep its storage and ignores the answer (`web/studio/page/store.js:73`). Where the browser says no, it may clear songs when space is short or, in
  Safari, after a while without a visit. Nothing tells people.
- **Fix:** read the answer, say plainly where the songs are, offer "Save a project file" after a session. **Test:** with the answer forced to no, the notice shows.

### PR-032 The test for a take that lands and is saved fails now and then
- **Done** in `d26354a`, tests in `491b94c`. It was a race between two threads, not a fault of the test alone and not a loss of anything sung. Beginning a take arms its track, which starts a save; when that save looked for journals before the take's was there
  and wrote "nothing left" after the take had set the mark, the mark was gone and the journal of a take that was safely saved stayed until the song was opened again. The mark is now a count that only goes up, raised when a take lands and before the song that knows it can be saved.
  Where it could show: after such a take was undone, the next opening could have offered it once more as "found". No path was seen in which a take or a song is lost.
- **Confirmed that it fails; the reason is likely, not proven.** `RecoveredTakesTest.kt:118-129` ran out of time in run 52422285236. The same app code passed it on `9681415`, so it depends on timing.
- Most likely place: `SongController.kt:1216-1221`. The saving thread looks for journals and then sets `journalsLeft = false`, while the main thread sets it to `true` as a take begins (line 1986). If a save
  ends in that moment, the mark is lost and the finished take's journal stays behind. In that case nothing is lost: line 1230 clears it when the song is next opened. Another cause, one where the take
  doesn't land, isn't ruled out, and that is why this is P2.
- **Fix:** let one thread own the mark, or count takes instead of a yes or no. Make the test say which half didn't happen: landed, or saved.
- **Test:** `RecoveredTakesTest` passes 200 times in a row on a busy machine, and once with a save held back until after the take has begun.

### PR-033 The scrambled address of a sign-in try can be turned back (Codex: account lockouts)
- **Confirmed in the code**, not changed here. `auth.js:164` (`sources()`) scrambles the internet address with plain SHA-256. There are few enough IPv4 addresses to try them all, so whoever has the table can turn it back. Kept for a day.
- **Fix:** put `AUTH_PEPPER` in front, and take only the first half of an IPv6 address, which also stops one person counting as many. Old rows run out by themselves in a day.
- Codex's `authLimits.js` (38cbc7a) already takes half of an IPv6 address; `AUTH_PEPPER` is still missing there.
- **Test:** the stored value differs from `sha256(address)`, and two addresses of one IPv6 network share a count.

### PR-034 Songs and beats of a banned account still open for whoever has their number
- **Confirmed in the code.** Pictures go (PR-002), and lists leave the account out, but `visibleTrack` and `openBeat` don't look at a ban, so someone signed in who has the address can still play the song.
- **Fix:** refuse there as for a removed one, except to the team. **Decision:** whether a ban should also stop beats that others have already paid for (suggested: no, those stay for the buyer).
- **Test:** ban, then `GET /v1/tracks/:id` and its audio answer 404 to others and come back when the ban ends.

## P3: when there is time

- **PR-026 A test fails now and then.** Confirmed: `social/worker/test/fits.test.js:22` failed once in five runs. `fits.js` lets people take turns by a hash of their ids, which are random in the test. Fix the ids. Test: 200 runs in a row.
- **PR-027 Cleaning up waits for visitors. Done in `0c1c889`:** every ten minutes from the timer. Confirmed: `housekeeping` runs only from `/v1/pulse` (`notices.js:83`), so the times /privacy promises (one day, 30 days, 180 days) hold only while someone is around. Call it from the minute timer. Test: `scheduled()` alone clears what is due.
- **PR-028 Someone whose account was closed can't delete it alone.** Confirmed: sign-in and recovery answer 403. The email way on `/delete-account` stays. Allow a sign-in that can only take songs out and delete. Test: a banned account can do both and nothing else.
- **PR-029 Left-over save files.** Likely: a save cut off by a crash leaves `project.json.<n>.tmp`, and `delete` looks for `project.json.tmp` (`ProjectStore.kt:259`, `309`). No song is at risk. Clear them on opening. Test: none after a kill in the middle of a save and a new start.
- **PR-030 Another company's name in the vocal presets.** Confirmed: "From your BandLab presets" for everybody (`InspectorFx.kt:219`). Give it a name of Deivox's own. Test: no such text in the bundle.
- **PR-031 Notes that mislead the next reader. Partly done:** the self-link (`7609cab`) and `social/worker/README.md` (`0c1c889`); the rest stands. Confirmed: `docs/status.md` is PAW's and says the version was never raised; `social/worker/README.md` says migrations 0001 to 0009 and that the app sells nothing; `social/worker/node_modules` is a link to itself; `native-alpha-validation.yml:221` has "beta.4" in a file name. Test: none needed.
- **PR-035 A league win over somebody who was banned or left stops counting.** Confirmed in the code: standings leave out matches whose other side is gone, so the winner loses those points. Count them for the one who is still there. Test: standings are the same before and after the loser deletes the account.
