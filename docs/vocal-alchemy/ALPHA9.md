# Alpha 9: the studio you can touch

Branch `claude/alpha9-studio`, on top of `claude/alpha8-core-loop`. Not merged, not signed, not released. ALPHA8.md still describes recording, saving and exporting; this is what is new.

## The screen

- Tabs in a pill: tracks, beats, lyrics, song settings. The mixer is the first button of the transport.
- Slim lanes in the track's own colour (`trackColor`, by id). The header selects; a tap on the selected one opens its inspector. Input, FX, mute, solo, Retake and monitoring of the chosen track are in the row over the transport. Arming several tracks is in the inspector.
- Familiar ways of working, own look: no other app's icons, names or artwork.

## Touch

The playhead stands in the middle of the lanes and the song moves under it, so sliding is seeking and a cut lands on the line. `TimelineState.lineFrame` is the frame on the line. `TimelineMotion` slides, throws and settles, and seeks once, at rest.

One handler, `Modifier.timelineGestures` in `EditGestures.kt`, sits on the workspace around the lanes and decides in the initial pointer pass. Lanes only draw. Before, each lane had a handler of its own, so a pinch across two tracks was two one-finger pans.

| Finger | Does |
|---|---|
| Drag sideways | Slides the song, and glides on when thrown |
| Pinch | Zooms time around the line; two fingers one above the other set the track height |
| Tap a clip | Selects it and shows its tools; again lets go |
| Hold a clip, then drag | Carries it, also to another track of its kind |
| Drag a round grip | Trims |
| Tap an empty spot | Chooses the track; offers Paste after Copy |

During a take the line belongs to the take: nothing slides or moves, zoom still works.

## Clip edits

Split at the line, copy, paste, duplicate, volume, normalize, shift, fade; and transpose, time-stretch, reverse, clean noise. The last four write a new file (`ClipFx.cpp`, `SongController.renderClip`) and point the clip at it. `Song.renders` keeps the recipe, so every change starts from the recording again and "Back to the recording" always works. Copies are named `edit-…`; ones nothing uses go to the trash when the song is next opened.

Pitch and length use Signalsmith Stretch (MIT, vendored unmodified, see its NOTICE).

## Fixed after review

- `levelMaster` returns only a chain whose own measurement kept to −1 dBTP, or fails. `applyLeveled` checks again, and refuses a result measured on a mix that has changed since.
- `RecordingService.state` says when Android refused it. The song then shows "Keep this screen open", and a take is ended and kept if the app is left. A take that is pure silence is reported.
- `Track.backing` is explicit: set by Add beat, by the session template and in the inspector. Older songs: imported audio on a track with no input. Imported vocals can be sung over.
- Stems all have the length of the whole mix, tail included, checked per file.
- A manifest is read back as a song before it replaces the current one, and only one that opens becomes the backup.

## How it was checked

- `tools/host_checks.sh`, now with `clipfx_sanity`: pitch, length, onsets, reversal, noise, all measured on synthetic signals.
- `TimelineGestureTest`: fingers on the real screen. `ControllerEditsTest`, `ClipEditsTest`, `AutoMasterTest`.
- `RealSessionTest` on an Android 14 emulator, now with every clip edit and stems of one length.

## Only a phone can tell

How the gestures feel at 120 Hz, how a voice sounds transposed, stretched or cleaned, whether Android ever refuses the service on the S23, and everything in the same list in ALPHA8.md.

## Not done

Live pitch correction, buses and sends, automation, selecting several clips, merging clips, saving your own effect presets, a wet/dry blend for a whole chain, project bundles.
