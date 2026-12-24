# Social

The whole social plan. Built on `claude/social-stages`, joined with the studio in alpha 20 (`claude/alpha20-one-app`), which is where work on it goes on.

## Shape

- **Backend:** `social/worker/`, one Cloudflare Worker with D1 and R2. All seven stages, offline
  tests (`npm test`, no installs). Deployed Dec 24 without R2 yet. See its README for routes, rules and deploy steps.
- **App:** `app/src/main/kotlin/org/paw/app/social/`. Social is the app's frame, the way Rap Fame
  does it: Home, Judge, Studio, Chat and Me along the bottom. Studio, the middle tab with the microphone, is the song list exactly as before, and songs still open full screen with no tab bar.
  Signed in, the app opens on Home; signed out, on Studio, and the other tabs offer to join.
- **Offline:** the studio needs no account and no connection. The social tabs say when they can't
  reach the server. The studio never goes online; only the social code uses the new INTERNET permission.
- **Export:** unchanged for zips and for anyone signed out. Signed in, a finished mix asks
  "Post to Deivox" or "Send to another app"; the second is the same share sheet as before.
- **Posting:** a mixdown (WAV or M4A from the song's `mixdowns` folder) is read, never changed, and
  turned into Ogg Opus 128 kbps plus a 30-second preview at 96 kbps (`OpusExport`), then uploaded.
- **Money:** `Billing.kt` is the seam only. No Play Billing library, no products, and the server
  refuses purchases while `PAYMENTS_ENABLED` is off and until a Play service account exists.

## Look

The studio's colours, lettering and shapes (alpha 18): surfaces are told apart by lightness, not by
outlines, and labels are written normally, not in capitals. `Look.kt` and `SocialWidgets.kt` hold the
parts the social screens are made of. `SocialScreens.kt` draws the screens, signed in, against a stand-in
server; run it after changing one.

## Not proven yet

- The backend answers (`/v1/health`, 24 Dec). Uploading a song to it and playing one from it with the
  joined app on a phone hasn't been tried.
- Opus encoding is checked on the CI emulator (`OpusExportTest`), not on a phone.
