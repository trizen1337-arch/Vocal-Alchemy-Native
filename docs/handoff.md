# Deivox AI development handoff

The active release is `integration/deivox-release-consolidation`. Start with [the current release checklist](release-checklist.md), [project persistence](project-file.md), [the scope and backlog](scope.md), and [known issues and verification](status.md). Use the exact artifact source SHA when reproducing a release. Use the two BARVIS handoffs for inference accounting, local migration validation, benchmarks and later owner-approved quality evaluation.

Keep one written release scope and one checklist. Distinguish observed behavior, scripted fixture results, hardware checks and proposed work. When updating a release branch, record the starting refs, verified artifacts, remaining blockers and which production actions need owner approval. New ideas go into the backlog.

## Release checkpoint, 29 December 2026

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
