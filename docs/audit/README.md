# Production readiness audit C-001: handoff

An independent audit for production and Google Play, 2026-12-29 (UTC). Application code was read, not changed. Nothing was deployed or published, and no live data was changed.

**Verdict:** not fit for a public release yet. No P0. Eleven P1 stand in the way, most of them small. A closed test with invited people can go on.
The sound, saving and storage parts are in good shape; the gaps are in looking after people (pictures, reports, privacy, rules) and in Google's paperwork.

| File | What it holds |
| --- | --- |
| [LEDGER.md](LEDGER.md) | 32 findings, P0 to P3, each with place, evidence, fix and test |
| [EVIDENCE.md](EVIDENCE.md) | what was checked and held up, test runs, Google's pages, what wasn't checked |
| [HANDOFF-PHONE-TEST.md](HANDOFF-PHONE-TEST.md) | 16 things only a real phone can show |
| [probes/wanted.test.mjs](probes/wanted.test.mjs) | tests that fail today and pass once PR-002, 003, 005, 019 and 021 are done |

## Commits audited

| What | Commit | How it was established |
| --- | --- | --- |
| Android app people have (beta 4, code 30) | `4b7fb89` | `versionCode` in `app/build.gradle.kts`, draft release `deivox-v0.1.0-beta.4` |
| Social server that is live | `4b7fb89` | Cloudflare's copy of 20 source files has the same git hashes; migrations up to 0027 |
| Website that is live | `a67980f` | `SITE` of the Worker `deivox` is `e12d347`, "built from a67980f" |
| Newest code, not live | `018334b` (`codex/desktop-web-polish`) | contains all of the above; this branch starts there |

`claude/play-beta` (`2aadfce`) isn't in the newest line and holds the Google Play forms and store text (PR-009).

## Order of work

1. **Today, no release needed:** PR-001 (log setting), PR-012 (so the next upload doesn't undo things).
2. **Before the next server upload:** PR-019, then PR-011 in its order: database, server, website, and only then an app from this line.
3. **Server and app, one branch:** PR-002, PR-003, PR-021, PR-020.
4. **With Codex:** PR-004, PR-005, PR-014 together with Google sign-in.
5. **The Play copy:** PR-006, PR-013, PR-022, PR-015, then PR-009 last, so that the forms describe what is really in it.
6. **The owner:** PR-007 on a phone, PR-008, PR-010, PR-023 in Play Console.
7. PR-024 and PR-032 before the next release build, so that a red run means something. PR-016, 017, 018, 025 before more than a few hundred people. P3 along the way.

## For Codex

These touch Google sign-in, beta enrollment or website onboarding. This audit changed nothing there.

- **PR-004:** who shares a limit on wrong tries. Google sign-in should not share those counts.
- **PR-005:** the acceptance of the rules has to be asked for in every way of joining, Google's included.
- **PR-008:** the reviewers' account and opening sign-ups. **PR-010:** where an age signal would be asked for.
- **PR-009:** with Google sign-in, `/privacy` and the Data safety form have to name the email address and the account number.
- **PR-014:** a reset by the team when someone has two-step or only signs in with Google.
- **Seen in passing:** `web/public/get.json` still offers beta 2, while beta 4 is out.

## Needs the owner's yes or hand

Any deploy; the log setting on Cloudflare; which way out for PR-006; Play Console; filing with NCMEC; a copyright agent; the phone test. Google's declarations are the owner's to make.

## Covered and left

Covered: all twelve areas of the assignment, on the commits above. Left: what "Not checked" in `EVIDENCE.md` lists. To carry on: read this page and the ledger, `git diff 018334b..HEAD` for the files an entry names,
fix, move its probe into the real tests, and write "done in <commit>" on the entry.

A push to this branch that changes code or this branch's workflows starts the full Android suite; put `[skip ci]` in the message when only these notes change.
