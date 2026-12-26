# Beat maker prototype

`BeatMaker.kt` (app/src/main/kotlin/org/paw/app/model) turns a style and a number into an ordinary song.
Nothing in the app calls it yet. This folder runs it on a desktop with the app's own engine, "Mix for me" and
mastering.

1. Build the engine: `cmake -S tools/beat_maker -B /tmp/beat -DJAVA_HOME_DIR=$JAVA_HOME && cmake --build /tmp/beat -j4`
2. Compile `tools/beat_maker/*.kt` with the model package (without ProjectStore, SongRescue, SoundStore and
   TakeImport, which the stubs stand in for), `Engine.kt` and `NoteFreezer.kt`, against org.json and
   kotlinx-coroutines-core.
3. `java -Djava.library.path=/tmp/beat -cp ... DeskKt render app/src/main/assets out Trap:3 Lofi:4`

Groove: lean and accents of six performances from the Groove MIDI Dataset, Google LLC, CC BY 4.0. The app's
Credits page has to name it before this ships.
