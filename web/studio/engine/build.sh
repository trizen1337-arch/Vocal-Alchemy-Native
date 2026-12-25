#!/usr/bin/env bash
# The app's C++ engine for browsers. Needs emscripten (Ubuntu's own package will
# do) and node. Writes build/site/engine.js, engine.worker.js and engine.wasm.
set -euo pipefail
cd "$(dirname "$0")/.."
node gen.mjs
c=../../app/src/main/cpp
f=$c/instruments/fluidsynth
o=build/engine/obj
mkdir -p "$o" build/site
inc=(-Iengine/include -Ibuild/engine -I"$c" -I"$c/effects" -I"$c/effects/signalsmith" -I"$c/mastering/libebur128/ebur128/queue" -I"$f/build-config" -I"$f/include")
common=(-O2 -pthread -DNDEBUG -msimd128 ${WEB_LOG:+-DWEB_LOG})
fluid=(-w -I"$f/src" -I"$f/src/drivers" -I"$f/src/synth" -I"$f/src/rvoice" -I"$f/src/midi" -I"$f/src/utils" -I"$f/src/sfloader" -I"$f/src/bindings" -I"$f/gcem/include")
cxx="-std=c++17 -include engine/include/compat.h"

list=()
add() { list+=("$1|$2"); }   # source | its own flags
# The app's own list of sources, from its CMake file.
for s in $(sed -n '/add_library(paw-engine SHARED/,/)/p' "$c/CMakeLists.txt" | grep -oE '[A-Za-z0-9_/]+\.(cpp|c)'); do
  case $s in
    BleedRemover.cpp) add "$c/$s" "-O3 -fassociative-math -fno-signed-zeros -fno-trapping-math -fno-math-errno" ;;
    *) add "$c/$s" "" ;;
  esac
done
while read -r s; do
  [ -z "$s" ] && continue
  case $s in
    *fluid_iir_filter_impl.cpp) add "$f/$s" "${fluid[*]} -fno-math-errno -ffast-math" ;;
    *) add "$f/$s" "${fluid[*]}" ;;
  esac
done < "$f/sources.txt"
add engine/files.cpp ""
add engine/web_bridge.cpp ""

objs=()
run=()
for l in "${list[@]}"; do
  s=${l%%|*}; x=${l#*|}
  out="$o/$(echo "$s" | tr '/.' '__').o"
  objs+=("$out")
  if [ ! -f "$out" ] || [ -n "$(find "$c" engine/include build/engine/jobs.inc -newer "$out" \( -name '*.h' -o -name '*.inc' -o -path "$s" \) -print -quit)" ] || [ "$s" -nt "$out" ]; then
    case $s in *.c) run+=("emcc -std=gnu11 ${common[*]} ${inc[*]} $x -c $s -o $out") ;; *) run+=("em++ $cxx ${common[*]} ${inc[*]} $x -c $s -o $out") ;; esac
  fi
done
[ ${#run[@]} -gt 0 ] && printf '%s\0' "${run[@]}" | xargs -0 -P "$(nproc)" -I{} bash -c '{}'

exports=$(node -e '
const e=JSON.parse(require("fs").readFileSync("build/engine/exports.json"));
console.log(JSON.stringify([...e,"_malloc","_free","__emscripten_thread_init","_emscripten_tls_init","_emscripten_stack_set_limits"]))')
link() {  # where to, and for which world
  em++ -O2 -pthread -msimd128 "${objs[@]}" -o "$1" "${@:2}" \
    -sMODULARIZE -sEXPORT_NAME=DeivoxEngine \
    -sWASM_BIGINT -sALLOW_MEMORY_GROWTH -sINITIAL_MEMORY=67108864 -sMAXIMUM_MEMORY=2147483648 -sIMPORTED_MEMORY \
    -sPTHREAD_POOL_SIZE=5 -sPTHREAD_POOL_SIZE_STRICT=0 -sTOTAL_STACK=1048576 -sDEFAULT_PTHREAD_STACK_SIZE=1048576 \
    -sFILESYSTEM=0 -sNO_EXIT_RUNTIME -Wno-pthreads-mem-growth \
    -sEXPORTED_FUNCTIONS="$exports" -sEXPORTED_RUNTIME_METHODS=wasmMemory,PThread
}
mkdir -p build/test
echo '{"type":"commonjs"}' > build/test/package.json
link build/site/engine.js -sEXPORT_ES6 -sENVIRONMENT=web,worker & one=$!
link build/test/engine.js -sENVIRONMENT=node,worker & two=$!
wait $one; wait $two
ls -la build/site

# AAC for browsers without it, on its own so that only they fetch it.
a=engine/aac
emcc -O2 -std=gnu99 -w -I$a/common -I$a/basic_op -I$a/inc $a/src/*.c $a/basic_op/*.c $a/web.c -o build/site/aac.js \
  -sMODULARIZE -sEXPORT_ES6 -sEXPORT_NAME=DeivoxAac -sENVIRONMENT=web,worker -sFILESYSTEM=0 -sTOTAL_STACK=1048576 -sINITIAL_MEMORY=4194304 -sALLOW_MEMORY_GROWTH
emcc -O2 -std=gnu99 -w -I$a/common -I$a/basic_op -I$a/inc $a/src/*.c $a/basic_op/*.c $a/web.c -o build/test/aac.js \
  -sMODULARIZE -sEXPORT_NAME=DeivoxAac -sENVIRONMENT=node -sFILESYSTEM=0 -sTOTAL_STACK=1048576 -sINITIAL_MEMORY=4194304 -sALLOW_MEMORY_GROWTH
