# Alpha 20: one app

Branch `claude/alpha20-one-app`: `claude/alpha19-drums` joined with `claude/social-stages` (1b16038). Both branches stay as they were. Not merged into the baseline, not signed for release, not released. Work on either side goes on from here.

## What it is

Home, Judge, Studio, Chat and Me along the bottom. Studio is the song list, and a song opens full screen as before. The studio needs no account and no connection.

- The social screens wear the studio's look: no outlines, no capitals, the same cards, chips, buttons and lettering, and the wordmark at the top of Home.
- A finished mix asks, when signed in, whether it goes to Deivox or to another app. The question is a card like the others now.
- Settings on the social side lead to the studio's settings.
- Uploading a song with nothing exported yet leads to the studio.
- The strip of empty space over the tabs is gone, and the keyboard no longer leaves one.

## Songs after a reinstall

Android ties files to the installed app. Remove the app and put it back, and the songs are still on the phone but locked: the new app sees the folders and can't open a file in them. Until now such songs were listed and wouldn't open, and nothing in the app could help.

- The song list notices them: "3 songs from before are still on this phone", with Bring them back. The system's folder picker opens on the right folder; Use this folder, Allow.
- Each song is copied whole, every file's size checked and the song opened before it counts. It keeps its name and its place in the list. Saved vocal presets, mastering references and SoundFonts come along.
- The files from before move to `Old copies` in the songs folder. Nothing is deleted; that is for the musician to do once the songs are checked.
- A song that can't be read whole stays where it was and is named.
- Settings has "Bring in songs…" for a folder from another phone or a backup. That folder isn't touched, and a song whose name is taken gets a 2.

## Why a reinstall at all

Previews were built on machines that made up a new signing key each time, so a new one could not go over the last. From here on every preview has the same key, and the build stops when the certificate is another. An install from this build on updates in place. Coming from alpha 19 or older, the old preview has to be removed once.

## Checked

- Pictures of the social screens, signed in, against a stand-in server.
- On an emulator with Android 14: songs, presets and a SoundFont made, the app removed, installed again, and all of it brought back through the real folder picker, byte for byte, and saved to again.
- Everything alpha 19 was checked with.

## Not checked

Nothing has run on a phone. Posting to the live server and playing from it with this build hasn't been tried. The folder picker looks a little different on a Samsung.
