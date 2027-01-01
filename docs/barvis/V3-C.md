# DX-BV3-C01 · Community Ambassador

**Implemented, inactive.** Separate founder assignment. This branch does not implement the roadmap's First recording guide. Codex built `codex/barvis-v3-community` from the reconciled A/B source `e52067061301d5368c93da8cb3c781e02b66bf69`. No release branch, review engine, recording, enrollment, age switches or command corpus changed. No approval to migrate production, merge, deploy or enable.

| Checkpoint | Work |
| --- | --- |
| 35a34aa01397f1422f4a95c415fa046e3fe3cb7d | System identity, delivery, read adapters, owner News controls, clients and initial tests |
| 6c4f38cd937391ad3e6473e196fae068ad275150 | Remove the provisional track column, preserve the legacy migration fixture, isolate profiles, add outage and privacy tests |
| 3024d3b9a46b096d36d2f63cb2f667fdaef4abd1 | Align block confirmation across clients |

## Installation and rollback gates

1. Verify migration order on the target branch (0052 since it was joined with Beta 8, where 0050 and 0051 were taken). Check `SELECT id,handle FROM users WHERE id='system_barvis' OR handle='BARVIS' COLLATE NOCASE`. Stop on a collision. Never rename or take over a member. Apply **only the final** `social/worker/migrations/0052_barvis_ambassador.sql` in a disposable database first. Never apply the initial checkpoint. It was superseded before rollout.
2. The identity lives in D1 outside users. Exact handle reservation triggers apply even with interactions disabled. Signup also rejects common spelling variants. The server ID and verified status establish identity, never the displayed name. No credentials, login, recovery, invite consumption, first-owner eligibility, social scores, votes, engagement rows, rewards, ledger or payout path. Existing track and user rows are unchanged.
3. Two event keys per member at most. A withdrawn first event survives song and comment deletion. Member deletion purges both keys. Historical live song authors (including removed tracks with live timestamps) are conservatively excluded because old public link history is incomplete. Private-only historical artists can consequently miss their first greeting. No retrospective welcomes.
4. Unset flags are off. The Worker needs literal string `1` on **BARVIS_AMBASSADOR** for the official profile and additionally **BARVIS_WELCOME**, **BARVIS_FIRST_COMMENT**, or **BARVIS_POSTS** for each surface. Approve the six candidate strings in `social/worker/src/ambassador.js` before enabling. Two fixed variants per category are randomly selected once and stored by index. Keep indices stable. No model calls or generated feedback. No copy approval was supplied.
5. Disable the master switch to hide all member-facing projections. Preserve the tables, reservation and tombstones. Founder management remains available for withdrawal. Archive official News before reverting to an older Worker that cannot filter the new author prefix. Do not drop data.

## Delivery and controls

- Password and Google registration share auth.signup. Read-only welcome in Chats and legacy messages, personalized with the member's current handle. Listener copy for listen, artist copy for make/both. The thread returns how=ambassador, canSend=false. Tutorial opens RecordSong, commands opens typed BARVIS, Studio and Discover switch existing tabs. No automatic recording, push notification or outbound message.
- Private publication alone does not authorize a greeting. Only PUT /v1/tracks/:id/share opens the existing public music link. The share and first event use a D1 batch so competing shares serialize. Two bounded attempts followed by the ordinary share alone on failure. Registration commits before separate delivery. A sustained outage may miss a welcome, or a later share may claim the first event if no claim persisted. No background polling. The read-only comment is projected through the comments API and excluded from counts. Remove withdraws it permanently. Closing the link hides it.
- Current adult status, age signals, holds, bans, account deletion, moderation mute, blocks, BARVIS opt-out and private DM settings are checked server-side as applicable. Thread mute preserves the original conversation and suppresses new greetings and official feed items. Track opt-out suppresses the greeting. The unauthenticated /artist/BARVIS page only identifies the system and has no interactions. Verify new and cached clients after permission changes.
- Founder on web or the shared desktop client opens Feed → News → New announcement, enables **Post as @BARVIS**, previews and publishes. POST /v1/admin/news accepts asBarvis=true for the owner only. Normal News edit/archive/delete apply. Text and links only. Authorship is immutable through edit and stored via reserved yb_ IDs. Android can read official News. Founder authoring uses the web interface. Verify flags, refresh the owner session and check the switch before testing. Older clients need the updated UI for shortcuts.

## Verification

- Worker, Node 24.22.3 in social/worker. The initial npm test run caught music.test.js comparing complete legacy track rows. Removed the provisional column, kept that test unchanged and reran on the final source. `node --test --test-isolation=none test/*.test.js test/listener/*.test.js` passed 565/565, zero skips. Includes 10 ambassador checks covering first owner, concurrent delivery and shares, deleted greetings and tracks, disabled features, artist and listener copy, owner authorization, age and privacy changes, excluded songs, migration with existing credits, failed writes and missing tables. No live services.
- Web, from web with the compiled shared parser path in BARVIS_TEST_MODULE. `node --test --test-isolation=none test/*.test.js` passed 89, skipped three compiled Studio duration tests, failed zero. The screen parity test caught a confirmation wording difference, fixed without changing the test.
- Local Chromium smoke with synthetic session and API data at 375 and 1280 px. Mounted ChatPage, ProfilePage and NewNewsPage. Confirmed greeting, four shortcuts, Discover navigation, profile copy and owner switch. This component smoke preceded the final block wording change. Recheck with real staging sessions and compiled tutorial bundle.
- `node --test --test-isolation=none desktop/*.test.cjs` passed 8/8 on Linux. Windows uses the website UI. A Windows executable and a physical Android device have not been exercised.

## Founder acceptance before activation

Use disposable adult artist and listener accounts, plus a denied viewer. Confirm both welcome variants by role, read status on second login, block/mute from Chats, four destinations, and that typing, reacting and following are unavailable. Disable and re-enable each switch and verify no replay. Publish a private song, open the public link, close it, reopen and remove the greeting. Delete the track and repeat on another. Verify zero changes to credits, rankings and engagement. Try a photo, calibration and battle-only entry. Verify no News author option for non-owners. Publish, edit and archive a test tip in staging. Revoke viewer access and verify a refresh hides all interactive projections. Repeat on Android, Windows and web with mobile and desktop layouts. Under-18 features stay disabled. Confirm copy and the definition of public with the founder before rollout.

## Usage checkpoint and next exact action

Phase B evidence is committed separately on codex/barvis-v3-b at 3f491b5c82b9c089d413a890aa1e1c9f7ccdb853 in docs/barvis/DX-BV3-A05-VALIDATION.md. Website passed eight jobs. Android completed 981 tests with one BeatPageSnapshots heap failure. Keep that open.

The first community Android run 53184368575 found ChatScreens.kt:221 lost the expected Unit lambda type after filtering menu actions. Run 53185097848 predates the fix too. Commit **09bcb39f10c0487f15094aa55773bc3576e289b3** gives the list its explicit action type. GitHub confirmed the following runs target that exact source. They continue independently of chat. Results pending at this checkpoint. Later documentation commits need no rebuild.

- [Android 53186087327](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53186087327)
- [Website 53186091323](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53186091323)

Resume on codex/barvis-v3-community. Run `gh run view 53186087327` and `gh run view 53186091323`. For failures inspect `gh run view RUN_ID --log-failed`, address only reproduced regressions and rerun the affected workflow on this branch. Confirm Android package verification and Compose completion separately. Do not infer a Windows build from Linux host tests. Do not merge or activate anything. No production changes.
