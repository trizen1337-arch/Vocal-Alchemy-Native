# Alpha 25: Barvis, and Draw notes

Everything of [alpha 24](ALPHA24.md), and:

- **Barvis**, the in-app assistant, typed to or spoken to, in the app and on the website: [docs/barvis.md](../barvis.md).
- **"Draw notes" no longer stops the app or the page.** The first frame came before the editor knew its size, with rows of
  no height, and it set out to draw two billion of them. Opening the notes of a part had the same flaw. Held by
  `NotesOnPhoneTest` on a running Android, `web/test/notes.js` in both browsers and `RollStateTest`.
- The tests wait by the clock on the wall, and the Android they run on is fetched from more than one place.
