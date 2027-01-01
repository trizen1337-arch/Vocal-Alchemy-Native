# Beta 8: the fixed release after the Beta 7 push was stopped

Branch `claude/beta8-candidate`, version 0.1.0-beta.8, code 34. **Not live, not published, not built for people yet.** It goes live only on the owner's yes.

## Where the stop left the live app (January 1, 2027, 05:11 UTC)
- Server `deivox-social` 7276020e-d5ae-4251-a101-b77cd47ed758 (Beta 7). Before it: f54c0b59-ad7a-4593-8e1d-0221679c5732.
- Website `deivox` dbf0e754-6296-44e6-90ca-9666fb878547, `SITE` cea6c38f9ea783fdbc540c7e619b10f180c48e0a (Beta 7). Before it: df0272e9-3672-419f-9497-2f3589049183 with 1606902dd10597ded0225727a91c315921bef184, whose files are still in the bucket.
- Downloads: Android Beta 6, Windows Beta 7. GitHub release `deivox-v0.1.0-beta.7` is public; its files are never replaced.
- Database at 0049. No migration in Beta 7 or so far in Beta 8.

## Google: why it could never have worked
Sign-in and sign-up with Google are built on the server, the website (which the Windows app shows) and Android. The button shows by itself once the server has `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `GOOGLE_REDIRECT_URI`: Android Beta 6 and 7, Windows Beta 7 and the website need no new build for it.
But the page Google sends people back to used `fetch(..., { redirect: 'error' })`. A Worker knows that only from compatibility date 2026-12-22 on, ours says 2026-12-01, so it threw and every sign-in ended in "could not finish". Now it is `manual`, which Cloudflare has always had and which doesn't follow either.
`tools/rehearsal/google.mjs` plays joining, signing in, linking, backing out and a detour in Cloudflare's own runtime. It fails on Beta 7's server at the first step and passes here. Never tried with Google itself: that needs the owner's keys.
- **The keys help only once this server is live.**
- The owner's and the team's accounts can't use Google, on purpose.
- Joining with Google is for people 18 and over whatever the young accounts' switch says (`signup` in auth.js), and still asks for a handle, a password and a date of birth.

## Ways back, rehearsed on the test server (05:17 to 05:25 UTC)
- Server: one deployment to the version before.
- Website: one deployment to the version before. Nothing else to do: with its old `SITE` it puts its own site back within two minutes, as long as that is one of the two kept in the bucket.
- Downloads: write the old `app/get.json` and `app/get-windows.json`. The Android file is brought over, checked and the newer one removed within two minutes.

## Beta 6's app on Beta 7's server
Works. The Beta 6 app (1c918fce) with Beta 7's server: server tests, all screens and JVM tests and the emulator's session pass (run 53093531483, branch `claude/beta6-app-on-beta7-server`, never to be merged).

## Who may be here (joined from `claude/beta7-ages` 2e17448f)
All off. `docs/age-access/TURN-ON.md` says what turning it on takes; `YOUNG_ACCOUNTS` only with the owner's yes to exactly that.
- Checked while joining: with the settings unset the server refuses everybody under 18 as before, `/rules` and `/terms` read as before, and `/privacy` has one line more about the age group.
- The Google Play copy asks the server before its question about 18. That start is now one function, `throughTheDoor` in PlayAge.kt, and PlayAgeTest plays it without a line, with a server that answers late, with one in trouble (500 and 503) and behind a hotel's sign-in page. It asks as before in all of them, after at most 2.5 seconds.
- Found and fixed: a page that isn't the server's, answered with 200, counted as "nobody younger may join" and would have shut the door on somebody it was open for.

## Google's settings on the live server
`enabled()` in googleIdentity.js needs all three. With `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` alone the button stays hidden everywhere. `GOOGLE_REDIRECT_URI` goes in after this server is up, on the owner's yes: `https://deivox.risingsunresell.workers.dev/v1/google/callback`, exactly as it stands in the Google client.
Adding a secret makes a new version of the Worker, so read the live version again before the deploy, take its bindings as they are and keep `keep_bindings: ["secret_text"]`. Versions from before the secrets don't have them: going back to one turns Google off, nothing else.
`AUTH_ADDRESS_KEY` isn't set on live. It doesn't matter: authLimits.js takes `AUTH_PEPPER` then, which is set.
