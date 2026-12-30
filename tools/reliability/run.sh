#!/usr/bin/env bash
# The reliability suite: long and unkind recording sessions with the real engine
# and simulated audio hardware. No phone, no Android SDK.
#
#   tools/reliability/run.sh [--app <checkout>] [--quick | --full | --realtime | --sanitize] [--out <folder>] [--jobs <n>]
#
#   --app       the checkout to test (default: this one). Its engine is built
#               against this suite's simulated hardware; nothing in it is changed.
#   --quick     about two minutes: every scenario, takes up to 5 minutes
#   --full      about seven minutes: 5, 10 and 30 minute takes, with and without a
#               beat and hearing yourself (default). Sound runs 12 times too fast.
#   --realtime  5, 10 and 30 minute takes at the speed of life: 30 minutes
#   --sanitize  every scenario under the thread and address sanitizers
#
# Prints a line for each check and ends with the counts. Exit 0: nothing failed.
# KNOWN lines are defects already on the list; FIXED means one is gone.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; app="$here/../.."; mode=full; out=""; jobs="$(( $(nproc) * 2 ))"  # mostly waiting
while [ $# -gt 0 ]; do case "$1" in
  --app) app="$2"; shift;; --out) out="$2"; shift;; --jobs) jobs="$2"; shift;;
  --quick|--full|--realtime|--sanitize) mode="${1#--}";; *) sed -n 2,19p "$0"; exit 2;; esac; shift; done
app="$(cd "$app" && pwd)"; out="${out:-$(mktemp -d)}"; mkdir -p "$out"; out="$(cd "$out" && pwd)"; rm -f "$out"/*.result "$out"/*.log
echo "engine: $app at $(git -C "$app" rev-parse --short HEAD 2>/dev/null || echo unknown)$(git -C "$app" diff --quiet HEAD -- app/src/main 2>/dev/null || echo ' with changes')"
echo "mode: $mode, results in $out"
build() { "$here/build.sh" "$app" "$out/build$1" $1 > "$out/build$1.log" 2>&1 || { echo "RESULT FAIL build | the suite builds against this engine | see $out/build$1.log"; grep -m5 error "$out/build$1.log"; exit 1; }; }
list=()
long() { for m in $1; do for b in 0 1; do for h in 0 1; do list+=("- long minutes=$m beat=$b hear=$h speed=$2"); done; done; done; }
rest() { list+=("$1 layouts" "$1 levels" "$1 unplug rounds=$2" "$1 many rounds=$3" "$1 late" "$1 disk" "$1 fiddling"); }
case "$mode" in
  quick) long 5 12; rest - 60 150;;
  full) long "30 10 5" 12
    list+=("- long minutes=30 beat=1 hear=1 speed=12 drift=60" "- long minutes=30 beat=1 hear=1 speed=12 drift=-60" "- long minutes=30 beat=1 hear=0 speed=12 mode=3"); rest - 400 1000;;
  realtime) for m in 30 10 5; do list+=("- long minutes=$m beat=1 hear=1 speed=1" "- long minutes=$m beat=0 hear=0 speed=1"); done; jobs=6;;
  sanitize) for s in thread address; do list+=("$s long minutes=1 beat=1 hear=1 speed=4"); rest $s 40 100; done;;
esac
if [ "$mode" = sanitize ]; then build thread & a=$!; build address & b=$!; wait $a && wait $b || exit 1; else build ""; fi
one() {
  read -r san what <<< "$2"; [ "$san" = - ] && san=""
  local t="$out/takes.$1"; mkdir -p "$t"
  # shellcheck disable=SC2086
  TSAN_OPTIONS="halt_on_error=0 exitcode=66" timeout 2400 "$out/build$san/reliability" $what "dir=$t" > "$out/$1.result" 2> "$out/$1.log"; local code=$?
  [ -n "$san" ] && sed -i "s/^\(RESULT [A-Z]*\) /\1 $san: /" "$out/$1.result"
  [ $code -gt 1 ] && echo "RESULT FAIL $san $what | runs to its end | exit $code, $(grep -m1 -E 'SUMMARY|WARNING: Thread|ERROR: Addr|runtime error|abort' "$out/$1.log" || tail -1 "$out/$1.log")" >> "$out/$1.result"
  rm -rf "$t"
}
n=0
for l in "${list[@]}"; do
  while [ "$(jobs -rp | wc -l)" -ge "$jobs" ]; do wait -n; done
  n=$((n + 1)); one "$(printf %02d $n)" "$l" &
done
wait
cat "$out"/*.result | grep '^RESULT' | tee "$out/summary.txt"
echo
count() { grep -c "^RESULT $1" "$out/summary.txt"; }
echo "$n scenarios: $(count PASS) passed, $(count FAIL) failed, $(count KNOWN) known defects still there, $(count FIXED) fixed"
rm -rf "$out"/build "$out"/buildthread "$out"/buildaddress
[ "$(count FAIL)" -eq 0 ] && [ "$(count PASS)" -gt 0 ]
