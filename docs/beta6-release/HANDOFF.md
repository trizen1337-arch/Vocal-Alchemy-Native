# Beta 6: the release, and where it stands

The owner approved it on Dec 31, 2026: production first (server, website, open sign-up), then the downloads. Branch
`integration/deivox-release-consolidation` = `claude/deivox-web-dx-everything` edf75f4d + `claude/barvis-suggestions` b705062e
+ version 0.1.0-beta.6 (code 32). **State is kept at the bottom of this page.**

## Live before (roll back to these)
- Server Worker `deivox-social`: version `c895b6b6-761d-4371-87a3-eeb169dc093b` (code 71af4dbc). Database at migration 0037.
- Website Worker `deivox`: version `82f02bf2-2af1-4b6b-a78e-c9ff6b1327eb`, `SITE` = 930516b4c10ed629c082327fbc2c30b7a22c22e0.
- Bindings and secrets of the server: AUTH_PEPPER, STRIPE_KEY, STRIPE_WEBHOOK_SECRET stay (`keep_bindings: ["secret_text"]`).

## Going back
1. Server: `POST /accounts/<id>/workers/scripts/deivox-social/deployments` with `{"strategy":"percentage","versions":[{"version_id":"c895b6b6-...","percentage":100}]}`. It runs on the new database (rehearsed).
2. Website: the same on `deivox` with `82f02bf2-...`, and write the old SITE commit into the bucket's `current` (its files stay in the bucket as one of the two before).
3. The database needs no going back: 0038 to 0049 only add. For data loss alone: D1 Time Travel to the bookmark noted below.

## Off, and stays off
BARVIS_LEADS, BARVIS_IDEAS, AGE_SIGNAL, YOUNG_ACCOUNTS, KIDS_SHELF, FEED_NEEDS_AGE, family pages, safety desk, rewards.

## Left out, for Codex
- **Mic fix** `codex/android-mic-lifecycle-fix` c8841435: the earlier try on this code (a663d600, run 52862333015) didn't compile for the website and Windows studio, which share
  `SongController.kt`; the new one was never built there. `calibratesAndThenRecords` also fails now and then without the fix (7ca0b4b6, 33be9608, 7a03d507), so
  that test alone doesn't say the fix is wrong. It needs a website build and a real USB microphone.
- **Google's age code** (`vaAge`): in no file for people. PAW's licence is its author's to loosen, and they haven't answered. The release build stops if it is in there.
- **The under-18 screens on Android**: `docs/age-access/HANDOFF.md`, "Not built". Until they are there the age check stays off and sign-up is 18 and over.

## State
- [x] CI on 1c918fce: server 53024736738, website and Windows 53024736807, signed APK and AAB with all JVM tests 53024736772. Core loop 53024736749: `UploadsTest.oneAfterTheOther` slipped (the known race in the test itself), the same tests passed in 53024736772.
- [x] Backup in the private bucket `deivox-backup-beta6`: `db/deivox-social-0037.json` (19:58:11 UTC, 100 tables) and `media/` (182 files, prints match). D1 bookmark before the migrations: `000000a9-00000ca8-00005152-990d04f92f4f71be16f26eba86e794a9`.
- [ ] Site 1606902dd10597ded0225727a91c315921bef184 is part-copied, with the schedule of `deivox` off until the server is up. If this stops here: nothing live has changed; put the schedule `* * * * *` back only after the migrations and the server.
- [ ] Migrations 0038 to 0049, server (`server.json` of that site), website
- [ ] Open sign-up, Google sign-in
- [ ] Downloads
