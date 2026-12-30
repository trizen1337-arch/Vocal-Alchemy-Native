# The scratch deck

Any pad's sound can be put on a record and turned by a finger or a mouse, both ways and at any speed. Branch
`claude/scratch-deck`, from `claude/autochop-sampler-integration` 705a9c3. Step 2 of the DJ audit (DJ-001). Not merged,
not deployed. The song format, the pads and AutoChop are as they were.

## Using it

Beats, choose a pad, *Sound*, then *Scratch*.

- *The record.* Drag it round. A turn is 1.8 s of sound, as at 33⅓. A finger that lies still holds it, silent.
- *Spin* lets it run by itself at the pad's own speed; at its end it stops, and *Spin* starts it from the top.
- *Cut* silences it for as long as it is held, while the record moves on: the other hand's part.
- The names on top put another pad on the record, AutoChop's pieces too.

It plays through the beat track's effects, with the pad's level, side, pitch, direction and ends, and along to the song when
the song plays. A take that begins takes it off, and it can't be opened during one: the microphone would hear it.
Nothing of it is kept in the song: see *What it can't do*.

## How it is built

- `cpp/ScratchDeck.h`: the whole of it, header only, in the audio callback. It reads the sound the pads already have in
  memory (`SampleBank`) with `Varispeed`, so it loads and copies nothing. `AudioEngine::deck()` puts what the hand does in a
  queue of its own like the pads'; `mixTracks` renders it with the pads struck by hand, ahead of the track's effects.
- *From steps to a movement.* A screen says 60 to 120 times a second where a finger is. The deck draws a line through
  the steps at the speed the screen's own clock gives, makes up what it is behind over 50 ms, and a spring (4 ms) follows the line. So
  a step that comes a burst late isn't heard as a jump.
- *Quiet where it stands.* Below an eighth of its speed it fades with the speed, or it would hold whatever level the
  wave has there.
- `Engine.deck`, `deckPlace`, `deckTurning`; `SongController.deckOn` to `deckCut`; `ui/ScratchPage.kt` is the page. The
  website and the desktop app have the same code. No library or service was added.

## Tests

| What | Where | Result |
|---|---|---|
| Pitch, level, ends, holding, turning round, the cut, late steps, another pad, a new bank, nonsense: no click anywhere | `tools/scratch_sanity.cpp`, in `host_checks.sh` | passes, 35 checks |
| The engine's threads with it in there | `session`, `timing`, `monitor` and `clean_sanity` | pass |
| A quarter turn is a quarter turn, both ways; one hand holds while the other cuts; the song is unchanged | `BeatsSnapshots.pads_scratch_portrait` | @@JVM@@ |
| The real engine on an Android emulator: it runs, is held, pulled back, cut, and goes | `RealSessionTest` | @@EMU@@ |
| Mouse and finger on the website, real engine, in WebKit and Chromium | `web/test/scratch.js` | @@WEB@@ |
| The same on a real Windows machine in Edge | *windows* in `web.yml` | @@WIN@@ |

@@RUN@@

## Numbers

From the sound tests on a shared Linux machine, not from a phone:

- The record is 12 ms behind the hand at 120 steps a second and 20 ms at 60. What the phone's own touch and sound output take
  comes on top and hasn't been measured.
- Pulled evenly it keeps its pitch to within a quarter tone at every moment, and exactly on average.
- At the fastest pull it needs under 2% of the time there is.

## What it can't do

- *Nobody has tried it on a phone.* Whether it feels like a record is for a hand to say.
- It isn't recorded. Next in the audit's order: keep a performance as an ordinary clip, which needs no change of the format.
- There is no crossfader, only the cut, and one deck. A pad holds 30 s at most, so it is for sounds and phrases, not songs.
- Past four times the recorded speed the top end can fold back a little.
- No keys and no MIDI for it.
