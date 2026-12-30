# EDIT-001A · Editorial permissions

Base commit `c5a937dabddf81d17fcf0b3255d1fe368b25d6a4`. Migration `0039_editorial_assignments.sql` is additive. Apply it before running the changed Worker. The separate owner News branch uses `0038`. These migrations can be applied in that order. Local migration fixtures preserve existing moderation roles, Reviewer access and credit balances.

Permissions are `reviewer`, `judge` (Official Judge) and `curator` (Music Curator). Honorary titles are `founding_reviewer`, `founding_judge` and `founding_curator`. Titles are stored independently of permissions. Existing accounts and Premium use the same identities and entitlements. Public profiles omit assignment information. The existing judge workflow and vote weight are unchanged. Official Judge and Curator are available to future server actions through `requireEditorialPermission(env, user, key)`. This pass adds no featuring or reward actions.

## API

Successful responses use `Cache-Control: private, no-store`. Authentication uses the existing session. The web relay handles the signed-in cookie.

| Method and path | Access and behavior |
| --- | --- |
| `GET /v1/me/editorial` | Signed-in user reads their own assignments. |
| `GET /v1/admin/editorial/:handle` | Owner reads one account. |
| `PUT /v1/admin/editorial/:handle` | Freshly confirmed owner sets `{"kind":"permission","key":"reviewer","enabled":true}`. Use `kind:"title"` with a title key. Revoke with `enabled:false`. A repeat write retains the same state and the audit records state changes. |

Successful responses use HTTP 200 and the following shape.

```json
{
  "editorial": {
    "handle": "artist",
    "permissions": ["judge", "curator"],
    "effective": ["reviewer", "judge", "curator"],
    "titles": ["founding_curator"]
  }
}
```

`permissions` lists explicit grants. `effective` is the server-resolved editorial access. The example account has inherited Reviewer access. Authenticated users can see their assignment record while an existing age hold suppresses editorial access. The established `/v1/team/reviews` routes retain their contract and use the same Reviewer check. Revoking Reviewer returns work in progress to the existing queue without changing its credit record. Moderation privileges remain on the existing role system. General role management by delegated admins preserves the account’s prior review access. The owner can revoke inherited Reviewer access without changing moderation membership.

Errors use `{error, message}`. Expect `401 signed_out`, `403 owner_only`, `403 confirm_first` on an expired owner confirmation, `403 play_reviewer_role` for a protected testing account, `400 bad_editorial_assignment` for invalid input, `404 no_user` for missing or deleted accounts, and `409 editorial_account_unavailable` when granting to a banned account. A disabled Reviewer still receives the existing `403 team_only` from review routes. Other editorial action guards use `403 editorial_permission_required`.

The assignment fixture covers stacking, independent revocation, honorary-title isolation, stale confirmation, moderator escalation, in-flight revocation, age holds, deletion and preservation of pre-existing roles and balances. No frontend changes are required for this backend pass.
