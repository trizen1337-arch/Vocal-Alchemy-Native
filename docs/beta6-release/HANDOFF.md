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
- [x] Live since 19:58:55 UTC: migrations 0038 to 0049 (users, songs, sessions, credits and comments the same before and after, no broken references), server of 1c918fce, now version `f54c0b59-ad7a-4593-8e1d-0221679c5732`.
- [x] Website: site `1606902dd10597ded0225727a91c315921bef184`, Worker version `df0272e9-3672-419f-9497-2f3589049183`.
- [x] Open sign-up since 21:34 UTC (`OPEN_SIGNUPS = "true"`, 18 and over, codes still work, limits per address). Joining without a code, under 18 and bad codes refused, signing in, recovery and deleting were played on the test server with this same server code. Nobody has joined the live one that way yet. The owner's own way to close it: Me > The team > Enrollment and referrals, where referral codes are also switched on.
- [ ] Google sign-in: off. No client is set up anywhere for Deivox. The server needs the secrets `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `GOOGLE_REDIRECT_URI` = `https://deivox.risingsunresell.workers.dev/v1/google/callback`, entered by the owner. Referral codes need it too.
- [x] Downloads: the owner published `deivox-v0.1.0-beta.6` on Dec 31, 21:43 UTC. Fetched signed out: both files answer and match the prints below.
  - APK `657a62e800a11bd3606f0da0568778aa666a01fe0f50f96f7e5f5b6e0abf8e76`, 104,897,372 bytes, `com.deivox` 32, signed C1:85:F7...
  - Windows `900dd4e923c6816ce374fd9402153e18e641e7dba09cfb1f32d3ee8ee7c683a2`, 202,985,794 bytes, **not signed**; the packaged file started and kept a project on GitHub's Windows.
- [x] Download page: Beta 6 since 21:44 UTC, Android and Windows, from the two files below in the bucket `deivox-site`. The site brought the APK over and checked it. To go back: put Beta 5's `app/get.json` (at the end of this page) back and delete `app/get-windows.json`; the site then fetches Beta 5's APK again by itself.
- [ ] Then the owner's notice in the app: Me > The team > Tell people of a new version, code 32, name Beta 6, link https://deivox.risingsunresell.workers.dev/get
- [ ] Google Play: `GOOGLE-PLAY.md` beside this page.

`app/get.json`

    {"name":"Beta 6","version":"0.1.0-beta.6","file":"Deivox-beta-6.apk","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.6/Deivox-0.1.0-beta.6.apk","bytes":104897372,"sha256":"657a62e800a11bd3606f0da0568778aa666a01fe0f50f96f7e5f5b6e0abf8e76"}

`app/get-windows.json`

    {"name":"Beta 6","arch":"x64","file":"Deivox-Windows-x64.exe","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.6/Deivox-Windows-x64.exe","bytes":202985794,"sha256":"900dd4e923c6816ce374fd9402153e18e641e7dba09cfb1f32d3ee8ee7c683a2","checksumFile":"SHA256SUMS","signed":false}

## Google sign-in, for the owner
1. Google Cloud console > APIs & Services > Credentials > Create credentials > OAuth client ID > Web application, named Deivox. The one authorized redirect URI: `https://deivox.risingsunresell.workers.dev/v1/google/callback`. The consent screen needs only `openid` and `email`.
2. Cloudflare > Workers > `deivox-social` > Settings > Variables and Secrets: add `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `GOOGLE_REDIRECT_URI` (the address above), each as a **Secret**. The next deploys keep secrets. Never in a chat or in the repository.
3. The button shows by itself. Try it with an ordinary account: the owner's and the team's can't be linked. It has never been tried with a real Google account.

## Beta 5's `app/get.json`, for going back

    {"name":"Beta 5","version":"0.1.0-beta.5","file":"Deivox-beta-5.apk","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.5/Deivox-0.1.0-beta.5.apk","bytes":89796672,"sha256":"345688f5e94bb4badb87e40add1b6451a14e9094aec38e18f98a25137f943db8"}
