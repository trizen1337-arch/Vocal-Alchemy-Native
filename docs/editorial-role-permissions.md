> Since DX-OPS-002 and 003 (`docs/staff-roles.md`) the owner gives these from a screen, `GET` and `PUT` also answer `person`, giving a role sends the person a notice, and own work can't be picked for the radio, Deivox playlists or the beat of the day either.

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

## EDIT-001B · Song recognition and Discover promotion

Open a live song on the web and choose **Editorial selections**. The owner and assigned Curators can independently approve permanent recognition or a seven-day Discover spotlight. One active spotlight per artist rotates through Discover using the existing hourly rotation. Replacing, ending or expiring a spotlight leaves Featured recognition intact. Featured is a dedicated catalog and song badge. Recognition alone does not add a Hot slot, a Radio slot or a search rank bonus. Existing programmed Radio picks and listener activity use their existing paths.

The existing Team Tools controls use the server-provided capabilities. The dedicated controls for Curators without a staff role are available on the web. The existing owner endpoint can also explicitly revoke recognition from a hidden song without exposing its content through the editorial read endpoint.

| Method and path | Contract |
| --- | --- |
| `GET /v1/editorial/tracks/:id` | Eligible owner or Curator. Returns `{canApprove,featuredAt,spotlight}` for an eligible live song. `featuredAt` is an epoch timestamp in milliseconds or null. `spotlight` is null or `{note,startsAt,endsAt}` with timestamps in milliseconds. Response is private and uncacheable. |
| `POST /v1/admin/feature` | `{trackId,on}` grants or revokes recognition. Returns `{ok:true}`. |
| `POST /v1/admin/spotlight` | `{trackId,on,note}` approves or ends a spotlight. Approval requires a public note of 1–140 characters. Returns `{ok:true}`. Starting the same song with the same active note is idempotent. Editing the note or selecting another song starts a fresh seven-day window. |
| `GET /v1/me` | Own profile includes `canCurate` for safely displaying the controls. Public profiles omit it. |

Use explicit boolean `on` for new controls. Existing callers that omit it still request approval. The backend returns `403 team_only` for missing selection authority, `403 own_work` for approval by an owner of the work or a recorded contributor, `404 no_track` for unavailable songs, and `409 editorial_changed` if a concurrent change prevents the requested state. Both approval paths recheck the actor, song visibility and conflict at the write. The same transaction records completed state changes in the existing team audit log. Genuine spotlight listens contribute to public play totals and are attributed separately from organic chart and discovery inputs. Existing voting, credits and judging continue under their existing rules.

Apply additive migration `0040_editorial_picks.sql` after `0039_editorial_assignments.sql` before running the new Worker. It preserves conflict evidence when a recorded credit or project link is removed. Deletion clears that history for the deleted song or account. Existing recognition and spotlight rows require no backfill. Previously removed credits and off-platform or free-text credits may have no usable account identity. Editorial staff must refer any known conflict to an independent curator. Keep the additive migration during a Worker rollback so newly recorded conflict history and listen attribution remain available. Existing listen records retain their original attribution.

## EDIT-002 · Enhanced credit rewards

Enhanced rewards start disabled for both paid team reviews and Official Judge feedback. There is no preset multiplier or credit amount. The owner chooses a fixed number of extra credits per qualified completion and sets separate account and platform-wide UTC daily bonus budgets for each activity. An award must fit both budgets in full. Editing or disabling a policy leaves previous awards and that day's spend in the ledger.

| Method and path | Contract |
| --- | --- |
| `GET /v1/admin/editorial-rewards` | Owner session. Returns `{rewards:{review,judge}}`. Each entry contains `enabled`, `creditsPerAward`, `dailyUserCap`, and `dailyTotalCap`. Unconfigured amounts are null. |
| `PUT /v1/admin/editorial-rewards/:kind` | Freshly confirmed owner session. Use `review` or `judge`. Enable by sending `{"enabled":true,"creditsPerAward":...,"dailyUserCap":...,"dailyTotalCap":...}` with explicit positive integers. Budgets must cover the award and the total budget must be at least the account budget. Disable with `{"enabled":false}`. Successful responses use the GET shape. |

Configuration responses are private and uncacheable. Key errors are `403 owner_only`, `403 confirm_first`, `400 bad_editorial_reward_policy`, and `404 no_editorial_reward_kind`. Effective changes are recorded in the existing owner audit log. No client release is required to use the authenticated API.

A team review must be a paid request completed through the existing listening and structured critique checks by an explicitly assigned Reviewer. The bonus must be less than the original review cost. Official Judge bonuses require a server-assigned organic judgment with useful written feedback and a positive existing base credit award. Calibration, extra feedback placements, and judgments beyond the base daily cap are ineligible. Role inheritance and Founding titles confer no enhanced reward. Recognizing or promoting a song earns no credits.

At payout the server rechecks the grant, account and song eligibility, both sides of a block, and recorded contributor conflicts. Artists must be past the existing new-account period. A recipient can receive only one enhanced award per track across both activities. The existing 30-day judge pair cooldown also governs bonuses for the same artist and reciprocal bonuses across both activities. The transaction adds any bonus through the existing balance-updating ledger trigger. Ordinary judging credits, vote weights, purchased review fees, and Premium benefits use their established rules. When ordinary judging credits are exchanged for listens, the base credit still buys the listen and the separate bonus goes to the wallet.

Team review and judging submission responses include `editorialBonus`. Judging `creditsEarned` includes the optional bonus, `creditsForSong.listens` covers only the base credit exchange, and `credits` is the resulting wallet balance. There is no separate claim or backfill endpoint.

Apply additive migration `0041_editorial_rewards.sql` after `0040_editorial_picks.sql` before running the changed Worker. The migration creates policy storage and a partial daily ledger index. It seeds no policy and rewrites no prior ledger entries or balances. Disable the policies before a rollback and retain the migration and ledger entries.
