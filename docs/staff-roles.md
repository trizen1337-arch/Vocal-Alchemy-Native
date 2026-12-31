# Who helps · staff permissions and the role screen (DX-OPS-002, DX-OPS-003)

Branch `claude/deivox-web-dx-staff-roles`, from `claude/deivox-web-dx-consolidation` d47d095. Not merged, not live. No migration: what it needs came with 0038 to 0042. Nobody's real role was changed. The audit it answers is DX-OPS-001.

**Place, role, title.** A place in the team (mod, admin) is `users.role`. A role in the music (Reviewer, Official Judge, Music Curator) is a `permission` in `editorial_assignments`. A title (Founding ...) is a `title` there and lets nobody do anything. They stack in any way and none brings another, but for one: whoever has a place in the team also reviews, until the owner takes that off.

## The ten gaps

Each has a test of that name in `social/worker/test/staff-gaps.test.js`. All ten fail on the server of d47d095 and pass here.

| Gap | Now |
| --- | --- |
| 1 | A Deivox playlist belongs to the team. Whoever leaves the team can't change it any more |
| 2 | An admin gives nothing to themselves, and takes no tick or membership from the owner or another admin |
| 3 | An admin can't make a reset code for anyone with a role from the owner. Codes from before end when a role is given |
| 4 | Radio, Deivox playlists, the beat of the day, spotlights and Featured are picked by someone with no part in the work, the owner included (`403 own_work`) |
| 5 | Mods don't read credits, resets, memberships and holds in the team's record, or who judged a song |
| 6 | A mod can't mute someone with a role from the owner. A ban ends the place and the roles, and lifting it brings none back |
| 7 | A song set aside to check judges can be put back (`POST /v1/admin/calibration {trackId, on:false}`), and its artist hears both times |
| 8 | Everything staff does leaves a line, also contests, problems, versions, submissions and the shortlist |
| 9 | Someone whose age is being looked at has no staff tools until it is settled, but for the owner |
| 10 | One line of reviews, and one check of who writes them. The old queue is gone |

## The screen

Team > Who helps, on the website (`web/public/js/roles.js`, `/helpers` and `/helper/:handle`) and Android (`RoleScreens.kt`). Same words on both; `web/test/same.test.js` holds them together.

- **Owner**: everyone with a place, a role or a title, and a page for each with one switch per role and title. "Take everything off" leaves the titles. The password is asked for when it was last typed more than ten minutes ago.
- **Owner, once**: "Who picks Featured songs?" lists mods and admins without the curator role, with "Make curator". "Leave it at that" is kept on that device.
- **Admin**: the same list, and only mod or no place. **Mod**: no list.

API: `GET /v1/admin/team?roles=1` (without `roles=1` the answer is the old one, for installed apps), `GET` and `PUT /v1/admin/editorial/:handle` now also answer `person`. Giving a role tells the person (`role`, or the new notice kind `role_music`, which installed apps show as "did something new").

## Release

1. Server with migrations 0038 to 0042, in order. It must contain `share.js` and `media.js` of dffb955, as d47d095 does.
2. Website, then the apps.
3. From step 1 on, mods and admins can't feature songs or artists. **The owner opens Who helps and presses "Make curator"** for whoever should. Nobody is given it by the update.
4. The owner can no longer put their own songs on the radio, in Deivox playlists or in Featured. What is there already stays until it is taken off.

Rolling the server back: roles stay in the table and the old code ignores the new log lines. The new website needs the new server.

## Merging

Tried file by file against the branches of Dec 31. One conflict each in `profile.js`, `team.js` (server) and `app.js` (web) with `claude/family-pages-android` 697b38e; one each in `app.js` and `same.test.js` with `claude/listener-radio-dmtc-dmie` 18ce2fe. All are lines added next to each other but should be read. `radio.js` has only an import and the own-work check in `pick`. `music/listening.js` on the listener branch asks for a moderator where Music Curator may be meant. `RoleChoice` in `TeamTools.kt` and `roleChoice` in `tools.js` are gone; use `whatTheyCanDo`.

## Known, and left

- Someone who only curates has no button for it on Android; the website has it. The screen says so. That is DX-OPS-004.
- Official Judge changes nothing until judge rewards are on. Ambassador can't be given: it isn't built.
- Titles don't show on anyone's page yet.
- No screen lists the songs set aside to check judges. The team's sheet on such a song puts it back.
- A mod who opens the sheet on an unnamed judge's comment and finds no "Mute" can guess that the judge holds a role. The name stays hidden.

## Checks

On commit 6809f49. What came after it is this file, one sentence of the panel and a picture's name.

- **Ran**: 421 of 421 server tests (`cd social/worker && npm test`), 10 of them the gaps and 4 the roles (`staff-roles.test.js`). 68 website tests. All website checks in Chromium and WebKit, studio included. Android's unit and screen tests. Both builds of the app compile, Google Play's too.
- **Played**, over the demo town: `web/test/roles-browser.js` in Chromium and `SocialScreens.roles_given_and_taken_off` on Android give, stack and take off roles, with a wrong and a right password on the web and the right one on Android. An admin gets only mod or no place, and the server refuses the rest.
- The Android emulator run passed. It goes through the studio, not through this screen.
- **Needs**: a real phone and a real iPhone, and the owner's own account on the live server. Nobody has pressed through it there.
