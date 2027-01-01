# Ages: the check, the setups, and what is left

Branch `claude/deivox-web-dx-age-access`, from `claude/deivox-web-dx-one-app` cb9c92f. Written Dec 31, 2026. **Everything is off.** Nothing is deployed, no
migration was applied, no real account was touched. The owner asked for it on Dec 31 ("we do want to add the age check ... let all ages access the app with
their proper setups"). That is no yes to a deploy or to a live setting. This is a reading of the law, not legal advice.

**January 1, 2027: `TURN-ON.md` beside this is the newest, and wins where the two differ.** Since then 13 to 17 share one setup, a parent says yes from a link in the mail (no code, no account, no
owner's check), both groups may post if the parent allows it, and there is a filtered chat in the open rooms. The reasons and the other laws below still hold.

## Built

| Where | What |
| --- | --- |
| Server, `src/ages.js` | takes the store's age range, puts everybody in a group, and lets under-18s reach only a short list of routes. Whatever route is added later is closed to them until it is listed |
| Server, `src/young.js` | the only songs view under-18s get, their own songs, and the shelf that needs no account |
| Server, changed | sign-up (`auth.js`), the owner's age review, `userByHandle` (nobody can write to, invite, gift or call out an under-18), comments and judging on their songs, plain feeds |
| Website, `web/public/js/young.js` | a Deivox of three tabs for under-18s, the code for a parent, the parent's page, the owner's page, `/shelf`, posting for 16 and 17. Songs stop at their end |
| Demo town | `POST /demo/ages` switches it all on, `{"plain": true}` the plain feeds too |

It uses Codex's age bands, `account_age_signals` and age holds. There is no second system.

## Not built

1. **Android: only the asking is built.** On opening and after signing in, the app asks Google for the range, if the copy has Google's library in it and `/v1/features` says
   `ages.ask`, and sends the lower end alone: `StoreAge.kt`, `SocialSession.askAge`, `app/src/age`, `app/src/noage`. It keeps only when it asked, waits 30 days before asking
   again, and does nothing on an error. Still to do: (c) the under-18 screens, by `user.young` of `/v1/me`; (d) stopping after a song when `user.plain`; (e) the words for
   `kidshelf`, `unkidshelf`, `young_ok` and `young_no` in `TeamTools.kt`. **Until (c) is there, leave `AGE_SIGNAL` and `YOUNG_ACCOUNTS` off**: an old app would only show refusals.
   The "Are you 18 or older?" page still comes before the asking.
2. `PlayAge.kt` still asks "Are you 18 or older?" of the whole Play copy. It has to give way once a younger group opens.
3. `/privacy`, `/rules` and Google Play's Data safety form don't say any of this yet.
4. No way to move up at a birthday: a new signal from the same sign-in or the owner's review does it. A parent can't.
5. A browser test for the website part, in the manner of `web/test/family-pages-browser.js`.
6. Reporting a song on the shelf without an account.

## Settings, all off when missing

| Setting | Does |
| --- | --- |
| `AGE_SIGNAL = "true"` | takes what the store says. Under 18 closes the account, except for its songs, its settings and deleting it |
| `YOUNG_ACCOUNTS = "16_17"` or `"13_15,16_17"` | those groups may have accounts. Under 13 is ignored whatever is written |
| `KIDS_SHELF = "true"` | `/shelf` |
| `FEED_NEEDS_AGE = "true"` | the same feed for everybody and no next song by itself, until a store or the owner says 18. Applies to adults |

**Migration `0049_age_access.sql`** (renamed from 0048 when it was joined with Barvis's sound maps). It adds a column and three tables. It has to be applied before this
server goes up, also with everything off, because deleting an account and storing a signal name them. No code or test names the file.

## How it decides

- The younger of the typed birthday and the store's answer counts. Neither is kept, only the group.
- **An error, a missing signal or an odd one changes nothing for an adult.** The owner and Play's reviewer are never locked out.
- The signal comes through the app, so it can be forged. It is used to close at once. Opening again takes the same sign-in, or the owner's `adult_reviewed`, which settles it for good.
  After signing out and in, an adult who was marked wrongly needs the owner.
- 13 to 17: they make a code, an adult account types it in and says yes, **and the owner checks each one** before it opens. That a code was typed proves no parent.

## What each group may do

| | Under 13 | 13 to 15 | 16 and 17 | 18 and over | Unknown (accounts from before birthdays were asked) |
| --- | --- | --- | --- | --- | --- |
| Account | none | with a parent's yes | with a parent's yes | yes | keeps what it has |
| Studio on the device | yes | yes | yes | yes | yes |
| Songs | the shelf a person checked | the shelf | all not marked explicit | all | all |
| Posting | a parent's quiet page | a parent's quiet page | songs, once the parent switches it on; no pictures, words or names | yes | yes |
| Comments, chat, follows, collabs, crews | no | no | no | yes | yes |
| Links, public page | no | no | no | yes | yes |
| Buying, gifts | no | no | no | yes | yes |
| Radio, battles, contests, judging | no | no | no | yes | yes |
| Personal feed, next song by itself | no | no | no | yes, see below | yes, see below |
| What a parent does | runs the quiet page | yes with their own account, can take it back or delete it | the same, and decides on posting | | |

What isn't known is whether an artist forgot to mark a song explicit. For 16 and 17 that mark is all there is.

## The rules behind it

Read Dec 31, mostly through a fetch tool that summarises; compare the text itself before relying on a word. **C** confirmed on the page named, **R** our reading.

| Rule | |
| --- | --- |
| California AB 1043 as changed by AB 1856 ([text](https://legiscan.com/CA/text/AB1856/id/3458545)), from Jan 1, 2027 | **C** the app asks for the signal when downloaded and launched; copies downloaded before 2027 before July 1, 2027; what it says counts as known; up to $2,500 or $7,500 per affected child, Attorney General only; good faith protects from wrong signals. No exception found for adults-only or small apps. **R** adults-only sign-up alone doesn't meet it |
| California AB 1709 ([bill](https://calmatters.digitaldemocracy.org/bills/ca_202520260ab1709)), from Jan 1, 2027 | **C** no personal feed or autoplay under 16, whatever a parent says; age has to be checked by the signal before giving them, or else as SB 976 says; no size limit found; fines per affected minor. A [court refused to stop it](https://lawyer-monthly.com/2026/12/california-ab-1709-google-meta-tiktok-ruling/) (news report). **R** Hot, which moves down what somebody heard, and going on to the next song may count, for adults' accounts too. That is what `FEED_NEEDS_AGE` is for. The exposure is small while nobody under 18 can join |
| California SB 976 ([text](https://media.reclaimthenet.org/documents/2026/08/Yh5Hkwc7b4cU.pdf)) | **C** personal feeds for under 18 need a parent's verifiable yes; private by default. **R** met by giving under-18s no such feed and posting off by default. The state's rules on how to tell an age were still proposals where read |
| New York SAFE for Kids, from Jan 25, 2027 ([rule](https://ag.ny.gov/sites/default/files/2026-07/safe_for_kids_act_rule_text.pdf)) | **C** below 5 million monthly users, or below 20,000 minors, is exempt, unless minors are the main users |
| COPPA ([16 CFR 312](https://www.ecfr.gov/current/title-16/chapter-I/subchapter-C/part-312)) | **C** a child's voice is personal information; under 13 needs a parent's verifiable yes first, by listed methods. **R** the shelf collects nothing, so it stays clear of that. A typed code is not such a method, so no accounts under 13 |
| Texas SB 2420 ([Google's page](https://developer.android.com/distribute/age-appropriate-experiences/regional-protections)) | **C** Google verifies ages there and gives signals |
| Mississippi, Tennessee, Florida and others ([list](https://avpassociation.com/us-state-age-assurance-laws-for-social-media/), an industry group's) | a parent's yes for under 18 or 16, partly in court. **Not read at the source.** Read them before opening 13 to 17 |
| Google Play ([target audience](https://support.google.com/googleplay/android-developer/answer/9867159), [Families](https://support.google.com/googleplay/android-developer/answer/9893335)) | **C** a children's audience brings the Families policy; 9 to 12 shouldn't be able to deal with each other directly. The Play audience has to be changed before a younger group opens |

**Can't safely be opened yet:** under 13 with accounts or public songs, at all. 13 to 15 and 16 to 17, not until Android is done, the states' laws are read at their source, and
`/privacy` says it. The shelf and a parent's quiet page are the lightest in law.

The FTC's duty to take intimate pictures down within 48 hours of a request, also from people without an account, is still not built (`docs/family-pages/HANDOFF.md`).

## Google's age libraries and the GPL

- `com.google.android.play:age-signals` 0.0.6: **C** its [terms](https://developer.android.com/google/play/age-signals) limit what the answer may be used for and allow it only in apps updated by Google Play. **R** closed, with limits GPLv3 section 10 doesn't allow.
- `androidx.credentials.agesignals` 1.0.0-alpha01: **R** the first part is AndroidX, normally Apache 2.0, and fits. The part that gets the answer, `agesignals-provider-play-services`, works through Google Play services and most likely brings closed code. Without it there is no answer.
- **Neither licence file was read**: they are on `dl.google.com`, which this machine may not reach. Codex may be able to read the two `.pom` files. The first is now in the code (below), the second is not.

**The owner chose on Dec 31, 2026: add Google Play's library without asking PAW's author first.** So it is in the code, behind a switch of the build:

- `-PvaPlay=true -PvaAge=true` puts it in. No workflow that makes a file for people passes `vaAge`; the `[quick]` check only compiles it. The direct download never has it, so it asks nobody:
  the second library is the only way there, and it wasn't part of the choice.
- The GPL's limits begin when a copy is handed out, also to testers. **A copy with it in most likely goes against PAW's licence, and only PAW's author (Dirt-m) can allow it**, with TAP's
  author for the De-Esser and Tube Warmth. The owner's choice doesn't settle that for them. The billing library in the Play copy has the same problem already.
- The choice was about the code, not a yes to a release. Handing out a copy built with `vaAge` needs the owner's own yes at that time.
- Words for asking the author are in `docs/audit/RESEARCH.md`, section 1. Asking can still go on beside this.

## For California, what would have to be live, in order

1. The owner's yes to hand out a copy with Google's library in it. 2. Android (c) and (d), above. 3. The migration, then this server with `AGE_SIGNAL` on. 4. The new app, on Google Play and as the direct download.
`FEED_NEEDS_AGE` can go on by itself after 3, once Android honours `user.plain`.

## Tests

| | |
| --- | --- |
| `social/worker/test/ages.test.js` | 14 pass. One asks every address the server has as a waiting, a 13 to 15, a 16 to 17 and a posting account, and compares what opens |
| Whole server suite | 495 of 495, run here |
| Website's unit tests | 76 of 76, run here |
| `StoreAgeTest.kt` | 5 pass on GitHub: only when the server wants it, only the lower end, nothing kept of the answer, errors change nothing |
| Android builds | the ordinary copy, the Google Play copy and the one with `vaAge` all compile on GitHub |
| **Found by GitHub's browser run and fixed** | `aa5157b` drew a hidden second copy of the tab behind every page, for everybody (`been.current` in `app.js`). **Whoever joined `aa5157b` needs the commit after `c120163` too** |
| Not from this work | `UploadsTest.oneAfterTheOther` can fail by chance: it reads a list the test's server is still adding to |
| **Not tested** | the under-18 pages in any browser, a phone, a real answer from Google, the shrunk release build with `vaAge`, the migration on a copy of the live database |

## For Codex

Take the newest commit of this branch into `codex/deivox-one-app-2`, rename the migration to 0049, run the server's and the website's tests, then do "Not built" 1, 5 and 3 in that order.

## Codex continuation — Dec 31, 2026 (isolated, not approved for release)

Branch: `codex/youth-family-screens`, based on `edf75f4db443a99493400781235d181e2fb2c2fa`.
The original family-pages head `c087065c` is already in that integration ancestry; no old branch was merged or overwritten.
The earlier "Not built" list above is historical; this checkpoint supersedes items 1 and 5 only to the extent indicated below.

- Android implementation: restricted Songs / Studio / Me shell, waiting/closed/pending states, parent code, approved songs (New/Picked/Kept), manual single-track play, keep/report, own song download/delete, permission-gated 16–17 upload, adult guardian controls and owner approval, anonymous shelf, admin shelf review and audit words. Route allowlist and stopping on `user.plain` added. No new SDK or service. Android compilation and real-device behavior not yet verified.
- Browser: added a synthetic-account local-only regression for guest shelf, direct restricted routes, parent/owner approval, posting toggle and revocation. Chromium execution blocked locally by missing browser executable; isolated CI workflow included.
- Backend baseline and repeat: 546 passing; web repeat: 82 passing, 4 skipped (including the new consent parity test). Synthetic browser fixture API approval/permission/revocation sequence passed; browser UI itself did not run. No server, migration, live configuration or published policy changed.
- Still required: run isolated CI (including JVM tests), test Android on a real phone with age states/guardian permission changes, check offline start and local Studio, verify no autoplay or playback receipts, check actual Play age signal and legal/SDK distribution approval. The existing Play adult gate deliberately remains.
- Review before activation: parent relationships must remain discoverable for revocation/deletion even if youth flags are turned off (current GET /v1/parent returns an empty list when off); audit direct audio access vs blocked-account filtering; add anonymous shelf reporting. A guardian code alone is not proof of legal guardianship.
- Policy draft requirements (not publication): review retained data, account eligibility, guardian verification/revocation/deletion, youth voice/audio and moderation, public posting, shelf privacy and limits, reporting and age correction, no behavioral feed or autoplay, and Play target audience/Data safety disclosures. Do not claim legal compliance or enable children until independent review and owner approval.

All six family/youth feature flags remain unchanged/off; no production migration, deployment, release, or merge. Beta 6 is not touched.


## Beta 7 candidate checkpoint — Dec 31, 2026

Integrated into `codex/beta7-candidate` from Beta 6 a64e8e70. Flags remain off, no under-13 accounts, no live migration, no vaAge build. This checkpoint supersedes the previous readiness notes only for code changes, not validation.

- Fixed the startup redirect that hid the guardian page for signed-in youth (run 53032277888). Restricted direct routes also return to the youth Songs screen; the original browser expectations are retained and a collaboration deep-link case is added.
- Existing guardians can discover relationships and revoke/delete with flags off; new claims, approvals and posting permission stay closed for disabled groups. Direct audio and save enforce blocking; the anonymous shelf has a fixed-content report action. Local Studio remains available, cloud collaboration is unavailable to youth.
- Android screens and plain playback remain merged. Keep the Play adult gate as long as younger groups are disabled. Build without vaAge. The browser and device checks must pass before activation.
- No date of birth is retained; automatic birthday transition cannot be safely implemented from an age band alone. Keep fresh same-sign-in signals and owner review as the correction/transition mechanism. Do not collect birth dates or documents for this candidate.
- Draft disclosures and owner review checklist: [POLICY-DRAFT.md](POLICY-DRAFT.md). Actual legal review, Play Data safety submission, real Play age response, guardian verification, physical phone and offline/accessibility testing remain approval or device-dependent. Do not enable anything based on this checkpoint.
- Migration 0049 is existing; next new migration number is 0050. No new migration added or applied.
