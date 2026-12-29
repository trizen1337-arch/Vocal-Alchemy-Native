# AutoChop and the ears behind it: handoff

Assignment C-010, branch `claude/barvis-autochop-v1`, made from `codex/desktop-web-polish` at 018334b (the newest line
that holds the app, the website and the desktop work together). Work in progress; this page is kept up to date with
every push.

## Done so far

- `cpp/SoundMap.{h,cpp}`: the curves of a recording (level, peak, eight octaves, every 10 ms), and `cutSpots()`, the
  exact frame to cut at. `Engine.soundMap`, `Engine.cutSpots`; on a thread in the browser (`web/studio/gen.mjs`).
- `model/Segments.kt`: background, pauses, hits, changes, beat, and the segments between the cuts. No Android in it.
- `model/SegmentLevels.kt`: which segments stick out, and what little could be done about it.
- `model/AutoChop.kt`: a clip becomes pieces, in one step, with what a clip always had. No change to the project format.
- `tools/autochop/`: makes the sounds it is held against, and scores it. `tools/soundmap_sanity.cpp`,
  `tools/autochop_sanity.cpp`, `SegmentsTest`, `AutoChopTest`.

## Next

The desk between the page and the song (`ChopDesk`), the page itself, Barvis, the takes under a clip, docs.
