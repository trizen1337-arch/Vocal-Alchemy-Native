# DX-DEVTOOLS-001 — Android-first UI preview

**Devtools branch:** `codex/devtools-ui-previewer`  
**Initial founder base:** `integration/beta8-founder-testing` at `21b46d1481898564d0828643e5387c3519386ada`  
**Scope:** private-to-your-phone local developer tool and read-only, manually triggered GitHub renders; no production data/APIs, no deployment, no Beta 8 merge.

## Start on Android (no PC)

Use the Termux/Debian shell you already use for Deivox. Node >=22.5 must include `node:sqlite`, as required by the project's existing demo town. For fresh native Termux, install the current packages via `pkg install git nodejs gh`; if Node's SQLite module is absent, use your Debian environment with a current Node binary. Verify:

```sh
node -v
node -e "require('node:sqlite'); console.log('SQLite ready')"
```

From your existing Deivox checkout, make a separate worktree once, without changing its branch:

```sh
git fetch origin codex/devtools-ui-previewer
git worktree add --detach ../deivox-ui-preview origin/codex/devtools-ui-previewer
cd ../deivox-ui-preview
node tools/ui-preview/dashboard.mjs
```

Alternatively clone the isolated branch into a new folder: `git clone --single-branch --branch codex/devtools-ui-previewer --depth 1 https://github.com/trizen1337-arch/Vocal-Alchemy-Native.git deivox-ui-preview`.

Open **http://localhost:8790/__preview/** in Chrome or another browser on the same Android phone. Keep Termux's terminal running; Ctrl+C stops the local server and demo process. If that port is already in use, pass an unused port (e.g. `node tools/ui-preview/dashboard.mjs 8791`) and use the printed localhost URL. Do not expose it to a LAN or use a tunnel.

The dashboard does not need Playwright, Android SDK, Wrangler, secrets, or a desktop. The original PC-side CLI remains optional.

## Everyday workflow

1. Select Pulse, Radio, Studio, Studio Library, BARVIS, Lessons, Profile, Image cropper or Membership.
2. Pick Phone, Tablet, Desktop or a custom viewport (e.g. 390x844), and a synthetic free/premium account.
3. Tap **Open web preview**. The production web app itself is mounted in the local frame at the chosen CSS viewport; fit/actual-size only changes its display scale. You can interact with it.
4. Make changes with your coding agent on this branch. If those edits were made remotely, stop the server, fetch and advance the separate worktree to the new branch tip; do not discard local edits:
   ```sh
   git fetch origin codex/devtools-ui-previewer
   git switch --detach origin/codex/devtools-ui-previewer
   node tools/ui-preview/dashboard.mjs
   ```
   For edits to local public CSS/JS/HTML, auto-refresh polls source changes and reopens the selected fixture. Reload also works manually. This is full page reload, not component HMR.
5. For Android Compose or a saved before/after screenshot, use Remote captures below. The web frame is **not** a native Compose emulator and cannot promise Android parity.

Demo accounts and project storage are disposable. Studio is seeded once in this localhost origin using the existing demo take/project fixture; to reset the local song, clear site data for this preview origin only and restart. The demo server's accounts reset on restart. Do not open your real Deivox account or import personal songs here. Plug-ins, microphone capture, external speech recognition, payment and Google auth are not part of this visual preview.

### Studio/Studio Library/BARVIS on the phone

Those three surfaces require the project's actual compiled Studio web bundle from the same shared source version. The dashboard reports when the bundle is missing. No need to compile Kotlin or Emscripten on Android:

- Set Remote target to **Studio web bundle**, then follow the run/download steps below.
- Downloading that successful run installs its generated Studio subtree to `web/public/studio` in this worktree. Reload. A source-matching bundle can be reused for many CSS-only edits; rebuild when shared Kotlin, BARVIS or engine sources change.
- Pulse, Radio, profile, cropper, membership and picture lessons work without the bundle. Lessons use the existing app lesson assets, not mocked illustrations.

## Remote targeted renders from your phone

The workflow is named **DX UI preview**. It has only `workflow_dispatch`, read-only permissions, a per-ref concurrency group, and an exact branch guard for **every job**. No APK/signing/release/deployment steps or production secrets. One selected test group runs per Android capture; the website capture similarly renders one selected screen. Standard runner/build dependencies are used, no AI services.

GitHub requires a manual workflow to exist on the default branch. The founder explicitly approved registering only this same guarded workflow file on `main`; all app and dashboard changes remain on the devtools branch. Running it on main or any other branch skips both jobs. No automatic event triggers are configured.

### A. Launch (mobile browser or Termux)

From the dashboard, choose target **Android Compose**, **Website screenshot** or **Studio web bundle**, plus screen, viewport, capture phase and (web only) membership. Tap **Copy run command** and paste into Termux. Authenticate GitHub CLI once if needed, using its own device-login flow:

```sh
gh auth login
```

Example for a native screen:

```sh
gh workflow run dx-ui-preview.yml --repo trizen1337-arch/Vocal-Alchemy-Native --ref codex/devtools-ui-previewer -f target=android -f screen=library -f size=phone -f phase=before
gh run list --workflow dx-ui-preview.yml --branch codex/devtools-ui-previewer --limit 5
```

Or tap **Open GitHub Actions** in the dashboard, select Run workflow, select branch `codex/devtools-ui-previewer` (not main), set the fields, and run. You must be signed in as the repository owner/collaborator. If the Run workflow button is missing immediately after registration, refresh once GitHub has indexed the workflow.

### B. Retrieve and view

After the selected run succeeds, copy the numeric run ID from its URL or `gh run list`. You can follow it with `gh run watch RUN_ID`. Enter it in the dashboard and copy the download command, or run:

```sh
node tools/ui-preview/remote.mjs fetch RUN_ID
```

This invokes authenticated `gh` locally (no browser token or server credential), validates workflow name, exact branch, success and source SHA, then imports the capture into the selected before/after folder. Studio-bundle runs install the generated web studio instead. A failed or unrelated run is refused.

Choose the same target/screen/size and fixture in the dashboard and tap **Refresh comparison**. It pairs PNG names, shows the source commit for each side and marks missing images. Capture **before** editing, capture **after** the edit, download each successful run. The comparison is visual/side-by-side, not a pixel-diff score. Artifacts expire after 14 days; local imported captures persist and are git-ignored.

Manual fallback: Download a successful capture artifact from GitHub Actions, unzip it into a folder on the phone and run `node tools/ui-preview/remote.mjs import EXTRACTED_FOLDER`. It validates capture metadata and PNG headers, but unlike authenticated fetch cannot independently validate the GitHub run provenance. The bundle should be imported via authenticated fetch.

## Reused infrastructure / surface coverage

| Screen | Dashboard live web | Native remote targeted snapshots |
| --- | --- | --- |
| Studio / DAW | Real seeded Demo Song, actual Studio room | TracksSnapshots.song_portrait / song_add_portrait |
| Studio Library | Real project list and demo town collaboration | ListSnapshots.projects_portrait / an_empty_studio_offers_three_ways_to_begin |
| Pulse | Real demo feed and cover art | SocialScreens.home |
| Radio | Actual local radio queue | SocialScreens.radio |
| BARVIS | Real local typed chat, existing code | BarvisSnapshots.barvis_in_a_song |
| Lessons | Real lesson list and interactive picture steps | SocialLessonSnapshots.goneThroughToTheNextOne |
| Profile | Actual demo artist profile | SocialScreens.someone / edit_page |
| Cropper | Actual picture editor and canvas | PreviewCropSnapshots.cropper |
| Membership | Free or premium demo fixture | SocialScreens.membership / a_member |

The web preview uses `web/test/serve.js` with an explicit opt-in dashboard hook and the real Worker and `social/worker/demo/serve.js` demo town. The dashboard's assets live outside `web/public`. Native rendering uses the pre-existing real Robolectric/Roborazzi Compose harness, shadow engine, fixture and test-only capture configuration; no second UI implementation. Android sizes are dp at 160 dpi for custom snapshot runs, not certified device screenshots. Website screenshots use the existing Playwright suite on GitHub-hosted runners, not Playwright on the phone.

Live preview security: server binds 127.0.0.1 only; the special mode checks Host and browser fetch site, disables the normal demo sign-in redirect, sets fixture cookies only via same-origin POST, modifies CSP framing only in developer responses, limits browser frames and resources to the same local origin, blocks external redirects, new windows, external link clicks, service workers and browser microphone/speech and payment/auth routes. The standard website/deployment headers remain unchanged. The local Worker binding points only at the demo process, with synthetic data. The GitHub Actions link in the dashboard is an explicit developer action, not an app request.

## Optional existing PC/Linux CLI

```sh
node tools/ui-preview/run.mjs web pulse phone before
node tools/ui-preview/run.mjs android studio phone after
node tools/ui-preview/compare.mjs android studio phone
```

These still require local Playwright browser or Android SDK. They are no longer the primary launch path. Remote web captures and the native workflow use the same CLI. The first Android render must compile the relevant debug and test sources and fetch dependencies, so can take several minutes; it is not instant native live-edit. Custom layouts remain simulated and may expose assertions in existing tests. Do not weaken tests just to capture a frame.

## Validation and handoff

```sh
node --test tools/ui-preview/config.test.mjs tools/ui-preview/demo.test.mjs tools/ui-preview/dashboard.test.mjs
node --check tools/ui-preview/dashboard.mjs
node --check tools/ui-preview/dashboard.js
```

Local implementation verification: six tests passed (viewport options, exact-origin route allowance, selected Android test mapping, actual demo sign-in/feed/Radio/membership, dashboard HTTP/host/origin and fixture guards, and capture manifest import). The workflow YAML is checked for manual-only trigger, exact branch guards and read-only permissions. Browser E2E fixture selection/frame layout is included in the remote web job; the execution environment lacks a functioning Chromium executable and full Android SDK, so actual screens and native compilation still need their first successful remote runs. No claim of visual parity or working physical Termux setup until verified on the phone. If a remote render fails, inspect its log, fix the devtools branch only and rerun the selected screen.

Release boundaries: no app UI redesign, production configuration change, signing key, deployment, release build or Beta 8 merge. Public website/desktop asset package content stays unchanged except generated standard Studio bundles on the local device, which are not committed. All dashboard scripts, tests and imported captures are outside those packages.
