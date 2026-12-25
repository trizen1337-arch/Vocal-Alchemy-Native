# Deivox

A recording studio for Android with a place to be heard: record vocals over a beat, make the beat,
mix, master, post the song, have it judged without a name on it, and battle.

Alpha. Built for one phone first, a Samsung Galaxy S23, and not in any store.

## What it does

**Studio**, without an account and without a connection:

- Vocal recording over an imported beat, with punch-in, loop takes, retakes, and hearing yourself while
  you record. Speaker Mode for recording without headphones. Class-compliant USB interfaces work too.
- Editing by touch: split, trim, move, fade, copy, reverse, transpose, stretch. Takes on disk are never changed.
- Pitch correction, vocal racks and a library of effects, from compressors to tape and gaters.
- A drum sampler with kits, a step sequencer, instruments with a keyboard and a note editor, SF2 import.
- Mixing, mastering with loudness and true-peak measurement, and export to WAV or M4A.

**Social**, by invite for now: a feed, blind judging, battles, a beat library, contests, charts, crews, chats and
songs made together. It has its own server in `social/worker`.

## Built on PAW

Deivox is a changed version of [PAW](https://github.com/Dirt-m/paw), a multitrack recorder for Android by
Dirt-m and the PAW contributors. The recording engine, the timeline, the song files, the first eight effects and
many of the studio's screens began there. Everything up to commit `a260b6f` (November 9, 2026) is PAW's; it has
been changed and added to since December 23, 2026.

`docs/engineering.md`, `docs/scope.md`, `docs/status.md` and `docs/ui.md` are PAW's own notes. They still explain
how the engine works, and no longer describe everything around it.

## Building

JDK 17 or newer, an Android SDK with NDK 28 and CMake 3.31, and a phone with Android 12 or newer.

    ./gradlew assembleDebug

`tools/host_checks.sh` checks the sound code on a computer, and `tools/snapshots.sh` draws the screens without a
phone; the social ones need Node 22.5 for the demo server. The server's own tests: `cd social/worker && npm test`.

## Notes

- `docs/vocal-alchemy/`: what changed in each alpha, and what was and wasn't checked.
- `docs/social.md`: the social side of the app.
- `social/worker/README.md`: the server, its rules, and how a new version goes live.

## License

GPL-3.0, like PAW. See `LICENSE`. The other code, icons and lettering in Deivox are listed in the app under Settings,
Credits and licenses; their texts are in `app/src/main/assets/third-party-licenses`.
