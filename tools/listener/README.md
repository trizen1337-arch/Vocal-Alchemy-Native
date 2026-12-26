# Barvis's ears, off the phone

- `Measure.kt`: SongFacts on files. `kotlinc -include-runtime -d measure.jar app/src/main/kotlin/org/paw/app/listener/SongFacts.kt tools/listener/Measure.kt`,
  then `ffmpeg -i song.wav -ac 2 -ar 48000 -f f32le song.f32 && java -jar measure.jar song.f32`.
- `rhymes.py`: makes `social/worker/src/listener/sounds.js` anew.
- `node social/worker/test/listener/show.js [name]`: his feedback on the test songs, with everything that was dropped and why.
