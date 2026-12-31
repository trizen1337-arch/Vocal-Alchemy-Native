# DX-MASTER-INTEGRATION-002 · execution ledger

> Dec 31, 2026: everything is together in `claude/deivox-web-dx-everything`; go on from docs/beta6-staging/HANDOFF.md.

Whoever picks this up: read this file first, then the branch of the last finished phase. It says what is done, on which commit it was shown, and what is next. Nothing here is merged into `release/beta5` or into the integration branch. One thing is live, on the owner's word: the page of shared songs and artists (below).

Three words are kept apart everywhere below.

- **Ran**: ran and passed on the commit named.
- **Played**: ran against a stand-in (a mocked provider, the demo town, an emulator, a fake microphone).
- **Needs**: a real phone, PC, provider or listener. Not claimed.

**Since December 31, 10:00 UTC the branch that holds everything is `claude/deivox-web-dx-one-app`**: all below, plus Listener Mode, the staff roles, the
family pages (off), listener or artist, the Radio tab, blind battles and "Share as a beat". Its state and checks: [docs/one-app/LEDGER.md](../one-app/LEDGER.md).

## Branches

Every phase starts where the one before it ended, so the last branch holds all of them.

| Phase | Assignment | Branch | State |
| --- | --- | --- | --- |
| 1 | DX-CLOSEOUT-001 | `claude/deivox-web-dx-closeout` | done, see below |
| 2 | DX-STUDIO-UX-001 | `claude/deivox-web-dx-studio` | done, see below |
| 3 | DX-BEAT-SPEC-001 | `claude/deivox-web-dx-beat` | done: `docs/beat-maker-v2.md` |
| 4 | DX-BEAT-V2-001 | `claude/deivox-web-dx-beat` | built; nobody has listened yet |
| 5 | DX-RECOVERY-002 | `claude/deivox-web-dx-consolidation` | waits for DeepSeek's ledger where it needs it |
| 6 | DX-INTEGRATION-AUDIT-001 | `claude/deivox-web-dx-consolidation` | combined at 339c478, checks pass |
| 7 | DX-RELEASE-VERIFY-001 | `claude/deivox-web-dx-consolidation` | done but for real devices; NO-GO, see below |

The names start with `claude/deivox-web` because the website's and the studio's checks only run on such branches. Never put `[site]`, `[live]` or `[release]` in a commit message here: the first one hands files to the live site's branch.

## Phase 1 · DX-CLOSEOUT-001

Base: `codex/enrollment-referrals` da355f5, which stands on `integration/deivox-release-consolidation` 461097e.

### What was recovered

| System | Where it is | Evidence on that commit |
| --- | --- | --- |
| Judging, BARVIS V2 feedback, rewards, enrollment, referrals | da355f5. This is the candidate reported with 392 Worker tests | 392 of 392 Worker tests, run again here on da355f5. Before it, 461097e has 383 |
| Editorial permissions, permanent recognition, spotlight, enhanced credits | 25504ad, 8c83c6b, 0b0c867, 7feea48, all in 461097e | in the 383 above |
| Account continuity (handle, verified email, Google on one account) | 941e3e7, in 461097e | in the 383 above |
| DX-AUTH-VERIFY-001 at `1276e12` | **arrived on December 31 and is in, see Phase 6.** Until then: not on GitHub: not in any of 111 branches, no pull request refs, and GitHub's own commit lookup answers "No commit found". Not in Google Drive or past Claude sessions either | none. Its scope was verified again from the code, below |

### What was wrong, and is fixed here

1. **Backing out at Google left the app waiting.** Google comes back with an error in place of a code. The server ignored it, and the app went on saying "Finish in the Google tab" for ten minutes. Now it is written down on the flow and said at once, and the first button comes back. The same for an exchange that Google refuses.
2. **An expired Google flow could only be tried again, never finished.** Both apps now go back to the start by themselves.
3. **People were shown codes instead of words.** Every refusal without its own sentence reached the screen as `signed_out`, `owner_only`, `google_unavailable` and so on, because the server sent the code as the message, and both apps prefer the message to their own words. One line on the server, so apps already installed get it too.
4. **Being slowed down told whether an email has an account.** Emails nobody has shared one budget. Now each has its own, under a keyed name, like one that has an account.
5. **Linking Google after ten minutes stopped at "Type your password to go on" with no place to type it.** It asks, and then finishes.
6. **Android lost a Google sign-in when Android ended the app behind the browser**, and in the Google Play build when changing between joining and signing in. It is kept now.
7. **Recovery took an email and answered "That code is wrong".** Both apps say it needs the handle.
8. **The check of the download page asked for the old Windows file.** It reads the page's own details now. This was the red "look (chromium)" on 461097e.

### What was asked, and where it stands

| Asked | Stands |
| --- | --- |
| Identifiers the same on Android and web | Ran: both make the same key for a handle, an `@`, capitals, an email and a composed or decomposed accent. The same numbers stand in both test suites, and a third program made them too |
| Registration, login, recovery, continuity | Ran on the Worker with its real code and an in-memory SQLite |
| Google: handoff, cancel, expiry, retry, switching | Played: the Worker's token and key checks run for real against a stand-in Google; the browser test plays Google's answers. **Needs** a real Google client on staging |
| Rate limits, no lockout by strangers | Ran, a stranger's guesses never lock the owner out from another address |
| Permanent featuring by people only | Ran, with a new test: one file writes it, and nine days of the clock with an ended spotlight leave it |
| Credits: award, redeem, at the same moment, twice, suspended, recreated accounts | Ran, in `editorial-rewards`, `enrollment-referrals`, `judge2`, `stage3_judging`, `members`, `shop`, `barvis` |

Rewards, referrals and open enrollment stay off until the owner sets amounts and budgets. Migrations 0038 to 0042 are additive and not applied anywhere by this work.

### Results

See "Runs" at the end.

## Phase 2 · DX-STUDIO-UX-001

*Cause:* the line where the song is stood fixed at half the width of the lanes, on Android and on the web alike, because both run `ui/Timeline.kt`. At
the start of a song that leaves half a screen of nothing before bar 1. It was neither padding nor a wrong origin.
*Now:* the line walks from the names to the middle and only then stands still while the song moves under it. Back at the start it is beside
the names again. Every change between a place on the screen and a place in the song goes through the one function that knows this, so seeking,
trimming, snapping, zoom and the place a take lands at stayed as they were. A song that opened before its lanes had a width put the line in the wrong place: 286c33d.

## Phases 3 and 4 · the second beat maker

`docs/beat-maker-v2.md` is the contract, with what the research had wrong. Code: `model/BeatShape`, `Genres`, `Sky`, `Tones`, `BeatPlan`, `BeatParts`, `Composer`,
`BeatEngine`; on the page, `BeatRoom` and `ui/BeatPage` ("Shape it"). The first maker and its 194 fixed beats are untouched; "Maker: First" brings it back.
No change to the project file: a beat is a song like any other.

- **Ran** on a desktop: 14 tests of the new maker, 8 of the old, 264 fixed beats of the new; the same 264 and the old 194 in Chromium, all equal. Rendered by the app's own engine: 8 styles, each with the key and tempo the app hears itself.
- **Not known:** whether it sounds better. `Desk blind` makes the test, `docs/beat-listening-test.md` says how. One pair a style lies in the project's files, `beat-listening-test/`; the key is with the task's notes, unopened by the listener.
- **Not done:** tuning finer than the piano's keys (the engine plays none; the page says by how many cents it is off), a master for listening from the beat page itself (Export has it), the shop side of a factory.

## Phase 5 · DX-RECOVERY-002

| Asked | Stands |
| --- | --- |
| Taking back the agreement to the house rules | On `claude/deivox-web-next-update`, merged here. The other session put it live on the owner's yes, Dec 30 22:39 UTC |
| BARVIS writing assistant, beat-aware writing, rhymes | **Was missing.** Back from `claude/barvis-writes`, the part that runs on the device. Its other part asks a model on the server: a migration (`0027_writer.sql`, the number is taken now) and a share of the AI budget. That stays on its branch until the owner decides |
| Scratch deck | In, on Android (`docs/scratch-deck.md`). The website has none; 578949c on `claude/scratch-deck` has a test for a web deck that was never finished |
| Monitoring and takes | In, by later work. `claude/monitoring-and-takes` is older than what is there |
| Tutorial with pictures | A page and PDFs outside the repo; `claude/tutorial-pictures` holds only the tool that took them, of a site that has changed since |
| Smart Input harness | DeepSeek's. Not touched |

Also found and put right: **every shared song and artist page had lost its pictures** (storage was asked for a picture without its folder), and Safari before 18.4 couldn't
play a shared song. e06afd3 here, dffb955 on `claude/deivox-web-share-page` over the live server's 48271cc. **Live since Dec 30 23:23 UTC** on the owner's "Put it live": only `share.js` and `media.js`
changed, version 4ba66fb2; the one before is f2f2d0c6. Whoever deploys the server next must have it.

## Phase 6 · what went into `claude/deivox-web-dx-consolidation`

| Candidate | Outcome |
| --- | --- |
| `codex/enrollment-referrals` da355f5 | in (Phase 1 stands on it). Off by default |
| `codex/owner-news-announcements` c1de529, `claude/deivox-web-rules-consent` 2cb0fe5 | in, through `claude/deivox-web-next-update` 50865ed |
| `deepseek/profile-editor-integration` b3a6fbc | in. `opencode/profile-image-editor` holds the same two patches on an older base: not merged twice |
| `codex/beta5-distribution` 447f57e | in |
| `opencode/web-001-beta5-metadata` 2f9a285 | what it adds is in through the line above, byte for byte; not merged |
| `opencode/b5-001-export-validation`, `codex/barvis-intelligence-v2`, `codex/smart-input-defect-remediation`, `codex/youth-authorization-foundation`, `codex/account-continuity` | were in the integration branch already |
| `chatgpt/smart-input-guidance-v1` aa528e4 | in (one document) |
| `codex/android-microphone-lifecycle` 34661e5 | **not in.** It isn't on the owner's list, it changes when the microphone opens and switches monitoring off each time a song is opened, and only a real phone can say if takes stay on time. And it is unfinished: merged on `claude/deivox-web-dx-mic-trial` a663d60 it doesn't compile (`SongController.kt:1138`, a delegated property with a setter of its own; runs 52862332965 and 52862333015). Codex's to finish |
| `codex/account-reliability-verification` 1276e12 | in, d47d095. Where both had changed the same thing: Codex's words, codes and second password; from here the Google account that goes along from signing in to joining, and a run-out Google sign-in that goes back to its start by itself (Codex's own test says so now) |
| `claude/smart-input-reliability`, DeepSeek's ledger | wait, see "Waiting for others" |

### The audit's findings on this branch (C-001, `docs/audit`)

Of the eleven P1: PR-001, 002, 004, 005 and 011 are done. Open: **PR-003** (reports about someone under 18: no reason of their own, no hold on evidence; `probes/wanted.test.mjs` still says so),
**PR-006** (the closed Google payment library beside GPL code in the Play copy), **PR-007** (a real phone), **PR-008** (a way in for Google's reviewers), **PR-009** (Google's forms, on `claude/play-beta`),
**PR-010** (an age signal; whether California's rule reaches an 18+ app from January 1, 2027 was never settled by a lawyer). Of the P2 still open and worth knowing first: **PR-015** (the manifest doesn't say what
Android may copy to a backup), **PR-016** (no copy of the songs), **PR-021** (a song goes up without a word about rights). None of them came in with this branch, and beta 5 is out with all of them.
Minor enrollment stays off, and so do rewards, referral codes and open sign-up.

## Runs

| Commit | What | Result |
| --- | --- | --- |
| 89911f7 (claude/deivox-web-dx-closeout) | Social backend checks 52852141085 | pass, 396 of 396 Worker tests |
| 89911f7 | Website checks 52852141047: tests, studio build, look and tour in WebKit and Chromium | pass |
| 89911f7 | Core loop checks 52852140901: build, JVM and Compose tests, emulator | pass |
| 6019d41 (claude/deivox-web-dx-studio) | Website checks 52852632610: the same | pass |
| 6019d41 | Core loop checks 52852632700: emulator | pass; the JVM and Compose job failed 2 of 839, put right in 286c33d |
| 286c33d | Website checks 52856914959; Core loop checks 52856914957: build, JVM and Compose tests | pass |
| 286c33d | the same run, emulator | failed twice, on another test each time and always on waiting too long (`calibratesAndThenRecords`, then `aWholeVocalSession` for a background measurement); each passed in the other try. With the same fix all 44 passed on 84e6d0f and on 339c478, so it is the emulator's pace, not the timeline |
| 84e6d0f (claude/deivox-web-dx-beat) | Core loop checks 52862185644: build, JVM and Compose tests, emulator | pass, 44 of 44 on the emulator |
| 339c478 (claude/deivox-web-dx-consolidation) | Core loop checks 52862507461: the same | pass, 44 of 44; beats of the new maker made and played on the real engine in all 8 styles, 2.3 to 4.4 s each, -22.0 to -15.1 LUFS, peaks at -3.7 dB or lower |
| 339c478 | Website checks 52862507476: tests, studio build, profile editor, look and tour in WebKit and Chromium | pass; 194 old and 264 new beats equal to the app's in both browsers |
| 339c478 | Browser compatibility 52863998912: Chrome, Edge, Firefox, WebKit, WebKit as a phone | pass |
| 339c478 | Deivox desktop previews 52864001593: Windows x64, VST3 effect and instrument, MIDI, packaged studio | pass; the EXE is unsigned (SHA-256 db10d11a…) and a validation build |
| fc4964a | On a desktop: 14 tests of the new maker, 8 of the old, 4 of the rhymes | pass |
| e06afd3, on the later commits too | Social backend checks 52860917242 | pass |
| 339c478 and the live server's 48271cc + dffb955 | `tools/rehearsal/rehearse.mjs` in Cloudflare's runtime on one machine: the live server with people in it, then 0038 to 0042, then the new server | pass; see Phase 7 |
| 339c478 | Native alpha validation 52864179773: Play and direct builds without the release key | pass: both copies built, package and signature checked, JVM and Compose tests; nothing signed for release and nothing published |
| 96516ec | Website checks 52870475041; Browser compatibility 52871139083; Deivox desktop previews 52871136307 | pass |
| 96516ec | host checks in Core loop checks 52870475046 and Native alpha validation 52870610031 | **failed**: the new fiddle was 9.5 cents off by the app's own test, 9 is allowed. Put right in 61f8580 |
| 61f8580 | Website checks 52873041861: tests, studio, look and tour in WebKit and Chromium | pass |
| 61f8580 | Browser compatibility 52873777076: Chrome, Edge, Firefox, WebKit, WebKit as a phone | pass |
| 61f8580 | Deivox desktop previews 52873774648: Windows x64, VST3, MIDI | pass; unsigned |
| 61f8580 | Core loop checks 52873041900: JVM and Compose tests | 871 of 872; the one left still counted 89 starter sounds. d8b6997 corrects two such counts in tests and nothing else |
| d8b6997 | Core loop checks 52876021252: host checks, build, JVM and Compose tests | pass, 872 of 872 |
| d8b6997 | the same, emulator | 43 of 44. `aWholeVocalSession` waited for a loudness number that a nearly silent take never gives, which is also what stopped it on 286c33d. The app was right, the test waited for the wrong thing; put right in d47d095 |
| d47d095, the candidate | here: 407 Worker, 69 website and 7 desktop tests; identity, Google, account, rules, authorization, enrollment and sharing in Chromium; the server update rehearsed again | pass |
| d47d095 | Social backend checks 52879642269 | pass |
| d47d095 | Website checks 52879642288, joining and Google in WebKit among them | pass, 69 of 69 and both engines. One job hung while it fetched its browser and was run again |
| d47d095 | Core loop checks 52879642249: host checks, build, JVM and Compose tests | pass, 872 of 872 |
| d47d095 | the same, emulator, twice | 43 of 44, the whole vocal session and the 13 social tests among them. `appSettingsOffersCalibration` failed, and failed again on f034bda and 4d8cfd0, whose reasons (tapped too early, a button under the edge) were wrong. The cause, seen on 31 December in five tries by itself: the tap arrives and the panel opens, as the pictures show, but the copy of the screen that Android keeps for tests still had the old button. With that copy dropped, the same test found the panel at once, twice out of two. The app was right; only the test changed |
| 640d757 (the same app, the test put right) | Core loop checks 52920227165, emulator | pass, 44 of 44: 23, 13 social, 6 interruptions, 1 and 1 for getting songs back |
| d47d095 | Native alpha validation 52880305019: Play and direct builds | pass, JVM and Compose tests too |
| d47d095 | Browser compatibility 52880302839: Chrome, Edge, Firefox, WebKit, WebKit as a phone | pass |
| d47d095 | Deivox desktop previews 52880300739: Windows x64, VST3, MIDI | pass; unsigned |

## Phase 7 · DX-RELEASE-VERIFY-001

The candidate is **d47d095** on `claude/deivox-web-dx-consolidation`. Later commits there are only this ledger and `SmartInputOnPhoneTest`; the app is the same.

| Asked | Stands on d47d095 |
| --- | --- |
| Android: compile, JVM and Compose tests | pass |
| Android: recording and lifecycle | pass on the emulator (44 of 44 with 640d757, a whole vocal session among them). Not on a phone |
| Web: Chromium, Firefox, WebKit | pass, Edge and a phone-sized WebKit too. Not on a real iPhone |
| Worker tests | pass |
| Windows build, VST3, MIDI | pass on GitHub's Windows machine. Unsigned. Not on somebody's PC |
| Beats: the same recipe gives the same beat | pass: 194 of the first maker unchanged, 264 of the second, equal on Android's code and in two browsers |
| Beats: locks, one part anew, recipes as text | pass |
| Beats: does it sound better | **nobody knows yet.** `docs/beat-listening-test.md`; eight clips are with the owner. Country was built anew on what the owner heard ("like digital synthesis"), and is "much better" now |
| Older projects open; editing and export | pass; the project format didn't change |
| Download facts and files | the publication check passes for beta 5. A new version needs its own numbers |
| Sharing, accounts | pass; the shared page is live |
| Paid services | none new. No new package or model; the new recordings are CC0; the cap on the AI budget is as it was |

**The way live, rehearsed** (13 steps, all good): database first (0038 to 0042), then the server, then the website, then the apps. The server that is live keeps working on the new database, so going back
means putting the version before back and leaving the database. The other way round fails (the picks answer 500). People stay signed in, their songs, pictures, chats and the rules they accepted are kept, a
stranger without an invite is still turned away, and every reward is off.

### GO / NO-GO

**NO-GO for a public release today. GO for trying it: `preview-apk` of run 52879642249 is this branch as an app of its own (`com.deivox.preview`), which goes beside the real one.**

What turns it into a GO, in this order:

1. The owner's phone: record over a beat with the USB microphone, listen back, make a beat, open an old project, export. `docs/audit/HANDOFF-PHONE-TEST.md` has the list.
2. The Windows app on a PC, the website and a shared song on an iPhone.
3. The listening test: if the new maker doesn't win, the first one becomes the default again (`BeatRoom`, one line).
4. DeepSeek's Smart Input harness looked at, or left for the next update on the owner's word.
5. A real Google sign-in against the candidate: every test here uses a stand-in for Google. Codex also names Turnstile (nothing of it is in the repository) and mails that
   prove an address (there are none; only Google proves one) as not checked.
6. A version of its own: code 31 and 0.1.0-beta.5 are used. Then a signed build (the release key is only reachable from the integration branch), and the download facts of that build.
7. The owner's yes to: merging, 0038 to 0042 on the live database, the server, the website, the release. Each is a step of its own.

Not needed for a closed test, needed before the public can join: PR-003, 006, 008, 009, 010 above.

## Waiting for others (his word of 30 December, 22:40 UTC)

- `opencode/web-001-beta5-metadata` 2f9a285 (DeepSeek, pushed Dec 30 23:04 UTC; one commit on the older `opencode/profile-image-editor`): `get.json`, `get-windows.json` and `get.js` are identical to the integration branch; `beta-publication-check.mjs` and its test are identical to `codex/beta5-distribution`; `downloads.test.js` conflicts and `web.yml` would undo newer lines. In Phase 6 take the publication check and its test, not the branch.
- DeepSeek's recovery ledger (DX-RECOVERY-001): investigation done, the ledger comes later. **DeepSeek is recovering the Smart Input reliability harness: nobody
  here touches that.**
