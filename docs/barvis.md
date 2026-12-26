# Barvis: handoff

Barvis is a helper inside Deivox. Somebody types what they want ("let's go to the DAW and record, drop some bars", "pull
up B£NT$", "turn the voice up", "how do I tune my voice?") and he opens it, does it, or explains it in two or three
sentences. The name is the owner's: Jarvis, but with bars.

The owner's words: a small open model is fine if it earns its place, nothing massive. His testers leave when an app has
too many bells and whistles, so Barvis is one row in a menu and a card that closes by itself.

*Where it stands (26 December 2026).* The branch `claude/barvis` starts from `claude/alpha24-projects` at 6fd7c64 and
has new files only. Nothing in the app opens him yet: the hooks below are yours to add. The understanding part is
finished and tested. The card and the two doors are written and compile for Android, and nobody has seen them run.

## The files

| File | What it is |
|---|---|
| `barvis/Acts.kt` | The one list of what can be asked for: 91 acts, each with its kind and the wordings it is asked by |
| `barvis/HowTo.kt` | 58 how-to answers, and 13 things he says no to |
| `barvis/Cue.kt` | Reads a line: slang, typos, numbers, names like B£NT$, and the wordings themselves |
| `barvis/SmallEar.kt`, `assets/barvis/ear.bin` | The trained part: 139 KB, ours |
| `barvis/Barvis.kt` | `hear(line, where, names)`: adds the two up and decides |
| `barvis/Slots.kt` | The name, number, track or sound inside the line |
| `ui/BarvisStudio.kt` | Does an act inside a song, by the calls the buttons make |
| `social/BarvisSocial.kt` | Does an act everywhere else |
| `ui/BarvisCard.kt` | The card: a line to write in, examples, the answer |
| `tools/barvis/` | Trains and scores off the phone, in about 20 seconds |
| `test/.../barvis/`, `test/resources/barvis/` | 11 tests and 1,430 lines people could say |

`barvis/` has no Android and no Compose in it, so the phone and the website can use the same files.

## How he hears

1. **Wordings.** Every act and topic has patterns with alternatives, gaps and places for a name or number. The notation
   is explained at the top of `Cue.kt`.
2. **The small ear.** One table from pieces of words to the 151 things he knows, trained on the 1,030 lines in
   `learned.jsonl` and on about 3,400 lines made from the wordings themselves.
3. **Both are added up.** Clearly ahead: he does it. Two close together: he shows two or three buttons and asks. Weak:
   "I didn't get that", with the nearest things as buttons. He never makes up an answer: all he can say is written in
   `HowTo.kt`.

With a song open, what belongs to a song is preferred, and "let's record" means this song.

## The numbers

Right the first time, on lines nothing was learned from:

| | Lines | Right | Asked, right one there | Asked without it, or didn't get it | Wrong |
|---|---|---|---|---|---|
| Never used for anything | 203 | *85.7%* | 7.3% | 3.4% | 3.4% |
| The same, wordings alone, without the ear | 203 | 79.8% | 0 | 7.8% | 12.3% |
| Of the 203, the 107 least like what it learned | 107 | 74.7% | 13.0% | 6.5% | 5.6% |
| Set aside to choose the weights by | 197 | 81.7% | 9.1% | 4.0% | 5.0% |

What to know about them:

- Claude wrote all of these lines, in many voices, with slang and typos. No real user did. Expect less at first.
- One wording ("how do I trim the start"), one rule ("let's record" in a song) and the lookup of known names were added
  after the 203 lines had been scored once. The score was 85.7% before and after; wrong answers went from 4.9% to 3.4%.
- A line takes 2 to 4 ms on a desktop. It wasn't timed on a phone.
- The same 400 lines came to the same answers in Kotlin for the phone and compiled to JavaScript in node.
- The first set of 330 lines scored 70% with wordings alone. It has been learned from since, so it no longer counts.

What he got wrong of the 203: "is there an iphone version" opened Credits, "open up the booth" opened the song list,
"para" (Spanish for stop) added a track, "thank you so much sweetheart" got a no, "i put in a drum track but theres no
sound coming out" added a drum track, "is my ex gonna text me back" and "pull up vanta granny and follow her" went to
messages, where nothing is sent. He knows English only.

## Why not a bigger model

First choice alone, on the 193 of the 203 lines that ask for one thing (measured here, before the last retraining):

| | Size | Right |
|---|---|---|
| Wordings | 0 | 81.9% |
| Our ear alone | 0.14 MB | 81.3% |
| all-MiniLM-L6-v2 (Apache 2.0) with a layer trained on our lines | 23 MB | 78.8% |
| Wordings + our ear | 0.14 MB | *91.2%* |
| Wordings + MiniLM | 23 MB | 89.1% |
| All three | 23 MB | 92.7% |

This counts the top choice even where he would ask, so it is higher than the first table. 23 MB buys about three lines
in 200.

Two that choose an action themselves were read about and not tried here:

- *Needle 2* (Cactus Compute): 14 MB, about 28 MB of memory, for phones and browsers, Apache 2.0 by its model card; its
  training data is not public. Its makers give 64% on a public phone-actions test before training on one's own actions,
  and 21 to 58 points more after. It looks at five tools at a time, so our list would have to be narrowed first. This is
  the one to try if real misses turn out to be long, odd sentences. Its weights couldn't be downloaded here.
- *FunctionGemma 270M* (Google): 288 MB, about 550 MB of memory, 58% untrained and 85% trained on the same kind of test,
  under Google's Gemma terms, which would need checking beside the GPL. Too big for this.

"Training it on how everything works" in the sense of a chat model that has the app in its head would be worse, not only
bigger: it would have to be trained again for each change, and it can state wrong things with confidence. Here the
knowledge is a list in the app's own code. The compiler, the tests and one command keep it right.

## Putting it in

Load him once, off the main thread, and keep him: `Barvis(SmallEar(assets.open("barvis/ear.bin").use { it.readBytes() }))`.
If the file can't be read, `Barvis()` works with the wordings alone.

1. **The + menu** (`PlusMenu` in `social/SocialShell.kt`): a last row "Ask Barvis", about "Say what you want, he opens
   it", that does `session.show { close -> BarvisCard(barvis, Where.App, names, { session.barvis(it, openSongNamed) },
   { session.message = it }, close) }`. The card closes itself after an act; opening a route closes the sheet as well,
   and none of the acts opens a sheet of its own.
2. **The ⋮ menu in a song** (`SongTopBar` in `ui/SongScreen.kt`): "Ask Barvis" above "App settings", and the card in the
   place where panels go. Its act is `controller.barvis(step, ui, exportMenu = { exportOpen = true })`.
3. **From a song to somewhere else.** The studio door answers `Done.Elsewhere` for what isn't in a song. `SongScreen`
   needs one new parameter for it, and `MainActivity` gives `{ step -> leaveSong(); social.barvis(step, ...) }`. Leave it
   out and he says "That's outside this song".
4. **Names** (`names`): the handles and names they follow or chat with. "lil parsnip" alone then opens that page.
5. **Songs by name:** `openSongNamed` looks in `store.list()` with `plainName` on both sides and opens the one that fits.
6. **The website.** The studio is made from the app's Kotlin, so everything above but `BarvisSocial.kt` comes along:
   `sync.mjs` takes the Kotlin (it ran here) and `assets.mjs` takes `ear.bin` (it was read, not run). `BarvisCard.kt` and `BarvisStudio.kt` have not been compiled
   for the browser. The social side there is JavaScript: compile `barvis/` on its own to a module (111 KB zipped,
   loaded when he is first opened) and write the switch of `BarvisSocial.kt` once more in `web/public/js`. That switch
   is the only part that exists twice; a test that every `Act` id has a case there keeps them together.

Known gaps in the doors:

- "New song, 92 bpm, then record" from outside a song: the song opens after a moment, and the steps after it find no
  song. Keep what is left of `Heard.Do` and run it when the song is open, as `openOn` does for the lyrics.
- "Mix for me" opens the page without the wish. `MixPage` needs a parameter that goes to `desk.ask(words)`.
- A sound ("dark with a little echo") is put on only where the voice has no effects yet. Otherwise he opens Effects and
  points at Say it. A parameter that opens Say it with the words in it would be better.

## What he may do by himself

`Kind` says it for every act, and a new act has to choose one:

- *Go, Make*: opens a screen or a form. Nothing changes.
- *Live*: records, plays, stops.
- *Song*: changes the song, always one step of Undo.
- *Yours*: deleting, following, messaging, Send to Hot (credits), blocking, signing out. He opens the place, names the
  button, and stops. He never joins one of these to something else, which `BarvisTest` checks on every line.

While a take records he only answers to Stop. What is typed stays on the device; nothing is sent or kept.

## Keeping him right

- **A new screen or action:** a line in `Acts.kt`. The compiler then asks for it in both doors.
- **A renamed button:** `HowToTest` fails and names the answers that still use the old word.
- **Any change to a wording, an act or a line:** `tools/barvis/run.sh train`, then commit `ear.bin`. `BarvisTest` fails
  when the ear doesn't know an act or when the marks fall below 83% right.
- `run.sh score show` prints every miss. Don't add those lines from `sealed.jsonl` to `learned.jsonl`: they are the only
  honest measure. Write new ones instead.

## Where the tutorial goes

A beginner's tutorial for the website is being made apart from this. Its plain words can replace or lengthen the answers
in `HowTo.kt`: one entry is one topic, `title`, `answer` and `act` (the button under the answer). To show its pictures,
give `HowTo` a further field for a picture or a page of the tutorial, and draw it under the answer in `BarvisCard`. The
topics a beginner needs first are RecordSong, AddBeat, MakeBeat, Mix, Export, Post and Judging.

## Voice

Second, once typing is liked. Nothing of it is built, and nothing was tried.

- **Now, for free:** the microphone key on the phone's own keyboard writes into the card.
- **Android:** a button on the card that uses the system's recognizer on the device (Android 12 and later offer one;
  the language may have to be fetched, and not every phone has it). No size, nothing leaves the phone. If a phone has
  none, hide the button.
- **Chrome and Safari:** the browser's own speech recognition. By default it sends the sound to a server, so say so
  beside the button. Safari needs Siri or dictation turned on, and WebKit's bug tracker says that it doesn't work in a
  site added to the Home Screen.
- **A model of our own** (Vosk small English, 40 MB, about 300 MB of memory, Apache 2.0) works offline everywhere and can
  be given names, but it is 40 MB for something the phone has. Only if the others disappoint.
- **The microphone is the studio's.** Android gives it to one app part at a time and the other hears silence. So: no
  listening during a take, `controller.putMicAway(true)` before and `false` after, playback stopped while he listens (he
  would hear the beat), and he listens only while the button is held or lit. No wake word: it would keep the microphone
  open all the time.

## The name

Searches on 26 December 2026 found no music app or assistant called Barvis. No trademark register was searched. Marvel
has gone after other companies over "Jarvis": it opposed BlackBerry's mark, and Jarvis.ai became Jasper. So keep Iron
Man, the voice, the look and "like Jarvis" out of the app and out of what is said about it. Ask a lawyer before money
hangs on the name. In the code only the title in `BarvisCard`, the menu row and one filler word know it.

## In what order, and further

1. The hooks above, the pictures in `snap/`, then a real phone. Then his testers, typing.
2. **What they really say.** A button "That's not what I meant" that, with a yes, sends the line and what it came to
   with a problem report. A hundred real lines are worth more than any model. Nothing without the yes.
3. Steps that wait for the song; Mix for me and Say it with the words filled in.
4. He knows what is on the screen: the chosen track, an empty song. "What now?" gets the next step: no beat, no voice,
   not mixed, not posted.
5. Voice, as above.
6. Spanish: the wordings and answers in a second list, then trained anew.
7. Needle 2 on the lines he still misses, beside the ear and never alone. Keep it only if it wins on `sealed.jsonl` and
   on real lines.

## Not checked

A real phone, how the card looks, the doors in a running app, the card and studio door in the browser build, any voice,
Needle 2 and FunctionGemma, real users' words.
