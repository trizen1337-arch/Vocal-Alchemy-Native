# News announcements and release notices

## Owner controls

From a phone or desktop, sign in to the Deivox website with the owner account. Open **Feed → News → New announcement**, or open `/news` directly. Add a title, optional text and an HTTPS link. The text supports **bold**, *italic*, paragraphs and lists whose lines start with a hyphen. Select **Preview announcement**, then **Publish announcement**. Use **More options** for a picture, an existing in-app destination or a published Android version code.

Existing News cards offer **Edit**, **Pin**, **Unpin**, **Archive** and **Delete**. **Show archived** opens the archive, where **Restore** brings a card back without pinning it. Pinning a card replaces the existing pin. Delete removes the content and picture. A deleted release-linked story keeps its version key to prevent webhook replay from bringing it back. The management routes require the signed-in owner. Existing readers still use the same News endpoint, internal destinations and pinned card. Older Android versions receive plain text on new formatted announcements.

Until the web and Worker changes are deployed, the existing website composer is available under **Me → Team → Write news**, or by signing in and opening `/new-news`. That legacy screen does not provide the expanded management features. Beta 5's manual version notice is already live at code 31. To use the new composer to publish its News once, enter `31` as the published version code and check the News list first for a manually posted Beta 5 story. Beta 5 predates the manifest and is ignored by the webhook.

The live Beta 5 notice was observed with a Google Play internal-test URL. That specific notice is delivered to older **direct** Android installations. Play builds already delegate updates to the store. The owner can correct the existing code 31 entry in **Me → Team → Tell people of a new version** using the checksum-verified direct APK URL. Updating the same code does not create a second version record.

## Publication integration

The existing draft release job attaches `Deivox-release.json` after it verifies the Android APK, its signing certificate and package version, and the artifact provenance. The owner still publishes the GitHub release. An optional repository webhook handles GitHub's `release.published` event, verifies the signature and repository, requires an uploaded manifest matching the tagged release, and probes the direct APK before any writes.

The Worker creates the existing Android version notice and an unpinned News story together. The version code deduplicates signed event redeliveries and owner-authored linked stories. A previously published manual notice keeps its owner-provided copy and link. The trigger announces the verified direct Android download only. Play, Windows and web remain independent of that event. The owner can announce them manually. Automation adds no periodic job and runs only for published releases.

## Rollout and recovery

1. Rehearse against staging. Apply additive migration `0038_news_announcements.sql` through the existing D1 migration process before deploying the Social Worker and then the web site. The migration adds nullable format and release-code fields and a link with an empty default. It makes no changes to existing post or version contents. No Android build is needed.
2. The webhook is disabled until the Worker has the `NEWS_RELEASE_WEBHOOK_SECRET` secret. Create an owner-managed GitHub repository webhook for **Releases** with JSON content type, the same secret, and the Worker URL ending in `/v1/webhooks/github-release`. Protect the secret through the existing Cloudflare and GitHub configuration interfaces. Enable the webhook only after verifying the staging and live manual paths.
3. On an eligible release, verify that the delivery received a success response and that the News story and `/v1/app` entry match. If GitHub delivers the event before its files reach the download edge, the Worker returns an error without writing. Redeliver the event after the asset resolves. Owner changes, archived posts and withdrawn posts persist on redelivery. A manual release announcement remains available through **News** without webhook setup.
4. To roll back, disable the webhook and restore the previous web and Worker deployments. The older Worker can use the expanded table. Keep the additive migration and the new content. Archived and removed statuses remain hidden by the original reader's live filter. Old reader versions display the plain-text body.

Validation commands from the repository root:

```sh
(cd social/worker && npm test)
(cd web && npm test)
node web/test/news-browser.js
```

The browser check uses the existing local demo Worker and Playwright. It exercises the News tab at phone and desktop widths and checks that a listener has no management controls.
