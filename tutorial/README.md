# The picture lessons

Twenty lessons, 136 pictures: 1 to 10 to start, 11 to 14 on effects, 15 to 18 on the beat maker, 19 and 20 to finish a song. On January 1, 2027 every lesson was walked again on `claude/beta8-join` 2b04ec19 with the studio of web check run 53097905545 (its code is the same). Only joining had changed, so lesson 1 is new there; the other pictures are from Beta 7 and 8 and still right. Taken on the demo town. Nobody's real songs or names are in them.

`cards/app.py <pictures> <app/src/main/assets/lessons>` writes the lessons for the panel inside Deivox (branch `claude/deivox-web-lessons`, docs/lessons.md there).

1. Push this branch: `runs.json` says which parts are walked. `tour.js` taps the middle of every circle, so a screen that moved shows at once.
2. Read the `PIC` and `MARKS` lines from the job's log into webp files and `marks.json` (this folder holds the final one, with four circles moved by hand: 1-2, 4-3, 5-3, 9-7).
3. `cards/cards.py <pictures> <cards>` draws the cards; `cards/pack.py <pictures> <cards> <out>` makes the PDFs and the page. They need Pillow, `onest.ttf` (app/src/main/res/font) and `onest.woff2` (web/public/fonts) beside them.

The page is the private one of December 26 (same link, new version). PDFs: the project's shared folder, `tutorial/`.

## What trips up a first-timer in the studio

From one walk through a first song at phone size (412 x 868, Chromium, made-up account). Not a test with real people. The owner picked 2, 4 and 5 on January 1; they are built, with typing a value for a knob (docs/beta7-candidate/HANDOFF.md). 1 and 3 stay as they are. The list tells how it was before.

1. **+ Add beat** opens only the phone's own files (`ui.pickBeat`, SongScreen.kt). Somebody without a beat is stuck there. Simplest: a small sheet with Deivox's beats, Make a beat, and From my phone.
2. **The studio starts empty**: "No projects yet", then New song asks Vocal session or Blank project. Simplest: with no songs, three big buttons (Sing or rap on a beat, Make a beat, Start empty).
3. **The red button asks first**: "Turn on Do Not Disturb" comes up, and a tap beside it closes it with nothing recorded and nothing said. Two more notes (key, timing test) show before the first take. Simplest: record right away, show tips after the first take.
4. **Retake** appears right beside Effects and records again at once. Undo and Takes bring the old one back. Simplest: ask first, or move it.
5. **Buttons without names**: the four on top and M, S, headphones. Simplest: a small word under each.

Fixed since the list of December 26: Draw notes no longer freezes, Post to Deivox is on top of the share menu, the beat stops with the take, and the red button makes a voice track on a made beat.
