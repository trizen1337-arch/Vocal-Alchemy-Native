# P0-005 authentication remediation

The source audit is C-001 at `26dff13`. PR-004 covers authentication lockout. PR-005 and PR-008 are planned separately below. [Audit ledger](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/blob/26dff13/docs/audit/LEDGER.md)

## Rate limits and access

| Endpoint | Scope | Limit per rolling 15 minutes |
| --- | --- | --- |
| Password login | Source plus normalized handle, and total across that source | 8 and 40 |
| Password recovery | Separate source-plus-handle and source totals | 8 and 40 |
| Signup and invite redemption | Source only, including completed signups | 40 |
| Two-step sign-in | Account after password verification and submission of a two-step code | 8 |
| Password confirmation and two-step setup | Separate budgets for each authenticated session | 8 each |

The backend reserves capacity atomically before checking proof. Successful proof releases that request's reservation for login, recovery, two-step sign-in and signed-in confirmation. A successful login does not clear another source's history. A missing address uses a shared fallback for that endpoint, with handle separation where applicable. Cloudflare's ingress address is the only network identity. IPv6 addresses share a budget within a /64. IPv4-mapped addresses share the IPv4 budget.

People on a shared network can sign in with different handles after a burst directed at one handle. Exhausting the entire source budget can still temporarily block anonymous requests sharing that address. An authenticated device can still confirm a password for account deletion. A person with a compromised password can reach the two-step budget and should use recovery if it is exhausted. Removing the unauthenticated handle-wide lock changes distributed guessing resistance. The remaining password and recovery limits apply per source, so monitoring for distributed failures and keeping two-step sign-in available are important. An unauthenticated handle-wide hard cap would restore cross-network lockouts.

Wrong passwords return the same error for existing, missing and passwordless accounts, with dummy verification for missing passwords. Bad recovery proof returns the same error across those states. Public handles remain public and signup can still indicate a taken handle after its enrollment checks. Password, authenticator and recovery-code verification keep their existing requirements.

Signup commits the account, invite decrement and first session together. Handle collisions, expired or spent invites, and failed database writes leave invite uses unchanged. Recovery rechecks the proof in the transaction so concurrent requests cannot spend a recovery or team reset code twice. Migration `0031_auth_attempts.sql` adds a nullable column and an index to the existing rate-limit table. Existing rows age out through the current cleanup. Apply the migration before starting a Worker built with this change. Verify the actual Cloudflare service binding forwards the ingress address on both the website and native paths in staging.

## Integration with P0-002 Google sign-in

At inspection, there was no published P0-002 branch or open PR with Google sign-in changes. When integrating the work, use one account creation and invite transaction for password and Google enrollment. Google must prove its own identity before creating a session. OAuth initiation and callbacks need separate source or verified-session limits. Failed Google attempts must never touch password or recovery budgets. A Google account link or sensitive reauthentication must use the verified Google identity and the authenticated device's scope. Preserve the password and recovery routes for existing accounts and verify both flows after the branches are combined.

## PR-005 plan for recorded rules acceptance

1. Version the published community rules. Add a per-user record for the accepted version and server timestamp. Existing accounts start with no recorded acceptance until they agree.
2. Return acceptance status in account state and add an authenticated endpoint that accepts only the current version. Put the linked rules and an explicit acceptance action in password onboarding, Google onboarding and the first attempt to publish from an existing account. Keep age confirmation separately attributable.
3. Enforce the check server-side at public and private user content writes. Inventory songs, beats, comments, messages, images and attachments, profile text, contests and collaborative contributions. Keep reading, reporting, removing one's own content, account recovery and account deletion available.
4. Test missing and stale acceptance through direct API calls and both clients. Verify fresh consent unlocks the same action and survives sessions. Cover accounts created before the migration, Google sign-in and write paths with multiple steps.

## PR-008 plan for Play reviewer access

1. Provision a dedicated ordinary test account through the approved enrollment flow. Give it sanitized sample projects and reviewable content. Record age confirmation and current rules acceptance through the same product flow as other accounts. Keep admin and moderation privileges out of the account.
2. Provide a reviewer sign-in path that works without an invitation, a personal Google account or an interactive second step. Use a unique strong password for that account and share credentials only in Play Console's App access section. Supply clear steps for Studio, posting, chat and the deletion flow. Use a separate disposable account for a complete deletion demonstration if needed.
3. Verify from a fresh installation of the Play build using only the submitted instructions. Check that credentials and sample content stay usable for the review period. Keep tester enrollment and Play production eligibility separate from reviewer access.
