# Beta 7: the release, and where it stands

**Nothing is live until the owner says yes to Beta 7.** Planned by the owner for midnight in Detroit, January 1, 2027 (05:00 UTC), "if all is clean".
Release commit `37ab18934963a4577b2630febb9f2f671baefa28` (version 0.1.0-beta.7, code 33) = `claude/beta7-candidate` 37b15487 (docs/beta7-candidate/HANDOFF.md) + the microphone sentence on the Privacy page + a switch, off, for places where the apps aren't handed out. No new migration; the database stays at 0049.

## Live before (roll back to these)
- Server `deivox-social`: version `f54c0b59-ad7a-4593-8e1d-0221679c5732`.
- Website `deivox`: version `df0272e9-3672-419f-9497-2f3589049183`, `SITE` = 1606902dd10597ded0225727a91c315921bef184.
- Download page: Beta 6's `app/get.json` and `app/get-windows.json`, in docs/beta6-release/HANDOFF.md.

## Going back
1. Server: `POST /accounts/<id>/workers/scripts/deivox-social/deployments` with `{"strategy":"percentage","versions":[{"version_id":"f54c0b59-...","percentage":100}]}`.
2. Website: the same on `deivox` with `df0272e9-...`, and write 1606902d... into the bucket's `current`. Its files stay in the bucket as the version before.
3. Database: nothing to do. No migration ran.
4. Downloads: put Beta 6's two files back into the bucket `deivox-site`; the site fetches Beta 6's APK again by itself.

## Going live, in this order
1. Server: a new version from the site's `server.json` (`src`), all bindings as they are, `keep_bindings: ["secret_text"]`, CPU limit 1000 ms. Then one deployment to it.
2. Website Worker: `hosted.js` and `worker.js` from the same `server.json`, `SITE` = the new site. The copy takes about ten minutes; the page changes only when all of it is there. Start it ten to twelve minutes before the hour.
3. **The owner presses Publish** on the draft release `deivox-v0.1.0-beta.7` on GitHub. A session can't.
4. Check both files signed out, then write `app/get.json` and `app/get-windows.json` (below). The APK is brought over within two minutes.
5. **The owner** puts up the New Year's post in News, once /get gives Beta 7.
6. **The owner**: Me > The team > Tell people of a new version, code 33, name Beta 7, link https://deivox.risingsunresell.workers.dev/get
7. Google Play: `GOOGLE-PLAY.md` beside this page.

## The switch for California (off)
`APPS_PAUSED_IN` on the Worker `deivox`, for example `US-CA`. Whoever opens /get from there sees the browser version and one line that the apps can't be downloaded for now; `/v1/app/` answers 451. Everything else stays open. It goes by the address Cloudflare sees, so a VPN gets around it, and it doesn't stop the files on GitHub or in Google Play. The owner hasn't said whether to use it.

## Checked before
- Live accounts whose age band says under 18: **none** (January 1, 03:09 UTC, numbers only), no age signals and no parents' links. So closing such accounts, which this server does, touches nobody.

## State
- [x] CI on 37ab1893, all green: server 53080442841, website, Safari's engine and Windows 53080442647, signed APK and AAB with all JVM tests 53080442834, emulator and preview 53080442683.
- [x] Site built: cea6c38f9ea783fdbc540c7e619b10f180c48e0a (417 files, `claude/deivox-web-site`).
- [x] Rehearsed on the test server (04:13 UTC): the site copied whole, server and website Worker put up from its `server.json`, pages and /v1/health answer, back to the old server version and forward again. The test server now runs Beta 7.
- [x] Draft release `deivox-v0.1.0-beta.7` (run 53086603391), not public:
  - APK `0ac22409419b78408dccfd411abfd85be628a73cffe8692b2578ffa7646dd876`, 104,905,508 bytes, `com.deivox` 33, signed C1:85:F7...
  - Windows `5f2360b79bdf00cd5ed2267c3fd22e3d8543378914f385b61ee35f28835e926b`, 202,991,303 bytes, **not signed**.
- [ ] Live.

`app/get.json`

    {"name":"Beta 7","version":"0.1.0-beta.7","file":"Deivox-beta-7.apk","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.7/Deivox-0.1.0-beta.7.apk","bytes":104905508,"sha256":"0ac22409419b78408dccfd411abfd85be628a73cffe8692b2578ffa7646dd876"}

`app/get-windows.json`

    {"name":"Beta 7","arch":"x64","file":"Deivox-Windows-x64.exe","from":"https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-v0.1.0-beta.7/Deivox-Windows-x64.exe","bytes":202991303,"sha256":"5f2360b79bdf00cd5ed2267c3fd22e3d8543378914f385b61ee35f28835e926b","checksumFile":"SHA256SUMS","signed":false}
