# Beta 6: everything together, and its test server

Branch `claude/deivox-web-dx-everything`: `codex/beta6-staging` 9c62d553 (one-app, body and beatbox kits, Radio in the artist's Feed and as the listener's home, the staging setup), `claude/barvis-words-or-sound` 74336839 (migration 0048) and `claude/deivox-web-dx-age-access` aa5157b8 (0049; taken again at a703c561, with Google's age check for a copy built with `vaAge`). `claude/barvis-suggestions` 37c10b3b (server only) came last. New migrations start at 0050. Off, as they were: Barvis's words or sound (`BARVIS_LEADS`), its suggestions (`BARVIS_IDEAS`), the age check (`AGE_SIGNAL`, `YOUNG_ACCOUNTS`, `KIDS_SHELF`, `FEED_NEEDS_AGE`), family pages, the safety desk, rewards, open sign-up, payments.

Not in it: `codex/android-mic-lifecycle-fix` (its own emulator run fails in `SmartInputOnPhoneTest.calibratesAndThenRecords`, and it needs a real USB mic) and `codex/backup-recovery-rehearsal` (a document and a script, nothing in the app).

**Never hand out a copy built with `vaAge`** without the owner's yes: Google's library and PAW's licence don't go together. The preview is built without it, and the build stops if any of it is in there.

## What was checked (Dec 31, 2026)
- Candidate e43c98058: website run 53016021376 (every check, Safari's and Chrome's engines), Android run 53016021386, server run 53016021365. On top of it only Barvis's suggestions and papers: 546 server tests.
- Migrations 0038 to 0049 from the live server's code (71af4db) with `tools/rehearsal/rehearse.mjs`: fine, also going back. 0001 to 0049 ran on the test server's real D1.
- The test server: signed-in calls from inside Cloudflare, the website from outside (`[staging-look]`).
- Not checked: any real phone, iPhone or USB mic; Google sign-in; the website's age pages in a browser; how the levelled body percussion sounds.
- Put right on the way: the body percussion kit was up to 25 times too quiet; signing in on the website drew two forms; on Android an artist on Radio was put back on the feed when their account came in.

## The test server (since Dec 31, 2026)
- App server `https://deivox-social-staging.risingsunresell.workers.dev`, website `https://deivox-staging.risingsunresell.workers.dev`, database `deivox-social-staging`, buckets `deivox-media-staging` and `deivox-site-staging`. The preview app talks to it. The live server, its database, buckets and site have no part in it.
- In it are the ten invented artists of `social/worker/demo/town.js` with music counted out by `demo/staging/sounds.py`. `node --no-warnings demo/staging/export.mjs OUT` makes them anew (numpy and ffmpeg); the files are on the branch `claude/deivox-staging-town`. No password, code, invite or session is in there. The owner, @sots, is let in with a recovery code made on the server; everybody else by the owner's invites.
- Barvis is off (no AI binding): Cloudflare's free daily allowance is one for the whole account, and the live app would go short.
- Putting up a newer one without a computer signed in to Cloudflare: a commit with `[staging-site]` in its message builds the site into `claude/deivox-staging-site` once the website's checks pass and says `SITE <commit>`; set `SITE` of the Worker `deivox-staging` (`web/src/hosted.js`) to it, with a schedule of once a minute until it is there. The server of the same commit is in that site's `server.json`. Keep the server's two secrets (`keep_bindings: ["secret_text"]`), or everybody has to set a password again. New migrations go in before the server. `[staging-look]` in a commit's message has GitHub open the test website as anyone would.

---
What follows is Codex's note from when the branch was made.

## Beta 6 staging candidate

Base: one-app `7ca0b4b` plus ledger `cb9c92f4` and optional body-percussion kit `a042b67e`. Existing production Workers and branches are unchanged. No production deploy, signed release, or Play upload is authorized by this branch.

Preview APK (`com.deivox.preview`, `-PvaPreview=true`) points to `https://deivox-social-staging.risingsunresell.workers.dev`; ordinary builds keep the original endpoint. Offline preview remains offline. Do not install the preview until the staging backend is deployed and verified. Staging website: `https://deivox-staging.risingsunresell.workers.dev`. Use only the separate `wrangler.staging.toml` and `wrangler.staging.jsonc` configs. Verify account, staging DB ID and both staging buckets before applying migrations. Never copy production account data or secrets. Open signup is initially false and payments disabled. Set staging-only auth secrets and a Google client/callback before OAuth tests. Keep family and age features off until deliberately testing them with synthetic users; don't admit actual minors. Record all stage-only flag changes and revert to the closed baseline afterward.

## Outstanding
- Human percussion: 16 CC0 body-percussion recordings; compile, audible pad checks, auto beat generation, manual DAW sampler, web parity. Dedicated recorded vocal percussion kit and Beatbox Keys instrument now implemented in f7f83539. See docs/beatbox/README.md and manifest.json; local FluidSynth and WAV checks passed, Android and web checks pending; audible phone tests still required. Hum-to-Groove is optional and not a release blocker; do not merge the research prototype as a production feature.
- Check existing login, Google sign-in/linking/negative cases, invite and open enrollment as isolated scenarios, age gates, family pages, judge panels, BARVIS feedback, song/cover sharing and playback, Radio and battles with synthetic accounts.
- Do not publish the preview or bump/sign a Play release until tests are accepted. Production rollback IDs remain server c895b6b6 and website 82f02bf2, to be reverified before production deployment. No live migration has been run.
