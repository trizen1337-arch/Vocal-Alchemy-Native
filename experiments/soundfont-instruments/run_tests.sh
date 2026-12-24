#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
flags=(-std=c++17 -Wall -Wextra -Werror -O2)
if [ "${SANITIZE:-0}" = 1 ]; then flags+=(-O1 -g -fsanitize=address,undefined -fno-omit-frame-pointer); fi
if [ -n "${FLUID_INCLUDE:-}" ] && [ -n "${FLUID_LIB:-}" ]; then
    includes=(-I"$FLUID_INCLUDE")
    libs=("$FLUID_LIB")
else
    pkg-config --exists fluidsynth || { echo "Set FLUID_INCLUDE and FLUID_LIB or install matching FluidSynth development package"; exit 2; }
    read -r -a includes <<< "$(pkg-config --cflags fluidsynth)"
    read -r -a libs <<< "$(pkg-config --libs fluidsynth)"
fi
python3 diagnostic_sf2.py "$tmp/diagnostic.sf2"
"${CXX:-g++}" "${flags[@]}" "${includes[@]}" Instrument.cpp test.cpp "${libs[@]}" -o "$tmp/test"
"$tmp/test" "$tmp/diagnostic.sf2"
