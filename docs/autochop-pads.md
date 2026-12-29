# Pieces of a recording on the sampler's pads

Assignment C-011, branch `claude/autochop-sampler-integration`, made from `claude/barvis-autochop-v1` at 4cac4d5. Nothing
is merged, deployed or released. The owner decides that.

What AutoChop finds in a recording ([autochop.md](autochop.md)) goes onto the pads of a beat track: chosen, heard first,
in the order it is played. There is no second hit finder: the pieces are AutoChop's own segments.

## For somebody using it

- *From Chop.* Tap a recording, the three dots, *Chop*, pick a way of cutting, then *Put the pieces on pads*. The clip
  on the timeline doesn't have to be cut for that, and isn't.
- *From one that is cut already.* Tap a piece, the three dots, *Sample to kit*, then *All n pieces of it*. Levels that
  were changed, and pieces that were moved or deleted since, are taken as they are now.
- *Barvis.* "Chop my vocals and put them on my pads", "slice this loop on the beat and load it on the pads", "replace my
  pads with these chops". He opens the same list.

The list has every piece with its time and length. *Hear* plays one the way its pad will: the recording itself with the
piece's level and fades, without the effects of the track it lies on. Silent pieces start switched off. Then:

| Choice | What happens |
|---|---|
| *Fill free pads* | The pieces go behind the last pad. No pad that is there changes |
| *Replace pads* | The marked pads get the new sounds, in their order. As many as there are pieces are marked to begin with; a tap changes that. Steps made with a pad stay and play the new sound |
| *New beat track* | A track of its own, with nothing on it but the pieces |

A line above the button says what it will do, and the button carries the number: *Put 12 on pads*, *Replace 8, add 4*.
Nothing in the song changes before that tap. Afterwards Beats opens on the pads.

**More pieces than pads.** A track has 32 pads. The first pieces that fit go on, the line says how many stay off, and
nothing that was there is pushed out. *Those instead* beside the line chooses the rest, for another beat track. With *Replace*,
pieces beyond the marked pads go on free ones. A pad holds 30 seconds; a longer piece is marked and keeps its first 30.
All recordings on pads come to four minutes at most (90 MB), because pads play from memory.

**Undo.** One step takes all of it back: the sounds, the pads that were added, a new track with them. Redo brings it
again. It is the undo every pad edit has always had, so it ends with the session. Listening and choosing are no steps.

## How it is built

```
ChopDesk.view (segments, cuts, attacks)      a clip that was cut before
        │ ChopDesk.padPieces()                       │ Track.cutPieces()
        └───────────────┬────────────────────────────┘
                        ▼
model/PadPieces.kt   PadPiece                 a Sample without an id, its place, its kind
                        ▼
ui/PadPicker.kt      the list                 SongController.auditionPad(): one piece, heard bare
                        │                     SongController.padFill(): what would happen, for the line and the button
                        ▼
SongController.putOnPads()                    List<Sample>.filledWith(), one undo step
```

- *Sample to kit* (`sampleFromClip`) goes through `putOnPads` as well, so there is one way onto a pad. Two things follow
  for it: a full track says so instead of getting a 33rd pad, and it waits while a take is being recorded.
- `putOnPads` keeps a replaced pad's id, so patterns go on; its old sound and settings go, group and side included.
  The new sounds belong to no kit (`place` -1), so changing the kit leaves them alone.
- *No change to the project format.* A pad is a `Sample` with the fields it had: the recording, from where, how long, the
  level, the fades. Every version there is can open such a song. No file is written or copied.
- *Edges.* The first and last piece keep the clip's own fades. At a cut it is the *Fades* setting of the Chop page (10 ms),
  at least 1 ms in and 5 ms out, and only 1 ms before something that is struck, so a drum keeps its start.
- *Barvis.* `Act.ToPads` (`to_pads`), `Kind.Go`: he opens the list and never changes a pad himself. Its slot is the way
  of cutting, the track, and `swap` for *Replace*. "Chop it and put it on pads" is one step, not two (`Barvis.parts`).
  Without a way of cutting, a recording that is cut already comes with the pieces it has. `ear.bin` was trained again.
  Speech recognition wasn't touched. Another branch with a new act: merge the `.jsonl` lines and train once more.

## Tests

*No voice in these tests is a real one, and nobody has listened to this on a phone.* The sounds are made by arithmetic,
but for the drums, piano and bass named so in `PadPiecesTest`, which are recordings from the app's own sounds.

| What | Where | Kinds of sound | Result |
|---|---|---|---|
| A pad is the recording from cut to cut at the clip's level, begins and ends in silence, a drum keeps its attack | end of `tools/autochop_sanity.cpp`, through the real sampler | words cut in pauses, drum hits, slices of a held note on the beat | passes |
| Order, fades, levels, names; free pads, marked pads, too many, too long, too much memory; a recording cut before | `PadPiecesTest` | none needed | passes |
| Drum hits, vocal chops, instrumental samples and slices on the beat, from AutoChop's own cuts to the pads | `PadPiecesTest` | 10 of AutoChop's sounds: 3 drum loops (2 real), 4 voices, a whole instrumental, real piano and bass, guitar | passes |
| One undo step with and without a new track, steps keep playing, saved and read again, another kit leaves them alone | `PadsTest` | the engine is a stand-in | passes |
| The list: heard, chosen, *Those instead*, put, replaced, undone; Barvis opens it both ways and changes nothing | `TracksChopSnapshots` | drum loop, rap; curves of made sounds | passes |
| What he understands | `BarvisTest` | | passes |
| Heard, put on pads, struck and undone with the real engine on an Android emulator | `RealSessionTest` | made voice | passes (20 of 20 in that suite) |
| Asking Barvis, hearing a piece, putting them on pads, saved, undone, the recording the same file | `web/test/pads.js` | a tone with two rests | passes in WebKit and Chromium |
| The same on a real Windows machine in Edge, and the desktop app starting there with the engine ready | *windows* in `web.yml` | the same | passes |

The full checks ran on 77ad6d6, the last commit that changes code, on Dec 29, 2026, and every job passed:

- Core loop checks, run 52515793543: host checks, preview build, JVM and Compose tests, and the emulator (20, 12, 6, 1 and 1 tests).
- Website checks, run 52515793568: web tests, studio, screens and tours in WebKit and Chromium, and the `windows` job (AutoChop and "Pieces on pads" in Edge, and a start of the desktop app).

The run before it (1962988) failed one emulator test: retraining had made Barvis unsure of an older phrase. Four more learned lines and a retrain fixed it. WebKit's "Draw notes" step failed once there too and passed before and after; it is a flake also seen in C-010.

Trial merges at 1962988 were clean with claude/production-readiness-fixes c0c2e42, codex/barvis-speech-reliability a3ad41f, codex/chat-emoji 4fef7a6, codex/p0-005-auth-remediation 38cbc7a and codex/p0-006-publication-readiness 2369277. Each was tried alone, not all together.

Barvis, on 12 new lines about pads that nothing was learned from: 11 came out right with the right way of cutting, and for
one he asked. On the 203 lines never used for anything 91.6% are right and 2.4% wrong, against 87.1% and 3.4% before;
trainings on the same lines move by a few points by chance. A first training made him ask about two lines he knew before
("time to cook, get me in da booth fam", and one about a USB mic), which the emulator's test noticed. Four lines of that
kind were added to what he learns from, and he knows both again. Claude wrote all of these lines.

## How fast

On a shared Linux machine, not on a phone, which takes several times as long:

| | Time | Memory |
|---|---|---|
| Making 400 pieces and laying out the pads | 0.2 ms | |
| Reading 32 pads of 2 s from the file, once, off the audio thread | 9 ms | 24.6 MB |
| The most the pads of a song can take this way, 4 minutes | | 92 MB |

Listening to the recording is AutoChop's own and isn't done again. Nothing new runs in the audio callback, nothing is
uploaded, and no library or service was added.

## What it can't do

- What AutoChop misses is missing here as well: hats under a ringing snare, some hits in very fast loops.
- The effects of the vocal's track don't come along. The pad plays through the effects of its beat track.
- Pieces keep ringing over each other, as pads do. *One at a time* or a group in the pad's *Sound* page changes that.
- No pattern is made that plays the pieces back in their order.
- A level above +36 dB is brought down to that, the most a project file takes for a pad.
- Fades of a second or more at the start of a clip reach only into its first piece.
- Nobody has listened to this on a phone, and no real voice was used.

## Putting it in, and taking it out

In: it sits on top of AutoChop and needs it, so merge this branch in the place of `claude/barvis-autochop-v1`. Then the
full checks (a push without `[quick]`), and listen on a phone. No server, database or setting changes with it.
`.github/workflows/web.yml` got two things: it runs for `claude/autochop**`, and there it has a Windows job.

Out: revert the merge. Songs with pieces on pads stay as they are and open in every version.

## Files

New: `model/PadPieces.kt`, `ui/PadPicker.kt`, `PadPiecesTest.kt`, `web/test/pads.js`, this page.

Changed: `SongController.kt` (`putOnPads`, `padFill`, `auditionPad`, `sampleFromClip`), `ChopDesk.kt`,
`ui/{ChopPage,SampleToKitPanel,EditGestures,SongUi,BarvisStudio}.kt`, `barvis/{Acts,Slots,Barvis}.kt`,
`social/BarvisSocial.kt`, `assets/barvis/ear.bin`, `test/resources/barvis/`, `tools/{autochop_sanity.cpp,host_checks.sh,contact_sheet.py}`,
tests in `PadsTest`, `TracksChopSnapshots`, `BarvisTest`, `RealSessionTest`, and two workflows. The engine's C++ is as it was.
