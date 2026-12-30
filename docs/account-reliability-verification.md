# DX-AUTH-VERIFY-001

Candidate branch `codex/account-reliability-verification` starts at `461097ec2e75b61199dcd9e4206a3d2fea853be8` on `integration/deivox-release-consolidation`. This already includes `4feef8555544b4349afc1d2bbd38ed7df6ff0d6f` (First 100), account continuity, authentication limits and youth authorization. Referrals use the existing invite attribution and first-song credit path. No new migrations, configuration secrets or runtime dependencies.

## Evidence matrix

Pass applies only to the layer identified. Worker tests use migrated local SQLite and fake storage. The browser uses localhost. Provider tests use signed fixtures. No real accounts, cloud databases or Play Console operations are involved.

| Scenario | Result | Evidence and limits |
| --- | --- | --- |
| Fresh owner bootstrap, racing signups, open and invite-only gates | Pass | accounts, authLimits, stage1_share and accountReliability Worker tests |
| Spaced, invalid and mixed-case handles, duplicate handle, artist name punctuation | Pass | identity-age, accountReliability and identity-browser |
| Wrong, expired, used, malformed or concurrent invites, database interruption | Pass | accounts, authLimits and accountReliability. Invalid submissions preserve eligible invites |
| Inviter attribution, concurrent payment, failed ledger write and legacy claims | Pass | accountReliability. Claim, notification and triggered credit are in one D1 batch. No historical credits were rewritten |
| Optional Android beta consent, separate identity, capacity races, legacy age | Pass | identity-age. Actual Play admission remains external |
| Password derivation, matching confirmation, date boundaries, minors, House Rules | Pass | same, identity-browser, identity-age, rules-browser and Worker write gates. Rules apply before protected writes. Clients apply length and confirmation before deriving the key |
| Duplicate submit, delayed/aborted request, truncated success, old client, retry, form retention | Pass | identity-browser simulates network and 426 responses. accounts checks old plaintext clients |
| Email alias, handle, Google login, unsafe link refusal, duplicate email, two-step, unlink | Pass | identity-age covers Worker flows. account-continuity-browser intercepts email proof and uses a local session |
| Session reload, cookie removal, expiration, sliding activity, device revocation, logout, recovery and subsequent login | Pass | identity-browser, accounts, authLimits and accountReliability. No separate refresh-token endpoint exists |
| Profile, song owner, mutual follows, messages, membership, credits, crowns, roles, rules, referrals | Pass | Populated recovery compares rows and invalidates both old sessions. identity-age checks login methods. accounts includes an earlier schema upgrade |
| Source budgets, equivalent invalid credentials, ban and youth gates, protected media and messaging | Pass | authLimits, authorization, accounts and identity-proxy |
| Desktop routing and external Google handoff policy | Pass | Node runs the Electron entry point with stubbed shell and session. No provider contacted |
| Registration, cookie-disabled signal, interrupted logout, reset and re-login | Pass | Chromium desktop, Pixel 5 and iPhone 13 profiles, plus desktop Firefox. Device profiles simulate browser settings only |
| Google pending, expired, cancel, retry and mode switch | Pass | google-handoff-browser in Chromium and Firefox with localhost intercepts |
| Android password key interoperability | Pass | JVM run of PasswordKey.kt matched the web handle vector and normalized email proof |
| Android unit test launch | Fail | Gradle configuration stopped at missing Android SDK. No Android unit or instrumentation result |
| WebKit startup prerequisites | Fail | Missing GTK 4, Graphene, HarfBuzz ICU, Manette, Hyphen and GLES libraries. No Safari result |
| Live Google browser handoff, third-party cookie settings, native keyboard, process death, local project files after update | Unverified | Requires devices, signed builds and provider staging access |
| Turnstile challenge, expiration and retry | Unverified | No implementation found in this integration tree. Confirm any edge-managed challenge separately |
| Standalone verification email and resend | Unverified | No sender or resend endpoint. Verified aliases use the existing Google verification flow |

## Support

Ask for the displayed DX code, operation, platform, client version and approximate time. Codes classify a failure and do not identify a user or request. Do not request credentials, recovery codes, dates of birth, OAuth URLs, tokens or device identifiers.

- DX-JOIN, DX-RESET and DX-LOGIN use NETWORK for connectivity failures and SERVICE for temporary or incomplete responses. After an ambiguous registration or reset, try the same handle and intended password first. Never create a replacement identity.
- DX-UPDATE means update or reload and sign in again. DX-COOKIES means allow first-party cookies. A browser can report cookies enabled while still blocking an individual site.
- DX-GOOGLE means retry the browser handoff. DX-GOOGLE-EXPIRED means cancel and restart it. DX-LOGOUT means the browser could not confirm sign-out. Reconnect and sign out before handing over the device.

## Independent verification for Claude

Check out the candidate, compare against the SHA above, and confirm ancestry and a clean diff. Use Node 24 and the existing Playwright runner. Run suites sequentially on an idle host because the search benchmark is wall-clock sensitive.

```sh
git merge-base --is-ancestor 4feef8555544b4349afc1d2bbd38ed7df6ff0d6f HEAD
git diff --check 461097ec2e75b61199dcd9e4206a3d2fea853be8 HEAD
(cd social/worker && npm test)
(cd web && npm test)
(cd desktop && node --test *.test.cjs)
for suite in identity google-handoff account-continuity rules authorization; do node web/test/$suite-browser.js; done
ENGINE=firefox DEVICE='Desktop Firefox' node web/test/identity-browser.js
DEVICE='Pixel 5' node web/test/identity-browser.js
ENGINE=webkit DEVICE='iPhone 13' node web/test/identity-browser.js
bash gradlew :app:testDebugUnitTest
```

Set BROWSER_AT only when overriding the executable for the selected engine. For physical QA, use synthetic adult staging accounts on Android native and Chrome, iPhone Safari, Windows portable and supported desktop browsers. Record account ID and entitlement counts locally before updating. Interrupt signup and reset after submission, resume from the browser, deny cookies, expire the provider flow, retry, sign out, switch accounts and reopen the app. Check that the keyboard leaves each error reachable, other sessions are revoked after recovery, and neither identity sees the other's recovery card. Compare server ownership, balances, social history, local projects and permissions before and after. Use disposable fixtures for negative age, revoked access and concurrency tests. Do not deploy or touch production.
