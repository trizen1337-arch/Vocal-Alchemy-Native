# Beta 5: Smart Input into the release branch

The one ledger for this step. Branch `claude/beta5-smart-input`, from `codex/smart-input-defect-remediation` at `255d917`.
Labels: *host* is the real C++ on a desktop, *simulated* the whole engine on simulated Oboe, *emulator* Android 14 in CI, *owner's phone* what the owner reported.

## What was already in the release branch

Nothing of Smart Input. `integration/deivox-release-consolidation` stood at `fe128b8`, an ancestor of Codex's branch, so all 18 of its commits are new there and none of the release branch's work is touched.

## Core loop checks #410 (run 52674720459, on 255d917)

`255d917` took out the conditions that had skipped these checks on this branch, so they ran for the first time. Two jobs failed, nine failures:

| What failed | Cause | Since | Fix |
| --- | --- | --- | --- |
| The Android build of `tools/instrument_checks`, so four native checks had no program to run | On Android the engine asks `oboe/OboeExtensions.h` for MMAP and the stream for its sharing and performance mode. The simulated device had none of it. The step's `| tail -5` hid the failed build | Smart Input | The simulated device has them, and a failed build ends the step |
| `RealSessionTest.drumsOnTheRealEngine` | **A real bug.** Scratch Deck taken off while the cut is down has no fade left, so the engine renders nothing more and the deck never said that it is empty: the screen went on showing a turning record | Before Smart Input (run 52624519855) | `ScratchDeck::take` says it itself. `tools/scratch_sanity.cpp` fails without the fix |
| `SocialScreens.barvis` | The test is older than "Is this what you meant?": BARVIS shows what it heard and waits for a tap | Before Smart Input | The test checks that nothing moves before the tap, then taps |
| Six of `SocialOnPhoneTest` | New accounts have to accept the house rules before they post. The tests never did | Before Smart Input | `join` accepts them as anybody does, and `theHouseRulesComeFirst` goes through the question itself |

No test was skipped, loosened or removed.

## Acceptance

| | Result | How |
| --- | --- | --- |
| R-1 Dropouts row and problem report say "not counted" where it isn't | Pass | simulated snapshot, JVM `AudioHealthTest`, code of both places read |
| R-2 packed 24-bit clipping | Pass, 77,106 of 77,106 | host |
| R-3 knock in the quiet step | Pass, asks for a new quiet step | host |
| R-4 same advice twice | Pass | host |
| R-6 result says when gaps couldn't be checked | Pass | simulated |
| R-8 the branch's own CI conditions | Gone, everything runs | CI |
| R-5 live level shows the last burst and, with the phone's own mic, the boost | Open, low | known, not a blocker in the review |
| R-7 a take of exact zeros is mentioned after it ends | Watch | seen once, on the owner's phone |
| R-9 Android's sound system restarting in a take leaves it 1 to 2 s short | Open, low, older than Smart Input | emulator |
| SI-1 to SI-9 | Hold. Taking each engine fix out makes its check fail, 8 of 8 | host, simulated |

Not built, on purpose: automatic compensation, gain trim, intelligent guidance (`chatgpt/smart-input-guidance-v1`), Flow Lab. Recorded WAV files stay as the microphone gave them.

**Owner's phone** (Galaxy S23 Ultra, Samson C01U Pro, app of `8810d36`): calibration and ordinary takes. Since that app, `255d917` changed the wording of advice and of the Dropouts row, the clipping mark for packed 24-bit input and what the state snapshot holds; this branch changed only Scratch Deck. The recording path is the same code, so those results still stand for recording. The new words haven't been seen on a phone.

## The server update, rehearsed

`tools/rehearsal/rehearse.mjs` against `4b7fb89`, the server that is live, in Cloudflare's own runtime on a desktop: all 12 steps pass. Database first, then server, then website. People who are there already stay signed in and are asked for the house rules once, before their next post. An app older than Beta 5 has no such question: it only shows the message, so its owner accepts them on the website or updates.

## Results before the merge

| What | Result |
| --- | --- |
| [Core loop checks #411](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52679747673), on `4bf3bbb` | Green. Host checks, JVM and screen tests, preview APK. *Emulator*: the four native checks, 23 studio and Smart Input tests, 13 social tests, 6 with texts and calls during a take, songs after a reinstall |
| [Website checks #199](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52681013347), with the studio fix | Green in Chromium and WebKit |
| `tools/reliability/run.sh --full` (from `claude/smart-input-reliability`), on `4bf3bbb` | 180 passed, 0 failed, *simulated*: 5, 10 and 30 minute takes, every sample the raw input |
| `acceptance.cpp` of that branch | 0 failed. Its three OPEN lines: R-5 as above, and two that look at a value the fix moved elsewhere |
| Worker 343 of 343, web 52 and one skip that needs the built site, `tools/host_checks.sh` | Pass |

Found on the way: the website's studio did not compile with Smart Input in it, because `web/studio/patches.mjs` named `ui/OptionsScreen.kt` twice and only the second counted. Fixed, and `web/test/patches.test.js` looks for it. The WebKit notes test clicked before the note was on the screen now and then; it waits for the drawing.

## The release candidate: `48271cc`

| Run | Result |
| --- | --- |
| [Core loop checks #412](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52683380798) with `[release]` | Green. *Emulator, on the build people get*: 4 native checks, 23 + 13 + 6 + 1 + 1 tests, and songs moved out of the old app |
| [Native alpha validation #48](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52683380785) | Green. APK and Google Play bundle signed with the existing key, version code 31 |
| [Website checks #200](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52683380820) | Green. Both browsers, and the packaged Windows app with a project kept across a restart |
| [Draft release](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52687555910) | APK 89,796,672 bytes, `345688f5…43db8`; .exe 194,546,573 bytes, `097441b5…b11ae`, not signed |

No failure is left on this commit. Not done by anybody: listening on a real phone or a real Windows computer with this build.

## Going live, 30 December 2026

The owner asked for the push in the task's thread at 04:30 UTC, once everything passed, and for the Windows app and its place on the website at 04:58 UTC.

| Step | State |
| --- | --- |
| Database `deivox-social` | Live, 06:05 UTC. Migrations 0028 to 0037, all rows still there. Bookmark from before: `000000a5-00000e47-00005151-c22f864840bca9f1733d121b42d5b158` |
| Server `deivox-social` | Live, version `24953a2b-3fda-41f4-8de9-cc3fcaaf8467`, `invocation_logs` false, same bindings and secrets. Before: `015f3995-06c7-4b07-8055-6f441c09d6fe` |
| Website `deivox` | `SITE` `2f2654fbabf43aeeabca0dccc619a028a1d7b976`, built from `7c79923`, Worker version `83a61b53-67e7-482c-9e83-c87b928157d0`. Before: `54d74caa-b011-4ad5-8d44-725cec42003b`, site `e12d347` |
| GitHub release `deivox-v0.1.0-beta.5` | **Draft.** Claude's session may not publish releases, so the owner presses Publish |
| Downloads on `/get` | Still Beta 2 for Android and the earlier Windows preview, so that no link is dead. After the release is public: put `web/public/get.json` into the bucket as `app/get.json` and `web/public/get-windows.json` as `2f2654f…/get-windows.json`, with the schedule on until the .apk is in the bucket |
| Google Play | The signed bundle is the artifact `for-google-play` of run 52683380785. Uploading it in Play Console is the owner's |

## House rules: taking the agreement back (Dec 30, after the Beta 5 build)

- Asked once per account, as before. Settings now has "Take back my agreement"; from then on every post, comment, message and page edit is refused with `rules_required` until the person agrees again. What was posted stays.
- Server: `DELETE /v1/me/rules`, and `rulesAccepted` in the person's own `/v1/me`. No migration.
- In the website and the Android app. The Beta 5 APK and .exe in the draft release were built before this and don't have the button; the server rule holds for them too.
- Not live until the server and website are deployed again, server first.

## Published (Dec 30, 22:05 to 22:10 UTC)

- The owner published the GitHub release at 09:34 UTC, and says code 31 is in Google Play internal testing. Both files' digests on GitHub match this ledger.
- Get Deivox offers Beta 5 for Android (`app/get.json`, the APK was brought in by the site's own copy job, checked by SHA-256) and Windows (`get-windows.json` under the live site). Opened in a browser: both buttons are there and the APK download starts.
- The code 31 notice (`releases` table) sent direct installs to Google Play. Its link is now the hosted APK; name and text are the owner's and unchanged.
- The Scratch Deck plays live and writes nothing into a song: `docs/scratch-deck.md`. The News draft in `codex/beta5-distribution` says "Scratch Deck recording", which is wrong.

## The next update: `claude/deivox-web-next-update`

Integration 461097e, plus taking back the house rules agreement, plus `codex/owner-news-announcements`. Not live. Going live needs migrations 0038 to 0041, then the server, then the website, then an app build; and for automatic announcements the owner's webhook and `NEWS_RELEASE_WEBHOOK_SECRET`.

Not covered yet: the webhook announces the direct Android download only. It doesn't switch the Get Deivox page, and Windows and the website have no version record of their own. A Windows notice needs a new Windows build that knows its own version.

## House rules button and News post live (Dec 30, 22:39 to 22:50 UTC)

- On the owner's yes to both. Server: 2cb0fe5's four changed files over 48271cc, no migration. Website: `930516b`. News post `y_dhxehhc1ccvm`, not pinned.
- The Android test of the button failed now and then: the second time the rules opened, the answer had come and the screen still said "Loading…". `RulesPrompt` set its state from the network's thread when a test runs the screen; it now uses `Work`, as every other screen does. On a phone that code already ran on the main thread.

## Distribution and notification follow-up

### Verified release state

- Integration and publication metadata source: `db8cf4acd49589b54c43e5fbfe0c6b857409da4c`. [GitHub Beta 5 pre-release](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/tag/deivox-v0.1.0-beta.5) is public and targets `48271cc2392b8eeef26ac91fbf43b07ed3c54f64`. The [Android](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52683380785), [Windows and web](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52683380820) and [core checks](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/52683380798) succeeded on that SHA. The draft workflow verified APK package, version and signing certificate before attaching it.
- Downloaded both public assets in full and matched the attached SHA-256 files. There was no new build.
  - `Deivox-0.1.0-beta.5.apk`, 89,796,672 bytes, `345688f5e94bb4badb87e40add1b6451a14e9094aec38e18f98a25137f943db8`.
  - `Deivox-Windows-x64.exe`, 194,546,573 bytes, `097441b54179f1952ba08bec28ca9d0ed61bb2f5fba33825d6acd24cff1b11ae`. Unsigned portable x64 build.
- Google Play internal testing code 31 is owner-confirmed. The [existing opt-in link](https://play.google.com/apps/internaltest/4701677003797973693) reached Google sign-in. Delivery to an enrolled account was not independently tested.
- Live at the checkpoint: `/get` served snapshot `2f2654fbabf43aeeabca0dccc619a028a1d7b976`. `/get.json` read Beta 2. `/get-windows.json` read MIDI and VST3 preview v1. The Beta 5 hosted APK returned 404. Public `/v1/app` returned `{"newest":null}`. Signed-out News calls returned 401 and the live release composer required sign-in. No production writes occurred.
- The session could read GitHub releases and runs. GitHub Actions secret listing returned 403 and the repository workflows expose a draft job and a read-only live website check. Cloudflare R2 write access and a signed-in Deivox owner session are needed for the remaining live actions.

### Activate and verify the website downloads

From the repository root with authorized R2 access, get the currently served site SHA from the `x-deivox-site` header again. Back up the two existing metadata objects first. The commands below use the observed snapshot. If the snapshot rolls forward, update the Windows key and the verification SHA to match. Start with the two SHA-256-verified local binaries from the published release.

```sh
SITE_SHA=2f2654fbabf43aeeabca0dccc619a028a1d7b976
ORIGIN=https://deivox.risingsunresell.workers.dev
# APK points to a local copy that has passed sha256sum -c.
npx wrangler r2 object put deivox-site/app/Deivox-beta-5.apk --file "$APK" --content-type application/vnd.android.package-archive --remote
curl -fsS -r 0-3 -D - -o /dev/null "$ORIGIN/v1/app/Deivox-beta-5.apk"
npx wrangler r2 object put deivox-site/app/get.json --file web/public/get.json --content-type application/json --remote
npx wrangler r2 object put "deivox-site/$SITE_SHA/get-windows.json" --file web/public/get-windows.json --content-type application/json --remote
node web/test/beta-publication-check.mjs "$ORIGIN" "$SITE_SHA"
```

Before switching Android metadata, require `206` and `Content-Range: bytes 0-3/89796672` from the hosted APK probe. The scheduled importer reconciles against the currently selected APK and deletes other APK objects. Coordinate the short upload and metadata switch with the existing schedule so it cannot delete the staged Beta 5 APK. Verify the hosted file again after the switch. If activating through the importer instead, the intent is the same: do not point users at the hosted APK until the file resolves. For rollback, restore the previous file before its metadata if the importer has removed it. Restore the previous Windows metadata independently. No Worker deploy, database migration, Play rollout change or app rebuild is needed. The Windows page uses the public GitHub EXE directly.

The updated read-only publication gate checks both live metadata objects and both binaries. Local checks passed 14/14 (six publication, three download metadata, five hosting), with zero failures or skips. The live gate correctly fails at the stale Android metadata before activation. Run it again after the R2 writes. Use `NODE_USE_ENV_PROXY=1` if Node needs the environment proxy.

### Publish in Deivox with an owner session

The existing [News composer](https://deivox.risingsunresell.workers.dev/new-news) posts to `POST /v1/admin/news`. Check the News tab for an existing Beta 5 entry before posting. Leave the target blank because News targets only support Deivox content routes. Leave the post **unpinned** so it is available in News without creating a feed banner for current installations. The body renderer does not turn raw URLs into buttons. The Play account must already be on the internal tester list.

**Headline**

Deivox Beta 5 is available

**Body**

Beta 5 is available for Android and Windows x64. On Android, Calibrate Input helps you check your mic without changing the recording. USB recording is more reliable, and diagnostics now say when a phone cannot count dropouts. Beta 5 also adds Scratch Deck recording on Android, deeper BARVIS feedback and AutoChop previews, and public links for songs and artist pages.

If you installed through Google Play internal testing, update in Google Play using your enrolled account. For direct Android or Windows downloads, open deivox.risingsunresell.workers.dev/get. Android requires Android 12 or newer. The Windows EXE is unsigned, and MIDI and VST3 are experimental.

Before the website switch, the same copy can be used with the GitHub Beta 5 release page URL in place of the website address. Do not describe the old website download as Beta 5.

The [version composer](https://deivox.risingsunresell.workers.dev/new-release) posts to owner-only `POST /v1/admin/releases` and requires fresh authentication. Use code `31`, name `Beta 5`, note `Input calibration and USB recording improvements. Optional update.` and an HTTPS URL to the verified direct Android APK. Use the hosted APK after activation, or the exact verified GitHub APK URL if R2 access is still pending. No Play clients consume this announcement. Verify `GET https://deivox-social.risingsunresell.workers.dev/v1/app` shows code 31 and the correct URL after the five-minute cache. Verify the News post in a signed-in feed. Record the News ID and release code. The release endpoint upserts by code. News does not deduplicate on its own. If either post is interrupted, check the live state before retrying.

| Existing client | Discovery and destination |
| --- | --- |
| Direct Android with a lower code | Checked the public Beta 2 (code 28, source `5ce5f12107cb9657e30b26f830bf508e31d72dac`) and Beta 5 (code 31) source. Signed-in Social checks `/v1/app` at most every 12 hours. A newer code displays a dismissible feed notice. `Get it` opens the configured direct APK link. |
| Direct Android code 31 or higher | The strict greater-than check hides the notice. |
| Android from Play | The build skips Deivox's version check. Google Play manages updates through the internal track. |
| Existing Windows | Signed-in News is available. The previous public Windows preview (source `d2226b4d3ca11304aadb8b1489f3cf502f12cd8b`) and Beta 5 lack a version-aware update check or native version bridge. Windows users can get the verified EXE from GitHub now and from `/get` after activation. |
| Web | Signed-in News is available. The website already runs the Beta 5 site snapshot and has no installer notice. |

The client matrix describes version checks observed in source. A real upgrade on an older phone, the Google Play delivery and the Windows News surface require signed-in device validation once the publication is live.

### Separate maintenance update

Extend the existing draft workflow with an owner-approved publication step after artifact verification. Keep independent readiness for Android direct, Android Play, Windows and web. Gate direct platforms on published artifact hashes and their own live link probes, Play on the verified internal track code, and web on its served snapshot. Keep the draft workflow's existing artifact provenance checks. Use the publication/verification event or an authenticated manual retry. Avoid adding recurring jobs or paid services.

Reuse the existing release and News tables and authenticated Team controls. Upsert a release by platform, channel and version. Give each release News item a stable release key so retries cannot create a second post. Add owner-only editing and withdrawal in Team. Keep the existing signed-in role checks, fresh authentication for release actions, and audit trail. Preserve `/v1/app` for legacy direct Android clients. A later Windows build needs a narrow native version bridge, local per-version dismissal and a verified destination that opens in the default browser. Keep Play under the store's update management and treat web release news independently. All notices stay optional. Forced updates require separate security policy authorization. No production maintenance workflow or client change was activated in this checkpoint.
