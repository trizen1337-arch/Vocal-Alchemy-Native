# P0-006 rules acceptance and Google Play access

This implements PR-005 and the reviewer access portion of PR-008 from audit C-001. The P0-005 rate limits and credential verification also apply to reviewer sign-in.

## Community rules

- The public `/rules` page displays the current version. Its response and `GET /v1/community-rules` are served without caching to reduce the chance of presenting an outdated policy.
- An authenticated `POST /v1/me/rules` with `{ "version": "1", "accepted": true }` records server time. Repeating acceptance keeps the original timestamp. Each new version requires a new record. Account deletion clears acceptance records.
- The Worker enforces acceptance before community content writes, including draft uploads, chunk uploads, publication, profile edits, pictures, chats, comments, reviews, and sharing or contributing audio. The signup handle and display name continue to serve as the initial account identity. Reading, reporting, blocking, privacy settings, account recovery and deletion stay available. Guest Studio projects and local recording do not use these endpoints.
- Android and the shared web/Windows interface prompt on a blocked action. The user can read the rules, accept or dismiss, and retry. The app does not automatically send a previously blocked action. A client from before this change may display only the server error and needs the updated client or website to accept.
- To publish a revision, update the text and date in `social/worker/src/pages.js` and increment `RULES_VERSION` in `social/worker/src/communityRules.js` in the same release. Keep prior records. Test a user who accepted the previous version and a fresh client. Mark new endpoints that create or distribute user content with the route's community write flag, or check the content fields in the handler when an endpoint also handles unrelated settings.

## Play reviewer provisioning and rotation

1. On an approved test environment, apply migration `0032_publication_readiness.sql` after the prior migrations, including P0-005's `0031_auth_attempts.sql`. The new table and reviewer marker are additive. Older accounts start with no rules record.
2. Run the script from the repository root on a private terminal. Use the social Worker's HTTPS origin, the owner's handle and a dedicated unused handle for Play review. Supply the owner password and current authenticator code through stdin. Bash can prompt without echoing either input.

   ```bash
   IFS= read -r -s -p 'Owner password: ' DEIVOX_REVIEW_OWNER_PASSWORD
   printf '\n'
   IFS= read -r -s -p 'Owner authenticator code (empty if off): ' DEIVOX_REVIEW_OWNER_CODE
   printf '\n'
   printf '%s\n%s\n' "$DEIVOX_REVIEW_OWNER_PASSWORD" "$DEIVOX_REVIEW_OWNER_CODE" |
     node tools/play/reviewer.mjs https://SOCIAL-WORKER-ORIGIN OWNER_HANDLE PLAY_REVIEW_HANDLE
   unset DEIVOX_REVIEW_OWNER_PASSWORD DEIVOX_REVIEW_OWNER_CODE
   ```

3. Keep the generated password in the owner's approved credential store and submit it only in Play Console under **Policy and programs → App content → App access**. Use the restricted-access option. Tell reviewers to open **Feed**, choose **I have an account**, confirm they meet the age requirement, and sign in with the supplied handle and password. No invitation, owner interaction, second factor or personal Google account is required for the reviewer. The CLI requires the owner's usual authentication and recent verification. Reviewers use ordinary user accounts and the same rules and moderation gates.
4. Provide a small set of sanitized, owned or cleared demo material. List steps to open Studio, post, browse Feed, judge and use chat. Use a separate disposable reviewer account if a full deletion demonstration is requested so the primary account remains usable. Validate from a clean install of the exact Play build using only the instructions submitted in Play Console.
5. To rotate a credential, run the same command with the same reviewer handle. Rotation revokes sessions and outstanding recovery claims and clears the previous reviewer's authenticator setup. Rotation refuses ordinary and suspended accounts. Update Play Console immediately when rotating and keep credentials usable during an active review.

## Integration and publication

- P0-002 Google authentication was not present in the fetched branches. Keep the Play password entry point available after integrating it. Google-authenticated users must hit the same consent gates. Keep identity linkage separate from the designated reviewer password account.
- Migration `0032` follows `0029` chat reactions, Claude's `0030` pictures work, and `0031` authentication limits. Recheck numbers when combining parallel work and apply the migration before starting the updated Worker. Ship the client prompt with the Worker gate.
- Approval, staging smoke tests with the actual service binding, private credential provisioning, sanitized demo content, Play Console App access, and a clean-install Play review rehearsal remain release steps. The other open C-001 findings and Play eligibility conditions still apply.
