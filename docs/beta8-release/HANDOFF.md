# Beta 8: the fixed release after the Beta 7 push was stopped

Branch `claude/beta8-candidate`, version 0.1.0-beta.8, code 34. **Not live, not published, not built for people yet.** It waits for the branch with Android's screens for people under 18, is then built and signed once, and goes live only on the owner's yes.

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
RESULT
