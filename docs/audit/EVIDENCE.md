# What was checked, and what held up (audit C-001, 2026-12-29 UTC)

Don't repeat what is here unless the files named have changed since `018334b`. "Read" means read in the code, "ran" means it was run,
"live" means read on Cloudflare without changing anything. Gaps are in `LEDGER.md`.

## By area

| Area | Held up | Gaps |
| --- | --- | --- |
| Google Play requirements | Target API 36 (asked for since Aug 31, 2026), 64-bit, 16 KB pages, small DEX, memory far below the limits that start in February 2027, no self-update and no Stripe checkout in the Play bundle (CI looks for both) | PR-006, 007, 008, 009, 010, 013, 022 |
| Privacy and data safety | `/privacy` is long, plain and mostly matches the code; the server's own log is off; no ads or tracking code found | PR-001, 009 |
| Account deletion and recovery | In the app (Settings) and at `/delete-account` without the app; asks for the password; the person's words and files go (`profile.js`, `leaving.test.js`); recovery code shown once and stored scrambled | PR-003, 004, 014, 019, 028 |
| Moderation, reporting, blocking | Report on songs, beats, comments, messages, rooms, people, playlists, crews and battles; hidden by itself at 3 reports; blocking works both ways in songs, chats and rooms; team roles by rank; every action in a log; private messages reach the team only through a report | PR-002, 003, 005, 020, 021 |
| Permissions and microphone | Only what is used; microphone asked for when recording; recording runs as a microphone foreground service and handles a refusal; Do Not Disturb is given back afterwards; only `MainActivity` is open to other apps | PR-015 |
| Signing and updates | CI signs with the app's own key and checks the certificate, the name `com.deivox` and the version on the finished file; bringing songs over from the older app is tested on the emulator | PR-023 |
| Saving and recovery | Saves go to a new file, are flushed, read back and swapped; `.bak`; 7 days of trash; songs found again after removing the app; a take cut off is offered back | PR-029, 032 |
| Offline | The studio makes no network calls at all; posts wait in an outbox and pick up where they stopped | PR-025 (website) |
| Recording and export | The take's header is kept right while recording; a full disk is noticed; an export is written aside, read back, then named | PR-007 |
| Worker use | Typical request 3 ms of processor time, 1 in 100 about 20 ms, limit 1,000 ms; about 6 queries and 46 rows a request; Barvis's AI is capped below the free amount | PR-018 |
| Storage | The count and the real files match exactly, with nothing left over; two uploads at once can't pass the cap; both buckets are closed to the public | PR-016, 017 |
| Tests | see below | PR-024, 026 |

Also held up: passwords are stretched on the device and scrambled again on the server; session tokens are stored scrambled; the website's cookies are `HttpOnly` with an origin
check and a strict content policy; Stripe's messages are checked, counted once, and refunds take credits back; Google Play purchases are checked on the server;
imported project files are checked for size, names and hashes. A search through the whole history for keys found test values, the public debug key, and the locked key of PR-023.

## Runs

| What | Commit | Result |
| --- | --- | --- |
| Server tests (Node, here) | `4b7fb89` | 260 of 260 |
| Server tests (Node, here) | `018334b` | 267 of 268, then the failing one passed 3 of 3 (PR-026) |
| Website tests (Node, here) | `018334b` | 29 of 30, 1 skipped |
| `probes/wanted.test.mjs` | `018334b` | 7 wanted behaviours, none there yet (as meant) |
| Release workflow, GitHub | `4b7fb89` | passed |
| Tests without a phone, GitHub, run 52262861218 | `9681415` | passed (the emulator part failed there and passed on `5c40980`, right before beta 4) |
| Full Android suite, GitHub, run 52422285236 | `018334b` | emulator part passed; sound checks passed; 768 of 769 tests without a phone, the failing one is PR-032 |

769 tests run without a phone (studio, project files, snap, Barvis, social), 41 on an emulator, and some 15 sound programs on the build machine.
Not covered by any: a real microphone, USB or Bluetooth, calls, other makers' battery managers, iPhone browsers, two phones at once, the server under load, going back after a bad release.

## Runs for the fixes (C-009, 2026-12-29)

| What | Result |
| --- | --- |
| Server tests (Node, here) | 282 of 282; 282 of 282 with `codex/chat-emoji` merged in as a trial; 297 of 297 with `codex/p0-006-publication-readiness` |
| Website tests (Node, here) | 32 of 33, 1 skipped |
| Website in Chromium, `web/test/flows.js` (here) | 21 of 24. The 3 with Barvis need the built studio, which this machine can't build, and fail the same way on `018334b` |
| Every route the clients use, `social/worker/test/routes.js` | none missing for this line's site and app, for beta 4 and for the live site; 8 missing on the live server's commit |
| Rehearsal in Cloudflare's own runtime, `tools/rehearsal/rehearse.mjs` | all 11 steps, from `4b7fb89` to this branch |
| The recorder itself (C++, here), each run with its own `/tmp` | `recovery_sanity` 33 runs of 20 checks, each cutting takes off hundreds of times; `session_sanity` 33 runs of 55; none failed |
| App, the new take tests on the old code (`491b94c`, run 52430508339) | red as meant: 414 of 416 of the song's own tests; take 72 of 200 landed and was in the saved song, and its journal stayed. The social tests and both compiles passed |
| App, everything without a phone on the fix (`d26354a`, run 52431222923) | passed: 776 tests, among them 200 takes in a row with every processor kept busy, and one with a save held into the take's beginning. Sound programs and the build passed |
| App, emulator part of the same run | passed: recording, bringing songs over, and the rest of the emulator tests |
| Live, read only | both Workers `invocation_logs: false`; from 01:44:30 on, 0 lines with an address |

Not covered: a real phone, and the app's new picture handling against the live server.

## What it costs as it grows (an estimate, straight-line from today's use)

About 1,000 people a day would stay inside the $5 plan's database and processor share, and add something like $10 a month for requests. Storage is what runs out first (PR-017).

## Google's rules, on Google's own pages

Pages are under `support.google.com/googleplay/android-developer/answer/`. They were read through a fetch tool on 2026-12-29; the copies it gave were between a day and 25 days old. Read them again before
sending anything.

| Rule | Page |
| --- | --- |
| Target API level | 11926878 |
| User Generated Content | 9876937 |
| Child Safety Standards | 9878809 |
| Account deletion | 13327111 |
| Closed test of 12 people for 14 days | 14151465 |
| Device and Network Abuse (outside code, foreground services) | 16559646 |
| AI-Generated Content | 14094294 |
| Developer Program Policy, in force since Dec 9, 2026 | 18977446 |
| Announcement of Dec 9, 2026 and technical quality limits from Feb 15, 2027 | 19029379, 18852573 |
| Announcement of Oct 29, 2026 (age signals, trader status) | 18100766 |
| Announcement of July 15, 2026 (developer registration) | 17134731 |

Elsewhere: `developer.android.com/identity/age-signals/coverage`, `developer.android.com/identity/data/autobackup`, and 18 U.S.C. 2258A at `law.cornell.edu`. Legal points are a careful reading, not legal advice.

## Not checked

- Any real phone. The live pages in a browser (this machine can't reach `workers.dev`; the live code and settings were read on Cloudflare instead).
- Play Console: what was sent, which key Google signs with, the kind of account, test tracks. Stripe's and Google's own settings.
- The Windows app and the plug-in (`codex/desktop-vst3`, `codex/desktop-social`, `release/windows-midi-beta`): outside this assignment.
- Google sign-in and beta enrollment as Codex is building them. The server under real load. Whether a full loss of the database can be undone.
