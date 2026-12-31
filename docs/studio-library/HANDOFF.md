# Studio Library — Android, web, Windows candidate

Base: claude/deivox-web-dx-one-app at cb9c92f4d178959f70006f8c69367195416e48d4. Isolated feature branch; no Beta 6 merge or production deployment.

## What exists
The existing `/v1/shared` contract already provides member invitations, turn-based editing, versions, project download, and a recoverable lease. Reuse that; do not introduce a second identity or project service. The active editor's lease can survive a disconnect for ten minutes, which is not online presence.

## This patch
- Android: All / Mine / Collabs filters in the existing project library; device copies and member/invitation server records in the same time-sorted list, matched on shared ID, never title.
- Local copies remain visible without an account or network, including multiple local copies. Remote-only accepted open songs enter through the existing SharedDesk path. Invitations, requests and published projects open their existing detail page. Start Collab reuses the existing invitation workflow.
- Existing recording, project creation, offline file operations, publishing and turn/version rules unchanged.
- Presence is member-only and indicates the editing holder, not every viewer. Add a backward-compatible `inStudio.live` field requiring a heartbeat within 60 seconds (existing editing heartbeat is 40 seconds). Do not shorten or transfer the ten-minute lease. No database migration. Android only uses the live flag; old servers omit it and display no live indicator.
- Refresh every 15 seconds only while Studio Library is composed, foreground and connected. Clear fetched rows and presence on account change, disconnect, background or failed refresh. Offline uses device copies only, not cached account metadata.

## Verification gate
- Added worker test for expiry distinct from lease, renewal, leave and invitee privacy.
- Added Kotlin aggregation tests for ID matching, filters, offline copies, duplicates.
- Run worker `npm test` from social/worker and Android `./gradlew :app:testDebugUnitTest :app:compileDebugKotlin` in a real checkout. Confirm web Studio build still compiles the shared ProjectListScreen source. A connector-only review is not a successful build.
- Device test with two member accounts: invite, accept, open a cloud-only project, verify presence while editing, close and refresh, disconnect editor and wait for expiry, disconnect observer and verify local projects, reconnect, switch account, test rejected access and local fallback, verify project file operations and new song/beat unchanged.
- Next phase: direct invite action from an existing project's DAW menu and two-account device validation. Do not enable concurrent editing or change youth restrictions without separate approval.

No protected UI replication; existing Deivox components and typography retained.

## Web and Windows extension
- The WebStudio Kotlin view passes the same StudioLibraryState to ProjectListScreen. The browser bridge uses the existing authenticated /v1/shared?tab=mine endpoint, bounded polling and immediate cancellation/clearing on sign-out, account switch, hidden Studio, network loss or disposal. Opening uses the existing SharedDesk; invitation and details navigation use existing social routes.
- Windows Electron already embeds web/public and the matching WASM Studio artifact. Added a desktop routing check for the new local module and the real authenticated shared-project request. No second UI or native audio changes. Validate the packaged EXE using the existing Windows workflow, not a browser-only build.
- /get now explains independent platform releases, portable Windows and local/shared project access; download fetches bypass the HTTP cache. Verified GitHub Beta 5 APK/EXE metadata remains unchanged until a published replacement is verified. Beta 6 tag was not found during this review, and no new installer has been verified.
- Release news draft: docs/studio-library/NEWS-DRAFT.md. Do not publish before the release and two-account checks.
