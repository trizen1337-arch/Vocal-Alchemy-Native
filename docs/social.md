# Social (branch claude/social-stages)

The whole social plan, built on top of alpha 16 (`claude/alpha16-effects-library`, fd3917e).

## Shape

- **Backend:** `social/worker/`, one Cloudflare Worker with D1 and R2. All seven stages, offline
  tests (`npm test`, no installs). Deployed Dec 24 without R2 yet. See its README for routes, rules and deploy steps.
- **App:** `app/src/main/kotlin/org/paw/app/social/`. Social is the app's frame, the way Rap Fame
  does it: Feed, Judge, Studio, Crews and Me along the bottom. Studio, the middle tab with the record
  dot, is the song list exactly as before, and songs still open full screen with no tab bar.
  Signed in, the app opens on Feed; signed out, on Studio, and the other tabs offer to join.
- **Offline:** the studio needs no account and no connection. The social tabs say when they can't
  reach the server. The studio never goes online; only the social code uses the new INTERNET permission.
- **Export:** unchanged for zips and for anyone signed out. Signed in, a finished mix asks
  "Post to Deivox" or "Send off the app"; the second is the same share sheet as before.
- **Posting:** a mixdown (WAV or M4A from the song's `mixdowns` folder) is read, never changed, and
  turned into Ogg Opus 128 kbps plus a 30-second preview at 96 kbps (`OpusExport`), then uploaded.
- **Money:** `Billing.kt` is the seam only. No Play Billing library, no products, and the server
  refuses purchases while `PAYMENTS_ENABLED` is off and until a Play service account exists.

## Studio files this branch touches

Kept to two, so the mastering branch merges with little trouble:

- `MainActivity.kt`: the song list is wrapped in `SocialShell`; the social player stops when a song
  opens; the export choice dialog.
- `AndroidManifest.xml`: the INTERNET permission.

Everything else is new files: `social/`, `app/.../social/`, `OpusExportTest.kt`,
`SocialClientTest.kt`, `SocialSnapshots.kt`, `.github/workflows/social-worker.yml`, this file.

## Not proven yet

- The backend is deployed (Dec 24) without song storage: R2 needs switching on in the Cloudflare account first.
- Opus encoding is checked on the CI emulator (`OpusExportTest`), not on a phone.
- Streaming playback (MediaPlayer with the account's token) needs a server to try.
