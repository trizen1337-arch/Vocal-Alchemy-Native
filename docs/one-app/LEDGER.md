# One app: Listener Mode, staff roles, safety desk, quiet pages, the Radio tab and listener or artist, together

**Newer: `claude/deivox-web-dx-everything`, docs/beta6-staging/HANDOFF.md.** This is how the first join was made.

Read this first to go on. Branch `claude/deivox-web-dx-one-app`. The owner said "Join them" on Dec 31, 2026, 09:15 UTC. A candidate only: nothing
is released, deployed or merged into `release/beta5`, and no migration was run on the live database.

## What is in it

| Branch | Commit | What |
| --- | --- | --- |
| `claude/listener-radio-dmtc-dmie` | 4770b74 | Listener Mode, Radio with stations, tags, "Your week" (docs/listener-radio) |
| `claude/deivox-web-dx-consolidation` | 6100e3c | everything joined before that, and the mended calibration test (docs/master-integration) |
| `claude/deivox-web-dx-staff-roles` | b60896f | the staff audit's ten gaps and the role screen (docs/staff-roles.md) |
| `claude/deivox-web-family-pages` | c087065 | safety desk and quiet pages, **off** (docs/family-pages). `claude/family-pages-android` 697b38e is an ancestor of it |
| `claude/deivox-web-dx-listener-choice` | f846b33 | listener, artist or both, asked when joining, and a switch in Settings (docs/listener-choice.md) |
| `claude/deivox-web-dx-radio-tab` | a37425a | Radio as a tab of its own, with its new look |
| `claude/barvis-lyric-notes-fix-one-app` | 7ca0b4b | the fix for Barvis's lyric notes that is live since Dec 31, 11:19 UTC (71af4db) |

Made on this branch, each asked for by the owner on Dec 31:

- **Battles are answered from their card**: "Respond" on an open one, "Answer it" on a call-out. "Check it out" opens it.
- **Blind battles** (migration 0047): nobody but its sender hears a call before it is answered, then both verses open. "Let people hear it first" on
  the form switches it off for one call. Closed on the server (`sealedSql` in `views.js`, `requireOpen` in `tracks.js`): sound, preview, shape, lyrics and
  comments. Turned down, taken back or run out, it stays closed. The team hears it only once somebody reported it. A song that is out can't be
  sent blind. An app that says nothing about it sends it open, as before; a server that knows nothing of it does too, and then the app says "People can
  hear your verse". `GET /v1/features` says `blindBattles`.
- **Share as a beat** in the Beat Maker, after an export and in a song's menu, and the Beat Maker's own note goes along with it (CONTRACTS.md).

`release/beta5`, `claude/deivox-web-next-update` and `claude/deivox-web-live` are ancestors. The shared pages' fix (dffb955) is in by content: `share.js` asks
storage with `keyOf`, and has the new player. The branches above weren't touched.

Conflicts were lists on both sides (`app.js`, `same.test.js`, imports in `profile.js`, `settle.js`, `team.js`); both sides are kept.

## Where the parts meet

Tested in `social/worker/test/joined.test.js`. Three things were wrong and are put right in d4fd545:

1. **A ban from the safety desk left the person's roles in place.** The staff work made every other ban end them. Now both use `endTrust` in `team.js`.
2. **What a curator or the team says a song sounds like left no line in the team's record.** Now it does (`music`), when something changed.
3. **Discover's top five came from a chart some minutes old**, so a song hidden meanwhile still stood there. Older than this work; the chart's own page was right.

Looked at and right as it was: a held song is gone at once from every station, "Your week", history, likes, related, Explore, Radio and charts, and back after
"put it back"; quiet songs turn up in none of them, nor in taste or profiles; nobody, owner included, puts their own song on Radio, in a Deivox playlist or sets its
words as a curator; someone whose age is being looked at can't either; what a song was like is deleted with it.

## Migrations

0038 to 0047, in order, on top of the live database, which stands at 0037 (looked up read-only, Dec 31). 0043 safety desk, 0044 quiet pages, 0045 music, 0046
listener or artist, 0047 blind battles. The staff roles have none. A test runs all of them on an empty database and 0038 to 0047 on one with rows at 0037: same shape in the end, old rows unchanged.

Rehearsed on Dec 31 with `tools/rehearsal/rehearse.mjs` in Cloudflare's own runtime, from the live server (first dffb955, then 71af4db, live since 11:19 UTC) with six people, songs, pictures, a chat, a crew
and a battle, all good: the old server runs on the new database, everybody is still signed in on the new one, and going back to the old server after the new one was used works
too, except that it lets people hear blind calls. **The database goes first**: the new server on the old one fails for Battle Radio, the feed and picks.
 **0043 and 0044 have
to be there before this server goes up, also with both flags off.** New ones start at 0050 (0048 sound maps, 0049 ages).

## The preview app and its server

The preview (`com.deivox.preview`, in the Core loop run, `preview-apk`) installs beside the real app and talks to the **live** server, which knows none of this yet. So on a
phone the studio, the Beat Maker and recording can be tried, but Listen, stations, the tag lists when posting, "What it's like" and Who helps answer "This part of Deivox
isn't ready yet". What is posted from it is really posted. To try those screens on a phone, either the live server is updated, or a test server of its own is set up with
made-up people and a preview is pointed at it. Both need the owner's yes. On the website the demo town shows all of it: `node web/test/serve.js 8788 --quiet`.

## Known, and left

- Android forgets the listening queue when the system closes the app.
- Not built, from the outside audit of Dec 31: curator controls on Android (they are on the website), titles on profiles, a page for calibration songs.
- Who may set right what a song is tagged as: curators, mods and admins, never on work they are on, and each change stands in the team's record. Featuring is for curators alone. That
  difference is on purpose: a wrong tag is a mistake to mend, a feature is a choice.
- When this server goes live, mods and the admin lose Featured until the owner makes them curators in Who helps.
- Switching the desk and quiet pages on: docs/family-pages/HANDOFF.md, "What only the owner can do".
- Never tried: a real phone, a real iPhone, real Google sign-in, real listeners.

## Checks

The candidate is **7ca0b4b**. The commits after it only change this page.

| Check | Ran on | Result |
| --- | --- | --- |
| Server tests | 7ca0b4b, here and on GitHub (run 52956465233) | 481 of 481 |
| Rehearsal of 0038 to 0047, there and back | 7ca0b4b, from the live server 71af4db | all good |
| Android: build, JVM and Compose tests, native host checks | 7ca0b4b (run 52956465134, with the preview app) | pass, 909 tests |
| Android emulator | 7ca0b4b, same run | pass |
| Website: unit tests, pictures, studio, every flow and tour, WebKit and Chromium | 4fa3e4b (run 52954215371). Between it and 7ca0b4b only three files of Barvis's listener on the server changed | pass |

Mended on the way: a beat shared from the website's studio had no key on its form, so a second one could have gone up with the first one's sound (`post.js`); the
Radio dial's test reloaded before the station played.

**Not tested:** a real phone, a PC, a real iPhone, a real USB microphone, real Google sign-in, real listeners. The preview app against a server that has all of this: only
the demo town, never a server at Cloudflare.
