# Beat maker on a desktop

`BeatMaker.kt` (app/src/main/kotlin/org/paw/app/model) turns a style and a number into an ordinary song.
In the app it is "Make a beat". This folder runs it on a desktop with the app's own engine, "Mix for me" and
mastering.

1. Build the engine: `cmake -S tools/beat_maker -B /tmp/beat -DJAVA_HOME_DIR=$JAVA_HOME && cmake --build /tmp/beat -j4`
2. Compile `tools/beat_maker/*.kt` with the model package (without ProjectStore, SongRescue, SoundStore and
   TakeImport, which the stubs stand in for), `Engine.kt` and `NoteFreezer.kt`, against org.json and
   kotlinx-coroutines-core.
3. `java -Djava.library.path=/tmp/beat -cp ... DeskKt render app/src/main/assets out Trap:3 Lofi:4`

A number with `:new` after it (`Trap:3:new`), or a whole recipe text (`deivox-beat 2;style=Trap;…`), is a beat of the second maker.
`prints2` writes `beats-v2.txt` again after a change that is meant to change its beats; put `BeatEngine.VERSION` up with it.
`batch` makes recipes by the hundred with key, sections, sounds and whose they are, marks twins, and goes on where it stopped.
`blind` makes the listening test. `counted` counts. `tones` measures the sounds again (`MeasuredTones.kt`).

Groove: lean and accents of six performances from the Groove MIDI Dataset, Google LLC, CC BY 4.0. The app's
Credits page names it.
