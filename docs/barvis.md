# Barvis: handoff

Barvis is a helper inside Deivox. Somebody types what they want ("let's go to the DAW and record, drop some bars", "pull
up B£NT$", "turn the voice up", "how do I tune my voice?") and he opens it, does it, or explains it in two or three
sentences. The name is the owner's: Jarvis, but with bars.

The owner's words: a small open model is fine if it earns its place, nothing massive. His testers leave when an app has
too many bells and whistles, so Barvis is one row in a menu and a card that closes by itself.

*Where it stands (26 December 2026).* He is in the app and on the website, typed to and
spoken to, since alpha 25. The owner gave his word for it that evening.

## The files

| File | What it is |
|---|---|
| `barvis/Talk.kt` | What stands on the card for a line, what the buttons do, steps that wait for the song, the next thing to do, and what a reported miss holds. The same for the app and the website |
| `barvis/Ears.kt`, `BarvisEars.kt` | Listening while the button is lit; the phone's own recognizer |
| `BarvisHome.kt` | Loads him once |
| `barvis/Acts.kt` | The one list of what can be asked for: 96 acts, each with its kind and the wordings it is asked by |
| `barvis/HowTo.kt` | 60 how-to answers, and 13 things he says no to |
| `barvis/Cue.kt` | Reads a line: slang, typos, numbers, names like B£NT$, and the wordings themselves |
| `barvis/SmallEar.kt`, `assets/barvis/ear.bin` | The trained part: 139 KB, ours |
| `barvis/Barvis.kt` | `hear(line, where, names)`: adds the two up and decides |
| `barvis/Slots.kt` | The name, number, track or sound inside the line |
| `ui/BarvisStudio.kt` | Does an act inside a song, by the calls the buttons make |
| `social/BarvisSocial.kt` | Does an act everywhere else |
| `ui/BarvisCard.kt` | The card: a line to write in, examples, the answer |
| `web/public/js/barvis.js`, `ears.js` | The card, the doors and the listening on the website |
| `web/studio/ear/` | `barvis/` compiled by itself for the website, fetched when he is first opened |
| `tools/barvis/` | Trains and scores off the phone, in about 20 seconds |
| `test/.../barvis/`, `test/resources/barvis/`, `web/test/barvis.test.js` | The tests, the lines people could say, and `heard.txt`: what he takes 474 of them for, which app and website are both held against |

`barvis/` has no Android and no Compose in it, so the phone and the website can use the same files.

## How he hears

1. **Wordings.** Every act and topic has patterns with alternatives, gaps and places for a name or number. The notation
   is explained at the top of `Cue.kt`.
2. **The small ear.** One table from pieces of words to the 159 things he knows, trained on the 1,322 lines in
   `learned.jsonl` and on about 10,500 lines made from the wordings themselves.
3. **Both are added up.** Clearly ahead: he does it. Two close together: he shows two or three buttons and asks. Weak:
   "I didn't get that", with the nearest things as buttons. He never makes up an answer: all he can say is written in
   `HowTo.kt`.

Before all that: a line that is the name on a button ("charts", "beat library", "mix for me") goes straight there. Until
that was so, a quarter of the buttons' own names were heard wrong or asked back about.

With a song open, what belongs to a song is preferred, and "let's record" means this song.

## The numbers

Right the first time, on lines nothing was learned from:

| | Lines | Right | Asked, right one there | Asked without it, or didn't get it | Wrong |
|---|---|---|---|---|---|
| Never used for anything | 203 | *88.6%* | 4.4% | 3.4% | 3.4% |
| The same, wordings alone, without the ear | 203 | 79.8% | 0 | 7.8% | 12.3% |
| Of the 203, the 107 least like what it learned | 107 | 81.3% | 5.6% | 6.5% | 6.5% |
| Set aside to choose the weights by | 197 | 82.7% | 7.6% | 3.0% | 6.5% |
| With the three acts of AutoChop, the 203 again | 203 | 87.1% | 5.4% | 3.8% | 3.4% |
| With "put the pieces on pads" as well, the 203 again | 203 | 88.6% | 6.4% | 2.3% | 2.4% |
| Written later: next steps, judge ranks, collaborators, spoken lines, his own feedback | 48 | 85.4% | 8.3% | 2.0% | 4.1% |

As he was handed over the first row was 85.7%. Trainings on nearly the same lines came to 84, 86 and 89%, by chance. He
now learns from nine made lines per wording instead of three, which moves less; still take two points either way as chance.

What to know about them:

- Claude wrote all of these lines, in many voices, with slang and typos. No real user did. Expect less at first.
- One wording ("how do I trim the start"), one rule ("let's record" in a song) and the lookup of known names were added
  after the 203 lines had been scored once. The score was 85.7% before and after; wrong answers went from 4.9% to 3.4%.
- A line takes 2 to 4 ms on a desktop. It wasn't timed on a phone.
- 438 lines come to the same answers in Kotlin for the phone and compiled to JavaScript. That is a test now.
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

## Where he is

1. **The + menu**, app and website: the last row, "Ask Barvis", under a line, with a microphone at its right end. Holding
   the big + for half a second listens at once.
2. **The ⋮ menu in a song:** "Ask Barvis", with the microphone too. The card lies over the top of the song and closes
   after what it did.
3. **From a song to somewhere else:** he leaves the song (it is saved as always) and goes there.
4. **Names:** who they follow or chat with. "lil parsnip" alone opens that page.
5. **Steps that need a song** wait until it is open: "new song, 92 bpm, then record" does all three.
6. **Mix for me and Say it** open with the words filled in, and nothing changes before they tap.
7. **Chop, look at it, even it out** (29 December): opens the page on the recording with a preview, and the tap is theirs.
   See `autochop.md`. **Put the pieces on pads** opens a list of them and changes no pad before a tap: `autochop-pads.md`.
8. **What now?** looks at the song: no beat, no voice, not mixed, not exported. Outside a song: the one worked on last.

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

- He listens only while the button is lit, and stops by himself when they do. No wake word.
- *Android:* the phone's own recognizer, on the device where there is one. Where the phone would send the sound to its
  maker, a line under the field says so. A phone without one has no button.
- *Website:* the browser's, on the device where it can; otherwise the same line. A site on an iPhone's Home Screen can't,
  so there is no button there.
- The microphone is the studio's: he takes it only with playback stopped and no take running, and gives it back after.
- He can be given wrong words by the recognizer, so what he heard stands in the field and can be corrected.
- A model of our own (Vosk small English, 40 MB, about 300 MB of memory, Apache 2.0) works offline everywhere. Only if
  the phones' own disappoint.

## What he learns from

"That's not what I meant" under an answer, then "Send it": the line, where it was asked and what he took it for go out as
a problem report, and nothing else. Without the yes nothing leaves the device. They are in the owner's problem list as
"Barvis misheard". Put them into `learned.jsonl` with what they should have been, then `tools/barvis/run.sh train`.

## The name

Searches on 26 December 2026 found no music app or assistant called Barvis. No trademark register was searched. Marvel
has gone after other companies over "Jarvis": it opposed BlackBerry's mark, and Jarvis.ai became Jasper. So keep Iron
Man, the voice, the look and "like Jarvis" out of the app and out of what is said about it. Ask a lawyer before money
hangs on the name. In the code only the title in `BarvisCard`, the menu row and one filler word know it.

## Further

1. His testers' real lines: a hundred of them are worth more than any model.
2. Spanish: the wordings and answers in a second list, then trained anew.
3. Needle 2 on the lines he still misses, beside the ear and never alone. Keep it only if it wins on `sealed.jsonl` and
   on real lines.

## Not checked

A real phone and a real voice (an emulator has neither a recognizer nor somebody speaking), Safari's recognizer, Needle 2
and FunctionGemma, real users' words.
