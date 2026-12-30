# Deivox on the web

The Android app as a website, for iPhones and everything else, on the same
accounts, songs, crews, judging and chats.

- `public/` is what the browser gets: plain modules, nothing to build.
- `src/worker.js` stands in front of the social server (`../social/worker`,
  which stays as it is) and keeps the sign-in in a cookie no script can read.
- `test/serve.js` runs all of it on one machine over the demo town:
  `npm run dev`, then open http://localhost:8788/dev/as/sots

`npm test` checks the Worker and that both versions come to the same answers
and say the same words. A member's sound wave is worked out twice too, in
`public/js/look.js` and `Look.kt`, and `HaloTest.kt` holds them together. `test/flows.js` and `test/look.js` drive WebKit and
Chromium; GitHub runs them on every push (`.github/workflows/web.yml`).

- `studio/` turns the app's own studio into the website's: its C++ engine and its
  Kotlin screens, taken from `../app` as they are when it is built
  (`studio/build.sh`), so what is new in the app's studio, like Mix for me with its styles, the tuning styles and beats made without recording, is
  there with the next build. What a browser needs different is listed, each with its
  reason, in `studio/patches.mjs`, and a change in the app that no longer fits
  stops the build. Where beats are made no microphone is open, as in the app.

## Putting it live

Live since 25 December 2026, put up the second way, at
https://deivox.risingsunresell.workers.dev, since that evening with the shop, the
radio and the team's tools, and since the 26th with part refunds and card notices
(built from `claude/alpha24-projects`, which holds all
of `claude/deivox-web`; go on from there). A commit with `[live]` in its message
looks at it from outside (`test/live.js`). Either way the social server is left
alone, and the site is a Worker of its own, `deivox`. Since 27 December with
cyphers, the vocal studio, the mixer and the new shelves (site and server of
`f7e46dc`, migrations up to 0020).

1. With a computer signed in to Cloudflare: `studio/build.sh`, then
   `npx wrangler deploy` here.
2. Without one: a commit with `[site]` in its message has GitHub build the site
   into the branch `claude/deivox-web-site` once every check has passed, and
   says `SITE <commit>`. The Worker is then `src/hosted.js` with `SITE` set to
   that commit, a bucket `FILES`, the binding `SOCIAL` to `deivox-social`, and a
   schedule of once a minute, which copies the site over and can be taken off
   when it is whole.

Either way, look afterwards that the line per visit is still off on both Workers: `invocation_logs` has to be
`false` (`GET /accounts/<account>/workers/scripts/<name>/script-settings`). It holds full internet addresses and
places, and `/privacy` says those aren't kept. The Wrangler files say so for way 1; way 2 sends its own settings,
so they have to be in there: `"observability":{"enabled":true,"logs":{"enabled":true,"invocation_logs":false}}`.

Deivox is free software under the GNU GPL, version 3. See `public/licenses`.

## Memory, and updates while somebody is in the studio

- The engine's files are in memory all threads share. Past a share of it (`files_most`), files nobody has open that are saved already go, oldest first, and come back from the browser's storage. With nothing left an import is refused with a message; the song stays.
- A picked file is copied to `/cache/picked`, which is never saved, and goes once it is read.
- When the studio stops, the report says how full memory was, and what ran.
- The bucket keeps the version shown and the two before it (`before`), for going back and for pages that were open through an update: those still get the `/studio/v/` files they came with. Older ones are deleted by the same run that shows a new one (`tidy` in `src/hosted.js`), and `size` says what is left. The server reads that (`SITE_FILES`) and takes it off the storage songs may use.

- `/get` is the one address to hand to people. What there is to download stands in `get.json`; a copy put
  into the bucket as `app/get.json` wins over the site's own, so a new app needs no new site. With the schedule
  on, the Worker brings the file over from the published release (`bring`), checks its print and hands it out
  under `/v1/app/`.
- Live since the evening of 27 December 2026: site `1236760` (the site of the morning with the posting fix and
  `/get`, built from `claude/deivox-web-post`) on the server of `931cd35`, migrations up to 0025.
- Put up on 28 December 2026 with beta 4: the site and the server of the commit that says `[site]` that day, migrations up
  to 0027 (`ai_days`, Barvis's meter, and `track_collab`, a posted song leads to its project).
- With beta 5, 30 December 2026: the commit that says `[site]` that day, in the order of `docs/audit/README.md`: migrations 0028 to 0037, then the
  server, then the site. What is live is read from the site itself: every file answers with `x-deivox-site`.
  Live since that morning. The scheduler took eight minutes to start. To hold a copy back while the server goes first, set `SITE` to the version shown.
- `server.json` in the built site holds the social server of the same commit. The website's own Worker (`src/hosted.js`, `src/worker.js`) is in it under `site`. It is public code; putting the server live reads it from the bucket, so nothing is retyped.



## Desktop web release staging

Stage the desktop-friendly browser site independently of desktop installer packaging. Preserve mobile access and existing downloads. Publish validated Windows installers as public GitHub Release assets before adding direct download links; do not link temporary Actions artifacts for public distribution.
