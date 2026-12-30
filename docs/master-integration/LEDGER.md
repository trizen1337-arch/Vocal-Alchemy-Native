# DX-MASTER-INTEGRATION-002 · execution ledger

Whoever picks this up: read this file first, then the branch of the last finished phase. It says what is done, on which commit it was shown, and what is next. Nothing here is live, merged into `release/beta5` or into the integration branch.

Three words are kept apart everywhere below.

- **Ran**: ran and passed on the commit named.
- **Played**: ran against a stand-in (a mocked provider, the demo town, an emulator, a fake microphone).
- **Needs**: a real phone, PC, provider or listener. Not claimed.

## Branches

Every phase starts where the one before it ended, so the last branch holds all of them.

| Phase | Assignment | Branch | State |
| --- | --- | --- | --- |
| 1 | DX-CLOSEOUT-001 | `claude/deivox-web-dx-closeout` | done, see below |
| 2 | DX-STUDIO-UX-001 | `claude/deivox-web-dx-studio` | next |
| 3 | DX-BEAT-SPEC-001 | `claude/deivox-web-dx-beat` | pending |
| 4 | DX-BEAT-V2-001 | `claude/deivox-web-dx-beat` | pending |
| 5 | DX-RECOVERY-002 | `claude/deivox-web-dx-consolidation` | waits for DeepSeek's ledger where it needs it |
| 6 | DX-INTEGRATION-AUDIT-001 | `claude/deivox-web-dx-consolidation` | pending |
| 7 | DX-RELEASE-VERIFY-001 | `claude/deivox-web-dx-consolidation` | pending |

The names start with `claude/deivox-web` because the website's and the studio's checks only run on such branches. Never put `[site]`, `[live]` or `[release]` in a commit message here: the first one hands files to the live site's branch.

## Phase 1 · DX-CLOSEOUT-001

Base: `codex/enrollment-referrals` da355f5, which stands on `integration/deivox-release-consolidation` 461097e.

### What was recovered

| System | Where it is | Evidence on that commit |
| --- | --- | --- |
| Judging, BARVIS V2 feedback, rewards, enrollment, referrals | da355f5. This is the candidate reported with 392 Worker tests | 392 of 392 Worker tests, run again here on da355f5. Before it, 461097e has 383 |
| Editorial permissions, permanent recognition, spotlight, enhanced credits | 25504ad, 8c83c6b, 0b0c867, 7feea48, all in 461097e | in the 383 above |
| Account continuity (handle, verified email, Google on one account) | 941e3e7, in 461097e | in the 383 above |
| DX-AUTH-VERIFY-001 at `1276e12` | **not on GitHub**: not in any of 111 branches, no pull request refs, and GitHub's own commit lookup answers "No commit found". Not in Google Drive or past Claude sessions either | none. Its scope was verified again from the code, below |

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

## Runs

| Commit | What | Result |
| --- | --- | --- |
| 89911f7 (claude/deivox-web-dx-closeout) | Social backend checks 52852141085 | pass, 396 of 396 Worker tests |
| 89911f7 | Website checks 52852141047: tests, studio build, look and tour in WebKit and Chromium | pass |
| 89911f7 | Core loop checks 52852140901: build, JVM and Compose tests, emulator | pass |
| 6019d41 (claude/deivox-web-dx-studio) | Website checks 52852632610: the same | pass |
| 6019d41 | Core loop checks 52852632700: emulator | pass; the JVM and Compose job was still running when this was written |

## Waiting for others (his word of 30 December, 22:40 UTC)

- `opencode/web-001-beta5-metadata` 2f9a285 (DeepSeek, pushed Dec 30 23:04 UTC; one commit on the older `opencode/profile-image-editor`): `get.json`, `get-windows.json` and `get.js` are identical to the integration branch; `beta-publication-check.mjs` and its test are identical to `codex/beta5-distribution`; `downloads.test.js` conflicts and `web.yml` would undo newer lines. In Phase 6 take the publication check and its test, not the branch.
- Codex's sign-in commit 1276e12: he recovers it. Reconcile in Phase 6.
- DeepSeek's recovery ledger (DX-RECOVERY-001): investigation done, the ledger comes later. **DeepSeek is recovering the Smart Input reliability harness: nobody
  here touches that.**
