# DX-DEVTOOLS-001 — Live UI Previewer v1

**Branch:** `codex/devtools-ui-previewer`  
**Founder base:** `integration/beta8-founder-testing` at `21b46d1481898564d0828643e5387c3519386ada`  
**Scope:** developer tooling, no UI redesign, no release version change, no deploy or live data.

## Audit and approach

| Existing infrastructure | Reused in v1 |
| --- | --- |
| `web/test/serve.js`, `social/worker/demo/serve.js`, `town.js`, `paint.js` | Loopback-only real website Worker and in-memory SQLite/R2 demo town; invented accounts, artwork, songs and local membership toggles. |
| `web/test/look.js`, `social-layout.js`, `picture-editor.js`, `lessons-browser.js` | Existing real routes, selectors, viewport conventions and lessons asset interception. |
| `web/test/demosong.js`, `studio.js`, `studio-library-browser.js`, `barvis-song.js` | Existing IndexedDB demo song and actual Compose-on-web studio bundle; real room controls, no second DAW implementation. |
| `app/src/test/kotlin/org/paw/app/snap/SnapshotBase.kt`, `Fixtures.kt`, `DemoTown.kt`, `ShadowEngine.kt`, area snapshot classes | Existing real Compose UI mounted in a JVM test Activity with Robolectric/Roborazzi, fake audio engine and local server. |
| `tools/snapshots.sh`, `tools/contact_sheet.py` | Targeted Gradle filters remain compatible; new runner gives explicit per-screen capture folders and a browser-readable before/after comparison. |
| `web/wrangler.jsonc`, `desktop/package.json`, Android source sets | Website/desktop packages include `web/public`, not `tools/ui-preview`. Android preview code is test-only; Gradle properties only configure unit tests. |

There is no alternate design system, fake component gallery or new service. Website editing is reloading real production UI scripts; Android uses existing JVM Compose screenshot previews rather than adding Android Studio @Preview copies. All fixtures are local. The current release build and Actions branch filters were left alone. All inspected push-triggered workflows exclude the designated devtools branch.

## One-time setup

Use a separate worktree so you do not disturb an ongoing release:

```sh
git fetch origin codex/devtools-ui-previewer
git worktree add -b devtools-local ../deivox-ui-preview origin/codex/devtools-ui-previewer
cd ../deivox-ui-preview
```

Node >=22.5 with node:sqlite is required. On Windows PowerShell or Debian with a desktop/browser:

```sh
cd web
npm install --no-save --no-package-lock --no-audit --no-fund playwright@1.66.1
npx playwright install chromium
cd ..
```

Debian may additionally need the browser's system packages (the existing CI uses `npx playwright install --with-deps chromium`). A working local Chromium can be specified via `BROWSER_AT`. This is a one-time development dependency, no AI services.

Studio, Studio Library and BARVIS require the actual compiled `web/public/studio` folder. Reuse a **matching Beta 8 commit** Website checks CI artifact named `studio`, extracting its contents to `web/public/studio`, or build locally with the existing `web/studio/build.sh` (JDK, Gradle, Emscripten, Node/esbuild and the project's build dependencies). Windows can build in WSL/Debian or use the artifact. Do not mix artifacts from different versions. Ordinary Pulse, Radio, profile, cropper, membership and picture lessons do not need that build; lessons read the app's own assets.

Android requires the repo's existing JDK/SDK 36, target SDK/NDK and Gradle/Robolectric dependencies; see `app/build.gradle.kts`. No APK installation, signing key, emulator or native microphone is needed for these JVM snapshots. The first Gradle run may still be lengthy; later runs reuse the Gradle daemon/cache.

## Quick commands

From the repository root, same Node commands on PowerShell and Debian:

```sh
# See a live Pulse preview; saves CSS/JS cause a full page reload.
node tools/ui-preview/run.mjs web pulse phone after --live

# Capture an unmodified baseline, make your edit, then capture after.
node tools/ui-preview/run.mjs web pulse phone before
node tools/ui-preview/run.mjs web pulse phone after
node tools/ui-preview/compare.mjs web pulse phone

# Targeted views — no release package.
node tools/ui-preview/run.mjs web studio desktop before
node tools/ui-preview/run.mjs web library tablet after
node tools/ui-preview/run.mjs web barvis 390x844 before
node tools/ui-preview/run.mjs web membership phone before --member
node tools/ui-preview/run.mjs android studio phone before
node tools/ui-preview/run.mjs android studio phone after
node tools/ui-preview/compare.mjs android studio phone
```

Screen names: `studio`, `library`, `pulse`, `radio`, `barvis`, `lessons`, `profile`, `cropper`, `membership`.

Viewports: phone 412×868, tablet 800×1100, desktop 1280×800, or custom WIDTHxHEIGHT with both dimensions 320–2400. Web units are CSS pixels; Android units are dp rendered at 160 dpi for explicit preview runs. Existing default Android snapshots (411×923 dp at 420 dpi) are unchanged. On Android each selection runs only the named existing test methods plus the usual Gradle prerequisites, not the full test suite.

`--member` marks the active demo account premium for 14 days in that isolated town, never on a live server. The Android membership selection captures both free and paid states using existing snapshots. Each browser run starts a new demo town and disposable context, so it never reads a user's normal browser storage. Requests are restricted to the exact local origin, service workers blocked, external WebSockets closed, Chromium DNS restricted to localhost; external links may not work. No auth keys or Wrangler secrets needed.

Open the printed `compare.html` in a local browser. Captures are in `tools/ui-preview/output/<platform>/<screen>/<width>x<height>[-member]/before|after/`. Output is git-ignored. The comparison matches PNG names and marks missing counterparts; it is visual/side-by-side, not a pixel-diff scoring system. Use the same platform, size and membership state across both phases. Running the same phase replaces its capture names. **Save baseline before making changes.** Live reload reopens the selected fixture state and updates its phase; use `after --live` for iteration. Closing the browser exits the live session. Do not treat a partially failed capture as a validated screenshot.

## Screen coverage and limits

| Screen | Website | Android |
| --- | --- | --- |
| Studio/DAW | Real seeded Demo Song with tracks and takes, existing room controls | Real SongScreen, default/add controls |
| Studio Library | Real studio list, seeded local project and existing demo-town collaboration | Existing populated project list and signed-in empty Studio Library test |
| Pulse | Real feed with demo songs and cover art | Existing home feed snapshot |
| Radio | Real Radio route and fixture queue | Existing Radio screen |
| BARVIS | Real chat and local help response from the built module | In-song menu, chat, answer and control paths with fake ears |
| Lessons | Real lesson index and first picture step via local assets | Real lessons list, steps and completion |
| Profile | Demo artist profile | Profile and edit profile |
| Cropper | Existing profile image editor, real canvas | Real PicturePick/Cutter dialog with synthetic local bitmap |
| Membership | Free or premium demo account | Existing free and paid membership captures |

- Reload is full-page, not component HMR. Edits in public CSS/HTML/JS are seen without a build. Kotlin shared studio UI still requires rebuilding its browser bundle, and Android changes still require a targeted Kotlin/test compile. No instant native Compose Live Edit is promised.
- Android custom screen sizes are opt-in and change the Robolectric configuration before the host Activity starts. Some pre-existing interaction tests may be device-layout sensitive; do not weaken them to make screenshots pass. Tablet/desktop Android layouts are simulated, not actual Windows/macOS rendering or hardware certification.
- Native cropper capture opens the actual dialog using an in-memory bitmap; photo picker/restoration, permissions and save lifecycle still require device testing.
- Browser fixture dates and server clock move with real time. Screenshot pixels may change from clocks/counters as well as design changes. The fixture data itself is synthetic.
- Raw Termux is **not** an officially supported Playwright/Android SDK host. On a phone with Node 22.5+ running in Termux/Debian, use the existing loopback-only development server for manual web preview if automated Chromium is unavailable:

```sh
node web/test/serve.js 8788
```

Open `http://localhost:8788/dev/as/sots` on that phone, or append `?to=/radio`, `?to=/studio`, `?to=/u/kaylo`. For the cropper use `http://localhost:8788/dev/as/kaylo?to=/edit-page`. Refresh after edits manually. This fallback lacks Playwright's external request guard, viewport automation, live reload and screenshot comparisons; it still uses the demo API and never the production Worker. Stay on local pages and do not follow external links. Do not expose the demo server to the network. Use Windows/Linux desktop for automated rendering.

## Validation / handoff

Run:

```sh
node --test tools/ui-preview/config.test.mjs tools/ui-preview/demo.test.mjs
node --check tools/ui-preview/web.mjs
node tools/ui-preview/run.mjs web pulse phone before
node tools/ui-preview/run.mjs web cropper phone before
node tools/ui-preview/run.mjs android cropper phone before
```

Verified in the implementation environment: config tests (3 passed), real loopback demo server smoke (1 passed, including sign-in, feed, radio and membership), JS syntax and before/after HTML generation using disposable PNGs. The environment had no working local browser executable (Chromium launcher exists but its binary is absent), no full Android SDK/Gradle checkout and no compiled studio bundle. Browser screen capture was attempted and blocked at launch. Android compilation, screenshot rendering, viewport behavior, live-reload interaction and Windows/Termux execution remain pending on a configured dev machine; no claim of visual parity until the PNGs are inspected. A few large binary assets were truncated by repository transport in the temporary verification checkout; no modified source assets are committed.

Next: on the founder's PC run the Pulse and cropper phone captures and compare, then Android cropper and Studio Library, then Studio/BARVIS using a matching bundle. Spot-check tablet/desktop. Report any selectors or Robolectric configuration issues before changing the release branch. Do not merge this tooling into Beta 8 without explicit review.
