# Alpha 24: songs that travel, and a more giving way to be a member

Branch `claude/alpha24-projects`, on top of alpha 23 and the website. Not merged into the baseline, not signed for release,
not released. Nothing of it is live.

## Project files

A whole song in one `.deivox` file: takes, beats, notes, lyrics, tempo, effects, racks, mastering, and the musician's own
SoundFonts if they are sent along. The format and what is checked: [docs/project-file.md](../project-file.md).

- In the song list: ⋮, "Share as a project file". In the studio: the export menu. Both ask what to take along first.
- In: "New song", "Open a project file", or "Open with Deivox" and "Share" from Files, Quick Share and other apps. One that
  comes from another app is shown first, with its name and length, and only added after a yes.
- No account, no connection. The website makes and opens the same files with the app's own code.
- What is only about one device stays there: microphone, boost, arming, monitoring, click, measured delay.
- The same song opened twice stays one. Another version comes in beside it. Nothing that is there is ever changed.

## Lasting names

Patterns and pads have a `uid` now, like songs, tracks and clips. The engine's own numbers stay the engine's. A copy gets a
new one, the original keeps its own, and another kit on the same pads leaves them the same pads. Songs from before get theirs
the first time they are opened or packed. An older app that saves such a song drops them; the next newer one gives new ones.

A SoundFont that any song plays can't be deleted any more; the app names the songs.

## Shared songs on the server

- A turn goes over once. Passing, answering, finishing and filing are each one conditional change, so requests that cross
  can't pass a turn twice, and a file that was still on its way when the turn went over isn't filed under the next one.
- A block ends a song made together. From then on neither can see or change it or read the other's files; what one sent
  oneself can still be fetched and taken back. The same for someone who said no.
- Marking it done again doesn't start the files' month over.

## Membership and credits

Nothing is for sale; payments are off and shut as before.

| | Everyone | Members |
| --- | --- | --- |
| Free sends to Hot a week | 1 | 3 |
| Space for what is posted | 1 GB | 5 GB |
| Songs a day | 10 | 20 |
| Credits for checking in | 1 to 5 | double |
| A gold ring | | yes |

- 7 days for 200 credits, up to 60 days ahead. The owner can give it from someone's page (⋮, Give membership).
- New ways to earn: contests 100, 60, 30 (or what the contest says) and 5 for everyone who was judged; battles 5, three a day;
  the week's chart 30, 20, 10; the beat of the day 15, 10, 5; the crew clash 5; an artist on your beat 2.
- A prize has what it was for beside it and can't be paid twice, however often a result is settled.
- Membership never touches judges, ratings, plays, charts or battles, and nothing that was free became a member's.
- When it ends, what is stored stays; there is only no room for more until it fits again.

All numbers are in `social/worker/src/rules.js`, and the app shows what the server says.

## Checked

- The server: 136 tests, and the same on Cloudflare's own engine with crossing requests.
- Project files: damaged, cut off, repacked, nested without end, reaching outside their folder, numbers that would hurt the
  engine; out of the app and into the site and back, in Chrome's and Safari's engines.
- Older apps and the site as it is now against the new server.

## Not checked

Nothing of this has run on a phone. Sharing over Quick Share itself needs two of them.
