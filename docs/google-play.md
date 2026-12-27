# Two copies of the app, and Google Play

One app ID, `com.deivox`, and one signing key, for two builds of the same code:

| | The one we hand out | The one for Google Play |
|---|---|---|
| Built with | `:app:assembleRelease` | `-PvaPlay=true :app:bundleRelease` |
| Shop | `app/src/early`: the page of Stripe that the website uses, and back into the app | `app/src/play`: Google Play Billing 9 |
| New versions | a note in the app with a link | Google Play, and nothing else |
| Where it comes from | the draft release `deivox-v...` | the artifact `for-google-play` of the same run |

Only one shop is ever in a build; the release workflow looks into both to make
sure. With the same ID and the same key, somebody who has the first can go on
to the second in place, with their songs and their sign-in.

Up to alpha 26 the ID was `com.vocalalchemy.nativealpha`. To Android that is
another app. Its songs are copied over once, by the person, with the system's
folder picker (`ProjectStore.inOldApp`, `SongRescue`), and stay in the old app as
well. `tools/move_check.sh` does it for real with the released alpha 26 beside
the new app: a commit that says `[move]` runs it.

## The key

The alphas were signed with an elliptic-curve key. Google Play takes only RSA, so
`com.deivox` has a key of its own, RSA with 4096 bits. `tools/app_key.sh new` makes
it, once, on GitHub (a commit that says `[new key]`). It lies in `tools/keys`,
locked with the signing secret `VA_ALPHA_SIGNING_BUNDLE`; the certificate beside
it is public. Whoever loses that secret loses the key, unless Google has a copy.
The alphas keep their old key: they are another app.

Made on 27 December 2026. SHA-256 of the certificate:
`C1:85:F7:A7:A9:DD:DC:AB:F7:B7:34:1B:F0:85:E2:C1:1F:0D:DB:B6:4B:1C:18:63:A5:25:A6:EB:12:A0:78:68`

## Buying through Google

1. The app asks the server for an order (`POST /v1/play/orders`) and opens
   Google's window with the order's number and a made-up name for the account.
2. Google hands the app a token. The app gives it to the server
   (`POST /v1/play/purchases`) and believes nothing itself.
3. The server asks Google what was bought, whether it's paid and which order it
   is for, gives it out exactly like something paid through Stripe (`pay.js`),
   and tells Google that it was handed over.
4. Once a minute the server looks after what is left: months that are over, a
   purchase Google hasn't heard was handed over, and once an hour the money that
   went back. No messages from Google are needed for it.

Tests: `social/worker/test/play.test.js`, against a stand-in that answers the way
Google's own pages say.

## What the owner sets up, once

In Play Console, in this order:

1. The app, with the ID `com.deivox`.
2. **App signing key: "Provide a copy of your app signing key", before the first
   release.** The key Google makes by itself can't be changed later to ours, and
   nobody who has the copy we hand out could go on to Google's in place. It has
   to be RSA, 2048 bits or more, and ours is (see below).
3. Things to sell. The IDs have to be exactly these:
   - one-time products `credits_60`, `credits_200`, `credits_550`,
     `credits_1200` and `gift`
   - a subscription `member` with one monthly base plan that renews by itself
4. License testers: they buy without being charged.

In Google Cloud: the Google Play Android Developer API switched on, a service
account, and a JSON key for it. In Play Console that account is invited under
Users and permissions with "View financial data, orders, and cancellation survey
responses" and "Manage orders and subscriptions". The JSON file goes into the
server as the secret `PLAY_SERVICE_ACCOUNT`, by the owner's own hand. The shop in
that copy opens by itself once it is there and payments are on.
