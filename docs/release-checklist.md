# Deivox consolidated beta 5 release checklist

Source of truth is `integration/deivox-release-consolidation`. Its verified starting point is `6f66e641704151460d94bf72f865e43a8eded328`. BARVIS V2-A through V2-C entered from `75476cd56af23750608a4a5923784071b7ec5b14`. Use the approved candidate's full SHA for every build, upload and release record. The release version is `0.1.0-beta.5`, Android version code `31`, and the existing Android production package remains `com.deivox`.

## Freeze and validation

- [x] Verify the source and BARVIS refs. Preserve both in integration history.
- [x] Trace REL-001 across the shared Studio and platform storage. Correct incomplete output handling. Document privacy and format limits in [Project files](project-file.md).
- [ ] Complete REL-001 on the candidate. Require Android emulator coverage of recording, imported audio, repeated export and reopen, web Studio built-site export and reload, and Windows packaged Studio persistence across process restarts. Keep test projects in isolated profiles.
- [ ] Verify release Worker, website, universal sharing and authentication tests, built-site BARVIS, Android JVM and compilation checks, and Windows native and packaged smoke tests against the same SHA.
- [ ] Verify benchmark parity with mocked inference. Obtain separate approval for the limited BARVIS model-quality evaluation described in [the BARVIS handoff](barvis-v2-bc.md).
- [ ] Verify the signed APK and Google Play AAB against `tools/keys/com.deivox.pem`, the expected package and version. Verify the Windows x64 asset's Authenticode status, launch and project smoke tests. Keep any unsigned validation candidate separate from distribution.
- [ ] Record artifact paths, byte counts, SHA-256, source commit and CI run links. Prepare a private prerelease draft with checked artifacts.
- [ ] Before production, get the owner's approval for the Workers, website, distribution and Play Console actions. Confirm the existing production migration state, then apply pending additive migrations in order. BARVIS requires `0037_barvis_pipeline.sql` from V2-A before activating the V2 Worker. V2-B/C adds no migration.

Freeze scope here. New suggestions move to the [backlog](scope.md). Fixes in the frozen branch must address a confirmed release blocker, with affected validation repeated.

## Validation and artifacts

```sh
npm --prefix social/worker test
npm --prefix web test
tools/host_checks.sh
tools/unit_tests.sh
node --test --no-warnings web/test/barvis.test.js web/studio/test/engine.test.js web/studio/test/same-sound.test.js web/studio/test/m4a.test.js
```

The last command needs the Studio build from `web/studio/build.sh`. CI builds it before running the browser and engine checks. Website checks upload `Deivox-browser-site` with the production web archive and checksum. Native alpha validation uploads `signed-android-apk` and `for-google-play`, both signed with the existing owner key. Core loop checks run the Android emulator. Website checks call the Windows workflow for the same Studio artifact and source SHA.

The Windows workflow reports `Deivox-Windows-release-x64` only for a verified signed executable. `Deivox-Windows-validation-x64` is for internal validation. The release signer uses the Electron Builder inputs `WIN_CSC_LINK` and `WIN_CSC_KEY_PASSWORD` when configured. The GitHub draft convention uses `deivox-v0.1.0-beta.5` and a separate checksum for each public binary. Keep the Google Play AAB on the existing Play distribution route.

## Distribution gate

The published `deivox-v0.1.0-beta.5` release supplies the website metadata: Android `Deivox-beta-5.apk` (89,796,672 bytes, SHA-256 `345688f5e94bb4badb87e40add1b6451a14e9094aec38e18f98a25137f943db8`) and the unsigned Windows x64 `Deivox-Windows-x64.exe` (194,546,573 bytes, SHA-256 `097441b54179f1952ba08bec28ca9d0ed61bb2f5fba33825d6acd24cff1b11ae`) with its `SHA256SUMS`. `web/public/get.json` and `web/public/get-windows.json` carry those exact values; the APK can be overridden through hosted `app/get.json`, while the Windows metadata is a separate site file so the Android override cannot hide it. Keep draft and Actions asset URLs off the public page and verify each destination as a signed-out visitor before switching production. The Play link remains the existing private testing invitation.

## Draft notes

**Deivox beta 5** brings deeper BARVIS lyrics and instrumentals feedback, stronger review resource protections, and the consolidated universal music sharing and account repairs. Studio saves editable projects locally while you work. Audio export creates a separate mixdown. Use **Project file** for an editable backup or transfer. Project storage belongs to the device, browser profile or desktop installation. Deliberately shared collaborations are separate. [Source and license](https://github.com/trizen1337-arch/Vocal-Alchemy-Native).
