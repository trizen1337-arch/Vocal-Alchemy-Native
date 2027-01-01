# DX-BV3-A05 · Replacement validation

Codex repeated the available checks after GitHub returned 422 for the phone-only abbreviation a69d1073 and no deepseek/barvis-v3-a-validation ref. This is a replacement record, not an attestation from an independent reviewer. Preserve the phone branch for later comparison.

## Source

The [inventory and task record](V3-A.md) covers Android, browser and Windows. Verified ancestry from 7312f23 through A01 6a61a45, A02 ffe33a9, A03 d50e9d1, A04 3c99d797462ed0cca7ee0a01b834f0697ed6fa20 and handoff 56a043e5acf09857201bba82f73dc6d65d0cd0cd. The isolated codex/barvis-v3-b candidate also includes the limited Phase B Studio UI. The newer release/beta8 at 0fb200f was not merged. Reconcile before release.

## Focused evidence

- Linux, JDK 21, Kotlin 2.2.21 and JUnit 4.13.2. Compiled the shared Kotlin package, Phrases and four test classes as in V3-A. From app, `java -cp "$CP" org.junit.runner.JUnitCore org.paw.app.barvis.{BarvisTest,HowToTest,TalkTest,FoundationTest}` passed 32/32. Includes role ambiguity, unknown audio, unsupported amounts, project uniqueness, partial results and failed or malformed handoffs.
- `BARVIS_TEST_MODULE=/tmp/bvjsout/barvis.mjs node web/test/barvis.test.js` passed 4/4 using the existing compiled A04 parser, unchanged module sources and actual ear.bin. Includes 486 retained phrases, mocked Windows host toggling, registration of outside routes and partial dispatch. No UI or real plug-in host inferred from this.
- `node web/studio/sync.mjs` synchronized 139 files. `node --check web/test/barvis-song.js` passed. `git diff --exit-code 7312f23 HEAD -- app/src/main/assets/barvis app/src/test/resources/barvis` confirmed unchanged training and inference fixtures.
- `c++ -std=c++17 -Iapp/src/main/cpp desktop/vst3/live-test.cpp -o /tmp/bv3-live && /tmp/bv3-live` passed the synthetic routing fixture on Linux. Actual Windows host, MIDI and plug-in restore remain untested.
- Compiled parser probes returned the correct literal slot for Night Sky, a two-step tempo and missing Ghost request, and an open-song plus recording request for MissingQuartz. The parser alone reduces “mute guitar and bass” to guitar. The Studio card must reject the compound request before executing. Verify this in the actual UI.
- Under-18 access remains disabled. The eligibility matrix is proposed policy only. Social suggestions and help links still need server capability gating and both direct and indirect navigation tests before any youth activation. No age flags changed.

## Boundaries

Use the separate A06 physical card on codex/barvis-v3-a06-device-checks for microphone handback, recording persistence, USB, real Windows inserts and two-account ownership. Android SDK and a full compiled Studio site were unavailable locally. No live inference, publication, deployment or production data changes.

## Confirmed build blocker

High severity. The [initial Studio compile](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53173154818/job/164659678458) failed at generated BarvisStudio.kt:173. Phase A read Track.tune without importing its model extension. Commit fa19494 adds only that import. The initial [Android run](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53173092300) was stopped after the shared build failure to avoid competing with the corrected candidate. It is not a pass.

## Phase B handoff

DX-BV3-B01/B02 first-release subset, Codex, codex/barvis-v3-b. Implementation b13b70f and layout checkpoint c22e54c0950531c779ee47b4fc51425b7adf6394. Files owned under app/src/main/kotlin/org/paw/app/ui are SongScreen.kt, SongUi.kt and BarvisCard.kt, plus BarvisSnapshots.kt in app tests and web/test/barvis-song.js. The A05 import fix is separate.

The labelled BARVIS control opens without speech. Menu and mic shortcuts remain. On narrow screens the card shares the workspace vertically. Wide screens at 1120 dp or more use a side panel. Minimize keeps only the static HowTo topic within SongUi. BARVIS resumes the topic without rerunning it. Close discards the topic. Quick commands dismiss. The new Compose case follows a Tune explanation into the inspector, minimizes it, closes the inspector and checks that reopening help neither replays the action nor starts speech.

Only the initial visibility and explanation work was authorized. Guides, proactive suggestions and new modes are deferred. Check narrow portrait, landscape with keyboard, text scaling, keyboard navigation and screen reader focus on real clients before approval. No merge or deployment approval.

## Integration evidence

- [Web c22e54c](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53173791972) passed. [Android c22e54c](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53173795153) hit a host latency result of -1. Local repeat without code changes passed 55 checks at 1500, and the host rerun passed. Android then caught a shadowed opened array. 4b456f998795721291f9f9ead5e8e466adfcdae8 disambiguates the BARVIS destination in MainActivity.kt.
- [Android 4b456f9](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53176663669) compiled both variants and passed package verification. The Compose step timed out and barvis_learns_only_with_a_yes failed at the offscreen Send action. e52067061301d5368c93da8cb3c781e02b66bf69 presents consent in place of the card body. No test was weakened.
- [Web e520670](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53182274860) passed eight applicable jobs, including the Studio build and both browser engines. Desktop, Windows, bundle and deployment paths were skipped. [Android e520670](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53182271952) passed native host checks, Play and direct compilation, APK and signature verification.
- Final Android JVM and Compose result on e520670 was 981 completed with one failure. BeatPageSnapshots.make_a_beat_shaped ran out of Java heap. No BARVIS failures were reported. Reproduce with `tools/unit_tests.sh --tests '*BeatPageSnapshots*' --tests '*BarvisSnapshots*'` on a configured host and repeat the full suite before release. Do not waive the heap failure. No unrelated Beat Maker changes here.

**Status** IMPLEMENTED, partial verification. Conditional for isolated testing only. Physical speech, changing selection during recognition, USB handback, shared project authorization, retake cancel, undo and Windows VST routing require device validation. No merge, deployment or release approval. Community work is a separate branch based on the identical e520670 source.
