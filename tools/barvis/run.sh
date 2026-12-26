#!/usr/bin/env bash
# Barvis off the phone: trains the small ear anew and says how well he hears.
#   tools/barvis/run.sh train    after any change to a cue, a word or a phrase
#   tools/barvis/run.sh score    [show]  the marks, with and without the ear
# Needs a JDK, kotlinc on the path (or KOTLINC set), and for train python3 with
# numpy and scipy (or PYTHON set to one that has them).
set -euo pipefail
cd "$(dirname "$0")/../.."
out="${TMPDIR:-/tmp}/barvis-tools"; mkdir -p "$out"
said=app/src/test/resources/barvis; ear=app/src/main/assets/barvis/ear.bin
"${KOTLINC:-kotlinc}" -nowarn -include-runtime -d "$out/barvis.jar" app/src/main/kotlin/org/paw/app/barvis/*.kt app/src/test/kotlin/org/paw/app/barvis/Phrases.kt tools/barvis/*.kt
run() { java -cp "$out/barvis.jar" org.paw.app.barvis.ScoreKt "$@"; }
if [ "${1:-score}" = train ]; then
  run dump "$said/learned.jsonl" "$out/lines.tsv"
  "${PYTHON:-python3}" tools/barvis/train.py "$out/lines.tsv" "$ear"
fi
run heard "$ear" "$said/heard.txt" "$said/tuning.jsonl" "$said/sealed.jsonl" "$said/fresh.jsonl"
show="${2:-}"
echo "Set aside for the weights:";                run "$said/tuning.jsonl" "$ear"
echo "Never used for anything:";                  run "$said/sealed.jsonl" "$ear" $show
echo "Of those, the ones least like what it learned:"; run "$said/sealed.jsonl" "$ear" far
echo "What came later (next steps, judge ranks, collaborators, spoken), never used:"; run "$said/fresh.jsonl" "$ear" $show
echo "Never used, the cues alone:";               run "$said/sealed.jsonl" -
