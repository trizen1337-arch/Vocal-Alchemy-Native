# Pre-consolidation assignments

These are the owner-supplied scopes, recorded for the consolidated beta.

## P0-003 First 100 Beta Enrollment

Reuse Google authentication and account continuity. Preserve existing accounts, invitations, password sign-in and reviewer access. Registration stays adult-only. Offer optional Android beta participation during onboarding and collect a verified Google account email with consent, including non-Gmail accounts. Provide an owner approval queue with pending, approved, enrolled, declined, withdrawn and waitlisted states. The configurable Play internal testing capacity starts at 100 and includes existing and manual testers. Prevent duplicate enrollment and concurrent capacity overruns. Export approved addresses for Play Console. Show the Play opt-in link only after owner or authoritative enrollment confirmation. Support withdrawal and the waitlist. Explain the flow in the app. Keep browser, Windows, direct APK and guest Studio accessible independently of the Play cohort.

## P0-004 Universal Music Sharing

Reuse existing public-song and artist-profile URLs where possible and establish consistent canonical links. Published songs and public artist profiles need share and copy-link actions, using native Android sharing, Web Share where available and clipboard fallback. Recipients should be able to listen to publicly shared music without accounts, invitations or enrollment. Include artwork, titles and artist names in previews. Preserve old links and keep private tracks, drafts, stems, deleted content and restricted accounts out of public routes. Verify on phone and desktop browsers.

## Windows download publication

The Windows panel was merged into the website source at `018334b26e48ef7f9d1319c81d1dfd25f9e2cdff`. Website run `52419562337` completed and published `27b2518307f2bc94ecbf1e99dad3fc41d8714c34` to `claude/deivox-web-site`. That snapshot contains the Windows EXE link, Play internal testing link and direct APK alternative. The public Windows release asset answered a range request with HTTP 206.

A direct public fetch of live `/js/get.js` matched the older snapshot `e12d347131dadb65c6eb0ab7942b7ef4d238f20a` byte for byte. It did not match `27b2518`. GitHub builds and pushes snapshots, but the hosted Worker serves the bucket's `current` pointer. Its scheduled sync reads the configured `SITE`, copies up to 40 missing files per run from the generated commit, then changes `current` when the snapshot is complete. The public evidence establishes that activation is behind. It cannot establish the configured `SITE`, schedule state or sync error without the Cloudflare settings and logs.

After release approval, publish the chosen integrated website source through the existing `[site]` workflow. Take the generated commit printed by the site job and use it for the hosted Worker's `SITE`. Preserve the existing `FILES` and `SOCIAL` bindings. Let the scheduled copy complete, then run the check below. The optional `x-deivox-site` header reports the actual asset snapshot, and the check also compares the script bytes and verifies the download URL. The already-built `27b2518` snapshot is evidence of the fix. Use the eventual consolidated site's generated SHA for release.

```bash
node web/test/beta-publication-check.mjs https://deivox.risingsunresell.workers.dev GENERATED_SITE_SHA
```

Migration `0034` belongs to account continuity. Allocate later migrations only after checking the active branches. No full consolidation or production activation is part of these assignments.
