#!/usr/bin/env bash
# Builds the reliability suite against the engine of any checkout.
#   tools/reliability/build.sh <checkout> <output> [thread|address|""] [reliability|acceptance]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; c="$(cd "$1" && pwd)/app/src/main/cpp"; out="$(mkdir -p "$2" && cd "$2" && pwd)"; san="${3:-}"
flags=(-std=c++17 -O2 -g -pthread "-I$here/fakes" "-I$c"); cflags=(-std=gnu11 -O2 "-I$c/effects")
case "$san" in thread) flags+=(-O1 -fsanitize=thread);; address) flags+=(-O1 -fsanitize=address,undefined -fno-sanitize-recover=undefined);; esac
ebu="$c/mastering/libebur128/ebur128"
jobs=()
gcc "${cflags[@]}" -c "$c/effects/tap/TapDeEsserAdapter.c" -o "$out/tap1.o" & jobs+=($!)
gcc "${cflags[@]}" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o "$out/tap2.o" & jobs+=($!)
gcc -std=gnu11 -O2 "-I$ebu/queue" -c "$ebu/ebur128.c" -o "$out/ebur128.o" & jobs+=($!)
for f in AudioEngine LatencyProbe RtCheck Peaks MasteringMeter WavFile Timeline EffectHost Mixdown Sampler effects/BuiltinEffects effects/tap/VocalTapEffects; do
  while [ "$(jobs -rp | wc -l)" -ge "$(nproc)" ]; do sleep 0.1; done
  g++ "${flags[@]}" -w -c "$c/$f.cpp" -o "$out/$(basename "$f").o" & jobs+=($!)
done
test="${4:-reliability}"
g++ "${flags[@]}" -Wall -Wextra -c "$here/$test.cpp" -o "$out/$test.o" & jobs+=($!)
for j in "${jobs[@]}"; do wait "$j"; done
wrap=(); [ "$test" = reliability ] && wrap=(-Wl,--wrap=fwrite)
g++ "${flags[@]}" "${wrap[@]}" "$out"/*.o -ldl -lm -o "$out/$test"
