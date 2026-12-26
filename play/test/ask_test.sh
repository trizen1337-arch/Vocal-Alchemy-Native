#!/usr/bin/env bash
# Every way of not meaning it has to end in nothing being sent.
set -uo pipefail
cd "$(dirname "$0")/../.."
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
code=$(sed -nE 's/^[[:space:]]*versionCode = ([0-9]+).*/\1/p' app/build.gradle.kts | head -1)
printf 'build\tcompleted\tsuccess\nemulator\tcompleted\tsuccess\n' > "$t/good"
printf 'build\tcompleted\tsuccess\nemulator\tcompleted\tfailure\n' > "$t/bad"
printf 'build\tcompleted\tsuccess\nIs it meant\tcompleted\tfailure\n' > "$t/typo"
printf 'build\tin_progress\t\n' > "$t/running"
SEND="Send it to Google Play"; bad=0
try() { # what is expected, a name for it, then WHAT TRACK TYPED WHO CHECKS
  : > "$t/out"
  WHAT=$3 TRACK=$4 TYPED=$5 WHO=$6 OWNER=me CHECKS_FILE="$t/$7" GITHUB_OUTPUT="$t/out" bash play/ask.sh > "$t/log" 2>&1; local end=$?
  local got=stopped; [ $end = 0 ] && got=$(sed -n 's/^send=//p' "$t/out")
  if [ "$got" = "$1" ]; then echo "ok    $2 -> $got"; else echo "WRONG $2 -> $got, not $1"; cat "$t/log"; bad=1; fi
}
try no      "left as it is"               "Only build and check" "internal (your own phones first)" "" me good
try no      "left as it is, words typed"  "Only build and check" "closed (the beta)" "SEND DEIVOX $code" me good
try no      "nothing picked at all"       "" "" "" "" good
try stopped "picked, no words"            "$SEND" "closed (the beta)" "" me good
try stopped "picked, just yes"            "$SEND" "closed (the beta)" "yes" me good
try stopped "another version's words"     "$SEND" "closed (the beta)" "SEND DEIVOX $((code + 1))" me good
try stopped "small letters"               "$SEND" "closed (the beta)" "send deivox $code" me good
try stopped "someone else"                "$SEND" "closed (the beta)" "SEND DEIVOX $code" you good
try stopped "a failed check"              "$SEND" "closed (the beta)" "SEND DEIVOX $code" me bad
try stopped "checks still running"        "$SEND" "closed (the beta)" "SEND DEIVOX $code" me running
try stopped "production"                  "$SEND" "production" "SEND DEIVOX $code" me good
try yes     "meant, internal"             "$SEND" "internal (your own phones first)" "SEND DEIVOX $code" me good
try yes     "meant, closed"               "$SEND" "closed (the beta)" "SEND DEIVOX $code" me good
try yes     "after a run with a typo"     "$SEND" "closed (the beta)" "SEND DEIVOX $code" me typo
exit $bad
