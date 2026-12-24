# Alpha 21: the social side, finished

Branch `claude/alpha21-social`, on top of alpha 20. Not merged into the baseline, not signed for release, not released.

It needs the new version of the social server. The one that is live now (24 Dec) doesn't know these screens.

## What it is

Modeled on Rap Fame from the owner's screenshots: its features and where things are. The colours, lettering, icons and drawings are Deivox's own. Nothing comes from Rap Fame's recorder. Left out: ads, videos, merch.

- **Bottom bar:** Feed, Studio, a big +, Discover, your picture. Judge now, the bell and messages stand over the feed, with Hot, Recent, Following and News under them.
- **Song cards:** big cover, badges, play in the middle, quick reactions, bands for features and battles. A song goes on playing while you look around, with the screen off, and from the lock screen.
- **Battles:** the three dots on someone's page, Call to battle. Pick a beat from the library, your saved ones or your own, or go acapella. Record it in the studio or send a song you have. They are told, hear it, and answer on the same beat. Then voting opens for two days: both sides have to be heard first, and the score stays hidden until you vote.
- **Judging:** bars, delivery, impression. The artist never learns who judged. Each one earns a credit, or a listen for a song of your own that you pick. Feedback you get can be marked Helpful or Generic.
- **Beats:** a library others record on, with credit and a count of who used it. A beat of the day, and contests, both opening straight into the studio.
- **Charts:** songs, artists, rookies, beats, battlers, battles, crews, judges, by week or all time.
- **Crews:** banner, hiring badge, power and rank, name tags, tabs for members, feed and beats, a chat of their own, and weekly clashes.
- **Also:** photo posts, playlists, search and tags, public rooms, private chats with requests, songs passed back and forth, daily and weekly steps, activity, phone notifications, links that open the app.

## Storage

Every stored file counts, previews and pictures included. Space is reserved in one step, so uploads at the same moment can't pass the cap together. An upload that was cut off is cleared after an hour. 1 GB a person, 9 GB in all, inside the free 10 GB.

## Accounts

- The owner can't be banned, reset or demoted, and only the owner makes admins.
- Two-step sign-in for anyone who wants it. Passwords are never sent, and what is stored is slow to guess and useless without a secret kept apart from the database.
- Everyone gets a recovery code to write down. It works once.
- Sign-ins end on their own, a new password signs out other phones, and each phone can be seen and removed.
- Joining stays by invite and payments stay off. The server won't open either before there is a takedown contact, an owner's password and two-step sign-in.
- Run Deivox, on the owner's page, shows what is still missing, how full the storage is, and the reports.

## Checked

- The server's rules: 109 tests, among them uploads that cross, the live account coming through the update, and every way into an account. The live database has the same shape as the one the update was tried on.
- Every social screen, about 75 pictures and flows, drawn from the real server code: once with a town of invented artists in it, once on its first day with nobody but the owner.
- On an emulator with Android 14, against the same server: joining, posting a song, playing it, jumping in it, the next song with the app put away, pictures, notifications, links. And the whole way from someone's page to a battle: Call to battle, pick a beat, the studio opens on it, a take, the export, Send it, and it is their turn.
- Everything alpha 20 was checked with, the studio's own tests included.

## Not checked

Nothing has run on a phone. The live server hasn't been updated. How notifications and background playing behave under Samsung's battery saving has to be seen on the S23.
