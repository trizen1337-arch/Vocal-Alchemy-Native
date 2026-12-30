# Deivox AI development handoff

The active release is `integration/deivox-release-consolidation`. Start with [the current release checklist](release-checklist.md), [project persistence](project-file.md), [the scope and backlog](scope.md), and [known issues and verification](status.md). Use the exact artifact source SHA when reproducing a release. Use the two BARVIS handoffs for inference accounting, local migration validation, benchmarks and later owner-approved quality evaluation.

Keep one written release scope and one checklist. Distinguish observed behavior, scripted fixture results, hardware checks and proposed work. When updating a release branch, record the starting refs, verified artifacts, remaining blockers and which production actions need owner approval. New ideas go into the backlog.

## Isolated USB audio work

Use `codex/usb-audio-reliability` for the Samson C01U Pro investigation. Its base is Beta 5 commit `fe128b86ec7aeb42c6ee581966329c87f9dc5ca4`. The [USB audio handoff](usb-audio-reliability.md) has the recording path, confirmed software defects, opt-in report export, physical A/B procedure and remaining hardware questions. Keep this work off the integration branch until owner review.

## Smart Input verification

Start at [the consolidated handoff](smart-input/HANDOFF.md). It covers what was tested, the open defects, the diagnostic app and the next assignment.

## Beta 5 distribution follow-up

The GitHub pre-release is public and both binary checksums passed independently. The download page still points at the older builds and Deivox's update endpoint has no announcement. See the [distribution follow-up in the Beta 5 ledger](smart-input/BETA5-LEDGER.md#distribution-and-notification-follow-up) for the owner access required, exact activation order, announcement copy, client support and the separate maintenance scope.

## Beta 5 release candidate with Smart Input, 30 December 2026

The candidate is `48271cc` on `integration/deivox-release-consolidation`. It is the release branch as it stood at `fe128b8` plus `claude/beta5-smart-input`, which holds `codex/smart-input-defect-remediation` (`255d917`) and the fixes for what failed in Core loop checks #410. Everything older than this section describes earlier candidates. What was found, fixed and measured is in [the Beta 5 Smart Input ledger](smart-input/BETA5-LEDGER.md), and what goes live in which order in [the audit handoff](audit/README.md).

- The Android failures listed below as open (BARVIS's voice route, `drumsOnTheRealEngine`, six social tests) had causes and are fixed. No test was skipped.
- Files: `.github/workflows/draft-release.yml` puts files that green runs of one commit already built and signed into a draft release. It builds and signs nothing.
- Signing: the Android keys were not touched. There is still no Windows certificate, so the .exe is unsigned and the site says so.

## Owner News and release announcements

[News administration and release automation](release-announcements.md) documents the web owner controls, existing Beta 5 notice, D1 migration and optional GitHub webhook. The release branch and production state are separate from the maintenance branch.

## Beta 5 checkpoint, 29 December 2026

- Integration started at `7519a87cc51a836a4073ecfe02af7ff8e8217e98`. The OpenCode branch `opencode/b5-001-export-validation` supplied B5-001 `909fe9b839177b19c46a6d02e503d65b05f8f03f` and B5-002 `32c8465fe531b5ea1e2c67eb658c92937eb7bf54`. Merge `a7243652326fa9ab09b8760ba703d4072623cae3` preserves both. B5-001 follows the current browser Studio menu and checks the resulting WAV, M4A and ZIP files. B5-002 aligns assertions with BARVIS V2 while retaining review visibility and privacy checks.
- B5-003 `dc98b088ecdfe4ad1b5880fbb6287e7fd40f1170` puts actionable username, invite and birth-date errors next to the fields in web and native signup. Signup still requires the existing age and access checks. `d4c614b5c88fddbbe84dcf4b8c5573ac5ea01017` also updates two Android tests to use date of birth. Local mocked Worker regression passed 343/343, web passed 48 with one built-site skip, and the Chromium registration check passed.
- Android export test fixture `4e7bcee7e25c85e189351d34685fe2da7bb18d5d` makes the mock renderer write its requested output on success. Previously its no-file success caused the controller's atomic rename to fail. The export test also checks that failure leaves no output behind and success returns a real file. Production export code is identical to `d4c614b`.
- B5-004 `189a81fc2447c1f74c5bcc7d49c96f302fcb5fbe` added sample diagnostics. The [Windows rerun](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52622469046/job/162842293126) isolated `KeysProbe` bypass. After one transition block and 12 correctly delayed dry blocks, the last 83 blocks were silent. The clip sync for the second project flushed the pending rewind using the previous project's callback playhead. Clip and loop updates now retain any pending seek. The deterministic built Studio regression manually advances the callback after switching projects and after seeking and changing the loop. The Windows smoke test retains the same expected samples and 32-block minimum. Check it on the updated candidate before signing.

### Validation runs

The current website and Windows validation candidate is `edf608a3eac8d018d460c30b1faf925012d0ea0f`. It includes the browser reload correction `e88e3fca05aad6474867dfd0f640fc381818f272` and the Windows project fixture correction. Follow the dispatched [Website and Windows run 52627041222](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52627041222) for both corrections. The preceding browser-only dispatch `52626770045` is superseded. The Android and Worker source inputs remain unchanged from their runs below.

The engine and Android source is `f6a2d349fb3df19ae39b40cd9bd946c8c173b637`. The seek fix is `a0af310b9ced2e9a7fca8ef2fc06931c192c761c`. The local native reproduction started at frame 36096. The old engine stayed at 36096 when loading the next project and when changing the loop after queuing a seek. The fixed engine reopened at 0 and updated the loop at the requested frame 6000. The native session suite passed 55/55 with the fix. Follow [native Android and signing 52624519653](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52624519653) and [core loop and emulator 52624519855](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52624519855). [Website and Windows 52624519607](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52624519607) built the engine and installers with this source SHA and exposed the persistence fixture issues below.

The candidate Studio job passed 19 of 20 checks, including the pending-seek regression and built BARVIS test, with no failures and one ffmpeg-dependent M4A skip. The production web archive is `Deivox-browser-site` from run `52624519607`, 101,495,644 bytes with Actions archive digest `sha256:d7a1a12630f59daae229fb5cfb1522a9b93efe5d537db3856c12cec160651d14`. Its contents are `deivox-web.tar.gz` and `deivox-web.tar.gz.sha256`. Use the inner checksum after download. The archive was built for validation. Website activation still requires owner approval.

The candidate passed full Social browser flows on Chromium and WebKit, including the corrected signup and BARVIS cases. The Chromium sharing, authentication and download regression step passed. Both Studio tours validated WAV, M4A and ZIP structure and reached refresh, where the readiness assertion still raced. A local Chromium reproduction showed that Playwright resolves `waitForFunction` immediately for a promise that resolves to `false`. The harness now awaits Studio's startup promise directly and polls synchronous state for the repeated export and reopened project. This test-only follow-up needs a fresh Website run.

[Windows job 162848872342](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52624519607/job/162848872342) passed the repaired VST3 MIDI, bypass, mixer and export checks and the packaged EXE launched. The packaged project-write fixture then exited 1. Its expected literal folder omitted the timestamp that `createVocalSession` appends to every new project. The follow-up matches the actual generated project in the isolated profile on both launches, verifies the editable manifest, and captures errors from the GUI process in the build log. Windows signing is an independent owner-access blocker. The runner reported no code-signing certificate configured. The EXE was unsigned and the failed persistence step prevented upload. Provide the existing Windows signer through `WIN_CSC_LINK` and `WIN_CSC_KEY_PASSWORD`, then verify a green `Deivox-Windows-release-x64` run before linking or distributing the binary.

WebKit also failed its separate Draw notes step on `secondary click deletes after scrolling`. Retain that assertion and inspect the follow-up result. The Android signing run was queued behind the earlier `52622468902`. Use the current Android runs above rather than rerunning from the test-only browser and Windows smoke commits.

The first candidate, `d4c614b5c88fddbbe84dcf4b8c5573ac5ea01017`, started [Website and Windows 52622469046](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52622469046) and [Social Worker 52622469003](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52622469003). Worker CI passed. Web unit tests and the Studio job passed. The Studio job ran the built BARVIS test and passed 18 with one separate ffmpeg-dependent M4A skip. Its browser bundle uploaded `Deivox-browser-site` (101,495,061-byte Actions archive, build SHA `d4c614b`). The intermediate Android runs `52622752204` and `52622752205` at `adb89033fb9dc69dd526629da94434b796a1ce9a` were superseded. The archive digest for the first candidate is `sha256:4168580578d00763e831729ae62a8da853db307ba6827f251be93db9df0b1a4b`, distinct from the tarball checksum inside it.

The web signup flow and recovery screenshot fixtures also used the retired age checkbox. They now enter a real date. The signup flow uses the current sign-in label and passed in Chromium locally, including recovery-code display, wrong-password refusal and session continuity. Keep the corrected web fixtures for the next website run. The unbuilt local workspace cannot exercise the browser BARVIS flows that require the Studio bundle. GitHub returned metadata for the bundle but this environment's CLI received HTTP 403 following the archive redirect. Use the integrated browser jobs for BARVIS and project lifecycle results.

On the first candidate, Chromium passed the BARVIS browser flows and the sharing and identity checks. The WebKit Studio tour produced structurally valid WAV, M4A and stems ZIP files, then reached a fixture race while reopening. Its DOM readiness signal can appear before `room.controls` is initialized. The tour now waits for `room.ready`, asserts that the saved project can be opened from the library, and still compares manifest and source audio bytes across reload. The prior Android real-session export assertion differed only by vocal rack `trimDb` changing from `null` to `0.0` during the export loop. `tuneRack` asynchronously finishes the recording edit. The fixture now waits for the vocal rack measurement before taking its baseline and still requires whole-project equality after export.

The previous website run `52574816363` built the site and uploaded `Deivox-browser-site`, then failed the browser export and flow checks and the Windows smoke test. The previous Android signing run `52574816298` stopped after 826 tests with 9 failures and produced no signed APK or AAB. Alongside the clarified signup and export fixtures, track the Android BARVIS voice route timeout independently from V2 review copy. The previous core loop run `52574816544` passed the old-app move job and failed emulator/JVM validation. Several Social emulator tests reached the required house-rules screen and separate Studio failures included a project state mismatch and a transport timeout. Capture any remaining failures from the current runs before editing their expectations. The preview APK from `52574816544` is for internal testing.

```sh
repo=trizen1337-arch/Vocal-Alchemy-Native
branch=integration/deivox-release-consolidation
gh run list --repo "$repo" --branch "$branch" --limit 12
gh run view 52627041222 --repo "$repo" --json headSha,status,conclusion,jobs
gh run view 52624519653 --repo "$repo" --json headSha,status,conclusion,jobs
gh run view 52624519855 --repo "$repo" --json headSha,status,conclusion,jobs
gh run view 52622469003 --repo "$repo" --json headSha,status,conclusion,jobs
gh run view RUN_ID --repo "$repo" --job JOB_ID --log-failed
gh api "repos/$repo/actions/runs/RUN_ID/artifacts" --jq '.artifacts[] | {name, expired, size_in_bytes, digest}'
```

If the CLI cannot retrieve a job log because its redirected download is blocked, use the GitHub job page or connector's workflow-job log endpoint. Verify artifact bytes, version and signer against a green run before distributing. BARVIS migration `0037_barvis_pipeline.sql`, production deployment and public release approval still follow the checklist. Beta 5 remains gated on the cross-platform project and export checks and signed distribution artifacts.

## Previous release checkpoint, 29 December 2026

The release build candidate is `7519a87cc51a836a4073ecfe02af7ff8e8217e98` on `integration/deivox-release-consolidation`. This usage checkpoint is a documentation-only commit above the candidate. Build and release provenance must use the candidate SHA. The tested BARVIS source is `75476cd56af23750608a4a5923784071b7ec5b14`. The merge is `c205258b4753366dae1cd6a27a9f23d68e96c90e`, preserving integration baseline `6f66e641704151460d94bf72f865e43a8eded328`. All release code has been committed and pushed. Production, public release publication, and production migrations are pending owner authorization.

### Completed

- Integrated BARVIS V2-A through V2-C. Migration `0037_barvis_pipeline.sql` is additive and locally covered by the Worker suite. V2-B/C adds no migration. On the consolidated tree the mocked benchmark held inference calls at 35, D1 round trips at 162, and R2 GETs at 9. Mean estimated neurons changed from 85.96 to 84.53 and p95 from 109.19 to 107.89. Live quality evaluation still requires owner approval.
- Worker 343 passed, zero failed or skipped. Web 48 passed, zero failed, with one built-site BARVIS skip in the unbuilt local workspace. Desktop Node suites 3 passed and native host checks passed. Local Chromium passed signed-out artist and song links, age and invite continuity, email sign-in and identity controls, and APK and Windows link rendering at all four tested viewport and platform combinations.
- Failed or cancelled Studio renders now use a temporary output before exposing a final filename. The browser also refuses an incomplete export read. Platform persistence and local-profile privacy boundaries are in [Project files](project-file.md). New browser, Windows and Android lifecycle checks await the build runs below. Deivox logins sharing one local device or browser profile share that profile's editable library. The product offers portable project files for transfer.
- Beta 5 is version `0.1.0-beta.5`, Android code `31` and package `com.deivox`. Both current public download targets answered HTTP 206 and their checksum files matched repository metadata. The Windows preview is served from separate site metadata so the hosted APK override cannot hide it. The live site's download script still lacks the Windows panel. The beta 5 links stay gated on verified public assets.

### Running and outstanding

- [Website, Studio and Windows run 52574816363](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52574816363) had passed its web tests and was building Studio. Built-site BARVIS, browser project and export tests, the web archive, and packaged Windows validation were pending. The old startup failure in run `52573713119` came from the reusable publisher's write permission. Auto-review rejected a proposed permission increase. The pushed fix separates the read-only build from the existing guarded manual publisher. The older Studio compile failure in run `52574037732` exposed a missing Kotlin/JS `AtomicInteger` for take recovery. The candidate supplies that shim. Neither superseded failure is a passing release check.
- [Signed Android and Play run 52574816298](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52574816298) was running native host checks. APK and AAB verification and download are pending.
- [Android emulator and backward compatibility run 52574816544](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52574816544) was compiling the emulator and old-app move tests. REL-001 finish and compatibility evidence are pending.
- Nothing from these candidate runs had yet been verified or attached to a GitHub draft at the checkpoint. Draft notes are in [the release checklist](release-checklist.md) and `/workspace/shared/downloads/deivox-beta.5/release-notes.md`. Windows Authenticode credentials and signature status are unverified. An artifact named `Deivox-Windows-validation-x64` stays internal. A deliverable needs the `Deivox-Windows-release-x64` artifact with valid Authenticode and passing package and persistence checks.

### Resume from the existing jobs

```sh
repo=trizen1337-arch/Vocal-Alchemy-Native
gh run view 52574816363 --repo "$repo"
gh run view 52574816298 --repo "$repo"
gh run view 52574816544 --repo "$repo"
# For a failed run, inspect the failing job before retrying.
gh run view RUN_ID --repo "$repo" --log-failed
# Download only successful, exact-candidate artifacts.
gh run download 52574816298 --repo "$repo" -n signed-android-apk -n for-google-play -D /workspace/shared/downloads/deivox-beta.5
gh run download 52574816363 --repo "$repo" -n Deivox-browser-site -n Deivox-Windows-release-x64 -D /workspace/shared/downloads/deivox-beta.5
```

Verify checksums, byte sizes, build provenance, signer continuity and beta 5 versions before attaching anything. Use `gh release create deivox-v0.1.0-beta.5 --draft --prerelease --target 7519a87cc51a836a4073ecfe02af7ff8e8217e98 --notes-file /workspace/shared/downloads/deivox-beta.5/release-notes.md` with verified public-distribution assets only, or update an existing draft after checking its target. Keep the Play bundle and website archive in their existing distribution workflows. A genuine release-blocking code fix gets a new build SHA and affected runs. Resume with existing runs before starting new ones. Keep both production and public downloads on the current release until the owner approves activation.

## Historical handoff, 28 December 2026

For whoever works on Deivox next. Go on from the newest commit of `claude/deivox-takeover`. It holds all of
`codex/deivox-song-collabs`, `claude/deivox-clean-sound` and beta 4 (0.1.0-beta.4, version code 30).
`vocal-alchemy/phase0-native-baseline` is the release branch: a push there tests, signs and drafts a release and
builds the Google Play bundle. It never sends anything to Google.

## What beta 4 holds

- Recording: no click when a mic or headphones are plugged in, less fuzz, and the mic that is plugged in is used
  without setting it on each track.
- A posted song can lead to its Studio project, and people can ask to join. Only people let in hear the recordings.
- 18 and up on the website and in the rules, privacy and terms. Who is signed in is asked once per device.
- Covers move on older songs too. The crew page no longer crashes when a member wears a crew tag.

## Measured, against the same app before the tuning (emulator, `tools/measure`)

| | before | after |
| --- | --- | --- |
| App with both processors | 117 MB | 92 MB |
| Memory on the first screen | 71 MB | 54 MB |
| Memory with a 21 track song | 116 MB | 102 MB |
| Work with that song open and at rest | 12% of a core | 2% |
| Work while it plays | 88% | 70% |
| Work out of sight | 2.3% | 0.1% |
| Time to open | about 1.4 s | the same |

## Not tried on a real phone

Everything above. By ear and by hand: plug a USB mic in while a song plays; record without setting anything; sing
loud; record with Hear yourself off; scroll and play a song with many tracks; leave the app and come back. The
website's studio hasn't been tried on a real iPhone.

## Things to know

- The app people get is shrunk (R8, `app/shrink.pro`, names kept). Something reached only by name from C++ or by
  reflection needs a line there. `[release]` in a commit message runs the phone checks on that build.
- `[site]` in a commit message has GitHub build the website; putting it and the server live is in `web/README.md`
  and `social/worker/README.md`. What is live now stands at the end of `web/README.md`.
- `claude/barvis-writes` (not merged) also has a migration 0027. Whoever merges it renumbers it.
- `[measure]` compares the app with the commit in `tools/measure/BEFORE`.

## Left for later

- The time to open, the 80 MB of built-in sounds, and playing on without a gap when something is plugged in.
- Before going public on Google Play: a way in for Google's reviewers, whether Google's billing code fits the GPL,
  and a closed test with 12 people for 14 days.
