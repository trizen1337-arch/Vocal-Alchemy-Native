#!/usr/bin/env bash
# tools/engine_bench.sh [source folder]: builds and runs engine_bench.cpp over
# that folder's engine (this one's by default), the way the app compiles it.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
c=${1:-$here}/app/src/main/cpp
o=$(mktemp -d); trap 'rm -r -- "$o"' EXIT
O="-O2 ${BENCH_FLAGS:-}"
gcc -std=gnu11 $O -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o "$o/a.o"
gcc -std=gnu11 $O -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o "$o/b.o"
g++ -std=c++17 $O -I"$c" "$here/tools/engine_bench.cpp" "$c/EffectHost.cpp" "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "$o/a.o" "$o/b.o" -ldl -lm -o "$o/bench"
"$o/bench"
