# Production readiness audit C-001: handoff

Started 2026-12-29 (UTC). Independent audit for production and Google Play. Application code was read, not changed.
The findings are in `LEDGER.md`, what was checked and passed is in `EVIDENCE.md`. Both are filled in area by area.

## Commits audited

| What | Commit | How it was established |
| --- | --- | --- |
| Android app people have (beta 4, code 30) | `4b7fb89` | `versionCode` in `app/build.gradle.kts`, draft release `deivox-v0.1.0-beta.4` |
| Social server that is live | `4b7fb89` | Cloudflare's copy of 20 source files has the same git hashes; migrations up to 0027 |
| Website that is live | `a67980f` | `SITE` of the Worker `deivox` is `e12d347`, "built from a67980f" |
| Newest code, not live | `018334b` (`codex/desktop-web-polish`) | contains all of the above; this branch starts there |

## State

In progress.
