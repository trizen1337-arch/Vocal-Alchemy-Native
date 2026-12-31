# Safety desk and family pages: plan and handoff

Read this first if you pick the work up. It is kept current after every step; "Where it stands" is the truth, the rest is the plan.

Branch: `claude/deivox-web-family-pages`, started from `claude/deivox-web-dx-consolidation` at fc4964a.
The owner's word: "Build it" (Dec 30, 2026), to "Should I build the safety desk and the parent's page, switched off?"

## Rules that hold

- Everything here is **off** unless its flag is set. Nothing goes live, no migration is applied, no bucket or key is made without the owner's yes.
- Sign-up stays 18 and over. No account for anybody under 18, and nothing in the data says that a page is about a child.
- Don't push to `claude/deivox-web-dx-*` or `claude/deivox-web-next-update`: other agents own those. Leave the Smart Input harness alone.
- Never put `[site]`, `[live]` or `[release]` in a commit message: they start things. No pull request unless the owner asks.

## Where it stands

The owner said "Go ahead and finish this but keep off" on Dec 31, 2026, 00:38 UTC. Everything below is built and switched off.

| Step | State |
| --- | --- |
| 0. This plan | written |
| 1. Safety desk, server | **built, tests pass** (`src/safety.js`, migration 0043, `test/safety.test.js`; the key half in `web/public/js/hold.js`) |
| 2. Family pages, server | **built, tests pass** (`src/quiet.js`, migration 0044, `test/quiet.test.js`) |
| 3. Both on the website | **built, tests pass** (`web/public/js/quiet.js`, `desk.js`, `hold.js`); browser test `web/test/family-pages-browser.js`, run by the website checks: see "Runs" |
| 4. Android | **built**, see "Runs" (`QuietScreens.kt`, the reason in `Actions.kt`, tests in `SocialScreens.kt`; `web/test/same.test.js` holds its words against the website's) |

## What it is

**Safety desk** (flag `SAFETY_DESK`): the design in `docs/audit/CHILD-SAFETY-DESIGN.md`. A report reason of its own hides a thing at the first
report, an encrypted copy goes into a separate store, and only the owner can open and decide it.

**Family pages** (flag `FAMILY_PAGES`, and it needs the safety desk on as well): a grown-up with an account posts songs to a page that only people
with its link can open. No comments, no messages, no follows, no links out. Called a *quiet page* in the code, because any artist may have one
and it never says why.

### Decisions, and why

1. **Quiet songs live in tables of their own**, not in `tracks`. Some thirty files read `tracks`; a flag there would leak at the first query that
   forgets it. In a table of their own they can't turn up in feeds, radio, judging, charts, search or profiles.
2. **The copy into the store is made when the report comes in**, not when the owner decides. In between, the person could delete the account.
   The original stays hidden where it is until the owner decides, because the server can't read its own locked copy back.
3. **Locked with the owner's public key.** The private key is never on Cloudflare or GitHub. The owner's browser opens the copy.
4. **Any report about a quiet song pauses its whole page** until the team has looked.
5. **Library beats only** as the way to work together in this round. Verses from other artists come later and need the lawyer's answer first.

## The safety desk, as built

- On only when `SAFETY_DESK = "true"`, the R2 bucket is bound as `HOLD` and `HOLD_PUBLIC_KEY` holds the owner's public key (base64 SPKI). Miss one and
  the reason isn't offered and `GET /v1/features` says `safety: false`.
- `POST /v1/reports` with `reason: "child_safety"` writes the report, hides the thing, opens a hold, locks a copy away and tells the owner.
- `GET /v1/safety/holds`, `GET /v1/safety/holds/:id`, `GET /v1/safety/holds/:id/items/:kind`, `POST /v1/safety/holds/:id` with
  `{do: "report", reportNo}`, `{do: "release", misuse?}` or `{do: "keep", until}`. Owner only, two-step sign-in on, password typed in the last 10 minutes.
- What is held answers 404 for songs and beats, and 403 `with_owner` in the team's tools. The reports list shows one row with nothing in it.
- The ten-minute housekeeping finishes copies that failed, reminds the owner daily, and empties a hold when its year is over.

Known limits: nobody can decide about the owner's own things but the owner. While an unproven report from a new account is open, the thing stays up and only the
owner can act on it. The Android app shows the owner's notice as an ordinary "reports" line.

## Family pages, as built

- On only when `FAMILY_PAGES = "true"` and the safety desk is on. `GET /v1/features` says `quiet: true` then.
- The owner lets people in by hand: `POST /v1/admin/quiet {handle, on}`, at most 25 (`RULES.quiet`). Each has up to 3 pages of 30 songs, 5 new songs a day.
- `GET /v1/quiet` is everything somebody has. Making a page or a song, renaming and a new link take the password typed in the last 10 minutes.
  Posting takes `agreed: true`. Names with links, @names or phone numbers are refused. Covers are drawn (`GET /v1/looks/0` to `7`), so no photo goes up.
- `/q/<key>` is the page: songs, a player and "Something's wrong with this". It names no account, tells search engines to stay away, and the title a chat shows
  for the link is only "Deivox". A plain play count is all that is kept about listening.
- One report by the link closes the page. An ordinary one goes to the team, who may then listen; "Put it back" opens the page again. A safety one goes to the desk.
- Deleting a song, a page or the account deletes at once and for good, also with the flags off.

Not built, on purpose: showing quiet songs to everybody, reactions, verses between artists, kids' own accounts. A word filter for titles isn't there either.
An account from before birthdays were asked counts as a grown-up here, because the owner lets each one in by hand.

## On the website

| Where | What |
| --- | --- |
| Settings, "Quiet pages" | only for people who were let in; `/quiet`, `/quiet/:id`, `/quiet-song/:id` |
| The team, "Safety desk" | the owner only. While it is off it explains itself and makes the key pair; `/safety`, `/safety/:id` |
| The team, "Quiet pages" | the owner only: who may have one; `/quiet-people` |
| Report, first line | "Sexual, and about someone under 18", only while the desk is on |

The Android app has the same, but for the desk: Settings and The team, both "Quiet pages"; the first line of a report; and songs come straight from the studio's mixes.
An app from before this shows none of it.

The owner's key file is read in the browser and never sent. For trying it: `node web/test/serve.js 8788 --quiet` has both switched on in the demo town.

## Taking it into the main line

1. Merge `claude/deivox-web-family-pages`. On Dec 31 it merged without a conflict with `claude/deivox-web-dx-consolidation` 96516ec and `claude/deivox-web-next-update` 50865ed. It touches `index.js`, `moderation.js`, `team.js`, `tracks.js`, `beats.js`, `profile.js`, `pages.js`, `share.js`,
   `settle.js`, `rules.js` with a few lines each; the rest is new files.
2. **Migration numbers.** 0043 and 0044 follow 0042 of the branch it started from. If another branch took those numbers, renumber these two; they only add tables.
3. The server asks the `holds` table even with the flags off, so what is held stays held if the desk is switched off again. **Both migrations have to be
   applied before this server goes up**, also while everything is off.
4. The website asks for `/v1/features` and `/v1/quiet`. A server without them answers 404 and the website shows nothing, so either may go up first.
5. `web/wrangler.jsonc` sends `/q/*` to the Worker, and the service worker leaves it alone.

## Switching it on (each step needs the owner's yes)

1. Owner: two-step sign-in on; "Make my keys" on the safety desk's page; the file put away safely, twice.
2. Create the R2 bucket `deivox-hold`, bind it as `HOLD` in `social/worker/wrangler.toml`, set `HOLD_PUBLIC_KEY` and `SAFETY_DESK = "true"`. Not to the website's Worker.
3. Try one report from a test account on a harmless song, open it with the key, put it back.
4. Only then `FAMILY_PAGES = "true"`, and let in one family.

## What the second research says about this (DX-YOUTH-LEGAL-002, Dec 30, 2026)

Read on Dec 31. It is research, not a lawyer's word. In short, and in our words:

- **It fits what is built.** For under 13 it allows, at most, private sharing that a guardian approves, and advises against a public page. That is the quiet page by link.
  It weighs only accounts a guardian manages for a child. Songs that a grown-up posts from an account of their own, as here, it doesn't look at, so that stays the first
  question for the lawyer.
- **Showing quiet songs to everybody looks further off**: it counts making a child's voice public as giving it away. Don't start on it without the lawyer's answer.
- **The desk is on its list for the adult app too**, before Deivox opens to the public: hide at a report, report it, keep it a year, few people with access. It calls
  this design good and asks for one more thing: a written procedure for looking, agreed with a lawyer. Do that before `SAFETY_DESK` is switched on.
- **Two things for the adult app that this branch doesn't do**: asking the app stores for an age signal (Texas now, California from January 1, 2027), and a way for anyone,
  with or without an account, to have intimate pictures taken down within 48 hours. `/takedown` has an address to write to, no form, no clock and no search for copies.
- Whoever listens by link needs no account and nothing is kept about them, which keeps this clear of most of what it lists for accounts.

## Not done

- **Android** opens the safety desk on the website and has no screen of its own for a case: that takes the owner's key file, which has no business on a phone.
  Not tried on a real phone.
- A list of words titles may not have, reactions on quiet pages, verses between artists, showing songs to everybody.
- `docs/audit/probes/wanted.test.mjs`: its first PR-003 line needs the desk switched on in its world. Its second asks to keep things removed for the reason
  "sexual" as well; the desk keeps only what was reported as about someone under 18, so that one stays open.
- Nobody but its writer has reviewed the code, and a lawyer hasn't seen the pages or the words a parent agrees to.

## Prompt for the next agent

> Read docs/family-pages/HANDOFF.md on claude/deivox-web-family-pages first. Check "Where it stands" against the code, run `npm test` in social/worker and in web,
> then ask the owner which of these he wants next: a review of the code, a try on a real phone, or the steps under "What only the owner can do". Keep every flag off, put nothing live, apply no migration, and update that file after each step.

## Order

1. Safety desk on the server: migration, `src/safety.js`, the reason, hiding, the locked store, the owner's decisions, reminders, the yearly sweep, tests.
2. Family pages on the server: migration, `src/quiet.js`, invitation by the owner, page, songs, link, pause, account deletion, tests.
3. The website: the reason in the report sheet, the owner's desk, the parent's page.
4. Later, each with its own yes: Android, songs to everybody on Deivox, verses from other artists, accounts for 16 and 17.

## What only the owner can do

- Say yes to putting any of it live.
- Make the key pair and keep the private half (the desk's screen does it in the browser).
- Create the R2 bucket `deivox-hold` and say yes to the two migrations.
- Write to `ESPteam@ncmec.org` to be registered for reporting.
- Get a lawyer's answer before any quiet song is shown to everybody. The questions are in the owner's plan document.

## Runs

| Commit | What | Result |
| --- | --- | --- |
| 89f53e2 | Worker tests here, twice | 427 of 427 once; once 426, with `fits.test.js` "three people, each with a song to hear" failing. Alone it passed 30 of 30. The cause wasn't found |
| 89f53e2 | Social backend checks 52864699941 | pass |
| a047036 | Worker tests here | 427 of 427 |
| 89f53e2 | Website checks 52864699914: web tests, studio, pictures | pass |
| 89f53e2 | The same run, `family-pages-browser.js` | WebKit passed; Chromium failed at the last step, because the report list was drawn before it was known what is on. Fixed in 7b14163 |
| 7b14163 | Website checks 52872332673: `family-pages-browser.js` in Chromium and WebKit | pass |
| 7b14163 + Android, on `claude/family-pages-android` (a scratch branch, can go) | Core loop checks 52872629476: both apps compile, every social screen drawn | pass |
| 5ed71bc | Website checks 52873098164 | **failed**: `same.test.js` found the app's words for the desk differed from the website's. Fixed in 7a03d50 |
| 7a03d50 | Website checks: tests, studio, pictures, `family-pages-browser.js` in both browsers | pass |
| 7a03d50 | Core loop checks 52874311098, `build`: both apps, all JVM and screen tests | pass |
| 7a03d50 | The same run, `emulator`: 23 tests | 22 pass, **1 failed**: `SmartInputOnPhoneTest.calibratesAndThenRecords`, line 123, "Sing or play now" not on the screen within 5 seconds. That is the recorder's input panel; this branch changes only `social/` in the app. It passed on 8d29f3b. The commit with this line runs it once more, with the same app code |
| eb2c951 | Core loop checks 52878353393: `build` | pass |
| eb2c951 | The same run, `emulator` | 22 of 23 again, another one failed: `SmartInputOnPhoneTest.appSettingsOffersCalibration` (line 179). The one from the run before passed. So each of the 23 has passed on this app code, never all in one run. `claude/deivox-web-dx-consolidation` d8b6997, without this branch, lost one of 23 as well (`RealSessionTest.aWholeVocalSession`, timed out). It looks like a slow emulator, but the cause wasn't looked for |

## Dec 31 continuation (Codex)

Original family pages and safety desk are already ancestors of the integration baseline `edf75f4`.
The isolated `codex/youth-family-screens` branch continues the later age-access implementation rather than duplicating the family-pages work.
See `docs/age-access/HANDOFF.md` for exact scope, test gaps, guardian/owner controls, and policy review requirements. All flags remain off. No migration, release, merge or deployment.


## Beta 7 candidate checkpoint — Dec 31, 2026

Youth screen branch integrated; see ../age-access/HANDOFF.md and POLICY-DRAFT.md. Existing family/safety flags remain off. No under-13 accounts or production policy changes. Unimplemented external safety/legal requirements are not waived by candidate integration. No production action or real data was used.
