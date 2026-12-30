# DX-YOUTH-003A · Existing platform authorization

Published Beta 5 reference is `48271cc2392b8eeef26ac91fbf43b07ed3c54f64`. The inspected integration tip and implementation base is `db8cf4acd49589b54c43e5fbfe0c6b857409da4c`. Integration contains the published tag and had no intervening changes to the Social Worker, website relay or native social client. The work uses the DX-YOUTH-002 repository assessment and synthetic accounts in the existing Worker test harness. It adds no migration, service, storage binding, enrollment option or policy for new age groups.

## Reproductions and corrections

| Local baseline behavior | Correction and positive coverage |
| --- | --- |
| Ordinary viewers could request a banned artist’s track or beat directly while the entry was still live. A cypher’s existing backing beat and submitted verse could still return bytes after relevant restrictions. An assigned judge could still request the affected track after a block. | Existing direct media, cypher and judging paths recheck source-owner and bilateral visibility. Judging metadata and audio are denied when the assignment loses eligibility. List and direct access still work in permitted contexts, and staff retain ordinary track/beat review access. |
| Signed-in audio could be cached for an hour. Direct conversation and notification responses lacked explicit cache isolation. | Signed-in media, private images and private JSON reads return `private, no-store`. Authorized Range responses still work. The website relay regression checks session-cookie translation and header preservation. |
| Anonymous callers could fetch images linked to private rooms, closed playlists and uploading tracks. | Private artwork uses authenticated, uncached `/v1/pictures/:id`, with current parent ownership or room membership. Generic image URLs no longer serve those private resources. Public song sharing and public artist links keep their canonical endpoints. Publicly available covers and room/playlist images revalidate. Replaced artwork and former-member access are tested. |
| The legacy DM heart endpoint succeeded across a block even though thread reads and sends already denied it. A write could commit after a newly applied block or after a simultaneous first-message request. | Reactions and legacy likes check both parties’ visibility. Legacy likes honor existing contact restrictions from an age hold, with reads and removing one’s own like still available. Both DM and inbox records are committed only if the send transaction still passes the relevant block, sender restriction and first-request checks. Existing permitted conversations and deleting one’s own messages remain available. |
| A blocked room author’s original body leaked through a reply quote. Reaction endpoints could still target that author’s message. Chat attachments exposed metadata to blocked viewers. | Room quotes and reactions recheck the author. Attachment writes check sender visibility and attachment rendering checks the reader. Authorized quotes, reactions and attachments still work. |
| Old private-room mentions remained visible in activity and notification detail after membership removal. Banned senders surfaced through old inbox rows, badges or summaries. | Notification queries check current actor visibility and applicable room membership. DM lists, counts and details suppress banned or deleted peers. Room notification counts and details use the same access predicates. |

## Existing protections observed

- A staff ban currently revokes sessions, and gated routes already reject banned sessions. The timed staff mute continues to prevent ordinary outbound writing while permitting listening, reporting and account recovery. The existing age hold remains a community-write restriction. This change leaves age and signup policy untouched.
- Existing tests cover bidirectional blocking for message reads/sends, private room and collaboration membership, authenticated download scope, public revocation/deletion, identity continuity and ownership. An upgrade-header fixture returned the ordinary authorized HTTP response or the existing authorization error and never upgraded. Code inspection found no deployed application WebSocket handler or Durable Object transport in this source. No transport changes were warranted.
- The Android Beta 5 image loader already sends authorization for `/v1/` image paths and keeps those lookups out of its picture file cache. The browser uses its existing session cookie. Packaged Windows forwards the same API paths. Native source and build artifacts were left unchanged.

## Remaining specification decisions

- Reconcile group membership and joint ownership when coauthors block each other, a host loses eligibility, or material is already mixed into a jointly authored publication. Existing project/file ownership rules still govern those cases. Decide any additional obligations for staff access and historical evidence retention.
- Define a complete policy for historical inboxes, group metadata, public media versus personalized block visibility, legacy local caches, lock-screen previews, and asynchronous permission changes. A request may already have delivered bytes or a notification before a subsequent restriction. Those data cannot be recalled by a later authorization check. Public canonical links are intentionally available without a viewer identity where the existing publishing policy allows them.
- Specify handshake, message-level checks, connection invalidation and reconnect behavior before any future WebSocket transport. Current chat is HTTP polling.
- Keep guardian identity, age-adaptive signup, content classification and youth reporting infrastructure in the later safety specification. No minor registration is enabled.

## Verification

```sh
(cd social/worker && npm test)
(cd web && npm test)
node --no-warnings social/worker/test/authorization.test.js
node --no-warnings web/test/identity-proxy.test.js
node --no-warnings web/test/authorization-browser.js
node --no-warnings web/test/public-sharing-browser.js
node --no-warnings web/test/account-continuity-browser.js
```

The focused Worker suite has 17 checks. The browser scripts use the local demo Worker. Private artwork passes member, outsider, signed-out and revocation checks through the website relay. Public song/artist sharing and account continuity pass at 390px and 1360px. No production, inference, native build or physical-device checks were performed.
