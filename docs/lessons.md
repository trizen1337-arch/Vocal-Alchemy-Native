# The picture lessons inside Deivox

Twenty short lessons, 136 pictures, about 2.8 MB. Asked for by the owner on January 1, 2027: "lets get it fully finished and ready to add a panel for it for ease of use". **Off** until the owner says go.

## The switch

`"on"` at the top of `app/src/main/assets/lessons/lessons.json`. One word for Android, the website and Windows. While it is off nothing leads to them, and the website's `/lessons` says there is nothing there. To try them before that:

- Android: the preview copies (`-PvaPreview=true`, `-PvaOfflinePreview=true`) always show them.
- Website: `localStorage.setItem('dvx.lessons', 'true')` on that one device.

When it goes on, change `assertFalse("off until…")` in `SocialLessonSnapshots.kt` and the same line in `web/test/lessons-browser.js`.

## Where they open

- Studio with no songs: under the three ways to begin. With songs: at the end of the list.
- In a song: the three dots, Lessons (not while recording or exporting).
- The studio's settings, and Settings, Help.

Nobody under 18 sees them (none is let in now): lessons 4 to 6 are about posting, people and judging.

## What is where

- Android: `social/LessonScreens.kt`. The studio's screens only get `onLessons`, null while off.
- Website and Windows: `web/public/js/lessons.js`. The files lie with the studio's sounds (`/studio/a/<print>/lessons/`), so the service worker keeps what was opened and it works offline after that. On Android they are in the app.
- Words are text and not part of the pictures: they grow with the phone's letters and can be read out.
- Finished lessons are ticked on that device only. Nothing is sent.

## New pictures

Branch `claude/tutorial-pictures` walks through the real site over the demo town and draws them: see its `tutorial/README.md`. `cards/app.py <pictures> <app/src/main/assets/lessons>` writes this folder. The taps are at the middle of each circle, so a screen that moved stops the walk.

**Before it goes on with Barvis V3:** `codex/barvis-v3-b` moves the Song, Beats, Lyrics and Settings tabs to a row of their own on a phone. Once that is joined, lessons 2, 3, 4 and 7 to 20 need new pictures. Walk them on that commit. Lessons 1, 5 and 6 don't show the studio's top bar.

Barvis answers questions in a line or two (`barvis/HowTo.kt`); the lessons show a whole thing from start to end. He could open a lesson by its number (`/lessons/3`, `LessonsPage(first = "3")`); nothing does that yet.
