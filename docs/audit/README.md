# Production readiness audit C-001: handoff

An independent audit for production and Google Play, 2026-12-29 (UTC). Application code was read, not changed. Nothing was deployed or published, and no live data was changed.

**Verdict:** not fit for a public release yet. No P0. Eleven P1 stand in the way, most of them small. A closed test with invited people can go on.
The sound, saving and storage parts are in good shape; the gaps are in looking after people (pictures, reports, privacy, rules) and in Google's paperwork.

## The fixes, C-009 (2026-12-29)

Branch `claude/production-readiness-fixes`. It starts at the audit's head `26dff13`, which is `018334b` (`codex/desktop-web-polish`, the newest line with everything in it) and these notes. `codex/chat-emoji` was left out because
it is one unfinished feature beside that line; a trial merge had no conflicts and all server tests passed. So did one with the newer `codex/p0-006-publication-readiness` (2369277). Nothing is deployed. What is done is at the top of the ledger.

| Group | Commits |
| --- | --- |
| A, privacy and pictures | `0c1c889`, `7609cab`; the child safety design in `f17e690` |
| B, Leagues and Battle Radio | `aa07ca7` |
| C, takes | `491b94c` (the test that shows it), `d26354a` (the fix) |
| D, research | `f17e690` ([RESEARCH.md](RESEARCH.md)) |

### Going live, on the owner's yes

One release together with Codex's server work is better than several. In this order, because the new server fails on the old database and the old server runs on the new one:

1. Merge, run the whole suite, and run `tools/rehearsal/rehearse.mjs` against the commit that is live (how: at its top).
2. Write down the time, for Cloudflare's history of the database: `npx wrangler d1 time-travel info deivox-social`.
3. Database, from `social/worker`: `npx wrangler d1 migrations apply deivox-social --remote`. It has to list 0028 and 0030, and 0029, 0031 and 0032 if Codex's work is in. The rehearsal then has to accept the rules for its people before they post.
4. Server: `npx wrangler deploy --dry-run` and compare its variables with the live ones, then `npx wrangler deploy`. **Don't** repeat the step with `AUTH_PEPPER` from `social/worker/README.md`: a new one would shut everybody out.
5. `node test/routes.js https://<the server>` has to find every route.
6. Website, as `web/README.md` says. Then read both Workers' `invocation_logs`: `false`.
7. Only then an app from this line.

Back: the server's and the site's version before (`npx wrangler rollback`). The database can stay as it is; the old server runs on it.

### Decisions for the owner

| Decision | Suggested |
| --- | --- |
| Put the fixes, Leagues and Battle Radio live, in the order above | yes, as one release with Codex |
| Build the child safety design (its section 7 has the smaller choices), and register with NCMEC | yes, before anyone can join without an invite |
| A Play copy that sells nothing for now | yes; and ask PAW's author for a written permission meanwhile |
| Ask for the age signal in the app | yes, with Codex, since it most likely applies from January 1, 2027 |
| PR-033, the scramble of sign-in addresses | yes, Codex, with their next server change |

| File | What it holds |
| --- | --- |
| [LEDGER.md](LEDGER.md) | 35 findings, P0 to P3, each with place, evidence, fix and test, and what is done |
| [EVIDENCE.md](EVIDENCE.md) | what was checked and held up, test runs, Google's pages, what wasn't checked |
| [HANDOFF-PHONE-TEST.md](HANDOFF-PHONE-TEST.md) | 16 things only a real phone can show |
| [probes/wanted.test.mjs](probes/wanted.test.mjs) | tests that fail today and pass once PR-003, 005 and 021 are done |
| [CHILD-SAFETY-DESIGN.md](CHILD-SAFETY-DESIGN.md) | PR-003: reports, evidence, who may open it and for how long; a design |
| [RESEARCH.md](RESEARCH.md) | the licence and Google's payments, a Play copy that sells nothing, California's age rule |

## Commits audited

| What | Commit | How it was established |
| --- | --- | --- |
| Android app people have (beta 4, code 30) | `4b7fb89` | `versionCode` in `app/build.gradle.kts`, draft release `deivox-v0.1.0-beta.4` |
| Social server that is live | `4b7fb89` | Cloudflare's copy of 20 source files has the same git hashes; migrations up to 0027 |
| Website that is live | `a67980f` | `SITE` of the Worker `deivox` is `e12d347`, "built from a67980f" |
| Newest code, not live | `018334b` (`codex/desktop-web-polish`) | contains all of the above; this branch starts there |

`claude/play-beta` (`2aadfce`) isn't in the newest line and holds the Google Play forms and store text (PR-009).

`claude/production-readiness-fixes-check` was only for a test run and holds nothing of its own; it can be deleted.

## Order of work

As the audit wrote it; PR-001, 002, 012, 019, 027 and 032 are done since.

1. **Today, no release needed:** PR-001 (log setting), PR-012 (so the next upload doesn't undo things).
2. **Before the next server upload:** PR-019, then PR-011 in its order: database, server, website, and only then an app from this line.
3. **Server and app, one branch:** PR-002, PR-003, PR-021, PR-020.
4. **With Codex:** PR-004, PR-005, PR-014 together with Google sign-in.
5. **The Play copy:** PR-006, PR-013, PR-022, PR-015, then PR-009 last, so that the forms describe what is really in it.
6. **The owner:** PR-007 on a phone, PR-008, PR-010, PR-023 in Play Console.
7. PR-024 and PR-032 before the next release build, so that a red run means something. PR-016, 017, 018, 025 before more than a few hundred people. P3 along the way.

## For Codex

- **PR-033, new:** the address of a sign-in try is scrambled without `AUTH_PEPPER` (`auth.js:164`, and `authLimits.js` on your branch).
- **Migrations:** 0030 is this branch's, 0031 and 0032 yours; the next is 0033.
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
