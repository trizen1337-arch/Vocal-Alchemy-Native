#!/usr/bin/env bash
# AutoChop off the phone: makes the sounds it is held against and says how well it cuts them.
#   tools/autochop/run.sh sounds          the sounds into /tmp/autochop, their curves into the tests' resources
#   tools/autochop/run.sh score [0..1]    every way of cutting on every sound, at that sensitivity
#   tools/autochop/run.sh fresh           the same on sounds nobody has tuned anything by (another seed)
# Needs g++; for the score a JDK and kotlinc on the path (or KOTLINC set).
set -euo pipefail
cd "$(dirname "$0")/../.."
c=app/src/main/cpp; out="${TMPDIR:-/tmp}/autochop"; kept=app/src/test/resources/autochop
mkdir -p "$out/wav" "$out/maps" "$kept"
g++ -std=c++17 -O2 -Wall -Wextra -I$c -I$c/effects/signalsmith tools/autochop/sounds.cpp $c/{SoundMap,WavFile}.cpp -o "$out/sounds"
case "${1:-score}" in
  sounds) "$out/sounds" "$out/wav" maps "$out/maps"; for m in "$kept"/*.map; do cp "$out/maps/$(basename "$m")" "$m"; done; exit ;;
  fresh) "$out/sounds" "$out/wav" maps "$out/maps" 4242 ;;
  *) "$out/sounds" "$out/wav" maps "$out/maps" ;;
esac
m=app/src/main/kotlin/org/paw/app/model
"${KOTLINC:-kotlinc}" -nowarn -include-runtime -d "$out/score.jar" $m/{Segments,SegmentLevels}.kt app/src/test/kotlin/org/paw/app/model/ChopSounds.kt tools/autochop/{Score,Consts}.kt
java -cp "$out/score.jar" org.paw.app.model.ScoreKt "$out/maps" "${2:-0.5}"
