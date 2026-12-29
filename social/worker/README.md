# Deivox social backend

One Cloudflare Worker (plain JavaScript modules), a D1 database and an R2 bucket.

Live since Dec 24, 2026 as `deivox-social` at https://deivox-social.risingsunresell.workers.dev, with D1
`deivox-social` (migrations 0001 to 0009) and R2 `deivox-media`. What came with alpha 23 has been live since
Dec 25, 2026. A new version goes live only with the owner's yes; see "Putting it live".

## Tests and the demo (offline, nothing to install)

    cd social/worker
    npm test                        # Node 22.5 or newer
    node --no-warnings demo/serve.js 8787   # the whole server on this machine, with a small town in it

`test/fakes.js` stands in for D1 (SQLite through `node:sqlite`, the engine D1 runs) and R2 (memory).
Clock and random numbers are fixed per test, so every rule is checked at its edges, and requests can be
made to cross each other. `demo/` builds invented artists, songs, battles, crews and chats through the
server's own calls and paints their pictures; the app's screen tests run against it.

## What is where

| File | What it does |
| --- | --- |
| `index.js` | Every route, one line each |
| `rules.js` | Every number: caps, waits, credits, crowns |
| `auth.js` | Joining, signing in, two-step codes, recovery, devices, invites |
| `profile.js`, `graph.js`, `media.js` | People's pages, follows and blocks, pictures |
| `storage.js` | Counts every stored file, reserves space, clears what was cut off |
| `stats.js` | An artist's own statistics |
| `tracks.js`, `share.js`, `views.js` | Songs and photos, comments, reactions, public song links |
| `feeds.js`, `top.js`, `discover.js`, `playlists.js` | Hot, Recent, Following, charts, search, playlists, news |
| `judge.js` | Judge for judge, blind both ways |
| `battles.js`, `beats.js`, `contests.js`, `settle.js` | Battles, the beat library, beat of the day, contests, and paying out what ended |
| `crews.js`, `rooms.js`, `messages.js`, `collab.js`, `attach.js` | Crews, chats, songs passed back and forth |
| `notices.js`, `career.js`, `rewards.js` | Activity, daily and weekly steps, credits and crowns |
| `moderation.js`, `money.js` | Reports, roles, readiness; the closed payment seam |
| `pages.js` | House rules, privacy, takedown requests: pages anyone can read |
| `problems.js` | What people say went wrong with the app, and which version is the newest |

## Rules worth knowing

**Judging.** The server picks the song. New songs get priority for ten free reviews for 72 hours, subject to available judges. No
title, artist or song id until it is rated; the artist never learns who judged. 60% or 90 seconds must be
heard, and heard time can't run ahead of the clock. Three marks (bars, delivery, impression), weighted by how
the judge has been judging. A credit a judgment, 30 a day, or a listen for a song of your own.

Sessions and extra listens are feedback only. Assignment purpose is fixed when the song is offered.
Free reviews come first. Feedback scores cannot change song ratings, chart positions, contest eligibility or results.
The rotation and scoring rules for Discover are in [the social guide](../../docs/social.md).

**Battles.** Someone is called out by name (72 hours to answer) or anyone (14 days). Both verses must be heard
before a vote counts, the score is hidden until you vote, and voting lasts 48 hours. Votes from the crew of
one side count half. Fewer than three votes pay no crowns.

**Hot.** Organic places, every fourth one a pushed song, at most every fifth a marked boost. One free push a
week for everyone; more cost credits earned by judging. Charts count only organic plays. All placement plays still appear in the public total.

**Reports.** Three separate reports hide something until a person looks. Blocks hide both ways everywhere.

**Problems.** Anyone can report one, signed in or not: ten a day for an account or an address, and 300 open ones from
strangers together. They go 30 days after they are done with, or after 180.

**Logs.** Errors only, up to 7 days, and no line per visit (`observability` in `wrangler.toml`): that one has the full
internet address and place. An error line says where in Deivox, never who.

**Privacy.** `/privacy` says what is kept and for how long, and it has to stay true. Whoever stores something new
says so there and moves its date. `test/leaving.test.js` writes one word everywhere a person can write, deletes
the account, and searches the whole database for it; a new text field belongs in that test.

## Storage

- Every object in R2 has a row in `files`: songs, previews, beats, pictures, collab files, contest beats. A
  person's total and the site's total are kept in `usage` by the same statements that add or drop a row.
- Songs and beats over 256 KB come in pieces (`src/pieces.js`, `GET` and `PUT …/audio/piece`): the phone asks how much is there
  and goes on from it. Each piece is a row in `files`, so its space counts; `sweepPieces` takes what nobody came back for in a day.
- A day's limit counts songs that went up. Tries that came to nothing are free, up to `draftsPerDay`.
- Space is reserved in one statement before the bytes are written, so uploads at the same moment can't pass
  a cap together. Caps: 1 GB a person (5 GB with Premium) and 9 GB for the site, inside R2's free 10 GB.
- An upload that was cut off keeps its reservation for an hour and is then deleted. Songs taken down by a
  moderator keep their files for 30 days, finished collabs for 30.
- `GET /v1/admin/stats` says how much is used, and the app shows it on the team's page.

## Pictures

- `GET /i/<id>` needs no sign-in, because a song's public page shows its cover. So every time it looks up what shows
  the picture, and answers 404 when that is hidden, removed or from a banned account. The person whose it is gets
  the same 404; the team looks through `GET /v1/team/<type>/<id>/picture/<which>`, which is signed in and never kept.
- Phones and browsers keep a picture for an hour (`pictureKeptSeconds`) and then ask again; "still up" costs one
  database read and no read of the bucket. The answer is `private`, so no shared cache may hold it, Cloudflare's
  included. Both buckets are closed to the public; the Worker is the only way in.
- `picture_off` and `picture_on` in `team.js` take off an avatar, a banner, a cover, or a crew's, room's or
  playlist's picture. The file is kept `keepRemovedDays`, for putting it back, and then swept.
- A new place for a picture needs a line in `ON` (`media.js`), an index as in migration 0030, and a line in `PICTURES` (`team.js`).
  Without the first, it is never shown.

## Accounts

- The app never sends a password. It sends a key made from it with 600,000 rounds of PBKDF2-SHA256 salted with
  the handle; the server hashes that again with a random salt and mixes in `AUTH_PEPPER`, a secret that is not
  in the database. Losing `AUTH_PEPPER` makes every password unusable, so keep a copy.
- Two-step codes (TOTP) for anyone who turns them on. Wrong tries are counted per handle and per address.
- A recovery code, shown once, works once, and signs every other phone out. Session tokens are stored hashed,
  end after 90 days unused or a year, and can be seen and ended one by one.
- Risky changes ask for the password again (`confirm_first`): new password, two-step, recovery code, deleting
  the account, bans, roles, reset codes.
- The first account is the owner. Nobody can ban, reset or demote the owner, and only the owner makes admins.
  On an empty database the first sign-up needs `OWNER_CODE`.
- `OPEN_SIGNUPS` and `PAYMENTS_ENABLED` stay without effect until there is a takedown contact and the owner has
  a password and two-step sign-in.

## The team

`src/team.js` has who can do what, in one table (`NEEDS`):

| | Mod | Admin | Owner |
| --- | --- | --- | --- |
| Radio, Featured, Deivox's playlists, beat of the day | yes | yes | yes |
| Close a report, hide and put back, take one picture off and put it back, warn, mute | yes | yes | yes |
| Take down for good, ban, verify, give membership, reset codes | | yes | yes |
| Contests, news, problems, make mods and reviewers | | yes | yes |
| Make admins, give credits, money, new versions | | | yes |

- Nobody decides about themselves, their equals or anyone above them. A mod can't answer a judge of their own song.
- Everything is written down in `mod_actions`, with who, why and how it stood before.
- Whoever something happens to is told what and why, never by whom.
- Private messages and private rooms are there for the team only when someone in them reported something. A judge
  is "A judge" for the team as well.
- Muted people can listen, like, vote, report and take their own things down. What they can't do is everything else:
  `QUIET` in `src/auth.js` lists what they can, so a new way to post is shut for them until someone adds it.

## The shop

`src/pay.js`. Sold on the website only; the app sells nothing and doesn't say where anything is sold. How it is opened:
[docs/vocal-alchemy/SHOP.md](../../docs/vocal-alchemy/SHOP.md).

## Putting it live (waits for the owner's yes)

With Wrangler, from this folder:

1. `npx wrangler d1 migrations apply deivox-social --remote` (0005 and 0006 keep everything that is there).
2. `openssl rand -hex 32 | npx wrangler secret put AUTH_PEPPER`, and keep a copy somewhere safe.
3. `npx wrangler deploy`.
4. The owner signs in with a one-time code, sets a password and turns on two-step sign-in.
5. Later, to open sign-ups: set `TAKEDOWN_CONTACT`, then `OPEN_SIGNUPS = "true"`.

Old app versions can't sign in to the new server; they are told to update.

On a new Cloudflare account, first `npx wrangler d1 create deivox-social` and
`npx wrangler r2 bucket create deivox-media`, put the database id in `wrangler.toml`, and set `OWNER_CODE`.

At crew size this costs nothing on Cloudflare's free plans.
