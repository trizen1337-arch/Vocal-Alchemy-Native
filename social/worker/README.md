# Deivox social backend

One Cloudflare Worker, a D1 database and an R2 bucket.

**Deployed Dec 24, 2026** as `deivox-social` at https://deivox-social.risingsunresell.workers.dev with D1
`deivox-social` (tables from `0001_social.sql`). R2 isn't switched on in the account yet, so the
`MEDIA` binding is missing and audio routes answer `storage_not_ready` until the bucket is made and bound.

## Tests (offline, nothing to install)

    cd social/worker
    npm test          # Node 22.5 or newer

`test/fakes.js` stands in for D1 (SQLite through `node:sqlite`, the same
engine D1 runs) and R2 (in memory). The clock and the random numbers are
fixed per test, so every rule below is checked at its edges.

## What each stage does

| Stage | Routes | Rules the server enforces |
| --- | --- | --- |
| 1. Share with the crew | `/v1/signup`, `/v1/signin`, `/v1/me`, `/v1/users/...`, `/v1/tracks/...`, `/v1/media/...` | Handle plus device token, recovery code to move phones. First account is the owner (admin). Invite codes while closed. 13+ answer required. Ogg Opus only, 25 MB a song, 1 GB each (5 GB Premium), 10 uploads a day. One counted play per listener per track per day. |
| 2. Safe to open up | `/v1/reports`, `/v1/users/:h/block`, `/v1/admin/reports`, `/v1/admin/actions`, `/takedown`, `/v1/legal` | Three separate reports hide content until reviewed. Blocks hide both ways everywhere. Ban signs out. **Open sign-ups stay refused until `TAKEDOWN_CONTACT` is set.** |
| 3. Judge sessions | `/v1/judge/next`, `/ping`, `/skip`, `/rate`, `/v1/judge/stats`, `/v1/tracks/:id/listens`, `/v1/admin/calibration` | Server picks the track, randomly among the front of the line. New tracks first until 10 judged listens or 72 h. Double-blind: no title, artist or track id until rated; judge comments never name the judge. Never your own track, never the same artist twice in 30 days. 60% or 90 s heard, and heard time can't run ahead of the clock. 3 skips a session, skips earn nothing. 1 credit a judgment, 30 a day. Weight: new accounts ×0.25 (7 days or 20 judgments), pair discount ×0.25, flat scores ×0.5, heavy skipping ×0.5, calibration tracks (about 1 in 20) set the base, removed judge comments ×0.8. |
| 4. Feeds and charts | `/v1/feed/new`, `/following`, `/hot`, `/v1/tracks/:id/push`, `/v1/push`, `/v1/charts` | Hot = organic slots, every 4th slot a pushed track, every 5th at most a labeled boost; boosts never fill empty organic slots. Free push: 1 a week (Monday UTC), 24 h, doesn't stack. Charts: weighted judged ratings and organic plays only, weekly. |
| 5. Crews and contests | `/v1/crews...`, `/v1/contests...`, `/v1/admin/contests` | Crew page, join code, crew sign-up codes, one crew push a week for a member's track. Contests need the beat marked cleared, take one entry each made during the contest, free to enter, ranked by judged rating given while it ran. |
| 6. Collab and messages | `/v1/collabs...`, `/v1/messages...` | Only between mutual follows or crew members; a block stops both. One turn at a time: only whoever holds the turn adds beats, stems or takes, then passes it. 50 MB a file, counted in storage. |
| 7. Money | `/v1/store`, `/v1/purchases`, `/v1/reviews/...`, `/v1/admin/roles` | All behind `PAYMENTS_ENABLED=false`. Even with it on, every purchase is refused until a Google Play service account is set up (`verifyWithPlay`). A purchase token grants once. Boost = 24 h / 72 h / 7 d in labeled slots. Pro review goes to a reviewer, due in 7 days, 200+ characters, never in charts. |

All the numbers live in `src/rules.js`. Uploads stop for everyone once the site stores 9 GB (`siteStorageBytes`, or `SITE_STORAGE_CAP_BYTES`), so R2 stays inside its free 10 GB.

## Trying it locally later

With Wrangler installed (`npm i -D wrangler`, not done here), `npx wrangler dev`
runs it on the laptop with local D1 and R2, and
`npx wrangler d1 migrations apply deivox-social --local` makes the tables.

## Deploying (waits for the owner's yes)

1. `npx wrangler d1 create deivox-social`, put its id in `wrangler.toml`.
2. `npx wrangler r2 bucket create deivox-media`.
3. `npx wrangler d1 migrations apply deivox-social --remote`.
4. `npx wrangler deploy`.
5. Sign up first from the app: the first account becomes the admin.
6. Set `TAKEDOWN_CONTACT` before turning on `OPEN_SIGNUPS`.

Costs at crew size are $0 on the free plans (see the social plan).
