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

## Blind battles: clearer words (server only)
An app from before Beta 6 shows whoever was called out blind a play button, and then only said that nobody hears the verse yet. Now the server tells that one person, while the call can be answered: "This battle is blind. Send your answer and both verses open together. Any beat works" (`requireOpen` in tracks.js, still the code `sealed`). Everybody else reads the old words. Checked: `answerBattle` takes a verse on any beat.
For the update after Beta 8, not built: sharing the beat in a blind call-out.

## Small gaps at deivox.win, found while joining
- Somebody who buys on the old address comes back to deivox.win and has to sign in there to see it. What they bought arrives all the same, through Stripe's webhook.
- The Windows app opens only links to the old address. A deivox.win link in News does nothing when it's clicked there, so a notice for everybody is safest without one, or with the old address.

## Google's settings on the live server
`enabled()` in googleIdentity.js needs all three. With `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` alone the button stays hidden everywhere. `GOOGLE_REDIRECT_URI` goes in after this server is up, on the owner's yes: `https://deivox.win/v1/google/callback`, exactly as it stands in the Google client.
Adding a secret makes a new version of the Worker, so read the live version again before the deploy, take its bindings as they are and keep `keep_bindings: ["secret_text"]`. Versions from before the secrets don't have them: going back to one turns Google off, nothing else.
`AUTH_ADDRESS_KEY` isn't set on live. It doesn't matter: authLimits.js takes `AUTH_PEPPER` then, which is set.


## The release
Commit `6d037b2f4fc9ca68644f9abe4805134424c067f0`, all green: server 53097905468, website, Safari's engine and Windows 53097905545, emulator and screens 53097905493, signed APK and AAB with all JVM tests 53097905492. No migration.
Site: `b701ec5715982204202df85708236b3d58cb4c58` on `claude/deivox-web-site`, its `server.json` holds the server.
Private draft `deivox-v0.1.0-beta.8` (run 53101212650), **not public**:
- APK `016ad7fd4653d4380d015e21e460893d7734357ff1828fc6c7b77bd853572c77`, 104,905,508 bytes, `com.deivox` 34, the existing key C1:85:F7...
- Windows `1ab4f88c08c2b30fa7d068c8bd6365ccf33ec460db68988dee66af4dc4cdb9c1`, 202,985,670 bytes, **not signed**.
- Google Play's bundle: `GOOGLE-PLAY.md` beside this page.

Rehearsed on the test server (06:18 to 06:36 UTC): server 0a965754-b3bb-4287-a2ec-03bfbfe072ad and website 437937fc-aadc-490e-af75-e01b9cdd810b up from `server.json`, all 417 files copied and the page changed by itself. `/v1/features` says nobody younger, `/rules` and `/privacy` read as they should. The test server runs Beta 8 now, its schedule is off again.

## Not covered by any test
A real phone with this build (the USB microphone above all), an iPhone, a PC, Google itself with real keys, the Google Play copy on a phone.

## The server and website to put up (these replace b701ec57 below)
Commit `4598a5a57bc9f5e12ec90d9ea2be3f47eb1d2716`: Beta 8 with deivox.win (Codex, b91b75d7) and the blind battle words. Site `974180077d111249dc96876bb9883b638b515fe9`, 419 files, studio 731eca88812d, its `server.json` holds the server. No migration. Nothing in `app/` or `desktop/` changed since 6d037b2f, so the signed files stay.
Checks: server 53146445549, website, both browser engines, a fresh studio, the full tour, copying songs between two addresses and the packaged Windows app 53146445555, phone app 53146445482, youth screens 53146445500.
Order and values: the plan deivox-win/DEIVOX-WIN-PLAN.md in the main channel's folder, "Going live". **Not rehearsed on the test server yet:** the teen and email test is using it. For the rehearsal add the test pair to `pairs` in the `site` part of `server.json` only, not in the repo.
`web/wrangler.jsonc` has a route for deivox.win: a wrangler deploy of the website attaches the address by itself. Nothing in GitHub deploys; pushing is safe.

**Beta 8 moves the website to deivox.win as well: `DEIVOX-WIN.md` beside this page, and where the two differ that one holds.** The Android and Windows files stay the ones above.

## Going live, only on the owner's yes to this release
1. Read the live versions and bindings again. Server: a new version from b701ec57's `server.json` (`src`, main `src/index.js`), bindings as they are, `keep_bindings: ["secret_text"]`, CPU limit 1000 ms, one deployment. No age setting is added.
2. Website Worker: `hosted.js` and `worker.js` from the same file, `SITE` = b701ec5715982204202df85708236b3d58cb4c58. It copies itself in about eleven minutes and flips by itself.
3. The owner presses Publish on the draft. A session can't.
4. Check both files signed out, then write the two get files below.
5. Google: on the owner's yes add `GOOGLE_REDIRECT_URI` (above), then a try with an ordinary account.
6. The owner: the New Year's post, and Me > The team > Tell people of a new version, code 34, name Beta 8.

Going back: as rehearsed above, to server 7276020e and website dbf0e754 (Beta 7), or to Beta 6's.

`app/get.json`

    {"name":"Beta 8","version":"0.1.0-beta.8","file":"Deivox-beta-8.apk","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.8/Deivox-0.1.0-beta.8.apk","bytes":104905508,"sha256":"016ad7fd4653d4380d015e21e460893d7734357ff1828fc6c7b77bd853572c77"}

`app/get-windows.json`

    {"name":"Beta 8","arch":"x64","file":"Deivox-Windows-x64.exe","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.8/Deivox-Windows-x64.exe","bytes":202985670,"sha256":"1ab4f88c08c2b30fa7d068c8bd6365ccf33ec460db68988dee66af4dc4cdb9c1","checksumFile":"SHA256SUMS","signed":false}
