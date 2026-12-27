# The .deivox project file

One song in one file, to go on with on another phone, on the website or with
someone else. It needs no account and no connection. The Android app and the
website read and write the same file with the same code
(`app/src/main/kotlin/org/paw/app/model/ProjectFile.kt`).

## Container

A plain zip that any program can open, with these limits so that it can be
written and read front to back:

- files are stored, not compressed; sizes and CRC-32 are in front of each file
- names are UTF-8; no zip64, so at most 4 GB
- `manifest.json` comes first, then the files in the order it lists them
- a file packed again by another program is refused, because its order and its
  sizes can't be trusted any more

| Path | What |
| --- | --- |
| `manifest.json` | what is inside |
| `project.json` | the song: tracks, clips, patterns, notes, effects, racks, mastering, lyrics, tempo |
| `audio/<name>.wav` | recordings, as they were recorded: 48 kHz, 1 or 2 channels, 16/24/32-bit or 32-bit float |
| `sounds/<sha256>.sf2` | the musician's own SoundFonts, if they were sent along |

## Manifest

```json
{
  "format": "deivox-project",
  "version": 3,
  "needs": 1,
  "app": "0.1.0-alpha.24",
  "made": 1766700000000,
  "song": { "name": "South Wicked", "uid": "…", "tracks": 4, "seconds": 182.4, "bpm": 93 },
  "files": [
    { "path": "project.json", "bytes": 18211, "sha256": "…" },
    { "path": "audio/take_20261225-141210_t1.wav", "bytes": 26214444, "sha256": "…" },
    { "path": "sounds/….sf2", "bytes": 8123456, "sha256": "…", "name": "Grand", "id": "0123456789ab" }
  ],
  "lost": ["audio/gone.wav"],
  "without": [{ "id": "0123456789ab", "name": "Grand", "bytes": 8123456 }],
  "beat": { "id": "…", "title": "…", "by": "handle", "name": "…" }
}
```

- `version` is what wrote the file. `needs` is the oldest reader that can open
  it: a small addition raises `version` alone, and a reader passes over files it
  doesn't know after checking them.
- `lost`: recordings the song names that weren't there when it was packed.
- `without`: SoundFonts left out. The song names a SoundFont by the first twelve
  hex digits of its SHA-256, so the same file is found again under any name.
- `beat`: whose beat the song was made on, to be named when it is posted.
- Drum kits (`kit/<id>/<nn>.wav`) and the starter sounds (`starter-1`) come with
  every Deivox. What an id stands for never changes.

## Version 3

A clip, or the level a take was recorded at (`takeGains`), may be up to 501, which
is 54 dB. A song that goes above 64 needs reader 3. Readers of version 2 refused
such a song without saying why; with `needs` at 3 they ask for an update.

A fade may be longer than the clip that carries it while the next clip carries on
the same recording at the same level: the two are one clip that was cut, and the
fade goes on in the next. Readers of versions 1 and 2 shorten it to the clip.

## Version 2

Projects with group buses, sends or mixer automation require reader 2. A
straight mix keeps `needs` at 1. Older readers can play a song with timed
lyrics but discard the marks if they save it again.

- `lyricCues` is an ordered list of `[line, start, end]` entries. The line
  number is zero-based and counts blank lines. A zero end follows the next
  start or one bar for the last line. Times are frames at the project rate.
- A track with `kind` 3 is a bus. It has no clips, input or sends and goes
  to the master. A source track's `output` is a bus ID or -1 for the master
  (the default). Each entry in `sends` has a `bus`, a linear `gain`, a
  boolean `pre` and optional `automation`. A send and the main output cannot
  address the same bus. A project supports up to eight buses.
- `gainAutomation` multiplies the fader by 0–2. `panAutomation` adds an offset
  of −2 to +2, with the result limited to full left or right. A send curve
  supplies its absolute level from 0–1. A curve contains up to 2,048
  `[frame, value]` pairs in strictly increasing order. Playback interpolates
  linearly and holds the first and last values outside that interval.
- Comp selections use the existing clip stack and source offsets. Switching
  takes and saving a comp requires no additional audio files.

## What stays behind

What only means something on the device it was made on: which microphone, how
much it is boosted, what is armed or heard while recording, the click, the
measured delay. The one who opens it records with their own.

Exports, the trash and the audio made from notes stay behind too. Recordings the
song doesn't use, the takes that weren't picked, go along unless they are
switched off, each with where it was recorded and how loud it was.

## Opening one

Nothing in the file is trusted:

1. It is unpacked into a folder of its own that isn't a song yet.
2. Every file must be the one the manifest names, in size and in SHA-256.
3. Every recording must be a WAV the engine plays.
4. The song must hold together: every id once, every clip with its recording or
   pattern, every number within what the studio can do.
5. Only then does the folder become a song, under a name that is free. A song
   that is there already is never changed or replaced.

The same song opened twice stays one song. Another version of a song that is
there comes in beside it.

Songs, tracks, clips, patterns and pads each have a `uid` that stays theirs on
every device. The `id` numbers are the engine's and mean nothing outside the one
song.
