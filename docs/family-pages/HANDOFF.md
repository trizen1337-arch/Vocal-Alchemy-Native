# Safety desk and family pages: plan and handoff

Read this first if you pick the work up. It is kept current after every step; "Where it stands" is the truth, the rest is the plan.

Branch: `claude/deivox-web-family-pages`, started from `claude/deivox-web-dx-consolidation` at fc4964a.
The owner's word: "Build it" (Dec 30, 2026), to "Should I build the safety desk and the parent's page, switched off?"

## Rules that hold

- Everything here is **off** unless its flag is set. Nothing goes live, no migration is applied, no bucket or key is made without the owner's yes.
- Sign-up stays 18 and over. No account for anybody under 18, and nothing in the data says that a page is about a child.
- Don't push to `claude/deivox-web-dx-*` or `claude/deivox-web-next-update`: other agents own those. Leave the Smart Input harness alone.
- Never put `[site]`, `[live]` or `[release]` in a commit message: they start things. No pull request unless the owner asks.

## Where it stands

| Step | State |
| --- | --- |
| 0. This plan | written |
| 1. Safety desk, server | **built, tests pass** (`src/safety.js`, migration 0043, `test/safety.test.js`; the key half in `web/public/js/hold.js`) |
| 2. Family pages, server | **built, tests pass** (`src/quiet.js`, migration 0044, `test/quiet.test.js`) |
| 3. Both on the website | **built** (`web/public/js/quiet.js`, `desk.js`, `hold.js`); browser test `web/test/family-pages-browser.js`, run by the website checks: see "Runs" |
| 4. Android | not in this round |

## What it is

**Safety desk** (flag `SAFETY_DESK`): the design in `docs/audit/CHILD-SAFETY-DESIGN.md`. A report reason of its own hides a thing at the first
report, an encrypted copy goes into a separate store, and only the owner can open and decide it.

**Family pages** (flag `FAMILY_PAGES`, and it needs the safety desk on as well): a grown-up with an account posts songs to a page that only people
with its link can open. No comments, no messages, no follows, no links out. Called a *quiet page* in the code, because any artist may have one
and it never says why.

### Decisions, and why

1. **Quiet songs live in tables of their own**, not in `tracks`. Some thirty files read `tracks`; a flag there would leak at the first query that
   forgets it. In a table of their own they can't turn up in feeds, radio, judging, charts, search or profiles.
2. **The copy into the store is made when the report comes in**, not when the owner decides. In between, the person could delete the account.
   The original stays hidden where it is until the owner decides, because the server can't read its own locked copy back.
3. **Locked with the owner's public key.** The private key is never on Cloudflare or GitHub. The owner's browser opens the copy.
4. **Any report about a quiet song pauses its whole page** until the team has looked.
5. **Library beats only** as the way to work together in this round. Verses from other artists come later and need the lawyer's answer first.

## The safety desk, as built

- On only when `SAFETY_DESK = "true"`, the R2 bucket is bound as `HOLD` and `HOLD_PUBLIC_KEY` holds the owner's public key (base64 SPKI). Miss one and
  the reason isn't offered and `GET /v1/features` says `safety: false`.
- `POST /v1/reports` with `reason: "child_safety"` writes the report, hides the thing, opens a hold, locks a copy away and tells the owner.
- `GET /v1/safety/holds`, `GET /v1/safety/holds/:id`, `GET /v1/safety/holds/:id/items/:kind`, `POST /v1/safety/holds/:id` with
  `{do: "report", reportNo}`, `{do: "release", misuse?}` or `{do: "keep", until}`. Owner only, two-step sign-in on, password typed in the last 10 minutes.
- What is held answers 404 for songs and beats, and 403 `with_owner` in the team's tools. The reports list shows one row with nothing in it.
- The ten-minute housekeeping finishes copies that failed, reminds the owner daily, and empties a hold when its year is over.

Known limits: nobody can decide about the owner's own things but the owner. While an unproven report from a new account is open, the thing stays up and only the
owner can act on it. The Android app doesn't offer the reason yet and shows the owner's notice as an ordinary "reports" line.

## Family pages, as built

- On only when `FAMILY_PAGES = "true"` and the safety desk is on. `GET /v1/features` says `quiet: true` then.
- The owner lets people in by hand: `POST /v1/admin/quiet {handle, on}`, at most 25 (`RULES.quiet`). Each has up to 3 pages of 30 songs, 5 new songs a day.
- `GET /v1/quiet` is everything somebody has. Making a page or a song, renaming and a new link take the password typed in the last 10 minutes.
  Posting takes `agreed: true`. Names with links, @names or phone numbers are refused. Covers are drawn (`GET /v1/looks/0` to `7`), so no photo goes up.
- `/q/<key>` is the page: songs, a player and "Something's wrong with this". It names no account, tells search engines to stay away, and the title a chat shows
  for the link is only "Deivox". A plain play count is all that is kept about listening.
- One report by the link closes the page. An ordinary one goes to the team, who may then listen; "Put it back" opens the page again. A safety one goes to the desk.
- Deleting a song, a page or the account deletes at once and for good, also with the flags off.

Not built, on purpose: showing quiet songs to everybody, reactions, verses between artists, kids' own accounts. A word filter for titles isn't there either.
An account from before birthdays were asked counts as a grown-up here, because the owner lets each one in by hand.

## Order

1. Safety desk on the server: migration, `src/safety.js`, the reason, hiding, the locked store, the owner's decisions, reminders, the yearly sweep, tests.
2. Family pages on the server: migration, `src/quiet.js`, invitation by the owner, page, songs, link, pause, account deletion, tests.
3. The website: the reason in the report sheet, the owner's desk, the parent's page.
4. Later, each with its own yes: Android, songs to everybody on Deivox, verses from other artists, accounts for 16 and 17.

## What only the owner can do

- Say yes to putting any of it live.
- Make the key pair and keep the private half (the desk's screen does it in the browser).
- Create the R2 bucket `deivox-hold` and say yes to the two migrations.
- Write to `ESPteam@ncmec.org` to be registered for reporting.
- Get a lawyer's answer before any quiet song is shown to everybody. The questions are in the owner's plan document.
