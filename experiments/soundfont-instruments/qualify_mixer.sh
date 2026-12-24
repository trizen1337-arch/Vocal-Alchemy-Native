#!/usr/bin/env bash
# Host qualification against the original native engine and simulated Oboe.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=${VA_REPO_ROOT:-$(cd "$here/../.." && pwd)}
c="$repo/app/src/main/cpp"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
if [ -n "${FLUID_INCLUDE:-}" ] && [ -n "${FLUID_LIB:-}" ]; then
    includes=(-I"$FLUID_INCLUDE"); libs=("$FLUID_LIB")
else
    pkg-config --exists fluidsynth
    read -r -a includes <<< "$(pkg-config --cflags fluidsynth)"
    read -r -a libs <<< "$(pkg-config --libs fluidsynth)"
fi
cc=${CC:-gcc}; cxx=${CXX:-g++}
"$cc" -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o "$tmp/deess.o"
"$cc" -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o "$tmp/warm.o"
ebu="$c/mastering/libebur128/ebur128"
"$cc" -std=gnu11 -O2 -I"$ebu/queue" -c "$ebu/ebur128.c" -o "$tmp/ebu.o"
"$cxx" -std=c++17 -O2 -pthread "${includes[@]}" -I"$repo/tools/fakes" -I"$c" "$here"/{Instrument,FrozenInstrument,mix_session_test}.cpp \
    "$c"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp \
    "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "$tmp"/{deess,warm,ebu}.o "${libs[@]}" -ldl -lm -o "$tmp/test_mix"
python3 "$here/diagnostic_sf2.py" "$tmp/diagnostic.sf2"
mkdir "$tmp/output"; "$tmp/test_mix" "$tmp/diagnostic.sf2" "$tmp/output"
